package com.assinafy.sdk.resources

import com.assinafy.sdk.AssinafyClient
import com.assinafy.sdk.AssinafyClientConfig
import com.assinafy.sdk.MessageLanguage
import com.assinafy.sdk.TeamVisibility
import com.assinafy.sdk.exceptions.ValidationException
import com.assinafy.sdk.helper.MockApiHttpClient
import com.assinafy.sdk.http.HttpRawResponse
import com.assinafy.sdk.models.AccountIdentityAddress
import com.assinafy.sdk.request.CreateDocumentFromTemplateRequest
import com.assinafy.sdk.request.TemplateSigner
import com.assinafy.sdk.request.UpdateAccountIdentityRequest
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class TeamResourceTest {
    private val http = MockApiHttpClient()
    private val public = MockApiHttpClient()
    private val client = AssinafyClient.create(AssinafyClientConfig(accountId = "account"), http, public)
    private val teams = client.teams
    private val path = "/accounts/account/teams"
    private val team = """{"id":"one","name":"Legal","visibility":"sender","member_ids":["user"]}"""
    private val access = """{"api_key":false,"oauth_grants":[{"id":"grant","client":null,"workspace_wide":true}]}"""

    private fun response(data: String) = HttpRawResponse(200, """{"status":200,"data":$data}""", emptyMap())

    private fun sent(method: String, path: String, body: String? = null) {
        val call = http.lastCall()
        assertThat(call.method).isEqualTo(method)
        assertThat(call.path).isEqualTo(path)
        assertThat(call.queryParams).isEmpty()
        assertThat(call.body?.let(JsonParser::parseString)).isEqualTo(body?.let(JsonParser::parseString))
    }

    @Test
    fun `filing a template uses the account scope and explicit null removes the restriction`() = runTest {
        http.enqueue(response("""{"id":"t","team_id":"two","name":"NDA","status":"Ready","created_at":"2026-01-01"}"""))
        assertThat(teams.moveTemplate("t/x", " two ").teamId).isEqualTo("two")
        sent("PUT", "/accounts/account/templates/t%2Fx/team", """{"team_id":"two"}""")
        teams.moveTemplate("t", null, "other")
        sent("PUT", "/accounts/other/templates/t/team", """{"team_id":null}""")
    }

    @Test
    fun `list create and partial update preserve team scope`() = runTest {
        http.enqueue(response("[$team]"))
        assertThat(teams.list("other /").single().memberIds).containsExactly("user")
        sent("GET", "/accounts/other%20%2F/teams")
        http.enqueue(response(team))
        assertThat(teams.create(" Legal ", TeamVisibility.SENDER).id).isEqualTo("one")
        sent("POST", path, """{"name":"Legal","visibility":"sender"}""")
        http.enqueue(response(team))
        assertThat(teams.update(" one ", visibility = TeamVisibility.SENDER).visibility).isEqualTo(TeamVisibility.SENDER)
        sent("PUT", "$path/one", """{"visibility":"sender"}""")
        val name = "📚".repeat(64)
        http.enqueue(response(team))
        teams.create(name)
        sent("POST", path, """{"name":"$name"}""")
    }

    @Test
    fun `deletion distinguishes refuse move and remove visibility restriction`() = runTest {
        listOf(null to "", " a/b " to "?team_id=a%2Fb", "" to "?team_id=").forEach { (destination, query) ->
            http.enqueue(response("""{"deleted":true}"""))
            assertThat(teams.delete("one", destination)).isTrue()
            sent("DELETE", "$path/one$query")
        }
    }

    @Test
    fun `moves preserve explicit null and return the new filing`() = runTest {
        http.enqueue(response("""{"documents":3,"envelopes":1}"""))
        assertThat(teams.moveAll("one", null).documents).isEqualTo(3)
        sent("PUT", "$path/one/move", """{"team_id":null}""")
        http.enqueue(response("""{"id":"doc","team_id":"two","status":"uploaded","name":"Example.pdf"}"""))
        assertThat(teams.moveDocument("d/x", " two ").teamId).isEqualTo("two")
        sent("PUT", "/documents/d%2Fx/team", """{"team_id":"two"}""")
        http.enqueue(response("""{"id":"env","team_id":"two","name":"Example","documents":[]}"""))
        assertThat(teams.moveEnvelope("env", "two").teamId).isEqualTo("two")
        sent("PUT", "/accounts/account/envelopes/env/team", """{"team_id":"two"}""")
    }

    @Test
    fun `members and access flags use different endpoints and preserve false`() = runTest {
        http.enqueue(response("""{"team":$team,"credentials":[$access]}"""))
        val result = teams.addMembers("one", listOf(" user "))
        assertThat(result.credentials.single().apiKey).isFalse()
        assertThat(result.team.name).isEqualTo("Legal")
        sent("POST", "$path/one/members", """{"user_ids":["user"]}""")
        http.enqueue(response(team))
        teams.removeMember("one", "user/id")
        sent("DELETE", "$path/one/members/user%2Fid")
        http.enqueue(response(access))
        assertThat(teams.getCredentialReach("user").oauthGrants.single().workspaceWide).isTrue()
        sent("GET", "/accounts/account/members/user/credentials")
        http.enqueue(response(access))
        teams.updateCredentialReach("user", false, mapOf(" grant " to false))
        sent("PUT", "/accounts/account/members/user/credentials", """{"api_key":false,"oauth_grants":{"grant":false}}""")
    }

    @Test
    fun `template team is in the first request and does not change reusable options`() = runTest {
        val signers = listOf(TemplateSigner(" role ", id = " signer "))
        val options = CreateDocumentFromTemplateRequest(signers, idempotencyKey = "once")
        client.documents.createFromTemplate("template", options, " team ")
        sent("POST", "/accounts/account/templates/template/documents", """{"team_id":"team","signers":[{"role_id":"role","id":"signer"}]}""")
        assertThat(http.lastCall().idempotencyKey).isEqualTo("once")
        assertThat(http.callCount()).isOne()
        assertThat(options.teamId).isNull()
    }

    @Test
    fun `invalid team requests never send`() {
        val invalid = listOf<suspend () -> Unit>(
            { teams.create("a".repeat(65)) },
            { teams.create("a", "public") },
            { teams.update("one") },
            { teams.delete("one", " ") },
            { teams.moveAll("one", "") },
            { teams.moveEnvelope(" ", "team") },
            { teams.moveDocument("..", null) },
            { teams.addMembers("one", listOf("a", " a")) },
            { teams.removeMember("one", "") },
            { teams.updateCredentialReach("one") },
            { teams.updateCredentialReach("one", oauthGrants = mapOf(" " to false)) },
            { teams.updateCredentialReach("one", oauthGrants = mapOf("a" to true, " a" to false)) },
            { client.documents.upload("%PDF-1.4".toByteArray(), "file.pdf", teamId = " ") },
        )
        invalid.forEach { action -> assertThatThrownBy { runBlocking { action() } }.isInstanceOf(ValidationException::class.java) }
        assertThat(http.calls).isEmpty()
    }

    @Test
    fun `identity accepts a null profile and partial changes without leaking personal data`() = runTest {
        http.enqueue(response("""{"id":null,"address":{"line1":null}}"""))
        assertThat(client.workspaces.getIdentity("a/b").address!!.line1).isNull()
        sent("GET", "/accounts/a%2Fb/customer")
        val request = UpdateAccountIdentityRequest(
            taxpayerId = "AB123456000195",
            email = " owner@example.com ",
            address = AccountIdentityAddress(houseNumber = "123", postalCode = "00000-000"),
        )
        val body = """{"taxpayer_id":"AB123456000195","email":"owner@example.com","address":{"house_number":"123","postal_code":"00000-000"}}"""
        http.enqueue(response(body))
        val profile = client.workspaces.updateIdentity("a", request)
        sent("PUT", "/accounts/a/customer", body)
        assertThat(profile.taxpayerId).isEqualTo(request.taxpayerId)
        assertThat(profile.address).isEqualTo(request.address)
        assertThat("$request $profile ${profile.address}").doesNotContain("AB123", "owner@", "00000")
        listOf(UpdateAccountIdentityRequest(), UpdateAccountIdentityRequest(address = AccountIdentityAddress()), request.copy(email = "bad")).forEach {
            assertThatThrownBy { runBlocking { client.workspaces.updateIdentity("a", it) } }.isInstanceOf(ValidationException::class.java)
        }
        assertThat(http.callCount()).isEqualTo(2)
    }

    @Test
    fun `signer chooses language before verification on public transport`() = runTest {
        public.enqueue(response("""{"language":"en"}"""))
        assertThat(client.signerDocuments.setLanguage("a +/", "en-US")).isEqualTo(MessageLanguage.ENGLISH)
        assertThat(public.lastCall()).isEqualTo(MockApiHttpClient.Call("PUT", "/signers/language?signer-access-code=a%20%2B%2F", """{"language":"en"}"""))
        public.enqueue(response("""{"id":"signer","language":"pt-BR"}"""))
        assertThat(client.signerDocuments.self("code").language).isEqualTo(MessageLanguage.PORTUGUESE)
        assertThatThrownBy { runBlocking { client.signerDocuments.setLanguage("code", "xx") } }.isInstanceOf(ValidationException::class.java)
        assertThatThrownBy { runBlocking { client.signerDocuments.setLanguage(" ", "pt") } }.isInstanceOf(ValidationException::class.java)
        assertThat(public.callCount()).isEqualTo(2)
        assertThat(http.calls).isEmpty()
    }
}

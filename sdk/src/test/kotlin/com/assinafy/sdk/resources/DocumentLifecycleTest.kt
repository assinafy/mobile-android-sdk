package com.assinafy.sdk.resources

import com.assinafy.sdk.AssinafyClient
import com.assinafy.sdk.AssinafyClientConfig
import com.assinafy.sdk.ChoiceField
import com.assinafy.sdk.RetentionPeriod
import com.assinafy.sdk.exceptions.ApiException
import com.assinafy.sdk.exceptions.ValidationException
import com.assinafy.sdk.helper.MockApiHttpClient
import com.assinafy.sdk.helper.MockApiHttpClient.Call
import com.assinafy.sdk.http.HttpRawResponse
import com.assinafy.sdk.request.CreateAssignmentRequest
import com.assinafy.sdk.request.CreateFieldRequest
import com.assinafy.sdk.request.ListParams
import com.assinafy.sdk.request.SignerReference
import com.assinafy.sdk.request.UpdateFieldRequest
import com.assinafy.sdk.request.UpdateNotificationPreferencesRequest
import com.assinafy.sdk.request.UpdateWorkspaceRequest
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class DocumentLifecycleTest {
    private val http = MockApiHttpClient()
    private val public = MockApiHttpClient()
    private val client = AssinafyClient.create(AssinafyClientConfig(accountId = "acc"), http, public)
    private val policy = "/accounts/a%2Fb/document-retention"

    private fun response(data: String) = HttpRawResponse(200, """{"status":200,"data":$data}""", emptyMap())

    @Test
    fun `retention distinguishes no policy from an invalid period`() = runTest {
        http.enqueue(response("""{"period":null}"""))
        assertThat(client.workspaces.getDocumentRetention("a/b").period).isNull()
        assertThat(http.lastCall()).isEqualTo(Call("GET", policy))
        for (period in RetentionPeriod.ALL + null) {
            val body = """{"period":${period?.let { "\"$it\"" } ?: "null"}}"""
            http.enqueue(response(body))
            assertThat(client.workspaces.setDocumentRetention("a/b", period).period).isEqualTo(period)
            assertThat(http.lastCall()).isEqualTo(Call("PUT", policy, body))
        }
        assertThatThrownBy { runBlocking { client.workspaces.setDocumentRetention("a/b", "P1Y") } }
            .isInstanceOf(ValidationException::class.java)
        assertThat(http.callCount()).isEqualTo(7)
    }

    @Test
    fun `retention reads restores and keeps use distinct scoped paths`() = runTest {
        http.enqueue(response("""[{"id":"d","name":null,"hidden_on":"2027-01-08","erases_on":"2027-02-07"}]"""))
        val hidden = client.workspaces.listHiddenDocuments("a/b", ListParams(2, 5, sort = "name"))
        assertThat(hidden.data.single().erasesOn).isEqualTo("2027-02-07")
        assertThat(http.lastCall()).isEqualTo(Call("GET", "$policy/hidden", queryParams = mapOf("page" to 2, "per-page" to 5)))
        val kept = response("""{"deletes_on":null,"kept":true}""")
        http.enqueue(kept)
        assertThat(client.workspaces.restoreHiddenDocument("a/b", "d x").kept).isTrue()
        assertThat(http.lastCall()).isEqualTo(Call("PUT", "$policy/hidden/d%20x/restore"))
        http.enqueue(response("""{"deletes_on":"2027-01-08","kept":false}"""))
        assertThat(client.documents.getRetention("d x").deletesOn).isEqualTo("2027-01-08")
        assertThat(http.lastCall()).isEqualTo(Call("GET", "/documents/d%20x/retention"))
        http.enqueue(kept)
        assertThat(client.documents.keep("d x").kept).isTrue()
        assertThat(http.lastCall()).isEqualTo(Call("PUT", "/documents/d%20x/retention/keep"))
        http.enqueue(HttpRawResponse(410, """{"status":410}""", emptyMap()))
        assertThatThrownBy { runBlocking { client.workspaces.restoreHiddenDocument("a/b", "d") } }
            .isInstanceOf(ApiException::class.java)
        assertThat(public.calls).isEmpty()
    }

    @Test
    fun `signer projections omit workspace participants and send only the access code`() = runTest {
        public.enqueue(response("""{"id":"d","assignment":{"id":"a","items":[]}}"""))
        val signer = client.signerDocuments
        val assignment = requireNotNull(signer.details("d/x", "a+b").assignment)
        assertThat(assignment.signers).isEmpty()
        val query = "?signer-access-code=a%2Bb"
        assertThat(public.lastCall()).isEqualTo(Call("GET", "/documents/d%2Fx$query"))
        signer.downloadOriginal("d", "a+b")
        assertThat(public.lastCall()).isEqualTo(Call("GET_BINARY", "/documents/d/download/original$query"))
        signer.thumbnail("d", "a+b")
        assertThat(public.lastCall()).isEqualTo(Call("GET_BINARY", "/documents/d/thumbnail$query"))
        signer.downloadPage("d", "p/x", "a+b")
        assertThat(public.lastCall()).isEqualTo(Call("GET_BINARY", "/documents/d/pages/p%2Fx/download$query"))
        assertThat(http.calls).isEmpty()
    }

    @Test
    fun `scroll declaration is explicit and carried only by the signer transport`() = runTest {
        val request = CreateAssignmentRequest(signers = listOf(SignerReference.ofId("s"))).apply { requireScrollToEnd = true }
        client.assignments.create("d", request)
        assertThat(JsonParser.parseString(http.lastCall().body).asJsonObject["require_scroll_to_end"].asBoolean).isTrue()
        public.enqueue(response("""{"id":"d","require_scroll_to_end":true}"""))
        val signer = client.signerDocuments
        assertThat(signer.getAssignment("a+b", null, true, true, "d/2").requireScrollToEnd).isTrue()
        assertThat(public.lastCall()).isEqualTo(Call("GET", "/sign?signer-access-code=a%2Bb&expand=envelope%2Crequire_scroll_to_end&document_id=d%2F2"))
        signer.sign("d", "a", "code", emptyList(), scrolledToEnd = true)
        assertThat(public.lastCall()).isEqualTo(Call("POST", "/documents/d/assignments/a?signer-access-code=code&scrolled_to_end=true", "[]"))
        signer.signMultiple(listOf("d"), "code", scrolledToEnd = true)
        assertThat(public.lastCall()).isEqualTo(Call("PUT", "/signers/documents/sign-multiple?signer-access-code=code&scrolled_to_end=true", """{"document_ids":["d"]}"""))
        assertThat(http.callCount()).isOne()
    }

    @Test
    fun `choice labels survive normalization and updates`() = runTest {
        val field = """{"name":"Term","type":"choice","choices":["Mês","Ano"],"display":"radio"}"""
        http.enqueue(response(field))
        val request = CreateFieldRequest(" Term ", ChoiceField.TYPE).apply {
            choices = listOf("Mês", "Ano")
            display = ChoiceField.RADIO
        }
        val result = client.fields.create(request)
        assertThat(result.choices).isEqualTo(request.choices)
        assertThat(result.display).isEqualTo(ChoiceField.RADIO)
        assertThat(http.lastCall()).isEqualTo(Call("POST", "/accounts/acc/fields", field))
        client.fields.update("f", UpdateFieldRequest().apply { display = ChoiceField.MENU })
        assertThat(http.lastCall()).isEqualTo(Call("PUT", "/accounts/acc/fields/f", """{"display":"menu"}"""))
        for (label in listOf("", " X", "X ", "Ano", "a\nb", "a<b", "&amp;", "🍎", "A".repeat(101))) {
            request.choices = listOf("Ano", label)
            assertThatThrownBy { runBlocking { client.fields.create(request) } }.isInstanceOf(ValidationException::class.java)
        }
        assertThat(http.callCount()).isEqualTo(2)
    }

    @Test
    fun `explicit false is preserved in owner and personal preferences`() = runTest {
        http.enqueue(response("""{"require_mfa":false}"""))
        val account = client.workspaces.update("acc", UpdateWorkspaceRequest().apply { requireMfa = false })
        assertThat(account.requireMfa).isFalse()
        assertThat(http.lastCall()).isEqualTo(Call("PUT", "/accounts/acc", """{"require_mfa":false}"""))
        val options = """{"PlanLimitNear":false,"PlanLimitReached":true}"""
        http.enqueue(response(options))
        val result = client.users.updateNotificationPreferences(
            UpdateNotificationPreferencesRequest().apply {
                planLimitNear = false
                planLimitReached = true
            },
        )
        assertThat(result.planLimitNear).isFalse()
        assertThat(result.planLimitReached).isTrue()
        assertThat(http.lastCall()).isEqualTo(Call("PUT", "/users/self/notification-preferences", options))
    }

    @Test
    fun `document projections renders and tag usage are opt in`() = runTest {
        http.enqueue(response("""[{"id":"d","awaiting_certification":true}]"""))
        assertThat(client.documents.search(ListParams(), expandAwaitingCertification = true).data.single().awaitingCertification).isTrue()
        assertThat(http.lastCall()).isEqualTo(Call("GET", "/accounts/acc/documents/search", queryParams = mapOf("expand" to "awaiting_certification")))
        client.documents.thumbnail("d", true)
        assertThat(http.lastCall()).isEqualTo(Call("GET_BINARY", "/documents/d/thumbnail?artifact=certificated"))
        client.documents.downloadPage("d", "p", true)
        assertThat(http.lastCall()).isEqualTo(Call("GET_BINARY", "/documents/d/pages/p/download?artifact=certificated"))
        client.contracts.related("d", expandDocument = true)
        assertThat(http.lastCall()).isEqualTo(Call("GET", "/accounts/acc/documents/d/contract/related", queryParams = mapOf("expand" to "document")))
        http.enqueue(response("""[{"id":"tag","in_use":true,"documents_count":2}]"""))
        assertThat(client.tags.list(expandUsage = true).single().documentsCount).isEqualTo(2)
        assertThat(http.lastCall().queryParams).containsEntry("expand", "in_use,documents_count,templates_count,default_for_templates_count")
    }
}

package com.assinafy.sdk.resources

import com.assinafy.sdk.AssignmentMethod
import com.assinafy.sdk.NoOpLogger
import com.assinafy.sdk.ParticipantRole
import com.assinafy.sdk.exceptions.ValidationException
import com.assinafy.sdk.helper.MockApiHttpClient
import com.assinafy.sdk.http.HttpRawResponse
import com.assinafy.sdk.models.WebhookDispatch
import com.assinafy.sdk.oauth.OAuthConfig
import com.assinafy.sdk.oauth.OAuthException
import com.assinafy.sdk.request.ApproverReference
import com.assinafy.sdk.request.AssignmentEntry
import com.assinafy.sdk.request.AssignmentFieldPlacement
import com.assinafy.sdk.request.ChangePasswordRequest
import com.assinafy.sdk.request.CreateAssignmentRequest
import com.assinafy.sdk.request.CreateDocumentFromTemplateRequest
import com.assinafy.sdk.request.CreateFieldRequest
import com.assinafy.sdk.request.CreateSignerRequest
import com.assinafy.sdk.request.CreateWebhookEndpointRequest
import com.assinafy.sdk.request.CreateWorkspaceRequest
import com.assinafy.sdk.request.DisplaySettings
import com.assinafy.sdk.request.ListParams
import com.assinafy.sdk.request.ResetPasswordRequest
import com.assinafy.sdk.request.SignAssignmentItemRequest
import com.assinafy.sdk.request.SignerReference
import com.assinafy.sdk.request.TemplateEditorField
import com.assinafy.sdk.request.TemplateSigner
import com.assinafy.sdk.request.UpdateFieldRequest
import com.assinafy.sdk.request.UpdateWorkspaceRequest
import com.assinafy.sdk.request.WebhookDispatchParams
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class RequestCoverageTest {
    private val mock = MockApiHttpClient()

    private fun reply(data: String, status: Int = 200) = mock.enqueue(HttpRawResponse(status, """{"status":$status,"data":$data}""", emptyMap()))

    private fun assertBody(json: String) =
        assertThat(JsonParser.parseString(mock.lastCall().body)).isEqualTo(JsonParser.parseString(json))

    private fun assertRejected(action: suspend () -> Unit) {
        val before = mock.callCount()
        assertThatThrownBy { runBlocking { action() } }.isInstanceOf(ValidationException::class.java)
        assertThat(mock.callCount()).isEqualTo(before)
    }

    private val filters = ListParams(2, 10, "term", "-name", "pending_signature", AssignmentMethod.COLLECT, listOf("t1", "t2"), "env")
    private val filterQuery = mapOf(
        "envelope_id" to "env",
        "page" to 2,
        "per-page" to 10,
        "search" to "term",
        "sort" to "-name",
        "status" to "pending_signature",
        "method" to "collect",
        "tags" to "t1,t2",
    )

    @Test
    fun `lists send every filter their endpoint documents`() = runTest {
        repeat(8) { reply("[]") }
        DocumentResource(mock, "acc").search(filters)
        assertThat(mock.lastCall().queryParams).isEqualTo(filterQuery)

        val signers = SignerResource(mock, "acc")
        signers.listDocumentsAsWorkspace("s1", filters)
        assertThat(mock.lastCall().queryParams).isEqualTo(filterQuery)
        signers.searchDocumentsAsWorkspace("s1", filters)
        assertThat(mock.lastCall().queryParams).isEqualTo(filterQuery)
        signers.list(filters)
        assertThat(mock.lastCall().queryParams).isEqualTo(filterQuery - setOf("envelope_id", "status", "method", "tags"))

        val own = SignerDocumentResource(mock)
        val query = "?signer-access-code=code&envelope_id=env&page=2&per-page=10&search=term&sort=-name&status=pending_signature&method=collect"
        own.list("s1", "code", filters)
        assertThat(mock.lastCall().path).isEqualTo("/signers/s1/documents$query")
        own.search("s1", "code", filters)
        assertThat(mock.lastCall().path).isEqualTo("/signers/s1/documents/search$query")

        TagResource(mock, "acc").list(filters, expandUsage = true)
        assertThat(mock.lastCall().queryParams).isEqualTo(
            mapOf("page" to 2, "per-page" to 10, "search" to "term", "sort" to "-name", "expand" to "in_use,documents_count,templates_count,default_for_templates_count"),
        )
        WebhookResource(mock, "acc").listDispatches(WebhookDispatchParams(page = 1).apply { sort = "-created_at" })
        assertThat(mock.lastCall().queryParams).isEqualTo(mapOf("sort" to "-created_at", "page" to 1))
    }

    @Test
    fun `expansions are opt-in`() = runTest {
        repeat(4) { reply("[]") }
        val templates = TemplateResource(mock, "acc")
        templates.list()
        assertThat(mock.lastCall().queryParams).isEmpty()
        templates.list(ListParams(), expandDefaultDocumentTags = true)
        assertThat(mock.lastCall().queryParams).isEqualTo(mapOf("expand" to "default_document_tags"))
        val documents = DocumentResource(mock, "acc")
        documents.listTags("doc")
        assertThat(mock.lastCall().queryParams).isEmpty()
        documents.listTags("doc", expandUsage = true)
        assertThat(mock.lastCall().queryParams).containsOnlyKeys("expand")
    }

    @Test
    fun `creates send the idempotency key as a header and never in the body`() = runTest {
        reply("[]")
        reply("""{"id":"s1","full_name":"Example"}""")
        SignerResource(mock, "acc").create(CreateSignerRequest("Example", "person@example.com").apply { idempotencyKey = "key-1" })
        assertThat(mock.lastCall().path).isEqualTo("/accounts/acc/signers")
        assertBody("""{"full_name":"Example","email":"person@example.com"}""")
        assertThat(mock.lastCall().idempotencyKey).isEqualTo("key-1")

        FieldResource(mock, "acc").create(
            CreateFieldRequest("Role", "text").apply {
                idempotencyKey = "key-2"
                isActive = false
            },
        )
        assertBody("""{"name":"Role","type":"text","is_active":false}""")
        assertThat(mock.lastCall().idempotencyKey).isEqualTo("key-2")

        TagResource(mock, "acc").create("Legal", "#2072b9", "key-3", null)
        assertBody("""{"name":"Legal","color":"2072b9"}""")
        assertThat(mock.lastCall().idempotencyKey).isEqualTo("key-3")

        reply("""{"id":"t1","name":"Legal","visibility":"team"}""")
        TeamResource(mock, "acc", NoOpLogger).create("Legal", null, "key-4", null)
        assertThat(mock.lastCall().path).isEqualTo("/accounts/acc/teams")
        assertThat(mock.lastCall().idempotencyKey).isEqualTo("key-4")

        WorkspaceResource(mock).create(CreateWorkspaceRequest("Acme").apply { idempotencyKey = "key-5" })
        assertBody("""{"name":"Acme"}""")
        assertThat(mock.lastCall().idempotencyKey).isEqualTo("key-5")

        reply("""{"id":"doc"}""")
        DocumentResource(mock, "acc").upload("%PDF-1.4".toByteArray(), "a.pdf", "team", "key-6", null)
        assertThat(mock.lastCall()).isEqualTo(MockApiHttpClient.Call("POST_DOCUMENT", "/accounts/acc/documents", "team", idempotencyKey = "key-6"))

        assertRejected { TagResource(mock, "acc").create("Legal", null, " ", null) }
        assertRejected { DocumentResource(mock, "acc").upload("%PDF-1.4".toByteArray(), "a.pdf", null, "\n", null) }
    }

    @Test
    fun `signing and editor values keep their JSON types`() = runTest {
        reply("{}")
        SignerDocumentResource(mock).sign(
            "doc",
            "assignment",
            "code",
            listOf(
                SignAssignmentItemRequest("i1", "f1", "p1", "Text"),
                SignAssignmentItemRequest("i2", "f2", "p1", true),
                SignAssignmentItemRequest("i3", "f3", "p1", 12.5),
                SignAssignmentItemRequest("i4", "f4", "p1", "").apply { jsonValue = null },
            ),
        )
        assertBody(
            """[{"itemId":"i1","fieldId":"f1","pageId":"p1","value":"Text"},{"itemId":"i2","fieldId":"f2","pageId":"p1","value":true},
            {"itemId":"i3","fieldId":"f3","pageId":"p1","value":12.5},{"itemId":"i4","fieldId":"f4","pageId":"p1"}]""",
        )

        val options = CreateDocumentFromTemplateRequest(
            listOf(TemplateSigner("role", id = "s1")),
            editorFields = listOf(TemplateEditorField("f1", "Text"), TemplateEditorField("f2", 3), TemplateEditorField.ticked("f3")),
        )
        reply("""{"id":"doc"}""")
        DocumentResource(mock, "acc").createFromTemplate("template", options, null)
        assertBody("""{"signers":[{"role_id":"role","id":"s1"}],"editor_fields":[{"field_id":"f1","value":"Text"},{"field_id":"f2","value":3},{"field_id":"f3","value":true}]}""")
    }

    @Test
    fun `template pricing sends steps and embedding and inline signers need a name`() = runTest {
        val documents = DocumentResource(mock, "acc")
        documents.estimateCostFromTemplate("template", listOf(TemplateSigner("role", step = 1, embedded = true)))
        assertBody("""{"signers":[{"role_id":"role","step":1,"embedded":true}]}""")
        assertRejected { documents.estimateCostFromTemplate("template", listOf(TemplateSigner("role", verificationMethod = "DigitalCertificate", embedded = true))) }
        assertRejected { documents.createFromTemplate("template", listOf(TemplateSigner("role", email = "person@example.com"))) }
    }

    @Test
    fun `assignment pricing is lighter than creation`() = runTest {
        val assignments = AssignmentResource(mock, "acc")
        val collect = CreateAssignmentRequest(AssignmentMethod.COLLECT, listOf(SignerReference.ofId("s1")))
        assignments.estimateCost("doc", collect)
        assertBody("""{"method":"collect","signers":[{"id":"s1"}]}""")
        assertRejected { assignments.create("doc", collect) }
        assertRejected { assignments.create("doc", collect.copy(entries = listOf(AssignmentEntry("page", listOf(AssignmentFieldPlacement("s1", "f1")))))) }

        val reviewed = CreateAssignmentRequest(signers = listOf(SignerReference.ofId("s1"), SignerReference(verificationMethod = "Email")))
            .apply { approvers = listOf(ApproverReference("a1")) }
        assignments.estimateCost("doc", reviewed)
        assertBody("""{"method":"virtual","signers":[{"id":"s1"},{"verification_method":"Email"}],"approvers":[{"id":"a1","verification_method":"Email"}]}""")
        assertRejected { assignments.create("doc", reviewed) }
        assertRejected { assignments.estimateCost("doc", reviewed.copy(signers = listOf(SignerReference(verificationMethod = "Email"))).apply { approvers = reviewed.approvers }) }

        val placed = listOf(AssignmentEntry("page", listOf(AssignmentFieldPlacement("s1", "f1", DisplaySettings(1f, 1f, 1f, 1f, 12f)))))
        val inferred = collect.copy(signers = emptyList(), entries = placed)
        assertRejected { assignments.create("doc", inferred.copy().apply { approvers = reviewed.approvers }) }
        assertRejected { assignments.schedule("doc", inferred, System.currentTimeMillis() / 1_000 + 7_200) }
    }

    @Test
    fun `field updates and workspace colors send their full contract`() = runTest {
        FieldResource(mock, "acc").update(
            "f1",
            UpdateFieldRequest().apply {
                type = "email"
                isRequired = true
            },
        )
        assertBody("""{"type":"email","is_required":true}""")
        val workspaces = WorkspaceResource(mock)
        workspaces.update("acc", UpdateWorkspaceRequest(primaryColor = "2072b9").apply { clearSecondaryColor = true })
        assertBody("""{"primary_color":"2072b9","secondary_color":null}""")
        assertRejected { workspaces.update("acc", UpdateWorkspaceRequest(primaryColor = "2072b9").apply { clearPrimaryColor = true }) }
    }

    @Test
    fun `a password change exposes the replacement login token without printing it`() = runTest {
        val authentication = AuthenticationResource(mock, publicHttp = mock)
        val request = ChangePasswordRequest("person@example.com", "old-secret", "new-secret")
        reply("""{"email":"person@example.com","access_token":"next-token"}""")
        val changed = authentication.changePassword(request)
        assertThat(changed.accessToken).isEqualTo("next-token")
        assertThat(changed.toString()).doesNotContain("next-token")
        reply("""{"email":"person@example.com"}""")
        assertThat(authentication.changePassword(request).accessToken).isNull()
        assertRejected { authentication.resetPassword(ResetPasswordRequest("person@example.com", "new-secret")) }
    }

    @Test
    fun `webhook reads accept null fields and rejected URLs stay out of errors`() = runTest {
        val webhooks = WebhookResource(mock, "acc")
        reply("""[{"id":"e1","url":null}]""")
        assertThat(webhooks.listEndpoints().single().url).isNull()
        reply("""[{"id":"d1","event":null}]""")
        val dispatches: List<WebhookDispatch> = webhooks.listDispatches(WebhookDispatchParams()).data
        assertThat(dispatches.single().event).isNull()
        val thrown = runCatching { webhooks.listEndpoints(null, "https://user:secret@example.test/hook") }.exceptionOrNull() as ValidationException
        assertThat("${thrown.message}${thrown.errors}${thrown.context}").doesNotContain("secret")
    }

    @Test
    fun `userinfo refusals explain the token and a missing lifetime keeps the default`() = runTest {
        val oauth = OAuthResource(mock, mock, OAuthConfig("client", "https://app.example.test/callback", listOf("openid")))
        mock.enqueue(HttpRawResponse(401, """{"status":401,"data":null,"message":"Invalid credentials."}""", mapOf("www-authenticate" to "Bearer resource_metadata=\"https://example.test\"")))
        val expired = runCatching { oauth.userInfo() }.exceptionOrNull() as OAuthException
        assertThat(expired.error).isEqualTo(OAuthException.INVALID_TOKEN)
        assertThat(expired.errorDescription).isEqualTo("Invalid credentials.")
        mock.enqueue(HttpRawResponse(403, """{"status":403,"message":"Requires openid","code":"InsufficientScope"}""", emptyMap()))
        val scope = runCatching { oauth.userInfo() }.exceptionOrNull() as OAuthException
        assertThat(scope.error).isEqualTo(OAuthException.INSUFFICIENT_SCOPE)
        assertThat(scope.errorDescription).isEqualTo("Requires openid")

        mock.enqueue(HttpRawResponse(200, """{"access_token":"token","token_type":"Bearer","refresh_token":"next"}""", emptyMap()))
        assertThat(oauth.refresh("previous").expiresIn).isEqualTo(3_600)
    }

    @Test
    fun `listing tags without paging parameters returns every page`() = runTest {
        fun page(id: String) = mock.enqueue(HttpRawResponse(200, """{"status":200,"data":[{"id":"$id","name":"$id"}]}""", mapOf("X-Pagination-Page-Count" to "2")))
        page("t1")
        page("t2")
        val tags = TagResource(mock, "acc")
        assertThat(tags.list(search = "t").map { it.id }).containsExactly("t1", "t2")
        assertThat(mock.callCount()).isEqualTo(2)
        assertThat(mock.lastCall().queryParams).isEqualTo(mapOf("page" to 2, "per-page" to 50, "search" to "t"))
        reply("[]")
        assertThat(tags.list(expandUsage = true)).isEmpty()
        assertThat(mock.callCount()).isEqualTo(3)
    }

    @Test
    fun `webhook delivery ranges accept unbounded zero limits`() = runTest {
        val webhooks = WebhookResource(mock, "acc")
        reply("[]")
        webhooks.listDispatches(WebhookDispatchParams(from = 1_700_000_000, to = 0))
        assertThat(mock.lastCall().queryParams).isEqualTo(mapOf("from" to 1_700_000_000L, "to" to 0L))
        assertRejected { webhooks.listDispatches(WebhookDispatchParams(from = 2, to = 1)) }
    }

    @Test
    fun `new webhook endpoints need HTTPS and new passwords six characters`() {
        val webhooks = WebhookResource(mock, "acc")
        assertRejected { webhooks.createEndpoint(CreateWebhookEndpointRequest("http://example.test/hook", "ops@example.test", listOf("document_ready"))) }
        val authentication = AuthenticationResource(mock, publicHttp = mock)
        assertRejected { authentication.changePassword(ChangePasswordRequest("person@example.com", "old-secret", "12345")) }
        assertRejected { authentication.resetPassword(ResetPasswordRequest("person@example.com", "12345", "token")) }
    }

    @Test
    fun `scheduling tolerates a device clock that is minutes off`() = runTest {
        val assignments = AssignmentResource(mock, "acc")
        val request = CreateAssignmentRequest(signers = listOf(SignerReference.ofId("s1")))
        val now = System.currentTimeMillis() / 1_000
        reply("""{"id":"send"}""")
        assignments.schedule("doc", request, now + 3_300)
        assertRejected { assignments.schedule("doc", request, now + 1_800) }
        assertRejected { assignments.schedule("doc", request, now + 91 * 86_400) }
    }

    @Test
    fun `the current signer exposes the approver role and handoff permission`() = runTest {
        val documents = SignerDocumentResource(mock)
        reply("""{"id":"doc","current_signer":{"id":"s1","role":"approver"}}""")
        val approver = documents.getAssignment("code").currentSigner!!
        assertThat(approver.role).isEqualTo(ParticipantRole.APPROVER)
        assertThat(approver.allowHandoff).isNull()
        reply("""{"id":"doc","current_signer":{"id":"s1","allow_handoff":true}}""")
        assertThat(documents.getAssignment("code").currentSigner!!.allowHandoff).isTrue()
    }
}

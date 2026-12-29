package com.assinafy.sdk.resources

import com.assinafy.sdk.ApiErrorCode
import com.assinafy.sdk.AssignmentMethod
import com.assinafy.sdk.AssinafyClient
import com.assinafy.sdk.AssinafyClientConfig
import com.assinafy.sdk.ParticipantRole
import com.assinafy.sdk.SignerCapacity
import com.assinafy.sdk.VerificationMethod
import com.assinafy.sdk.exceptions.ApiException
import com.assinafy.sdk.exceptions.ValidationException
import com.assinafy.sdk.helper.MockApiHttpClient
import com.assinafy.sdk.http.HttpRawResponse
import com.assinafy.sdk.request.ApproverReference
import com.assinafy.sdk.request.AssignmentEntry
import com.assinafy.sdk.request.AssignmentFieldPlacement
import com.assinafy.sdk.request.CreateAssignmentRequest
import com.assinafy.sdk.request.CreateDocumentFromTemplateRequest
import com.assinafy.sdk.request.CreateEnvelopeRequest
import com.assinafy.sdk.request.DisplaySettings
import com.assinafy.sdk.request.EnvelopeDocumentRequest
import com.assinafy.sdk.request.HandoffRequest
import com.assinafy.sdk.request.ReplaceSignerRequest
import com.assinafy.sdk.request.SignerReference
import com.assinafy.sdk.request.TemplateSigner
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class SigningWorkflowTest {
    private val account = MockApiHttpClient()
    private val public = MockApiHttpClient()
    private val sdk = AssinafyClient.create(AssinafyClientConfig(apiKey = "test", accountId = "account"), account, public)
    private val preview = """{"documents":[{"id":"b","name":"First"},{"id":"a","name":"Second"}],"channels":["Email"],"credits":0.45}"""
    private val transfer = HandoffRequest(listOf(" b ", "a"), " Recipient ", " Move ", " new@example.com ")
    private val replace = ReplaceSignerRequest(listOf("b", " a "), " next ", " Move ", BigDecimal.ZERO)
    private val first = SignerReference("contact", signAs = SignerCapacity.SIGN)
    private val second = first.copy(signAs = SignerCapacity.WITNESS)

    private fun ok(data: String) = HttpRawResponse(200, """{"status":200,"data":$data}""", emptyMap())

    private fun assertCall(client: MockApiHttpClient, method: String, path: String, body: String? = null) {
        val call = client.lastCall()
        assertThat(call.method).isEqualTo(method)
        assertThat(call.path).isEqualTo(path)
        assertThat(call.queryParams).isEmpty()
        assertThat(call.body?.let(JsonParser::parseString)).isEqualTo(body?.let(JsonParser::parseString))
    }

    private val box = DisplaySettings(1f, 1f, 1f, 1f, 12f)
    private val boxJson = """{"left":1,"top":1,"width":1,"height":1,"fontSize":12}"""

    @Test
    fun `missing signature stops signing until the signer explicitly uploads and signs again`() = runTest {
        val path = "/documents/doc/assignments/assignment?signer-access-code=code"
        public.enqueue(HttpRawResponse(400, """{"status":400,"code":"SignatureMissing","message":"Missing image"}""", emptyMap()))
        val error = runCatching { sdk.signerDocuments.sign("doc", "assignment", "code", emptyList()) }.exceptionOrNull()
        assertThat((error as ApiException).code).isEqualTo(ApiErrorCode.SIGNATURE_MISSING)
        assertCall(public, "POST", path, "[]")
        assertThat(public.calls).hasSize(1)
        public.enqueue(ok("[]"))
        sdk.signerDocuments.uploadSignature("code", byteArrayOf(1))
        assertThat(public.lastCall()).isEqualTo(MockApiHttpClient.Call("POST_SIGNATURE", "/signature?signer-access-code=code&type=signature", "image/png"))
        public.enqueue(ok("""{"id":"assignment","method":"virtual"}"""))
        assertThat(sdk.signerDocuments.sign("doc", "assignment", "code", emptyList())["id"]).isEqualTo("assignment")
        assertCall(public, "POST", path, "[]")
        assertThat(account.calls).isEmpty()
    }

    @Test
    fun `reviewers approve without a signature or an implied scroll declaration`() = runTest {
        public.enqueue(ok("""{"role":"approver","handoff":null}"""))
        val workflow = sdk.signerDocuments.getWorkflow("code+/")
        assertCall(public, "GET", "/signers/workflow?signer-access-code=code%2B%2F")
        assertThat(workflow.role).isEqualTo(ParticipantRole.APPROVER)
        assertThat(workflow.handoff).isNull()
        public.enqueue(ok("[]"))
        sdk.signerDocuments.approve("code+/")
        assertCall(public, "POST", "/signers/approve?signer-access-code=code%2B%2F")
        for (flag in listOf(false, true)) {
            sdk.signerDocuments.approve("code", flag)
            assertCall(public, "POST", "/signers/approve?signer-access-code=code", """{"scrolled_to_end":$flag}""")
        }
        assertThat(account.calls).isEmpty()
    }

    @Test
    fun `handoff uses the signer transport and preserves preview order for either channel`() = runTest {
        public.enqueue(ok("""{"role":"signer","handoff":$preview}"""))
        val workflow = sdk.signerDocuments.getWorkflow("code")
        assertThat(workflow.role).isEqualTo(ParticipantRole.SIGNER)
        assertThat(workflow.handoff!!.documents.map { it.id }).containsExactly("b", "a")
        public.enqueue(ok("[]"))
        sdk.signerDocuments.handoff("code+/", transfer)
        assertCall(public, "POST", "/signers/handoff?signer-access-code=code%2B%2F", """{"document_ids":["b","a"],"full_name":"Recipient","reason":"Move","email":"new@example.com"}""")
        sdk.signerDocuments.handoff("other", transfer.copy(email = null, whatsappPhoneNumber = " +5511999990000 "))
        assertCall(public, "POST", "/signers/handoff?signer-access-code=other", """{"document_ids":["b","a"],"full_name":"Recipient","reason":"Move","whatsapp_phone_number":"+5511999990000"}""")
        assertThat(transfer.toString()).doesNotContain("new@example.com", "Recipient", "Move")
        assertThat(account.calls).isEmpty()
    }

    @Test
    fun `sender replacement uses authenticated preview and never retries conflicts`() = runTest {
        val path = "/documents/doc%2F1/signers/old%2B1/replacement"
        account.enqueue(ok(preview))
        val result = sdk.assignments.previewReplacement(" doc/1 ", "old+1")
        assertCall(account, "GET", path)
        assertThat(result.documents.map { it.name }).containsExactly("First", "Second")
        assertThat(result.channels).containsExactly("Email")
        assertThat(result.credits).isEqualByComparingTo("0.45")
        account.enqueue(ok("[]"))
        sdk.assignments.replaceSigner("doc/1", "old+1", replace)
        assertCall(account, "POST", path, """{"document_ids":["b","a"],"signer_id":"next","reason":"Move","max_total_credits":0}""")
        account.enqueue(HttpRawResponse(409, """{"status":409,"message":"Changed"}""", emptyMap()))
        assertThatThrownBy { runBlocking { sdk.assignments.replaceSigner("doc/1", "old+1", replace) } }
            .isInstanceOf(ApiException::class.java).hasFieldOrPropertyWithValue("statusCode", 409)
        assertThat(account.calls).hasSize(3)
        assertThat(public.calls).isEmpty()
    }

    @Test
    fun `invalid workflow requests fail before transport`() {
        val long = "😀".repeat(256)
        listOf<suspend () -> Unit>(
            { sdk.signerDocuments.getWorkflow(" ") },
            { sdk.signerDocuments.approve("") },
            { sdk.signerDocuments.handoff(" ", transfer) },
            { sdk.signerDocuments.handoff("code", transfer.copy(fullName = " ")) },
            { sdk.signerDocuments.handoff("code", transfer.copy(email = "invalid")) },
            { sdk.signerDocuments.handoff("code", transfer.copy(email = null)) },
            { sdk.signerDocuments.handoff("code", transfer.copy(reason = long)) },
            { sdk.signerDocuments.handoff("code", transfer.copy(documentIds = listOf("a", " a"))) },
            { sdk.assignments.previewReplacement(" ", "s") },
            { sdk.assignments.replaceSigner("a", "..", replace) },
            { sdk.assignments.replaceSigner("a", "next", replace) },
            { sdk.assignments.replaceSigner("a", "s", replace.copy(documentIds = emptyList())) },
            { sdk.assignments.replaceSigner("a", "s", replace.copy(reason = " ")) },
            { sdk.assignments.replaceSigner("a", "s", replace.copy(maxTotalCredits = BigDecimal("-0.01"))) },
        ).forEach { action ->
            assertThatThrownBy { runBlocking { action() } }.isInstanceOf(ValidationException::class.java)
        }
        assertThat(account.calls).isEmpty()
        assertThat(public.calls).isEmpty()
    }

    @Test
    fun `two capacities and paid options survive pricing creation and scheduling`() = runTest {
        val request = CreateAssignmentRequest(signers = listOf(first, second)).apply {
            approvers = listOf(ApproverReference(" review "), ApproverReference("other", VerificationMethod.WHATSAPP))
            allowHandoff = true
        }
        val body = """{"method":"virtual","signers":[{"id":"contact","sign_as":"Sign"},{"id":"contact","sign_as":"Witness"}],"approvers":[{"id":"review","verification_method":"Email"},{"id":"other","verification_method":"Whatsapp"}],"allow_handoff":true}"""
        sdk.assignments.estimateCost("doc", request)
        assertCall(account, "POST", "/documents/doc/assignments/estimate-cost", body)
        sdk.assignments.create("doc", request)
        assertCall(account, "POST", "/documents/doc/assignments", body)
        val sendAt = System.currentTimeMillis() / 1000 + 7200
        sdk.assignments.schedule("doc", request, sendAt)
        assertCall(account, "POST", "/documents/doc/scheduled-sends", body.dropLast(1) + ""","send_at":$sendAt}""")
    }

    @Test
    fun `only immediate assignment creation uses a key and pricing omits the image requirement`() = runTest {
        val request = CreateAssignmentRequest(signers = listOf(first)).apply {
            idempotencyKey = "assignment-1"
            requireSignatureImage = true
        }
        val body = """{"method":"virtual","signers":[{"id":"contact","sign_as":"Sign"}]}"""
        sdk.assignments.estimateCost("doc", request)
        assertCall(account, "POST", "/documents/doc/assignments/estimate-cost", body)
        assertThat(account.lastCall().idempotencyKey).isNull()
        sdk.assignments.create("doc", request)
        assertCall(account, "POST", "/documents/doc/assignments", body.dropLast(1) + ""","require_signature_image":true}""")
        assertThat(account.lastCall().idempotencyKey).isEqualTo("assignment-1")
        request.idempotencyKey = "new\nheader"
        assertThatThrownBy { runBlocking { sdk.assignments.create("doc", request) } }.isInstanceOf(ValidationException::class.java)
        assertThat(account.calls).hasSize(2)
    }

    @Test
    fun `template signature image settings survive role normalization and stay separate from identity during pricing`() = runTest {
        val roles = listOf(TemplateSigner(" role ", id = " contact "))
        val options = CreateDocumentFromTemplateRequest(roles, idempotencyKey = "once").apply { requireSignatureImage = false }
        val path = "/accounts/account/templates/template/documents"
        sdk.documents.estimateCostFromTemplate("template", options)
        assertCall(account, "POST", "$path/estimate-cost", """{"signers":[{"role_id":"role"}],"require_signature_image":false}""")
        assertThat(account.lastCall().idempotencyKey).isNull()
        sdk.documents.createFromTemplate("template", roles, options)
        assertCall(account, "POST", path, """{"signers":[{"role_id":"role","id":"contact"}],"require_signature_image":false}""")
        assertThat(account.lastCall().idempotencyKey).isEqualTo("once")
        options.requireSignatureImage = true
        sdk.documents.createFromTemplate("template", options, " team ")
        assertCall(account, "POST", path, """{"signers":[{"role_id":"role","id":"contact"}],"require_signature_image":true,"team_id":"team"}""")
    }

    @Test
    fun `signer privacy reaches every creation pricing and scheduling body`() = runTest {
        val privacy = ""","hide_signers":true,"hide_signer_count":true}"""
        val assignment = CreateAssignmentRequest(signers = listOf(SignerReference.ofId("contact"))).apply {
            hideSigners = true
            hideSignerCount = true
        }
        val body = """{"method":"virtual","signers":[{"id":"contact"}]""" + privacy
        account.enqueue(ok("""{"id":"assignment","hide_signers":true,"items":[{"id":"item","field_name":"Role"}]}"""))
        val created = sdk.assignments.create("doc", assignment)
        assertCall(account, "POST", "/documents/doc/assignments", body)
        assertThat(created.hideSigners).isTrue()
        assertThat(created.hideSignerCount).isNull()
        assertThat(created.items!!.single().fieldName).isEqualTo("Role")
        sdk.assignments.estimateCost("doc", assignment)
        assertCall(account, "POST", "/documents/doc/assignments/estimate-cost", body)
        val sendAt = System.currentTimeMillis() / 1000 + 7200
        sdk.assignments.schedule("doc", assignment, sendAt)
        assertCall(account, "POST", "/documents/doc/scheduled-sends", body.dropLast(1) + ""","send_at":$sendAt}""")

        val envelope = CreateEnvelopeRequest("Example", assignment.signers, listOf(EnvelopeDocumentRequest("doc", listOf("contact")))).apply {
            hideSigners = true
            hideSignerCount = true
        }
        val envelopeBody = """{"name":"Example","signers":[{"id":"contact"}],"documents":[{"id":"doc","signer_ids":["contact"],"method":"virtual"}]""" + privacy
        sdk.envelopes.estimateCost(envelope)
        assertCall(account, "POST", "/accounts/account/envelopes/estimate-cost", envelopeBody)
        sdk.envelopes.create(envelope)
        assertCall(account, "POST", "/accounts/account/envelopes", envelopeBody)

        val template = CreateDocumentFromTemplateRequest(listOf(TemplateSigner("role", id = "contact"))).apply {
            hideSigners = true
            hideSignerCount = true
        }
        val path = "/accounts/account/templates/template/documents"
        sdk.documents.estimateCostFromTemplate("template", template)
        assertCall(account, "POST", "$path/estimate-cost", """{"signers":[{"role_id":"role"}]""" + privacy)
        sdk.documents.createFromTemplate("template", template.signers, template)
        assertCall(account, "POST", path, """{"signers":[{"role_id":"role","id":"contact"}]""" + privacy)
    }

    @Test
    fun `invalid signer privacy fails before transport`() {
        val certificate = SignerReference.withDigitalCertificate("contact")
        val signer = SignerReference.ofId("contact")
        val documents = listOf(EnvelopeDocumentRequest("doc", listOf("contact")))
        val template = CreateDocumentFromTemplateRequest(listOf(TemplateSigner("role", id = "contact"))).apply { hideSignerCount = true }
        listOf<suspend () -> Unit>(
            { sdk.assignments.create("doc", CreateAssignmentRequest(signers = listOf(signer)).apply { hideSignerCount = true }) },
            { sdk.assignments.create("doc", CreateAssignmentRequest(signers = listOf(certificate)).apply { hideSigners = true }) },
            { sdk.envelopes.create(CreateEnvelopeRequest("Example", listOf(signer), documents).apply { hideSignerCount = true }) },
            { sdk.envelopes.create(CreateEnvelopeRequest("Example", listOf(certificate), documents).apply { hideSigners = true }) },
            { sdk.documents.createFromTemplate("template", template, teamId = null) },
            { sdk.documents.estimateCostFromTemplate("template", template) },
        ).forEach { action ->
            assertThatThrownBy { runBlocking { action() } }.isInstanceOf(ValidationException::class.java)
        }
        assertThat(account.calls).isEmpty()
    }

    @Test
    fun `per-document field names and requirements survive placement normalization`() = runTest {
        val field = AssignmentFieldPlacement(" contact ", " field ", box).apply {
            fieldName = "Role"
            fieldRequired = false
        }
        val request = CreateAssignmentRequest(AssignmentMethod.COLLECT, listOf(SignerReference.ofId("contact")), entries = listOf(AssignmentEntry("page", listOf(field))))
        val body = """{"method":"collect","signers":[{"id":"contact"}],"entries":[{"page_id":"page","fields":[{"signer_id":"contact","field_id":"field","display_settings":$boxJson,"field_name":"Role","field_required":false}]}]}"""
        sdk.assignments.create("doc", request)
        assertCall(account, "POST", "/documents/doc/assignments", body)
        sdk.assignments.estimateCost("doc", request)
        assertCall(account, "POST", "/documents/doc/assignments/estimate-cost", body)
        field.fieldName = "a".repeat(256)
        assertThatThrownBy { runBlocking { sdk.assignments.create("doc", request) } }.isInstanceOf(ValidationException::class.java)
        assertThat(account.calls).hasSize(2)
    }

    @Test
    fun `matching inferred channels count as a single signer in a step`() = runTest {
        val explicit = second.copy(verificationMethod = VerificationMethod.EMAIL, embedded = false)
        sdk.assignments.create("doc", CreateAssignmentRequest(signers = listOf(first, explicit)))
        assertCall(account, "POST", "/documents/doc/assignments", """{"method":"virtual","signers":[{"id":"contact","sign_as":"Sign"},{"id":"contact","sign_as":"Witness","verification_method":"Email","embedded":false}]}""")
    }

    @Test
    fun `collect preserves capacity on every normalized field and can infer unlisted signers`() = runTest {
        val fields = listOf(first, second).map { ref ->
            AssignmentFieldPlacement(" contact ", " field ", box).apply { signAs = ref.signAs }
        }
        val request = CreateAssignmentRequest(AssignmentMethod.COLLECT, listOf(first, second), entries = listOf(AssignmentEntry("page", fields)))
        sdk.assignments.create("doc", request)
        assertCall(account, "POST", "/documents/doc/assignments", """{"method":"collect","signers":[{"id":"contact","sign_as":"Sign"},{"id":"contact","sign_as":"Witness"}],"entries":[{"page_id":"page","fields":[{"signer_id":"contact","field_id":"field","display_settings":$boxJson,"sign_as":"Sign"},{"signer_id":"contact","field_id":"field","display_settings":$boxJson,"sign_as":"Witness"}]}]}""")
        val mixed = listOf(AssignmentFieldPlacement("contact", "field", box), AssignmentFieldPlacement("other", "field", box))
        sdk.assignments.create("doc", request.copy(signers = listOf(SignerReference.ofId("contact")), entries = listOf(AssignmentEntry("page", mixed))))
        assertCall(account, "POST", "/documents/doc/assignments", """{"method":"collect","signers":[{"id":"contact"}],"entries":[{"page_id":"page","fields":[{"signer_id":"contact","field_id":"field","display_settings":$boxJson},{"signer_id":"other","field_id":"field","display_settings":$boxJson}]}]}""")
        sdk.assignments.create("doc", request.copy(signers = emptyList(), entries = listOf(AssignmentEntry("page", listOf(fields.first().copy())))))
        assertCall(account, "POST", "/documents/doc/assignments", """{"method":"collect","entries":[{"page_id":"page","fields":[{"signer_id":"contact","field_id":"field","display_settings":$boxJson}]}]}""")
    }

    @Test
    fun `approvers and signing capacities must be distinct and consistent`() {
        val request = CreateAssignmentRequest(signers = listOf(first))
        val invalid = listOf(
            request.copy().apply { approvers = listOf(ApproverReference(" contact ")) },
            request.copy().apply { approvers = listOf(ApproverReference("a"), ApproverReference("A")) },
            request.copy().apply { approvers = listOf(ApproverReference("a", VerificationMethod.DIGITAL_CERTIFICATE)) },
            request.copy(signers = listOf(first, first)),
            request.copy(signers = listOf(first, second.copy(id = "Contact"))),
            request.copy(signers = listOf(first, second.copy(step = 1))),
            request.copy(signers = listOf(first, second.copy(embedded = true))),
            request.copy(signers = listOf(first, second.copy(verificationMethod = VerificationMethod.WHATSAPP))),
            request.copy(signers = listOf(first, second, second)),
            request.copy(method = AssignmentMethod.COLLECT, signers = listOf(first, second), entries = listOf(AssignmentEntry("page", listOf(AssignmentFieldPlacement("contact", "field"))))),
        )
        invalid.forEach {
            assertThatThrownBy { runBlocking { sdk.assignments.create("doc", it) } }.isInstanceOf(ValidationException::class.java)
            assertThatThrownBy { runBlocking { sdk.assignments.estimateCost("doc", it) } }.isInstanceOf(ValidationException::class.java)
        }
        assertThat(account.calls).isEmpty()
    }

    @Test
    fun `capacities reach envelope and template requests including pricing`() = runTest {
        val envelope = CreateEnvelopeRequest("Example", listOf(second), listOf(EnvelopeDocumentRequest("doc", listOf("contact")))).apply {
            allowHandoff = false
            requireSignatureImage = true
        }
        val body = """{"name":"Example","signers":[{"id":"contact","sign_as":"Witness"}],"documents":[{"id":"doc","signer_ids":["contact"],"method":"virtual"}],"allow_handoff":false,"require_signature_image":true}"""
        sdk.envelopes.estimateCost(envelope)
        assertCall(account, "POST", "/accounts/account/envelopes/estimate-cost", body)
        sdk.envelopes.create(envelope)
        assertCall(account, "POST", "/accounts/account/envelopes", body)
        val roles = listOf(TemplateSigner(" role ", id = " contact ").apply { signAs = SignerCapacity.WITNESS })
        sdk.documents.createFromTemplate("template", roles)
        assertCall(account, "POST", "/accounts/account/templates/template/documents", """{"signers":[{"id":"contact","role_id":"role","sign_as":"Witness"}]}""")
        sdk.documents.estimateCostFromTemplate("template", roles)
        assertCall(account, "POST", "/accounts/account/templates/template/documents/estimate-cost", """{"signers":[{"role_id":"role","sign_as":"Witness"}]}""")
    }
}

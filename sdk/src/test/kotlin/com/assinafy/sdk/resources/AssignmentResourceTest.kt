package com.assinafy.sdk.resources

import com.assinafy.sdk.AssignmentMethod
import com.assinafy.sdk.ReminderFrequency
import com.assinafy.sdk.ValidationCode
import com.assinafy.sdk.exceptions.ValidationException
import com.assinafy.sdk.helper.MockApiHttpClient
import com.assinafy.sdk.http.HttpRawResponse
import com.assinafy.sdk.request.AssignmentEntry
import com.assinafy.sdk.request.AssignmentFieldPlacement
import com.assinafy.sdk.request.CreateAssignmentRequest
import com.assinafy.sdk.request.DisplaySettings
import com.assinafy.sdk.request.SignerReference
import com.google.gson.Gson
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@Suppress("DEPRECATION")
class AssignmentResourceTest {

    @Test
    fun `empty channels let the API infer notification from verification`() = runTest {
        val mock = MockApiHttpClient(successResponse("""{"id":"a"}"""))
        val signer = SignerReference("one", com.assinafy.sdk.VerificationMethod.WHATSAPP, emptyList())
        AssignmentResource(mock, "account").create("doc", CreateAssignmentRequest(signers = listOf(signer)))
        assertThat(mock.lastCall().path).isEqualTo("/documents/doc/assignments")
        assertThat(mock.lastCall().method).isEqualTo("POST")
        val item = JsonParser.parseString(mock.lastCall().body).asJsonObject["signers"].asJsonArray.single().asJsonObject
        assertThat(item["notification_methods"].asJsonArray.size()).isZero()
        assertThat(item["verification_method"].asString).isEqualTo("Whatsapp")
    }

    @Test
    fun `copy receiver identifiers and finite placement values are checked before network`() {
        val mock = MockApiHttpClient()
        val resource = AssignmentResource(mock, "account")
        val signers = listOf(SignerReference.ofId("signer"))
        assertThatThrownBy { runBlocking { resource.create("doc", CreateAssignmentRequest(signers = signers, copyReceivers = listOf(" "))) } }
            .isInstanceOf(ValidationException::class.java)
        listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY).forEach { invalid ->
            val entries = listOf(AssignmentEntry("page", listOf(AssignmentFieldPlacement("signer", "field", DisplaySettings(invalid, 1f, 1f, 1f, 1f)))))
            assertThatThrownBy { runBlocking { resource.create("doc", CreateAssignmentRequest(signers = signers, entries = entries)) } }
                .isInstanceOf(ValidationException::class.java)
        }
        assertThat(mock.calls).isEmpty()
    }

    private val gson = Gson()
    private val assignmentJson = """{"id":"asg-1","method":"virtual","signers":[]}"""

    private fun successResponse(data: String) = HttpRawResponse(200, """{"status":200,"data":$data}""", emptyMap())

    @Test
    fun `create posts to documents endpoint with normalised body`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(successResponse(assignmentJson))

        val result = AssignmentResource(mock, "acc").create(
            "doc-1",
            CreateAssignmentRequest(signers = listOf(SignerReference.ofId("s1"), SignerReference.ofId("s2"))),
        )

        val call = mock.lastCall()
        assertThat(call.path).isEqualTo("/documents/doc-1/assignments")
        assertThat(result.id).isEqualTo("asg-1")

        @Suppress("UNCHECKED_CAST")
        val body = gson.fromJson(call.body, Map::class.java) as Map<String, Any>
        assertThat(body["method"]).isEqualTo("virtual")
        assertThat((body["signers"] as List<*>)).hasSize(2)
    }

    @Test
    fun `create sends a documented reminder cadence`() = runTest {
        val mock = MockApiHttpClient(successResponse(assignmentJson))
        val request = CreateAssignmentRequest(signers = listOf(SignerReference.ofId("s1"))).apply {
            reminder = ReminderFrequency.WEEKLY
        }

        AssignmentResource(mock, "acc").create("doc-1", request)

        assertThat(JsonParser.parseString(mock.lastCall().body).asJsonObject["reminder"].asString)
            .isEqualTo("weekly")
    }

    @Test
    fun `create rejects an unsupported reminder before network`() {
        val mock = MockApiHttpClient()
        val request = CreateAssignmentRequest(signers = listOf(SignerReference.ofId("s1"))).apply {
            reminder = "monthly"
        }

        assertThatThrownBy { runBlocking { AssignmentResource(mock, "acc").create("doc-1", request) } }
            .isInstanceOf(ValidationException::class.java)
            .hasMessageContaining("daily or weekly")
        assertThat(mock.calls).isEmpty()
    }

    @Test
    fun `create serializes copy receiver signer ids`() = runTest {
        val mock = MockApiHttpClient(defaultResponse = successResponse(assignmentJson))

        AssignmentResource(mock, "acc").create(
            "doc-1",
            CreateAssignmentRequest(
                signers = listOf(SignerReference.ofId("signer-1")),
                copyReceivers = listOf(" copy-signer-1 ", "copy-signer-2"),
            ),
        )

        @Suppress("UNCHECKED_CAST")
        val body = gson.fromJson(mock.lastCall().body, Map::class.java) as Map<String, Any?>
        assertThat(body["copy_receiver_ids"] as List<*>).containsExactly("copy-signer-1", "copy-signer-2")
    }

    @Test
    fun `collect creation requires a field for every signer and trims placement ids`() = runTest {
        val mock = MockApiHttpClient(defaultResponse = successResponse(assignmentJson))
        val resource = AssignmentResource(mock, "acc")
        val request = CreateAssignmentRequest(
            method = AssignmentMethod.COLLECT,
            signers = listOf(SignerReference.ofId(" signer-1 "), SignerReference.ofId("signer-2")),
            entries = listOf(
                AssignmentEntry(" page-1 ", listOf(AssignmentFieldPlacement(" signer-1 ", " field-1 ", DisplaySettings(1f, 1f, 1f, 1f, 12f)))),
            ),
        )

        assertThatThrownBy { runBlocking { resource.create("doc-1", request) } }
            .isInstanceOf(ValidationException::class.java)
            .hasMessage("Every collect assignment signer must own at least one field")
        assertThat(mock.calls).isEmpty()

        resource.create(
            "doc-1",
            request.copy(
                entries = request.entries.orEmpty() + AssignmentEntry("page-1", listOf(AssignmentFieldPlacement("signer-2", "field-2", DisplaySettings(1f, 1f, 1f, 1f, 12f)))),
            ),
        )

        @Suppress("UNCHECKED_CAST")
        val body = gson.fromJson(mock.lastCall().body, Map::class.java) as Map<String, Any?>

        @Suppress("UNCHECKED_CAST")
        val entries = body["entries"] as List<Map<String, Any?>>

        @Suppress("UNCHECKED_CAST")
        val fields = entries.first()["fields"] as List<Map<String, Any?>>
        assertThat(entries.first()["page_id"]).isEqualTo("page-1")
        assertThat(fields.first()["signer_id"]).isEqualTo("signer-1")
        assertThat(fields.first()["field_id"]).isEqualTo("field-1")
    }

    @Test
    fun `collect creation permits an empty page when every signer has a field elsewhere`() = runTest {
        val mock = MockApiHttpClient(successResponse(assignmentJson))
        val request =
            CreateAssignmentRequest(
                method = AssignmentMethod.COLLECT,
                signers = listOf(SignerReference.ofId("signer-1")),
                entries = listOf(
                    AssignmentEntry("page-1", emptyList()),
                    AssignmentEntry("page-2", listOf(AssignmentFieldPlacement("signer-1", "field-1", DisplaySettings(1f, 1f, 1f, 1f, 12f)))),
                ),
            )

        AssignmentResource(mock, "acc").create("doc-1", request)

        assertThat(mock.lastCall().body).contains("\"fields\":[]")
    }

    @Test
    fun `create throws when signers list is empty`() {
        assertThatThrownBy {
            runBlocking {
                AssignmentResource(MockApiHttpClient(), "acc").create(
                    "doc-1",
                    CreateAssignmentRequest(signers = emptyList()),
                )
            }
        }.isInstanceOf(ValidationException::class.java)
    }

    @Test
    fun `resendNotification requires all three IDs`() {
        val resource = AssignmentResource(MockApiHttpClient(), "acc")
        assertThatThrownBy {
            runBlocking { resource.resendNotification("", "a", "s") }
        }.isInstanceOf(ValidationException::class.java)
        assertThatThrownBy {
            runBlocking { resource.resendNotification("d", "", "s") }
        }.isInstanceOf(ValidationException::class.java)
        assertThatThrownBy {
            runBlocking { resource.resendNotification("d", "a", "") }
        }.isInstanceOf(ValidationException::class.java)
    }

    @Test
    fun `estimateCost accepts signers without ids when methods supplied`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(HttpRawResponse(200, """{"status":200,"data":{"total_credits":0.45}}""", emptyMap()))

        AssignmentResource(mock, "acc").estimateCost(
            "doc-1",
            CreateAssignmentRequest(signers = listOf(SignerReference(verificationMethod = "Whatsapp"))),
        )

        val call = mock.lastCall()
        assertThat(call.path).isEqualTo("/documents/doc-1/assignments/estimate-cost")
        @Suppress("UNCHECKED_CAST")
        val body = gson.fromJson(call.body, Map::class.java) as Map<String, Any>

        @Suppress("UNCHECKED_CAST")
        val signer = (body["signers"] as List<Map<String, Any>>)[0]
        assertThat(signer["verification_method"]).isEqualTo("Whatsapp")
        assertThat(signer.containsKey("id")).isFalse
    }

    @Test
    fun `collect assignments reject certificate signers with a stable code before network`() {
        val mock = MockApiHttpClient()
        val resource = AssignmentResource(mock, "acc")
        val request = CreateAssignmentRequest(
            method = AssignmentMethod.COLLECT,
            signers = listOf(SignerReference(id = "s1", verificationMethod = "DigitalCertificate")),
            entries = listOf(AssignmentEntry(pageId = "p1", fields = listOf(AssignmentFieldPlacement(signerId = "s1", fieldId = "f1")))),
        )

        listOf<suspend () -> Unit>(
            { resource.create("doc-1", request) },
            { resource.estimateCost("doc-1", request) },
        ).forEach { action ->
            assertThatThrownBy { runBlocking { action() } }
                .isInstanceOf(ValidationException::class.java)
                .hasMessage("DigitalCertificate signers require a virtual assignment")
                .hasFieldOrPropertyWithValue(
                    "errors",
                    mapOf(
                        "code" to ValidationCode.DIGITAL_CERTIFICATE_REQUIRES_VIRTUAL_ASSIGNMENT,
                        "method" to AssignmentMethod.COLLECT,
                    ),
                )
        }
        assertThat(mock.calls).isEmpty()
    }

    @Test
    fun `collect estimates require at least one signer even when fields identify their owners`() {
        val resource = AssignmentResource(MockApiHttpClient(), "acc")

        assertThatThrownBy {
            runBlocking {
                resource.estimateCost(
                    "doc-1",
                    CreateAssignmentRequest(
                        method = AssignmentMethod.COLLECT,
                        signers = emptyList(),
                        entries = listOf(AssignmentEntry(pageId = "p1", fields = listOf(AssignmentFieldPlacement(signerId = "s1", fieldId = "f1")))),
                    ),
                )
            }
        }.isInstanceOf(ValidationException::class.java).hasMessageContaining("At least one signer")
    }

    @Test
    fun `create enforces the documented one-notification-method coupling rule`() {
        val mock = MockApiHttpClient()
        val resource = AssignmentResource(mock, "acc")

        assertThatThrownBy {
            runBlocking {
                resource.create(
                    "doc-1",
                    CreateAssignmentRequest(
                        signers = listOf(
                            SignerReference(id = "s1", notificationMethods = listOf("Email", "Whatsapp")),
                        ),
                    ),
                )
            }
        }.isInstanceOf(ValidationException::class.java)
            .hasMessageContaining("Exactly one notification method")

        assertThatThrownBy {
            runBlocking {
                resource.create(
                    "doc-1",
                    CreateAssignmentRequest(
                        signers = listOf(
                            SignerReference(
                                id = "s1",
                                verificationMethod = "Email",
                                notificationMethods = listOf("Whatsapp"),
                            ),
                        ),
                    ),
                )
            }
        }.isInstanceOf(ValidationException::class.java)
            .hasMessageContaining("Verification and notification methods must match")

        assertThat(mock.calls).isEmpty()
    }

    @Test
    fun `create rejects every signer without an id`() {
        assertThatThrownBy {
            runBlocking {
                AssignmentResource(MockApiHttpClient(), "acc").create(
                    "doc-1",
                    CreateAssignmentRequest(signers = listOf(SignerReference(verificationMethod = "Email"))),
                )
            }
        }.isInstanceOf(ValidationException::class.java)
            .hasMessageContaining("Signer ID")
    }

    @Test
    fun `create rejects an extreme non-contiguous step without allocating a range`() {
        val mock = MockApiHttpClient()

        assertThatThrownBy {
            runBlocking {
                AssignmentResource(mock, "acc").create(
                    "doc-1",
                    CreateAssignmentRequest(
                        signers = listOf(
                            SignerReference(id = "s1", step = 1),
                            SignerReference(id = "s2", step = Int.MAX_VALUE),
                        ),
                    ),
                )
            }
        }.isInstanceOf(ValidationException::class.java)
            .hasMessageContaining("contiguous")
        assertThat(mock.calls).isEmpty()
    }

    @Test
    fun `list sends pagination and explicit accountId query`() = runTest {
        val mock = MockApiHttpClient(defaultResponse = successResponse("[]"))

        AssignmentResource(mock, "acc").list(
            com.assinafy.sdk.request.ListParams(page = 2, perPage = 25),
            accountId = "acc",
        )

        assertThat(mock.lastCall().path).isEqualTo("/assignments")
        assertThat(mock.lastCall().queryParams).containsEntry("accountId", "acc")
            .containsEntry("page", 2)
            .containsEntry("per-page", 25)
    }

    @Test
    fun `list uses the configured workspace and accepts sorting`() = runTest {
        val mock = MockApiHttpClient(defaultResponse = successResponse("[]"))

        AssignmentResource(mock, "acc").list(com.assinafy.sdk.request.ListParams(page = 1, sort = "-created_at"))

        assertThat(mock.lastCall().queryParams).containsExactlyInAnyOrderEntriesOf(mapOf("page" to 1, "accountId" to "acc", "sort" to "-created_at"))
    }

    @Test
    fun `resetExpiration posts to correct endpoint`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(successResponse(assignmentJson))

        AssignmentResource(mock, "acc").resetExpiration("doc-1", "asg-1", "2026-12-31T00:00:00Z")

        assertThat(mock.lastCall().path).isEqualTo("/documents/doc-1/assignments/asg-1/reset-expiration")
    }

    @Test
    fun `resetExpiration null sends an explicit JSON null to clear the expiration`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(successResponse(assignmentJson))

        AssignmentResource(mock, "acc").resetExpiration("doc-1", "asg-1", null)

        assertThat(mock.lastCall().method).isEqualTo("PUT")
        assertThat(mock.lastCall().body).isEqualTo("""{"expires_at":null}""")
    }

    @Test
    fun `resetExpiration rejects a blank date instead of clearing`() = runTest {
        val mock = MockApiHttpClient()

        assertThatThrownBy { runBlocking { AssignmentResource(mock, "acc").resetExpiration("doc-1", "asg-1", "  ") } }
            .isInstanceOf(ValidationException::class.java)
        assertThat(mock.calls).isEmpty()
    }

    @Test
    fun `resetExpiration uses the authenticated transport`() = runTest {
        val authenticated = MockApiHttpClient(defaultResponse = successResponse(assignmentJson))
        val public = MockApiHttpClient()

        AssignmentResource(authenticated, "acc", publicHttp = public)
            .resetExpiration("doc-1", "asg-1", null)

        assertThat(authenticated.lastCall().path).contains("reset-expiration")
        assertThat(public.calls).isEmpty()
    }

    @Test
    fun `create serializes the sequential signing step field`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(successResponse(assignmentJson))

        AssignmentResource(mock, "acc").create(
            "doc-1",
            CreateAssignmentRequest(
                signers = listOf(
                    SignerReference(id = "s1", step = 1),
                    SignerReference(id = "s2", step = 2),
                ),
            ),
        )

        @Suppress("UNCHECKED_CAST")
        val body = gson.fromJson(mock.lastCall().body, Map::class.java) as Map<String, Any>

        @Suppress("UNCHECKED_CAST")
        val signers = body["signers"] as List<Map<String, Any>>
        assertThat(signers[0]["step"]).isEqualTo(1.0)
        assertThat(signers[1]["step"]).isEqualTo(2.0)
    }

    @Test
    fun `decline puts to reject endpoint with access code and reason`() = runTest {
        val mock = MockApiHttpClient(defaultResponse = HttpRawResponse(200, """{"status":200,"data":[]}""", emptyMap()))

        AssignmentResource(mock, "acc").decline("doc-1", "asg-1", "code+1", "Not agreed")

        val call = mock.lastCall()
        assertThat(call.method).isEqualTo("PUT")
        assertThat(call.path).isEqualTo("/documents/doc-1/assignments/asg-1/reject?signer-access-code=code%2B1")
        assertThat(call.body).contains("Not agreed")
    }

    @Test
    fun `decline uses the credentialless transport`() = runTest {
        val authenticated = MockApiHttpClient()
        val public = MockApiHttpClient(defaultResponse = HttpRawResponse(204, null, emptyMap()))

        AssignmentResource(authenticated, "acc", publicHttp = public)
            .decline("doc-1", "asg-1", "code", "No")

        assertThat(authenticated.calls).isEmpty()
        assertThat(public.lastCall().path).contains("signer-access-code=code")
    }

    @Test
    fun `listWhatsappNotifications parses rendered messages`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(
            successResponse(
                """[{"sent_at":1710000000,"header":"H","body":"OTP 123456","buttons":[{"text":"Abrir"}],"phone_number":"+5511999990001","signer_id":"s1"}]""",
            ),
        )

        val notifications = AssignmentResource(mock, "acc").listWhatsappNotifications("doc-1", "asg-1")

        assertThat(mock.lastCall().path)
            .isEqualTo("/documents/doc-1/assignments/asg-1/whatsapp-notifications")
        assertThat(notifications).hasSize(1)
        assertThat(notifications[0].phoneNumber).isEqualTo("+5511999990001")
        assertThat(notifications[0].buttons[0].text).isEqualTo("Abrir")
        assertThat(notifications[0].body).isEqualTo("OTP 123456")
        assertThat(notifications[0].toString()).doesNotContain("123456", "+5511999990001")
    }

    @Test
    fun `signing_urls is parsed as a list of {signer_id,url} objects`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(
            successResponse(
                """{"id":"asg-1","method":"virtual","signers":[],"signing_urls":[{"signer_id":"s1","url":"https://x/1"},{"signer_id":"s2","url":"https://x/2"}]}""",
            ),
        )
        val asg = AssignmentResource(mock, "acc").create(
            "doc-1",
            CreateAssignmentRequest(signers = listOf(SignerReference.ofId("s1"))),
        )
        val urls = requireNotNull(asg.signingUrls)
        assertThat(urls).hasSize(2)
        assertThat(urls[0].signerId).isEqualTo("s1")
        assertThat(urls[1].url).isEqualTo("https://x/2")
    }

    @Test
    fun `resendNotification puts to the signer resend endpoint and parses the response`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(successResponse("""{"is_sent":true,"document_id":"doc-1","signer_id":"s1"}"""))

        val result = AssignmentResource(mock, "acc").resendNotification("doc-1", "asg-1", "s1")

        val call = mock.lastCall()
        assertThat(call.method).isEqualTo("PUT")
        assertThat(call.path).isEqualTo("/documents/doc-1/assignments/asg-1/signers/s1/resend")
        assertThat(call.body).isNull()
        assertThat(result.isSent).isTrue
        assertThat(result.signerId).isEqualTo("s1")
    }

    @Test
    fun `resendNotification supports the deployed channel body`() = runTest {
        val mock = MockApiHttpClient(defaultResponse = successResponse("""{"is_sent":true}"""))

        AssignmentResource(mock, "acc").resendNotification("doc-1", "asg-1", "s1", " Email ")

        assertThat(mock.lastCall().body).isEqualTo("""{"channel":"email"}""")
        assertThatThrownBy {
            runBlocking { AssignmentResource(mock, "acc").resendNotification("doc-1", "asg-1", "s1", "sms") }
        }.isInstanceOf(ValidationException::class.java)
    }

    @Test
    fun `estimateResendCost posts to the estimate-resend-cost endpoint`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(successResponse("""{"total":0,"breakdown":[],"credit_balance":0,"has_sufficient_credits":true}"""))

        val cost = AssignmentResource(mock, "acc").estimateResendCost("doc-1", "asg-1", "s1")

        val call = mock.lastCall()
        assertThat(call.method).isEqualTo("POST")
        assertThat(call.path).isEqualTo("/documents/doc-1/assignments/asg-1/signers/s1/estimate-resend-cost")
        assertThat(cost.legacyHasSufficientCredits).isTrue
    }

    @Test
    fun `listWhatsappNotifications hits the whatsapp-notifications endpoint`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(successResponse("[]"))

        AssignmentResource(mock, "acc").listWhatsappNotifications("doc-1", "asg-1")

        assertThat(mock.lastCall().path).isEqualTo("/documents/doc-1/assignments/asg-1/whatsapp-notifications")
    }

    @Test
    fun `resetExpiration with a value serializes the trimmed date`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(successResponse(assignmentJson))

        AssignmentResource(mock, "acc").resetExpiration("doc-1", "asg-1", "  2026-12-31T00:00:00Z  ")

        assertThat(mock.lastCall().body).isEqualTo("""{"expires_at":"2026-12-31T00:00:00Z"}""")
    }

    @Test
    fun `copy_receivers in response is parsed as signer objects`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(
            successResponse(
                """{"id":"asg-1","method":"virtual","signers":[],"copy_receivers":[{"id":"cr1","full_name":"Obs One","email":"observer@example.com"}]}""",
            ),
        )
        val asg = AssignmentResource(mock, "acc").create(
            "doc-1",
            CreateAssignmentRequest(signers = listOf(SignerReference.ofId("s1"))),
        )
        val copies = requireNotNull(asg.copyReceivers)
        assertThat(copies).hasSize(1)
        assertThat(copies[0].id).isEqualTo("cr1")
        assertThat(copies[0].fullName).isEqualTo("Obs One")
    }

    @Test
    fun `biometric verification supports either notification channel and pricing without a signer id`() = runTest {
        val mock = MockApiHttpClient(defaultResponse = successResponse(assignmentJson))
        val resource = AssignmentResource(mock, "acc")
        listOf(null, listOf("Email"), listOf("Whatsapp")).forEach { channels ->
            resource.create("doc", CreateAssignmentRequest(signers = listOf(SignerReference("signer", "IdDocumentFaceMatchBasic", channels))))
            val call = mock.lastCall()
            assertThat(call.method).isEqualTo("POST")
            assertThat(call.path).isEqualTo("/documents/doc/assignments")
            assertThat(call.body).contains("\"verification_method\":\"IdDocumentFaceMatchBasic\"")
            resource.estimateCost("doc", CreateAssignmentRequest(signers = listOf(SignerReference(verificationMethod = "IdDocumentFaceMatchBasic", notificationMethods = channels))))
            assertThat(mock.lastCall().body).doesNotContain("\"id\"")
        }
    }
}

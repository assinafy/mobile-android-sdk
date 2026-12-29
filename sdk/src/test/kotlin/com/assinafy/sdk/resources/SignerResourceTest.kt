package com.assinafy.sdk.resources

import com.assinafy.sdk.ApiErrorCode
import com.assinafy.sdk.exceptions.ApiException
import com.assinafy.sdk.exceptions.ValidationException
import com.assinafy.sdk.helper.MockApiHttpClient
import com.assinafy.sdk.http.HttpRawResponse
import com.assinafy.sdk.request.CreateSignerRequest
import com.assinafy.sdk.request.ListParams
import com.assinafy.sdk.request.UpdateSignerRequest
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@Suppress("DEPRECATION")
class SignerResourceTest {

    @Test
    fun `empty signer updates and blank supplied names fail before network`() {
        val mock = MockApiHttpClient()
        listOf(UpdateSignerRequest(), UpdateSignerRequest(fullName = " ")).forEach { request ->
            assertThatThrownBy { runBlocking { SignerResource(mock, "account").update("signer", request) } }
                .isInstanceOf(ValidationException::class.java)
        }
        assertThat(mock.calls).isEmpty()
    }

    private val emptyListJson = """{"status":200,"data":[]}"""
    private val signerJson = """{"id":"s1","full_name":"John Doe","email":"john@example.com"}"""

    @Test
    fun `throws when updating without signer ID`() {
        assertThatThrownBy {
            runBlocking {
                SignerResource(MockApiHttpClient(), "acc").update("", UpdateSignerRequest(fullName = "Test"))
            }
        }.isInstanceOf(ValidationException::class.java)
    }

    @Test
    fun `throws when deleting without signer ID`() {
        assertThatThrownBy {
            runBlocking { SignerResource(MockApiHttpClient(), "acc").delete("") }
        }.isInstanceOf(ValidationException::class.java)
    }

    @Test
    fun `throws when no account ID is available`() {
        assertThatThrownBy {
            runBlocking { SignerResource(MockApiHttpClient()).create(CreateSignerRequest("Test", "signer@example.com")) }
        }.isInstanceOf(ValidationException::class.java)
    }

    @Test
    fun `rejects invalid email`() {
        assertThatThrownBy {
            runBlocking { SignerResource(MockApiHttpClient(), "acc").create(CreateSignerRequest("Test", "not-an-email")) }
        }.isInstanceOf(ValidationException::class.java)
    }

    @Test
    fun `uses custom accountId when provided`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(HttpRawResponse(200, emptyListJson, emptyMap()))
        mock.enqueue(HttpRawResponse(200, """{"status":200,"data":$signerJson}""", emptyMap()))

        SignerResource(mock, "default-account").create(CreateSignerRequest("Test", "signer@example.com"), "custom-account")

        assertThat(mock.calls.first { it.method == "POST" }.path).isEqualTo("/accounts/custom-account/signers")
    }

    @Test
    fun `uses default accountId when custom not provided`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(HttpRawResponse(200, emptyListJson, emptyMap()))
        mock.enqueue(HttpRawResponse(200, """{"status":200,"data":$signerJson}""", emptyMap()))

        SignerResource(mock, "default-account").create(CreateSignerRequest("Test", "signer@example.com"))

        assertThat(mock.calls.first { it.method == "POST" }.path).isEqualTo("/accounts/default-account/signers")
    }

    @Test
    fun `list passes search via params`() = runTest {
        val mock = MockApiHttpClient(defaultResponse = HttpRawResponse(200, emptyListJson, emptyMap()))
        SignerResource(mock, "acc").list(ListParams(search = "john@example.com"))

        assertThat(mock.calls.first { it.method == "GET" }.queryParams["search"]).isEqualTo("john@example.com")
    }

    @Test
    fun `list passes per-page using hyphenated query key`() = runTest {
        val mock = MockApiHttpClient(defaultResponse = HttpRawResponse(200, emptyListJson, emptyMap()))
        SignerResource(mock, "acc").list(ListParams(perPage = 25))

        val call = mock.calls.first { it.method == "GET" }
        assertThat(call.queryParams["per-page"]).isEqualTo(25)
        assertThat(call.queryParams.containsKey("per_page")).isFalse
    }

    @Test
    fun `list returns meta parsed from X-Pagination headers`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(
            HttpRawResponse(
                200,
                emptyListJson,
                mapOf(
                    "x-pagination-current-page" to "2",
                    "x-pagination-per-page" to "20",
                    "x-pagination-total-count" to "45",
                    "x-pagination-page-count" to "3",
                ),
            ),
        )
        val result = SignerResource(mock, "acc").list(ListParams(page = 2))

        assertThat(result.meta?.currentPage).isEqualTo(2)
        assertThat(result.meta?.perPage).isEqualTo(20)
        assertThat(result.meta?.total).isEqualTo(45)
        assertThat(result.meta?.lastPage).isEqualTo(3)
    }

    @Test
    fun `get parses the signer from the account endpoint`() = runTest {
        val mock = MockApiHttpClient(defaultResponse = HttpRawResponse(200, """{"status":200,"data":$signerJson}""", emptyMap()))

        val result = SignerResource(mock, "acc").get("s1")

        assertThat(mock.lastCall().path).isEqualTo("/accounts/acc/signers/s1")
        assertThat(result.email).isEqualTo("john@example.com")
    }

    @Test
    fun `update sends official signer fields and parses the response`() = runTest {
        val mock = MockApiHttpClient(defaultResponse = HttpRawResponse(200, """{"status":200,"data":$signerJson}""", emptyMap()))

        val result = SignerResource(mock, "acc").update(
            "s1",
            UpdateSignerRequest(fullName = "John Doe", governmentId = " 12.ABC.345/01DE-35 "),
        )

        val call = mock.lastCall()
        assertThat(call.method).isEqualTo("PUT")
        assertThat(call.path).isEqualTo("/accounts/acc/signers/s1")
        assertThat(call.body).contains("\"government_id\":\"12.ABC.345/01DE-35\"")
        assertThat(result.id).isEqualTo("s1")
    }

    @Test
    fun `create sends government_id and maps the legacy cpf onto it`() = runTest {
        val mock = MockApiHttpClient(defaultResponse = HttpRawResponse(200, """{"status":200,"data":$signerJson}""", emptyMap()))
        val resource = SignerResource(mock, "acc")

        resource.create(CreateSignerRequest(fullName = "John Doe", governmentId = "390.533.447-05"))
        assertThat(mock.calls.last { it.method == "POST" }.body).contains("\"government_id\":\"390.533.447-05\"").doesNotContain("cpf")

        @Suppress("DEPRECATION")
        resource.create(CreateSignerRequest(fullName = "John Doe", cpf = "39053344705"))
        assertThat(mock.calls.last { it.method == "POST" }.body).contains("\"government_id\":\"39053344705\"")
    }

    @Test
    fun `delete sends the account signer delete request`() = runTest {
        val mock = MockApiHttpClient(defaultResponse = HttpRawResponse(204, null, emptyMap()))

        SignerResource(mock, "acc").delete("s1")

        assertThat(mock.lastCall()).isEqualTo(
            MockApiHttpClient.Call("DELETE", "/accounts/acc/signers/s1"),
        )
    }

    @Test
    fun `findByEmail returns null when no match`() = runTest {
        val mock = MockApiHttpClient(defaultResponse = HttpRawResponse(200, emptyListJson, emptyMap()))
        assertThat(SignerResource(mock, "acc").findByEmail("nobody@example.com")).isNull()
    }

    @Test
    fun `findByEmail pages through results until it finds a match`() = runTest {
        val mock = MockApiHttpClient()
        // Page 1: no match, but pagination meta says there are 2 pages.
        mock.enqueue(
            HttpRawResponse(
                200,
                """{"status":200,"data":[{"id":"x","full_name":"Other","email":"other@example.com"}]}""",
                mapOf("x-pagination-current-page" to "1", "x-pagination-page-count" to "2"),
            ),
        )
        // Page 2: the match.
        mock.enqueue(
            HttpRawResponse(
                200,
                """{"status":200,"data":[{"id":"target","full_name":"John","email":"john@example.com"}]}""",
                mapOf("x-pagination-current-page" to "2", "x-pagination-page-count" to "2"),
            ),
        )

        val signer = SignerResource(mock, "acc").findByEmail("john@example.com")

        assertThat(signer?.id).isEqualTo("target")
        assertThat(mock.calls.count { it.method == "GET" }).isEqualTo(2)
        assertThat(mock.calls.last().queryParams["page"]).isEqualTo(2)
    }

    @Test
    fun `acceptTerms puts the access code only in the query`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(HttpRawResponse(200, """{"status":200,"data":{"full_name":"Example Signer","email":"signer@example.com","has_accepted_terms":true}}""", emptyMap()))

        val result = SignerResource(mock, "acc").acceptTerms("code-1")
        assertThat(result["has_accepted_terms"]).isEqualTo(true)

        val call = mock.lastCall()
        assertThat(call.method).isEqualTo("PUT")
        assertThat(call.path).isEqualTo("/signers/accept-terms?signer-access-code=code-1")
        assertThat(call.body).isNull()
    }

    @Test
    fun `verifyEmail puts access code in query and verification code in body`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(HttpRawResponse(200, """{"status":200,"data":[]}""", emptyMap()))

        val result = SignerResource(mock, "acc").verifyEmail("code-1", "123456")
        assertThat(result["data"]).isEqualTo(emptyList<Any>())

        val call = mock.lastCall()
        assertThat(call.method).isEqualTo("POST")
        assertThat(call.path).isEqualTo("/verify?signer-access-code=code-1")
        assertThat(call.body).isEqualTo("""{"verification-code":"123456"}""")
    }

    @Test
    fun `findByEmail returns a matching signer case-insensitively`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(
            HttpRawResponse(
                200,
                """{"status":200,"data":[{"id":"1","full_name":"John","email":"JOHN@EXAMPLE.COM"}]}""",
                emptyMap(),
            ),
        )
        assertThat(SignerResource(mock, "acc").findByEmail("john@example.com")?.id).isEqualTo("1")
    }

    @Test
    fun `create reuses existing signer by email before posting`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(
            HttpRawResponse(
                200,
                """{"status":200,"data":[{"id":"existing","full_name":"John","email":"john@example.com"}]}""",
                emptyMap(),
            ),
        )
        val result = SignerResource(mock, "acc").create(CreateSignerRequest("John", "john@example.com"))

        assertThat(result.id).isEqualTo("existing")
        assertThat(mock.calls.none { it.method == "POST" }).isTrue
    }

    @Test
    fun `only a missing OAuth read scope can skip signer lookup`() = runTest {
        val request = CreateSignerRequest("Example", "person@example.com")
        val mock = MockApiHttpClient()
        val resource = SignerResource(mock, "acc")
        val challenge = """Bearer error="insufficient_scope", scope="documents:read""""
        mock.enqueue(HttpRawResponse(403, "{}", mapOf("WWW-Authenticate" to challenge)))
        mock.enqueue(HttpRawResponse(200, """{"status":200,"data":{"id":"new"}}""", emptyMap()))
        assertThat(resource.create(request).id).isEqualTo("new")
        assertThat(mock.calls.map { it.method }).containsExactly("GET", "POST")
        assertThat(mock.lastCall()).isEqualTo(
            MockApiHttpClient.Call("POST", "/accounts/acc/signers", """{"full_name":"Example","email":"person@example.com"}"""),
        )
        mock.enqueue(HttpRawResponse(403, "{}", emptyMap()))
        assertThatThrownBy { runBlocking { resource.create(request) } }.isInstanceOf(ApiException::class.java)
        assertThat(mock.calls.map { it.method }).containsExactly("GET", "POST", "GET")
    }

    @Test
    fun `an undeliverable address is never recovered as a duplicate`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(HttpRawResponse(200, emptyListJson, emptyMap()))
        mock.enqueue(HttpRawResponse(400, """{"status":400,"code":"InvalidEmail"}""", emptyMap()))
        val failure = runCatching { SignerResource(mock, "acc").create(CreateSignerRequest("Example", "person@example.com")) }.exceptionOrNull()
        assertThat((failure as ApiException).code).isEqualTo(ApiErrorCode.INVALID_EMAIL)
        assertThat(mock.calls.map { it.method }).containsExactly("GET", "POST")
    }

    @Test
    fun `create falls back to existing signer when API rejects duplicate with 400`() = runTest {
        val mock = MockApiHttpClient()
        // 1) proactive findByEmail finds nothing
        mock.enqueue(HttpRawResponse(200, emptyListJson, emptyMap()))
        // 2) POST loses the race and the API returns the live duplicate error (HTTP 400)
        mock.enqueue(
            HttpRawResponse(400, """{"status":400,"message":"Um signatário com este e-mail já existe.","data":null}""", emptyMap()),
        )
        // 3) recovery findByEmail now returns the existing signer
        mock.enqueue(
            HttpRawResponse(
                200,
                """{"status":200,"data":[{"id":"existing","full_name":"John","email":"john@example.com"}]}""",
                emptyMap(),
            ),
        )

        val result = SignerResource(mock, "acc").create(CreateSignerRequest("John", "john@example.com"))

        assertThat(result.id).isEqualTo("existing")
    }

    @Test
    fun `uploadSignature sends raw binary with the given content type`() = runTest {
        val mock = MockApiHttpClient(defaultResponse = HttpRawResponse(204, null, emptyMap()))

        SignerResource(mock, "acc").uploadSignature("code", "initial", byteArrayOf(1, 2), "image/jpeg")

        val call = mock.lastCall()
        assertThat(call.method).isEqualTo("POST_SIGNATURE")
        assertThat(call.path).isEqualTo("/signature?signer-access-code=code&type=initial")
        assertThat(call.body).isEqualTo("image/jpeg")
    }

    @Test
    fun `signer-facing operations use the credentialless transport`() = runTest {
        val authenticated = MockApiHttpClient()
        val public = MockApiHttpClient()
        public.enqueue(HttpRawResponse(200, """{"status":200,"data":$signerJson}""", emptyMap()))

        SignerResource(authenticated, "acc", publicHttp = public).getSelf("code")

        assertThat(authenticated.calls).isEmpty()
        assertThat(public.lastCall().path).isEqualTo("/signers/self?signer-access-code=code")
    }

    @Test
    fun `uploadSignature sends the optional reuse query`() = runTest {
        val mock = MockApiHttpClient(defaultResponse = HttpRawResponse(204, null, emptyMap()))

        SignerResource(mock, "acc").uploadSignature("code", "signature", byteArrayOf(1), reuse = true)

        assertThat(mock.lastCall().path)
            .isEqualTo("/signature?signer-access-code=code&type=signature&reuse=true")
    }

    @Test
    fun `create maps whatsapp_phone_number in request body`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(HttpRawResponse(200, emptyListJson, emptyMap()))
        mock.enqueue(HttpRawResponse(200, """{"status":200,"data":$signerJson}""", emptyMap()))

        SignerResource(mock, "acc").create(
            CreateSignerRequest(fullName = "John", email = "john@example.com", whatsappPhoneNumber = "+5548999990000"),
        )

        val postCall = mock.calls.first { it.method == "POST" }
        assertThat(postCall.body).contains("whatsapp_phone_number")
        assertThat(postCall.body).contains("+5548999990000")
    }

    @Test
    fun `getSelf sends signer access code as query params`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(HttpRawResponse(200, """{"status":200,"data":$signerJson}""", emptyMap()))

        SignerResource(mock, "acc").getSelf("access+/=")

        val call = mock.lastCall()
        assertThat(call.path).isEqualTo("/signers/self?signer-access-code=access%2B%2F%3D")
    }

    @Test
    fun `uploadSignature encodes signer access code `() = runTest {
        val mock = MockApiHttpClient(defaultResponse = HttpRawResponse(204, null, emptyMap()))

        SignerResource(mock, "acc").uploadSignature("access+/=", "signature", byteArrayOf(1))

        val call = mock.lastCall()
        assertThat(call.method).isEqualTo("POST_SIGNATURE")
        assertThat(call.path).isEqualTo("/signature?signer-access-code=access%2B%2F%3D&type=signature")
    }

    @Test
    fun `uploadSignature rejects empty image data`() {
        assertThatThrownBy {
            runBlocking { SignerResource(MockApiHttpClient(), "acc").uploadSignature("access", "drawn", ByteArray(0)) }
        }.isInstanceOf(ValidationException::class.java)
    }

    @Test
    fun `downloadSignature encodes path and query values`() = runTest {
        val mock = MockApiHttpClient(binaryResponse = byteArrayOf(1))

        SignerResource(mock, "acc").downloadSignature("access+/=", "drawn signature")

        assertThat(mock.lastCall().path).isEqualTo("/signature/drawn%20signature?signer-access-code=access%2B%2F%3D")
    }

    @Test
    fun `update cancels previous links only when a contact is replaced`() = runTest {
        val mock = MockApiHttpClient(defaultResponse = HttpRawResponse(200, """{"status":200,"data":$signerJson}""", emptyMap()))
        val resource = SignerResource(mock, "acc")

        resource.update("s1", UpdateSignerRequest(email = "new@example.com").apply { cancelPreviousLinks = true })

        assertThat(mock.lastCall().body).isEqualTo("""{"email":"new@example.com","cancel_previous_links":true}""")
        listOf(UpdateSignerRequest(), UpdateSignerRequest(email = ""), UpdateSignerRequest(whatsappPhoneNumber = " ")).forEach { request ->
            request.cancelPreviousLinks = true
            assertThatThrownBy { runBlocking { resource.update("s1", request) } }.isInstanceOf(ValidationException::class.java)
        }
        assertThat(mock.calls).hasSize(1)
    }

    @Test
    fun `update maps the legacy cpf onto government_id unchanged`() = runTest {
        val mock = MockApiHttpClient(defaultResponse = HttpRawResponse(200, """{"status":200,"data":$signerJson}""", emptyMap()))

        SignerResource(mock, "acc").update("s1", UpdateSignerRequest(cpf = "390.533.447-05"))

        assertThat(mock.lastCall().body).isEqualTo("""{"government_id":"390.533.447-05"}""")
    }

    @Test
    fun `workspace document listing and search use the authenticated transport without a signer code`() = runTest {
        val authenticated = MockApiHttpClient(defaultResponse = HttpRawResponse(200, emptyListJson, emptyMap()))
        val public = MockApiHttpClient()
        val resource = SignerResource(authenticated, "acc", publicHttp = public)

        resource.listDocumentsAsWorkspace("s 1", ListParams(page = 2, perPage = 10, search = "contract", tags = listOf("t1")))
        assertThat(authenticated.lastCall().method).isEqualTo("GET")
        assertThat(authenticated.lastCall().path).isEqualTo("/signers/s%201/documents")
        assertThat(authenticated.lastCall().queryParams.filterValues { it != null })
            .isEqualTo(mapOf("page" to 2, "per-page" to 10, "search" to "contract", "tags" to "t1"))

        resource.searchDocumentsAsWorkspace("s1", " contract ")
        assertThat(authenticated.lastCall().path).isEqualTo("/signers/s1/documents/search")
        assertThat(authenticated.lastCall().queryParams).isEqualTo(mapOf("search" to "contract"))

        assertThat(authenticated.calls.map { it.path }).noneMatch { it.contains("signer-access-code") }
        assertThat(public.calls).isEmpty()
        assertThatThrownBy { runBlocking { resource.listDocumentsAsWorkspace(" ") } }
            .isInstanceOf(ValidationException::class.java)
    }
}

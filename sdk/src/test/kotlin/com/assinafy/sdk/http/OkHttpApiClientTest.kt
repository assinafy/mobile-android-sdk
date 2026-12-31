package com.assinafy.sdk.http

import com.assinafy.sdk.ApiErrorCode
import com.assinafy.sdk.AssinafyClient
import com.assinafy.sdk.AssinafyClientConfig
import com.assinafy.sdk.exceptions.ApiException
import com.assinafy.sdk.exceptions.NetworkException
import com.assinafy.sdk.request.CreateAssignmentRequest
import com.assinafy.sdk.request.SignerReference
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import okhttp3.TlsVersion
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.io.IOException
import java.util.concurrent.TimeUnit

class OkHttpApiClientTest {

    @Test
    fun `lost assignment responses require explicit same-key recovery`() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.ShutdownConnection).build())
            server.enqueue(envelope("""{"id":"original","method":"virtual"}"""))
            val client = AssinafyClient.create(AssinafyClientConfig(token = "token", baseUrl = server.url("/v1").toString()))
            val request = CreateAssignmentRequest(signers = listOf(SignerReference.ofId("signer"))).apply {
                idempotencyKey = "key-1"
                requireSignatureImage = true
            }
            fun create() = runBlocking { client.assignments.create("doc", request) }
            assertThatThrownBy { create() }.isInstanceOf(NetworkException::class.java)
            assertThat(server.requestCount).isEqualTo(1)
            assertThat(create().id).isEqualTo("original")
            repeat(2) {
                val sent = server.takeRequest()
                assertThat(sent.method).isEqualTo("POST")
                assertThat(sent.target).isEqualTo("/v1/documents/doc/assignments")
                assertThat(sent.headers["Idempotency-Key"]).isEqualTo("key-1")
                assertThat(sent.body!!.utf8()).contains("\"require_signature_image\":true").doesNotContain("key-1")
            }
        }
    }

    @Test
    fun `email quota refusal exposes the retry delay without replaying the invitation`() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse(code = 429, headers = headersOf("Retry-After", "1"), body = """{"status":429,"code":"FreePlanEmailLimit"}"""))
            server.enqueue(envelope())
            val client = AssinafyClient.create(AssinafyClientConfig(apiKey = "key", baseUrl = server.url("/v1").toString()))
            val request = CreateAssignmentRequest(signers = listOf(SignerReference.ofId("signer")))
            val error = runCatching { runBlocking { client.assignments.create("doc", request) } }.exceptionOrNull() as ApiException
            assertThat(error.code).isEqualTo(ApiErrorCode.FREE_PLAN_EMAIL_LIMIT)
            assertThat(error.retryAfter).isEqualTo(1L)
            assertThat(server.requestCount).isEqualTo(1)
            assertThat(server.takeRequest().headers["Idempotency-Key"]).isNull()
        }
    }

    @Test
    fun `team upload is atomic and localized signer calls stay credential free`() {
        MockWebServer().use { server ->
            server.start()
            val config = AssinafyClientConfig(apiKey = "key", accountId = "account", baseUrl = server.url("/v1").toString())
            val client = AssinafyClient.create(config, acceptLanguage = "pt")
            server.enqueue(envelope("""{"id":"doc","team_id":"team-1","name":"file.pdf","status":"uploaded"}"""))
            val doc = runBlocking { client.documents.upload("%PDF-1.4".toByteArray(), "file.pdf", teamId = " team-1 ") }
            assertThat(doc.teamId).isEqualTo("team-1")
            val upload = server.takeRequest()
            assertThat(upload.method).isEqualTo("POST")
            assertThat(upload.headers["Accept-Language"]).isEqualTo("pt-BR")
            assertThat(upload.headers["X-Api-Key"]).isEqualTo("key")
            assertThat(upload.body!!.utf8()).contains("name=\"team_id\"", "team-1", "application/pdf", "%PDF-1.4")
            server.enqueue(envelope("""{"language":"en"}"""))
            runBlocking { client.signerDocuments.setLanguage("code", "en") }
            val public = server.takeRequest()
            assertThat(public.headers["Accept-Language"]).isEqualTo("pt-BR")
            assertThat(public.headers["X-Api-Key"]).isNull()
            assertThat(public.headers["Authorization"]).isNull()
            assertThat(server.requestCount).isEqualTo(2)
        }
    }

    @Test
    fun `idempotency key is sent once and expired download HTML is rejected`() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse(code = 503, headers = headersOf("Retry-After", "0")))
            val client = OkHttpApiClient.forTesting(OkHttpClient(), server.url("/").toString())
            runBlocking { assertThat(client.postIdempotent("/create", "{}", "once").statusCode).isEqualTo(503) }
            assertThat(server.requestCount).isEqualTo(1)
            val request = server.takeRequest()
            assertThat(request.headers["Idempotency-Key"]).isEqualTo("once")
            server.enqueue(MockResponse(headers = headersOf("Content-Type", "text/html; charset=utf-8"), body = "<html>Expired</html>"))
            assertThatThrownBy { runBlocking { client.getBinary("/expired") } }.isInstanceOf(ApiException::class.java)
        }
    }

    @Test
    fun `idempotent uploads carry the key header beside the file and team parts`() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse())
            val client = OkHttpApiClient.forTesting(OkHttpClient(), server.url("/").toString())
            runBlocking { client.postDocumentIdempotent("/documents", "a.pdf", "%PDF-1".toByteArray(), "application/pdf", "team", "once") }
            val request = server.takeRequest()
            assertThat(request.headers["Idempotency-Key"]).isEqualTo("once")
            assertThat(request.body!!.utf8())
                .contains("name=\"file\"; filename=\"a.pdf\"", "Content-Type: application/pdf", "%PDF-1", "name=\"team_id\"")
                .doesNotContain("once")
        }
    }

    @Test
    fun `mutations never follow redirect timeout or service retry responses`() {
        listOf(302, 307, 408, 503).forEach { status ->
            MockWebServer().use { server ->
                server.start()
                val reply = MockResponse(code = status, headers = headersOf("Location", server.url("/other").toString(), "Retry-After", "0"))
                repeat(4) { server.enqueue(reply) }
                val client = OkHttpApiClient.forTesting(OkHttpClient(), server.url("/").toString())
                runBlocking {
                    assertThat(client.post("/post", "{}").statusCode).isEqualTo(status)
                    assertThat(client.put("/put", "{}").statusCode).isEqualTo(status)
                    assertThat(client.patch("/patch", "{}").statusCode).isEqualTo(status)
                    assertThat(client.delete("/delete").statusCode).isEqualTo(status)
                }
                assertThat(server.requestCount).isEqualTo(4)
            }
        }
    }

    @Test
    fun `form requests never follow redirects including redirects that change POST to GET`() {
        listOf(301, 302, 303, 307, 308).forEach { status ->
            MockWebServer().use { server ->
                server.start()
                server.enqueue(MockResponse(code = status, headers = headersOf("Location", server.url("/target").toString())))
                server.enqueue(envelope())
                val client = OkHttpApiClient.forTesting(OkHttpClient(), server.url("/").toString())
                val response = runBlocking { client.postForm("/oauth/token", mapOf("refresh_token" to "test-token")) }
                assertThat(response.statusCode).isEqualTo(status)
                assertThat(server.requestCount).isEqualTo(1)
                assertThat(server.takeRequest().method).isEqualTo("POST")
            }
        }
    }

    private fun envelope(data: String = "{}") = MockResponse(body = """{"status":200,"data":$data}""")

    @Test
    fun `read transport never follows HTTPS to HTTP downgrades`() {
        assertThat(OkHttpApiClient("https://api.example.test/v1", null, null).client.followSslRedirects).isFalse()
    }

    @Test
    fun `https requires TLS 1_2 or later`() {
        val tls = OkHttpApiClient("https://api.assinafy.com.br/v1", apiKey = null, token = null)
            .client.connectionSpecs.filter { it.isTls }
        assertThat(tls).isNotEmpty()
        tls.forEach { assertThat(it.tlsVersions).containsOnly(TlsVersion.TLS_1_3, TlsVersion.TLS_1_2) }
    }

    @Test
    fun `getBinary throws ApiException on non-2xx response`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse(code = 404, body = """{"message":"missing"}"""))
            server.start()

            val client = OkHttpApiClient.forTesting(OkHttpClient(), server.url("/").toString())

            assertThatThrownBy {
                runBlocking { client.getBinary("/missing.pdf") }
            }.isInstanceOf(ApiException::class.java)
                .hasFieldOrPropertyWithValue("statusCode", 404)
                .hasMessageContaining("missing") // error envelope message is now surfaced, not "API request failed"
        }
    }

    @Test
    fun `apiKey is sent as X-Api-Key header and Authorization is absent`() {
        MockWebServer().use { server ->
            server.enqueue(envelope())
            server.start()

            val client = OkHttpApiClient(server.url("/").toString(), apiKey = "key-123", token = null)
            runBlocking { client.get("/ping") }

            val req = server.takeRequest()
            assertThat(req.headers["X-Api-Key"]).isEqualTo("key-123")
            assertThat(req.headers["Authorization"]).isNull()
            assertThat(req.headers["Accept"]).isEqualTo("application/json")
            assertThat(req.headers["User-Agent"]).startsWith("assinafy-android-sdk/")
        }
    }

    @Test
    fun `token is sent as Bearer Authorization when apiKey is blank`() {
        MockWebServer().use { server ->
            server.enqueue(envelope())
            server.start()

            val client = OkHttpApiClient(server.url("/").toString(), apiKey = null, token = "jwt-xyz")
            runBlocking { client.get("/ping") }

            val req = server.takeRequest()
            assertThat(req.headers["Authorization"]).isEqualTo("Bearer jwt-xyz")
            assertThat(req.headers["X-Api-Key"]).isNull()
        }
    }

    @Test
    fun `credentials are not forwarded to a redirect on another origin`() {
        MockWebServer().use { first ->
            MockWebServer().use { redirected ->
                redirected.enqueue(envelope())
                redirected.start()
                first.enqueue(
                    MockResponse(
                        code = 302,
                        headers = headersOf("Location", redirected.url("/target").toString()),
                    ),
                )
                first.start()

                val client = OkHttpApiClient(first.url("/").toString(), apiKey = "secret", token = null)
                runBlocking { client.get("/redirect") }

                assertThat(first.takeRequest().headers["X-Api-Key"]).isEqualTo("secret")
                assertThat(redirected.takeRequest().headers["X-Api-Key"]).isNull()
            }
        }
    }

    @Test
    fun `cancelling a json request cancels the underlying call`() {
        MockWebServer().use { server ->
            server.enqueue(envelope().newBuilder().bodyDelay(5, TimeUnit.SECONDS).build())
            server.start()

            val client = OkHttpApiClient.forTesting(OkHttpClient(), server.url("/").toString())
            val started = System.nanoTime()
            assertThatThrownBy {
                runBlocking { withTimeout(100) { client.get("/slow") } }
            }.isInstanceOf(kotlinx.coroutines.TimeoutCancellationException::class.java)
            assertThat(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started)).isLessThan(2)
        }
    }

    @Test
    fun `query params are appended and null values dropped`() {
        MockWebServer().use { server ->
            server.enqueue(envelope("[]"))
            server.start()

            val client = OkHttpApiClient.forTesting(OkHttpClient(), server.url("/").toString())
            runBlocking { client.get("/items", mapOf("search" to "a b", "per-page" to 20, "skip" to null)) }

            val url = server.takeRequest().url
            assertThat(url.queryParameter("search")).isEqualTo("a b")
            assertThat(url.queryParameter("per-page")).isEqualTo("20")
            assertThat(url.queryParameterNames).doesNotContain("skip")
        }
    }

    @Test
    fun `trailing-slash baseUrl is normalised against a leading-slash path`() {
        MockWebServer().use { server ->
            server.enqueue(envelope("[]"))
            server.start()

            val client = OkHttpApiClient.forTesting(OkHttpClient(), server.url("/v1/").toString())
            runBlocking { client.get("/accounts") }

            assertThat(server.takeRequest().target).isEqualTo("/v1/accounts")
        }
    }

    @Test
    fun `response header keys are lowercased`() {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse(
                    headers = headersOf("X-Pagination-Current-Page", "2"),
                    body = """{"status":200,"data":[]}""",
                ),
            )
            server.start()

            val client = OkHttpApiClient.forTesting(OkHttpClient(), server.url("/").toString())
            val resp = runBlocking { client.get("/items") }

            assertThat(resp.headers["x-pagination-current-page"]).isEqualTo("2")
        }
    }

    @Test
    fun `post with null body sends no payload`() {
        MockWebServer().use { server ->
            server.enqueue(envelope())
            server.start()

            val client = OkHttpApiClient.forTesting(OkHttpClient(), server.url("/").toString())
            runBlocking { client.post("/things", null) }

            val req = server.takeRequest()
            assertThat(req.method).isEqualTo("POST")
            assertThat(req.bodySize).isZero()
        }
    }

    @Test
    fun `form posts are url-encoded and never replayed once they may have reached the server`() {
        MockWebServer().use { server ->
            val dropBeforeResponse = MockResponse.Builder().onResponseStart(SocketEffect.ShutdownConnection).build()
            server.enqueue(envelope())
            server.enqueue(dropBeforeResponse)
            server.enqueue(envelope())
            server.enqueue(dropBeforeResponse)
            server.enqueue(envelope())
            server.start()
            val client = OkHttpApiClient(server.url("/").toString(), apiKey = null, token = null)
            runBlocking { client.get("/warm-up") }

            // OkHttp silently replays a request whose pooled connection drops before the response...
            assertThat(runBlocking { client.get("/replayed") }.statusCode).isEqualTo(200)
            assertThat(server.requestCount).isEqualTo(3)

            // ...but a form post (an OAuth token request) is sent exactly once.
            assertThatThrownBy { runBlocking { client.postForm("/oauth/token", mapOf("grant_type" to "refresh_token", "refresh_token" to "a b&c")) } }
                .isInstanceOf(IOException::class.java)
            assertThat(server.requestCount).isEqualTo(4)

            repeat(3) { server.takeRequest() }
            val sent = server.takeRequest()
            assertThat(sent.headers["Content-Type"]).isEqualTo("application/x-www-form-urlencoded")
            assertThat(sent.body!!.utf8()).isEqualTo("grant_type=refresh_token&refresh_token=a+b%26c")
        }
    }

    @Test
    fun `postSignature sends raw bytes with the given content type and no multipart`() {
        MockWebServer().use { server ->
            server.enqueue(envelope())
            server.start()

            val client = OkHttpApiClient.forTesting(OkHttpClient(), server.url("/").toString())
            runBlocking { client.postSignature("/signature?type=initial", byteArrayOf(1, 2, 3), "image/png") }

            val req = server.takeRequest()
            assertThat(req.headers["Content-Type"]).isEqualTo("image/png")
            assertThat(req.body!!.toByteArray()).containsExactly(1, 2, 3)
        }
    }

    @Test
    fun `patch sends the PATCH verb with the json body`() {
        MockWebServer().use { server ->
            server.enqueue(envelope())
            server.start()

            val client = OkHttpApiClient.forTesting(OkHttpClient(), server.url("/").toString())
            runBlocking { client.patch("/documents/d1", """{"name":"Renamed.pdf"}""") }

            val req = server.takeRequest()
            assertThat(req.method).isEqualTo("PATCH")
            assertThat(req.body!!.utf8()).isEqualTo("""{"name":"Renamed.pdf"}""")
            assertThat(req.headers["Content-Type"]).contains("application/json")
        }
    }

    @Test
    fun `patch with null body sends no payload`() {
        MockWebServer().use { server ->
            server.enqueue(envelope())
            server.start()

            val client = OkHttpApiClient.forTesting(OkHttpClient(), server.url("/").toString())
            runBlocking { client.patch("/documents/d1", null) }

            val req = server.takeRequest()
            assertThat(req.method).isEqualTo("PATCH")
            assertThat(req.bodySize).isZero()
        }
    }

    @Test
    fun `getBinary returns the raw response bytes on success`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse(body = "PDF-RAW-BYTES"))
            server.start()

            val client = OkHttpApiClient.forTesting(OkHttpClient(), server.url("/").toString())
            val bytes = runBlocking { client.getBinary("/documents/d/download/original") }

            assertThat(bytes.toString(Charsets.UTF_8)).isEqualTo("PDF-RAW-BYTES")
            assertThat(server.takeRequest().headers["Accept"]).isEqualTo("*/*")
        }
    }

    @Test
    fun `rate limits retry only read methods`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse(code = 429, headers = headersOf("Retry-After", "0")))
            server.enqueue(envelope())
            server.enqueue(MockResponse(code = 429, headers = headersOf("Retry-After", "0")))
            server.enqueue(MockResponse(code = 429, headers = headersOf("Retry-After", "0")))
            server.start()

            val client = OkHttpApiClient.forTesting(OkHttpClient(), server.url("/").toString())

            val started = System.nanoTime()
            assertThat(runBlocking { client.get("/safe") }.statusCode).isEqualTo(200)
            // A zero Retry-After falls back to the one-second backoff instead of an immediate retry.
            assertThat(System.nanoTime() - started).isGreaterThanOrEqualTo(900_000_000L)
            assertThat(runBlocking { client.put("/unsafe-action", "{}") }.statusCode).isEqualTo(429)
            assertThat(runBlocking { client.post("/unsafe", "{}") }.statusCode).isEqualTo(429)
            assertThat(server.requestCount).isEqualTo(4)
        }
    }
}

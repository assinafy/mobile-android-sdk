package com.assinafy.sdk.resources

import com.assinafy.sdk.WebhookEvent
import com.assinafy.sdk.exceptions.ApiException
import com.assinafy.sdk.exceptions.ValidationException
import com.assinafy.sdk.helper.MockApiHttpClient
import com.assinafy.sdk.http.HttpRawResponse
import com.assinafy.sdk.request.ListParams
import com.assinafy.sdk.request.RegisterWebhookRequest
import com.assinafy.sdk.request.WebhookDispatchParams
import com.google.gson.Gson
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class WebhookResourceTest {

    private val gson = Gson()

    private fun successResponse(data: String) = HttpRawResponse(200, """{"status":200,"data":$data}""", emptyMap())

    @Test
    fun `register default events include document_prepared`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(
            successResponse("""{"url":"https://example.com/webhook","email":"ops@example.com","events":[],"is_active":true}"""),
        )

        WebhookResource(mock, "acc").register(
            RegisterWebhookRequest(url = "https://example.com/webhook", email = "ops@example.com"),
        )

        val call = mock.lastCall()
        assertThat(call.method).isEqualTo("PUT")
        assertThat(call.path).isEqualTo("/accounts/acc/webhooks/subscriptions")

        @Suppress("UNCHECKED_CAST")
        val body = gson.fromJson(call.body, Map::class.java) as Map<String, Any>

        @Suppress("UNCHECKED_CAST")
        val events = body["events"] as List<String>
        assertThat(events).contains("document_ready", "document_prepared", "signer_signed_document")
    }

    @Test
    fun `email delivery and participant events are opt in`() = runTest {
        val mock = MockApiHttpClient(successResponse("""{"events":["signature_request_delivered","signature_request_opened","document_approved","approval_rejected","signer_handoff","signer_replaced"]}"""))
        val events = listOf(
            WebhookEvent.SIGNATURE_REQUEST_DELIVERED,
            WebhookEvent.SIGNATURE_REQUEST_OPENED,
            WebhookEvent.DOCUMENT_APPROVED,
            WebhookEvent.APPROVAL_REJECTED,
            WebhookEvent.SIGNER_HANDOFF,
            WebhookEvent.SIGNER_REPLACED,
        )
        val request = RegisterWebhookRequest("https://example.com/webhook", "ops@example.com", events)

        val result = WebhookResource(mock, "acc").register(request)

        assertThat(mock.lastCall().method).isEqualTo("PUT")
        assertThat(mock.lastCall().path).isEqualTo("/accounts/acc/webhooks/subscriptions")
        assertThat(gson.fromJson(mock.lastCall().body, RegisterWebhookRequest::class.java)).isEqualTo(request)
        assertThat(result.events).isEqualTo(events)
        assertThat(RegisterWebhookRequest.DEFAULT_EVENTS).doesNotContainAnyElementsOf(events)
    }

    @Test
    fun `get returns the parsed subscription on success`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(
            successResponse("""{"url":"https://example.com/wh","email":"ops@example.com","events":["document_ready"],"is_active":true}"""),
        )

        val sub = WebhookResource(mock, "acc").get()

        assertThat(mock.lastCall().path).isEqualTo("/accounts/acc/webhooks/subscriptions")
        assertThat(sub?.url).isEqualTo("https://example.com/wh")
        assertThat(sub?.isActive).isTrue
    }

    @Test
    fun `get returns null when no subscription exists (404)`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(HttpRawResponse(404, """{"status":404,"message":"not found","data":null}""", emptyMap()))

        assertThat(WebhookResource(mock, "acc").get()).isNull()
    }

    @Test
    fun `get rethrows on non-404 errors`() {
        val mock = MockApiHttpClient()
        mock.enqueue(HttpRawResponse(500, """{"status":500,"message":"boom","data":null}""", emptyMap()))
        assertThatThrownBy {
            runBlocking { WebhookResource(mock, "acc").get() }
        }.isInstanceOf(ApiException::class.java)
    }

    @Test
    fun `retryDispatch posts to the dispatch retry endpoint`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(successResponse("""{"id":"d1","event":"document_ready","delivered":true}"""))

        val dispatch = WebhookResource(mock, "acc").retryDispatch("d1")

        val call = mock.lastCall()
        assertThat(call.method).isEqualTo("POST")
        assertThat(call.path).isEqualTo("/accounts/acc/webhooks/d1/retry")
        assertThat(dispatch.delivered).isTrue
    }

    @Test
    fun `listEventTypes calls global event-types endpoint`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(successResponse("[]"))

        WebhookResource(mock).listEventTypes()

        assertThat(mock.lastCall().path).isEqualTo("/webhooks/event-types")
    }

    @Test
    fun `listDispatches passes pagination headers through`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(
            HttpRawResponse(
                200,
                """{"status":200,"data":[]}""",
                mapOf(
                    "x-pagination-current-page" to "1",
                    "x-pagination-per-page" to "20",
                    "x-pagination-total-count" to "2",
                    "x-pagination-page-count" to "1",
                ),
            ),
        )

        val result = WebhookResource(mock, "acc").listDispatches(WebhookDispatchParams())

        assertThat(mock.lastCall().path).isEqualTo("/accounts/acc/webhooks")
        assertThat(result.meta?.currentPage).isEqualTo(1)
        assertThat(result.meta?.perPage).isEqualTo(20)
        assertThat(result.meta?.total).isEqualTo(2)
        assertThat(result.meta?.lastPage).isEqualTo(1)
    }

    @Suppress("DEPRECATION")
    @Test
    fun `legacy listDispatches forwards only webhook pagination fields`() = runTest {
        val mock = MockApiHttpClient(defaultResponse = successResponse("[]"))

        WebhookResource(mock, "acc").listDispatches(
            ListParams(
                page = 2,
                perPage = 25,
                search = "ignored",
                sort = "-created_at",
                status = "ignored",
                method = "virtual",
                tags = listOf("tag-1"),
            ),
        )

        assertThat(mock.lastCall().queryParams)
            .containsOnlyKeys("page", "per-page")
            .containsEntry("page", 2)
            .containsEntry("per-page", 25)
    }

    @Test
    fun `listDispatches supports the complete filter contract`() = runTest {
        val mock = MockApiHttpClient(defaultResponse = successResponse("[]"))

        WebhookResource(mock, "acc").listDispatches(
            WebhookDispatchParams(
                event = "document_ready",
                delivered = false,
                from = 100,
                to = 200,
                page = 2,
                perPage = 25,
            ),
        )

        assertThat(mock.lastCall().queryParams).containsAllEntriesOf(
            mapOf(
                "event" to "document_ready",
                "delivered" to false,
                "from" to 100L,
                "to" to 200L,
                "page" to 2,
                "per-page" to 25,
            ),
        )
    }

    @Test
    fun `listDispatches rejects an inverted timestamp range`() {
        assertThatThrownBy {
            runBlocking {
                WebhookResource(MockApiHttpClient(), "acc")
                    .listDispatches(WebhookDispatchParams(from = 200, to = 100))
            }
        }.isInstanceOf(ValidationException::class.java)

        assertThatThrownBy {
            runBlocking {
                WebhookResource(MockApiHttpClient(), "acc")
                    .listDispatches(WebhookDispatchParams(perPage = 101))
            }
        }.isInstanceOf(ValidationException::class.java)
    }

    @Test
    fun `retryDispatch requires a dispatch id`() {
        assertThatThrownBy {
            runBlocking { WebhookResource(MockApiHttpClient(), "acc").retryDispatch("") }
        }.isInstanceOf(ValidationException::class.java)
    }

    @Test
    fun `inactivate hits the documented endpoint`() = runTest {
        val mock = MockApiHttpClient()
        mock.enqueue(
            successResponse("""{"url":"https://example.com","email":"ops@example.com","events":[],"is_active":false}"""),
        )

        WebhookResource(mock, "acc").inactivate()

        assertThat(mock.lastCall().method).isEqualTo("PUT")
        assertThat(mock.lastCall().path).isEqualTo("/accounts/acc/webhooks/inactivate")
    }

    @Test
    fun `register throws when url is blank`() {
        assertThatThrownBy {
            runBlocking {
                WebhookResource(MockApiHttpClient(), "acc").register(
                    RegisterWebhookRequest(url = "", email = "ops@example.com"),
                )
            }
        }.isInstanceOf(ValidationException::class.java)
    }

    @Test
    fun `register throws when url is not http`() {
        assertThatThrownBy {
            runBlocking {
                WebhookResource(MockApiHttpClient(), "acc").register(
                    RegisterWebhookRequest(url = "ftp://example.com", email = "ops@example.com"),
                )
            }
        }.isInstanceOf(ValidationException::class.java)
    }

    @Test
    fun `register throws when email is blank`() {
        assertThatThrownBy {
            runBlocking {
                WebhookResource(MockApiHttpClient(), "acc").register(
                    RegisterWebhookRequest(url = "https://example.com", email = ""),
                )
            }
        }.isInstanceOf(ValidationException::class.java)
    }
}

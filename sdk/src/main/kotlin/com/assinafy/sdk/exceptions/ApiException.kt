package com.assinafy.sdk.exceptions

import com.assinafy.sdk.oauth.OAuthChallenge
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

/**
 * One validation failure returned by the API.
 *
 * @property field Wire field path, including nested names or list indices, or null for the whole request.
 * @property code Stable classification, including contract-specific codes.
 * @property message Localized description that can include input details.
 */
data class ApiFieldError(val field: String?, val code: String, val message: String) {
    /** Omits the server message from diagnostics. */
    override fun toString(): String = "ApiFieldError(field=$field, code=$code)"
}

/**
 * Thrown when the API returns a non-2xx status (HTTP status or envelope `status`).
 *
 * @property statusCode the HTTP/envelope status code.
 * @property responseData the parsed error body (a `Map` when JSON), or the raw value when not
 *   parseable. It may contain request-derived or server-provided sensitive data and must be redacted
 *   before logging.
 * @property challenge the response's parsed `WWW-Authenticate: Bearer` challenge, or `null` when it
 *   carried none. A `403` whose challenge [OAuthChallenge.isInsufficientScope] means the OAuth token
 *   lacks [OAuthChallenge.scope]: connect the user again requesting it instead of retrying. A `403`
 *   without it means another workspace, the user's role, or an area OAuth tokens cannot reach.
 *
 * Rate limits: every limited response carries `X-Rate-Limit-Limit`, `X-Rate-Limit-Remaining` and
 * `X-Rate-Limit-Reset`; past the limit the API answers `429` with `Retry-After` (seconds). The
 * default transport already retries a read-only `429` up to twice; a `429` that reaches the caller
 * exposes these values through [rateLimitLimit], [rateLimitRemaining], [rateLimitReset] and [retryAfter].
 */
class ApiException private constructor(
    message: String,
    val statusCode: Int,
    val responseData: Any?,
    cause: Throwable?,
    val challenge: OAuthChallenge?,
    headers: Map<String, String>,
) : AssinafyException(
    message,
    buildMap {
        put("statusCode", statusCode)
        responseData?.let { put("responseData", it) }
    },
    cause,
) {
    /** Machine-readable refusal, when supplied. See [com.assinafy.sdk.ApiErrorCode]. */
    val code: String? = (responseData as? Map<*, *>)?.get("code") as? String

    /** Ordered validation failures, empty when the API only supplies a message. */
    val fieldErrors: List<ApiFieldError> = ((responseData as? Map<*, *>)?.get("errors") as? List<*>).orEmpty().mapNotNull { item ->
        val error = item as? Map<*, *> ?: return@mapNotNull null
        ApiFieldError(
            error["field"] as? String,
            error["code"] as? String ?: return@mapNotNull null,
            error["message"] as? String ?: return@mapNotNull null,
        )
    }

    /** `X-Rate-Limit-Limit`: requests allowed in the current window, or `null` when not sent. */
    val rateLimitLimit: Int? = headers.header("x-rate-limit-limit")?.toIntOrNull()

    /** `X-Rate-Limit-Remaining`: requests left in the current window, or `null` when not sent. */
    val rateLimitRemaining: Int? = headers.header("x-rate-limit-remaining")?.toIntOrNull()

    /** `X-Rate-Limit-Reset`: seconds until the current window resets, or `null` when not sent. */
    val rateLimitReset: Long? = headers.header("x-rate-limit-reset")?.toLongOrNull()

    /** `Retry-After` of a `429`: seconds to wait before retrying, or `null` when not sent in seconds. */
    val retryAfter: Long? = headers.header("retry-after")?.toLongOrNull()

    /**
     * Creates an exception without an authentication challenge.
     *
     * @param message Human-readable failure description.
     * @param statusCode HTTP or Assinafy envelope status.
     * @param responseData Parsed error body, raw value, or `null`.
     * @param cause Underlying failure, when there is one.
     */
    constructor(
        message: String,
        statusCode: Int,
        responseData: Any? = null,
        cause: Throwable? = null,
    ) : this(message, statusCode, responseData, cause, null, emptyMap())

    /** Factories for converting raw API error responses to typed exceptions. */
    companion object {
        private val GSON = Gson()

        /**
         * Builds an [ApiException] from a status code and a response body. [responseData] may be an
         * already-parsed `Map`, a raw JSON `String` (e.g. from a binary endpoint's error body), or
         * any other value. The human-readable `message`/`error` field is extracted when present.
         *
         * @param statusCode HTTP or Assinafy envelope status.
         * @param responseData Parsed response, raw JSON/text, or `null` for an empty response.
         * @return Exception with normalized message, status, response data, and structured context.
         */
        fun fromResponse(statusCode: Int, responseData: Any?): ApiException = fromResponse(statusCode, responseData, emptyMap())

        internal fun fromResponse(statusCode: Int, responseData: Any?, headers: Map<String, String>): ApiException {
            val data = responseData.asMapOrNull()
            val message = when {
                (data?.get("message") as? String)?.isNotBlank() == true -> data["message"] as String
                (data?.get("error") as? String)?.isNotBlank() == true -> data["error"] as String
                responseData is String && responseData.isNotBlank() -> responseData
                else -> "API request failed"
            }
            return ApiException(
                message,
                statusCode,
                data ?: responseData,
                null,
                OAuthChallenge.parse(headers.header("www-authenticate")),
                headers,
            )
        }

        private fun Map<String, String>.header(name: String): String? =
            entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.trim()

        @Suppress("UNCHECKED_CAST")
        private fun Any?.asMapOrNull(): Map<String, Any>? = when (this) {
            is Map<*, *> -> this as Map<String, Any>
            is String -> if (isBlank()) {
                null
            } else {
                try {
                    GSON.fromJson<Map<String, Any>>(this, object : TypeToken<Map<String, Any>>() {}.type)
                } catch (e: Exception) {
                    null
                }
            }
            else -> null
        }
    }
}

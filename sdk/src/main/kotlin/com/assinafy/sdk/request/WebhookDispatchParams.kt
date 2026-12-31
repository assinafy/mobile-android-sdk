package com.assinafy.sdk.request

import com.assinafy.sdk.exceptions.ValidationException

/**
 * Filters accepted by `GET /accounts/{accountId}/webhooks`.
 *
 * @property endpointId Only deliveries to this webhook endpoint.
 * @property event Exact event identifier to include.
 * @property delivered Whether to include successful or failed delivery attempts.
 * @property from Inclusive minimum Unix timestamp in seconds; zero or below filters nothing.
 * @property to Inclusive maximum Unix timestamp in seconds; zero or below filters nothing.
 * @property page One-based results page.
 * @property perPage Records per page from 1 through 100, sent as `per-page`; the API returns at most 50.
 */
data class WebhookDispatchParams(
    val endpointId: String? = null,
    val event: String? = null,
    val delivered: Boolean? = null,
    val from: Long? = null,
    val to: Long? = null,
    val page: Int? = null,
    val perPage: Int? = null,
) {
    /** `created_at` or `delivered`, ascending; prefix with `-` for descending. Reapply after data-class copy. */
    var sort: String? = null

    internal fun toQueryMap(): Map<String, Any?> {
        if (from != null && to != null && to > 0 && from > to) {
            throw ValidationException("Invalid webhook dispatch timestamp range")
        }
        if (page != null && page <= 0) throw ValidationException("Webhook dispatch page must be positive")
        if (perPage != null && perPage !in 1..100) {
            throw ValidationException("Webhook dispatch per-page must be between 1 and 100")
        }
        return buildMap {
            endpointId?.trim()?.takeIf(String::isNotEmpty)?.let { put("endpoint_id", it) }
            event?.trim()?.takeIf(String::isNotEmpty)?.let { put("event", it) }
            delivered?.let { put("delivered", it) }
            from?.let { put("from", it) }
            to?.let { put("to", it) }
            sort?.trim()?.takeIf(String::isNotEmpty)?.let { put("sort", it) }
            page?.let { put("page", it) }
            perPage?.let { put("per-page", it) }
        }
    }
}

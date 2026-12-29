package com.assinafy.sdk.request

import com.assinafy.sdk.exceptions.ValidationException

/**
 * Common query parameters for list endpoints.
 *
 * @property page 1-based page number.
 * @property perPage Records per page, 1 to 100; the API returns at most 50. Sent as the hyphenated `per-page` key.
 * @property search Partial-match search term.
 * @property sort Sort expression, e.g. `"name"` or `"-updated_at"`.
 * @property status Status filter for documents, templates and envelopes; separate several document or template statuses with commas.
 * @property method Signature-method filter, `"virtual"` or `"collect"` (documents list).
 * @property envelopeId Filter documents to one envelope; null omits it.
 * @property tags Tag IDs to filter by; serialized as a comma-separated `tags` value (AND semantics).
 */
data class ListParams(
    val page: Int? = null,
    val perPage: Int? = null,
    val search: String? = null,
    val sort: String? = null,
    val status: String? = null,
    val method: String? = null,
    val tags: List<String>? = null,
    val envelopeId: String? = null,
) {
    init {
        if (page != null && page < 1) throw ValidationException("Page must be at least 1")
        if (perPage != null && perPage !in 1..100) {
            throw ValidationException("Per-page must be between 1 and 100")
        }
    }

    /**
     * Converts populated properties to the API's exact query keys, omitting null and empty values.
     *
     * @return Query map suitable for [com.assinafy.sdk.http.ApiHttpClient.get].
     */
    fun toQueryMap(): Map<String, Any?> = buildMap {
        envelopeId?.let { put("envelope_id", com.assinafy.sdk.util.ApiValidator.requireNonBlank(it, "Envelope ID")) }
        page?.let { put("page", it) }
        perPage?.let { put("per-page", it) }
        search?.let { put("search", it) }
        sort?.let { put("sort", it) }
        status?.let { put("status", it) }
        method?.let { put("method", it) }
        tags?.takeIf { it.isNotEmpty() }?.let { put("tags", it.joinToString(",")) }
    }
}

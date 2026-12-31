package com.assinafy.sdk.resources

import com.assinafy.sdk.Logger
import com.assinafy.sdk.NoOpLogger
import com.assinafy.sdk.exceptions.ValidationException
import com.assinafy.sdk.http.ApiHttpClient
import com.assinafy.sdk.models.PaginatedResult
import com.assinafy.sdk.models.Tag
import com.assinafy.sdk.request.ListParams
import com.assinafy.sdk.util.ApiValidator

/**
 * Workspace-scoped tag management. Tags are case-insensitive labels (unique per workspace) that
 * can be attached to documents and templates. Attaching/detaching tags on a specific document is
 * done via [DocumentResource.addTags], [DocumentResource.replaceTags] and [DocumentResource.detachTag].
 * API and transport failures use the SDK's typed exception hierarchy.
 */
class TagResource internal constructor(
    http: ApiHttpClient,
    defaultAccountId: String? = null,
    logger: Logger = NoOpLogger,
) : BaseResource(http, defaultAccountId, logger) {

    /**
     * Lists workspace tags with `GET /accounts/{accountId}/tags`, ordered alphabetically.
     *
     * Request body: none. Optional query: `search`. Response `data`:
     *
     * Wire operation: `GET /v1/accounts/{accountId}/tags`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * [
     *   {
     *     "resource": "tag",
     *     "id": "id-placeholder",
     *     "name": "Example",
     *     "color": null,
     *     "created_at": "2026-01-01T00:00:00Z",
     *     "updated_at": "2026-01-01T00:00:00Z"
     *   }
     * ]
     * ```
     *
     * @param search Optional case-insensitive partial name filter.
     * @param accountId Account override; otherwise the client's default account is used.
     * @return Every matching tag; reads as many pages as needed. Use the [ListParams] overload for a single page.
     */
    suspend fun list(search: String? = null, accountId: String? = null): List<Tag> =
        list(expandUsage = false, search, accountId)

    /**
     * Every matching tag, reading as many pages as needed. Includes usage and counts when expandUsage is true. Requires visibility across all teams.
     * Optional search. Sends expand=in_use,documents_count,templates_count,default_for_templates_count.
     *
     * Wire operation: `GET /v1/accounts/{accountId}/tags`.
     *
     * Request body: none.
     *
     * Response 200 `data`
     * ```json
     * [{"id":"tag-1","name":"Example","color":null,"created_at":"2026-01-01T00:00:00Z","updated_at":null,
     *   "in_use":true,"documents_count":1,"templates_count":0,"default_for_templates_count":0}]
     * ```
     */
    suspend fun list(expandUsage: Boolean, search: String? = null, accountId: String? = null): List<Tag> {
        val accId = accountId(accountId)
        val term = search?.takeIf { it.isNotBlank() }
        return buildList {
            var page = 1
            do {
                val result = list(ListParams(page = page, perPage = 50, search = term), expandUsage, accId)
                addAll(result.data)
            } while (result.data.isNotEmpty() && page++ < (result.meta?.lastPage ?: 1))
        }
    }

    /**
     * Lists one page of tags with `GET /v1/accounts/{accountId}/tags`. Query: `search`, `sort`, `page`,
     * `per-page` and, with [expandUsage], `expand`. Request body: none.
     *
     * Response 200 `data` payload; the counters are present only with [expandUsage]:
     * ```json
     * [{"resource":"tag","id":"tag-1","name":"Legal","color":"2072b9","created_at":"2026-01-01T00:00:00Z",
     *   "updated_at":"2026-01-01T00:00:00Z","in_use":true,"documents_count":3,"templates_count":1,
     *   "default_for_templates_count":0}]
     * ```
     *
     * @param params Search, pagination and `sort` by `name`, `created_at` or `updated_at`, with `-` for descending.
     * @param expandUsage Adds usage counters; members who do not see every team receive 403.
     * @param accountId Account override; otherwise the client's default account is used.
     * @return Tags and optional pagination-header metadata.
     */
    suspend fun list(params: ListParams, expandUsage: Boolean = false, accountId: String? = null): PaginatedResult<Tag> {
        val accId = accountId(accountId)
        val query = tagQuery(ListParams(params.page, params.perPage, params.search, params.sort), expandUsage)
        return callList("Failed to list tags", Tag::class.java) { http.get("/accounts/${pathSegment(accId)}/tags", query) }
    }

    /**
     * Creates a workspace tag with `POST /accounts/{accountId}/tags`.
     *
     * Request body: `{"name":"Contracts","color":"ff8800"}`; `color` is omitted when not supplied.
     * Response `data` is the complete created tag:
     *
     * Wire operation: `POST /v1/accounts/{accountId}/tags`.
     *
     * Request body (`application/json`; optional members may be omitted):
     * ```json
     * {
     *   "name": "Example",
     *   "color": null
     * }
     * ```
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "resource": "tag",
     *   "id": "id-placeholder",
     *   "name": "Example",
     *   "color": null,
     *   "created_at": "2026-01-01T00:00:00Z",
     *   "updated_at": "2026-01-01T00:00:00Z"
     * }
     * ```
     *
     * @param name Non-blank name, collapsed to single spaces and limited to 64 Unicode characters.
     * @param color Optional six-digit hexadecimal value; a leading `#` is accepted and removed before sending.
     * @param accountId Account override; otherwise the client's default account is used.
     * @return Created tag.
     * @throws ValidationException for an invalid account, name, or color.
     */
    suspend fun create(name: String, color: String? = null, accountId: String? = null): Tag =
        createTag(name, color, null, accountId)

    /**
     * Creates a tag with `POST /v1/accounts/{accountId}/tags` and an `Idempotency-Key` header.
     * A repeated explicit call with the same key after a lost response returns the first result; a
     * key still in progress answers 409 `IdempotencyKeyInUse`. The SDK never replays the request itself.
     *
     * Request body
     * ```json
     * {"name":"Legal","color":"2072b9"}
     * ```
     * Response 200 `data`
     * ```json
     * {"resource":"tag","id":"tag-1","name":"Legal","color":"2072b9",
     *  "created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-01T00:00:00Z"}
     * ```
     *
     * @param name Tag name, up to 64 characters.
     * @param color Optional six-character hex color.
     * @param idempotencyKey Unique printable ASCII key for this tag.
     * @param accountId Account override; null uses the client's default account.
     * @return Created tag.
     */
    suspend fun create(name: String, color: String?, idempotencyKey: String, accountId: String?): Tag =
        createTag(name, color, idempotencyKey, accountId)

    private suspend fun createTag(name: String, color: String?, idempotencyKey: String?, accountId: String?): Tag {
        ApiValidator.requireIdempotencyKey(idempotencyKey)
        val accId = accountId(accountId)
        val tagName = normalizeName(name)
        validateColor(color)
        val body = buildMap<String, Any?> {
            put("name", tagName)
            color?.let { put("color", it.removePrefix("#")) }
        }
        return call("Failed to create tag", Tag::class.java) {
            http.postIdempotent("/accounts/${pathSegment(accId)}/tags", toJson(body), idempotencyKey)
        }
    }

    /**
     * Updates a tag's [name] and/or [color] with `PUT /accounts/{accountId}/tags/{tagId}`. Omit a
     * parameter to leave it unchanged. Pass [clearColor] = `true` to remove the color.
     *
     * Request body carries only the supplied fields, e.g. `{"name":"Signed Contracts","color":"00aa55"}`;
     * clearing sends an explicit `{"color":null}`. Response `data` is the complete updated tag:
     *
     * Wire operation: `PUT /v1/accounts/{accountId}/tags/{tagId}`.
     *
     * Request body (`application/json`; optional members may be omitted):
     * ```json
     * {
     *   "name": "Example",
     *   "color": null
     * }
     * ```
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "resource": "tag",
     *   "id": "id-placeholder",
     *   "name": "Example",
     *   "color": null,
     *   "created_at": "2026-01-01T00:00:00Z",
     *   "updated_at": "2026-01-01T00:00:00Z"
     * }
     * ```
     *
     * @param tagId Stable tag identifier.
     * @param name Optional replacement name.
     * @param color Optional replacement six-digit hexadecimal color.
     * @param clearColor Whether to send an explicit JSON `null` and remove the current color.
     * @param accountId Account override; otherwise the client's default account is used.
     * @return Complete updated tag.
     * @throws ValidationException for an empty update, conflicting color options, or invalid input.
     */
    suspend fun update(
        tagId: String,
        name: String? = null,
        color: String? = null,
        clearColor: Boolean = false,
        accountId: String? = null,
    ): Tag {
        val accId = accountId(accountId)
        val id = requireId(tagId, "Tag ID")
        if (name == null && color == null && !clearColor) {
            throw ValidationException("At least one tag field is required")
        }
        if (clearColor && color != null) {
            throw ValidationException("Set color or clearColor, not both")
        }
        val tagName = name?.let(::normalizeName)
        validateColor(color)
        val body = buildMap<String, Any?> {
            tagName?.let { put("name", it) }
            when {
                clearColor -> put("color", null)
                color != null -> put("color", color.removePrefix("#"))
            }
        }
        return call("Failed to update tag", Tag::class.java) {
            http.put("/accounts/${pathSegment(accId)}/tags/${pathSegment(id)}", toJsonAllowNulls(body))
        }
    }

    /**
     * Deletes a tag with `DELETE /accounts/{accountId}/tags/{tagId}`. By default fails with a 409
     * if the tag is still attached to anything; pass [force] = `true` to detach it from all
     * documents and templates first.
     *
     * Request body: none; [force] is sent as the `?force=true` query. Response `data`:
     * `{"deleted":true}`.
     *
     * Wire operation: `DELETE /v1/accounts/{accountId}/tags/{tagId}`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "deleted": true
     * }
     * ```
     *
     * @param tagId Stable tag identifier.
     * @param force Whether the server should detach all uses before deletion.
     * @param accountId Account override; otherwise the client's default account is used.
     */
    suspend fun delete(tagId: String, force: Boolean = false, accountId: String? = null) {
        val accId = accountId(accountId)
        val id = requireId(tagId, "Tag ID")
        val query = if (force) queryString("force" to "true") else ""
        callVoid("Failed to delete tag") {
            http.delete("/accounts/${pathSegment(accId)}/tags/${pathSegment(id)}$query")
        }
    }

    private fun normalizeName(value: String): String {
        val name = requireId(value, "Tag name").replace(Regex("\\s+"), " ")
        if (name.codePointCount(0, name.length) > 64) {
            throw ValidationException("Tag name must not exceed 64 characters")
        }
        return name
    }

    private fun validateColor(value: String?) {
        if (value != null && !COLOR.matches(value)) {
            throw ValidationException("Tag color must be a six-character hex value")
        }
    }

    /** Tag-value validation constants. */
    companion object {
        private const val USAGE_EXPANSION = "in_use,documents_count,templates_count,default_for_templates_count"

        internal fun tagQuery(params: ListParams, expandUsage: Boolean): Map<String, Any?> =
            params.toQueryMap() + if (expandUsage) mapOf("expand" to USAGE_EXPANSION) else emptyMap()

        private val COLOR = Regex("^#?[0-9a-fA-F]{6}$")
    }
}

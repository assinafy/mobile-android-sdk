package com.assinafy.sdk.resources

import com.assinafy.sdk.Logger
import com.assinafy.sdk.NoOpLogger
import com.assinafy.sdk.http.ApiHttpClient
import com.assinafy.sdk.models.PaginatedResult
import com.assinafy.sdk.models.Template
import com.assinafy.sdk.models.TemplateListItem
import com.assinafy.sdk.request.ListParams

/**
 * Read access to document templates. Creating a document from a template lives on the document
 * resource ([com.assinafy.sdk.resources.DocumentResource.createFromTemplate]).
 * API and transport failures use the SDK's typed exception hierarchy.
 */
class TemplateResource internal constructor(
    http: ApiHttpClient,
    defaultAccountId: String? = null,
    logger: Logger = NoOpLogger,
) : BaseResource(http, defaultAccountId, logger) {

    /**
     * Lists templates with `GET /accounts/{accountId}/templates`.
     *
     * Request body: none. Optional query: `search`, `status`, `tags`, `sort`, `page`, `per-page`. Response `data` is an array
     * of templates. Filter by comma-separated statuses or tag IDs and sort by name or updated_at.
     * `X-Pagination-*` headers are exposed through [PaginatedResult.meta].
     *
     * Wire operation: `GET /v1/accounts/{accountId}/templates`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * [
     *   {
     *     "resource": "template",
     *     "team_id": null,
     *     "id": "id-placeholder",
     *     "name": "Example",
     *     "document_name": null,
     *     "message": null,
     *     "status": "Ready",
     *     "pages": [{"id": "id-placeholder", "number": 1, "height": 1, "width": 1, "download_url": "https://example.com/resource", "fields": [{"id": "id-placeholder", "field_id": "field-id-placeholder", "role_id": "role-id-placeholder", "label": "example", "display_settings": null, "created_at": "2026-01-01T00:00:00Z", "updated_at": "2026-01-01T00:00:00Z"}]}],
     *     "roles": [{"id": "id-placeholder", "name": "Example", "assignment_type": "Signer", "created_at": "2026-01-01T00:00:00Z", "updated_at": "2026-01-01T00:00:00Z"}],
     *     "tags": [{"id": "id-placeholder", "name": "Example"}],
     *     "created_at": "2026-01-01T00:00:00Z",
     *     "updated_at": "2026-01-01T00:00:00Z"
     *   }
     * ]
     * ```
     *
     * @param params Search, status, tag IDs, sort and pagination values; unsupported common filters are ignored.
     * @param accountId Account override; otherwise the client's default account is used.
     * @return Matching templates and optional pagination-header metadata.
     */
    suspend fun list(params: ListParams = ListParams(), accountId: String? = null): PaginatedResult<TemplateListItem> =
        list(params, expandDefaultDocumentTags = false, accountId)

    /**
     * Lists templates with `GET /v1/accounts/{accountId}/templates`, adding
     * `expand=default_document_tags` when requested; without it the API leaves those tags out.
     * Query: `search`, `status`, `tags`, `sort`, `page`, `per-page`. Request body: none.
     *
     * Response 200 `data`
     * ```json
     * [{"resource":"template","id":"template-1","account_id":"account-1","team_id":null,"name":"Agreement",
     *   "status":"Ready","tags":[],"default_document_tags":[{"id":"tag-1","name":"Legal"}],"roles":[],
     *   "created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-01T00:00:00Z"}]
     * ```
     *
     * @param params Search, status, tag-ID, sort and pagination filters.
     * @param expandDefaultDocumentTags Includes the tags applied to every document created from each template.
     * @param accountId Account override; otherwise the client's default account is used.
     * @return Matching templates and optional pagination-header metadata.
     */
    suspend fun list(
        params: ListParams,
        expandDefaultDocumentTags: Boolean,
        accountId: String? = null,
    ): PaginatedResult<TemplateListItem> {
        val id = accountId(accountId)
        val query = buildMap {
            putAll(params.copy(method = null, envelopeId = null).toQueryMap())
            if (expandDefaultDocumentTags) put("expand", "default_document_tags")
        }
        return callList("Failed to list templates", TemplateListItem::class.java) {
            http.get("/accounts/${pathSegment(id)}/templates", query)
        }
    }

    /**
     * Fetches a template by ID, including signer roles and page fields.
     *
     * Sends `GET /accounts/{accountId}/templates/{templateId}` with no request body. Response
     * `data` is the complete template, including every page with its placed fields:
     * ```json
     * {
     *   "resource": "template",
     *   "team_id": null, "id": "template-placeholder", "name": "template.pdf",
     *   "document_name": "Service agreement", "message": "Please review and sign",
     *   "status": "Ready",
     *   "pages": [{
     *     "id": "page-1", "number": 1, "height": 2100, "width": 1275,
     *     "download_url": "https://api.assinafy.com.br/v1/documents/doc1/pages/page-1/download",
     *     "fields": [{
     *       "id": "tf-1", "field_id": "field-1", "role_id": "role-1", "label": "Signature",
     *       "display_settings": { "left": 72, "top": 640, "width": 180, "height": 40, "fontSize": 12 },
     *       "created_at": "2026-05-14T12:00:00Z", "updated_at": "2026-05-14T12:00:00Z"
     *     }]
     *   }],
     *   "roles": [{ "id": "role-1", "name": "Editor", "assignment_type": "Editor",
     *               "created_at": "2026-05-14T12:00:00Z", "updated_at": "2026-05-14T12:00:00Z" }],
     *   "tags": [{ "id": "tag-1", "name": "Contracts" }],
     *   "default_document_tags": [{ "id": "tag-1", "name": "Contracts" }],
     *   "created_at": "2026-05-14T12:00:00Z", "updated_at": "2026-05-14T12:00:00Z"
     * }
     * ```
     *
     * This compatibility endpoint exists on deployed Assinafy environments even though the current
     * public OpenAPI document omits the single-template read.
     *
     * @param templateId Stable template identifier.
     * @param accountId Account override; otherwise the client's default account is used.
     * @return Complete template.
     */
    suspend fun get(templateId: String, accountId: String? = null): Template {
        val id = accountId(accountId)
        val tmplId = requireId(templateId, "Template ID")
        return call("Failed to fetch template", Template::class.java) {
            http.get("/accounts/${pathSegment(id)}/templates/${pathSegment(tmplId)}")
        }
    }
}

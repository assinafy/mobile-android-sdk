package com.assinafy.sdk.resources

import com.assinafy.sdk.DocumentArtifact
import com.assinafy.sdk.DocumentExpansion
import com.assinafy.sdk.DocumentStatus
import com.assinafy.sdk.Logger
import com.assinafy.sdk.NoOpLogger
import com.assinafy.sdk.SdkConstants
import com.assinafy.sdk.exceptions.ValidationException
import com.assinafy.sdk.http.ApiHttpClient
import com.assinafy.sdk.models.AccessTokenDelivery
import com.assinafy.sdk.models.DocumentActivity
import com.assinafy.sdk.models.DocumentDetails
import com.assinafy.sdk.models.DocumentListItem
import com.assinafy.sdk.models.DocumentRetention
import com.assinafy.sdk.models.DocumentStatusInfo
import com.assinafy.sdk.models.DocumentUploadResponse
import com.assinafy.sdk.models.DocumentVerification
import com.assinafy.sdk.models.PaginatedResult
import com.assinafy.sdk.models.PublicDocumentInfo
import com.assinafy.sdk.models.Signer
import com.assinafy.sdk.models.SigningProgress
import com.assinafy.sdk.models.Tag
import com.assinafy.sdk.request.ConfirmSignerDataRequest
import com.assinafy.sdk.request.CreateDocumentFromTemplateRequest
import com.assinafy.sdk.request.ListParams
import com.assinafy.sdk.request.TemplateSigner
import com.assinafy.sdk.util.ApiValidator
import com.assinafy.sdk.util.requireValidEmail
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Document operations: upload, list/fetch, readiness polling, downloads, activities, status helpers,
 * template-based creation, signature verification, and per-document tag attachment.
 * API failures surface as [com.assinafy.sdk.exceptions.ApiException]; transport failures surface as
 * [com.assinafy.sdk.exceptions.NetworkException].
 *
 * ### The document payload
 *
 * Every operation here that returns a document answers with this `data` shape. Methods below
 * document only what they add to or omit from it.
 *
 * ```json
 * {
 *   "resource": "document",
 *   "team_id": null,
 *   "id": "identifier-placeholder",
 *   "account_id": "identifier-placeholder",
 *   "template_id": null,
 *   "name": "document.pdf",
 *   "status": "pending_signature",
 *   "artifacts": {"original": "https://api.assinafy.com.br/v1/documents/doc1/download/original"},
 *   "is_closed": false,
 *   "signing_url": "https://api.assinafy.com.br/v1/sign/doc1",
 *   "decline_reason": null,
 *   "declined_by": null,
 *   "tags": [{"id": "tag-1", "name": "Contracts"}],
 *   "assignment": {"resource": "assignment", "id": "identifier-placeholder", "sender_email": "sender@example.com", "method": "virtual", "expires_at": null, "message": "Please review and sign", "signers": [{"resource": "signer", "id": "identifier-placeholder", "full_name": "John Signer", "email": "john@example.com", "whatsapp_phone_number": "+5548999990000", "has_accepted_terms": false, "verification_method": "Email", "notification_methods": ["Email"], "step": 1, "notified": true, "completed": true, "notification_history": []}], "copy_receivers": [], "items": [{"id": "item-1", "page": null, "signer": {}, "field": {}, "display_settings": null, "value": null, "completed": true}], "summary": {"signer_count": 1, "completed_count": 1, "signers": []}, "signing_urls": [{"signer_id": "identifier-placeholder", "url": "https://api.assinafy.com.br/v1/sign/doc1?email=john@example.com"}], "document_id": "document-placeholder", "created_at": "2026-01-01T00:00:00Z"},
 *   "pages": [{"id": "identifier-placeholder", "number": 1, "height": 2100, "width": 1275, "download_url": "https://api.assinafy.com.br/v1/documents/doc1/pages/1a/download"}],
 *   "created_at": "2026-06-03T03:54:16Z",
 *   "updated_at": "2026-06-03T03:54:16Z",
 *   "verification_code": null,
 *   "verification_url": null
 * }
 * ```
 *
 * A list, search, or upload projection omits fields it has not computed yet, which is why those
 * members are nullable on the model.
 */
class DocumentResource internal constructor(
    http: ApiHttpClient,
    defaultAccountId: String? = null,
    logger: Logger = NoOpLogger,
    private val publicHttp: ApiHttpClient = http,
) : BaseResource(http, defaultAccountId, logger) {

    /**
     * Uploads a document (`POST /accounts/{accountId}/documents`, multipart). Validated locally:
     * must be a non-empty PDF, DOC, DOCX, or ODT file of at most 25 MB. Office documents are
     * converted to PDF by the service; the resulting PDF accepts at most 2,000 pages.
     *
     * The default multipart body contains only `file`. The team overload also sends `team_id`.
     * The PDF metadata overload adds legacy `name` and `metadata` parts.
     *
     * Wire operation: `POST /v1/accounts/{accountId}/documents`.
     *
     * Request body (`multipart/form-data`; optional members may be omitted):
     * ```json
     * {
     *   "file": "<binary bytes>"
     * }
     * ```
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "resource": "document",
     *   "team_id": null,
     *   "id": "id-placeholder",
     *   "account_id": "account-id-placeholder",
     *   "template_id": null,
     *   "name": "Example",
     *   "status": "uploaded",
     *   "artifacts": {},
     *   "is_closed": false,
     *   "signing_url": null,
     *   "decline_reason": null,
     *   "declined_by": null,
     *   "tags": [],
     *   "assignment": null,
     *   "pages": [],
     *   "created_at": "2026-01-01T00:00:00Z",
     *   "updated_at": "2026-01-01T00:00:00Z",
     *   "verification_code": null,
     *   "verification_url": null
     * }
     * ```
     *
     * @param fileData Complete PDF, DOC, DOCX, or ODT bytes with the matching file signature.
     * @param fileName Multipart file name ending in `.pdf`, `.doc`, `.docx`, or `.odt`.
     * @param metadata Optional legacy metadata serialized as a JSON string part. This extension is
     * supported only for PDF uploads.
     * @param accountId Account override; otherwise the client's default account is used.
     * @return Uploaded document identity and initial processing state.
     * @throws com.assinafy.sdk.exceptions.ValidationException on an unsupported, mismatched,
     * empty, or oversized file, or when [metadata] accompanies a non-PDF file.
     */
    suspend fun upload(
        fileData: ByteArray,
        fileName: String,
        metadata: Map<String, Any>? = null,
        accountId: String? = null,
    ): DocumentUploadResponse = uploadDocument(fileData, fileName, metadata, accountId, null)

    /**
     * Uploads directly to a team with `POST /v1/accounts/{accountId}/documents`.
     * The sender must be an owner or belong to the team. No workspace-wide upload is attempted on failure.
     *
     * Multipart request
     * ```json
     * {"file":"<binary bytes>","team_id":"team-1"}
     * ```
     * Response 200 `data`
     * ```json
     * {"resource":"document","id":"doc-1","account_id":"account-1","team_id":"team-1","template_id":null,
     *  "name":"Agreement.pdf","status":"uploaded","artifacts":{},"is_closed":false,"signing_url":null,
     *  "decline_reason":null,"declined_by":null,"tags":[],"assignment":null,"pages":[],
     *  "created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-01T00:00:00Z",
     *  "verification_code":null,"verification_url":null}
     * ```
     */
    suspend fun upload(fileData: ByteArray, fileName: String, teamId: String, accountId: String? = null): DocumentUploadResponse =
        uploadDocument(fileData, fileName, null, accountId, requireId(teamId, "Team ID"))

    /**
     * Uploads with `POST /v1/accounts/{accountId}/documents` and an `Idempotency-Key` header.
     * A repeated explicit call with the same key after a lost response returns the first result; a
     * key still in progress answers 409 `IdempotencyKeyInUse`. The SDK never replays the request itself.
     *
     * Multipart request
     * ```json
     * {"file":"<binary bytes>","team_id":"team-1"}
     * ```
     * Response 200 `data`
     * ```json
     * {"resource":"document","id":"doc-1","account_id":"account-1","team_id":"team-1","template_id":null,
     *  "name":"Agreement.pdf","status":"uploaded","artifacts":{},"is_closed":false,"signing_url":null,
     *  "decline_reason":null,"declined_by":null,"tags":[],"assignment":null,"pages":[],
     *  "created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-01T00:00:00Z",
     *  "verification_code":null,"verification_url":null}
     * ```
     *
     * @param fileData Complete PDF, DOC, DOCX, or ODT bytes with the matching file signature.
     * @param fileName Multipart file name with the matching extension.
     * @param teamId Team that receives the document; null leaves it visible throughout the workspace.
     * @param idempotencyKey Unique printable ASCII key for this document.
     * @param accountId Account override; null uses the client's default account.
     * @return Uploaded document identity and initial processing state.
     */
    suspend fun upload(
        fileData: ByteArray,
        fileName: String,
        teamId: String?,
        idempotencyKey: String,
        accountId: String?,
    ): DocumentUploadResponse {
        ApiValidator.requireIdempotencyKey(idempotencyKey)
        return uploadDocument(fileData, fileName, null, accountId, teamId?.let { requireId(it, "Team ID") }, idempotencyKey)
    }

    private suspend fun uploadDocument(
        fileData: ByteArray,
        fileName: String,
        metadata: Map<String, Any>?,
        accountId: String?,
        teamId: String?,
        idempotencyKey: String? = null,
    ): DocumentUploadResponse {
        val contentType = validateUpload(fileData, fileName)
        if (metadata != null && contentType != PDF_CONTENT_TYPE) {
            throw ValidationException("Metadata is supported only for PDF uploads", mapOf("fileName" to fileName))
        }
        val id = accountId(accountId)
        logger.info("Uploading document", mapOf("fileName" to fileName, "size" to fileData.size))
        val document = call("Document upload failed", DocumentUploadResponse::class.java) {
            val path = "/accounts/${pathSegment(id)}/documents"
            if (idempotencyKey != null) {
                http.postDocumentIdempotent(path, fileName, fileData, contentType, teamId, idempotencyKey)
            } else if (teamId != null) {
                http.postTeamDocument(path, fileName, fileData, contentType, teamId)
            } else if (metadata == null) {
                http.postMultipartFile(path, "file", fileName, fileData, contentType)
            } else {
                http.postMultipart(path, fileName, fileData, fileName, toJson(metadata))
            }
        }
        if (document.id.isBlank()) {
            throw ValidationException("Upload succeeded but no document ID was returned")
        }
        logger.info("Document uploaded", mapOf("documentId" to document.id))
        return document
    }

    /**
     * Lists documents (`GET /accounts/{accountId}/documents`).
     *
     * Request body: none. Query: `status`, `envelope_id`, `method`, `search`, `tags`, `sort`, `page`, `per-page`.
     * Response `data` is an array of the document payload documented on this class, and `X-Pagination-*` headers are
     * exposed through [PaginatedResult.meta].
     *
     * Wire operation: `GET /v1/accounts/{accountId}/documents`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * [
     *   {
     *     "resource": "document",
     *     "team_id": null,
     *     "id": "id-placeholder",
     *     "account_id": "account-id-placeholder",
     *     "template_id": null,
     *     "name": "Example",
     *     "status": "certificated",
     *     "artifacts": {},
     *     "is_closed": true,
     *     "signing_url": "https://example.com/resource",
     *     "decline_reason": null,
     *     "declined_by": {"resource": "signer", "id": "id-placeholder", "full_name": "Example", "email": null, "whatsapp_phone_number": null, "government_id": null, "has_accepted_terms": true},
     *     "tags": [{"id": "id-placeholder", "name": "Example"}],
     *     "assignment": {"resource": "assignment", "id": "id-placeholder", "sender_email": "person@example.com", "method": "virtual", "expires_at": null, "message": null, "signers": [{"resource": "signer", "id": "id-placeholder", "full_name": "Example", "email": null, "whatsapp_phone_number": null, "government_id": null, "has_accepted_terms": true, "verification_method": null, "identity_verification_status": null, "notification_methods": ["Email"], "step": 1, "notified": true, "completed": true, "notification_history": [{"event": "signature_request", "status": "sent", "error_code": null, "error_message": null, "sent_at": null, "failed_at": null}]}], "copy_receivers": [{"resource": "signer", "id": "id-placeholder", "full_name": "Example", "email": null, "whatsapp_phone_number": null, "government_id": null, "has_accepted_terms": true}], "items": [{"id": "id-placeholder", "page": {"id": "id-placeholder", "number": 1, "height": 1, "width": 1, "download_url": "https://example.com/resource"}, "signer": {"resource": "signer", "id": "id-placeholder", "full_name": "Example", "email": null, "whatsapp_phone_number": null, "government_id": null, "has_accepted_terms": true}, "field": {"resource": "field", "id": "id-placeholder", "name": "Example", "type": "text", "regex": null, "is_pre_defined": true, "is_active": true, "is_required": true, "is_standard": true, "is_read_only": true, "is_visible": true}, "display_settings": {"left": 1, "top": 1, "width": 1, "height": 1, "fontFamily": "Arial", "fontSize": 1, "backgroundColor": "#D5EBFF"}, "value": null, "completed": true}], "summary": {"signer_count": 1, "completed_count": 1, "signers": [{"resource": "signer", "id": "id-placeholder", "full_name": "Example", "email": null, "whatsapp_phone_number": null, "government_id": null, "has_accepted_terms": true}]}, "signing_urls": [{"signer_id": "signer-id-placeholder", "url": "https://example.com/resource"}], "document_id": "document-placeholder", "created_at": "2026-01-01T00:00:00Z"},
     *     "pages": [{"id": "id-placeholder", "number": 1, "height": 1, "width": 1, "download_url": "https://example.com/resource"}],
     *     "created_at": "2026-01-01T00:00:00Z",
     *     "updated_at": "2026-01-01T00:00:00Z",
     *     "verification_code": null,
     *     "verification_url": null
     *   }
     * ]
     * ```
     *
     * @param params Status, envelope, method, search, tag-ID, sort, and pagination filters.
     * @param accountId Account override; otherwise the client's default account is used.
     * @return Matching document summaries and optional pagination-header metadata.
     */
    suspend fun list(params: ListParams = ListParams(), accountId: String? = null): PaginatedResult<DocumentListItem> {
        val id = accountId(accountId)
        return callList("Failed to list documents", DocumentListItem::class.java) {
            http.get("/accounts/${pathSegment(id)}/documents", params.toQueryMap())
        }
    }

    /**
     * Lightweight document search (`GET /accounts/{accountId}/documents/search`). Returns the same
     * [DocumentListItem] shape and accepts the same filters, sort and pagination as [list].
     *
     * Request body: none. Response `data` is an array of the document payload documented on this class.
     *
     * Wire operation: `GET /v1/accounts/{accountId}/documents/search`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * [
     *   {
     *     "resource": "document",
     *     "team_id": null,
     *     "id": "id-placeholder",
     *     "account_id": "account-id-placeholder",
     *     "template_id": null,
     *     "name": "Example",
     *     "status": "certificated",
     *     "artifacts": {},
     *     "is_closed": true,
     *     "signing_url": "https://example.com/resource",
     *     "decline_reason": null,
     *     "declined_by": {"resource": "signer", "id": "id-placeholder", "full_name": "Example", "email": null, "whatsapp_phone_number": null, "government_id": null, "has_accepted_terms": true},
     *     "tags": [{"id": "id-placeholder", "name": "Example"}],
     *     "created_at": "2026-01-01T00:00:00Z",
     *     "updated_at": "2026-01-01T00:00:00Z",
     *     "verification_code": null,
     *     "verification_url": null
     *   }
     * ]
     * ```
     *
     * @param query Optional partial document-name search.
     * @param status Optional exact status filter.
     * @param page Optional one-based results page.
     * @param perPage Optional records-per-page limit.
     * @param accountId Account override; otherwise the client's default account is used.
     * @return Matching document summaries and optional pagination-header metadata.
     */
    suspend fun search(
        query: String? = null,
        status: String? = null,
        page: Int? = null,
        perPage: Int? = null,
        accountId: String? = null,
    ): PaginatedResult<DocumentListItem> = search(
        ListParams(page = page, perPage = perPage, search = query?.takeIf { it.isNotBlank() }, status = status?.takeIf { it.isNotBlank() }),
        accountId,
    )

    /**
     * Lightweight document search (`GET /accounts/{accountId}/documents/search`). Returns the same
     * [DocumentListItem] shape and accepts the same filters, sort and pagination as [list].
     *
     * Request body: none. Response `data` is an array of the document payload documented on this class.
     *
     * Wire operation: `GET /v1/accounts/{accountId}/documents/search`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * [
     *   {
     *     "resource": "document",
     *     "team_id": null,
     *     "id": "id-placeholder",
     *     "account_id": "account-id-placeholder",
     *     "template_id": null,
     *     "name": "Example",
     *     "status": "certificated",
     *     "artifacts": {},
     *     "is_closed": true,
     *     "signing_url": "https://example.com/resource",
     *     "decline_reason": null,
     *     "declined_by": {"resource": "signer", "id": "id-placeholder", "full_name": "Example", "email": null, "whatsapp_phone_number": null, "government_id": null, "has_accepted_terms": true},
     *     "tags": [{"id": "id-placeholder", "name": "Example"}],
     *     "created_at": "2026-01-01T00:00:00Z",
     *     "updated_at": "2026-01-01T00:00:00Z",
     *     "verification_code": null,
     *     "verification_url": null
     *   }
     * ]
     * ```
     *
     * @param params Search, status, pagination and sort (name or updated_at, optionally prefixed with minus).
     * @param accountId Workspace override.
     * @return Matching documents with pagination metadata.
     */
    suspend fun search(params: ListParams, accountId: String? = null): PaginatedResult<DocumentListItem> =
        search(params, expandAwaitingCertification = false, accountId)

    /**
     * GET /v1/accounts/{accountId}/documents/search with optional expand=awaiting_certification. No request body.
     * Response data uses the search projection above with an additional boolean when expanded.
     * ```json
     * [{"resource":"document","id":"doc-1","name":"Agreement","status":"pending_signature","awaiting_certification":true}]
     * ```
     */
    suspend fun search(params: ListParams, expandAwaitingCertification: Boolean, accountId: String? = null): PaginatedResult<DocumentListItem> {
        val id = accountId(accountId)
        val query = buildMap {
            putAll(params.toQueryMap())
            if (expandAwaitingCertification) put("expand", DocumentExpansion.AWAITING_CERTIFICATION)
        }
        return callList("Failed to search documents", DocumentListItem::class.java) {
            http.get("/accounts/${pathSegment(id)}/documents/search", query)
        }
    }

    /**
     * Fetches full document details, including assignment and pages (`GET /documents/{documentId}`).
     *
     * Wire operation: `GET /v1/documents/{documentId}`
     *
     * Request body: none.
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * {
     *   "resource": "document",
     *   "team_id": null,
     *   "id": "id-placeholder",
     *   "account_id": "account-id-placeholder",
     *   "template_id": null,
     *   "name": "document.pdf",
     *   "status": "pending_signature",
     *   "artifacts": {
     *     "original": "https://example.com/resource"
     *   },
     *   "is_closed": false,
     *   "signing_url": "https://example.com/resource",
     *   "verification_code": "verification-code-placeholder",
     *   "verification_url": "https://example.com/resource",
     *   "decline_reason": null,
     *   "declined_by": {
     *     "resource": "signer",
     *     "language": null,
     *     "id": "id-placeholder",
     *     "full_name": "Example Person",
     *     "email": "person@example.com",
     *     "whatsapp_phone_number": "+5548999990000",
     *     "government_id": "government-id-placeholder",
     *     "has_accepted_terms": false
     *   },
     *   "tags": [
     *     {
     *       "id": "example",
     *       "name": "example",
     *       "color": "ff8800"
     *     }
     *   ],
     *   "assignment": {
     *     "resource": "assignment",
     *     "id": "id-placeholder",
     *     "document_id": "document-id-placeholder",
     *     "created_at": "2026-06-03T03:54:16Z",
     *     "sender_email": "person@example.com",
     *     "method": "virtual",
     *     "expires_at": null,
     *     "message": "example",
     *     "signers": [
     *       {
     *         "resource": "signer",
     *         "language": null,
     *         "id": "id-placeholder",
     *         "full_name": "Example Person",
     *         "email": "person@example.com",
     *         "whatsapp_phone_number": "+5548999990000",
     *         "government_id": "government-id-placeholder",
     *         "has_accepted_terms": false,
     *         "verification_method": "Email",
     *         "notification_methods": [
     *           "Email"
     *         ],
     *         "step": 1,
     *         "notified": true,
     *         "identity_verification_status": "InReview",
     *         "completed": true,
     *         "notification_history": [
     *           {
     *             "event": "signature_request",
     *             "status": "failed",
     *             "error_code": "MailboxFull",
     *             "error_message": "A caixa de entrada do destinatário está cheia. Peça ao signatário para liberar espaço ou use outro e-mail.",
     *             "sent_at": "2026-07-07T12:00:00Z",
     *             "failed_at": "2026-07-07T12:05:00Z"
     *           }
     *         ]
     *       }
     *     ],
     *     "hide_signers": false,
     *     "hide_signer_count": false,
     *     "copy_receivers": [
     *       {}
     *     ],
     *     "items": [
     *       {
     *         "id": "example",
     *         "page": {
     *           "id": "id-placeholder",
     *           "number": 1,
     *           "height": 2100,
     *           "width": 1275,
     *           "download_url": "https://example.com/resource"
     *         },
     *         "signer": {},
     *         "field": {},
     *         "display_settings": null,
     *         "value": null,
     *         "completed": true
     *       }
     *     ],
     *     "summary": {
     *       "signer_count": 1,
     *       "completed_count": 1,
     *       "signers": [
     *         {}
     *       ]
     *     },
     *     "signing_urls": [
     *       {
     *         "signer_id": "example",
     *         "url": "https://example.com/resource",
     *         "embedded": false
     *       }
     *     ]
     *   },
     *   "pages": [
     *     {
     *       "id": "id-placeholder",
     *       "number": 1,
     *       "height": 2100,
     *       "width": 1275,
     *       "download_url": "https://example.com/resource"
     *     }
     *   ],
     *   "envelope_id": null,
     *   "envelope": {
     *     "id": "id-placeholder",
     *     "name": "Contrato de prestação de serviços"
     *   },
     *   "has_contract": true,
     *   "created_at": "2026-06-03T03:54:16Z",
     *   "updated_at": "2026-06-03T03:54:16Z"
     * }
     * ```
     * @param documentId Stable document identifier.
     * @return Complete document state.
     * @throws ValidationException if [documentId] is blank.
     */
    suspend fun details(documentId: String): DocumentDetails = details(documentId, emptySet())

    /**
     * Get document. Optional expand=envelope_id,envelope; omitted by default.
     *
     * Wire operation: `GET /v1/documents/{documentId}`.
     *
     * Request body: none.
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * {
     *   "resource": "document",
     *   "team_id": null,
     *   "id": "id-placeholder",
     *   "account_id": "account-id-placeholder",
     *   "template_id": null,
     *   "name": "document.pdf",
     *   "status": "pending_signature",
     *   "artifacts": {
     *     "original": "https://example.com/resource"
     *   },
     *   "is_closed": false,
     *   "signing_url": "https://example.com/resource",
     *   "verification_code": "verification-code-placeholder",
     *   "verification_url": "https://example.com/resource",
     *   "decline_reason": null,
     *   "declined_by": {
     *     "resource": "signer",
     *     "language": null,
     *     "id": "id-placeholder",
     *     "full_name": "Example Person",
     *     "email": "person@example.com",
     *     "whatsapp_phone_number": "+5548999990000",
     *     "government_id": "government-id-placeholder",
     *     "has_accepted_terms": false
     *   },
     *   "tags": [
     *     {
     *       "id": "example",
     *       "name": "example",
     *       "color": "ff8800"
     *     }
     *   ],
     *   "assignment": {
     *     "resource": "assignment",
     *     "id": "id-placeholder",
     *     "document_id": "document-id-placeholder",
     *     "created_at": "2026-06-03T03:54:16Z",
     *     "sender_email": "person@example.com",
     *     "method": "virtual",
     *     "expires_at": null,
     *     "message": "example",
     *     "signers": [
     *       {
     *         "resource": "signer",
     *         "language": null,
     *         "id": "id-placeholder",
     *         "full_name": "Example Person",
     *         "email": "person@example.com",
     *         "whatsapp_phone_number": "+5548999990000",
     *         "government_id": "government-id-placeholder",
     *         "has_accepted_terms": false,
     *         "verification_method": "Email",
     *         "notification_methods": [
     *           "Email"
     *         ],
     *         "step": 1,
     *         "notified": true,
     *         "identity_verification_status": "InReview",
     *         "completed": true,
     *         "notification_history": [
     *           {
     *             "event": "signature_request",
     *             "status": "failed",
     *             "error_code": "MailboxFull",
     *             "error_message": "A caixa de entrada do destinatário está cheia. Peça ao signatário para liberar espaço ou use outro e-mail.",
     *             "sent_at": "2026-07-07T12:00:00Z",
     *             "failed_at": "2026-07-07T12:05:00Z"
     *           }
     *         ]
     *       }
     *     ],
     *     "hide_signers": false,
     *     "hide_signer_count": false,
     *     "copy_receivers": [
     *       {}
     *     ],
     *     "items": [
     *       {
     *         "id": "example",
     *         "page": {
     *           "id": "id-placeholder",
     *           "number": 1,
     *           "height": 2100,
     *           "width": 1275,
     *           "download_url": "https://example.com/resource"
     *         },
     *         "signer": {},
     *         "field": {},
     *         "display_settings": null,
     *         "value": null,
     *         "completed": true
     *       }
     *     ],
     *     "summary": {
     *       "signer_count": 1,
     *       "completed_count": 1,
     *       "signers": [
     *         {}
     *       ]
     *     },
     *     "signing_urls": [
     *       {
     *         "signer_id": "example",
     *         "url": "https://example.com/resource",
     *         "embedded": false
     *       }
     *     ]
     *   },
     *   "pages": [
     *     {
     *       "id": "id-placeholder",
     *       "number": 1,
     *       "height": 2100,
     *       "width": 1275,
     *       "download_url": "https://example.com/resource"
     *     }
     *   ],
     *   "envelope_id": null,
     *   "envelope": {
     *     "id": "id-placeholder",
     *     "name": "Contrato de prestação de serviços"
     *   },
     *   "has_contract": true,
     *   "created_at": "2026-06-03T03:54:16Z",
     *   "updated_at": "2026-06-03T03:54:16Z"
     * }
     * ```
     */
    suspend fun details(documentId: String, expand: Set<String>): DocumentDetails {
        val id = requireId(documentId, "Document ID")
        if (expand.any { it !in DocumentExpansion.ALL }) throw ValidationException("Unsupported document expansion")
        return call("Failed to fetch document details", DocumentDetails::class.java) {
            http.get("/documents/${pathSegment(id)}", if (expand.isEmpty()) emptyMap() else mapOf("expand" to expand.joinToString(",")))
        }
    }

    /**
     * Alias for [details]; same request and response.
     *
     * Wire operation: `GET /v1/documents/{documentId}`.
     *
     * Request body: none.
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * {
     *   "resource": "document",
     *   "team_id": null,
     *   "id": "id-placeholder",
     *   "account_id": "account-id-placeholder",
     *   "template_id": null,
     *   "name": "document.pdf",
     *   "status": "pending_signature",
     *   "artifacts": {
     *     "original": "https://example.com/resource"
     *   },
     *   "is_closed": false,
     *   "signing_url": "https://example.com/resource",
     *   "verification_code": "verification-code-placeholder",
     *   "verification_url": "https://example.com/resource",
     *   "decline_reason": null,
     *   "declined_by": {
     *     "resource": "signer",
     *     "language": null,
     *     "id": "id-placeholder",
     *     "full_name": "Example Person",
     *     "email": "person@example.com",
     *     "whatsapp_phone_number": "+5548999990000",
     *     "government_id": "government-id-placeholder",
     *     "has_accepted_terms": false
     *   },
     *   "tags": [
     *     {
     *       "id": "example",
     *       "name": "example",
     *       "color": "ff8800"
     *     }
     *   ],
     *   "assignment": {
     *     "resource": "assignment",
     *     "id": "id-placeholder",
     *     "document_id": "document-id-placeholder",
     *     "created_at": "2026-06-03T03:54:16Z",
     *     "sender_email": "person@example.com",
     *     "method": "virtual",
     *     "expires_at": null,
     *     "message": "example",
     *     "signers": [
     *       {
     *         "resource": "signer",
     *         "language": null,
     *         "id": "id-placeholder",
     *         "full_name": "Example Person",
     *         "email": "person@example.com",
     *         "whatsapp_phone_number": "+5548999990000",
     *         "government_id": "government-id-placeholder",
     *         "has_accepted_terms": false,
     *         "verification_method": "Email",
     *         "notification_methods": [
     *           "Email"
     *         ],
     *         "step": 1,
     *         "notified": true,
     *         "identity_verification_status": "InReview",
     *         "completed": true,
     *         "notification_history": [
     *           {
     *             "event": "signature_request",
     *             "status": "failed",
     *             "error_code": "MailboxFull",
     *             "error_message": "A caixa de entrada do destinatário está cheia. Peça ao signatário para liberar espaço ou use outro e-mail.",
     *             "sent_at": "2026-07-07T12:00:00Z",
     *             "failed_at": "2026-07-07T12:05:00Z"
     *           }
     *         ]
     *       }
     *     ],
     *     "hide_signers": false,
     *     "hide_signer_count": false,
     *     "copy_receivers": [
     *       {}
     *     ],
     *     "items": [
     *       {
     *         "id": "example",
     *         "page": {
     *           "id": "id-placeholder",
     *           "number": 1,
     *           "height": 2100,
     *           "width": 1275,
     *           "download_url": "https://example.com/resource"
     *         },
     *         "signer": {},
     *         "field": {},
     *         "display_settings": null,
     *         "value": null,
     *         "completed": true
     *       }
     *     ],
     *     "summary": {
     *       "signer_count": 1,
     *       "completed_count": 1,
     *       "signers": [
     *         {}
     *       ]
     *     },
     *     "signing_urls": [
     *       {
     *         "signer_id": "example",
     *         "url": "https://example.com/resource",
     *         "embedded": false
     *       }
     *     ]
     *   },
     *   "pages": [
     *     {
     *       "id": "id-placeholder",
     *       "number": 1,
     *       "height": 2100,
     *       "width": 1275,
     *       "download_url": "https://example.com/resource"
     *     }
     *   ],
     *   "envelope_id": null,
     *   "envelope": {
     *     "id": "id-placeholder",
     *     "name": "Contrato de prestação de serviços"
     *   },
     *   "has_contract": true,
     *   "created_at": "2026-06-03T03:54:16Z",
     *   "updated_at": "2026-06-03T03:54:16Z"
     * }
     * ```
     * @param documentId Stable document identifier.
     * @return Complete document state.
     */
    suspend fun get(documentId: String): DocumentDetails = details(documentId)

    /**
     * Polls [details] until the document reaches a ready status (`metadata_ready`/`pending_signature`/
     * `certificated`). Throws if it reaches a terminal failure status or [maxWaitMs] elapses.
     *
     * Sends no request of its own: repeats `GET /documents/{documentId}` every [pollIntervalMs] and
     * returns the document payload documented on this class from the first ready response. Its budget is independent of
     * the client's per-request timeout because readiness spans several round trips plus server-side
     * PDF processing.
     *
     * Wire operation: `GET /v1/documents/{documentId}`.
     *
     * Request body: none.
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * {
     *   "resource": "document",
     *   "team_id": null,
     *   "id": "id-placeholder",
     *   "account_id": "account-id-placeholder",
     *   "template_id": null,
     *   "name": "document.pdf",
     *   "status": "pending_signature",
     *   "artifacts": {
     *     "original": "https://example.com/resource"
     *   },
     *   "is_closed": false,
     *   "signing_url": "https://example.com/resource",
     *   "verification_code": "verification-code-placeholder",
     *   "verification_url": "https://example.com/resource",
     *   "decline_reason": null,
     *   "declined_by": {
     *     "resource": "signer",
     *     "language": null,
     *     "id": "id-placeholder",
     *     "full_name": "Example Person",
     *     "email": "person@example.com",
     *     "whatsapp_phone_number": "+5548999990000",
     *     "government_id": "government-id-placeholder",
     *     "has_accepted_terms": false
     *   },
     *   "tags": [
     *     {
     *       "id": "example",
     *       "name": "example",
     *       "color": "ff8800"
     *     }
     *   ],
     *   "assignment": {
     *     "resource": "assignment",
     *     "id": "id-placeholder",
     *     "document_id": "document-id-placeholder",
     *     "created_at": "2026-06-03T03:54:16Z",
     *     "sender_email": "person@example.com",
     *     "method": "virtual",
     *     "expires_at": null,
     *     "message": "example",
     *     "signers": [
     *       {
     *         "resource": "signer",
     *         "language": null,
     *         "id": "id-placeholder",
     *         "full_name": "Example Person",
     *         "email": "person@example.com",
     *         "whatsapp_phone_number": "+5548999990000",
     *         "government_id": "government-id-placeholder",
     *         "has_accepted_terms": false,
     *         "verification_method": "Email",
     *         "notification_methods": [
     *           "Email"
     *         ],
     *         "step": 1,
     *         "notified": true,
     *         "identity_verification_status": "InReview",
     *         "completed": true,
     *         "notification_history": [
     *           {
     *             "event": "signature_request",
     *             "status": "failed",
     *             "error_code": "MailboxFull",
     *             "error_message": "A caixa de entrada do destinatário está cheia. Peça ao signatário para liberar espaço ou use outro e-mail.",
     *             "sent_at": "2026-07-07T12:00:00Z",
     *             "failed_at": "2026-07-07T12:05:00Z"
     *           }
     *         ]
     *       }
     *     ],
     *     "hide_signers": false,
     *     "hide_signer_count": false,
     *     "copy_receivers": [
     *       {}
     *     ],
     *     "items": [
     *       {
     *         "id": "example",
     *         "page": {
     *           "id": "id-placeholder",
     *           "number": 1,
     *           "height": 2100,
     *           "width": 1275,
     *           "download_url": "https://example.com/resource"
     *         },
     *         "signer": {},
     *         "field": {},
     *         "display_settings": null,
     *         "value": null,
     *         "completed": true
     *       }
     *     ],
     *     "summary": {
     *       "signer_count": 1,
     *       "completed_count": 1,
     *       "signers": [
     *         {}
     *       ]
     *     },
     *     "signing_urls": [
     *       {
     *         "signer_id": "example",
     *         "url": "https://example.com/resource",
     *         "embedded": false
     *       }
     *     ]
     *   },
     *   "pages": [
     *     {
     *       "id": "id-placeholder",
     *       "number": 1,
     *       "height": 2100,
     *       "width": 1275,
     *       "download_url": "https://example.com/resource"
     *     }
     *   ],
     *   "envelope_id": null,
     *   "envelope": {
     *     "id": "id-placeholder",
     *     "name": "Contrato de prestação de serviços"
     *   },
     *   "has_contract": true,
     *   "created_at": "2026-06-03T03:54:16Z",
     *   "updated_at": "2026-06-03T03:54:16Z"
     * }
     * ```
     * @param documentId Stable document identifier.
     * @param maxWaitMs Positive total polling budget in milliseconds.
     * @param pollIntervalMs Positive delay between API requests in milliseconds.
     * @return First document response whose status is in [DocumentStatus.READY].
     * @throws ValidationException for invalid timing values, a terminal failure status, or timeout.
     */
    suspend fun waitUntilReady(
        documentId: String,
        maxWaitMs: Long = SdkConstants.DEFAULT_MAX_WAIT_MS,
        pollIntervalMs: Long = SdkConstants.DEFAULT_POLL_INTERVAL_MS,
    ): DocumentDetails {
        val id = requireId(documentId, "Document ID")
        if (maxWaitMs <= 0) throw ValidationException("Maximum wait must be greater than zero")
        if (pollIntervalMs <= 0) throw ValidationException("Poll interval must be greater than zero")
        var attempts = 0
        logger.info("Waiting for document to be ready", mapOf("documentId" to id, "maxWaitMs" to maxWaitMs))
        val ready = withTimeoutOrNull(maxWaitMs) {
            var document: DocumentDetails
            do {
                attempts++
                document = details(id)
                logger.debug("Document status check", mapOf("attempts" to attempts, "status" to document.status))
                if (document.status in DocumentStatus.FAILED) {
                    throw ValidationException(
                        "Document processing failed with status: ${document.status}",
                        mapOf("status" to document.status),
                    )
                }
                if (document.status !in DocumentStatus.READY) delay(pollIntervalMs)
            } while (document.status !in DocumentStatus.READY)
            document
        }
        if (ready != null) return ready
        throw ValidationException(
            "Timeout waiting for document to be ready",
            mapOf("documentId" to id, "attempts" to attempts),
        )
    }

    /**
     * Downloads a document artifact as raw bytes (`GET /documents/{documentId}/download/{artifactName}`).
     * Defaults to the `certificated` artifact, which is only available once the document is completed;
     * use [DocumentArtifact.ORIGINAL] for the uploaded file.
     *
     * Request body: none. The response is the raw artifact, not the JSON envelope, and its bytes
     * are returned unchanged. An artifact that does not exist yet answers `404`.
     *
     * Wire operation: `GET /v1/documents/{documentId}/download/{artifactName}`.
     *
     * Request body: none.
     *
     * Response 200: raw binary bytes (`application/pdf`), without a JSON envelope.
     *
     * @param documentId Stable document identifier.
     * @param artifactName Artifact wire value from [DocumentArtifact].
     * @return Unmodified PDF or ZIP response bytes.
     * @throws ValidationException if either identifier is blank.
     */
    suspend fun download(documentId: String, artifactName: String = DocumentArtifact.CERTIFICATED): ByteArray {
        val id = requireId(documentId, "Document ID")
        val artifact = requireId(artifactName, "Artifact name")
        return callBinary("Failed to download document") {
            http.getBinary("/documents/${pathSegment(id)}/download/${pathSegment(artifact)}")
        }
    }

    /**
     * Downloads the document thumbnail (`GET /documents/{documentId}/thumbnail`).
     *
     * Request body: none. The response is the raw image, not the JSON envelope; its bytes are
     * returned unchanged.
     *
     * Wire operation: `GET /v1/documents/{documentId}/thumbnail`.
     *
     * Request body: none.
     *
     * Response 200: raw binary bytes (`image` media types), without a JSON envelope.
     *
     * @param documentId Stable document identifier.
     * @return Unmodified thumbnail image bytes.
     * @param certificated Request artifact=certificated with signatures and stamps. Never cache these renders.
     */
    @JvmOverloads
    suspend fun thumbnail(documentId: String, certificated: Boolean = false): ByteArray {
        val id = requireId(documentId, "Document ID")
        return callBinary("Failed to download document thumbnail") {
            http.getBinary("/documents/${pathSegment(id)}/thumbnail" + renderQuery(certificated))
        }
    }

    /**
     * Downloads a page image (`GET /documents/{documentId}/pages/{pageId}/download`).
     *
     * Request body: none. The response is the raw 150-DPI page image, not the JSON envelope, which
     * is the coordinate space `display_settings` positions collect fields in.
     *
     * Wire operation: `GET /v1/documents/{documentId}/pages/{pageId}/download`.
     *
     * Request body: none.
     *
     * Response 200: raw binary bytes (`image` media types), without a JSON envelope.
     *
     * @param documentId Stable document identifier.
     * @param pageId Page identifier from [DocumentDetails.pages].
     * @return Unmodified page image bytes.
     * @param certificated Request artifact=certificated with signatures and stamps. Never cache these renders.
     */
    @JvmOverloads
    suspend fun downloadPage(documentId: String, pageId: String, certificated: Boolean = false): ByteArray {
        val docId = requireId(documentId, "Document ID")
        val pid = requireId(pageId, "Page ID")
        return callBinary("Failed to download page") {
            http.getBinary("/documents/${pathSegment(docId)}/pages/${pathSegment(pid)}/download" + renderQuery(certificated))
        }
    }

    /**
     * Returns the document's activity log (`GET /documents/{documentId}/activities`).
     *
     * Request body: none. Response `data` is one entry per recorded event, each carrying a snapshot
     * of the event `payload` and the requesting `origin`:
     *
     * Wire operation: `GET /v1/documents/{documentId}/activities`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * [
     *   {
     *     "id": 1,
     *     "event": "assignment_created",
     *     "message": "example",
     *     "payload": {},
     *     "origin": {"ip": "203.0.113.7", "user-agent": "example", "location": {"city": "Florianópolis", "region": "Santa Catarina", "region_code": "SC", "country": "BR", "continent": "SA", "postal_code": "88000", "metro_code": "807", "latitude": "-27.59", "longitude": "-48.54", "timezone": "America/Sao_Paulo"}},
     *     "created_at": "2026-01-01T00:00:00Z"
     *   }
     * ]
     * ```
     *
     * @param documentId Stable document identifier.
     * @return First activity page; use the ListParams overload to read subsequent pages.
     */
    suspend fun activities(documentId: String): List<DocumentActivity> = activities(documentId, ListParams()).data

    /**
     * Returns the document's activity log (`GET /documents/{documentId}/activities`).
     *
     * Request body: none. Response `data` is one entry per recorded event, each carrying a snapshot
     * of the event `payload` and the requesting `origin`:
     *
     * Wire operation: `GET /v1/documents/{documentId}/activities`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * [
     *   {
     *     "id": 1,
     *     "event": "assignment_created",
     *     "message": "example",
     *     "payload": {},
     *     "origin": {"ip": "203.0.113.7", "user-agent": "example", "location": {"city": "Florianópolis", "region": "Santa Catarina", "region_code": "SC", "country": "BR", "continent": "SA", "postal_code": "88000", "metro_code": "807", "latitude": "-27.59", "longitude": "-48.54", "timezone": "America/Sao_Paulo"}},
     *     "created_at": "2026-01-01T00:00:00Z"
     *   }
     * ]
     * ```
     *
     * @param documentId Stable document identifier.
     * @param params Pagination and sort: id for oldest first, -id (default) for newest first.
     * @return Activity page with X-Pagination-* metadata.
     */
    suspend fun activities(documentId: String, params: ListParams): PaginatedResult<DocumentActivity> {
        val id = requireId(documentId, "Document ID")
        val query = params.toQueryMap().filterKeys { it in setOf("page", "per-page", "sort") }
        return callList("Failed to fetch document activities", DocumentActivity::class.java) {
            http.get("/documents/${pathSegment(id)}/activities", query)
        }
    }

    /**
     * Cancels a document that is awaiting signatures or identity review and keeps its files and
     * history. The resulting status is `rejected_by_user`. A document in an open envelope must be
     * cancelled through the envelope or removed from it; a document whose signers all completed
     * cannot be cancelled.
     *
     * Wire operation: `PUT /v1/documents/{documentId}/cancel`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`):
     * ```json
     * {
     *   "resource": "document",
     *   "team_id": null,
     *   "id": "id-placeholder",
     *   "account_id": "account-id-placeholder",
     *   "template_id": null,
     *   "name": "document.pdf",
     *   "status": "rejected_by_user",
     *   "artifacts": {
     *     "original": "https://example.com/resource",
     *     "thumbnail": "https://example.com/resource",
     *     "certificated": null,
     *     "certificate-page": null,
     *     "bundle": null,
     *     "pades": null
     *   },
     *   "is_closed": true,
     *   "signing_url": "https://example.com/resource",
     *   "verification_code": null,
     *   "verification_url": null,
     *   "decline_reason": null,
     *   "declined_by": null,
     *   "tags": [],
     *   "assignment": {
     *     "resource": "assignment",
     *     "id": "assignment-id-placeholder",
     *     "document_id": "id-placeholder",
     *     "sender_email": "sender@example.com",
     *     "method": "virtual",
     *     "expires_at": null,
     *     "message": null,
     *     "signers": [],
     *     "copy_receivers": [],
     *     "items": [],
     *     "summary": {"signer_count": 0, "completed_count": 0, "signers": []},
     *     "signing_urls": [],
     *     "created_at": "2026-01-01T00:00:00Z"
     *   },
     *   "pages": [
     *     {
     *       "id": "page-id-placeholder",
     *       "number": 1,
     *       "height": 2100,
     *       "width": 1275,
     *       "download_url": "https://example.com/resource"
     *     }
     *   ],
     *   "envelope_id": null,
     *   "envelope": null,
     *   "has_contract": false,
     *   "created_at": "2026-01-01T00:00:00Z",
     *   "updated_at": "2026-01-01T00:00:00Z"
     * }
     * ```
     *
     * @param documentId Stable document identifier.
     * @return Cancelled document, retained with its files and history.
     * @throws ValidationException if [documentId] is blank.
     */
    suspend fun cancel(documentId: String): DocumentDetails {
        val id = requireId(documentId, "Document ID")
        return call("Failed to cancel document", DocumentDetails::class.java) {
            http.put("/documents/${pathSegment(id)}/cancel")
        }
    }

    /**
     * Wire operation: `DELETE /v1/documents/{documentId}`
     *
     * Request body: none.
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * []
     * ```
     * @param documentId Stable document identifier.
     */
    suspend fun delete(documentId: String) {
        deleteDocument(documentId, null)
    }

    /**
     * Deletes a document only when its assignment state matches the requested guard.
     *
     * Wire operation: `DELETE /v1/documents/{documentId}?unassigned_only={boolean}`
     *
     * Request body: none.
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * []
     * ```
     *
     * @param documentId Stable document identifier.
     * @param unassignedOnly When true, refuses to delete a document that already has an assignment.
     * When false, explicitly permits the server's ordinary deletion rules.
     */
    suspend fun delete(documentId: String, unassignedOnly: Boolean) {
        deleteDocument(documentId, unassignedOnly)
    }

    private suspend fun deleteDocument(documentId: String, unassignedOnly: Boolean?) {
        val id = requireId(documentId, "Document ID")
        val query = queryString("unassigned_only" to unassignedOnly)
        callVoid("Failed to delete document") { http.delete("/documents/${pathSegment(id)}$query") }
    }

    /**
     * Renames a document (`PATCH /documents/{documentId}`, body `{"name": ...}`). The service
     * allows rename before assignment while status is `uploaded` or `metadata_ready`, and
     * normalizes diacritics and unsupported characters. The name is required and limited to 255
     * characters. Returns the updated document.
     *
     * Wire operation: `PATCH /v1/documents/{documentId}`
     *
     * Request body (`application/json`; optional fields may be omitted):
     * ```json
     * {
     *   "name": "Service agreement.pdf"
     * }
     * ```
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * {
     *   "resource": "document",
     *   "team_id": null,
     *   "id": "id-placeholder",
     *   "account_id": "account-id-placeholder",
     *   "template_id": null,
     *   "name": "document.pdf",
     *   "status": "pending_signature",
     *   "artifacts": {
     *     "original": "https://example.com/resource"
     *   },
     *   "is_closed": false,
     *   "signing_url": "https://example.com/resource",
     *   "verification_code": "verification-code-placeholder",
     *   "verification_url": "https://example.com/resource",
     *   "decline_reason": null,
     *   "declined_by": {
     *     "resource": "signer",
     *     "language": null,
     *     "id": "id-placeholder",
     *     "full_name": "Example Person",
     *     "email": "person@example.com",
     *     "whatsapp_phone_number": "+5548999990000",
     *     "government_id": "government-id-placeholder",
     *     "has_accepted_terms": false
     *   },
     *   "tags": [
     *     {
     *       "id": "example",
     *       "name": "example",
     *       "color": "ff8800"
     *     }
     *   ],
     *   "assignment": {
     *     "resource": "assignment",
     *     "id": "id-placeholder",
     *     "document_id": "document-id-placeholder",
     *     "created_at": "2026-06-03T03:54:16Z",
     *     "sender_email": "person@example.com",
     *     "method": "virtual",
     *     "expires_at": null,
     *     "message": "example",
     *     "signers": [
     *       {
     *         "resource": "signer",
     *         "language": null,
     *         "id": "id-placeholder",
     *         "full_name": "Example Person",
     *         "email": "person@example.com",
     *         "whatsapp_phone_number": "+5548999990000",
     *         "government_id": "government-id-placeholder",
     *         "has_accepted_terms": false,
     *         "verification_method": "Email",
     *         "notification_methods": [
     *           "Email"
     *         ],
     *         "step": 1,
     *         "notified": true,
     *         "identity_verification_status": "InReview",
     *         "completed": true,
     *         "notification_history": [
     *           {
     *             "event": "signature_request",
     *             "status": "failed",
     *             "error_code": "MailboxFull",
     *             "error_message": "A caixa de entrada do destinatário está cheia. Peça ao signatário para liberar espaço ou use outro e-mail.",
     *             "sent_at": "2026-07-07T12:00:00Z",
     *             "failed_at": "2026-07-07T12:05:00Z"
     *           }
     *         ]
     *       }
     *     ],
     *     "hide_signers": false,
     *     "hide_signer_count": false,
     *     "copy_receivers": [
     *       {}
     *     ],
     *     "items": [
     *       {
     *         "id": "example",
     *         "page": {
     *           "id": "id-placeholder",
     *           "number": 1,
     *           "height": 2100,
     *           "width": 1275,
     *           "download_url": "https://example.com/resource"
     *         },
     *         "signer": {},
     *         "field": {},
     *         "display_settings": null,
     *         "value": null,
     *         "completed": true
     *       }
     *     ],
     *     "summary": {
     *       "signer_count": 1,
     *       "completed_count": 1,
     *       "signers": [
     *         {}
     *       ]
     *     },
     *     "signing_urls": [
     *       {
     *         "signer_id": "example",
     *         "url": "https://example.com/resource",
     *         "embedded": false
     *       }
     *     ]
     *   },
     *   "pages": [
     *     {
     *       "id": "id-placeholder",
     *       "number": 1,
     *       "height": 2100,
     *       "width": 1275,
     *       "download_url": "https://example.com/resource"
     *     }
     *   ],
     *   "envelope_id": null,
     *   "envelope": {
     *     "id": "id-placeholder",
     *     "name": "Contrato de prestação de serviços"
     *   },
     *   "has_contract": true,
     *   "created_at": "2026-06-03T03:54:16Z",
     *   "updated_at": "2026-06-03T03:54:16Z"
     * }
     * ```
     * @param documentId Stable document identifier.
     * @param name Non-blank replacement name of at most [SdkConstants.MAX_DOCUMENT_NAME_LENGTH] characters.
     * @return Complete updated document.
     * @throws ValidationException if an identifier/name is blank or the name is too long.
     */
    suspend fun rename(documentId: String, name: String): DocumentDetails {
        val id = requireId(documentId, "Document ID")
        val newName = requireId(name, "Document name")
        if (newName.codePointCount(0, newName.length) > SdkConstants.MAX_DOCUMENT_NAME_LENGTH) {
            throw ValidationException(
                "Document name exceeds maximum length (${SdkConstants.MAX_DOCUMENT_NAME_LENGTH})",
                mapOf("length" to newName.codePointCount(0, newName.length)),
            )
        }
        return call("Failed to rename document", DocumentDetails::class.java) {
            http.patch("/documents/${pathSegment(id)}", toJson(mapOf("name" to newName)))
        }
    }

    /**
     * Creates a document from a template
     * (`POST /accounts/{accountId}/templates/{templateId}/documents`).
     *
     * Wire operation: `POST /v1/accounts/{accountId}/templates/{templateId}/documents`
     *
     * Request body (`application/json`; optional fields may be omitted):
     * ```json
     * {
     *   "signers": [
     *     {
     *       "role_id": "role-id-placeholder",
     *       "sign_as": "Witness",
     *       "id": "id-placeholder",
     *       "verification_method": "Email",
     *       "notification_methods": [
     *         "Email"
     *       ],
     *       "embedded": false,
     *       "step": 1
     *     }
     *   ],
     *   "editor_fields": [
     *     {
     *       "field_id": "field-id-placeholder",
     *       "value": "Field value"
     *     }
     *   ],
     *   "name": "sample-contract-one-page.pdf",
     *   "message": "Message to the signers",
     *   "require_signature_image": true,
     *   "hide_signers": false,
     *   "hide_signer_count": false,
     *   "expires_at": "2027-01-30T23:59:00Z",
     *   "tags": [
     *     "example"
     *   ],
     *   "max_total_credits": 1.5
     * }
     * ```
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * {
     *   "resource": "document",
     *   "id": "doc-1",
     *   "account_id": "account-1",
     *   "team_id": null,
     *   "template_id": "template-1",
     *   "name": "sample-contract-one-page.pdf",
     *   "status": "uploaded",
     *   "artifacts": {},
     *   "is_closed": false,
     *   "signing_url": null,
     *   "verification_code": null,
     *   "verification_url": null,
     *   "decline_reason": null,
     *   "declined_by": null,
     *   "tags": [
     *     {
     *       "id": "tag-1",
     *       "name": "example"
     *     }
     *   ],
     *   "assignment": null,
     *   "pages": [],
     *   "envelope_id": null,
     *   "envelope": null,
     *   "has_contract": false,
     *   "created_at": "2026-12-01T10:00:00Z",
     *   "updated_at": "2026-12-01T10:00:00Z"
     * }
     * ```
     * @param templateId Existing template identifier.
     * @param signers Non-empty role-mapped signers; this list replaces [options]' signer list.
     * Optional maxTotalCredits caps spending. idempotencyKey sends Idempotency-Key for an explicit retry of the same creation.
     *
     * @param options Optional name, message, expiration, editor fields, tags, signature image requirement, credit ceiling and idempotency key.
     * @param accountId Account override; otherwise the client's default account is used.
     * @return Uploaded document; assignment is null until asynchronous generation completes.
     * @throws ValidationException for blank identifiers, missing signer identity or invalid channels.
     * The API validates Signer-role steps and certificate restrictions; CopyReceiver roles ignore
     * signing settings and Editor-role fields are filled before generation. Template reads are not
     * required by this call, so `templates:write` is sufficient without `templates:read`.
     */
    suspend fun createFromTemplate(
        templateId: String,
        signers: List<TemplateSigner>,
        options: CreateDocumentFromTemplateRequest = CreateDocumentFromTemplateRequest(signers = signers),
        accountId: String? = null,
    ): DocumentDetails = createFromTemplate(templateId, options.withSigners(signers), teamId = null, accountId)

    /**
     * Creates a document directly in [teamId] or, with null, under the template’s team if it has one. A different team is refused.
     * Wire operation: `POST /v1/accounts/{accountId}/templates/{templateId}/documents`.
     * Optional `Idempotency-Key` is sent as a header.
     *
     * Request body
     * ```json
     * {"team_id":"team-1","require_signature_image":true,"hide_signers":false,"hide_signer_count":false,"signers":[{"role_id":"role-1","id":"signer-1","verification_method":"Email",
     * "notification_methods":["Email"],"step":1,"sign_as":"Witness","embedded":false}],"name":"Agreement","message":"Please sign",
     * "editor_fields":[{"field_id":"field-1","value":"Example"}],"tags":["Legal"],
     * "expires_at":"2027-01-01T00:00:00Z","max_total_credits":1}
     * ```
     * Response 200 `data`
     * ```json
     * {"resource":"document","id":"doc-1","account_id":"account-1","team_id":"team-1","template_id":"template-1",
     *  "name":"Agreement","status":"uploaded","artifacts":{},"is_closed":false,"signing_url":null,"decline_reason":null,
     *  "declined_by":null,"tags":[{"id":"tag-1","name":"Legal"}],"assignment":null,"pages":[],
     *  "created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-01T00:00:00Z",
     *  "verification_code":null,"verification_url":null}
     * ```
     */
    suspend fun createFromTemplate(
        templateId: String,
        options: CreateDocumentFromTemplateRequest,
        teamId: String?,
        accountId: String? = null,
    ): DocumentDetails {
        val signers = options.signers
        val tmplId = requireId(templateId, "Template ID")
        val accId = accountId(accountId)
        ApiValidator.requireCreditCeiling(options.maxTotalCredits)
        ApiValidator.requireIdempotencyKey(options.idempotencyKey)
        ApiValidator.requireAtLeastOne(signers, "template signer")
        ApiValidator.requireSignerPrivacy(options.hideSigners, options.hideSignerCount)
        val normalized = signers.map { signer ->
            ApiValidator.requireValidSignerChannels(signer.verificationMethod, signer.notificationMethods)
            ApiValidator.requireCapacity(signer.signAs)
            ApiValidator.requireEmbeddedMethod(signer.embedded, signer.verificationMethod)
            val id = signer.id?.let { requireId(it, "Template signer ID") }
            if (id == null) {
                requireId(signer.email, "Template signer email")
                requireId(signer.name, "Template signer name")
            }
            signer.copy(
                roleId = requireId(signer.roleId, "Template role ID"),
                id = id,
                email = signer.email?.let { requireValidEmail(it) },
            ).also { it.signAs = signer.signAs }
        }
        // Role-dependent steps and certificate compatibility are checked by the API using its template.
        logger.info("Creating document from template", mapOf("templateId" to tmplId, "accountId" to accId))
        val request = options.withSigners(normalized)
        request.teamId = teamId?.let { requireId(it, "Team ID") }
        val body = toJson(request)
        return call("Failed to create document from template", DocumentDetails::class.java) {
            http.postIdempotent("/accounts/${pathSegment(accId)}/templates/${pathSegment(tmplId)}/documents", body, options.idempotencyKey)
        }
    }

    /**
     * Estimates the credit cost of creating a document from a template
     * (`POST /accounts/{accountId}/templates/{templateId}/documents/estimate-cost`).
     *
     * Send each role ID, capacity, verification and notification channels. Signer IDs are not sent; the
     * order of the steps is only checked on creation.
     * The API checks template roles and placed Signer-role fields; certificate signing requires
     * a virtual assignment. No template-read permission is required by this operation.
     *
     * Wire operation: `POST /v1/accounts/{accountId}/templates/{templateId}/documents/estimate-cost`.
     *
     * Request body (`application/json`; optional members may be omitted):
     * ```json
     * {
     *   "signers": [{"role_id": "role-id-placeholder", "sign_as": "Witness", "verification_method": "Whatsapp", "notification_methods": ["Whatsapp"]}]
     * }
     * ```
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "documents": 1,
     *   "credits": 0.45,
     *   "needs_extra_document": true,
     *   "extra_document_cost": 1,
     *   "total_credits": 1.45,
     *   "breakdown": [{"code": "NotificationWhatsapp", "name": "WhatsApp notification", "cost": 0.45, "quantity": 1, "unit_cost": 0.45}],
     *   "document_balance": 0,
     *   "credit_balance": 10,
     *   "has_sufficient_resources": true,
     *   "blocking_reason": null,
     *   "message": null
     * }
     * ```
     *
     * @param templateId Existing template identifier.
     * @param signers Non-empty role mappings; signer identities are not sent for pricing.
     * @param accountId Account override; otherwise the client's default account is used.
     * @return Typed credit, balance, resource-sufficiency, and pricing-breakdown response.
     * @throws ValidationException for a blank account/template/role ID, an empty list or invalid channels.
     * The API determines which roles sign and whether their placed fields require a collect assignment.
     */
    suspend fun estimateCostFromTemplate(
        templateId: String,
        signers: List<TemplateSigner>,
        accountId: String? = null,
    ): com.assinafy.sdk.models.CostEstimate = estimateCostFromTemplate(templateId, CreateDocumentFromTemplateRequest(signers), accountId)

    /**
     * Prices template roles with the optional signature image and signer privacy settings, which do
     * not change the price. Only roles, capacities, steps, embedding, verification and notification settings,
     * [CreateDocumentFromTemplateRequest.requireSignatureImage],
     * [CreateDocumentFromTemplateRequest.hideSigners] and
     * [CreateDocumentFromTemplateRequest.hideSignerCount] are sent.
     *
     * Wire operation: `POST /v1/accounts/{accountId}/templates/{templateId}/documents/estimate-cost`.
     *
     * Request body
     * ```json
     * {"require_signature_image":true,"hide_signers":false,"hide_signer_count":false,"signers":[{"role_id":"role-1","sign_as":"Witness",
     * "step":1,"embedded":false,"verification_method":"Email","notification_methods":["Email"]}]}
     * ```
     * Response 200 `data`
     * ```json
     * {"documents":1,"credits":0,"needs_extra_document":false,"extra_document_cost":0,
     * "total_credits":0,"breakdown":[],"document_balance":5,"credit_balance":10,
     * "has_sufficient_resources":true,"blocking_reason":null,"message":null}
     * ```
     */
    suspend fun estimateCostFromTemplate(
        templateId: String,
        options: CreateDocumentFromTemplateRequest,
        accountId: String? = null,
    ): com.assinafy.sdk.models.CostEstimate {
        val signers = options.signers
        val tmplId = requireId(templateId, "Template ID")
        val accId = accountId(accountId)
        ApiValidator.requireAtLeastOne(signers, "template signer")
        ApiValidator.requireSignerPrivacy(options.hideSigners, options.hideSignerCount)
        val costSigners = signers.map { signer ->
            ApiValidator.requireValidSignerChannels(signer.verificationMethod, signer.notificationMethods)
            ApiValidator.requireCapacity(signer.signAs)
            ApiValidator.requireEmbeddedMethod(signer.embedded, signer.verificationMethod)
            buildMap<String, Any> {
                signer.step?.let { put("step", it) }
                signer.embedded?.let { put("embedded", it) }
                signer.signAs?.let { put("sign_as", it) }
                put("role_id", requireId(signer.roleId, "Template role ID"))
                signer.verificationMethod?.let { put("verification_method", it) }
                signer.notificationMethods?.let { put("notification_methods", it) }
            }
        }
        val body = toJson(
            mapOf(
                "signers" to costSigners,
                "require_signature_image" to options.requireSignatureImage,
                "hide_signers" to options.hideSigners,
                "hide_signer_count" to options.hideSignerCount,
            ),
        )
        return call("Failed to estimate cost from template", com.assinafy.sdk.models.CostEstimate::class.java) {
            http.post("/accounts/${pathSegment(accId)}/templates/${pathSegment(tmplId)}/documents/estimate-cost", body)
        }
    }

    /**
     * Verifies a signed document by signature hash (`GET /documents/{hash}/verify`, public/no-auth).
     *
     * Request body: none. This call always answers HTTP `200`; an unknown hash or unsigned document
     * sets `is_valid` to false, leaves the details null, and explains why in `message`.
     *
     * Wire operation: `GET /v1/documents/{documentSignatureHash}/verify`.
     *
     * Request body: none.
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * {
     *   "hash": "FE32EDDADE7CBDDCBB934E7402047450B0E59C02",
     *   "id": "id-placeholder",
     *   "agreement_code": "550E8400-E29B-41D4-A716-446655440000",
     *   "status": "certificated",
     *   "page_count": "1",
     *   "signer_count": "1",
     *   "completed_count": 1,
     *   "completed_at": "2023-01-27T19:27:44Z",
     *   "erased_at": null,
     *   "certificated_at": "2023-01-27T19:27:45Z",
     *   "verified_at": "2023-01-27T19:27:46Z",
     *   "is_valid": true,
     *   "message": ""
     * }
     * ```
     * @param hash Verification hash printed in the signed document.
     * @return Server validation result and matching document details when available.
     */
    suspend fun verify(hash: String): DocumentVerification {
        val h = requireId(hash, "Signature hash")
        return call("Failed to verify document", DocumentVerification::class.java) {
            publicHttp.get("/documents/${pathSegment(h)}/verify")
        }
    }

    /**
     * Fetches non-sensitive public document information without account credentials
     * (`GET /public/documents/{documentId}`).
     *
     * Request body: none, and no credential is sent — this uses the client's credential-free
     * transport. Response `data` carries only signer-safe fields:
     *
     * Wire operation: `GET /v1/public/documents/{documentId}`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "resource": "document",
     *   "id": "id-placeholder",
     *   "name": "Agreement.pdf",
     *   "page_count": "3",
     *   "created_by": "Example Person"
     * }
     * ```
     *
     * @param documentId Stable public document identifier.
     * @return Public document identity, page count and sender name; the other properties stay null.
     */
    suspend fun getPublic(documentId: String): PublicDocumentInfo {
        val id = requireId(documentId, "Document ID")
        return call("Failed to fetch public document", PublicDocumentInfo::class.java) {
            publicHttp.get("/public/documents/${pathSegment(id)}")
        }
    }

    /**
     * Sends a signer their signature request again by email, with the existing link and, when their
     * verification method uses one, the verification code. Nothing is renewed.
     *
     * The document must be pending signature and within its deadline, and [email] must belong to a
     * signer who has not signed yet and whose turn has come. A signer receives it at most once every
     * two minutes; a sooner request answers `429` with `Retry-After`. Success means the request was
     * accepted, not that the email was delivered. Only the `email` channel exists. No credential is sent: this uses the
     * client's credential-free transport.
     *
     * Wire operation: `PUT /v1/public/documents/{documentId}/send-token`.
     *
     * Request body (`application/json`; both members required):
     * ```json
     * {
     *   "channel": "email",
     *   "recipient": "signer@example.com"
     * }
     * ```
     *
     * Response 200 `data` payload (inside `{status,message,data}`):
     * ```json
     * {
     *   "document": {"resource": "document","id": "doc-id","name": "Agreement.pdf","page_count": 3,"created_by": "Sender Name"},
     *   "channel": "email",
     *   "recipient": "signer@example.com"
     * }
     * ```
     *
     * @param documentId Stable public document identifier.
     * @param email The signer's email address, sent as `recipient`.
     * @return Where the signature request was sent.
     * @throws ValidationException for a blank document ID or a malformed email, before any request.
     */
    suspend fun sendAccessToken(documentId: String, email: String): AccessTokenDelivery {
        val id = requireId(documentId, "Document ID")
        val recipient = requireValidEmail(requireId(email, "Token recipient"))
        return call("Failed to send signing token", AccessTokenDelivery::class.java) {
            publicHttp.put(
                "/public/documents/${pathSegment(id)}/send-token",
                toJson(mapOf("channel" to ACCESS_TOKEN_CHANNEL, "recipient" to recipient)),
            )
        }
    }

    /**
     * Sends a signer their signature request again by email; same request as
     * [sendAccessToken], discarding its result.
     *
     * Wire operation: `PUT /v1/public/documents/{documentId}/send-token`.
     *
     * Request body (`application/json`; both members required):
     * ```json
     * {
     *   "channel": "email",
     *   "recipient": "signer@example.com"
     * }
     * ```
     *
     * Response 200 `data` payload: the [AccessTokenDelivery] shape documented on [sendAccessToken].
     *
     * @param documentId Stable public document identifier.
     * @param email The signer's email address. Required.
     * @param channel `email` or `null`; the API supports no other channel.
     * @throws ValidationException for a blank document ID or recipient, a malformed email, or a
     * channel other than `email`.
     */
    @Deprecated("Use sendAccessToken(documentId, email)", ReplaceWith("sendAccessToken(documentId, email!!)"))
    suspend fun sendToken(documentId: String, email: String? = null, channel: String? = null) {
        if (channel != null && !channel.trim().equals(ACCESS_TOKEN_CHANNEL, ignoreCase = true)) {
            throw ValidationException("Token channel must be email")
        }
        sendAccessToken(documentId, requireId(email, "Token recipient"))
    }

    /**
     * Sends no request of its own: derived from [details], so it costs one
     * `GET /documents/{documentId}`.
     *
     * Checks whether every assignment signer has completed, including a certificated document.
     * A `true` result can precede certification artifact readiness while status is `certificating`.
     *
     * Wire operation: `GET /v1/documents/{documentId}`.
     *
     * Request body: none.
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * {
     *   "resource": "document",
     *   "team_id": null,
     *   "id": "id-placeholder",
     *   "account_id": "account-id-placeholder",
     *   "template_id": null,
     *   "name": "document.pdf",
     *   "status": "pending_signature",
     *   "artifacts": {
     *     "original": "https://example.com/resource"
     *   },
     *   "is_closed": false,
     *   "signing_url": "https://example.com/resource",
     *   "verification_code": "verification-code-placeholder",
     *   "verification_url": "https://example.com/resource",
     *   "decline_reason": null,
     *   "declined_by": {
     *     "resource": "signer",
     *     "language": null,
     *     "id": "id-placeholder",
     *     "full_name": "Example Person",
     *     "email": "person@example.com",
     *     "whatsapp_phone_number": "+5548999990000",
     *     "government_id": "government-id-placeholder",
     *     "has_accepted_terms": false
     *   },
     *   "tags": [
     *     {
     *       "id": "example",
     *       "name": "example",
     *       "color": "ff8800"
     *     }
     *   ],
     *   "assignment": {
     *     "resource": "assignment",
     *     "id": "id-placeholder",
     *     "document_id": "document-id-placeholder",
     *     "created_at": "2026-06-03T03:54:16Z",
     *     "sender_email": "person@example.com",
     *     "method": "virtual",
     *     "expires_at": null,
     *     "message": "example",
     *     "signers": [
     *       {
     *         "resource": "signer",
     *         "language": null,
     *         "id": "id-placeholder",
     *         "full_name": "Example Person",
     *         "email": "person@example.com",
     *         "whatsapp_phone_number": "+5548999990000",
     *         "government_id": "government-id-placeholder",
     *         "has_accepted_terms": false,
     *         "verification_method": "Email",
     *         "notification_methods": [
     *           "Email"
     *         ],
     *         "step": 1,
     *         "notified": true,
     *         "identity_verification_status": "InReview",
     *         "completed": true,
     *         "notification_history": [
     *           {
     *             "event": "signature_request",
     *             "status": "failed",
     *             "error_code": "MailboxFull",
     *             "error_message": "A caixa de entrada do destinatário está cheia. Peça ao signatário para liberar espaço ou use outro e-mail.",
     *             "sent_at": "2026-07-07T12:00:00Z",
     *             "failed_at": "2026-07-07T12:05:00Z"
     *           }
     *         ]
     *       }
     *     ],
     *     "hide_signers": false,
     *     "hide_signer_count": false,
     *     "copy_receivers": [
     *       {}
     *     ],
     *     "items": [
     *       {
     *         "id": "example",
     *         "page": {
     *           "id": "id-placeholder",
     *           "number": 1,
     *           "height": 2100,
     *           "width": 1275,
     *           "download_url": "https://example.com/resource"
     *         },
     *         "signer": {},
     *         "field": {},
     *         "display_settings": null,
     *         "value": null,
     *         "completed": true
     *       }
     *     ],
     *     "summary": {
     *       "signer_count": 1,
     *       "completed_count": 1,
     *       "signers": [
     *         {}
     *       ]
     *     },
     *     "signing_urls": [
     *       {
     *         "signer_id": "example",
     *         "url": "https://example.com/resource",
     *         "embedded": false
     *       }
     *     ]
     *   },
     *   "pages": [
     *     {
     *       "id": "id-placeholder",
     *       "number": 1,
     *       "height": 2100,
     *       "width": 1275,
     *       "download_url": "https://example.com/resource"
     *     }
     *   ],
     *   "envelope_id": null,
     *   "envelope": {
     *     "id": "id-placeholder",
     *     "name": "Contrato de prestação de serviços"
     *   },
     *   "has_contract": true,
     *   "created_at": "2026-06-03T03:54:16Z",
     *   "updated_at": "2026-06-03T03:54:16Z"
     * }
     * ```
     * @param documentId Stable document identifier.
     * @return `true` for `certificated` status or a non-empty fully completed assignment summary.
     */
    suspend fun isFullySigned(documentId: String): Boolean {
        val doc = details(documentId)
        if (doc.status == DocumentStatus.CERTIFICATED) return true
        val progress = signingProgress(doc)
        return progress.total > 0 && progress.signed == progress.total
    }

    /**
     * Derives signing counts and percentage from the current assignment summary.
     *
     * Sends no request of its own: derived from [details], so it costs one
     * `GET /documents/{documentId}` and reads its `assignment.summary`.
     *
     * Wire operation: `GET /v1/documents/{documentId}`.
     *
     * Request body: none.
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * {
     *   "resource": "document",
     *   "team_id": null,
     *   "id": "id-placeholder",
     *   "account_id": "account-id-placeholder",
     *   "template_id": null,
     *   "name": "document.pdf",
     *   "status": "pending_signature",
     *   "artifacts": {
     *     "original": "https://example.com/resource"
     *   },
     *   "is_closed": false,
     *   "signing_url": "https://example.com/resource",
     *   "verification_code": "verification-code-placeholder",
     *   "verification_url": "https://example.com/resource",
     *   "decline_reason": null,
     *   "declined_by": {
     *     "resource": "signer",
     *     "language": null,
     *     "id": "id-placeholder",
     *     "full_name": "Example Person",
     *     "email": "person@example.com",
     *     "whatsapp_phone_number": "+5548999990000",
     *     "government_id": "government-id-placeholder",
     *     "has_accepted_terms": false
     *   },
     *   "tags": [
     *     {
     *       "id": "example",
     *       "name": "example",
     *       "color": "ff8800"
     *     }
     *   ],
     *   "assignment": {
     *     "resource": "assignment",
     *     "id": "id-placeholder",
     *     "document_id": "document-id-placeholder",
     *     "created_at": "2026-06-03T03:54:16Z",
     *     "sender_email": "person@example.com",
     *     "method": "virtual",
     *     "expires_at": null,
     *     "message": "example",
     *     "signers": [
     *       {
     *         "resource": "signer",
     *         "language": null,
     *         "id": "id-placeholder",
     *         "full_name": "Example Person",
     *         "email": "person@example.com",
     *         "whatsapp_phone_number": "+5548999990000",
     *         "government_id": "government-id-placeholder",
     *         "has_accepted_terms": false,
     *         "verification_method": "Email",
     *         "notification_methods": [
     *           "Email"
     *         ],
     *         "step": 1,
     *         "notified": true,
     *         "identity_verification_status": "InReview",
     *         "completed": true,
     *         "notification_history": [
     *           {
     *             "event": "signature_request",
     *             "status": "failed",
     *             "error_code": "MailboxFull",
     *             "error_message": "A caixa de entrada do destinatário está cheia. Peça ao signatário para liberar espaço ou use outro e-mail.",
     *             "sent_at": "2026-07-07T12:00:00Z",
     *             "failed_at": "2026-07-07T12:05:00Z"
     *           }
     *         ]
     *       }
     *     ],
     *     "hide_signers": false,
     *     "hide_signer_count": false,
     *     "copy_receivers": [
     *       {}
     *     ],
     *     "items": [
     *       {
     *         "id": "example",
     *         "page": {
     *           "id": "id-placeholder",
     *           "number": 1,
     *           "height": 2100,
     *           "width": 1275,
     *           "download_url": "https://example.com/resource"
     *         },
     *         "signer": {},
     *         "field": {},
     *         "display_settings": null,
     *         "value": null,
     *         "completed": true
     *       }
     *     ],
     *     "summary": {
     *       "signer_count": 1,
     *       "completed_count": 1,
     *       "signers": [
     *         {}
     *       ]
     *     },
     *     "signing_urls": [
     *       {
     *         "signer_id": "example",
     *         "url": "https://example.com/resource",
     *         "embedded": false
     *       }
     *     ]
     *   },
     *   "pages": [
     *     {
     *       "id": "id-placeholder",
     *       "number": 1,
     *       "height": 2100,
     *       "width": 1275,
     *       "download_url": "https://example.com/resource"
     *     }
     *   ],
     *   "envelope_id": null,
     *   "envelope": {
     *     "id": "id-placeholder",
     *     "name": "Contrato de prestação de serviços"
     *   },
     *   "has_contract": true,
     *   "created_at": "2026-06-03T03:54:16Z",
     *   "updated_at": "2026-06-03T03:54:16Z"
     * }
     * ```
     * @param documentId Stable document identifier.
     * @return Signed, total, pending, and percentage values; all zero when no assignment exists.
     */
    suspend fun getSigningProgress(documentId: String): SigningProgress = signingProgress(
        details(documentId),
    )

    private fun signingProgress(doc: DocumentDetails): SigningProgress {
        val summary = doc.assignment?.summary
        val total = summary?.signerCount ?: doc.assignment?.signers?.size ?: 0
        val signed = summary?.completedCount ?: doc.assignment?.signers?.count { it.completed == true } ?: 0
        val pending = maxOf(total - signed, 0)
        val percentage = if (total > 0) Math.round((signed.toDouble() / total) * 10_000.0) / 100.0 else 0.0
        return SigningProgress(signed, total, pending, percentage)
    }

    /**
     * Lists the document status catalog (`GET /documents/statuses`).
     *
     * Request body/query: none. Response `data`:
     * `[{"code":"metadata_ready","deletable":true}]`.
     *
     * Wire operation: `GET /v1/documents/statuses`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * [
     *   {
     *     "code": "metadata_ready",
     *     "deletable": true
     *   }
     * ]
     * ```
     *
     * @return Status identifiers and optional deletable flags.
     */
    suspend fun getStatuses(): List<DocumentStatusInfo> {
        val result = callList("Failed to fetch document statuses", DocumentStatusInfo::class.java) {
            http.get("/documents/statuses")
        }
        return result.data
    }

    /**
     * Sends a legacy signer-data confirmation using the signer's access code. The supplied
     * non-empty map is encoded unchanged; prefer the typed signer-facing resource for the current
     * `full_name`, `email`, and `government_id` schema.
     *
     * Request: `PUT /documents/{documentId}/signers/confirm-data?signer-access-code={code}` with the
     * supplied map as the JSON body. Response `data` is the updated signer record.
     *
     * Wire operation: `PUT /v1/documents/{documentId}/signers/confirm-data`.
     *
     * Request body (`application/json`; optional fields may be omitted):
     * ```json
     * {
     *   "email": "person@example.com",
     *   "whatsapp_phone_number": "+5548999990000",
     *   "has_accepted_terms": true
     * }
     * ```
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * []
     * ```
     * @param documentId Stable document identifier.
     * @param signerAccessCode One-time signer code sent only in the query string.
     * @param data Non-empty legacy identity map sent unchanged as JSON.
     * @return Updated signer.
     * @throws ValidationException if an identifier is blank or [data] is empty.
     */
    @Deprecated("Use AssinafyClient.signerDocuments.confirmData")
    suspend fun confirmSignerData(
        documentId: String,
        signerAccessCode: String,
        data: Map<String, Any>,
    ): Signer {
        val docId = requireId(documentId, "Document ID")
        val code = requireId(signerAccessCode, "Signer access code")
        if (data.isEmpty()) throw ValidationException("At least one signer identity field is required")
        return SignerDocumentResource(publicHttp).confirmDataBody(docId, code, data)
    }

    /**
     * Typed compatibility overload of [confirmSignerData]; unset official fields are omitted and
     * phone and explicit terms acceptance are sent when supplied.
     *
     * Wire operation: `PUT /v1/documents/{documentId}/signers/confirm-data`.
     *
     * Request body (`application/json`; optional fields may be omitted):
     * ```json
     * {
     *   "email": "person@example.com",
     *   "whatsapp_phone_number": "+5548999990000",
     *   "has_accepted_terms": true
     * }
     * ```
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * []
     * ```
     * @param documentId Stable document identifier.
     * @param signerAccessCode One-time signer code sent only in the query string.
     * @param request Supported signer identity changes.
     * @return Updated signer.
     */
    @Deprecated("Use AssinafyClient.signerDocuments.confirmData")
    suspend fun confirmSignerData(
        documentId: String,
        signerAccessCode: String,
        request: ConfirmSignerDataRequest,
    ): Signer = SignerDocumentResource(publicHttp).confirmData(documentId, signerAccessCode, request)

    /**
     * Lists tags currently attached to a document
     * (`GET /accounts/{accountId}/documents/{documentId}/tags`).
     *
     * Request body: none. Response `data`:
     *
     * Wire operation: `GET /v1/accounts/{accountId}/documents/{documentId}/tags`.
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
     * @param documentId Stable document identifier.
     * @param accountId Account override; otherwise the client's default account is used.
     * @return Attached tags.
     */
    suspend fun listTags(documentId: String, accountId: String? = null): List<Tag> =
        listTags(documentId, expandUsage = false, accountId)

    /**
     * Lists a document's tags with usage counters when [expandUsage] is true. In a workspace with
     * teams, members who do not see every team receive 403 for the counters.
     *
     * Wire operation: `GET /v1/accounts/{accountId}/documents/{documentId}/tags` with query `expand`.
     * Request body: none.
     *
     * Response 200 `data`
     * ```json
     * [{"resource":"tag","id":"tag-1","name":"Legal","color":null,"created_at":"2026-01-01T00:00:00Z",
     *   "updated_at":"2026-01-01T00:00:00Z","in_use":true,"documents_count":3,"templates_count":1,
     *   "default_for_templates_count":0}]
     * ```
     */
    suspend fun listTags(documentId: String, expandUsage: Boolean, accountId: String? = null): List<Tag> {
        val accId = accountId(accountId)
        val docId = requireId(documentId, "Document ID")
        val result = callList("Failed to list document tags", Tag::class.java) {
            http.get("/accounts/${pathSegment(accId)}/documents/${pathSegment(docId)}/tags", TagResource.tagQuery(ListParams(), expandUsage))
        }
        return result.data
    }

    /**
     * Replaces the document's tag set with [tagNames]. Each value is a tag name, never an ID: it
     * selects the workspace tag of that name, ignoring case, accents and repeated whitespace, or
     * creates a new tag. An empty list detaches all tags. A 409 means another request is still
     * changing these tags; try again.
     *
     * Request: `PUT /accounts/{accountId}/documents/{documentId}/tags` with body
     * `{"tags":["Contracts"]}`. Response `data` is the resulting tag array, in
     * the shape documented by [listTags].
     *
     * Wire operation: `PUT /v1/accounts/{accountId}/documents/{documentId}/tags`.
     *
     * Request body (`application/json`; optional members may be omitted):
     * ```json
     * {
     *   "tags": ["example"]
     * }
     * ```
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
     * @param documentId Stable document identifier.
     * @param tagNames Complete set of tag names.
     * @param accountId Account override; otherwise the client's default account is used.
     * @return Resulting complete tag set.
     */
    suspend fun replaceTags(documentId: String, tagNames: List<String>, accountId: String? = null): List<Tag> {
        val accId = accountId(accountId)
        val docId = requireId(documentId, "Document ID")
        val result = callList("Failed to replace document tags", Tag::class.java) {
            http.put(
                "/accounts/${pathSegment(accId)}/documents/${pathSegment(docId)}/tags",
                toJson(mapOf("tags" to tagNames)),
            )
        }
        return result.data
    }

    /**
     * Attaches [tagNames] without removing existing tags. Each value is a tag name, never an ID: it
     * selects the workspace tag of that name, ignoring case, accents and repeated whitespace, or
     * creates a new tag. The API returns the resulting tag set. A 409 means another request is still
     * changing these tags; try again.
     *
     * Request: `POST /accounts/{accountId}/documents/{documentId}/tags` with body
     * `{"tags":["Contracts"]}`. Response `data` is the resulting tag array, in
     * the shape documented by [listTags].
     *
     * Wire operation: `POST /v1/accounts/{accountId}/documents/{documentId}/tags`.
     *
     * Request body (`application/json`; optional members may be omitted):
     * ```json
     * {
     *   "tags": ["example"]
     * }
     * ```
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
     * @param documentId Stable document identifier.
     * @param tagNames Tag names to add.
     * @param accountId Account override; otherwise the client's default account is used.
     * @return Resulting complete tag set.
     */
    suspend fun addTags(documentId: String, tagNames: List<String>, accountId: String? = null): List<Tag> {
        val accId = accountId(accountId)
        val docId = requireId(documentId, "Document ID")
        val result = callList("Failed to attach document tags", Tag::class.java) {
            http.post(
                "/accounts/${pathSegment(accId)}/documents/${pathSegment(docId)}/tags",
                toJson(mapOf("tags" to tagNames)),
            )
        }
        return result.data
    }

    /**
     * Detaches a single tag from a document without deleting the tag
     * (`DELETE /accounts/{accountId}/documents/{documentId}/tags/{tagId}`).
     *
     * Request body: none. The SDK discards the detached flag. The tag itself survives; use
     * [com.assinafy.sdk.resources.TagResource.delete] to remove it from the workspace.
     *
     * Wire operation: `DELETE /v1/accounts/{accountId}/documents/{documentId}/tags/{tagId}`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "detached": true
     * }
     * ```
     *
     * @param documentId Stable document identifier.
     * @param tagId Stable tag identifier.
     * @param accountId Account override; otherwise the client's default account is used.
     */
    suspend fun detachTag(documentId: String, tagId: String, accountId: String? = null) {
        val accId = accountId(accountId)
        val docId = requireId(documentId, "Document ID")
        val tag = requireId(tagId, "Tag ID")
        callVoid("Failed to detach document tag") {
            http.delete("/accounts/${pathSegment(accId)}/documents/${pathSegment(docId)}/tags/${pathSegment(tag)}")
        }
    }

    private fun validateUpload(fileData: ByteArray, fileName: String): String {
        if (fileData.isEmpty()) throw ValidationException("File data is empty", mapOf("fileName" to fileName))
        if (fileData.size > SdkConstants.MAX_UPLOAD_BYTES) {
            throw ValidationException(
                "File size exceeds maximum allowed (25MB)",
                mapOf("fileSize" to fileData.size, "maxSize" to SdkConstants.MAX_UPLOAD_BYTES),
            )
        }
        val fileType = UPLOAD_TYPES[fileName.substringAfterLast('.', "").lowercase()]
            ?: throw ValidationException("Supported file types are PDF, DOC, DOCX, and ODT", mapOf("fileName" to fileName))
        if (!fileData.startsWith(fileType.magic)) {
            throw ValidationException("File content does not match its extension", mapOf("fileName" to fileName))
        }
        return fileType.contentType
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
        size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

    /** Document upload and token-delivery validation constants. */
    companion object {
        private const val ACCESS_TOKEN_CHANNEL = "email"
        private const val PDF_CONTENT_TYPE = "application/pdf"
        private val PDF_MAGIC = "%PDF-".toByteArray(Charsets.US_ASCII)
        private val DOC_MAGIC = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte())
        private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
        private val UPLOAD_TYPES = mapOf(
            "pdf" to UploadType(PDF_CONTENT_TYPE, PDF_MAGIC),
            "doc" to UploadType("application/msword", DOC_MAGIC),
            "docx" to UploadType("application/vnd.openxmlformats-officedocument.wordprocessingml.document", ZIP_MAGIC),
            "odt" to UploadType("application/vnd.oasis.opendocument.text", ZIP_MAGIC),
        )
    }

    private data class UploadType(val contentType: String, val magic: ByteArray)

    /**
     * Lists contacts following document completion without signing, in configured order. Deleted contacts are omitted. Requires an API key or login token; OAuth apps are refused.
     *
     * Wire operation: `GET /v1/documents/{documentId}/watchers`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload:
     * ```json
     * [
     *   {
     *     "resource": "signer",
     *     "language": null,
     *     "id": "example",
     *     "full_name": "Example Person",
     *     "email": "person@example.com",
     *     "whatsapp_phone_number": null,
     *     "government_id": null,
     *     "has_accepted_terms": false
     *   }
     * ]
     * ```
     */
    suspend fun listWatchers(documentId: String): List<Signer> {
        val id = pathSegment(requireId(documentId, "Document ID"))
        return callList("Failed to list document watchers", Signer::class.java) { http.get("/documents/$id/watchers") }
            .data
    }

    /**
     * Replaces up to ten workspace contacts with email addresses; an empty list clears them. Duplicates count once. Requires an API key or login token; OAuth apps are refused. Watchers can change until the document ends. They receive a queued email on decline, expiration or completion, with no link or file, independently of workspace notification preferences.
     *
     * Wire operation: `PUT /v1/documents/{documentId}/watchers`.
     *
     * Request body (`application/json`; optional fields may be omitted):
     * ```json
     * {
     *   "watcher_ids": [
     *     "signer-placeholder"
     *   ]
     * }
     * ```
     *
     * Response 200 `data` payload:
     * ```json
     * [
     *   {
     *     "resource": "signer",
     *     "language": null,
     *     "id": "example",
     *     "full_name": "Example Person",
     *     "email": "person@example.com",
     *     "whatsapp_phone_number": null,
     *     "government_id": null,
     *     "has_accepted_terms": false
     *   }
     * ]
     * ```
     */
    suspend fun setWatchers(
        documentId: String,
        watcherIds: List<String>,
    ): List<Signer> {
        val id = pathSegment(requireId(documentId, "Document ID"))
        val ids = watcherIds.map { requireId(it, "Watcher ID") }.distinct()
        if (ids.size > 10) throw ValidationException("A document supports at most ten watchers")
        return callList("Failed to set document watchers", Signer::class.java) {
            http.put("/documents/$id/watchers", toJson(mapOf("watcher_ids" to ids)))
        }.data
    }

    /**
     * Reads the announced hiding date and exemption. Requires an owner on an eligible plan.
     *
     * Wire operation: `GET /v1/documents/{documentId}/retention`.
     *
     * Request body: none.
     *
     * Response 200 `data`
     * ```json
     * {"deletes_on":"2027-01-08","kept":false}
     * ```
     */
    suspend fun getRetention(documentId: String): DocumentRetention =
        call("Failed to fetch document retention", DocumentRetention::class.java) {
            http.get(retentionPath(documentId))
        }

    /**
     * Permanently exempts this document from retention and cancels any announced hiding. Owner only, idempotent.
     *
     * Wire operation: `PUT /v1/documents/{documentId}/retention/keep`.
     *
     * Request body: none.
     *
     * Response 200 `data`
     * ```json
     * {"deletes_on":null,"kept":true}
     * ```
     */
    suspend fun keep(documentId: String): DocumentRetention =
        call("Failed to keep document", DocumentRetention::class.java) {
            http.put(retentionPath(documentId) + "/keep")
        }

    private fun retentionPath(documentId: String): String = "/documents/${pathSegment(requireId(documentId, "Document ID"))}/retention"

    private fun renderQuery(certificated: Boolean): String =
        queryString("artifact" to DocumentArtifact.CERTIFICATED.takeIf { certificated })
}

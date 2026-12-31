package com.assinafy.sdk.resources

import com.assinafy.sdk.ApiErrorCode
import com.assinafy.sdk.Logger
import com.assinafy.sdk.NoOpLogger
import com.assinafy.sdk.exceptions.ApiException
import com.assinafy.sdk.exceptions.ValidationException
import com.assinafy.sdk.http.ApiHttpClient
import com.assinafy.sdk.models.DocumentDetails
import com.assinafy.sdk.models.PaginatedResult
import com.assinafy.sdk.models.Signer
import com.assinafy.sdk.oauth.OAuthScope
import com.assinafy.sdk.request.CreateSignerRequest
import com.assinafy.sdk.request.ListParams
import com.assinafy.sdk.request.UpdateSignerRequest
import com.assinafy.sdk.util.ApiValidator
import com.assinafy.sdk.util.requireValidEmail

private val DUPLICATE_STATUS_CODES = setOf(400, 409)

/**
 * Signer management. Account-scoped CRUD ([create], [get], [list], [update], [delete], [findByEmail])
 * uses workspace credentials or scoped OAuth tokens. The signer-facing flows ([getSelf], [acceptTerms], [verifyEmail],
 * [uploadSignature], [downloadSignature]) are authenticated by a per-signer access code.
 * API failures surface as [ApiException]; transport failures surface as
 * [com.assinafy.sdk.exceptions.NetworkException].
 */
class SignerResource internal constructor(
    http: ApiHttpClient,
    defaultAccountId: String? = null,
    logger: Logger = NoOpLogger,
    private val publicHttp: ApiHttpClient = http,
) : BaseResource(http, defaultAccountId, logger) {

    /**
     * Creates a signer (`POST /accounts/{accountId}/signers`). Idempotent by email: if a signer with
     * the same email already exists in the workspace it is returned instead of creating a duplicate,
     * and a duplicate-email race can be resolved with another lookup. If an OAuth challenge
     * specifically denies documents:read, creation still uses documents:write without lookup recovery.
     * An InvalidEmail refusal is returned directly to the caller.
     *
     * Request body: `{"full_name":"John Dove","email":"john@example.com","whatsapp_phone_number":"+5548999990000"}`;
     * null fields are omitted. Response `data`:
     *
     * Wire operation: `POST /v1/accounts/{accountId}/signers`.
     * An optional `idempotencyKey` on the request is sent as the `Idempotency-Key` header, never in the body.
     *
     * Request body (`application/json`; optional members may be omitted):
     * ```json
     * {
     *   "full_name": "Example",
     *   "email": "person@example.com",
     *   "whatsapp_phone_number": "+15555550100",
     *   "government_id": "AB123456000195"
     * }
     * ```
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "resource": "signer",
     *   "language": null,
     *   "id": "id-placeholder",
     *   "full_name": "Example",
     *   "email": "person@example.com",
     *   "whatsapp_phone_number": "+15555550100",
     *   "government_id": "AB123456000195",
     *   "has_accepted_terms": false
     * }
     * ```
     *
     * @param request signer details; [CreateSignerRequest.email] is validated and normalized.
     * @param accountId overrides the client's default account.
     * @return the created or pre-existing [Signer].
     * @throws com.assinafy.sdk.exceptions.ValidationException on an invalid email or missing account.
     */
    suspend fun create(
        request: CreateSignerRequest,
        accountId: String? = null,
    ): Signer {
        val fullName = requireId(request.fullName, "Signer full name")
        val normalizedEmail = request.email?.let { requireValidEmail(it) }
        ApiValidator.requireIdempotencyKey(request.idempotencyKey)
        val body = toJson(normalise(request.copy(fullName = fullName, email = normalizedEmail)))
        val id = accountId(accountId)
        var lookupEmail = normalizedEmail
        if (normalizedEmail != null) {
            try {
                findByEmail(normalizedEmail, id)?.let { return it }
            } catch (e: ApiException) {
                val challenge = e.challenge
                if (e.statusCode != 403 || challenge?.isInsufficientScope != true || challenge.scope != OAuthScope.DOCUMENTS_READ) throw e
                lookupEmail = null
            }
        }
        logger.info("Creating signer", mapOf("hasEmail" to (normalizedEmail != null)))
        return try {
            call("Failed to create signer", Signer::class.java) {
                http.postIdempotent("/accounts/${pathSegment(id)}/signers", body, request.idempotencyKey)
            }
        } catch (e: ApiException) {
            // The API rejects a duplicate email with 400 (and historically 409). If we lost a race
            // with a concurrent create, fall back to the existing signer instead of failing.
            if (lookupEmail != null && e.statusCode in DUPLICATE_STATUS_CODES && e.code != ApiErrorCode.INVALID_EMAIL) {
                val duplicate = findByEmail(lookupEmail, id)
                if (duplicate != null) {
                    logger.info("Signer already exists, using existing signer", mapOf("signerId" to duplicate.id))
                    return duplicate
                }
            }
            throw e
        }
    }

    /**
     * Fetches a signer by ID (`GET /accounts/{accountId}/signers/{signerId}`).
     *
     * Request body: none. Response `data`:
     *
     * Wire operation: `GET /v1/accounts/{accountId}/signers/{signerId}`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "resource": "signer",
     *   "language": null,
     *   "id": "id-placeholder",
     *   "full_name": "Example",
     *   "email": null,
     *   "whatsapp_phone_number": null,
     *   "government_id": null,
     *   "has_accepted_terms": true
     * }
     * ```
     *
     * @param signerId Stable signer identifier.
     * @param accountId Account override; otherwise the client's default account is used.
     * @return Complete account signer record.
     * @throws ValidationException if an account or signer ID is blank.
     */
    suspend fun get(
        signerId: String,
        accountId: String? = null,
    ): Signer {
        val id = accountId(accountId)
        val sid = requireId(signerId, "Signer ID")
        return call("Failed to fetch signer", Signer::class.java) {
            http.get("/accounts/${pathSegment(id)}/signers/${pathSegment(sid)}")
        }
    }

    /**
     * Lists signers (`GET /accounts/{accountId}/signers`).
     *
     * Request body: none. Query: `search`, `sort`, `page`, `per-page`. Response `data` is an array of the
     * signer payload documented by [get], and `X-Pagination-*` headers are exposed through
     * [PaginatedResult.meta].
     *
     * Wire operation: `GET /v1/accounts/{accountId}/signers`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * [
     *   {
     *     "resource": "signer",
     *     "language": null,
     *     "id": "id-placeholder",
     *     "full_name": "Example",
     *     "email": null,
     *     "whatsapp_phone_number": null,
     *     "government_id": null,
     *     "has_accepted_terms": true
     *   }
     * ]
     * ```
     *
     * @param params Search, pagination and `sort` by `full_name` (default) or `updated_at`, with `-` for descending; other filters are not sent.
     * @param accountId Account override; otherwise the client's default account is used.
     * @return Matching signer records and optional pagination-header metadata.
     */
    suspend fun list(
        params: ListParams = ListParams(),
        accountId: String? = null,
    ): PaginatedResult<Signer> {
        val id = accountId(accountId)
        val query = ListParams(params.page, params.perPage, params.search, params.sort).toQueryMap()
        return callList("Failed to list signers", Signer::class.java) {
            http.get("/accounts/${pathSegment(id)}/signers", query)
        }
    }

    /**
     * Updates a signer (`PUT /accounts/{accountId}/signers/{signerId}`). The service rejects
     * changes while verification is in progress. Changing an unverified email or WhatsApp number
     * rotates its access/verification codes, so resend the notification before continuing.
     * Links that open the document without a code (certificate and identity verification) keep working
     * unless `cancelPreviousLinks` is true. It needs a replacement contact, sends nothing, and leaves
     * links of signers who already signed unchanged.
     *
     * Request body carries only the supplied fields, e.g.
     * `{"full_name":"John Dove","email":"john@example.com","whatsapp_phone_number":"+5548999990000","government_id":"39053344705"}`.
     * Response `data` is the complete updated signer documented by [get]. `government_id` holds the
     * CPF or CNPJ that [com.assinafy.sdk.VerificationMethod.DIGITAL_CERTIFICATE] requires.
     *
     * Wire operation: `PUT /v1/accounts/{accountId}/signers/{signerId}`.
     *
     * Request body (`application/json`; optional members may be omitted):
     * ```json
     * {
     *   "full_name": "Example",
     *   "email": "person@example.com",
     *   "whatsapp_phone_number": "+15555550100",
     *   "government_id": "government-id-placeholder",
     *   "cancel_previous_links": false
     * }
     * ```
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "resource": "signer",
     *   "language": null,
     *   "id": "id-placeholder",
     *   "full_name": "Example",
     *   "email": null,
     *   "whatsapp_phone_number": null,
     *   "government_id": null,
     *   "has_accepted_terms": true
     * }
     * ```
     *
     * @param signerId Stable signer identifier.
     * @param request Mutable identity/contact fields; null omits a field, an empty contact string clears it.
     * Verified in-flight contact channels cannot change; unverified links/OTPs rotate and need a resend.
     * @param accountId Account override; otherwise the client's default account is used.
     * @return Complete updated signer record.
     * @throws ValidationException if an ID is blank or a supplied email is invalid.
     */
    suspend fun update(
        signerId: String,
        request: UpdateSignerRequest,
        accountId: String? = null,
    ): Signer {
        val id = accountId(accountId)
        val sid = requireId(signerId, "Signer ID")
        val normalizedRequest = request.copy(
            fullName = request.fullName?.let { requireId(it, "Signer full name") },
            email = request.email?.trim()?.let { if (it.isEmpty()) it else requireValidEmail(it) },
        )
        val fields = normaliseUpdate(normalizedRequest)
        if (fields.isEmpty()) throw ValidationException("At least one signer field must be supplied")
        if (request.cancelPreviousLinks == true && (fields["email"] == "" || fields["whatsapp_phone_number"] == "")) {
            throw ValidationException("Previous links can only be cancelled when replacing a contact, not clearing it")
        }
        val body = fields + mapOf("cancel_previous_links" to request.cancelPreviousLinks)
        return call("Failed to update signer", Signer::class.java) {
            http.put(
                "/accounts/${pathSegment(id)}/signers/${pathSegment(sid)}",
                toJson(body),
            )
        }
    }

    /**
     * Deletes a signer (`DELETE /accounts/{accountId}/signers/{signerId}`).
     *
     * Request body: none. Response `data` is an empty JSON array.
     *
     * Wire operation: `DELETE /v1/accounts/{accountId}/signers/{signerId}`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * []
     * ```
     *
     * @param signerId Stable signer identifier.
     * @param accountId Account override; otherwise the client's default account is used.
     */
    suspend fun delete(
        signerId: String,
        accountId: String? = null,
    ) {
        val id = accountId(accountId)
        val sid = requireId(signerId, "Signer ID")
        callVoid("Failed to delete signer") {
            http.delete("/accounts/${pathSegment(id)}/signers/${pathSegment(sid)}")
        }
    }

    /**
     * Finds a signer by exact (case-insensitive) email, paging through the `search` results.
     * Returns `null` if none matches.
     *
     * Issues repeated `GET /accounts/{accountId}/signers?search={email}` requests with no request
     * body, and returns the first record whose `email` matches exactly, in the shape documented by
     * [get]. The API's `search` is a partial match, so this narrowing is done client-side.
     *
     * Wire operation: `GET /v1/accounts/{accountId}/signers`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * [
     *   {
     *     "resource": "signer",
     *     "language": null,
     *     "id": "id-placeholder",
     *     "full_name": "Example",
     *     "email": null,
     *     "whatsapp_phone_number": null,
     *     "government_id": null,
     *     "has_accepted_terms": true
     *   }
     * ]
     * ```
     *
     * @param email Valid email to match after trimming.
     * @param accountId Account override; otherwise the client's default account is used.
     * @return Exact signer match, or `null` when no page contains one.
     * @throws ValidationException if the email or account is invalid.
     */
    suspend fun findByEmail(
        email: String,
        accountId: String? = null,
    ): Signer? {
        val normalizedEmail = requireValidEmail(email)
        var page = 1
        while (true) {
            val result = try {
                list(ListParams(search = normalizedEmail, perPage = 100, page = page), accountId)
            } catch (e: ApiException) {
                if (e.statusCode == 404) return null else throw e
            }
            val match = result.data.firstOrNull { it.email?.equals(normalizedEmail, ignoreCase = true) == true }
            if (match != null) return match
            val lastPage = result.meta?.lastPage
            // Stop when pagination meta is absent (single page), the last page is reached, or the page is empty.
            if (lastPage == null || page >= lastPage || result.data.isEmpty()) return null
            page++
        }
    }

    /**
     * Lists the documents a workspace signer is party to, authenticated with the workspace API key
     * or bearer token. The signer must belong to the credential's workspace. For the signer's own
     * view with an access code, use [SignerDocumentResource.list].
     *
     * Wire operation: `GET /v1/signers/{signerId}/documents` with query `status`, `method`, `envelope_id`,
     * `search`, `tags`, `sort`, `page`, `per-page`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`), with `X-Pagination-*` headers
     * exposed through [PaginatedResult.meta]:
     * ```json
     * [
     *   {
     *     "resource": "document",
     *     "team_id": null,
     *     "id": "doc-id",
     *     "account_id": "account-id",
     *     "template_id": null,
     *     "name": "Agreement.pdf",
     *     "status": "pending_signature",
     *     "artifacts": {"original": "https://api.assinafy.com.br/v1/documents/doc-id/download/original"},
     *     "is_closed": false,
     *     "signing_url": "https://api.assinafy.com.br/v1/sign/doc-id",
     *     "decline_reason": null,
     *     "declined_by": null,
     *     "tags": [],
     *     "assignment": null,
     *     "pages": [],
     *     "created_at": "2026-01-01T00:00:00Z",
     *     "updated_at": "2026-01-01T00:00:00Z",
     *     "verification_code": null,
     *     "verification_url": null
     *   }
     * ]
     * ```
     *
     * @param signerId Signer ID placed in the URL path.
     * @param params Document filters, sort by `name` or `updated_at`, and pagination.
     * @return The signer's documents and optional pagination metadata.
     * @throws ValidationException if [signerId] is blank.
     */
    suspend fun listDocumentsAsWorkspace(
        signerId: String,
        params: ListParams = ListParams(),
    ): PaginatedResult<DocumentDetails> {
        val sid = requireId(signerId, "Signer ID")
        return callList("Failed to list signer documents", DocumentDetails::class.java) {
            http.get("/signers/${pathSegment(sid)}/documents", params.toQueryMap())
        }
    }

    /**
     * Searches a workspace signer's documents by name, authenticated with the workspace API key or
     * bearer token. For the signer's own view with an access code, use [SignerDocumentResource.search].
     *
     * Wire operation: `GET /v1/signers/{signerId}/documents/search` with query `search` (omitted
     * when null or blank).
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`):
     * ```json
     * [
     *   {
     *     "resource": "document",
     *     "team_id": null,
     *     "id": "doc-id",
     *     "account_id": "account-id",
     *     "template_id": null,
     *     "name": "Agreement.pdf",
     *     "status": "pending_signature",
     *     "artifacts": {"original": "https://api.assinafy.com.br/v1/documents/doc-id/download/original"},
     *     "is_closed": false,
     *     "signing_url": "https://api.assinafy.com.br/v1/sign/doc-id",
     *     "decline_reason": null,
     *     "declined_by": null,
     *     "tags": [],
     *     "assignment": null,
     *     "pages": [],
     *     "created_at": "2026-01-01T00:00:00Z",
     *     "updated_at": "2026-01-01T00:00:00Z",
     *     "verification_code": null,
     *     "verification_url": null
     *   }
     * ]
     * ```
     *
     * @param signerId Signer ID placed in the URL path.
     * @param search Optional document-name term.
     * @return Matching documents.
     * @throws ValidationException if [signerId] is blank.
     */
    suspend fun searchDocumentsAsWorkspace(
        signerId: String,
        search: String? = null,
    ): PaginatedResult<DocumentDetails> =
        searchDocumentsAsWorkspace(signerId, ListParams(search = search?.trim()?.takeIf { it.isNotEmpty() }))

    /**
     * Searches a workspace signer's documents with every documented filter: `status`, `method`,
     * `envelope_id`, `search`, `tags`, `sort`, `page` and `per-page`. The credential is the workspace
     * API key or bearer token.
     *
     * Wire operation: `GET /v1/signers/{signerId}/documents/search`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload, with `X-Pagination-*` headers exposed through [PaginatedResult.meta]:
     * ```json
     * [{"resource":"document","team_id":null,"id":"doc-1","account_id":"account-1","template_id":null,
     *   "name":"Agreement.pdf","status":"pending_signature","artifacts":{},"is_closed":false,
     *   "signing_url":null,"decline_reason":null,"declined_by":null,"tags":[],"assignment":null,"pages":[],
     *   "created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-01T00:00:00Z",
     *   "verification_code":null,"verification_url":null}]
     * ```
     *
     * @param signerId Signer ID placed in the URL path.
     * @param params Document filters, sort and pagination.
     * @return Matching documents and optional pagination metadata.
     * @throws ValidationException if [signerId] is blank.
     */
    suspend fun searchDocumentsAsWorkspace(signerId: String, params: ListParams): PaginatedResult<DocumentDetails> {
        val sid = requireId(signerId, "Signer ID")
        return callList("Failed to search signer documents", DocumentDetails::class.java) {
            http.get("/signers/${pathSegment(sid)}/documents/search", params.toQueryMap())
        }
    }

    /**
     * Fetches the current signer through a public signing-link access code.
     *
     * Request: `GET /signers/self?signer-access-code={code}` with no body and no account
     * credential. Response `data` is the signer payload documented by [get], with the signer's
     * verification state. See [SignerDocumentResource.self] for the maintained version.
     *
     * Wire operation: `GET /v1/signers/self`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "resource": "signer",
     *   "language": null,
     *   "id": "id-placeholder",
     *   "full_name": "Example",
     *   "email": null,
     *   "whatsapp_phone_number": null,
     *   "government_id": null,
     *   "has_accepted_terms": true,
     *   "verification_method": "Email",
     *   "has_signature": true,
     *   "has_initial": true,
     *   "is_signature_reusable": true
     * }
     * ```
     *
     * @param signerAccessCode One-time signer code sent only in the query string.
     * @return Current signer identity and signature state returned by the API.
     */
    @Deprecated("Use AssinafyClient.signerDocuments.self")
    suspend fun getSelf(signerAccessCode: String): Signer = SignerDocumentResource(publicHttp).self(signerAccessCode).let {
        Signer(
            id = it.id,
            fullName = it.fullName,
            email = it.email,
            whatsappPhoneNumber = it.whatsappPhoneNumber,
            governmentId = it.governmentId,
            hasAcceptedTerms = it.hasAcceptedTerms,
            hasSignature = it.hasSignature,
            hasInitial = it.hasInitial,
            isSignatureReusable = it.isSignatureReusable,
            verificationMethod = it.verificationMethod,
        ).apply { language = it.language }
    }

    /**
     * Records signer terms acceptance (`PUT /signers/accept-terms`).
     *
     * Request: the access code only as the `signer-access-code` query parameter, with an empty
     * body. Response `data` is returned as a map. See [SignerDocumentResource.acceptTerms] for the
     * maintained version.
     *
     * Wire operation: `PUT /v1/signers/accept-terms`.
     *
     * Request body: none.
     *
     * Response 200 body
     * ```json
     * {"status":200,"message":"OK","data":{"full_name":"Example Signer","email":"signer@example.com","has_accepted_terms":true}}
     * ```
     *
     * @param signerAccessCode One-time signer code sent only in the query string.
     * @return API success data normalized to a map.
     */
    @Deprecated("Use AssinafyClient.signerDocuments.acceptTerms")
    suspend fun acceptTerms(signerAccessCode: String): Map<String, Any> {
        val code = requireId(signerAccessCode, "Signer access code")
        return callMap("Failed to accept terms") {
            publicHttp.put("/signers/accept-terms${queryString("signer-access-code" to code)}")
        }
    }

    /**
     * Verifies the signer's email or WhatsApp one-time password (`POST /verify`).
     *
     * Request: the access code as the `signer-access-code` query parameter and
     * `{"verification-code":"123456"}` as the body — the wire key is hyphenated, and the same key
     * carries a code delivered over WhatsApp. The returned map contains `data` with an empty list. See
     * [SignerDocumentResource.verifyEmail] for the maintained version.
     *
     * Wire operation: `POST /v1/verify`.
     *
     * Request body (`application/json`; optional members may be omitted):
     * ```json
     * {
     *   "verification-code": "123456"
     * }
     * ```
     *
     * Response 200 body
     * ```json
     * {"status":200,"message":"OK","data":[]}
     * ```
     *
     * @param signerAccessCode One-time signer code sent only in the query string.
     * @param verificationCode Verification value sent using the exact `verification-code` JSON key.
     * @return API success data normalized to a map.
     */
    @Deprecated("Use AssinafyClient.signerDocuments.verifyEmail")
    suspend fun verifyEmail(
        signerAccessCode: String,
        verificationCode: String,
    ): Map<String, Any> {
        val code = requireId(signerAccessCode, "Signer access code")
        val verification = requireId(verificationCode, "Verification code")
        val body = mapOf("verification-code" to verification)
        return callMap("Failed to verify email") {
            publicHttp.post("/verify${queryString("signer-access-code" to code)}", toJson(body))
        }
    }

    /**
     * Uploads the signer's signature or initial image (`POST /signature`).
     *
     * Request: the access code, `type`, and `reuse` as query parameters, and the **raw image bytes**
     * as the body with an `image/png` or `image/jpeg` content type — not multipart form data.
     * The success envelope is validated. See [SignerDocumentResource.uploadSignature] for the
     * maintained PNG/JPEG overloads.
     *
     * Wire operation: `POST /v1/signature`.
     *
     * Send the raw PNG or JPEG file as the request body.
     *
     * Response 200 body
     * ```json
     * {"status":200,"message":"OK","data":[]}
     * ```
     *
     * @param type `"signature"` or `"initial"`.
     * @param imageData Raw PNG or JPEG bytes.
     * @param contentType MIME type of [imageData]: `image/png` or `image/jpeg`.
     * @param reuse Optional instruction to update whether the image can be reused.
     * @throws ValidationException if the access code/type is blank, bytes are empty, or MIME type is unsupported.
     */
    @Deprecated("Use AssinafyClient.signerDocuments.uploadSignature")
    suspend fun uploadSignature(
        signerAccessCode: String,
        type: String,
        imageData: ByteArray,
        contentType: String = "image/png",
        reuse: Boolean? = null,
    ) {
        SignerDocumentResource(publicHttp).uploadSignature(signerAccessCode, imageData, type, reuse, contentType)
    }

    /**
     * Downloads a signer's stored signature or initials as raw image bytes
     * (`GET /signature/{signatureType}`).
     *
     * Request: the access code as the `signer-access-code` query parameter, no body. The response
     * is the raw image rather than the JSON envelope. See [SignerDocumentResource.downloadSignature]
     * for the maintained version.
     *
     * Wire operation: `GET /v1/signature/{signatureType}`.
     *
     * Request body: none.
     *
     * Response 200: raw binary bytes (`image` media types), without a JSON envelope.
     *
     * @param signerAccessCode One-time signer code sent only in the query string.
     * @param type Stored image kind, normally [com.assinafy.sdk.SignatureType.SIGNATURE] or
     * [com.assinafy.sdk.SignatureType.INITIAL].
     * @return Raw PNG or JPEG response bytes.
     * @throws ValidationException if the signer access code or image type is blank.
     */
    @Deprecated("Use AssinafyClient.signerDocuments.downloadSignature")
    suspend fun downloadSignature(
        signerAccessCode: String,
        type: String,
    ): ByteArray =
        SignerDocumentResource(publicHttp).downloadSignature(signerAccessCode, type)

    private fun normalise(request: CreateSignerRequest): Map<String, Any> = buildMap {
        request.fullName?.trim()?.takeIf { it.isNotEmpty() }?.let { put("full_name", it) }
        request.email?.trim()?.takeIf { it.isNotEmpty() }?.let { put("email", it) }
        request.whatsappPhoneNumber?.trim()?.takeIf { it.isNotEmpty() }?.let { put("whatsapp_phone_number", it) }
        @Suppress("DEPRECATION")
        (request.governmentId ?: request.cpf)?.trim()?.takeIf { it.isNotEmpty() }?.let { put("government_id", it) }
        @Suppress("DEPRECATION")
        request.metadata?.let { put("metadata", it) }
    }

    private fun normaliseUpdate(request: UpdateSignerRequest): Map<String, Any?> = buildMap {
        request.fullName?.trim()?.takeIf { it.isNotEmpty() }?.let { put("full_name", it) }
        request.email?.trim()?.let { put("email", it) }
        request.whatsappPhoneNumber?.trim()?.let { put("whatsapp_phone_number", it) }
        @Suppress("DEPRECATION")
        (request.governmentId ?: request.cpf)?.trim()?.let { put("government_id", it) }
    }
}

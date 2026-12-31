package com.assinafy.sdk.resources

import com.assinafy.sdk.Logger
import com.assinafy.sdk.NoOpLogger
import com.assinafy.sdk.NotificationEvent
import com.assinafy.sdk.NotificationSenderType
import com.assinafy.sdk.RetentionPeriod
import com.assinafy.sdk.exceptions.ValidationException
import com.assinafy.sdk.http.ApiHttpClient
import com.assinafy.sdk.models.AccountIdentity
import com.assinafy.sdk.models.AccountIdentityAddress
import com.assinafy.sdk.models.AccountTheme
import com.assinafy.sdk.models.AccountUsage
import com.assinafy.sdk.models.DocumentRetention
import com.assinafy.sdk.models.DocumentRetentionSetting
import com.assinafy.sdk.models.DocumentStatsGranularity
import com.assinafy.sdk.models.DocumentStatsRow
import com.assinafy.sdk.models.HiddenDocument
import com.assinafy.sdk.models.NotificationPolicy
import com.assinafy.sdk.models.PaginatedResult
import com.assinafy.sdk.models.Workspace
import com.assinafy.sdk.models.WorkspaceListItem
import com.assinafy.sdk.request.CreateWorkspaceRequest
import com.assinafy.sdk.request.ListParams
import com.assinafy.sdk.request.UpdateAccountIdentityRequest
import com.assinafy.sdk.request.UpdateWorkspaceRequest
import com.assinafy.sdk.util.ApiValidator
import com.assinafy.sdk.util.requireValidEmail

/**
 * Workspace (account) management. A "workspace" and an "account" are the same API entity.
 *
 * Unlike the account-scoped resources, every method here names its target account explicitly:
 * [list] spans all accounts the credential can reach, and [delete] is irreversible, so this resource
 * deliberately has no default-account fallback.
 * API and transport failures use the SDK's typed exception hierarchy.
 */
class WorkspaceResource internal constructor(
    http: ApiHttpClient,
    logger: Logger = NoOpLogger,
) : BaseResource(http, logger = logger) {

    /**
     * Reads the workspace identity as its owner with an API key or login token. OAuth apps receive 403.
     * Before registration all values, including the fields of the address, are null.
     *
     * Wire operation: `GET /v1/accounts/{accountId}/customer`.
     *
     * Request body: none.
     *
     * Response 200 `data`
     *
     * ```json
     * {
     *   "id": "identity-1",
     *   "name": "Example",
     *   "taxpayer_id": "AB123456000195",
     *   "phone_number": "11999990000",
     *   "email": "owner@example.com",
     *   "municipal_inscription": "123",
     *   "state_inscription": "ISENTO",
     *   "company": "Example Ltda",
     *   "address": {
     *     "line1": "Rua Exemplo",
     *     "line2": "Sala 2",
     *     "house_number": "12",
     *     "neighborhood": "Centro",
     *     "city": "São Paulo",
     *     "state": "SP",
     *     "postal_code": "01000-000"
     *   },
     *   "created_at": "2026-01-01T00:00:00Z",
     *   "updated_at": "2026-01-02T00:00:00Z"
     * }
     * ```
     */
    suspend fun getIdentity(accountId: String): AccountIdentity =
        call("Failed to read workspace identity", AccountIdentity::class.java) {
            http.get("/accounts/${pathSegment(accountId(accountId))}/customer")
        }

    /**
     * Saves identity as the owner with an API key or login token. OAuth apps receive 403.
     * The first save needs name, taxpayer ID, phone, email and address with line1, house number, neighborhood and postal code.
     * Later saves accept partial changes. The service validates first-save requirements.
     *
     * Wire operation: `PUT /v1/accounts/{accountId}/customer`.
     *
     * Request body
     *
     * ```json
     * {
     *   "name": "Example",
     *   "taxpayer_id": "AB123456000195",
     *   "phone_number": "11999990000",
     *   "email": "owner@example.com",
     *   "municipal_inscription": "123",
     *   "state_inscription": "ISENTO",
     *   "company": "Example Ltda",
     *   "address": {
     *     "line1": "Rua Exemplo",
     *     "line2": "Sala 2",
     *     "house_number": "12",
     *     "neighborhood": "Centro",
     *     "city": "São Paulo",
     *     "state": "SP",
     *     "postal_code": "01000-000"
     *   }
     * }
     * ```
     *
     * Response 200 `data`
     *
     * ```json
     * {
     *   "id": "identity-1",
     *   "name": "Example",
     *   "taxpayer_id": "AB123456000195",
     *   "phone_number": "11999990000",
     *   "email": "owner@example.com",
     *   "municipal_inscription": "123",
     *   "state_inscription": "ISENTO",
     *   "company": "Example Ltda",
     *   "address": {
     *     "line1": "Rua Exemplo",
     *     "line2": "Sala 2",
     *     "house_number": "12",
     *     "neighborhood": "Centro",
     *     "city": "São Paulo",
     *     "state": "SP",
     *     "postal_code": "01000-000"
     *   },
     *   "created_at": "2026-01-01T00:00:00Z",
     *   "updated_at": "2026-01-02T00:00:00Z"
     * }
     * ```
     */
    suspend fun updateIdentity(accountId: String, request: UpdateAccountIdentityRequest): AccountIdentity {
        val email = request.email?.let { requireValidEmail(it) }
        request.name?.let { requireId(it, "Name") }
        request.taxpayerId?.let { requireId(it, "Taxpayer ID") }
        request.phoneNumber?.let { requireId(it, "Phone number") }
        if (request == UpdateAccountIdentityRequest() || request.address == AccountIdentityAddress()) {
            throw ValidationException("Specify identity fields to update")
        }
        val body = toJson(request.copy(email = email))
        return call("Failed to update workspace identity", AccountIdentity::class.java) {
            http.put("/accounts/${pathSegment(accountId(accountId))}/customer", body)
        }
    }

    /**
     * Creates a workspace (`POST /accounts`).
     *
     * Request body: `{"name":"Acme Inc.","notification_sender_type":"Account"}`; null fields are
     * omitted. Response `data`:
     *
     * Wire operation: `POST /v1/accounts`.
     * An optional `idempotencyKey` on the request is sent as the `Idempotency-Key` header, never in the body.
     *
     * Request body (`application/json`; optional members may be omitted):
     * ```json
     * {
     *   "name": "Example",
     *   "primary_color": "2072b9",
     *   "secondary_color": "ffffff",
     *   "notification_sender_type": "User"
     * }
     * ```
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "resource": "account",
     *   "id": "id-placeholder",
     *   "name": "Example",
     *   "primary_color": null,
     *   "secondary_color": null,
     *   "require_mfa": false,
     *   "notification_sender_type": "User",
     *   "roles": ["owner"],
     *   "is_delete_allowed": true,
     *   "created_at": "2026-01-01T00:00:00Z"
     * }
     * ```
     *
     * @param request Name, sender identity, and optional branding colors.
     * @return Complete created account.
     * @throws ValidationException for a blank name, unsupported sender type, or invalid color.
     */
    suspend fun create(request: CreateWorkspaceRequest): Workspace {
        if (request.name.isBlank()) {
            throw ValidationException("Workspace name is required")
        }
        validateSenderType(request.notificationSenderType)
        validateColor(request.primaryColor, "Primary color")
        validateColor(request.secondaryColor, "Secondary color")
        ApiValidator.requireIdempotencyKey(request.idempotencyKey)
        val body = buildMap<String, Any> {
            put("name", request.name.trim())
            request.notificationSenderType?.let { put("notification_sender_type", it) }
            request.primaryColor?.let { put("primary_color", it) }
            request.secondaryColor?.let { put("secondary_color", it) }
        }
        return call("Failed to create workspace", Workspace::class.java) {
            http.postIdempotent("/accounts", toJson(body), request.idempotencyKey)
        }
    }

    /**
     * Lists workspaces accessible to the credential (`GET /accounts`).
     *
     * Request body/query: none. Response `data` is an array of the account payload documented by
     * [get]. With an OAuth token it holds exactly the one workspace the user approved, so
     * `list().data.first().id` is how an OAuth integration finds its workspace id.
     *
     * Wire operation: `GET /v1/accounts`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * [
     *   {
     *     "resource": "account",
     *     "id": "id-placeholder",
     *     "name": "Example",
     *     "primary_color": null,
     *     "secondary_color": null,
     *     "notification_sender_type": "User",
     *     "roles": ["owner"],
     *     "is_delete_allowed": true,
     *     "created_at": "2026-01-01T00:00:00Z"
     *   }
     * ]
     * ```
     *
     * @return Accounts and optional pagination-header metadata.
     */
    suspend fun list(): PaginatedResult<WorkspaceListItem> = callList("Failed to list workspaces", WorkspaceListItem::class.java) {
        http.get("/accounts")
    }

    /**
     * Fetches a workspace by ID (`GET /accounts/{accountId}`).
     *
     * Request body: none. Response `data`:
     *
     * Wire operation: `GET /v1/accounts/{accountId}`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "resource": "account",
     *   "id": "id-placeholder",
     *   "name": "Example",
     *   "primary_color": null,
     *   "secondary_color": null,
     *   "require_mfa": false,
     *   "notification_sender_type": "User",
     *   "roles": ["owner"],
     *   "is_delete_allowed": true,
     *   "created_at": "2026-01-01T00:00:00Z",
     *   "limits": {"webhook_endpoints": 3}
     * }
     * ```
     *
     * @param accountId Stable account identifier.
     * @return Complete account record.
     */
    suspend fun get(accountId: String): Workspace = get(accountId, expandSigningFeatures = false)

    /**
     * Get account. Set expandSigningFeatures to send expand=signing_features. Feature flags describe current entitlements; estimates still check balances and request rules.
     *
     * Wire operation: `GET /v1/accounts/{accountId}`.
     *
     * Request body: none.
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * {
     *   "resource": "account",
     *   "id": "id-placeholder",
     *   "name": "Acme Inc.",
     *   "primary_color": "aabbcc",
     *   "secondary_color": "112233",
     *   "require_mfa": false,
     *   "notification_sender_type": "User",
     *   "roles": [
     *     "example"
     *   ],
     *   "is_delete_allowed": true,
     *   "limits": {
     *     "webhook_endpoints": 1
     *   },
     *   "signing_features": {
     *     "DigitalCertificate": true,
     *     "VerificationIdDocumentFaceMatchBasic": false,
     *     "WhatsappNotification": true,
     *     "VerificationBypass": false,
     *     "Teams": true,
     *     "Embed": false
     *   },
     *   "created_at": "2026-06-03T03:54:16Z"
     * }
     * ```
     */
    suspend fun get(accountId: String, expandSigningFeatures: Boolean): Workspace {
        val id = requireId(accountId, "Account ID")
        return call("Failed to fetch workspace", Workspace::class.java) {
            http.get("/accounts/${pathSegment(id)}", if (expandSigningFeatures) mapOf("expand" to "signing_features") else emptyMap())
        }
    }

    /**
     * Updates a workspace (`PUT /accounts/{accountId}`).
     *
     * Request body carries only the supplied fields, e.g.
     * `{"name":"Acme Inc.","notification_sender_type":"Account"}`. Response `data` is the complete
     * updated account documented by [get].
     *
     * Wire operation: `PUT /v1/accounts/{accountId}`. Only owners with MFA enabled may enable require_mfa.
     *
     * Request body (`application/json`; optional members may be omitted):
     * ```json
     * {
     *   "name": "Example",
     *   "primary_color": "2072b9",
     *   "secondary_color": null,
     *   "require_mfa": false,
     *   "notification_sender_type": "User"
     * }
     * ```
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "resource": "account",
     *   "id": "id-placeholder",
     *   "name": "Example",
     *   "primary_color": null,
     *   "secondary_color": null,
     *   "require_mfa": false,
     *   "notification_sender_type": "User",
     *   "roles": ["owner"],
     *   "is_delete_allowed": true,
     *   "created_at": "2026-01-01T00:00:00Z"
     * }
     * ```
     *
     * @param accountId Stable account identifier.
     * @param request Non-empty set of account fields to replace.
     * @return Complete updated account.
     * @throws ValidationException for blank IDs/names, empty updates, unsupported sender types, or invalid colors.
     */
    suspend fun update(accountId: String, request: UpdateWorkspaceRequest): Workspace {
        val id = requireId(accountId, "Account ID")
        if (request.name?.isBlank() == true) {
            throw ValidationException("Workspace name is required")
        }
        validateSenderType(request.notificationSenderType)
        validateColor(request.primaryColor, "Primary color")
        validateColor(request.secondaryColor, "Secondary color")
        if (request.clearPrimaryColor && request.primaryColor != null || request.clearSecondaryColor && request.secondaryColor != null) {
            throw ValidationException("Set a color or clear it, not both")
        }
        val body = buildMap<String, Any?> {
            request.name?.let { put("name", it.trim()) }
            request.requireMfa?.let { put("require_mfa", it) }
            request.notificationSenderType?.let { put("notification_sender_type", it) }
            request.primaryColor?.let { put("primary_color", it) }
            request.secondaryColor?.let { put("secondary_color", it) }
            if (request.clearPrimaryColor) put("primary_color", null)
            if (request.clearSecondaryColor) put("secondary_color", null)
        }
        if (body.isEmpty()) throw ValidationException("At least one workspace field is required")
        return call("Failed to update workspace", Workspace::class.java) {
            http.put("/accounts/${pathSegment(id)}", toJsonAllowNulls(body))
        }
    }

    /**
     * Deletes a workspace (`DELETE /accounts/{accountId}`).
     *
     * Request body: `{"force":false}`, sent only when [force] is supplied. Response `data` is an
     * empty JSON array.
     *
     * Wire operation: `DELETE /v1/accounts/{accountId}`.
     *
     * Request body (`application/json`; optional members may be omitted):
     * ```json
     * {
     *   "force": true
     * }
     * ```
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * []
     * ```
     *
     * @param accountId Stable account identifier.
     * @param force Optional server-side force flag; omit it to use normal deletion safeguards.
     */
    suspend fun delete(accountId: String, force: Boolean? = null) {
        val id = requireId(accountId, "Account ID")
        callVoid("Failed to delete workspace") {
            http.delete("/accounts/${pathSegment(id)}", force?.let { toJson(mapOf("force" to it)) })
        }
    }

    /**
     * Fetches the account's branding theme (`GET /accounts/{accountId}/theme`).
     *
     * Request body: none. Response `data`:
     *
     * Wire operation: `GET /v1/accounts/{accountId}/theme`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "account_name": "example",
     *   "primary_color": "2072b9",
     *   "secondary_color": null,
     *   "logo": "https://example.com/resource"
     * }
     * ```
     *
     * @param accountId Stable account identifier.
     * @return Account name, colors, and optional logo URL.
     */
    suspend fun getTheme(accountId: String): AccountTheme {
        val id = requireId(accountId, "Account ID")
        return call("Failed to fetch account theme", AccountTheme::class.java) {
            http.get("/accounts/${pathSegment(id)}/theme")
        }
    }

    /**
     * Downloads the account logo image as raw bytes (`GET /accounts/{accountId}/logo`).
     * Returns `null` when the account has no logo set (the API responds `404`).
     *
     * Request body: none. The response is the raw image, not the JSON envelope, and its bytes are
     * returned unchanged.
     *
     * Wire operation: `GET /v1/accounts/{accountId}/logo`.
     *
     * Request body: none.
     *
     * Response 200: raw binary bytes (`image` media types), without a JSON envelope.
     *
     * @param accountId Stable account identifier.
     * @return Unmodified image bytes, or `null` for HTTP 404.
     */
    suspend fun getLogo(accountId: String): ByteArray? {
        val id = requireId(accountId, "Account ID")
        return callBinaryOptional("Failed to download account logo") {
            http.getBinary("/accounts/${pathSegment(id)}/logo")
        }
    }

    /**
     * Uploads or replaces the account logo as a single multipart `file` part
     * (`POST /accounts/{accountId}/logo`).
     *
     * Request body: `multipart/form-data` with one `file` part carrying the image bytes and
     * [contentType]. Returns Unit after a successful upload. The server reports the stored file version.
     *
     * Wire operation: `POST /v1/accounts/{accountId}/logo`.
     *
     * Request body (`multipart/form-data`; optional members may be omitted):
     * ```json
     * {
     *   "file": "<binary bytes>"
     * }
     * ```
     *
     * Response 200 body; optional members depend on document state and permissions:
     * ```json
     * {
     *   "status": 200,
     *   "message": "OK",
     *   "data": {"mime_type":"image/png","version":1,"updated_at":"2026-01-01T00:00:00Z"}
     * }
     * ```
     *
     * @param accountId Stable account identifier.
     * @param fileData Non-empty image bytes.
     * @param fileName Non-blank multipart file name.
     * @param contentType `image/png` (default), `image/jpeg` or `image/webp`; the API answers `400` to any other image.
     * @throws ValidationException for blank identifiers/names, empty bytes, or a non-image MIME type.
     */
    suspend fun uploadLogo(
        accountId: String,
        fileData: ByteArray,
        fileName: String,
        contentType: String = "image/png",
    ) {
        val id = requireId(accountId, "Account ID")
        val name = requireId(fileName, "Logo file name")
        if (fileData.isEmpty()) throw ValidationException("Logo file data is empty")
        if (!contentType.startsWith("image/")) throw ValidationException("Logo content type must be an image")
        callVoid("Failed to upload account logo") {
            http.postMultipartFile("/accounts/${pathSegment(id)}/logo", "file", name, fileData, contentType)
        }
    }

    /**
     * Deletes the account's current logo (`DELETE /accounts/{accountId}/logo`).
     *
     * The SDK validates the success envelope and returns [Unit].
     *
     * Wire operation: `DELETE /v1/accounts/{accountId}/logo`.
     *
     * Request body: none.
     *
     * Response 200 body
     * ```json
     * {"status":200,"message":"OK","data":[]}
     * ```
     *
     * @param accountId Stable account identifier.
     */
    suspend fun deleteLogo(accountId: String) {
        val id = requireId(accountId, "Account ID")
        callVoid("Failed to delete account logo") { http.delete("/accounts/${pathSegment(id)}/logo") }
    }

    /**
     * Returns account document and signature KPIs.
     *
     * Wire operation: `GET /v1/accounts/{accountId}/stats`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * [
     *   {
     *     "period": "2026-10",
     *     "documents_uploaded": 1,
     *     "documents_sent": 1,
     *     "signature_requests": 1,
     *     "signature_requests_notification_email": 1,
     *     "signature_requests_notification_whatsapp": 0,
     *     "signature_requests_verification_email": 1,
     *     "signature_requests_verification_whatsapp": 0,
     *     "signature_requests_verification_digital_certificate": 0,
     *     "signature_requests_viewed": 1,
     *     "signature_requests_completed": 1,
     *     "documents_certified": 1
     *   }
     * ]
     * ```
     *
     * @param accountId Stable account identifier.
     * @param granularity `monthly`, `daily`, or `null` for the API default.
     * Request body: none. Query: optional `granularity=monthly|daily` and `month=YYYY-MM`.
     *
     * @param month Required `YYYY-MM` target when [granularity] is `daily`.
     * @return Zero-filled KPI periods, newest-first. Monthly queries default to 12 rows;
     * notification counters can exceed total requests because a signer notified through multiple
     * channels counts once per channel, while verification counters partition the request total.
     * @throws ValidationException for a blank account, unsupported granularity, or invalid/missing month.
     */
    suspend fun getStats(
        accountId: String,
        granularity: String? = null,
        month: String? = null,
    ): List<DocumentStatsRow> {
        val id = requireId(accountId, "Account ID")
        if (granularity != null && granularity !in GRANULARITIES) {
            throw ValidationException("Stats granularity must be monthly or daily")
        }
        if (granularity == DocumentStatsGranularity.DAILY.wireValue && month == null) {
            throw ValidationException("Month is required for daily statistics")
        }
        ApiValidator.requireMonth(month)
        return callList("Failed to fetch account statistics", DocumentStatsRow::class.java) {
            http.get(
                "/accounts/${pathSegment(id)}/stats",
                mapOf("granularity" to granularity, "month" to month),
            )
        }.data
    }

    private fun validateSenderType(value: String?) {
        if (value != null && value !in setOf(NotificationSenderType.USER, NotificationSenderType.ACCOUNT)) {
            throw ValidationException("Notification sender type must be User or Account")
        }
    }

    private fun validateColor(value: String?, name: String) {
        if (value != null && !HEX_COLOR.matches(value)) {
            throw ValidationException("$name must be exactly six hexadecimal characters without #")
        }
    }

    /** Account-input validation constants. */
    companion object {
        private val HEX_COLOR = Regex("^[0-9a-fA-F]{6}$")
        private val GRANULARITIES = DocumentStatsGranularity.entries.map { it.wireValue }.toSet()
    }

    /**
     * Get account usage. Uses account:read; balances can be unlimited (null).
     *
     * Wire operation: `GET /v1/accounts/{accountId}/usage`.
     *
     * Request body: none.
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * {
     *   "plan": "Pro",
     *   "type": "plan",
     *   "features": [{"id":"feature-1","code":"Embed","name":"Embedded signing"}],
     *   "documents_renewal_date": "2026-12-01",
     *   "balances": {
     *     "documents": {
     *       "balance": 100,
     *       "limit": 100,
     *       "spent": 0
     *     },
     *     "credits": {
     *       "balance": 100,
     *       "limit": 100,
     *       "spent": 0
     *     }
     *   }
     * }
     * ```
     */
    suspend fun getUsage(accountId: String): AccountUsage {
        val id = pathSegment(requireId(accountId, "Account ID"))
        return call("Failed to fetch account usage", AccountUsage::class.java) { http.get("/accounts/$id/usage") }
    }

    /**
     * Get the workspace notification policy.
     *
     * Wire operation: `GET /v1/accounts/{accountId}/notification-policy`.
     *
     * Request body: none.
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * {
     *   "editable": true,
     *   "owners_receive_all": false,
     *   "events": {
     *     "DocumentCompleted": true,
     *     "SignerDeclined": true,
     *     "DocumentCancelled": true,
     *     "DocumentAboutToExpire": true,
     *     "DocumentExpired": true,
     *     "DocumentExpirationReset": true,
     *     "DocumentProcessingFailed": true,
     *     "TemplateProcessingFailed": true,
     *     "SignerWhatsappFailed": true,
     *     "SignerEmailFailed": true,
     *     "ContractRenewalNotice": true,
     *     "ContractExpiring": true,
     *     "ContractExpired": true,
     *     "ContractRenewed": true,
     *     "SignerViewed": false,
     *     "SignerSigned": true,
     *     "SignerIdentityReviewRequired": true
     *   }
     * }
     * ```
     */
    suspend fun getNotificationPolicy(accountId: String): NotificationPolicy {
        val id = pathSegment(requireId(accountId, "Account ID"))
        return call("Failed to fetch notification policy", NotificationPolicy::class.java) { http.get("/accounts/$id/notification-policy") }
    }

    /**
     * Update the workspace notification policy. Owners only. Omitted keys remain unchanged; identity-review email cannot be disabled.
     *
     * Wire operation: `PUT /v1/accounts/{accountId}/notification-policy`.
     *
     * Request body (`application/json`; optional fields may be omitted):
     * ```json
     * {
     *   "events": {
     *     "DocumentCompleted": true,
     *     "SignerDeclined": true,
     *     "DocumentCancelled": true,
     *     "DocumentAboutToExpire": true,
     *     "DocumentExpired": true,
     *     "DocumentExpirationReset": true,
     *     "DocumentProcessingFailed": true,
     *     "TemplateProcessingFailed": true,
     *     "SignerWhatsappFailed": true,
     *     "SignerEmailFailed": true,
     *     "ContractRenewalNotice": true,
     *     "ContractExpiring": true,
     *     "ContractExpired": true,
     *     "ContractRenewed": true,
     *     "SignerViewed": false,
     *     "SignerSigned": true,
     *     "SignerIdentityReviewRequired": true
     *   },
     *   "owners_receive_all": true
     * }
     * ```
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * {
     *   "editable": true,
     *   "owners_receive_all": false,
     *   "events": {
     *     "DocumentCompleted": true,
     *     "SignerDeclined": true,
     *     "DocumentCancelled": true,
     *     "DocumentAboutToExpire": true,
     *     "DocumentExpired": true,
     *     "DocumentExpirationReset": true,
     *     "DocumentProcessingFailed": true,
     *     "TemplateProcessingFailed": true,
     *     "SignerWhatsappFailed": true,
     *     "SignerEmailFailed": true,
     *     "ContractRenewalNotice": true,
     *     "ContractExpiring": true,
     *     "ContractExpired": true,
     *     "ContractRenewed": true,
     *     "SignerViewed": false,
     *     "SignerSigned": true,
     *     "SignerIdentityReviewRequired": true
     *   }
     * }
     * ```
     */
    suspend fun updateNotificationPolicy(
        accountId: String,
        events: Map<String, Boolean>? = null,
        ownersReceiveAll: Boolean? = null,
    ): NotificationPolicy {
        val id = pathSegment(requireId(accountId, "Account ID"))
        if (events?.keys?.any { it !in NotificationEvent.ALL } == true) throw ValidationException("Unknown notification event")
        if (events.isNullOrEmpty() && ownersReceiveAll == null) throw ValidationException("At least one notification policy change is required")
        val body = mapOf("events" to events, "owners_receive_all" to ownersReceiveAll)
        return call("Failed to update notification policy", NotificationPolicy::class.java) {
            http.put("/accounts/$id/notification-policy", toJson(body))
        }
    }

    /**
     * Reads the retention period as an owner on an eligible plan. Null disables new hidings.
     *
     * Wire operation: `GET /v1/accounts/{accountId}/document-retention`.
     *
     * Request body: none.
     *
     * Response 200 `data`
     * ```json
     * {"period":"P12M"}
     * ```
     */
    suspend fun getDocumentRetention(accountId: String): DocumentRetentionSetting =
        call("Failed to read retention", DocumentRetentionSetting::class.java) {
            http.get(retentionPath(accountId))
        }

    /**
     * Owners can set a [RetentionPeriod] or pass null to disable new hidings. Applies to existing finished documents too.
     * Owners get seven days’ notice. Already hidden documents still face erasure thirty days after hiding unless restored.
     *
     * Wire operation: `PUT /v1/accounts/{accountId}/document-retention`.
     *
     * Request body
     * ```json
     * {"period":null}
     * ```
     *
     * Response 200 `data`
     * ```json
     * {"period":null}
     * ```
     */
    suspend fun setDocumentRetention(accountId: String, period: String?): DocumentRetentionSetting {
        if (period != null && period !in RetentionPeriod.ALL) throw ValidationException("Unsupported retention period")
        return call("Failed to change retention", DocumentRetentionSetting::class.java) {
            http.put(retentionPath(accountId), toJsonAllowNulls(DocumentRetentionSetting(period)))
        }
    }

    /**
     * Lists restorable documents as an owner, most recently hidden first. Supports page and per-page (1–100).
     *
     * Wire operation: `GET /v1/accounts/{accountId}/document-retention/hidden`.
     *
     * Request body: none.
     *
     * Response 200 `data`
     * ```json
     * [{"id":"doc-1","name":"Agreement.pdf","hidden_on":"2027-01-08","erases_on":"2027-02-07"}]
     * ```
     */
    suspend fun listHiddenDocuments(accountId: String, params: ListParams = ListParams()): PaginatedResult<HiddenDocument> =
        callList("Failed to list hidden documents", HiddenDocument::class.java) {
            http.get(retentionPath(accountId) + "/hidden", ListParams(params.page, params.perPage).toQueryMap())
        }

    /**
     * Restores and permanently keeps a retention-hidden document in its original team. Owners only.
     * Erasure in progress returns 410. Member deletions return 404.
     *
     * Wire operation: `PUT /v1/accounts/{accountId}/document-retention/hidden/{documentId}/restore`.
     *
     * Request body: none.
     *
     * Response 200 `data`
     * ```json
     * {"deletes_on":null,"kept":true}
     * ```
     */
    suspend fun restoreHiddenDocument(accountId: String, documentId: String): DocumentRetention =
        call("Failed to restore hidden document", DocumentRetention::class.java) {
            val id = pathSegment(requireId(documentId, "Document ID"))
            http.put(retentionPath(accountId) + "/hidden/$id/restore")
        }

    private fun retentionPath(accountId: String): String = "/accounts/${pathSegment(requireId(accountId, "Account ID"))}/document-retention"
}

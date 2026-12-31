package com.assinafy.sdk.resources

import com.assinafy.sdk.IdentityReviewDecision
import com.assinafy.sdk.IdentityReviewImage
import com.assinafy.sdk.Logger
import com.assinafy.sdk.NoOpLogger
import com.assinafy.sdk.exceptions.ValidationException
import com.assinafy.sdk.http.ApiHttpClient
import com.assinafy.sdk.models.Assignment
import com.assinafy.sdk.models.AssignmentSignerCapacity
import com.assinafy.sdk.models.CostEstimate
import com.assinafy.sdk.models.PaginatedResult
import com.assinafy.sdk.models.ReplacementPreview
import com.assinafy.sdk.models.ResendEmailResponse
import com.assinafy.sdk.models.ScheduledSend
import com.assinafy.sdk.models.SignerIdentityReview
import com.assinafy.sdk.models.SignerNotificationHistory
import com.assinafy.sdk.models.WhatsappNotification
import com.assinafy.sdk.request.CreateAssignmentRequest
import com.assinafy.sdk.request.CreateEnvelopeRequest
import com.assinafy.sdk.request.ListParams
import com.assinafy.sdk.request.ReplaceSignerRequest
import com.assinafy.sdk.util.ApiValidator
import com.assinafy.sdk.util.AssignmentValidation
import com.assinafy.sdk.util.EnvelopeValidation

/**
 * Assignment (signature request) operations scoped to a document: create, cost estimation,
 * expiration management, decline, resend, and WhatsApp notification listing.
 * API failures surface as [com.assinafy.sdk.exceptions.ApiException]; transport failures surface as
 * [com.assinafy.sdk.exceptions.NetworkException].
 */
class AssignmentResource internal constructor(
    http: ApiHttpClient,
    defaultAccountId: String? = null,
    logger: Logger = NoOpLogger,
    private val publicHttp: ApiHttpClient = http,
) : BaseResource(http, defaultAccountId, logger) {

    /**
     * Lists assignments with `GET /assignments` and no request body.
     *
     * Reads `page`, `per-page` and `sort` from [params]. Sends [accountId] or the configured account
     * as `accountId`; OAuth can infer its workspace when neither is set. API-key calls need one.
     * Response `data` is an array of complete [Assignment] values and `X-Pagination-*` headers are
     * exposed through [PaginatedResult.meta].
     *
     * Wire operation: `GET /v1/assignments`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * [
     *   {
     *     "resource": "assignment",
     *     "id": "id-placeholder",
     *     "sender_email": "person@example.com",
     *     "method": "virtual",
     *     "expires_at": null,
     *     "message": null,
     *     "signers": [{"resource": "signer", "id": "id-placeholder", "full_name": "Example", "email": null, "whatsapp_phone_number": null, "government_id": null, "has_accepted_terms": true, "verification_method": null, "identity_verification_status": null, "notification_methods": ["Email"], "step": 1, "notified": true, "completed": true, "notification_history": [{"event": "signature_request", "status": "sent", "error_code": null, "error_message": null, "sent_at": null, "failed_at": null}]}],
     *     "copy_receivers": [{"resource": "signer", "id": "id-placeholder", "full_name": "Example", "email": null, "whatsapp_phone_number": null, "government_id": null, "has_accepted_terms": true}],
     *     "items": [{"id": "id-placeholder", "page": {"id": "id-placeholder", "number": 1, "height": 1, "width": 1, "download_url": "https://example.com/resource"}, "signer": {"resource": "signer", "id": "id-placeholder", "full_name": "Example", "email": null, "whatsapp_phone_number": null, "government_id": null, "has_accepted_terms": true}, "field": {"resource": "field", "id": "id-placeholder", "name": "Example", "type": "text", "regex": null, "is_pre_defined": true, "is_active": true, "is_required": true, "is_standard": true, "is_read_only": true, "is_visible": true}, "display_settings": {"left": 1, "top": 1, "width": 1, "height": 1, "fontFamily": "Arial", "fontSize": 1, "backgroundColor": "#D5EBFF"}, "value": null, "completed": true}],
     *     "summary": {"signer_count": 1, "completed_count": 1, "signers": [{"resource": "signer", "id": "id-placeholder", "full_name": "Example", "email": null, "whatsapp_phone_number": null, "government_id": null, "has_accepted_terms": true}]},
     *     "signing_urls": [{"signer_id": "signer-id-placeholder", "url": "https://example.com/resource"}],
     *     "document_id": "document-placeholder",
     *     "created_at": "2026-01-01T00:00:00Z"
     *   }
     * ]
     * ```
     *
     * @param params Optional one-based page and records-per-page values.
     * @param accountId Workspace query override; otherwise the configured default is sent when available.
     * @return Assignment page and optional pagination metadata.
     * @throws ValidationException if an explicitly supplied [accountId] is blank.
     */
    suspend fun list(params: ListParams = ListParams(), accountId: String? = null): PaginatedResult<Assignment> {
        val account = (accountId ?: defaultAccountId)?.let { mapOf("accountId" to requireId(it, "Account ID")) }
        val query = params.toQueryMap().filterKeys { it in setOf("page", "per-page", "sort") } + account.orEmpty()
        return callList("Failed to list assignments", Assignment::class.java) {
            http.get("/assignments", query)
        }
    }

    /**
     * Creates an assignment (`POST /documents/{documentId}/assignments`). The response includes the
     * per-signer `signing_urls` and a `summary`.
     * Set `request.idempotencyKey` to send an optional `Idempotency-Key` header. Reuse it only for
     * the same document after an uncertain response. The server returns the existing assignment
     * without charging or inviting twice. OAuth needs documents:read to retrieve it by key.
     * Set `requireSignatureImage` to require a stored signature for virtual signing. Certificate
     * signers are exempt. Collect requires signature and initials images regardless of this flag.
     * Set `hideSigners` on a paid plan to keep signers from seeing each other in the document data,
     * messages and their certified copy. Add `hideSignerCount` to withhold how many there are. The
     * sender, approvers and copy receivers still see everyone. Certificate signers are not supported.
     * A field's `fieldName` and `fieldRequired` override its definition on this document only.
     *
     * Wire operation: `POST /v1/documents/{documentId}/assignments`
     *
     * Request body (`application/json`; optional fields may be omitted):
     * ```json
     * {
     *   "method": "collect",
     *   "allow_handoff": true,
     *   "hide_signers": false,
     *   "hide_signer_count": false,
     *   "approvers": [{"id": "reviewer", "verification_method": "Email"}],
     *   "signers": [
     *     {
     *       "id": "id-placeholder",
     *       "verification_method": "Email",
     *       "notification_methods": [
     *         "Email"
     *       ],
     *       "embedded": false,
     *       "sign_as": "Sign",
     *       "step": 1
     *     }
     *   ],
     *   "entries": [
     *     {
     *       "page_id": "example",
     *       "fields": [
     *         {
     *           "signer_id": "id-placeholder",
     *           "field_id": "example",
     *           "sign_as": "Sign",
     *           "field_name": "Job title",
     *           "field_required": false,
     *           "display_settings": {
     *             "left": 69,
     *             "top": 282,
     *             "width": 421,
     *             "height": 45.86,
     *             "fontFamily": "Arial",
     *             "fontSize": 22,
     *             "backgroundColor": "#D5EBFF"
     *           }
     *         }
     *       ]
     *     }
     *   ],
     *   "message": "example",
     *   "require_scroll_to_end": true,
     *   "require_signature_image": true,
     *   "reminder": "weekly",
     *   "expires_at": "2027-01-02T12:00:00Z",
     *   "copy_receiver_ids": [
     *     "copy-1"
     *   ],
     *   "max_total_credits": 1.5
     * }
     * ```
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * {
     *   "resource": "assignment",
     *   "id": "id-placeholder",
     *   "document_id": "document-id-placeholder",
     *   "created_at": "2026-06-03T03:54:16Z",
     *   "sender_email": "person@example.com",
     *   "method": "collect",
     *   "expires_at": null,
     *   "message": "example",
     *   "signers": [
     *     {
     *       "resource": "signer",
     *       "language": null,
     *       "id": "id-placeholder",
     *       "full_name": "Example Person",
     *       "email": "person@example.com",
     *       "whatsapp_phone_number": "+5548999990000",
     *       "government_id": "government-id-placeholder",
     *       "has_accepted_terms": false,
     *       "verification_method": "Email",
     *       "notification_methods": [
     *         "Email"
     *       ],
     *       "step": 1,
     *       "notified": true,
     *       "identity_verification_status": "InReview",
     *       "completed": true,
     *       "notification_history": [
     *         {
     *           "event": "signature_request",
     *           "status": "failed",
     *           "error_code": "MailboxFull",
     *           "error_message": "A caixa de entrada do destinatário está cheia. Peça ao signatário para liberar espaço ou use outro e-mail.",
     *           "sent_at": "2026-07-07T12:00:00Z",
     *           "failed_at": "2026-07-07T12:05:00Z"
     *         }
     *       ]
     *     }
     *   ],
     *   "hide_signers": false,
     *   "hide_signer_count": false,
     *   "copy_receivers": [
     *     {}
     *   ],
     *   "items": [
     *     {
     *       "id": "example",
     *       "page": {
     *         "id": "id-placeholder",
     *         "number": 1,
     *         "height": 2100,
     *         "width": 1275,
     *         "download_url": "https://example.com/resource"
     *       },
     *       "signer": {},
     *       "field": {},
     *       "display_settings": null,
     *       "value": null,
     *       "completed": true
     *     }
     *   ],
     *   "summary": {
     *     "signer_count": 1,
     *     "completed_count": 1,
     *     "signers": [
     *       {}
     *     ]
     *   },
     *   "signing_urls": [
     *     {
     *       "signer_id": "example",
     *       "url": "https://example.com/resource",
     *       "embedded": false
     *     }
     *   ]
     * }
     * ```
     * @param documentId Stable document identifier placed in the path.
     * @param request Assignment method, signers, optional field placements, and delivery settings.
     * @return Created assignment, including signer state, summary, items, and generated signing URLs.
     * @throws ValidationException for blank IDs, missing required signers/entries, a collect signer
     * without a field, unsupported methods or channels, invalid signing steps or field placement, or a digital-certificate
     * signer on a non-virtual assignment; that combination exposes
     * [com.assinafy.sdk.ValidationCode.DIGITAL_CERTIFICATE_REQUIRES_VIRTUAL_ASSIGNMENT].
     */
    suspend fun create(documentId: String, request: CreateAssignmentRequest): Assignment {
        val docId = requireId(documentId, "Document ID")
        val body = AssignmentValidation.normalise(request)
        logger.info("Creating assignment", mapOf("documentId" to docId, "signers" to request.signers.size))
        return call("Failed to create assignment", Assignment::class.java) {
            http.postIdempotent("/documents/${pathSegment(docId)}/assignments", toJson(body), request.idempotencyKey)
        }
    }

    /**
     * Estimates assignment cost with `POST /documents/{documentId}/assignments/estimate-cost`.
     *
     * Include signer IDs for approvals and dual capacities. The estimate preserves supplied IDs,
     * steps, capacities and embedding. It omits messages, deadlines, reminders and spending limits.
     * `blocking_reason` is one of `PendingPayment`, `InsufficientDocuments`, or
     * `InsufficientCredits`. A digital-certificate signer adds a `SignatureDigitalCertificate`
     * breakdown line worth 0.45 credits on top of its notification.
     *
     * Wire operation: `POST /v1/documents/{documentId}/assignments/estimate-cost`.
     *
     * Request body (`application/json`; optional members may be omitted):
     * ```json
     * {
     *   "method": "collect",
     *   "allow_handoff": true,
     *   "hide_signers": false,
     *   "hide_signer_count": false,
     *   "approvers": [{"id": "reviewer", "verification_method": "Email"}],
     *   "signers": [{"id": "signer-placeholder", "step": 1, "embedded": false, "verification_method": "Whatsapp", "notification_methods": ["Whatsapp"], "sign_as": "Sign"}],
     *   "entries": [{"page_id": "page-placeholder", "fields": [{"signer_id": "signer-placeholder", "field_id": "field-placeholder", "sign_as": "Sign", "field_name": "Job title", "field_required": false, "display_settings": {"left": 72, "top": 640, "width": 180, "height": 40, "fontSize": 12}}]}]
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
     * @param documentId Stable document identifier placed in the path.
     * @param request Proposed method, signer channels, and optional collect placements.
     * @return Credit/document estimate and resource-sufficiency result.
     * @throws ValidationException for blank IDs, missing required signers/entries, unsupported methods
     * or channels, invalid collect requirements, or a digital-certificate signer on a non-virtual
     * assignment; that combination exposes
     * [com.assinafy.sdk.ValidationCode.DIGITAL_CERTIFICATE_REQUIRES_VIRTUAL_ASSIGNMENT].
     */
    suspend fun estimateCost(documentId: String, request: CreateAssignmentRequest): CostEstimate {
        val docId = requireId(documentId, "Document ID")
        val body = AssignmentValidation.normalise(request, estimate = true)
        return call("Failed to estimate assignment cost", CostEstimate::class.java) {
            http.post(
                "/documents/${pathSegment(docId)}/assignments/estimate-cost",
                toJson(body),
            )
        }
    }

    /**
     * Sets a new expiration for an assignment, or removes it with `null` (the assignment then no
     * longer expires). Not allowed once the document is closed.
     *
     * Wire request: `PUT /documents/{documentId}/assignments/{assignmentId}/reset-expiration` with
     * `{"expires_at":"..."}`, or `{"expires_at":null}` to clear; `expires_at` is required and always
     * sent. The response `data` is the complete updated [Assignment].
     *
     * Wire operation: `PUT /v1/documents/{documentId}/assignments/{assignmentId}/reset-expiration`.
     *
     * Request body (`application/json`; `expires_at` required, nullable):
     * ```json
     * {
     *   "expires_at": "2026-12-31T23:59:59Z"
     * }
     * ```
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "resource": "assignment",
     *   "id": "id-placeholder",
     *   "sender_email": "person@example.com",
     *   "method": "virtual",
     *   "expires_at": null,
     *   "message": null,
     *   "signers": [{"resource": "signer", "id": "id-placeholder", "full_name": "Example", "email": null, "whatsapp_phone_number": null, "government_id": null, "has_accepted_terms": true, "verification_method": null, "identity_verification_status": null, "notification_methods": ["Email"], "step": 1, "notified": true, "completed": true, "notification_history": [{"event": "signature_request", "status": "sent", "error_code": null, "error_message": null, "sent_at": null, "failed_at": null}]}],
     *   "copy_receivers": [{"resource": "signer", "id": "id-placeholder", "full_name": "Example", "email": null, "whatsapp_phone_number": null, "government_id": null, "has_accepted_terms": true}],
     *   "items": [{"id": "id-placeholder", "page": {"id": "id-placeholder", "number": 1, "height": 1, "width": 1, "download_url": "https://example.com/resource"}, "signer": {"resource": "signer", "id": "id-placeholder", "full_name": "Example", "email": null, "whatsapp_phone_number": null, "government_id": null, "has_accepted_terms": true}, "field": {"resource": "field", "id": "id-placeholder", "name": "Example", "type": "text", "regex": null, "is_pre_defined": true, "is_active": true, "is_required": true, "is_standard": true, "is_read_only": true, "is_visible": true}, "display_settings": {"left": 1, "top": 1, "width": 1, "height": 1, "fontFamily": "Arial", "fontSize": 1, "backgroundColor": "#D5EBFF"}, "value": null, "completed": true}],
     *   "summary": {"signer_count": 1, "completed_count": 1, "signers": [{"resource": "signer", "id": "id-placeholder", "full_name": "Example", "email": null, "whatsapp_phone_number": null, "government_id": null, "has_accepted_terms": true}]},
     *   "signing_urls": [{"signer_id": "signer-id-placeholder", "url": "https://example.com/resource"}],
     *   "document_id": "document-placeholder",
     *   "created_at": "2026-01-01T00:00:00Z"
     * }
     * ```
     *
     * @param documentId Stable document identifier.
     * @param assignmentId Stable assignment identifier.
     * @param expiresAt Replacement ISO-8601 expiration at least one hour ahead, or `null` to remove
     * the expiration (sent as `{"expires_at":null}`; the key is always present).
     * @return Complete updated assignment.
     * @throws ValidationException if either identifier is blank, or [expiresAt] is blank.
     */
    suspend fun resetExpiration(documentId: String, assignmentId: String, expiresAt: String?): Assignment {
        val docId = requireId(documentId, "Document ID")
        val asgId = requireId(assignmentId, "Assignment ID")
        return call("Failed to update assignment expiration", Assignment::class.java) {
            http.put(
                "/documents/${pathSegment(docId)}/assignments/${pathSegment(asgId)}/reset-expiration",
                toJsonAllowNulls(mapOf("expires_at" to expiresAt?.let { requireId(it, "Expiration date") })),
            )
        }
    }

    /**
     * Declines an assignment through the public signer route.
     *
     * Sends `PUT /documents/{documentId}/assignments/{assignmentId}/reject`, the access code only as
     * `signer-access-code` in the query, and `{"decline_reason":"..."}` as the complete JSON body.
     * A successful empty-data envelope is returned as [Unit].
     *
     * Wire operation: `PUT /v1/documents/{documentId}/assignments/{assignmentId}/reject`.
     *
     * Request body (`application/json`; optional members may be omitted):
     * ```json
     * {
     *   "decline_reason": "example"
     * }
     * ```
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * []
     * ```
     *
     * @param documentId Stable document identifier.
     * @param assignmentId Stable assignment identifier.
     * @param signerAccessCode One-time signer code sent only in the query.
     * @param reason Required free-text decline reason.
     * @throws ValidationException if any identifier or [reason] is blank.
     */
    @Deprecated("Use AssinafyClient.signerDocuments.decline")
    suspend fun decline(documentId: String, assignmentId: String, signerAccessCode: String, reason: String) =
        SignerDocumentResource(publicHttp).decline(documentId, assignmentId, signerAccessCode, reason)

    /**
     * Lists WhatsApp messages dispatched for an assignment.
     *
     * Wire request: `GET /documents/{documentId}/assignments/{assignmentId}/whatsapp-notifications`
     * with no query or body. Response `data` is an array containing render text, destination,
     * signer, send time, and buttons for each [WhatsappNotification].
     *
     * Wire operation: `GET /v1/documents/{documentId}/assignments/{assignmentId}/whatsapp-notifications`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * [
     *   {
     *     "sent_at": "2026-10-28T12:00:00Z",
     *     "header": "example",
     *     "body": "example",
     *     "buttons": [{"text": "example"}],
     *     "phone_number": "+15555550100",
     *     "signer_id": "signer-id-placeholder"
     *   }
     * ]
     * ```
     *
     * @param documentId Stable document identifier.
     * @param assignmentId Stable assignment identifier.
     * @return Rendered WhatsApp notification history.
     * @throws ValidationException if either identifier is blank.
     */
    suspend fun listWhatsappNotifications(documentId: String, assignmentId: String): List<WhatsappNotification> {
        val docId = requireId(documentId, "Document ID")
        val asgId = requireId(assignmentId, "Assignment ID")
        val result = callList("Failed to list WhatsApp notifications", WhatsappNotification::class.java) {
            http.get("/documents/${pathSegment(docId)}/assignments/${pathSegment(asgId)}/whatsapp-notifications")
        }
        return result.data
    }

    /**
     * Resends one signer's signature notification.
     *
     * Sends a `PUT` to
     * `/documents/{documentId}/assignments/{assignmentId}/signers/{signerId}/resend`. The current
     * OpenAPI request has no body; [channel] opts into the deployed compatibility body
     * `{"channel":"email"}` or `{"channel":"whatsapp"}`. Response `data` is
     * [ResendEmailResponse]: delivery acceptance plus document and signer IDs.
     *
     * Wire operation: `PUT /v1/documents/{documentId}/assignments/{assignmentId}/signers/{signerId}/resend`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "is_sent": true,
     *   "document_id": "document-id-placeholder",
     *   "signer_id": "signer-id-placeholder"
     * }
     * ```
     *
     * @param documentId Stable document identifier.
     * @param assignmentId Stable assignment identifier.
     * @param signerId Stable signer identifier.
     * @param channel Optional deployed-service notification channel; omit for the OpenAPI request.
     * @return Resend acceptance and related IDs.
     * @throws ValidationException if any identifier is blank.
     */
    suspend fun resendNotification(
        documentId: String,
        assignmentId: String,
        signerId: String,
        channel: String? = null,
    ): ResendEmailResponse {
        val docId = requireId(documentId, "Document ID")
        val asgId = requireId(assignmentId, "Assignment ID")
        val sid = requireId(signerId, "Signer ID")
        val normalizedChannel = channel?.trim()?.lowercase()
        if (normalizedChannel != null && normalizedChannel !in RESEND_CHANNELS) {
            throw ValidationException("Resend channel must be email or whatsapp")
        }
        return call("Failed to resend signer notification", ResendEmailResponse::class.java) {
            http.put(
                "/documents/${pathSegment(docId)}/assignments/${pathSegment(asgId)}/signers/${pathSegment(sid)}/resend",
                normalizedChannel?.let { toJson(mapOf("channel" to it)) },
            )
        }
    }

    /**
     * Estimates the cost of resending one signer notification.
     *
     * Sends an empty-body `POST` to
     * `/documents/{documentId}/assignments/{assignmentId}/signers/{signerId}/estimate-resend-cost`.
     * Response `data` is the complete [CostEstimate] payload.
     *
     * Wire operation: `POST /v1/documents/{documentId}/assignments/{assignmentId}/signers/{signerId}/estimate-resend-cost`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "total": 0.45,
     *   "breakdown": [{"code": "NotificationWhatsappResend", "name": "WhatsApp notification resend", "cost": 0.45}],
     *   "credit_balance": 10,
     *   "has_sufficient_credits": true
     * }
     * ```
     *
     * @param documentId Stable document identifier.
     * @param assignmentId Stable assignment identifier.
     * @param signerId Stable signer identifier.
     * @return Credit cost, balances, sufficiency, and any itemized breakdown.
     * @throws ValidationException if any identifier is blank.
     */
    suspend fun estimateResendCost(documentId: String, assignmentId: String, signerId: String): CostEstimate {
        val docId = requireId(documentId, "Document ID")
        val asgId = requireId(assignmentId, "Assignment ID")
        val sid = requireId(signerId, "Signer ID")
        return call("Failed to estimate resend cost", CostEstimate::class.java) {
            http.post(
                "/documents/${pathSegment(docId)}/assignments/${pathSegment(asgId)}/signers/${pathSegment(sid)}/estimate-resend-cost",
            )
        }
    }

    /**
     * Reads an account-facing identity review without fetching evidence images.
     *
     * InReview permits signing to continue, but certification waits for the account decision.
     * Evidence is a summary; images are fetched separately and are available only while the review is open.
     *
     * Wire operation: `GET /v1/documents/{documentId}/assignments/{assignmentId}/signers/{signerId}/identity-verification`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`):
     * ```json
     * {
     *   "id": "verification-placeholder",
     *   "status": "InReview",
     *   "verification_method": "IdDocumentFaceMatchBasic",
     *   "reason_codes": [
     *     {
     *       "code": "NAME_MISMATCH",
     *       "description": "Registered and captured names differ"
     *     }
     *   ],
     *   "evidence_available": true,
     *   "expected": {
     *     "name": "Example Signer",
     *     "cpf": "00000000000"
     *   },
     *   "document": {
     *     "type": "CNH",
     *     "name": "Example Signer",
     *     "cpf": "00000000000"
     *   },
     *   "matches": {
     *     "cpf": true,
     *     "name": 0.52,
     *     "birth_date": null
     *   },
     *   "checks": [
     *     {
     *       "name": "name",
     *       "result": "review",
     *       "score": 0.52,
     *       "reasons": [
     *         "NAME_MISMATCH"
     *       ]
     *     }
     *   ],
     *   "images": [
     *     "document_front",
     *     "document_back",
     *     "face"
     *   ],
     *   "ruleset_version": "example",
     *   "evidence_sha256": "digest-placeholder",
     *   "reviewed_by": {
     *     "id": "reviewer-placeholder",
     *     "name": "Example Reviewer"
     *   },
     *   "reviewed_at": null,
     *   "review_note": null,
     *   "completed_at": null
     * }
     * ```
     *
     * @param documentId Document identifier.
     * @param assignmentId Assignment identifier.
     * @param signerId Signer identifier within the assignment.
     */
    suspend fun getIdentityVerification(documentId: String, assignmentId: String, signerId: String): SignerIdentityReview {
        val path = identityVerificationPath(documentId, assignmentId, signerId)
        return call("Failed to fetch signer identity review", SignerIdentityReview::class.java) { http.get(path) }
    }

    /**
     * Downloads a reviewer evidence image or digital-document PDF.
     *
     * The API sends Cache-Control: no-store. Do not cache the sensitive evidence.
     * Images return 404 after a review decision; the SDK propagates [com.assinafy.sdk.exceptions.ApiException].
     *
     * Wire operation: `GET /v1/documents/{documentId}/assignments/{assignmentId}/signers/{signerId}/identity-verification/images/{name}`.
     *
     * Request body: none.
     *
     * Response 200 payload: raw `image/jpeg`, `image/png`, or `application/pdf` bytes; no JSON envelope.
     *
     * @param documentId Document identifier.
     * @param assignmentId Assignment identifier.
     * @param signerId Signer identifier within the assignment.
     * @param name One of [IdentityReviewImage], as listed in the open review.
     */
    suspend fun downloadIdentityVerificationImage(documentId: String, assignmentId: String, signerId: String, name: String): ByteArray {
        val path = identityVerificationPath(documentId, assignmentId, signerId)
        if (name !in IdentityReviewImage.ALL) throw ValidationException("Unsupported identity evidence image")
        return callBinary("Failed to download identity review image") { http.getBinary("$path/images/${pathSegment(name)}") }
    }

    /**
     * Approves or rejects an open account identity review.
     *
     * Approval permits certification after every signature and review completes. Rejection cancels
     * the document and sends the cancellation notice to signers and copy receivers.
     * The document must still be pending_signature or pending_identity_review.
     *
     * Wire operation: `POST /v1/documents/{documentId}/assignments/{assignmentId}/signers/{signerId}/identity-verification/review`.
     *
     * Request body: (`application/json`):
     * ```json
     * {
     *   "decision": "Approved",
     *   "note": "Identity checked by the account reviewer"
     * }
     * ```
     *
     * Response 200 `data` payload (inside `{status,message,data}`):
     * ```json
     * {
     *   "id": "verification-placeholder",
     *   "status": "Approved",
     *   "verification_method": "IdDocumentFaceMatchBasic",
     *   "reason_codes": [
     *     {
     *       "code": "NAME_MISMATCH",
     *       "description": "Registered and captured names differ"
     *     }
     *   ],
     *   "evidence_available": true,
     *   "expected": {
     *     "name": "Example Signer",
     *     "cpf": "00000000000"
     *   },
     *   "document": {
     *     "type": "CNH",
     *     "name": "Example Signer",
     *     "cpf": "00000000000"
     *   },
     *   "matches": {
     *     "cpf": true,
     *     "name": 0.52,
     *     "birth_date": null
     *   },
     *   "checks": [
     *     {
     *       "name": "name",
     *       "result": "review",
     *       "score": 0.52,
     *       "reasons": [
     *         "NAME_MISMATCH"
     *       ]
     *     }
     *   ],
     *   "images": [],
     *   "ruleset_version": "example",
     *   "evidence_sha256": "digest-placeholder",
     *   "reviewed_by": {
     *     "id": "reviewer-placeholder",
     *     "name": "Example Reviewer"
     *   },
     *   "reviewed_at": "2026-10-16T12:00:00Z",
     *   "review_note": "Identity checked by the account reviewer",
     *   "completed_at": "2026-10-16T12:00:00Z"
     * }
     * ```
     *
     * @param documentId Document identifier.
     * @param assignmentId Assignment identifier.
     * @param signerId Signer identifier within the assignment.
     * @param decision [IdentityReviewDecision.APPROVED] or [IdentityReviewDecision.REJECTED].
     * @param note Optional internal note, at most 2000 Unicode characters; never shown to the signer.
     */
    suspend fun reviewIdentityVerification(
        documentId: String,
        assignmentId: String,
        signerId: String,
        decision: String,
        note: String? = null,
    ): SignerIdentityReview {
        val path = identityVerificationPath(documentId, assignmentId, signerId)
        if (decision !in setOf(IdentityReviewDecision.APPROVED, IdentityReviewDecision.REJECTED)) {
            throw ValidationException("Identity review decision must be Approved or Rejected")
        }
        if (note != null && note.codePointCount(0, note.length) > 2000) {
            throw ValidationException("Identity review note must not exceed 2000 characters")
        }
        return call("Failed to decide signer identity review", SignerIdentityReview::class.java) {
            http.post("$path/review", toJson(mapOf("decision" to decision, "note" to note)))
        }
    }

    private fun identityVerificationPath(documentId: String, assignmentId: String, signerId: String): String =
        "/documents/${pathSegment(requireId(documentId, "Document ID"))}/assignments/" +
            "${pathSegment(requireId(assignmentId, "Assignment ID"))}/signers/" +
            "${pathSegment(requireId(signerId, "Signer ID"))}/identity-verification"

    /** Assignment-method and channel validation constants. */
    companion object {
        private val RESEND_CHANNELS = setOf("email", "whatsapp")
    }

    /**
     * Preview the pending documents, channels and credits before replacing a signer as the sender.
     * Requires a paid plan and workspace API key or login token. Preserve the document order.
     *
     * Wire operation: `GET /v1/documents/{documentId}/signers/{signerId}/replacement`.
     *
     * Request body: none.
     *
     * Response 200 `data`
     * ```json
     * {"documents":[{"id":"doc-1","name":"Agreement"}],"channels":["Email"],"credits":0}
     * ```
     */
    suspend fun previewReplacement(documentId: String, signerId: String): ReplacementPreview =
        call("Failed to preview signer replacement", ReplacementPreview::class.java) {
            http.get(replacementPath(documentId, signerId))
        }

    /**
     * Replace a pending signer with an existing workspace contact. Completed signatures and field
     * placements remain. On 409, preview again and ask the sender to confirm the new scope.
     *
     * Wire operation: `POST /v1/documents/{documentId}/signers/{signerId}/replacement`.
     *
     * Request body
     * ```json
     * {"document_ids":["doc-1"],"signer_id":"new-contact","reason":"Changed representative","max_total_credits":0}
     * ```
     *
     * Response 200 `data`
     * ```json
     * []
     * ```
     */
    suspend fun replaceSigner(documentId: String, signerId: String, request: ReplaceSignerRequest) {
        val path = replacementPath(documentId, signerId)
        val recipient = requireId(request.signerId, "Replacement signer ID")
        if (recipient.equals(signerId.trim(), ignoreCase = true)) throw ValidationException("Choose a different signer")
        ApiValidator.requireCreditCeiling(request.maxTotalCredits)
        val body = request.copy(
            documentIds = ApiValidator.distinctIds(request.documentIds, "Document ID"),
            signerId = recipient,
            reason = ApiValidator.requireTransferReason(request.reason),
        )
        callVoid("Failed to replace signer") { http.post(path, toJson(body)) }
    }

    private fun replacementPath(documentId: String, signerId: String): String =
        "/documents/${pathSegment(requireId(documentId, "Document ID"))}/signers/${pathSegment(requireId(signerId, "Signer ID"))}/replacement"

    /**
     * Reads sender-declared capacities. Requires documents:read. Unassigned documents return an empty list; capacities appear only here and on the certificate page.
     *
     * Wire operation: `GET /v1/documents/{documentId}/signer-capacities`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload:
     * ```json
     * [
     *   {
     *     "signer_id": "example",
     *     "sign_as": "Sign"
     *   }
     * ]
     * ```
     */
    suspend fun getSignerCapacities(documentId: String): List<AssignmentSignerCapacity> {
        val id = pathSegment(requireId(documentId, "Document ID"))
        return callList("Failed to read signer capacities", AssignmentSignerCapacity::class.java) {
            http.get("/documents/$id/signer-capacities")
        }
            .data
    }

    /**
     * Reads delivery attempts with delivered_at and opened_at for each signer. Requires documents:read. Open times are hints, not proof of reading, and may be null. Unassigned documents return an empty list.
     *
     * Wire operation: `GET /v1/documents/{documentId}/notification-history`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload:
     * ```json
     * [
     *   {
     *     "signer_id": "example",
     *     "notification_history": [
     *       {
     *         "event": "signature_request",
     *         "status": "sent",
     *         "error_code": null,
     *         "error_message": null,
     *         "sent_at": "2027-01-01T12:00:00Z",
     *         "failed_at": null,
     *         "delivered_at": "2027-01-01T12:00:00Z",
     *         "opened_at": "2027-01-01T12:00:00Z"
     *       }
     *     ]
     *   }
     * ]
     * ```
     */
    suspend fun getNotificationHistory(documentId: String): List<SignerNotificationHistory> {
        val id = pathSegment(requireId(documentId, "Document ID"))
        return callList("Failed to read notification history", SignerNotificationHistory::class.java) {
            http.get("/documents/$id/notification-history")
        }.data
    }

    /**
     * Schedules an assignment under an active paid plan or contract without sending or charging now. sendAt is Unix seconds, one hour to 90 days ahead. The server checks expiration is at least two hours later. Requires documents:write. Leave idempotencyKey null. Only one pending send may include a document; the job checks every five minutes. Creation is not retried. A later failure records its reason and notifies the scheduling member (or active owners if the member left).
     *
     * Wire operation: `POST /v1/documents/{documentId}/scheduled-sends`.
     *
     * Request body (`application/json`; optional fields may be omitted):
     * ```json
     * {
     *   "method": "collect",
     *   "allow_handoff": true,
     *   "hide_signers": false,
     *   "hide_signer_count": false,
     *   "approvers": [{"id": "reviewer", "verification_method": "Email"}],
     *   "signers": [
     *     {
     *       "id": "example",
     *       "verification_method": "Email",
     *       "notification_methods": [
     *         "Email"
     *       ],
     *       "embedded": false,
     *       "step": 1,
     *       "sign_as": "Sign"
     *     }
     *   ],
     *   "entries": [
     *     {
     *       "page_id": "example",
     *       "fields": [
     *         {
     *           "signer_id": "example",
     *           "field_id": "example",
     *           "sign_as": "Sign",
     *           "field_name": "Job title",
     *           "field_required": false,
     *           "display_settings": {
     *             "left": 0,
     *             "top": 0,
     *             "width": 1,
     *             "height": 1,
     *             "fontFamily": "Arial",
     *             "fontSize": 1,
     *             "backgroundColor": "#D5EBFF"
     *           }
     *         }
     *       ]
     *     }
     *   ],
     *   "message": "example",
     *   "require_scroll_to_end": true,
     *   "require_signature_image": true,
     *   "reminder": "weekly",
     *   "expires_at": "2027-01-02T12:00:00Z",
     *   "copy_receiver_ids": [
     *     "copy-1"
     *   ],
     *   "max_total_credits": 1,
     *   "send_at": 1798804800
     * }
     * ```
     *
     * Response 200 `data` payload:
     * ```json
     * {
     *   "resource": "scheduled_send",
     *   "id": "example",
     *   "type": "assignment",
     *   "document_ids": [
     *     "example"
     *   ],
     *   "status": "pending",
     *   "send_at": "2027-01-01T12:00:00Z",
     *   "next_attempt_at": null,
     *   "assignment_id": null,
     *   "envelope_id": null,
     *   "failure_reason": null,
     *   "created_at": "2027-01-01T10:00:00Z",
     *   "processed_at": null
     * }
     * ```
     */
    suspend fun schedule(
        documentId: String,
        request: CreateAssignmentRequest,
        sendAt: Long,
    ): ScheduledSend {
        val id = pathSegment(requireId(documentId, "Document ID"))
        ApiValidator.requireSendAt(sendAt)
        if (request.idempotencyKey != null) throw ValidationException("Scheduled assignments do not support idempotency keys")
        ApiValidator.requireAtLeastOne(request.signers, "signer")
        val body = AssignmentValidation.normalise(request) + mapOf("send_at" to sendAt)
        return call(
            "Failed to schedule assignment",
            ScheduledSend::class.java,
        ) { http.post("/documents/$id/scheduled-sends", toJson(body)) }
    }

    /**
     * Schedules an envelope under an active paid plan or contract without creating it or charging now. sendAt is Unix seconds, one hour to 90 days ahead; document expirations must be at least two hours later. Requires documents:write and the Envelopes feature. Each call creates a separate send: idempotencyKey is unsupported and must be null. The job checks every five minutes; failures retain the reason and notify the scheduling member or active owners.
     *
     * Wire operation: `POST /v1/accounts/{accountId}/scheduled-sends`.
     *
     * Request body (`application/json`; optional fields may be omitted):
     * ```json
     * {
     *   "name": "example",
     *   "message": "example",
     *   "reminder": "weekly",
     *   "allow_handoff": true,
     *   "hide_signers": false,
     *   "hide_signer_count": false,
     *   "require_signature_image": true,
     *   "max_total_credits": 0,
     *   "signers": [
     *     {
     *       "id": "example",
     *       "verification_method": "Email",
     *       "notification_methods": [
     *         "Email"
     *       ],
     *       "sign_as": "Witness",
     *       "embedded": false
     *     }
     *   ],
     *   "documents": [
     *     {
     *       "id": "example",
     *       "method": "collect",
     *       "entries": [
     *         {
     *           "page_id": "example",
     *           "fields": [
     *             {
     *               "signer_id": "example",
     *               "field_id": "example",
     *               "field_name": "Job title",
     *               "field_required": false,
     *               "display_settings": {
     *                 "left": 0,
     *                 "top": 0,
     *                 "width": 1,
     *                 "height": 1,
     *                 "fontFamily": "Arial",
     *                 "fontSize": 1,
     *                 "backgroundColor": "#D5EBFF"
     *               }
     *             }
     *           ]
     *         }
     *       ],
     *       "signer_ids": [
     *         "example"
     *       ],
     *       "expires_at": "2027-01-02T12:00:00Z",
     *       "copy_receiver_ids": [
     *         "copy-1"
     *       ]
     *     }
     *   ],
     *   "send_at": 1798804800
     * }
     * ```
     *
     * Response 200 `data` payload:
     * ```json
     * {
     *   "resource": "scheduled_send",
     *   "id": "example",
     *   "type": "envelope",
     *   "document_ids": [
     *     "example"
     *   ],
     *   "status": "pending",
     *   "send_at": "2027-01-01T12:00:00Z",
     *   "next_attempt_at": null,
     *   "assignment_id": null,
     *   "envelope_id": null,
     *   "failure_reason": null,
     *   "created_at": "2027-01-01T10:00:00Z",
     *   "processed_at": null
     * }
     * ```
     */
    suspend fun scheduleEnvelope(
        request: CreateEnvelopeRequest,
        sendAt: Long,
        accountId: String? = null,
    ): ScheduledSend {
        val account = pathSegment(accountId(accountId))
        ApiValidator.requireSendAt(sendAt)
        if (request.idempotencyKey != null) throw ValidationException("Scheduled envelopes do not support idempotency keys")
        val body = EnvelopeValidation.normalise(request) + mapOf("send_at" to sendAt)
        return call(
            "Failed to schedule envelope",
            ScheduledSend::class.java,
        ) { http.post("/accounts/$account/scheduled-sends", toJson(body)) }
    }

    /**
     * Lists assignment and envelope sends newest first, in every state. Requires documents:write, including for this read. Pagination uses page and per-page, with X-Pagination headers; documentId optionally filters the list.
     *
     * Wire operation: `GET /v1/accounts/{accountId}/scheduled-sends`.
     *
     * Query parameters: `page`, `per-page`, and `document_id`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload:
     * ```json
     * [
     *   {
     *     "resource": "scheduled_send",
     *     "id": "example",
     *     "type": "assignment",
     *     "document_ids": [
     *       "example"
     *     ],
     *     "status": "pending",
     *     "send_at": "2027-01-01T12:00:00Z",
     *     "next_attempt_at": null,
     *     "assignment_id": null,
     *     "envelope_id": null,
     *     "failure_reason": null,
     *     "created_at": "2027-01-01T10:00:00Z",
     *     "processed_at": null
     *   }
     * ]
     * ```
     */
    suspend fun listScheduledSends(
        params: ListParams = ListParams(),
        documentId: String? = null,
        accountId: String? = null,
    ): PaginatedResult<ScheduledSend> {
        val account = pathSegment(accountId(accountId))
        val query =
            mapOf(
                "page" to params.page,
                "per-page" to params.perPage,
                "document_id" to documentId?.let { requireId(it, "Document ID") },
            ).filterValues { it != null }
        return callList(
            "Failed to list scheduled sends",
            ScheduledSend::class.java,
        ) { http.get("/accounts/$account/scheduled-sends", query) }
    }

    /**
     * Cancels a pending send without sending or charging. Requires documents:write; any non-pending state returns 409.
     *
     * Wire operation: `PUT /v1/accounts/{accountId}/scheduled-sends/{scheduledSendId}/cancel`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload:
     * ```json
     * {
     *   "resource": "scheduled_send",
     *   "id": "example",
     *   "type": "assignment",
     *   "document_ids": [
     *     "example"
     *   ],
     *   "status": "cancelled",
     *   "send_at": "2027-01-01T12:00:00Z",
     *   "next_attempt_at": null,
     *   "assignment_id": null,
     *   "envelope_id": null,
     *   "failure_reason": null,
     *   "created_at": "2027-01-01T10:00:00Z",
     *   "processed_at": "2027-01-01T10:30:00Z"
     * }
     * ```
     */
    suspend fun cancelScheduledSend(
        scheduledSendId: String,
        accountId: String? = null,
    ): ScheduledSend {
        val account = pathSegment(accountId(accountId))
        val id = pathSegment(requireId(scheduledSendId, "Scheduled send ID"))
        return call(
            "Failed to cancel scheduled send",
            ScheduledSend::class.java,
        ) { http.put("/accounts/$account/scheduled-sends/$id/cancel") }
    }

    /**
     * Sends a pending request immediately as the scheduling member, with current permissions, checks and prices. Requires documents:write. A refusal leaves it pending for its scheduled time; cancel explicitly to stop that later attempt. Non-pending states return 409. Never automatically retry this mutation.
     *
     * Wire operation: `PUT /v1/accounts/{accountId}/scheduled-sends/{scheduledSendId}/send`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload:
     * ```json
     * {
     *   "resource": "scheduled_send",
     *   "id": "example",
     *   "type": "assignment",
     *   "document_ids": [
     *     "example"
     *   ],
     *   "status": "sent",
     *   "send_at": "2027-01-01T12:00:00Z",
     *   "next_attempt_at": null,
     *   "assignment_id": "assignment-placeholder",
     *   "envelope_id": null,
     *   "failure_reason": null,
     *   "created_at": "2027-01-01T10:00:00Z",
     *   "processed_at": "2027-01-01T10:30:00Z"
     * }
     * ```
     */
    suspend fun sendScheduledNow(
        scheduledSendId: String,
        accountId: String? = null,
    ): ScheduledSend {
        val account = pathSegment(accountId(accountId))
        val id = pathSegment(requireId(scheduledSendId, "Scheduled send ID"))
        return call("Failed to send scheduled send", ScheduledSend::class.java) { http.put("/accounts/$account/scheduled-sends/$id/send") }
    }
}

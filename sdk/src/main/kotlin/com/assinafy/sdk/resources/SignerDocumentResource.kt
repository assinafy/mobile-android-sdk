package com.assinafy.sdk.resources

import com.assinafy.sdk.DocumentArtifact
import com.assinafy.sdk.DocumentExpansion
import com.assinafy.sdk.SignatureType
import com.assinafy.sdk.exceptions.AssinafyException
import com.assinafy.sdk.exceptions.ValidationException
import com.assinafy.sdk.http.ApiHttpClient
import com.assinafy.sdk.models.AccountTheme
import com.assinafy.sdk.models.CertifiedCopy
import com.assinafy.sdk.models.DocumentDetails
import com.assinafy.sdk.models.IdentityVerificationSession
import com.assinafy.sdk.models.PaginatedResult
import com.assinafy.sdk.models.Signer
import com.assinafy.sdk.models.SignerIdentityVerification
import com.assinafy.sdk.models.SignerSelf
import com.assinafy.sdk.models.SigningWorkflow
import com.assinafy.sdk.request.ConfirmSignerDataRequest
import com.assinafy.sdk.request.HandoffRequest
import com.assinafy.sdk.request.ListParams
import com.assinafy.sdk.request.SignAssignmentItemRequest
import com.assinafy.sdk.request.VerifySignerEmailRequest
import com.assinafy.sdk.util.ApiValidator
import com.assinafy.sdk.util.ResponseHandler
import com.assinafy.sdk.util.requireValidEmail
import com.google.gson.JsonElement

/**
 * Signer-facing document and signing operations from the Assinafy v1 API.
 *
 * The supplied [http] client must be auth-free: these endpoints authenticate with the
 * `signer-access-code` query parameter. This separation prevents a workspace API key or bearer
 * token from being sent to public signing links or artifact URLs.
 *
 * @param http Auth-free transport configured with an Assinafy v1 base URL.
 */
class SignerDocumentResource internal constructor(
    http: ApiHttpClient,
) : BaseResource(http) {

    /**
     * Stores the signing page and message language for this signer in the workspace, including future requests.
     * Use `?signer-access-code=code-placeholder` before or after verification. Regional variants normalize to `pt-BR` or `en`.
     *
     * Wire operation: `PUT /v1/signers/language`.
     *
     * Request body
     *
     * ```json
     * {
     *   "language": "en"
     * }
     * ```
     *
     * Response 200 `data`
     *
     * ```json
     * {
     *   "language": "en"
     * }
     * ```
     */
    suspend fun setLanguage(signerAccessCode: String, language: String): String {
        val value = ApiValidator.messageLanguage(language)
        val result = callMap("Failed to save signer language") {
            http.put(withSignerCode("/signers/language", signerAccessCode), toJson(mapOf("language" to value)))
        }
        return result["language"] as? String ?: throw AssinafyException("Missing saved signer language")
    }

    /**
     * Fetches the signer identified by an access code.
     *
     * Wire request: `GET /signers/self?signer-access-code={code}`, with no body or credential
     * header. The typed [SignerSelf] response represents:
     * Signature-state flags remain nullable because a response can omit them.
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
     * @param signerAccessCode One-time code from the signer's signing link.
     * @return The signer's identity and stored-signature state.
     */
    suspend fun self(signerAccessCode: String): SignerSelf =
        call("Failed to fetch signer profile", SignerSelf::class.java) {
            http.get(withSignerCode("/signers/self", signerAccessCode))
        }

    /**
     * Read the verified participant's role and optional transfer scope.
     * A null handoff disables transfer.
     *
     * Wire operation: `GET /v1/signers/workflow?signer-access-code=code-placeholder`.
     *
     * Request body: none.
     *
     * Response 200 `data`
     * ```json
     * {"role":"signer","handoff":{"documents":[{"id":"doc-1","name":"Agreement"}],"channels":["Email"],"credits":0}}
     * ```
     */
    suspend fun getWorkflow(signerAccessCode: String): SigningWorkflow =
        call("Failed to read signing workflow", SigningWorkflow::class.java) {
            http.get(withSignerCode("/signers/workflow", signerAccessCode))
        }

    /**
     * Transfer all pending documents once to a new recipient, preserving the channels and document
     * order from [getWorkflow]. For Whatsapp, supply `whatsapp_phone_number` in place of `email`.
     * Old pending links expire. On 409, refresh the workflow and confirm the new scope.
     *
     * Wire operation: `POST /v1/signers/handoff?signer-access-code=code-placeholder`.
     *
     * Request body
     * ```json
     * {"document_ids":["doc-1"],"full_name":"Example Recipient","reason":"New representative","email":"recipient@example.com"}
     * ```
     *
     * Response 200 `data`
     * ```json
     * []
     * ```
     */
    suspend fun handoff(signerAccessCode: String, request: HandoffRequest) {
        val path = withSignerCode("/signers/handoff", signerAccessCode)
        if (request.email == null && request.whatsappPhoneNumber == null) throw ValidationException("A recipient channel is required")
        val body = request.copy(
            documentIds = ApiValidator.distinctIds(request.documentIds, "Document ID"),
            fullName = requireId(request.fullName, "Recipient name"),
            reason = ApiValidator.requireTransferReason(request.reason),
            email = request.email?.let { requireValidEmail(it) },
            whatsappPhoneNumber = request.whatsappPhoneNumber?.let { requireId(it, "WhatsApp phone number") },
        )
        callVoid("Failed to transfer signing request") { http.post(path, toJson(body)) }
    }

    /**
     * Record an explicit approval without signing. Only verified approvers may approve.
     * Send the optional [scrolledToEnd] flag only after observing the end of the document.
     * Use [decline] to reject. A 409 means the review is no longer pending.
     *
     * Wire operation: `POST /v1/signers/approve?signer-access-code=code-placeholder`.
     *
     * Request body
     * ```json
     * {"scrolled_to_end":true}
     * ```
     *
     * Response 200 `data`
     * ```json
     * []
     * ```
     */
    suspend fun approve(signerAccessCode: String, scrolledToEnd: Boolean? = null) {
        val path = withSignerCode("/signers/approve", signerAccessCode)
        val body = scrolledToEnd?.let { toJson(mapOf("scrolled_to_end" to it)) }
        callVoid("Failed to approve document") { http.post(path, body) }
    }

    /**
     * Fetches the current document for a known signer.
     *
     * Wire request: `GET /signers/{signerId}/document?signer-access-code={code}`, with both path
     * and query values URL-encoded. The [DocumentDetails] response has the full document shape:
     *
     * Wire operation: `GET /v1/signers/{signerId}/document`.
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
     *   "updated_at": "2026-06-03T03:54:16Z",
     *   "current_signer": {
     *     "resource": "signer",
     *     "language": null,
     *     "id": "id-placeholder",
     *     "full_name": "Example Person",
     *     "email": "person@example.com",
     *     "whatsapp_phone_number": "+5548999990000",
     *     "government_id": "government-id-placeholder",
     *     "has_accepted_terms": false,
     *     "verification_method": "Email",
     *     "notification_methods": [
     *       "Email"
     *     ],
     *     "completed": false,
     *     "allow_handoff": true
     *   },
     *   "is_signer_access_closed": false,
     *   "certified_copy": {
     *     "available": false,
     *     "notification_method": "Email",
     *     "resends_left": null
     *   }
     * }
     * ```
     * @param signerId Signer ID placed in the URL path.
     * @param signerAccessCode One-time code sent only as `signer-access-code` in the query.
     * @return The current document, including any assignment and signer-visible items.
     */
    suspend fun getCurrent(
        signerId: String,
        signerAccessCode: String,
    ): DocumentDetails = getCurrent(signerId, signerAccessCode, false)

    /**
     * Get signer's document. Set expandEnvelope to request envelope identity.
     *
     * Wire operation: `GET /v1/signers/{signerId}/document`.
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
     *   "updated_at": "2026-06-03T03:54:16Z",
     *   "current_signer": {
     *     "resource": "signer",
     *     "language": null,
     *     "id": "id-placeholder",
     *     "full_name": "Example Person",
     *     "email": "person@example.com",
     *     "whatsapp_phone_number": "+5548999990000",
     *     "government_id": "government-id-placeholder",
     *     "has_accepted_terms": false,
     *     "verification_method": "Email",
     *     "notification_methods": [
     *       "Email"
     *     ],
     *     "completed": false,
     *     "allow_handoff": true
     *   },
     *   "is_signer_access_closed": false,
     *   "certified_copy": {
     *     "available": false,
     *     "notification_method": "Email",
     *     "resends_left": null
     *   }
     * }
     * ```
     */
    suspend fun getCurrent(
        signerId: String,
        signerAccessCode: String,
        expandEnvelope: Boolean,
    ): DocumentDetails {
        val sid = requireId(signerId, "Signer ID")
        return call("Failed to fetch current signer document", DocumentDetails::class.java) {
            http.get(
                withSignerCode(
                    "/signers/${pathSegment(sid)}/document",
                    signerAccessCode,
                    "expand" to if (expandEnvelope) DocumentExpansion.ENVELOPE else null,
                ),
            )
        }
    }

    /**
     * Opens the assignment as the signer sees it and records the document as viewed.
     *
     * Wire request: `GET /sign?signer-access-code={code}&has_accepted_terms={boolean}`. The terms
     * query is omitted when [hasAcceptedTerms] is null and preserves an explicit false. On a `409` read
     * `ApiException.code`: `DocumentNotReady` means the document is still being prepared, so retry with
     * backoff; `DocumentClosed` means it was declined, cancelled, expired or failed and will not open
     * again. `current_signer.role` is present only for an approver, as `approver`, and `allow_handoff`
     * only when the signer may pass the document on. The [DocumentDetails] response contains the
     * same complete document shape as [getCurrent], with signer-facing assignment content such as:
     * A `DigitalCertificate` signer must call [confirmData] and [acceptTerms] before this request;
     * accepting terms only through this request's query is too late for that verification method.
     *
     * Wire operation: `GET /v1/sign`.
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
     *   "updated_at": "2026-06-03T03:54:16Z",
     *   "current_signer": {
     *     "resource": "signer",
     *     "language": null,
     *     "id": "id-placeholder",
     *     "full_name": "Example Person",
     *     "email": "person@example.com",
     *     "whatsapp_phone_number": "+5548999990000",
     *     "government_id": "government-id-placeholder",
     *     "has_accepted_terms": false,
     *     "verification_method": "Email",
     *     "notification_methods": [
     *       "Email"
     *     ],
     *     "completed": false,
     *     "allow_handoff": true
     *   },
     *   "is_signer_access_closed": false,
     *   "certified_copy": {
     *     "available": false,
     *     "notification_method": "Email",
     *     "resends_left": null
     *   }
     * }
     * ```
     * @param signerAccessCode One-time signer code sent as a query parameter.
     * @param hasAcceptedTerms Optional terms-acceptance value sent as `has_accepted_terms`.
     * @return The document, pages, assignment, signers, and signer-visible assignment items.
     */
    suspend fun getAssignment(
        signerAccessCode: String,
        hasAcceptedTerms: Boolean? = null,
    ): DocumentDetails =
        getAssignment(signerAccessCode, hasAcceptedTerms, false)

    /**
     * View the assignment. Expand envelope identity and the scroll requirement independently.
     * Use document_id to open another eligible document of this envelope. Closed codes return a reduced projection.
     * Query example: `?signer-access-code=code&document_id=doc-2&expand=envelope,require_scroll_to_end`.
     *
     * Wire operation: `GET /v1/sign`.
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
     *   "updated_at": "2026-06-03T03:54:16Z",
     *   "current_signer": {
     *     "resource": "signer",
     *     "language": null,
     *     "id": "id-placeholder",
     *     "full_name": "Example Person",
     *     "email": "person@example.com",
     *     "whatsapp_phone_number": "+5548999990000",
     *     "government_id": "government-id-placeholder",
     *     "has_accepted_terms": false,
     *     "verification_method": "Email",
     *     "notification_methods": [
     *       "Email"
     *     ],
     *     "completed": false,
     *     "allow_handoff": true
     *   },
     *   "require_scroll_to_end": true,
     *   "is_signer_access_closed": false,
     *   "certified_copy": {
     *     "available": false,
     *     "notification_method": "Email",
     *     "resends_left": null
     *   }
     * }
     * ```
     */
    @JvmOverloads
    suspend fun getAssignment(
        signerAccessCode: String,
        hasAcceptedTerms: Boolean?,
        expandEnvelope: Boolean,
        expandScrollToEnd: Boolean = false,
        documentId: String? = null,
    ): DocumentDetails = call("Failed to fetch signer assignment", DocumentDetails::class.java) {
        val expansions = buildList {
            if (expandEnvelope) add(DocumentExpansion.ENVELOPE)
            if (expandScrollToEnd) add(DocumentExpansion.REQUIRE_SCROLL_TO_END)
        }
        http.get(
            withSignerCode(
                "/sign",
                signerAccessCode,
                "has_accepted_terms" to hasAcceptedTerms,
                "expand" to expansions.takeIf { it.isNotEmpty() }?.joinToString(","),
                "document_id" to documentId?.let { requireId(it, "Document ID") },
            ),
        )
    }

    /**
     * Submits signer field values and signs one assignment.
     *
     * Wire request:
     * `POST /documents/{documentId}/assignments/{assignmentId}?signer-access-code={code}` with a
     * JSON-array body. Virtual assignments must first call [confirmData], then send an empty array.
     * A virtual assignment sent with require_signature_image needs a stored signature. Collect
     * needs both signature and initials images. Check hasSignature and hasInitial on the signer,
     * then call [uploadSignature] for any missing image the signer supplies.
     * Certificate signers use the hosted signing page. For other methods the API returns the
     * assignment with the current signer’s items, no invitation links and limited contact data.
     * Send scrolled_to_end=true only after the signer actually reaches the end.
     *
     * Wire operation: `POST /v1/documents/{documentId}/assignments/{assignmentId}`.
     *
     * Request body (`application/json`; optional members may be omitted):
     * ```json
     * [
     *   {
     *     "itemId": "itemId-placeholder",
     *     "fieldId": "fieldId-placeholder",
     *     "pageId": "pageId-placeholder",
     *     "value": "example"
     *   }
     * ]
     * ```
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "resource": "assignment", "id": "assignment-1", "document_id": "doc-1", "method": "collect",
     *   "sender_email": "sender@example.com", "message": null, "expires_at": null, "created_at": "2026-01-01T00:00:00Z",
     *   "signers": [{"id":"signer-1","full_name":"Example","email":"person@example.com","completed":true}],
     *   "copy_receivers": [],
     *   "items": [{
     *     "id":"itemId-placeholder","signer":{"id":"signer-1","full_name":"Example"},
     *     "page":{"id":"pageId-placeholder","number":1,"width":1275,"height":2100,"download_url":"https://example.com/page"},
     *     "field":{"id":"fieldId-placeholder","type":"text","name":"City","is_active":true,"is_required":true},
     *     "display_settings":{"left":40,"top":80,"width":140,"height":30,"fontSize":12},
     *     "value":"example","completed":true
     *   }],
     *   "summary":{"signer_count":1,"completed_count":1,"signers":[{"id":"signer-1","full_name":"Example"}]}
     * }
     * ```
     *
     * @param documentId Document ID placed in the URL path.
     * @param assignmentId Assignment ID placed in the URL path.
     * @param signerAccessCode One-time signer code sent only in the query.
     * @param entries Assignment-item values, or an empty list for a confirmed virtual assignment.
     * @return The API's signing-result object.
     * @param scrolledToEnd Send scrolled_to_end=true only after the signer reached the end of every required document.
     */
    @JvmOverloads
    suspend fun sign(
        documentId: String,
        assignmentId: String,
        signerAccessCode: String,
        entries: List<SignAssignmentItemRequest>,
        scrolledToEnd: Boolean = false,
    ): Map<String, Any> {
        val did = requireId(documentId, "Document ID")
        val aid = requireId(assignmentId, "Assignment ID")
        entries.forEachIndexed { index, entry ->
            requireId(entry.itemId, "Item ID at index $index")
            requireId(entry.fieldId, "Field ID at index $index")
            requireId(entry.pageId, "Page ID at index $index")
        }
        return callMap("Failed to sign document") {
            http.post(
                withSignerCode(
                    "/documents/${pathSegment(did)}/assignments/${pathSegment(aid)}",
                    signerAccessCode,
                    "scrolled_to_end" to scrolledToEnd.takeIf { it },
                ),
                toJson(entries),
            )
        }
    }

    /**
     * Declines one assignment as the signer.
     *
     * Wire request:
     * `PUT /documents/{documentId}/assignments/{assignmentId}/reject?signer-access-code={code}`
     * with the complete JSON body `{"decline_reason":"Reason shown to the sender"}`. The API's
     * successful envelope is `{"status":200,"data":[]}` and is intentionally returned as [Unit].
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
     * @param documentId Document ID placed in the URL path.
     * @param assignmentId Assignment ID placed in the URL path.
     * @param signerAccessCode One-time signer code sent only in the query.
     * @param declineReason Required free-text reason sent as `decline_reason`.
     */
    suspend fun decline(
        documentId: String,
        assignmentId: String,
        signerAccessCode: String,
        declineReason: String,
    ) {
        val did = requireId(documentId, "Document ID")
        val aid = requireId(assignmentId, "Assignment ID")
        val reason = ApiValidator.requireDeclineReason(declineReason)
        callVoid("Failed to decline assignment") {
            http.put(
                withSignerCode(
                    "/documents/${pathSegment(did)}/assignments/${pathSegment(aid)}/reject",
                    signerAccessCode,
                ),
                toJson(mapOf("decline_reason" to reason)),
            )
        }
    }

    /**
     * Signs several virtual-method documents for the same signer. A document that requires
     * a signature image can return SignatureMissing until the signer supplies one.
     *
     * Wire request: `PUT /signers/documents/sign-multiple?signer-access-code={code}` with the
     * complete body `{"document_ids":["doc_1","doc_2"]}`. The documented success payload is an
     * empty data array, `{"status":200,"data":[]}`, so this function returns [Unit].
     *
     * Wire operation: `PUT /v1/signers/documents/sign-multiple`.
     *
     * Request body (`application/json`; optional members may be omitted):
     * ```json
     * {
     *   "document_ids": ["example"]
     * }
     * ```
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * []
     * ```
     *
     * @param documentIds Non-empty document-ID list serialized as `document_ids`.
     * @param signerAccessCode One-time signer code sent only in the query.
     * @param scrolledToEnd Send scrolled_to_end=true only after the signer reached the end of every required document.
     */
    @JvmOverloads
    suspend fun signMultiple(
        documentIds: List<String>,
        signerAccessCode: String,
        scrolledToEnd: Boolean = false,
    ) {
        val ids = requireDocumentIds(documentIds)
        callVoid("Failed to sign multiple documents") {
            http.put(
                withSignerCode("/signers/documents/sign-multiple", signerAccessCode, "scrolled_to_end" to scrolledToEnd.takeIf { it }),
                toJson(mapOf("document_ids" to ids)),
            )
        }
    }

    /**
     * Declines several documents with one shared reason.
     *
     * Wire request: `PUT /signers/documents/decline-multiple?signer-access-code={code}` with the
     * complete body
     * `{"document_ids":["doc_1","doc_2"],"decline_reason":"Unfavorable terms"}`. The documented
     * `{"status":200,"data":[]}` success response is returned as [Unit].
     *
     * Wire operation: `PUT /v1/signers/documents/decline-multiple`.
     *
     * Request body (`application/json`; optional members may be omitted):
     * ```json
     * {
     *   "document_ids": ["example"],
     *   "decline_reason": "example"
     * }
     * ```
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * []
     * ```
     *
     * @param documentIds Non-empty document-ID list serialized as `document_ids`.
     * @param declineReason Required reason serialized as `decline_reason`.
     * @param signerAccessCode One-time signer code sent only in the query.
     */
    suspend fun declineMultiple(
        documentIds: List<String>,
        declineReason: String,
        signerAccessCode: String,
    ) {
        val ids = requireDocumentIds(documentIds)
        val reason = ApiValidator.requireDeclineReason(declineReason)
        callVoid("Failed to decline multiple documents") {
            http.put(
                withSignerCode("/signers/documents/decline-multiple", signerAccessCode),
                toJson(mapOf("document_ids" to ids, "decline_reason" to reason)),
            )
        }
    }

    /**
     * Verifies the one-time password delivered to a signer.
     *
     * Wire request: `POST /verify?signer-access-code={code}`. [request] is the entire JSON body,
     * `{"verification-code":"123456"}`; the body never contains `signer-access-code`. The API's
     * success envelope contains an empty list. This method returns [Unit].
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
     * @param signerAccessCode Signing-link access code sent only in the query.
     * @param request OTP body whose exact wire key is `verification-code`.
     */
    suspend fun verifyEmail(
        signerAccessCode: String,
        request: VerifySignerEmailRequest,
    ) {
        val otp = requireId(request.verificationCode, "Verification code")
        callVoid("Failed to verify signer email") {
            http.post(
                withSignerCode("/verify", signerAccessCode),
                toJson(request.copy(verificationCode = otp)),
            )
        }
    }

    /**
     * Confirm signer data. Confirms contact data and explicit terms acceptance using signer-access-code. The current API returns an empty array; this method then reads GET /signers/self to preserve its Signer return value. Legacy deployments returning a signer object need no follow-up. fullName and governmentId are compatibility extensions; use the workspace signer update for persisted identity changes.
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
     */
    suspend fun confirmData(
        documentId: String,
        signerAccessCode: String,
        request: ConfirmSignerDataRequest,
    ): Signer {
        val did = requireId(documentId, "Document ID")
        val body = buildMap {
            request.fullName?.let { put("full_name", requireId(it, "Full name")) }
            request.email?.let { put("email", requireValidEmail(it)) }
            request.whatsappPhoneNumber?.let { put("whatsapp_phone_number", requireId(it, "WhatsApp phone number")) }
            request.hasAcceptedTerms?.let { put("has_accepted_terms", it) }
            request.governmentId?.let { put("government_id", requireId(it, "Government ID")) }
        }
        return confirmDataBody(did, signerAccessCode, body)
    }

    /**
     * Records the signer's terms acceptance.
     *
     * Wire request: `PUT /signers/accept-terms?signer-access-code={code}` with no JSON body. The
     * response confirms the signer’s name, email and acceptance. This method validates the
     * envelope and returns [Unit].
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
     * @param signerAccessCode One-time signer code sent only as `signer-access-code`.
     */
    suspend fun acceptTerms(signerAccessCode: String) {
        callVoid("Failed to accept terms") {
            http.put(withSignerCode("/signers/accept-terms", signerAccessCode))
        }
    }

    /**
     * Stops automatic signature reminders for the signer represented by the access code. Calling
     * this operation more than once has the same effect.
     *
     * Wire operation: `PUT /v1/signers/stop-reminders?signer-access-code={code}`.
     *
     * Request body: none.
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * []
     * ```
     *
     * @param signerAccessCode Signer code sent only as the `signer-access-code` query parameter.
     */
    suspend fun stopReminders(signerAccessCode: String) {
        callVoid("Failed to stop signer reminders") {
            http.put(withSignerCode("/signers/stop-reminders", signerAccessCode))
        }
    }

    /**
     * Uploads the signer's signature or initials as raw PNG bytes.
     *
     * Wire request: `POST /signature?signer-access-code={code}&type={type}&reuse={boolean}` with
     * `Content-Type: image/png` and [imageData] as the complete raw body (not JSON or multipart).
     * `type` defaults to `signature`; `reuse` is omitted when null. The response contains an empty list.
     * This method returns [Unit].
     *
     * Wire operation: `POST /v1/signature`.
     *
     * Send the raw PNG file as the request body.
     *
     * Response 200 body
     * ```json
     * {"status":200,"message":"OK","data":[]}
     * ```
     *
     * @param signerAccessCode One-time signer code sent only in the query.
     * @param imageData Non-empty PNG file bytes sent without multipart framing.
     * @param type Image kind, normally [SignatureType.SIGNATURE] or [SignatureType.INITIAL].
     * @param reuse Optional instruction to update the signer's reusable-signature preference.
     */
    suspend fun uploadSignature(
        signerAccessCode: String,
        imageData: ByteArray,
        type: String = SignatureType.SIGNATURE,
        reuse: Boolean? = null,
    ) = uploadSignature(signerAccessCode, imageData, type, reuse, "image/png")

    /**
     * Uploads PNG or JPEG signature/initial bytes with their matching MIME type.
     * A malformed image returns SignatureImageInvalid and an empty drawing returns SignatureImageBlank.
     *
     * Wire operation: `POST /v1/signature?signer-access-code={code}&type={type}&reuse={boolean}`.
     * Request body: raw [imageData], with Content-Type [contentType] (`image/png` or `image/jpeg`).
     * Response 200 body:
     * ```json
     * {"status":200,"message":"OK","data":[]}
     * ```
     * [type] is signature or initial; null [reuse] leaves the stored reuse preference unchanged.
     */
    suspend fun uploadSignature(
        signerAccessCode: String,
        imageData: ByteArray,
        type: String = SignatureType.SIGNATURE,
        reuse: Boolean? = null,
        contentType: String,
    ) {
        if (imageData.isEmpty()) throw ValidationException("Signature image data is empty")
        val imageType = requireId(type, "Signature type")
        if (imageType !in
            setOf(SignatureType.SIGNATURE, SignatureType.INITIAL)
        ) {
            throw ValidationException("Signature type must be signature or initial")
        }
        if (contentType !in
            setOf("image/png", "image/jpeg")
        ) {
            throw ValidationException("Signature content type must be image/png or image/jpeg")
        }
        callVoid("Failed to upload signer signature") {
            http.postSignature(
                withSignerCode(
                    "/signature",
                    signerAccessCode,
                    "type" to imageType,
                    "reuse" to reuse,
                ),
                imageData,
                contentType,
            )
        }
    }

    /**
     * Downloads the signer's stored signature or initials.
     *
     * Wire request: `GET /signature/{type}?signer-access-code={code}` with no body. The path type
     * and access code are URL-encoded. The SDK returns the image bytes unchanged. A missing
     * stored image raises an API exception with status `404`.
     *
     * Wire operation: `GET /v1/signature/{signatureType}`.
     *
     * Request body: none.
     *
     * Response 200: raw binary bytes (`image` media types), without a JSON envelope.
     *
     * @param signerAccessCode One-time signer code sent only in the query.
     * @param type Stored image kind, normally [SignatureType.SIGNATURE] or [SignatureType.INITIAL].
     * @return Raw signature/initial image bytes.
     */
    suspend fun downloadSignature(
        signerAccessCode: String,
        type: String = SignatureType.SIGNATURE,
    ): ByteArray {
        val imageType = requireId(type, "Signature type")
        return callBinary("Failed to download signer signature") {
            http.getBinary(
                withSignerCode(
                    "/signature/${pathSegment(imageType)}",
                    signerAccessCode,
                ),
            )
        }
    }

    /**
     * Lists documents belonging to a signer.
     *
     * Wire request: `GET /signers/{signerId}/documents?signer-access-code={code}` plus the
     * `status`, `method`, `envelope_id`, `search`, `sort`, `page` and `per-page` filters set in [params].
     * The response body is a `data` array of full [DocumentDetails] values, for example
     * `{"data":[{"id":"doc_123","account_id":"account_123","name":"Agreement.pdf",
     * "status":"pending_signature","artifacts":{},"tags":[],"pages":[],
     * "is_closed":false}]}`. `X-Pagination-*` headers become [PaginatedResult.meta], such as
     * `{currentPage=1, perPage=25, total=1, lastPage=1}`.
     *
     * Wire operation: `GET /v1/signers/{signerId}/documents`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * [
     *   {
     *     "is_readable": true,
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
     * @param signerId Signer ID placed in the URL path.
     * @param signerAccessCode One-time signer code sent only in the query.
     * @param params Filters, sort by `name` or `updated_at`, and pagination; tags are not sent.
     * @return Full signer documents plus optional pagination metadata.
     */
    suspend fun list(
        signerId: String,
        signerAccessCode: String,
        params: ListParams = ListParams(),
    ): PaginatedResult<DocumentDetails> {
        val sid = requireId(signerId, "Signer ID")
        return callList("Failed to list signer documents", DocumentDetails::class.java) {
            http.get(
                withSignerCode(
                    "/signers/${pathSegment(sid)}/documents",
                    signerAccessCode,
                    *signerFilters(params),
                ),
            )
        }
    }

    /**
     * Searches documents belonging to a signer by name.
     *
     * Wire request:
     * `GET /signers/{signerId}/documents/search?signer-access-code={code}&search={term}`; the
     * `search` query is omitted when null or blank. The typed [PaginatedResult] contains the same
     * complete [DocumentDetails] elements as [list], for example
     * `{"data":[{"id":"doc_123","account_id":"account_123","name":"Agreement.pdf",
     * "status":"pending_signature","artifacts":{},"tags":[],"pages":[],
     * "is_closed":false}]}`, plus pagination metadata when the server returns pagination headers.
     *
     * Wire operation: `GET /v1/signers/{signerId}/documents/search`.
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
     * @param signerId Signer ID placed in the URL path.
     * @param signerAccessCode One-time signer code sent only in the query.
     * @param search Optional free-text document-name query.
     * @return Matching full signer documents and any response pagination metadata.
     */
    suspend fun search(
        signerId: String,
        signerAccessCode: String,
        search: String? = null,
    ): PaginatedResult<DocumentDetails> =
        search(signerId, signerAccessCode, ListParams(search = search?.trim()?.takeIf { it.isNotEmpty() }))

    /**
     * Compatibility overload retained for callers compiled before signer downloads required an
     * access code. No request is sent; use the four-argument overload.
     *
     * Wire operation: none. `GET /v1/signers/{signerId}/documents/{documentId}/download/original`
     * requires the `signer-access-code` query parameter.
     *
     * Request body: none.
     *
     * Response: none; this overload always raises [ValidationException].
     *
     * @param signerId Signer ID retained for source and binary compatibility.
     * @param documentId Document ID retained for source and binary compatibility.
     * @param artifactName Artifact kind retained for source and binary compatibility.
     * @throws ValidationException always, because a signer access code is required.
     */
    @Deprecated("Use download(signerId, documentId, artifactName, signerAccessCode); downloads now require a signer code")
    suspend fun download(
        signerId: String,
        documentId: String,
        artifactName: String = DocumentArtifact.ORIGINAL,
    ): ByteArray = throw ValidationException(
        "Signer access code is required; use download(signerId, documentId, artifactName, signerAccessCode)",
    )

    /**
     * Reads the hosted identity-document verification state.
     *
     * can_start is true only before a provider session exists or after it expires. InReview
     * permits viewing and signing while the account reviews identity; certification waits.
     * Declined or Abandoned requires a new document and assignment, not another session.
     *
     * Wire operation: `GET /v1/signers/identity-verification`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`):
     * ```json
     * {
     *   "can_start": false,
     *   "status": "Pending",
     *   "url": "https://example.com/verification#t=redacted",
     *   "expires_at": "2026-10-16T13:00:00Z",
     *   "completed_at": null
     * }
     * ```
     *
     * @param signerAccessCode Signer access code, sent only on the credential-free transport as a query parameter.
     */
    suspend fun getIdentityVerification(signerAccessCode: String): SignerIdentityVerification =
        call("Failed to fetch identity verification", SignerIdentityVerification::class.java) {
            http.get(withSignerCode("/signers/identity-verification", signerAccessCode))
        }

    /**
     * Records explicit biometric-processing consent and opens a hosted capture session.
     *
     * Open the returned URL in the browser. A live session cannot be replaced; only an Expired
     * session can restart. Resending a notification never replaces it, and restarting does not
     * charge again. Never log the hosted URL or obtain consent on the signer's behalf.
     *
     * Wire operation: `POST /v1/signers/identity-verification`.
     *
     * Request body: (`application/json`):
     * ```json
     * {
     *   "consent": true
     * }
     * ```
     *
     * Response 200 `data` payload (inside `{status,message,data}`):
     * ```json
     * {
     *   "id": "verification-placeholder",
     *   "url": "https://example.com/verification#t=redacted",
     *   "expires_at": "2026-10-16T13:00:00Z"
     * }
     * ```
     *
     * @param signerAccessCode Signer access code, sent only on the credential-free transport as a query parameter.
     * @param consent The signer explicitly agreed to biometric processing; false is rejected before a request.
     */
    suspend fun startIdentityVerification(
        signerAccessCode: String,
        consent: Boolean,
    ): IdentityVerificationSession {
        val path = withSignerCode("/signers/identity-verification", signerAccessCode)
        if (!consent) throw ValidationException("Explicit biometric-processing consent is required")
        return call("Failed to start identity verification", IdentityVerificationSession::class.java) {
            http.post(path, toJson(mapOf("consent" to consent)))
        }
    }

    private fun withSignerCode(
        path: String,
        signerAccessCode: String,
        vararg query: Pair<String, Any?>,
    ): String = path + queryString(
        "signer-access-code" to requireId(signerAccessCode, "Signer access code"),
        *query,
    )

    /** The API ignores workspace tags when a signer access code authenticates the request. */
    private fun signerFilters(params: ListParams): Array<Pair<String, Any?>> =
        params.copy(tags = null).toQueryMap().toList().toTypedArray()

    private fun requireDocumentIds(documentIds: List<String>): List<String> {
        if (documentIds.isEmpty()) throw ValidationException("At least one document ID is required")
        return documentIds.mapIndexed { index, id -> requireId(id, "Document ID at index $index") }
    }
    internal suspend fun confirmDataBody(
        documentId: String,
        signerAccessCode: String,
        body: Map<String, Any>,
    ): Signer {
        val path = withSignerCode("/documents/${pathSegment(documentId)}/signers/confirm-data", signerAccessCode)
        val result = call("Failed to confirm signer data", JsonElement::class.java) { http.put(path, toJson(body)) }
        if (result.isJsonObject) return ResponseHandler.fromJson(result, Signer::class.java)
        if (!result.isJsonArray || result.asJsonArray.size() != 0) {
            throw com.assinafy.sdk.exceptions.AssinafyException("Malformed signer confirmation response")
        }
        return call("Failed to fetch confirmed signer", Signer::class.java) { http.get(withSignerCode("/signers/self", signerAccessCode)) }
    }

    /**
     * Download the document to sign. Requires signer-access-code. Only original is available; certified copies arrive through Email or WhatsApp.
     *
     * Wire operation: `GET /v1/signers/{signerId}/documents/{documentId}/download/{artifactName}`.
     *
     * Request body: none.
     *
     * Response: raw binary bytes without a JSON envelope.
     */
    suspend fun download(
        signerId: String,
        documentId: String,
        artifactName: String,
        signerAccessCode: String,
    ): ByteArray {
        val sid = pathSegment(requireId(signerId, "Signer ID"))
        val did = pathSegment(requireId(documentId, "Document ID"))
        if (artifactName != DocumentArtifact.ORIGINAL) {
            throw ValidationException("Signer downloads support only original; request a certified copy through its delivery channel")
        }
        val path = withSignerCode("/signers/$sid/documents/$did/download/${DocumentArtifact.ORIGINAL}", signerAccessCode)
        return callBinary("Failed to download signer document") { http.getBinary(path) }
    }

    /**
     * Workspace brand for the signing page. Uses signer-access-code on the credential-free transport, including before verification and after deletion.
     *
     * Wire operation: `GET /v1/sign/theme`.
     *
     * Request body: none.
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * {
     *   "account_name": "Account Name",
     *   "primary_color": "aabbcc",
     *   "secondary_color": "ffffff",
     *   "logo": "https://example.com/resource"
     * }
     * ```
     */
    suspend fun getTheme(signerAccessCode: String): AccountTheme = call("Failed to fetch signing theme", AccountTheme::class.java) {
        http.get(withSignerCode("/sign/theme", signerAccessCode))
    }

    /**
     * Workspace logo for the signing page. Uses signer-access-code; returns null when no logo exists (404).
     *
     * Wire operation: `GET /v1/sign/logo`.
     *
     * Request body: none.
     *
     * Response: binary bytes or an empty successful response, as the operation specifies.
     */
    suspend fun getLogo(signerAccessCode: String): ByteArray? = callBinaryOptional("Failed to download signing logo") {
        http.getBinary(withSignerCode("/sign/logo", signerAccessCode))
    }

    /**
     * Send the certified copy again. Uses signer-access-code. Sends only to the recorded contact and channel. Email: two-minute cooldown and ten per day; WhatsApp: one resend per request.
     *
     * Wire operation: `POST /v1/sign/certified-copy`.
     *
     * Request body (`application/json`; optional fields may be omitted):
     * ```json
     * {
     *   "document_id": "document-id-placeholder"
     * }
     * ```
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * {
     *   "available": true,
     *   "notification_method": "Email",
     *   "resends_left": 1,
     *   "sent_to": "person@example.com"
     * }
     * ```
     */
    suspend fun resendCertifiedCopy(
        signerAccessCode: String,
        documentId: String? = null,
    ): CertifiedCopy {
        val path = withSignerCode("/sign/certified-copy", signerAccessCode)
        val body = documentId?.let { toJson(mapOf("document_id" to requireId(it, "Document ID"))) }
        return call("Failed to send certified copy", CertifiedCopy::class.java) { http.post(path, body) }
    }

    /**
     * Download the certified copy from a sent link. The token is the credential; no account credentials are sent. Optional /pades selects the certificate-signed artifact. Expired links fail instead of returning an HTML page as PDF bytes.
     *
     * Wire operation: `GET /v1/signers/downloads/{token}` or `GET /v1/signers/downloads/{token}/pades` for pades=true.
     *
     * Request body: none.
     *
     * Response: binary bytes or an empty successful response, as the operation specifies.
     */
    suspend fun downloadCertifiedCopy(
        token: String,
        pades: Boolean = false,
    ): ByteArray {
        val path = "/signers/downloads/${pathSegment(requireId(token, "Download token"))}" + if (pades) "/${DocumentArtifact.PADES}" else ""
        return callBinary("Failed to download certified copy") { http.getBinary(path) }
    }

    /**
     * Send the certified copy again from an expired link. The expired link token is the only credential. Sends to the original contact under the same limits as resendCertifiedCopy.
     *
     * Wire operation: `POST /v1/signers/downloads/{token}/resend`.
     *
     * Request body: none.
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * {
     *   "available": true,
     *   "notification_method": "Email",
     *   "resends_left": 1,
     *   "sent_to": "person@example.com"
     * }
     * ```
     */
    suspend fun resendCertifiedCopyByToken(token: String): CertifiedCopy {
        val path = "/signers/downloads/${pathSegment(requireId(token, "Download token"))}/resend"
        return call("Failed to resend certified copy", CertifiedCopy::class.java) { http.post(path) }
    }

    /**
     * Search signer's documents. Query: search and optional envelope_id; requires signer-access-code.
     *
     * Wire operation: `GET /v1/signers/{signerId}/documents/search`.
     *
     * Request body: none.
     *
     * Response `data` inside `{status,message,data}`:
     * ```json
     * [
     *   {
     *     "resource": "document",
     *     "team_id": null,
     *     "id": "id-placeholder",
     *     "account_id": "id-placeholder",
     *     "template_id": null,
     *     "name": "document.pdf",
     *     "status": "metadata_ready",
     *     "artifacts": {
     *       "original": "https://api.assinafy.com.br/v1/documents/doc1/download/original"
     *     },
     *     "is_closed": false,
     *     "signing_url": "https://example.com/resource",
     *     "verification_code": "id-placeholder",
     *     "verification_url": "https://example.com/resource",
     *     "decline_reason": null,
     *     "declined_by": null,
     *     "tags": [
     *       {
     *         "id": "example",
     *         "name": "example",
     *         "color": "ff8800"
     *       }
     *     ],
     *     "assignment": null,
     *     "pages": [
     *       {
     *         "id": "id-placeholder",
     *         "number": 1,
     *         "height": 2100,
     *         "width": 1275,
     *         "download_url": "https://example.com/resource"
     *       }
     *     ],
     *     "envelope_id": null,
     *     "envelope": {
     *       "id": "id-placeholder",
     *       "name": "Contrato de prestação de serviços"
     *     },
     *     "has_contract": true,
     *     "created_at": "2026-06-03T03:54:16Z",
     *     "updated_at": "2026-06-03T03:54:16Z"
     *   }
     * ]
     * ```
     */
    suspend fun search(
        signerId: String,
        signerAccessCode: String,
        params: ListParams,
    ): PaginatedResult<DocumentDetails> {
        val sid = requireId(signerId, "Signer ID")
        return callList("Failed to search signer documents", DocumentDetails::class.java) {
            http.get(
                withSignerCode(
                    "/signers/${pathSegment(sid)}/documents/search",
                    signerAccessCode,
                    *signerFilters(params),
                ),
            )
        }
    }

    /**
     * Reads a document sent to this signer with the signer-access-code query. The assignment contains only their items.
     * The server omits the signer list, invitation links, copy recipients and summary.
     *
     * Wire operation: `GET /v1/documents/{documentId}`.
     *
     * Request body: none.
     *
     * Response 200 `data`
     * ```json
     * {"id":"doc-1","account_id":"account-1","template_id":null,"team_id":null,"name":"Agreement.pdf",
     *  "status":"pending_signature","artifacts":{"original":"https://example.com/resource"},"is_closed":false,
     *  "signing_url":null,"verification_code":null,"verification_url":null,"decline_reason":null,"declined_by":null,
     *  "tags":[],"pages":[],"assignment":{"id":"assignment-1","method":"virtual","message":null,"expires_at":null,"items":[]},
     *  "created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-01T00:00:00Z"}
     * ```
     */
    suspend fun details(documentId: String, signerAccessCode: String): DocumentDetails =
        call("Failed to read signer document", DocumentDetails::class.java) {
            http.get(withSignerCode(documentPath(documentId), signerAccessCode))
        }

    /**
     * GET /v1/documents/{documentId}/download/original with signer-access-code. No request body.
     * Response 200 is the original PDF as binary bytes. Other artifacts require workspace access or a sent link.
     */
    suspend fun downloadOriginal(documentId: String, signerAccessCode: String): ByteArray =
        callBinary("Failed to download original document") {
            http.getBinary(withSignerCode(documentPath(documentId) + "/download/" + DocumentArtifact.ORIGINAL, signerAccessCode))
        }

    /**
     * GET /v1/documents/{documentId}/thumbnail with signer-access-code. No request body.
     * Response 200 is the first-page thumbnail as binary image bytes.
     */
    suspend fun thumbnail(documentId: String, signerAccessCode: String): ByteArray =
        callBinary("Failed to download signer thumbnail") {
            http.getBinary(withSignerCode(documentPath(documentId) + "/thumbnail", signerAccessCode))
        }

    /**
     * GET /v1/documents/{documentId}/pages/{pageId}/download with signer-access-code. No request body.
     * Response 200 is the original page as binary image bytes.
     */
    suspend fun downloadPage(documentId: String, pageId: String, signerAccessCode: String): ByteArray =
        callBinary("Failed to download signer page") {
            val page = pathSegment(requireId(pageId, "Page ID"))
            http.getBinary(withSignerCode(documentPath(documentId) + "/pages/$page/download", signerAccessCode))
        }

    private fun documentPath(documentId: String): String = "/documents/${pathSegment(requireId(documentId, "Document ID"))}"
}

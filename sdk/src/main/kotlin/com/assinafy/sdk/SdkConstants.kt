package com.assinafy.sdk

/** Stable SDK, endpoint, size, timeout, and polling defaults. */
object SdkConstants {
    /** SDK release version included in [USER_AGENT]. */
    const val VERSION = BuildConfig.SDK_VERSION

    /** HTTP user-agent sent by the default transport. */
    const val USER_AGENT = "assinafy-android-sdk/$VERSION"

    /** Production Assinafy API root. */
    const val DEFAULT_BASE_URL = "https://api.assinafy.com.br/v1"

    /** Per-request network timeout (connect/read/write). */
    const val DEFAULT_TIMEOUT_MS = 30_000L

    /** Maximum document upload size accepted by the SDK, in bytes. */
    const val MAX_UPLOAD_BYTES = 25 * 1024 * 1024L

    /** Maximum length of a document name accepted by `PATCH /documents/{id}` (rename). */
    const val MAX_DOCUMENT_NAME_LENGTH = 255

    /** Delay between `DocumentResource.waitUntilReady` readiness requests. */
    const val DEFAULT_POLL_INTERVAL_MS = 2_000L

    /**
     * Total budget for `DocumentResource.waitUntilReady` to poll a freshly
     * uploaded document through `uploaded -> metadata_processing -> metadata_ready`. Independent of
     * [DEFAULT_TIMEOUT_MS] (a single round-trip) since readiness spans several round-trips plus
     * async server-side PDF processing.
     */
    const val DEFAULT_MAX_WAIT_MS = 120_000L
}

/** Document status values and status groups used by readiness polling. */
object DocumentStatus {
    /** File transfer is in progress. */
    const val UPLOADING = "uploading"

    /** File transfer finished and metadata processing has yet to start. */
    const val UPLOADED = "uploaded"

    /** The service is preparing the document pages. */
    const val METADATA_PROCESSING = "metadata_processing"

    /** Metadata is ready and the document can receive a new assignment. */
    const val METADATA_READY = "metadata_ready"

    /** Terminal state for a document whose signatures are complete and certificate is issued. */
    const val CERTIFICATED = "certificated"

    /** The document is waiting for its signers. */
    const val PENDING_SIGNATURE = "pending_signature"

    /** Every signer finished and the final artifact is being produced. */
    const val CERTIFICATING = "certificating"

    /** Processing failed. */
    const val FAILED_PROCESSING = "failed"

    /** A signer declined the document. */
    const val REJECTED_BY_SIGNER = "rejected_by_signer"

    /** The workspace cancelled the document. */
    const val REJECTED_BY_USER = "rejected_by_user"

    /** The signing deadline passed. */
    const val EXPIRED = "expired"

    /** Every signer signed; certification waits for the account's identity-review decision. */
    const val PENDING_IDENTITY_REVIEW = "pending_identity_review"

    /**
     * Statuses at which a document has finished metadata processing and can proceed to an
     * assignment (or is already past that point). Used by `DocumentResource.waitUntilReady`.
     * `certificating` is included because the API reports it once every signer has finished and the
     * final artifact is being produced — further metadata polling would never advance from there.
     */
    val READY = setOf(METADATA_READY, PENDING_SIGNATURE, PENDING_IDENTITY_REVIEW, CERTIFICATING, CERTIFICATED)

    /** Terminal non-success statuses that stop a `DocumentResource.waitUntilReady` poll loop. */
    val FAILED = setOf(FAILED_PROCESSING, REJECTED_BY_SIGNER, REJECTED_BY_USER, EXPIRED)
}

/** Assignment-method wire values accepted by [com.assinafy.sdk.request.CreateAssignmentRequest]. */
object AssignmentMethod {
    /** Remote signing through an emailed or messaged signing link. */
    const val VIRTUAL = "virtual"

    /** In-person field collection on configured document pages. */
    const val COLLECT = "collect"
}

/** Automatic email reminder frequencies accepted when creating or scheduling signing requests. */
object ReminderFrequency {
    /** Remind pending email signers on eligible weekdays. */
    const val DAILY = "daily"

    /** Remind pending email signers once per eligible week. */
    const val WEEKLY = "weekly"

    /** Every supported reminder frequency; omitting the value disables automatic reminders. */
    val ALL = setOf(DAILY, WEEKLY)
}

/** Stable machine-readable codes exposed through `ValidationException.errors["code"]`. */
object ValidationCode {
    /** A digital-certificate signer was supplied for a non-virtual assignment. */
    const val DIGITAL_CERTIFICATE_REQUIRES_VIRTUAL_ASSIGNMENT =
        "digital_certificate_requires_virtual_assignment"
}

/**
 * How a signer proves their identity before signing, set per signer through
 * [com.assinafy.sdk.request.SignerReference.verificationMethod].
 *
 * Verification and notification are **coupled**: send one, both, or neither and the API infers the
 * missing side; sending neither defaults both to [EMAIL]. See [NotificationMethod] for the pairings
 * the API accepts.
 */
object VerificationMethod {
    /** One-time code sent by email, entered before signing. Free, and the default. */
    const val EMAIL = "Email"

    /**
     * One-time code sent over WhatsApp. Requires the signer's `whatsapp_phone_number` and a paid
     * subscription; it forces the plan-priced WhatsApp notification channel. Use the cost estimate.
     */
    const val WHATSAPP = "Whatsapp"

    /**
     * The signer signs with their own ICP-Brasil certificate (**A1** or **A3**) through the Web PKI
     * browser extension, producing a qualified PAdES signature.
     *
     * Requires the account's Digital Certificate feature (Standard and Pro plans) and a CPF or CNPJ
     * in the signer's `government_id`; the assignment method must be [AssignmentMethod.VIRTUAL],
     * the signer must be alone in their signing step, and the signature costs 0.45 credits on top of
     * the notification. The certificate handshake itself runs in the browser extension, so send the
     * signer to the web signing page rather than signing through this SDK's native flow.
     */
    const val DIGITAL_CERTIFICATE = "DigitalCertificate"

    /** Hosted identity-document and face verification; requires the account feature and a valid signer CPF. */
    const val ID_DOCUMENT_FACE_MATCH_BASIC = "IdDocumentFaceMatchBasic"

    /** Every value the API accepts. */
    val ALL = setOf(EMAIL, WHATSAPP, DIGITAL_CERTIFICATE, ID_DOCUMENT_FACE_MATCH_BASIC)
}

/**
 * How a signer is told that a signature is being requested, set per signer through
 * [com.assinafy.sdk.request.SignerReference.notificationMethods]. Exactly one channel per signer.
 */
object NotificationMethod {
    /** Email invitation carrying the signing link. Free. */
    const val EMAIL = "Email"

    /**
     * WhatsApp message carrying the signing link. Requires the signer's `whatsapp_phone_number` and
     * a paid subscription; its plan-specific price is charged per signer and again on every resend.
     */
    const val WHATSAPP = "Whatsapp"

    /** Every value the API accepts. */
    val ALL = setOf(EMAIL, WHATSAPP)
}

/** Downloadable document artifact names for [com.assinafy.sdk.resources.DocumentResource.download]. */
object DocumentArtifact {
    /** PDF originally uploaded to Assinafy. */
    const val ORIGINAL = "original"

    /** Final PDF containing all signatures and the certificate page. */
    const val CERTIFICATED = "certificated"

    /** Certificate page only. */
    const val CERTIFICATE_PAGE = "certificate-page"

    /** Archive containing the available document artifacts. */
    const val BUNDLE = "bundle"

    /** PAdES-compatible signed PDF. */
    const val PADES = "pades"
}

/** Signature image kinds for [com.assinafy.sdk.resources.SignerResource.uploadSignature]/`downloadSignature`. */
object SignatureType {
    /** Full handwritten signature image. */
    const val SIGNATURE = "signature"

    /** Initials image. */
    const val INITIAL = "initial"
}

/**
 * Webhook event identifiers (wire-format `id` values) as returned by
 * [com.assinafy.sdk.resources.WebhookResource.listEventTypes]. Use these when building a
 * [com.assinafy.sdk.request.RegisterWebhookRequest].
 */
object WebhookEvent {
    /** Terms changed. */
    const val DOCUMENT_CONTRACT_UPDATED = "document_contract_updated"

    /** The notice period started. */
    const val DOCUMENT_CONTRACT_RENEWAL_NOTICE = "document_contract_renewal_notice"

    /** The end date is approaching. */
    const val DOCUMENT_CONTRACT_EXPIRING = "document_contract_expiring"

    /** The contract expired. */
    const val DOCUMENT_CONTRACT_EXPIRED = "document_contract_expired"

    /** A new term started. */
    const val DOCUMENT_CONTRACT_RENEWED = "document_contract_renewed"

    /** The contract was closed. */
    const val DOCUMENT_CONTRACT_TERMINATED = "document_contract_terminated"

    /** A signed instrument changed the root contract. */
    const val DOCUMENT_CONTRACT_AMENDED = "document_contract_amended"

    /** An instrument link or pending delta changed. */
    const val DOCUMENT_CONTRACT_AMENDMENT_UPDATED = "document_contract_amendment_updated"

    /** A document upload was accepted. */
    const val DOCUMENT_UPLOADED = "document_uploaded"

    /** Document metadata extraction completed. */
    const val DOCUMENT_METADATA_READY = "document_metadata_ready"

    /** A document was prepared for assignment. */
    const val DOCUMENT_PREPARED = "document_prepared"

    /** A signing assignment was created. */
    const val ASSIGNMENT_CREATED = "assignment_created"

    /** A reviewer approved a document. */
    const val DOCUMENT_APPROVED = "document_approved"

    /** A reviewer declined the approval request. */
    const val APPROVAL_REJECTED = "approval_rejected"

    /** A signer transferred their pending request to another person. */
    const val SIGNER_HANDOFF = "signer_handoff"

    /** The sender replaced a pending signer. */
    const val SIGNER_REPLACED = "signer_replaced"

    /** A signer was notified of a signature request. */
    const val SIGNATURE_REQUESTED = "signature_requested"

    /** An automatic signer reminder was sent. */
    const val SIGNATURE_REMINDER_SENT = "signature_reminder_sent"

    /** A signature-request notification permanently failed delivery. */
    const val SIGNATURE_REQUEST_DELIVERY_FAILED = "signature_request_delivery_failed"

    /** The email provider reported an invitation or reminder delivered to the signer's mailbox. */
    const val SIGNATURE_REQUEST_DELIVERED = "signature_request_delivered"

    /** An email open or link click was detected. Automated scans can also trigger this event. */
    const val SIGNATURE_REQUEST_OPENED = "signature_request_opened"

    /** The final signer completed the document and its status became ready. */
    const val DOCUMENT_READY = "document_ready"

    /** A signer record was created. */
    const val SIGNER_CREATED = "signer_created"

    /** A signer verified an email address. */
    const val SIGNER_EMAIL_VERIFIED = "signer_email_verified"

    /** A signer verified a WhatsApp number. */
    const val SIGNER_WHATSAPP_VERIFIED = "signer_whatsapp_verified"

    /** The signer passed identity-document verification, directly or after review. */
    const val SIGNER_IDENTITY_VERIFIED = "signer_identity_verified"

    /** Identity-document verification ended without approval. */
    const val SIGNER_IDENTITY_VERIFICATION_FAILED = "signer_identity_verification_failed"

    /** The account must review the signer's identity before certification. */
    const val SIGNER_IDENTITY_REVIEW_REQUIRED = "signer_identity_review_required"

    /** The account approved the signer's identity after review. */
    const val SIGNER_IDENTITY_REVIEW_APPROVED = "signer_identity_review_approved"

    /** The account rejected the signer's identity and cancelled the document. */
    const val SIGNER_IDENTITY_REVIEW_REJECTED = "signer_identity_review_rejected"

    /** A signer confirmed identity data. */
    const val SIGNER_DATA_CONFIRMED = "signer_data_confirmed"

    /** A signer completed a document signature. */
    const val SIGNER_SIGNED_DOCUMENT = "signer_signed_document"

    /** A signer viewed a document. */
    const val SIGNER_VIEWED_DOCUMENT = "signer_viewed_document"

    /** A signer declined a document. */
    const val SIGNER_REJECTED_DOCUMENT = "signer_rejected_document"

    /** An account user cancelled a document. */
    const val USER_REJECTED_DOCUMENT = "user_rejected_document"

    /** A document is approaching its signing deadline. */
    const val DOCUMENT_EXPIRING = "document_expiring"

    /** A document passed its signing deadline. */
    const val DOCUMENT_EXPIRED = "document_expired"

    /** Document processing ended in failure. */
    const val DOCUMENT_PROCESSING_FAILED = "document_processing_failed"

    /** A reusable template was created. */
    const val TEMPLATE_CREATED = "template_created"

    /** Template processing completed and the template became ready. */
    const val TEMPLATE_PROCESSED = "template_processed"

    /** Template processing ended in failure. */
    const val TEMPLATE_PROCESSING_FAILED = "template_processing_failed"
}

/** Who appears as the sender of signer notifications (`notification_sender_type`). */
object NotificationSenderType {
    /** The user who sent the document. */
    const val USER = "User"

    /** The workspace itself. */
    const val ACCOUNT = "Account"
}

/** Values of `blocking_reason` in a cost estimate. */
object CostBlockingReason {
    /** The workspace has an unpaid invoice. */
    const val PENDING_PAYMENT = "PendingPayment"

    /** The plan's document allowance is exhausted. */
    const val INSUFFICIENT_DOCUMENTS = "InsufficientDocuments"

    /** The workspace lacks credits for the paid verification or notification methods. */
    const val INSUFFICIENT_CREDITS = "InsufficientCredits"
}

/** Common refusal and field codes returned by [com.assinafy.sdk.exceptions.ApiException]. */
object ApiErrorCode {
    /** Confirm the signer’s data before signing. */
    const val SIGNER_DATA_UNCONFIRMED = "SignerDataUnconfirmed"

    /** Continue on the hosted digital certificate page. */
    const val DIGITAL_CERTIFICATE_REQUIRED = "DigitalCertificateRequired"

    /** Verify the email code first. */
    const val EMAIL_VERIFICATION_REQUIRED = "EmailVerificationRequired"

    /** Verify the WhatsApp code first. */
    const val WHATSAPP_VERIFICATION_REQUIRED = "WhatsappVerificationRequired"

    /** Complete hosted identity verification first. */
    const val IDENTITY_VERIFICATION_REQUIRED = "IdentityVerificationRequired"

    /** Ask the signer to accept the terms. */
    const val TERMS_NOT_ACCEPTED = "TermsNotAccepted"

    /** Supply a PNG or JPEG image. */
    const val SIGNATURE_IMAGE_INVALID = "SignatureImageInvalid"

    /** Ask the signer to provide a nonblank image. */
    const val SIGNATURE_IMAGE_BLANK = "SignatureImageBlank"

    /** A signature image is required. */
    const val SIGNATURE_MISSING = "SignatureMissing"

    /** An initials image is required. */
    const val INITIALS_MISSING = "InitialsMissing"

    /** Wait for the signer to reach the end of the document. */
    const val SCROLL_TO_END_REQUIRED = "ScrollToEndRequired"

    /** The workspace has no remaining document allowance or credits for another document. */
    const val INSUFFICIENT_DOCUMENTS = CostBlockingReason.INSUFFICIENT_DOCUMENTS

    /** The workspace cannot pay for this operation. */
    const val INSUFFICIENT_CREDITS = CostBlockingReason.INSUFFICIENT_CREDITS

    /** Ask the signer for a deliverable email address. */
    const val INVALID_EMAIL = "InvalidEmail"

    /** The plan excludes this operation. */
    const val PLAN_RESTRICTED = "PlanRestricted"

    /** The caller is no longer an active member. */
    const val INACTIVE_WORKSPACE_MEMBER = "InactiveWorkspaceMember"

    /** The signer count exceeds the plan limit. */
    const val FREE_PLAN_SIGNER_LIMIT = "FreePlanSignerLimit"

    /** The user cannot sign in. */
    const val USER_INACTIVE = "UserInactive"

    /** The application needs additional consent. */
    const val INSUFFICIENT_SCOPE = "InsufficientScope"

    /** The signer was not created with embedded signing (`400` on an embed session). */
    const val EMBED_NOT_ENABLED_FOR_SIGNER = "embed_not_enabled_for_signer"

    /** The signer already finished (`409` on an embed session). */
    const val EMBED_ALREADY_SIGNED = "already_signed"

    /** The document is still being processed (`409` on an embed session); retry in a moment. */
    const val EMBED_DOCUMENT_NOT_READY = "document_not_ready"

    /** The document can no longer be signed, or the signer's step has not started (`409` on an embed session). */
    const val EMBED_DOCUMENT_UNAVAILABLE = "document_unavailable"

    /** Register an embed origin before creating an embed session (`409`). */
    const val EMBED_ORIGINS_MISSING = "embed_origins_missing"

    /** Read the current document state before continuing. */
    const val DOCUMENT_NOT_READY = "DocumentNotReady"

    /** The document no longer accepts this action. */
    const val DOCUMENT_CLOSED = "DocumentClosed"

    /** Guarded deletion preserved an assigned document. */
    const val DOCUMENT_ASSIGNED = "DocumentAssigned"

    /** Open documents prevent deletion. */
    const val ENVELOPE_OPEN = "EnvelopeOpen"

    /** The envelope no longer accepts documents or reminders. */
    const val ENVELOPE_CLOSED = "EnvelopeClosed"

    /** The price exceeds the caller’s credit ceiling. Nothing was charged. */
    const val CREDIT_CEILING_EXCEEDED = "CreditCeilingExceeded"

    /** An earlier request with this key is still running. */
    const val IDEMPOTENCY_KEY_IN_USE = "IdempotencyKeyInUse"

    /** The tag is still attached. */
    const val TAG_IN_USE = "TagInUse"

    /** The document exists but has no contract terms. */
    const val NO_CONTRACT_TERMS = "NoContractTerms"

    /** A paid subscription blocks deletion. */
    const val ACTIVE_PAID_SUBSCRIPTION = "ActivePaidSubscription"

    /** Documents are pending on an active subscription. */
    const val PENDING_DOCUMENTS = "PendingDocuments"

    /** A shared paid workspace blocks deletion. */
    const val SHARED_WORKSPACE_PAID_PLAN = "SharedWorkspacePaidPlan"

    /** An active contract blocks deletion. */
    const val ACTIVE_CONTRACT = "ActiveContract"

    /** Read the latest contract before submitting changes. */
    const val CONTRACT_CHANGED = "ContractChanged"

    /** The workspace owner must enable their own second factor first. */
    const val OWNER_MFA_REQUIRED = "OwnerMfaRequired"

    /** The daily invitation limit was reached. Check Retry-After. */
    const val FREE_PLAN_EMAIL_LIMIT = "FreePlanEmailLimit"

    /** One send needs more invitations than the whole daily limit. Do not retry; use fewer signers. */
    const val FREE_PLAN_EMAIL_LIMIT_EXCEEDED = "FreePlanEmailLimitExceeded"

    /** The owner has reached the free workspace limit. */
    const val FREE_WORKSPACE_LIMIT = "FreeWorkspaceLimit"

    /** Google has not verified the email of the account used for social login. */
    const val GOOGLE_EMAIL_UNVERIFIED = "GoogleEmailUnverified"

    /** A required field is missing. */
    const val REQUIRED = "Required"

    /** The service does not recognize this field. */
    const val UNKNOWN_FIELD = "UnknownField"

    /** The submitted field is invalid. */
    const val INVALID = "Invalid"
}

/** Delivery failure codes returned on email and WhatsApp notification history. */
object NotificationErrorCode {
    /** The mailbox cannot accept more messages. */
    const val MAILBOX_FULL = "MailboxFull"

    /** The recipient address does not exist. */
    const val ADDRESS_NOT_FOUND = "AddressNotFound"

    /** The provider suppressed delivery to this address. */
    const val ADDRESS_SUPPRESSED = "AddressSuppressed"

    /** The provider rejected the message content. */
    const val CONTENT_REJECTED = "ContentRejected"

    /** The recipient marked the message as spam. */
    const val MARKED_AS_SPAM = "MarkedAsSpam"

    /** The number is not registered with WhatsApp. */
    const val NOT_ON_WHATSAPP = "NotOnWhatsapp"

    /** The provider restricts delivery to this recipient. */
    const val RECIPIENT_RESTRICTED = "RecipientRestricted"

    /** The message was not sent. */
    const val NOT_SENT = "NotSent"

    /** No specific cause was available. */
    const val UNKNOWN = "Unknown"
}

/** Delivery outcome of an email or WhatsApp notification history entry (`status`). */
object NotificationDeliveryStatus {
    /** The message was sent. */
    const val SENT = "sent"

    /** The message reached its recipient. */
    const val DELIVERED = "delivered"

    /** The email was opened or the WhatsApp message read. */
    const val OPENED = "opened"

    /** The message could not be sent. */
    const val FAILED = "failed"
}

/** Two-factor method types returned by `GET /users/self/mfa`. */
object MfaMethodType {
    /** Authenticator app (RFC 6238 time-based one-time password). */
    const val TOTP = "totp"

    /** Authenticator code as spelled in a login challenge. */
    const val CHALLENGE_TOTP = "Totp"
}

/** States of a hosted identity-document verification session. */
object IdentityVerificationStatus {
    /** Capture or provider processing is pending. */
    const val PENDING = "Pending"

    /** The account must decide the provider's review. Signing may continue meanwhile. */
    const val IN_REVIEW = "InReview"

    /** The identity was approved. */
    const val APPROVED = "Approved"

    /** The provider declined the verification; a new signing process is required. */
    const val DECLINED = "Declined"

    /** The capture link expired before submission; a replacement session may be opened. */
    const val EXPIRED = "Expired"

    /** Capture was abandoned; a new signing process is required. */
    const val ABANDONED = "Abandoned"
}

/** Account decisions accepted by the identity-review endpoint. */
object IdentityReviewDecision {
    /** Approve the identity and permit certification once every signer has signed. */
    const val APPROVED = "Approved"

    /** Reject the identity and cancel the document, notifying signers and copy receivers. */
    const val REJECTED = "Rejected"
}

/** Evidence names available only while an identity review is open. */
object IdentityReviewImage {
    /** Front of the identity document. */
    const val DOCUMENT_FRONT = "document_front"

    /** Back of the identity document. */
    const val DOCUMENT_BACK = "document_back"

    /** Digital identity document PDF. */
    const val DOCUMENT_PDF = "document_pdf"

    /** Captured face photograph. */
    const val FACE = "face"

    /** Every evidence name accepted by the API. */
    val ALL = setOf(DOCUMENT_FRONT, DOCUMENT_BACK, DOCUMENT_PDF, FACE)
}

/** Contract lifecycle status values. */
object ContractStatus {
    /** Terms being prepared. */
    const val DRAFT = "draft"

    /** Contract currently in force. */
    const val ACTIVE = "active"

    /** Contract ended without renewal. */
    const val EXPIRED = "expired"

    /** Contract explicitly closed. */
    const val TERMINATED = "terminated"

    /** Every supported wire value. */
    val ALL = setOf(DRAFT, ACTIVE, EXPIRED, TERMINATED)
}

/** Kinds of signed instruments linked to a contract. */
object ContractRelationType {
    /** Changes the allowed contract terms. */
    const val AMENDMENT = "amendment"

    /** Changes only the end date and value. */
    const val RENEWAL = "renewal"

    /** Closes the contract on its effective end date. */
    const val TERMINATION = "termination"

    /** Every supported wire value. */
    val ALL = setOf(AMENDMENT, RENEWAL, TERMINATION)
}

/** Application state of a linked instrument. */
object ContractAmendmentStatus {
    /** Waiting for certification, entitlement or preceding instruments. */
    const val PENDING = "pending"

    /** The delta has been applied; the link is read-only. */
    const val APPLIED = "applied"

    /** Every supported wire value. */
    val ALL = setOf(PENDING, APPLIED)
}

/** Template role assignment types. */
object TemplateRoleType {
    /** Fields filled before generating the document; omit from signers. */
    const val EDITOR = "Editor"

    /** Person required to sign the generated document. */
    const val SIGNER = "Signer"

    /** Recipient of the completed document; signing settings are ignored. */
    const val COPY_RECEIVER = "CopyReceiver"

    /** Every supported wire value. */
    val ALL = setOf(EDITOR, SIGNER, COPY_RECEIVER)
}

/** Kinds of webhook delivery attempts. */
object WebhookAttemptKind {
    /** Automatic delivery or retry. */
    const val SCHEDULED = "scheduled"

    /** Recovery probe for a held endpoint. */
    const val PROBE = "probe"

    /** Explicit delivery retry. */
    const val MANUAL = "manual"

    /** Every supported wire value. */
    val ALL = setOf(SCHEDULED, PROBE, MANUAL)
}

/** Nullable contract fields that can be explicitly cleared in a partial update. */
enum class ContractField(internal val wireValue: String) {
    /** Send JSON null for `counterparty_name`; see the update request for amendment semantics. */
    COUNTERPARTY_NAME("counterparty_name"),

    /** Send JSON null for `counterparty_taxpayer_id`; see the update request for amendment semantics. */
    COUNTERPARTY_TAXPAYER_ID("counterparty_taxpayer_id"),

    /** Send JSON null for `value`; see the update request for amendment semantics. */
    VALUE("value"),

    /** Send JSON null for `currency`; see the update request for amendment semantics. */
    CURRENCY("currency"),

    /** Send JSON null for `start_date`; see the update request for amendment semantics. */
    START_DATE("start_date"),

    /** Send JSON null for `end_date`; see the update request for amendment semantics. */
    END_DATE("end_date"),

    /** Send JSON null for `auto_renew`; see the update request for amendment semantics. */
    AUTO_RENEW("auto_renew"),

    /** Send JSON null for `renewal_term_months`; see the update request for amendment semantics. */
    RENEWAL_TERM_MONTHS("renewal_term_months"),

    /** Send JSON null for `notice_period_days`; see the update request for amendment semantics. */
    NOTICE_PERIOD_DAYS("notice_period_days"),

    /** Send JSON null for `owner_id`; see the update request for amendment semantics. */
    OWNER_ID("owner_id"),

    /** Send JSON null for `metadata`; see the update request for amendment semantics. */
    METADATA("metadata"),

    /** Send JSON null for `external_references`; see the update request for amendment semantics. */
    EXTERNAL_REFERENCES("external_references"),

    /** Send JSON null for `parent_document_id`; see the update request for amendment semantics. */
    PARENT_DOCUMENT_ID("parent_document_id"),

    /** Send JSON null for `updated_at`; see the update request for amendment semantics. */
    UPDATED_AT("updated_at"),
}

/** Notification event codes for workspace policy and personal preferences. */
object NotificationEvent {
    /** Document Completed notification. */
    const val DOCUMENT_COMPLETED = "DocumentCompleted"

    /** Signer Declined notification. */
    const val SIGNER_DECLINED = "SignerDeclined"

    /** Document Cancelled notification. */
    const val DOCUMENT_CANCELLED = "DocumentCancelled"

    /** Document About To Expire notification. */
    const val DOCUMENT_ABOUT_TO_EXPIRE = "DocumentAboutToExpire"

    /** Document Expired notification. */
    const val DOCUMENT_EXPIRED = "DocumentExpired"

    /** Document Expiration Reset notification. */
    const val DOCUMENT_EXPIRATION_RESET = "DocumentExpirationReset"

    /** Document Processing Failed notification. */
    const val DOCUMENT_PROCESSING_FAILED = "DocumentProcessingFailed"

    /** Template Processing Failed notification. */
    const val TEMPLATE_PROCESSING_FAILED = "TemplateProcessingFailed"

    /** An invitation email could not be delivered. Available for email and workspace policy only. */
    const val SIGNER_EMAIL_FAILED = "SignerEmailFailed"

    /** Signer Whatsapp Failed notification. */
    const val SIGNER_WHATSAPP_FAILED = "SignerWhatsappFailed"

    /** Contract Renewal Notice notification. */
    const val CONTRACT_RENEWAL_NOTICE = "ContractRenewalNotice"

    /** Contract Expiring notification. */
    const val CONTRACT_EXPIRING = "ContractExpiring"

    /** Contract Expired notification. */
    const val CONTRACT_EXPIRED = "ContractExpired"

    /** Contract Renewed notification. */
    const val CONTRACT_RENEWED = "ContractRenewed"

    /** Signer Viewed notification. */
    const val SIGNER_VIEWED = "SignerViewed"

    /** Signer Signed notification. */
    const val SIGNER_SIGNED = "SignerSigned"

    /** Signer Identity Review Required notification. */
    const val SIGNER_IDENTITY_REVIEW_REQUIRED = "SignerIdentityReviewRequired"

    /** Every workspace policy event. */
    val ALL = setOf(DOCUMENT_COMPLETED, SIGNER_DECLINED, DOCUMENT_CANCELLED, DOCUMENT_ABOUT_TO_EXPIRE, DOCUMENT_EXPIRED, DOCUMENT_EXPIRATION_RESET, DOCUMENT_PROCESSING_FAILED, TEMPLATE_PROCESSING_FAILED, SIGNER_EMAIL_FAILED, SIGNER_WHATSAPP_FAILED, CONTRACT_RENEWAL_NOTICE, CONTRACT_EXPIRING, CONTRACT_EXPIRED, CONTRACT_RENEWED, SIGNER_VIEWED, SIGNER_SIGNED, SIGNER_IDENTITY_REVIEW_REQUIRED)

    /** Events available as personal push preferences. */
    val PUSH = setOf(SIGNER_VIEWED, SIGNER_SIGNED, DOCUMENT_COMPLETED, SIGNER_DECLINED, DOCUMENT_ABOUT_TO_EXPIRE, DOCUMENT_EXPIRED, SIGNER_IDENTITY_REVIEW_REQUIRED, SIGNER_WHATSAPP_FAILED)
}

/** Filters based on the states of an envelope's documents. */
object EnvelopeStatusFilter {
    /** At least one document is still open. */
    const val OPEN = "open"

    /** Every document is closed. */
    const val CLOSED = "closed"

    /** Every supported filter. */
    val ALL = setOf(OPEN, CLOSED)
}

/** Optional document projections. */
object DocumentExpansion {
    /** Document search projection. */
    const val AWAITING_CERTIFICATION = "awaiting_certification"

    /** Signing page projection. */
    const val REQUIRE_SCROLL_TO_END = "require_scroll_to_end"

    /** Workspace-only envelope identifier. */
    const val ENVELOPE_ID = "envelope_id"

    /** Envelope identifier and title. */
    const val ENVELOPE = "envelope"

    /** Expansions supported by document details. */
    val ALL = setOf(ENVELOPE_ID, ENVELOPE)
}

/** Sender-declared signing capacities printed on the certificate page. */
object SignerCapacity {
    /** Sign capacity. */
    const val SIGN = "Sign"

    /** Approve capacity. */
    const val APPROVE = "Approve"

    /** Acknowledge capacity. */
    const val ACKNOWLEDGE = "Acknowledge"

    /** Party capacity. */
    const val PARTY = "Party"

    /** Witness capacity. */
    const val WITNESS = "Witness"

    /** Intervening capacity. */
    const val INTERVENING = "Intervening"

    /** Receipt capacity. */
    const val RECEIPT = "Receipt"

    /** Issuer Endorser Guarantor capacity. */
    const val ISSUER_ENDORSER_GUARANTOR = "IssuerEndorserGuarantor"

    /** Issuer Endorser Guarantor Surety capacity. */
    const val ISSUER_ENDORSER_GUARANTOR_SURETY = "IssuerEndorserGuarantorSurety"

    /** Surety capacity. */
    const val SURETY = "Surety"

    /** Party Surety capacity. */
    const val PARTY_SURETY = "PartySurety"

    /** Joint Debtor capacity. */
    const val JOINT_DEBTOR = "JointDebtor"

    /** Party Joint Debtor capacity. */
    const val PARTY_JOINT_DEBTOR = "PartyJointDebtor"

    /** Contracting Party capacity. */
    const val CONTRACTING_PARTY = "ContractingParty"

    /** Contracted Party capacity. */
    const val CONTRACTED_PARTY = "ContractedParty"

    /** Landlord capacity. */
    const val LANDLORD = "Landlord"

    /** Tenant capacity. */
    const val TENANT = "Tenant"

    /** Buyer capacity. */
    const val BUYER = "Buyer"

    /** Seller capacity. */
    const val SELLER = "Seller"

    /** Attorney In Fact capacity. */
    const val ATTORNEY_IN_FACT = "AttorneyInFact"

    /** Legal Representative capacity. */
    const val LEGAL_REPRESENTATIVE = "LegalRepresentative"

    /** Employer capacity. */
    const val EMPLOYER = "Employer"

    /** Employee capacity. */
    const val EMPLOYEE = "Employee"

    /** Every supported capacity; omitted capacity means [SIGN]. */
    val ALL =
        setOf(
            SIGN,
            APPROVE,
            ACKNOWLEDGE,
            PARTY,
            WITNESS,
            INTERVENING,
            RECEIPT,
            ISSUER_ENDORSER_GUARANTOR,
            ISSUER_ENDORSER_GUARANTOR_SURETY,
            SURETY,
            PARTY_SURETY,
            JOINT_DEBTOR,
            PARTY_JOINT_DEBTOR,
            CONTRACTING_PARTY,
            CONTRACTED_PARTY,
            LANDLORD,
            TENANT,
            BUYER,
            SELLER,
            ATTORNEY_IN_FACT,
            LEGAL_REPRESENTATIVE,
            EMPLOYER,
            EMPLOYEE,
        )
}

/** States of a scheduled assignment or envelope. */
object ScheduledSendStatus {
    /** Pending state or kind. */
    const val PENDING = "pending"

    /** Processing state or kind. */
    const val PROCESSING = "processing"

    /** Sent state or kind. */
    const val SENT = "sent"

    /** Cancelled state or kind. */
    const val CANCELLED = "cancelled"

    /** Failed state or kind. */
    const val FAILED = "failed"
}

/** Kinds of scheduled requests. */
object ScheduledSendType {
    /** Assignment state or kind. */
    const val ASSIGNMENT = "assignment"

    /** Envelope state or kind. */
    const val ENVELOPE = "envelope"
}

/** Access to the documents and envelopes of a team. */
object TeamVisibility {
    /** All team members and owners. */
    const val TEAM = "team"

    /** Only the sender and owners. */
    const val SENDER = "sender"
}

/** Supported message languages. */
object MessageLanguage {
    /** Brazilian Portuguese. */
    const val PORTUGUESE = "pt-BR"

    /** English. */
    const val ENGLISH = "en"
}

/** Subscription kinds returned by workspace usage. */
object SubscriptionType {
    /** Standard subscription. */
    const val PLAN = "plan"

    /** Enterprise contract. */
    const val CUSTOM_CONTRACT = "custom_contract"
}

/** Workspace retention periods measured from document completion. */
object RetentionPeriod {
    /** Three months. */
    const val THREE_MONTHS = "P3M"

    /** Six months. */
    const val SIX_MONTHS = "P6M"

    /** One year. */
    const val ONE_YEAR = "P12M"

    /** Two years. */
    const val TWO_YEARS = "P24M"

    /** Five years. */
    const val FIVE_YEARS = "P60M"

    /** Accepted non-null periods. */
    val ALL = setOf(THREE_MONTHS, SIX_MONTHS, ONE_YEAR, TWO_YEARS, FIVE_YEARS)
}

/** Pick-one field definition and display values. */
object ChoiceField {
    /** Pick-one field type. */
    const val TYPE = "choice"

    /** Dropdown list. */
    const val MENU = "menu"

    /** One button per option. */
    const val RADIO = "radio"
}

/** Role returned by the participant workflow. */
object ParticipantRole {
    /** Participant who signs the document. */
    const val SIGNER = "signer"

    /** Participant who must approve or decline before signing begins. */
    const val APPROVER = "approver"
}

/** Template lifecycle values accepted by the template list status filter. */
object TemplateStatus {
    /** Initial template record. */
    const val NEW = "New"

    /** File transfer in progress. */
    const val UPLOADING = "Uploading"

    /** File stored and awaiting processing. */
    const val UPLOADED = "Uploaded"

    /** Pages are being processed. */
    const val PROCESSING = "Processing"

    /** Template available for document creation. */
    const val READY = "Ready"

    /** Processing failed. */
    const val FAILED = "Failed"
}

package com.assinafy.sdk.request

import com.assinafy.sdk.AssignmentMethod
import com.google.gson.annotations.SerializedName
import java.math.BigDecimal

/**
 * Rectangle and optional text styling used to place a collect field on a 150-DPI page image.
 *
 * @property left Horizontal position in pixels from the page's left edge.
 * @property top Vertical position in pixels from the page's top edge.
 * @property width Positive field width in pixels.
 * @property height Positive field height in pixels.
 * @property fontSize Positive rendered text size.
 * @property fontFamily Optional font-family name.
 * @property backgroundColor Optional field background color accepted by the API.
 */
data class DisplaySettings(
    @SerializedName("left") val left: Float,
    @SerializedName("top") val top: Float,
    @SerializedName("width") val width: Float,
    @SerializedName("height") val height: Float,
    @SerializedName("fontSize") val fontSize: Float,
    @SerializedName("fontFamily") val fontFamily: String? = null,
    @SerializedName("backgroundColor") val backgroundColor: String? = null,
)

/**
 * One signer field placed within a collect assignment page.
 *
 * @property signerId Existing signer responsible for the field.
 * @property fieldId Account field-definition identifier.
 * @property displaySettings Optional placement; required for visual fields that the signer edits.
 */
data class AssignmentFieldPlacement(
    @SerializedName("signer_id") val signerId: String,
    @SerializedName("field_id") val fieldId: String,
    @SerializedName("display_settings") val displaySettings: DisplaySettings? = null,
) {
    /** Signing capacity from [com.assinafy.sdk.SignerCapacity]. Reapply after data-class copy. */
    @SerializedName("sign_as")
    var signAs: String? = null

    /**
     * Name shown for this field on this document, up to 255 characters. Null keeps the definition's name.
     * Signature, initials and signature-date fields ignore it. Reapply after data-class copy.
     */
    @SerializedName("field_name")
    var fieldName: String? = null

    /**
     * Whether this document needs the field's value. Null keeps the definition's setting.
     * Signature, initials and signature-date fields are always required. Reapply after data-class copy.
     */
    @SerializedName("field_required")
    var fieldRequired: Boolean? = null
}

/**
 * One page and its field placements for a collect-method assignment.
 *
 * @property pageId Document page identifier from document details.
 * @property fields Fields placed on this page. A page may be empty when other pages contain every
 * required signer field.
 */
data class AssignmentEntry(
    @SerializedName("page_id") val pageId: String,
    @SerializedName("fields") val fields: List<AssignmentFieldPlacement>,
)

/**
 * Request for creating or estimating a virtual or collect assignment.
 *
 * @property method [AssignmentMethod.VIRTUAL] or [AssignmentMethod.COLLECT]. Digital-certificate
 * signers require [AssignmentMethod.VIRTUAL].
 * @property signers Required for virtual assignments and estimates. Collect creation can infer signers from fields.
 * @property message Optional message shown to signers.
 * @property expiresAt Optional ISO-8601 signature deadline.
 * @property copyReceivers Optional signer IDs for recipients who only receive a copy.
 * @property entries Page/field placements required for collect assignments and omitted for virtual assignments.
 * Every collect signer must own at least one field.
 * @property maxTotalCredits Maximum credits the server may spend; a higher price fails without charging.
 */
data class CreateAssignmentRequest(
    @SerializedName("method") val method: String = AssignmentMethod.VIRTUAL,
    @SerializedName("signers") val signers: List<SignerReference>,
    @SerializedName("message") val message: String? = null,
    @SerializedName("expires_at") val expiresAt: String? = null,
    @SerializedName("copy_receiver_ids") val copyReceivers: List<String>? = null,
    @SerializedName("entries") val entries: List<AssignmentEntry>? = null,
    @SerializedName("max_total_credits") val maxTotalCredits: BigDecimal? = null,
) {
    /** Optional Idempotency-Key for immediate creation only. Reapply after data-class copy. */
    @Transient
    var idempotencyKey: String? = null

    /** Allow eligible verified signers to transfer once on paid plans. Reapply after data-class copy. */
    @SerializedName("allow_handoff")
    var allowHandoff: Boolean? = null

    /** Paid-plan reviewers who must all approve before signing. Reapply after data-class copy. */
    @SerializedName("approvers")
    var approvers: List<ApproverReference>? = null

    /** Require a stored signature image for virtual signing. Certificate signers are exempt. Reapply after data-class copy. */
    @SerializedName("require_signature_image")
    var requireSignatureImage: Boolean? = null

    /** Hide the signers from each other on paid plans. Certificate signers are not supported. Reapply after data-class copy. */
    @SerializedName("hide_signers")
    var hideSigners: Boolean? = null

    /** Also hide how many signers there are. Requires [hideSigners]. Reapply after data-class copy. */
    @SerializedName("hide_signer_count")
    var hideSignerCount: Boolean? = null

    /** Whether every signer must scroll to the end before signing. Reapply after data-class copy. */
    @SerializedName("require_scroll_to_end")
    var requireScrollToEnd: Boolean? = null

    /**
     * Optional `daily` or `weekly` automatic email reminders. This property remains outside the
     * primary constructor so applications compiled against an earlier 2.x release keep linking;
     * data-class `copy` does not carry it, so reapply the value after copying.
     */
    var reminder: String? = null
}

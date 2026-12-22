package com.assinafy.sdk.request

import com.assinafy.sdk.VerificationMethod
import com.google.gson.annotations.SerializedName
import java.math.BigDecimal

/**
 * A workspace contact who must approve before signing begins.
 * @property id Contact ID, distinct from every signer and other approver.
 * @property verificationMethod Email or Whatsapp, also used for the invitation.
 */
data class ApproverReference(
    @SerializedName("id") val id: String,
    @SerializedName("verification_method") val verificationMethod: String = VerificationMethod.EMAIL,
)

/**
 * Sender replacement of a pending signer across the entire previewed scope.
 * @property documentIds Pending document IDs in the exact order returned by the preview.
 * @property signerId Different existing workspace contact who will sign.
 * @property reason Explanation of up to 255 Unicode characters.
 * @property maxTotalCredits Optional nonnegative ceiling for the new invitation.
 */
data class ReplaceSignerRequest(
    @SerializedName("document_ids") val documentIds: List<String>,
    @SerializedName("signer_id") val signerId: String,
    @SerializedName("reason") val reason: String,
    @SerializedName("max_total_credits") val maxTotalCredits: BigDecimal? = null,
)

/**
 * One-time transfer by a verified signer to a new recipient. Supply the previewed channels.
 * @property documentIds Pending document IDs in the order returned by the workflow.
 * @property fullName New recipient's full name.
 * @property reason Explanation of up to 255 Unicode characters.
 * @property email New recipient's email address for Email delivery.
 * @property whatsappPhoneNumber New recipient's phone number for Whatsapp delivery.
 */
data class HandoffRequest(
    @SerializedName("document_ids") val documentIds: List<String>,
    @SerializedName("full_name") val fullName: String,
    @SerializedName("reason") val reason: String,
    @SerializedName("email") val email: String? = null,
    @SerializedName("whatsapp_phone_number") val whatsappPhoneNumber: String? = null,
) {
    /** Keeps recipient and transfer details out of diagnostics. */
    override fun toString(): String = "HandoffRequest(***)"
}

package com.assinafy.sdk.request

import com.google.gson.annotations.SerializedName

/**
 * Null properties are omitted; an empty email, WhatsApp number or government ID clears that field.
 * Mutable signer fields accepted by `PUT /accounts/{accountId}/signers/{signerId}`.
 *
 * @property fullName Replacement full name.
 * @property email Replacement email address.
 * @property whatsappPhoneNumber Replacement WhatsApp number.
 * @property cpf Legacy CPF; sent as `government_id` when [governmentId] is null.
 * @property governmentId Current government-issued CPF or CNPJ identifier.
 */
data class UpdateSignerRequest(
    @SerializedName("full_name") val fullName: String? = null,
    @SerializedName("email") val email: String? = null,
    @SerializedName("whatsapp_phone_number") val whatsappPhoneNumber: String? = null,
    @Deprecated("Use governmentId; cpf is retained for older deployments")
    @SerializedName("cpf") val cpf: String? = null,
    @SerializedName("government_id") val governmentId: String? = null,
) {
    /**
     * When replacing the email or WhatsApp number, stop the links already sent through that channel that
     * open the document without a code (certificate and identity verification). Resend to deliver new
     * links. Not allowed while clearing either contact. Reapply after data-class copy.
     */
    @SerializedName("cancel_previous_links")
    var cancelPreviousLinks: Boolean? = null
}

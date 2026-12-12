package com.assinafy.sdk.request

import com.assinafy.sdk.models.AccountIdentityAddress
import com.google.gson.annotations.SerializedName

/**
 * Workspace identity fields to save. Omitted values remain unchanged.
 * @property name Personal or trading name.
 * @property taxpayerId CPF or CNPJ, including alphanumeric CNPJs.
 * @property phoneNumber Contact phone number.
 * @property email Contact email.
 * @property municipalInscription Municipal registration.
 * @property stateInscription State registration.
 * @property company Registered company name.
 * @property address Workspace address.
 */
data class UpdateAccountIdentityRequest(
    @SerializedName("name") val name: String? = null,
    @SerializedName("taxpayer_id") val taxpayerId: String? = null,
    @SerializedName("phone_number") val phoneNumber: String? = null,
    @SerializedName("email") val email: String? = null,
    @SerializedName("municipal_inscription") val municipalInscription: String? = null,
    @SerializedName("state_inscription") val stateInscription: String? = null,
    @SerializedName("company") val company: String? = null,
    @SerializedName("address") val address: AccountIdentityAddress? = null,
) {
    /** Omits personal and billing information. */
    override fun toString(): String = "UpdateAccountIdentityRequest(***)"
}

package com.assinafy.sdk.models

import com.google.gson.annotations.SerializedName

/**
 * Workspace address. Fields are null before the first save.
 * @property line1 Street name.
 * @property line2 Additional address details.
 * @property houseNumber Street number.
 * @property neighborhood Neighborhood.
 * @property city City.
 * @property state State.
 * @property postalCode Postal code.
 */
data class AccountIdentityAddress(
    @SerializedName("line1") val line1: String? = null,
    @SerializedName("line2") val line2: String? = null,
    @SerializedName("house_number") val houseNumber: String? = null,
    @SerializedName("neighborhood") val neighborhood: String? = null,
    @SerializedName("city") val city: String? = null,
    @SerializedName("state") val state: String? = null,
    @SerializedName("postal_code") val postalCode: String? = null,
) {
    /** Omits personal and billing information. */
    override fun toString(): String = "AccountIdentityAddress(***)"
}

/**
 * Owner-managed identity. All fields may be null before registration.
 * @property id Identity identifier.
 * @property name Personal or trading name.
 * @property taxpayerId CPF or CNPJ, including alphanumeric CNPJs.
 * @property phoneNumber Contact phone number.
 * @property email Contact email.
 * @property municipalInscription Municipal registration.
 * @property stateInscription State registration.
 * @property company Registered company name.
 * @property address Workspace address.
 * @property createdAt ISO 8601 creation time.
 * @property updatedAt ISO 8601 last update.
 */
data class AccountIdentity(
    @SerializedName("id") val id: String? = null,
    @SerializedName("name") val name: String? = null,
    @SerializedName("taxpayer_id") val taxpayerId: String? = null,
    @SerializedName("phone_number") val phoneNumber: String? = null,
    @SerializedName("email") val email: String? = null,
    @SerializedName("municipal_inscription") val municipalInscription: String? = null,
    @SerializedName("state_inscription") val stateInscription: String? = null,
    @SerializedName("company") val company: String? = null,
    @SerializedName("address") val address: AccountIdentityAddress? = null,
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("updated_at") val updatedAt: String? = null,
) {
    /** Resource discriminator when present. */
    @SerializedName("resource")
    val resource: String? = null

    /** Omits personal and billing information. */
    override fun toString(): String = "AccountIdentity(***)"
}

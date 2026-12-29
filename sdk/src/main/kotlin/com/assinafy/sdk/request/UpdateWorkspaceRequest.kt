package com.assinafy.sdk.request

import com.google.gson.annotations.SerializedName

/**
 * Partial body for `PUT /accounts/{accountId}`; omitted properties remain unchanged.
 *
 * @property name Replacement account display name.
 * @property primaryColor Primary branding color as six hexadecimal characters without `#`.
 * @property secondaryColor Secondary branding color as six hexadecimal characters without `#`.
 * @property notificationSenderType Replacement sender identity, `User` or `Account`.
 */
data class UpdateWorkspaceRequest(
    @SerializedName("name") val name: String? = null,
    @SerializedName("primary_color") val primaryColor: String? = null,
    @SerializedName("secondary_color") val secondaryColor: String? = null,
    @SerializedName("notification_sender_type") val notificationSenderType: String? = null,
) {
    /** Whether members must enable MFA for first-party logins. */
    @SerializedName("require_mfa")
    var requireMfa: Boolean? = null

    /** Sends `"primary_color": null` to remove the color. Reapply after data-class copy. */
    @Transient
    var clearPrimaryColor: Boolean = false

    /** Sends `"secondary_color": null` to remove the color. Reapply after data-class copy. */
    @Transient
    var clearSecondaryColor: Boolean = false
}

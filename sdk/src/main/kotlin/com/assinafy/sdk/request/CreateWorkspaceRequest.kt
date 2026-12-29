package com.assinafy.sdk.request

import com.google.gson.annotations.SerializedName

/**
 * Body for `POST /accounts`.
 *
 * @property name Required account display name.
 * @property primaryColor Primary branding color as six hexadecimal characters without `#`.
 * @property secondaryColor Secondary branding color as six hexadecimal characters without `#`.
 * @property notificationSenderType Notification sender identity, `User` or `Account`.
 */
data class CreateWorkspaceRequest(
    @SerializedName("name") val name: String,
    @SerializedName("primary_color") val primaryColor: String? = null,
    @SerializedName("secondary_color") val secondaryColor: String? = null,
    @SerializedName("notification_sender_type") val notificationSenderType: String? = null,
) {
    /** Optional unique key, sent as the `Idempotency-Key` header and never in the body. Reapply after data-class copy. */
    @Transient
    var idempotencyKey: String? = null
}

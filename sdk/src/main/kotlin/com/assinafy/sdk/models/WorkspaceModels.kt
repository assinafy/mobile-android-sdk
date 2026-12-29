package com.assinafy.sdk.models

import com.google.gson.annotations.SerializedName

/**
 * An Assinafy account, also called a workspace by this SDK.
 *
 * @property resource API resource discriminator.
 * @property id Stable account identifier.
 * @property name Account display name.
 * @property primaryColor Primary branding color as six hexadecimal characters without `#`.
 * @property secondaryColor Secondary branding color as six hexadecimal characters without `#`.
 * @property notificationSenderType Sender identity used for account notifications.
 * @property isDeleteAllowed Whether the authenticated user may delete the account when included.
 * @property roles Authenticated user's roles when included by the endpoint projection.
 * @property createdAt ISO-8601 creation timestamp.
 * @property limits Current plan limits returned by the API.
 * @property signingFeatures Current subscription features, only when explicitly expanded.
 */
data class Workspace(
    @SerializedName("resource") val resource: String? = null,
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String,
    @SerializedName("primary_color") val primaryColor: String? = null,
    @SerializedName("secondary_color") val secondaryColor: String? = null,
    @SerializedName("notification_sender_type") val notificationSenderType: String? = null,
    @SerializedName("is_delete_allowed") val isDeleteAllowed: Boolean? = null,
    @SerializedName("roles") val roles: List<String>? = null,
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("limits") val limits: WorkspaceLimits? = null,
    @SerializedName("signing_features") val signingFeatures: SigningFeatures? = null,
) {
    /** Whether members must enable MFA for first-party logins. */
    @SerializedName("require_mfa")
    val requireMfa: Boolean? = null
}

/** List and single-account endpoints return the same account shape. */
typealias WorkspaceListItem = Workspace

/**
 * An account's branding theme (`GET /accounts/{accountId}/theme`).
 *
 * @property accountName Account name presented with the theme.
 * @property primaryColor Hex color without a leading `#` (e.g. `2072b9`).
 * @property secondaryColor Optional secondary hex color without a leading `#`.
 * @property logo URL to the account logo, or `null` when no logo is set. Fetch the bytes with
 *   [com.assinafy.sdk.resources.WorkspaceResource.getLogo].
 */
data class AccountTheme(
    @SerializedName("account_name") val accountName: String? = null,
    @SerializedName("primary_color") val primaryColor: String? = null,
    @SerializedName("secondary_color") val secondaryColor: String? = null,
    @SerializedName("logo") val logo: String? = null,
)

/**
 * Workspace plan limits.
 * @property webhookEndpoints Maximum webhook endpoints the workspace can register.
 */
data class WorkspaceLimits(
    @SerializedName("webhook_endpoints") val webhookEndpoints: Int? = null,
)

/**
 * Current workspace signing entitlements; balances and operation-specific rules still apply.
 * @property digitalCertificate ICP-Brasil certificate signing.
 * @property identityDocumentFaceMatch ID document and face verification.
 * @property whatsappNotification WhatsApp invitations and OTP verification.
 * @property verificationBypass Workspace bypass entitlement; false when the API omits it.
 * @property embed Embedded signing and origin management.
 */
data class SigningFeatures(
    @SerializedName("DigitalCertificate") val digitalCertificate: Boolean,
    @SerializedName("VerificationIdDocumentFaceMatchBasic") val identityDocumentFaceMatch: Boolean,
    @SerializedName("WhatsappNotification") val whatsappNotification: Boolean,
    @SerializedName("VerificationBypass") val verificationBypass: Boolean,
    @SerializedName("Embed") val embed: Boolean,
) {
    /** Whether this plan supports teams. */
    @SerializedName("Teams")
    val teams: Boolean? = null
}

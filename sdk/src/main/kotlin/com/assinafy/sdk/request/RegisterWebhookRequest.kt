package com.assinafy.sdk.request

import com.assinafy.sdk.WebhookEvent
import com.google.gson.annotations.SerializedName

/**
 * Request to register/replace the account's webhook subscription.
 *
 * @property url HTTPS endpoint that receives event POSTs. An HTTP URL is accepted only when it is already registered.
 * @property email Contact email for delivery notifications.
 * @property events Event ids to subscribe to (see [WebhookEvent]). `null` selects [DEFAULT_EVENTS];
 *   an explicit empty list is sent unchanged.
 * @property isActive Whether the subscription is active on registration.
 */
data class RegisterWebhookRequest(
    @SerializedName("url") val url: String,
    @SerializedName("email") val email: String,
    @SerializedName("events") val events: List<String>? = null,
    @SerializedName("is_active") val isActive: Boolean = true,
) {
    /** Returns request diagnostics without exposing URL query credentials. */
    override fun toString(): String =
        "RegisterWebhookRequest(url=***, email=$email, events=$events, isActive=$isActive)"

    /** Standard event selection used when a registration does not provide one. */
    companion object {
        /** Default subscription used when [events] is null. */
        val DEFAULT_EVENTS: List<String> = listOf(
            WebhookEvent.DOCUMENT_READY,
            WebhookEvent.DOCUMENT_PREPARED,
            WebhookEvent.SIGNER_SIGNED_DOCUMENT,
            WebhookEvent.SIGNER_REJECTED_DOCUMENT,
            WebhookEvent.DOCUMENT_PROCESSING_FAILED,
        )
    }
}

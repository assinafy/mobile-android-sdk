package com.assinafy.sdk.models

import com.google.gson.annotations.SerializedName
import java.math.BigDecimal

/**
 * Current participant's signing or review permissions.
 * @property role Participant role from [com.assinafy.sdk.ParticipantRole].
 * @property handoff Pending transfer scope, or null when the participant cannot transfer.
 */
data class SigningWorkflow(
    @SerializedName("role") val role: String,
    @SerializedName("handoff") val handoff: ReplacementPreview? = null,
)

/**
 * The pending signatures that must move together.
 * @property documents Documents in the order required for the transfer.
 * @property channels Required contact channels from [com.assinafy.sdk.NotificationMethod].
 * @property credits Invitation credits quoted to the sender. A signer preview reports zero.
 */
data class ReplacementPreview(
    @SerializedName("documents") val documents: List<PendingDocument>,
    @SerializedName("channels") val channels: List<String>,
    @SerializedName("credits") val credits: BigDecimal,
)

/**
 * One document affected by a signer change.
 * @property id Document identifier to send back in the same position.
 * @property name Title to present before confirming the change.
 */
data class PendingDocument(
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String,
)

package com.assinafy.sdk.models

import com.google.gson.annotations.SerializedName

/**
 * Workspace retention policy for finished documents.
 * @property period ISO month period from [com.assinafy.sdk.RetentionPeriod], or null when disabled.
 */
data class DocumentRetentionSetting(
    @SerializedName("period") val period: String?,
)

/**
 * An owner's view of a document's retention state.
 * @property deletesOn Announced hiding date (YYYY-MM-DD), or null if none.
 * @property kept Whether retention can no longer hide this document.
 */
data class DocumentRetention(
    @SerializedName("deletes_on") val deletesOn: String?,
    @SerializedName("kept") val kept: Boolean,
)

/**
 * A document hidden by retention and still eligible for restoration.
 * @property id Document identifier.
 * @property name Stored name, if present.
 * @property hiddenOn Date hidden (YYYY-MM-DD).
 * @property erasesOn Scheduled erasure date (YYYY-MM-DD). Erasure waits while the plan is ineligible.
 */
data class HiddenDocument(
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String?,
    @SerializedName("hidden_on") val hiddenOn: String,
    @SerializedName("erases_on") val erasesOn: String,
)

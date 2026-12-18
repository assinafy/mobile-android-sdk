package com.assinafy.sdk.models

import com.google.gson.annotations.SerializedName

/**
 * A workspace-scoped label that can be attached to documents and templates.
 *
 * When returned inline on a document or template (under `tags`), only [id], [name], and [color]
 * are populated; the timestamps are present on the dedicated tag endpoints.
 *
 * @property resource API resource discriminator.
 * @property id Stable tag identifier used by document tag endpoints and list filters.
 * @property name Workspace-unique display name.
 * @property color Optional six-digit hexadecimal color.
 * @property createdAt ISO-8601 creation timestamp.
 * @property updatedAt ISO-8601 last-update timestamp.
 */
data class Tag(
    @SerializedName("resource") val resource: String? = null,
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String,
    @SerializedName("color") val color: String? = null,
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("updated_at") val updatedAt: String? = null,
) {
    /** Whether the tag is used when expanded. */
    @SerializedName("in_use")
    val inUse: Boolean? = null

    /** Tagged document count when expanded. */
    @SerializedName("documents_count")
    val documentsCount: Int? = null

    /** Tagged template count when expanded. */
    @SerializedName("templates_count")
    val templatesCount: Int? = null

    /** Count of templates applying the tag by default when expanded. */
    @SerializedName("default_for_templates_count")
    val defaultForTemplatesCount: Int? = null
}

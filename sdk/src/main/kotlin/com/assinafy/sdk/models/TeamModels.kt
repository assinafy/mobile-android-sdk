package com.assinafy.sdk.models

import com.google.gson.annotations.SerializedName

/**
 * Workspace team. Owners retain access regardless of visibility.
 * @property id Team identifier.
 * @property name Team name.
 * @property visibility Access policy from [com.assinafy.sdk.TeamVisibility].
 * @property memberIds Workspace member identifiers.
 * @property createdAt ISO 8601 creation timestamp.
 * @property updatedAt ISO 8601 last update.
 */
data class Team(
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String,
    @SerializedName("visibility") val visibility: String,
    @SerializedName("member_ids") val memberIds: List<String>,
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("updated_at") val updatedAt: String? = null,
) {
    /** Resource discriminator when present. */
    @SerializedName("resource")
    val resource: String? = null
}

/**
 * An integration grant and its team access.
 * @property id Grant identifier.
 * @property client Integration name, when available.
 * @property workspaceWide Whether the grant can see every team.
 */
data class TeamGrant(
    @SerializedName("id") val id: String,
    @SerializedName("client") val client: String? = null,
    @SerializedName("workspace_wide") val workspaceWide: Boolean,
)

/**
 * Workspace access flags. These contain no key or token material.
 * @property userId Member identifier, included when adding members.
 * @property apiKey Whether the member’s API key sees every team.
 * @property oauthGrants Active grants for this workspace.
 */
data class TeamCredentialReach(
    @SerializedName("user_id") val userId: String? = null,
    @SerializedName("api_key") val apiKey: Boolean,
    @SerializedName("oauth_grants") val oauthGrants: List<TeamGrant>,
)

/**
 * Result of adding members to a team.
 * @property team Updated membership.
 * @property credentials Member access flags, empty for OAuth callers.
 */
data class TeamMembers(
    @SerializedName("team") val team: Team,
    @SerializedName("credentials") val credentials: List<TeamCredentialReach>,
)

/**
 * Counts returned by a bulk team move.
 * @property documents Number of documents moved.
 * @property envelopes Number of envelopes moved.
 */
data class TeamMove(
    @SerializedName("documents") val documents: Int,
    @SerializedName("envelopes") val envelopes: Int,
) {
    /** Number of templates moved, when reported. */
    @SerializedName("templates")
    val templates: Int? = null
}

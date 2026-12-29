package com.assinafy.sdk.resources

import com.assinafy.sdk.Logger
import com.assinafy.sdk.TeamVisibility
import com.assinafy.sdk.exceptions.AssinafyException
import com.assinafy.sdk.exceptions.ValidationException
import com.assinafy.sdk.http.ApiHttpClient
import com.assinafy.sdk.models.DocumentDetails
import com.assinafy.sdk.models.DocumentEnvelope
import com.assinafy.sdk.models.Team
import com.assinafy.sdk.models.TeamCredentialReach
import com.assinafy.sdk.models.TeamMembers
import com.assinafy.sdk.models.TeamMove
import com.assinafy.sdk.models.Template
import com.assinafy.sdk.util.ApiValidator

/** Team access, membership and filing. Unfiled documents are visible across the workspace. */
class TeamResource internal constructor(
    http: ApiHttpClient,
    defaultAccountId: String?,
    logger: Logger,
) : BaseResource(http, defaultAccountId, logger) {

    /**
     * Lists teams by name. OAuth requires `teams:read`.
     *
     * Wire operation: `GET /v1/accounts/{accountId}/teams`.
     *
     * Request body: none.
     *
     * Response 200 `data`
     *
     * ```json
     * [
     *   {
     *     "id": "team-1",
     *     "name": "Legal",
     *     "visibility": "sender",
     *     "member_ids": [
     *       "member-1"
     *     ],
     *     "created_at": "2026-01-01T00:00:00Z",
     *     "updated_at": "2026-01-02T00:00:00Z"
     *   }
     * ]
     * ```
     */
    suspend fun list(accountId: String? = null): List<Team> =
        callList("Failed to list teams", Team::class.java) { http.get(teamsPath(accountId)) }.data

    /**
     * Creates a team as an owner with `teams:write`. Names allow 1–64 characters. Visibility defaults to `team`.
     *
     * Wire operation: `POST /v1/accounts/{accountId}/teams`.
     *
     * Request body
     *
     * ```json
     * {
     *   "name": "Legal",
     *   "visibility": "sender"
     * }
     * ```
     *
     * Response 200 `data`
     *
     * ```json
     * {
     *   "id": "team-1",
     *   "name": "Legal",
     *   "visibility": "sender",
     *   "member_ids": [],
     *   "created_at": "2026-01-01T00:00:00Z",
     *   "updated_at": "2026-01-02T00:00:00Z"
     * }
     * ```
     */
    suspend fun create(name: String, visibility: String? = null, accountId: String? = null): Team =
        createTeam(name, visibility, null, accountId)

    /**
     * Creates a team with `POST /v1/accounts/{accountId}/teams` and an `Idempotency-Key` header.
     * A repeated explicit call with the same key after a lost response returns the first result; a
     * key still in progress answers 409 `IdempotencyKeyInUse`. The SDK never replays the request itself.
     *
     * Request body
     * ```json
     * {"name":"Legal","visibility":"team"}
     * ```
     * Response 200 `data`
     * ```json
     * {"id":"team-1","name":"Legal","visibility":"team","member_ids":[],
     *  "created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-01T00:00:00Z"}
     * ```
     *
     * @param name Team name, 1 to 64 characters.
     * @param visibility Optional visibility; null uses the API default.
     * @param idempotencyKey Unique printable ASCII key for this team.
     * @param accountId Account override; null uses the client's default account.
     * @return Created team.
     */
    suspend fun create(name: String, visibility: String?, idempotencyKey: String, accountId: String?): Team =
        createTeam(name, visibility, idempotencyKey, accountId)

    private suspend fun createTeam(name: String, visibility: String?, idempotencyKey: String?, accountId: String?): Team {
        ApiValidator.requireIdempotencyKey(idempotencyKey)
        return call("Failed to create team", Team::class.java) {
            http.postIdempotent(teamsPath(accountId), teamBody(name, visibility), idempotencyKey)
        }
    }

    /**
     * Changes the name or visibility as an owner with `teams:write`. Omit unchanged properties.
     *
     * Wire operation: `PUT /v1/accounts/{accountId}/teams/{teamId}`.
     *
     * Request body
     *
     * ```json
     * {
     *   "name": "Legal",
     *   "visibility": "sender"
     * }
     * ```
     *
     * Response 200 `data`
     *
     * ```json
     * {
     *   "id": "team-1",
     *   "name": "Legal",
     *   "visibility": "sender",
     *   "member_ids": [
     *     "member-1"
     *   ],
     *   "created_at": "2026-01-01T00:00:00Z",
     *   "updated_at": "2026-01-02T00:00:00Z"
     * }
     * ```
     */
    suspend fun update(
        teamId: String,
        name: String? = null,
        visibility: String? = null,
        accountId: String? = null,
    ): Team = call("Failed to update team", Team::class.java) {
        http.put(teamPath(teamId, accountId), teamBody(name, visibility))
    }

    /**
     * Deletes a team as an owner with `teams:write`. Omit the destination to refuse a nonempty team (409).
     * A destination sends `?team_id=team-2`. An explicit empty string sends `?team_id=` and makes all contents workspace-visible.
     *
     * Wire operation: `DELETE /v1/accounts/{accountId}/teams/{teamId}`.
     *
     * Request body: none.
     *
     * Response 200 `data`
     *
     * ```json
     * {
     *   "deleted": true
     * }
     * ```
     */
    suspend fun delete(teamId: String, destinationTeamId: String? = null, accountId: String? = null): Boolean {
        val destination = destinationTeamId?.let { if (it.isEmpty()) it else requireId(it, "Destination team ID") }
        val result = callMap("Failed to delete team") {
            http.delete(teamPath(teamId, accountId) + queryString("team_id" to destination))
        }
        return result["deleted"] as? Boolean ?: throw AssinafyException("Missing team deletion status")
    }

    /**
     * Moves the entire team as an owner with `teams:write`. Explicit null makes the contents visible to the workspace.
     * Scheduled sends keep their times.
     *
     * Wire operation: `PUT /v1/accounts/{accountId}/teams/{teamId}/move`.
     *
     * Request body
     *
     * ```json
     * {
     *   "team_id": null
     * }
     * ```
     *
     * Response 200 `data`
     *
     * ```json
     * {
     *   "documents": 2,
     *   "envelopes": 1,
     *   "templates": 1
     * }
     * ```
     */
    suspend fun moveAll(teamId: String, destinationTeamId: String?, accountId: String? = null): TeamMove =
        call("Failed to move team contents", TeamMove::class.java) {
            http.put(teamPath(teamId, accountId) + "/move", destinationBody(destinationTeamId))
        }

    /**
     * Adds workspace members as an owner with `teams:write`. OAuth callers receive an empty credentials list.
     *
     * Wire operation: `POST /v1/accounts/{accountId}/teams/{teamId}/members`.
     *
     * Request body
     *
     * ```json
     * {
     *   "user_ids": [
     *     "member-1"
     *   ]
     * }
     * ```
     *
     * Response 200 `data`
     *
     * ```json
     * {
     *   "team": {
     *     "id": "team-1",
     *     "name": "Legal",
     *     "visibility": "sender",
     *     "member_ids": [
     *       "member-1"
     *     ],
     *     "created_at": "2026-01-01T00:00:00Z",
     *     "updated_at": "2026-01-02T00:00:00Z"
     *   },
     *   "credentials": [
     *     {
     *       "user_id": "member-1",
     *       "api_key": false,
     *       "oauth_grants": [
     *         {
     *           "id": "grant-1",
     *           "client": "Integration",
     *           "workspace_wide": false
     *         }
     *       ]
     *     }
     *   ]
     * }
     * ```
     */
    suspend fun addMembers(teamId: String, userIds: List<String>, accountId: String? = null): TeamMembers =
        call("Failed to add team members", TeamMembers::class.java) {
            val ids = ApiValidator.distinctIds(userIds, "Member ID")
            http.post(teamPath(teamId, accountId) + "/members", toJson(mapOf("user_ids" to ids)))
        }

    /**
     * Removes a team member as an owner with `teams:write` and returns the updated team.
     *
     * Wire operation: `DELETE /v1/accounts/{accountId}/teams/{teamId}/members/{userId}`.
     *
     * Request body: none.
     *
     * Response 200 `data`
     *
     * ```json
     * {
     *   "id": "team-1",
     *   "name": "Legal",
     *   "visibility": "sender",
     *   "member_ids": [],
     *   "created_at": "2026-01-01T00:00:00Z",
     *   "updated_at": "2026-01-02T00:00:00Z"
     * }
     * ```
     */
    suspend fun removeMember(teamId: String, userId: String, accountId: String? = null): Team =
        call("Failed to remove team member", Team::class.java) {
            http.delete(teamPath(teamId, accountId) + "/members/" + pathSegment(requireId(userId, "Member ID")))
        }

    /**
     * Reads which credentials can see every team. Requires an owner using an API key or login token. OAuth apps receive 403.
     *
     * Wire operation: `GET /v1/accounts/{accountId}/members/{userId}/credentials`.
     *
     * Request body: none.
     *
     * Response 200 `data`
     *
     * ```json
     * {
     *   "api_key": false,
     *   "oauth_grants": [
     *     {
     *       "id": "grant-1",
     *       "client": "Integration",
     *       "workspace_wide": false
     *     }
     *   ]
     * }
     * ```
     */
    suspend fun getCredentialReach(userId: String, accountId: String? = null): TeamCredentialReach =
        call("Failed to read member access", TeamCredentialReach::class.java) {
            http.get(credentialsPath(userId, accountId))
        }

    /**
     * Changes only the specified access flags as an owner. OAuth apps receive 403. True grants access to every team
     * and requires the Teams feature. False restores member visibility. The API key flag survives key rotation.
     *
     * Wire operation: `PUT /v1/accounts/{accountId}/members/{userId}/credentials`.
     *
     * Request body
     *
     * ```json
     * {
     *   "api_key": false,
     *   "oauth_grants": {
     *     "grant-1": false
     *   }
     * }
     * ```
     *
     * Response 200 `data`
     *
     * ```json
     * {
     *   "api_key": false,
     *   "oauth_grants": [
     *     {
     *       "id": "grant-1",
     *       "client": "Integration",
     *       "workspace_wide": false
     *     }
     *   ]
     * }
     * ```
     */
    suspend fun updateCredentialReach(
        userId: String,
        apiKeyWorkspaceWide: Boolean? = null,
        oauthGrants: Map<String, Boolean>? = null,
        accountId: String? = null,
    ): TeamCredentialReach {
        if (apiKeyWorkspaceWide == null && oauthGrants.isNullOrEmpty()) throw ValidationException("Specify a credential to update")
        val grants = oauthGrants?.mapKeys { requireId(it.key, "Grant ID") }
        if (grants?.size != oauthGrants?.size) throw ValidationException("Grant IDs must be distinct")
        val body = toJson(mapOf("api_key" to apiKeyWorkspaceWide, "oauth_grants" to grants))
        return call("Failed to update member access", TeamCredentialReach::class.java) {
            http.put(credentialsPath(userId, accountId), body)
        }
    }

    /**
     * Moves a document as owner or sender. A sender must belong to the destination team.
     * An owner can pass null for workspace visibility. Move an envelope document through its envelope.
     *
     * Wire operation: `PUT /v1/documents/{documentId}/team`.
     *
     * Request body
     *
     * ```json
     * {
     *   "team_id": "team-2"
     * }
     * ```
     *
     * Response 200 `data`
     *
     * ```json
     * {
     *   "resource": "document",
     *   "id": "doc-1",
     *   "account_id": "account-1",
     *   "team_id": "team-2",
     *   "template_id": null,
     *   "name": "Agreement.pdf",
     *   "status": "metadata_ready",
     *   "artifacts": {
     *     "original": "https://example.com/original"
     *   },
     *   "is_closed": false,
     *   "signing_url": null,
     *   "decline_reason": null,
     *   "declined_by": null,
     *   "tags": [],
     *   "assignment": null,
     *   "pages": [
     *     {
     *       "id": "page-1",
     *       "number": 1,
     *       "height": 2100,
     *       "width": 1275,
     *       "download_url": "https://example.com/page"
     *     }
     *   ],
     *   "created_at": "2026-01-01T00:00:00Z",
     *   "updated_at": "2026-01-02T00:00:00Z",
     *   "verification_code": null,
     *   "verification_url": null,
     *   "has_contract": false,
     *   "envelope_id": null,
     *   "envelope": null
     * }
     * ```
     */
    suspend fun moveDocument(documentId: String, teamId: String?): DocumentDetails =
        call("Failed to move document", DocumentDetails::class.java) {
            val id = pathSegment(requireId(documentId, "Document ID"))
            http.put("/documents/$id/team", destinationBody(teamId))
        }

    /**
     * Moves an envelope and its documents. A sender must belong to the destination and own every document ever in the envelope.
     * An owner can pass null to make it visible to the whole workspace.
     *
     * Wire operation: `PUT /v1/accounts/{accountId}/envelopes/{envelopeId}/team`.
     *
     * Request body
     *
     * ```json
     * {
     *   "team_id": "team-2"
     * }
     * ```
     *
     * Response 200 `data`
     *
     * ```json
     * {
     *   "id": "envelope-1",
     *   "name": "Agreements",
     *   "message": null,
     *   "documents": [
     *     {
     *       "id": "doc-1",
     *       "position": 1,
     *       "name": "Agreement.pdf",
     *       "status": "pending_signature",
     *       "artifacts": {
     *         "original": "https://example.com/original"
     *       },
     *       "signers": [
     *         {
     *           "id": "signer-1",
     *           "full_name": "Example",
     *           "email": "signer@example.com",
     *           "whatsapp_phone_number": null,
     *           "completed": false,
     *           "signed_at": null
     *         }
     *       ]
     *     }
     *   ],
     *   "counts": {
     *     "pending_signature": 1
     *   },
     *   "signing_urls": [
     *     {
     *       "signer_id": "signer-1",
     *       "embedded": true,
     *       "url": null
     *     }
     *   ],
     *   "team_id": "team-2",
     *   "created_at": "2026-01-01T00:00:00Z",
     *   "resource": "envelope"
     * }
     * ```
     */
    suspend fun moveEnvelope(envelopeId: String, teamId: String?, accountId: String? = null): DocumentEnvelope =
        call("Failed to move envelope", DocumentEnvelope::class.java) {
            val id = pathSegment(requireId(envelopeId, "Envelope ID"))
            http.put("/accounts/${pathSegment(accountId(accountId))}/envelopes/$id/team", destinationBody(teamId))
        }

    /**
     * Moves a template and determines the team of future sends. Existing documents stay put.
     * Requires templates:write. Owners can pass null for workspace visibility. Creators can file in their own teams.
     *
     * Wire operation: `PUT /v1/accounts/{accountId}/templates/{templateId}/team`.
     *
     * Request body
     * ```json
     * {"team_id":"team-2"}
     * ```
     *
     * Response 200 `data`
     * ```json
     * {"resource":"template","id":"tpl-1","team_id":"team-2","name":"Agreement","document_name":"Agreement.pdf",
     *  "message":null,"status":"Ready","pages":[],"roles":[],"tags":[],"default_document_tags":[],
     *  "created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-02T00:00:00Z"}
     * ```
     */
    suspend fun moveTemplate(templateId: String, teamId: String?, accountId: String? = null): Template =
        call("Failed to move template", Template::class.java) {
            val id = pathSegment(requireId(templateId, "Template ID"))
            http.put("/accounts/${pathSegment(accountId(accountId))}/templates/$id/team", destinationBody(teamId))
        }

    private fun teamsPath(accountId: String?): String = "/accounts/${pathSegment(accountId(accountId))}/teams"

    private fun teamPath(teamId: String, accountId: String?): String =
        teamsPath(accountId) + "/" + pathSegment(requireId(teamId, "Team ID"))

    private fun credentialsPath(userId: String, accountId: String?): String =
        "/accounts/${pathSegment(accountId(accountId))}/members/${pathSegment(requireId(userId, "Member ID"))}/credentials"

    private fun destinationBody(teamId: String?): String =
        toJsonAllowNulls(mapOf("team_id" to teamId?.let { requireId(it, "Destination team ID") }))

    private fun teamBody(name: String?, visibility: String?): String {
        if (name == null && visibility == null) throw ValidationException("Specify a name or visibility")
        val normalized = name?.let { requireId(it, "Team name") }
        if (normalized != null && normalized.codePointCount(0, normalized.length) > 64) {
            throw ValidationException("Team name must not exceed 64 characters")
        }
        if (visibility != null && visibility != TeamVisibility.TEAM && visibility != TeamVisibility.SENDER) {
            throw ValidationException("Unsupported team visibility")
        }
        return toJson(mapOf("name" to normalized, "visibility" to visibility))
    }
}

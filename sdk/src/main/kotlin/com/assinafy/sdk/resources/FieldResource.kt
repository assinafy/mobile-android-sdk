package com.assinafy.sdk.resources

import com.assinafy.sdk.ChoiceField
import com.assinafy.sdk.Logger
import com.assinafy.sdk.NoOpLogger
import com.assinafy.sdk.exceptions.ValidationException
import com.assinafy.sdk.http.ApiHttpClient
import com.assinafy.sdk.models.FieldDefinition
import com.assinafy.sdk.models.FieldType
import com.assinafy.sdk.models.FieldValidationResult
import com.assinafy.sdk.request.CreateFieldRequest
import com.assinafy.sdk.request.FieldValidationEntry
import com.assinafy.sdk.request.UpdateFieldRequest
import com.assinafy.sdk.util.ApiValidator

/**
 * Account-scoped field definitions and value validation, plus the global field-type catalogue.
 *
 * @param http Authenticated API transport.
 * @param defaultAccountId Account used when a method does not receive an explicit override.
 * @param logger SDK logger.
 * @param publicHttp Credential-free transport for signer value validation.
 */
class FieldResource internal constructor(
    http: ApiHttpClient,
    defaultAccountId: String? = null,
    logger: Logger = NoOpLogger,
    private val publicHttp: ApiHttpClient = http,
) : BaseResource(http, defaultAccountId, logger) {

    /**
     * Creates a definition with `POST /accounts/{accountId}/fields`.
     *
     * Request body:
     * `{"name":"Employee CPF","type":"cpf","regex":null,"is_required":true}`.
     *
     * Wire operation: `POST /v1/accounts/{accountId}/fields`.
     * An optional `idempotencyKey` on the request is sent as the `Idempotency-Key` header, never in the body.
     *
     * Request body (`application/json`; optional members may be omitted):
     * ```json
     * {
     *   "name": "Example",
     *   "type": "choice",
     *   "choices": ["Monthly", "Annual"],
     *   "display": "radio",
     *   "regex": null,
     *   "is_required": true,
     *   "is_active": true
     * }
     * ```
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "resource": "field",
     *   "id": "id-placeholder",
     *   "name": "Example",
     *   "type": "choice",
     *   "choices": ["Monthly", "Annual"],
     *   "display": "radio",
     *   "regex": null,
     *   "is_pre_defined": true,
     *   "is_active": true,
     *   "is_required": true,
     *   "is_standard": true,
     *   "is_read_only": true,
     *   "is_visible": true
     * }
     * ```
     *
     * @param request Required name/type and optional regex/required state.
     * @param accountId Account override; otherwise the resource default is used.
     * @return Created field definition.
     * @throws ValidationException when the account, name, or type is blank.
     */
    suspend fun create(
        request: CreateFieldRequest,
        accountId: String? = null,
    ): FieldDefinition {
        val id = accountId(accountId)
        ApiValidator.requireIdempotencyKey(request.idempotencyKey)
        val normalized = request.copy(
            name = requireId(request.name, "Field name"),
            type = requireId(request.type, "Field type"),
        ).apply {
            isActive = request.isActive
            if (type == ChoiceField.TYPE) {
                choices = request.choices?.toList() ?: throw ValidationException("A choice field requires options")
                display = request.display
                validateChoices(choices, display)
            }
        }
        return call("Failed to create field definition", FieldDefinition::class.java) {
            http.postIdempotent("/accounts/${pathSegment(id)}/fields", toJson(normalized), request.idempotencyKey)
        }
    }

    /**
     * Lists definitions with `GET /accounts/{accountId}/fields`.
     *
     * Query shape: optional `include_inactive` and `include_standard` booleans; request body: none.
     * Response `data` is an unpaginated array of complete [FieldDefinition] objects:
     *
     * Wire operation: `GET /v1/accounts/{accountId}/fields`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * [
     *   {
     *     "resource": "field",
     *     "id": "id-placeholder",
     *     "name": "Example",
     *     "type": "text",
     *     "regex": null,
     *     "is_pre_defined": true,
     *     "is_active": true,
     *     "is_required": true,
     *     "is_standard": true,
     *     "is_read_only": true,
     *     "is_visible": true
     *   }
     * ]
     * ```
     *
     * @param includeInactive Whether inactive definitions should be included.
     * @param includeStandard Whether built-in signature, initial, and signature-date definitions should be included.
     * @param accountId Account override; otherwise the resource default is used.
     * @return Field definitions matching the query.
     */
    suspend fun list(
        includeInactive: Boolean? = null,
        includeStandard: Boolean? = null,
        accountId: String? = null,
    ): List<FieldDefinition> {
        val id = accountId(accountId)
        val query = buildMap<String, Any?> {
            includeInactive?.let { put("include_inactive", it) }
            includeStandard?.let { put("include_standard", it) }
        }
        return callList("Failed to list field definitions", FieldDefinition::class.java) {
            http.get("/accounts/${pathSegment(id)}/fields", query)
        }.data
    }

    /**
     * Retrieves one definition with `GET /accounts/{accountId}/fields/{fieldId}`.
     *
     * Request body/query: none. Response `data` contains `resource`, `id`, `name`, `type`, nullable `regex`,
     * `is_pre_defined`, `is_active`, `is_required`, `is_standard`, `is_read_only`, and `is_visible`.
     *
     * Wire operation: `GET /v1/accounts/{accountId}/fields/{fieldId}`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "resource": "field",
     *   "id": "id-placeholder",
     *   "name": "Example",
     *   "type": "choice",
     *   "choices": ["Monthly", "Annual"],
     *   "display": "radio",
     *   "regex": null,
     *   "is_pre_defined": true,
     *   "is_active": true,
     *   "is_required": true,
     *   "is_standard": true,
     *   "is_read_only": true,
     *   "is_visible": true
     * }
     * ```
     *
     * @param fieldId Field definition identifier.
     * @param accountId Account override; otherwise the resource default is used.
     * @return Complete field definition.
     * @throws ValidationException when the account or field identifier is blank.
     */
    suspend fun get(
        fieldId: String,
        accountId: String? = null,
    ): FieldDefinition {
        val id = accountId(accountId)
        val fid = requireId(fieldId, "Field ID")
        return call("Failed to fetch field definition", FieldDefinition::class.java) {
            http.get("/accounts/${pathSegment(id)}/fields/${pathSegment(fid)}")
        }
    }

    /**
     * Updates a definition with `PUT /accounts/{accountId}/fields/{fieldId}`.
     *
     * Supply at least one change. Choice edits affect options for future assignments. Use menu to reset display.
     * Response `data` is the complete updated [FieldDefinition] shape documented by [create].
     *
     * Wire operation: `PUT /v1/accounts/{accountId}/fields/{fieldId}`.
     *
     * Request body (`application/json`; optional members may be omitted):
     * ```json
     * {
     *   "name": "Example",
     *   "choices": ["Monthly", "Annual"],
     *   "display": "radio",
     *   "regex": null,
     *   "type": "choice",
     *   "is_required": true,
     *   "is_active": true
     * }
     * ```
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "resource": "field",
     *   "id": "id-placeholder",
     *   "name": "Example",
     *   "type": "choice",
     *   "choices": ["Monthly", "Annual"],
     *   "display": "radio",
     *   "regex": null,
     *   "is_pre_defined": true,
     *   "is_active": true,
     *   "is_required": true,
     *   "is_standard": true,
     *   "is_read_only": true,
     *   "is_visible": true
     * }
     * ```
     *
     * @param fieldId Field definition identifier.
     * @param request Name, regex, explicit regex removal, and/or active-state changes.
     * @param accountId Account override; otherwise the resource default is used.
     * @return Updated field definition.
     * @throws ValidationException for a blank field ID/name, conflicting regex changes, or an empty update.
     */
    suspend fun update(
        fieldId: String,
        request: UpdateFieldRequest,
        accountId: String? = null,
    ): FieldDefinition {
        val id = accountId(accountId)
        val fid = requireId(fieldId, "Field ID")
        if (request.name?.isBlank() == true) throw ValidationException("Field name is required")
        if (request.clearRegex && request.regex != null) {
            throw ValidationException("Set regex or clearRegex, not both")
        }
        val body = buildMap<String, Any?> {
            request.name?.let { put("name", it.trim()) }
            when {
                request.clearRegex -> put("regex", null)
                request.regex != null -> put("regex", request.regex)
            }
            val choices = request.choices?.toList()
            val display = request.display
            validateChoices(choices, display)
            choices?.let { put("choices", it) }
            display?.let { put("display", it) }
            request.isActive?.let { put("is_active", it) }
            request.type?.let { put("type", requireId(it, "Field type")) }
            request.isRequired?.let { put("is_required", it) }
        }
        if (body.isEmpty()) throw ValidationException("At least one field change is required")
        return call("Failed to update field definition", FieldDefinition::class.java) {
            http.put(
                "/accounts/${pathSegment(id)}/fields/${pathSegment(fid)}",
                toJsonAllowNulls(body),
            )
        }
    }

    /**
     * Deletes a definition with `DELETE /accounts/{accountId}/fields/{fieldId}`.
     *
     * Request body/query: none. Response is the standard success envelope without a typed `data` payload.
     * Definitions already used by assignments may need to be deactivated with [update] instead.
     *
     * Wire operation: `DELETE /v1/accounts/{accountId}/fields/{fieldId}`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * []
     * ```
     *
     * @param fieldId Field definition identifier.
     * @param accountId Account override; otherwise the resource default is used.
     * @throws ValidationException when the account or field identifier is blank.
     */
    suspend fun delete(
        fieldId: String,
        accountId: String? = null,
    ) {
        val id = accountId(accountId)
        val fid = requireId(fieldId, "Field ID")
        callVoid("Failed to delete field definition") {
            http.delete("/accounts/${pathSegment(id)}/fields/${pathSegment(fid)}")
        }
    }

    /**
     * Validates one value with `POST /accounts/{accountId}/fields/{fieldId}/validate`.
     *
     * Request body: `{"value":"400.676.228-36"}`; request query: none.
     * Response `data`: `{"type":"cpf","success":true,"error_message":""}`.
     *
     * Wire operation: `POST /v1/accounts/{accountId}/fields/{fieldId}/validate`.
     *
     * Request body (`application/json`; optional members may be omitted):
     * ```json
     * {
     *   "value": null
     * }
     * ```
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * {
     *   "type": "text",
     *   "success": true,
     *   "error_message": ""
     * }
     * ```
     *
     * @param fieldId Field definition whose type/regex validates the value.
     * @param value JSON-compatible input value; the `value` key is retained when this is `null`.
     * @param accountId Account override; otherwise the resource default is used.
     * @return Type, success flag, and error message from the validator.
     * @throws ValidationException when the account or field identifier is blank.
     */
    suspend fun validate(
        fieldId: String,
        value: Any?,
        accountId: String? = null,
    ): FieldValidationResult = validateValue(fieldId, value, accountId, null)

    /**
     * Validates values in one request with `POST /accounts/{accountId}/fields/validate-multiple`.
     *
     * Request body: `[{"field_id":"field-1","value":"123"}]`; request query: none.
     * `[{"field_id":"field-1","type":"cpf","success":false,"error_message":"Invalid CPF."}]`.
     *
     * Wire operation: `POST /v1/accounts/{accountId}/fields/validate-multiple`.
     *
     * Request body (`application/json`; optional members may be omitted):
     * ```json
     * [
     *   {
     *     "field_id": "field-id-placeholder",
     *     "value": null
     *   }
     * ]
     * ```
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * [
     *   {
     *     "field_id": "field-id-placeholder",
     *     "type": "text",
     *     "success": true,
     *     "error_message": ""
     *   }
     * ]
     * ```
     *
     * @param entries Non-empty field identifier/value array sent directly as the JSON body.
     * @param accountId Account override; otherwise the resource default is used.
     * @return One validation result for each request entry.
     * @throws ValidationException when the account is blank, the array is empty, or an entry has a blank field ID.
     */
    suspend fun validateMultiple(
        entries: List<FieldValidationEntry>,
        accountId: String? = null,
    ): List<FieldValidationResult> = validateValues(entries, accountId, null)

    /**
     * Lists supported types with `GET /field-types`.
     *
     * Request body/query: none. Response `data`: `[{"type":"cpf","name":"CPF"}]`.
     *
     * Wire operation: `GET /v1/field-types`.
     *
     * Request body: none.
     *
     * Response 200 `data` payload (inside `{status,message,data}`); optional members depend on document state and permissions:
     * ```json
     * [
     *   {
     *     "type": "text",
     *     "name": "Example"
     *   }
     * ]
     * ```
     *
     * @return Machine-readable type codes and human-readable names.
     */
    suspend fun listTypes(): List<FieldType> = callList(
        "Failed to list field types",
        FieldType::class.java,
    ) { http.get("/field-types") }.data

/**
     * Validates one field using only the signer credential, without workspace authentication.
     * Wire operation: `POST /v1/accounts/{accountId}/fields/{fieldId}/validate?signer-access-code={code}`.
     * Request body (null and numeric zero are retained):
     * ```json
     * {"value":0}
     * ```
     * Response 200 data:
     * ```json
     * {"type":"number","success":true,"error_message":""}
     * ```
     */
    suspend fun validateAsSigner(
        fieldId: String,
        value: Any?,
        signerAccessCode: String,
        accountId: String? = null,
    ): FieldValidationResult = validateValue(fieldId, value, accountId, requireId(signerAccessCode, "Signer access code"))

    /**
     * Validates multiple fields using only the signer credential, without workspace authentication.
     * Wire operation: `POST /v1/accounts/{accountId}/fields/validate-multiple?signer-access-code={code}`.
     * Request body (null values are retained):
     * ```json
     * [{"field_id":"field-placeholder","value":null}]
     * ```
     * Response 200 data:
     * ```json
     * [{"field_id":"field-placeholder","type":"text","success":true,"error_message":""}]
     * ```
     */
    suspend fun validateMultipleAsSigner(
        entries: List<FieldValidationEntry>,
        signerAccessCode: String,
        accountId: String? = null,
    ): List<FieldValidationResult> = validateValues(entries, accountId, requireId(signerAccessCode, "Signer access code"))

    private suspend fun validateValue(
        fieldId: String,
        value: Any?,
        accountId: String?,
        signerCode: String?,
    ): FieldValidationResult {
        val id = pathSegment(accountId(accountId))
        val fid = pathSegment(requireId(fieldId, "Field ID"))
        val transport = if (signerCode == null) http else publicHttp
        return call("Failed to validate field value", FieldValidationResult::class.java) {
            transport.post(
                "/accounts/$id/fields/$fid/validate" + queryString("signer-access-code" to signerCode),
                toJsonAllowNulls(
                    mapOf(
                        "value" to value,
                    ),
                ),
            )
        }
    }

    private suspend fun validateValues(
        entries: List<FieldValidationEntry>,
        accountId: String?,
        signerCode: String?,
    ): List<FieldValidationResult> {
        val id = pathSegment(accountId(accountId))
        if (entries.isEmpty()) throw ValidationException("At least one field value is required")
        val normalized = entries.map { it.copy(fieldId = requireId(it.fieldId, "Field ID")) }
        val transport = if (signerCode == null) http else publicHttp
        return callList("Failed to validate field values", FieldValidationResult::class.java) {
            transport.post(
                "/accounts/$id/fields/validate-multiple" + queryString("signer-access-code" to signerCode),
                toJsonAllowNulls(normalized),
            )
        }.data
    }

    private fun validateChoices(choices: List<String>?, display: String?) {
        if (display != null && display != ChoiceField.MENU && display != ChoiceField.RADIO) {
            throw ValidationException("Choice display must be menu or radio")
        }
        if (choices == null) return
        if (choices.size !in 2..20 || choices.distinct().size != choices.size) {
            throw ValidationException("Supply 2 to 20 distinct choices")
        }
        val encoder = charset("windows-1252").newEncoder()
        val markup = Regex("""[<>]|&(?:#[0-9]+|#[xX][0-9a-fA-F]+|[a-zA-Z][a-zA-Z0-9]*);""")
        if (choices.any {
                it.length !in 1..100 ||
                    it != it.trim() ||
                    it.any(Char::isISOControl) ||
                    markup.containsMatchIn(it) ||
                    !encoder.canEncode(it)
            }
        ) {
            throw ValidationException("Choices require 1 to 100 plain Windows-1252 characters without surrounding spaces")
        }
    }
}

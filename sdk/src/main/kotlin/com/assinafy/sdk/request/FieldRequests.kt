package com.assinafy.sdk.request

import com.google.gson.annotations.SerializedName

/**
 * JSON body for `POST /accounts/{accountId}/fields`.
 *
 * @property name Human-readable field name.
 * @property type Platform validation type returned by `GET /field-types`.
 * @property regex Optional custom validation expression.
 * @property isRequired Whether a signer must supply a value.
 */
data class CreateFieldRequest(
    @SerializedName("name") val name: String,
    @SerializedName("type") val type: String,
    @SerializedName("regex") val regex: String? = null,
    @SerializedName("is_required") val isRequired: Boolean? = null,
) {
    /** Distinct pick-one labels, two to twenty options. Reapply choices and display after data-class copy. */
    @SerializedName("choices")
    var choices: List<String>? = null

    /** Pick-one display from [com.assinafy.sdk.ChoiceField], menu or radio. */
    @SerializedName("display")
    var display: String? = null

    /** Whether the field can be placed on documents; active when omitted. Reapply after data-class copy. */
    @SerializedName("is_active")
    var isActive: Boolean? = null

    /** Optional unique key, sent as the `Idempotency-Key` header and never in the body. Reapply after data-class copy. */
    @Transient
    var idempotencyKey: String? = null
}

/**
 * Changes sent to `PUT /accounts/{accountId}/fields/{fieldId}`.
 *
 * Null properties are omitted. Use [clearRegex] to send an explicit JSON `null` for `regex`.
 *
 * @property name Replacement field name, or `null` to keep the current name.
 * @property regex Replacement validation expression, or `null` when unchanged.
 * @property clearRegex Whether to remove the current regex by sending `"regex": null`.
 * @property isActive Replacement active state, or `null` to keep the current state.
 */
data class UpdateFieldRequest(
    val name: String? = null,
    val regex: String? = null,
    val clearRegex: Boolean = false,
    val isActive: Boolean? = null,
) {
    /** Distinct pick-one labels, two to twenty options. Reapply choices and display after data-class copy. */
    @SerializedName("choices")
    var choices: List<String>? = null

    /** Pick-one display from [com.assinafy.sdk.ChoiceField], menu or radio. */
    @SerializedName("display")
    var display: String? = null

    /** Replacement type from `GET /field-types`. Reapply after data-class copy. */
    @SerializedName("type")
    var type: String? = null

    /** Whether a signer must supply a value. Reapply after data-class copy. */
    @SerializedName("is_required")
    var isRequired: Boolean? = null
}

/**
 * Entry in the JSON array sent to `POST /accounts/{accountId}/fields/validate-multiple`.
 *
 * @property fieldId Field definition used to validate [value].
 * @property value JSON-compatible value to validate; it is sent even when `null`.
 */
data class FieldValidationEntry(
    @SerializedName("field_id") val fieldId: String,
    @SerializedName("value") val value: Any?,
)

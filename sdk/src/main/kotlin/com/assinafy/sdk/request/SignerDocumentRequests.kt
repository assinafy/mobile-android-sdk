package com.assinafy.sdk.request

import com.google.gson.annotations.SerializedName

/**
 * One field value submitted by
 * `POST /documents/{documentId}/assignments/{assignmentId}?signer-access-code=...`.
 *
 * @property itemId Assignment-item ID from `GET /sign`'s `assignment.items[].id`.
 * @property fieldId Field ID from `GET /sign`'s `assignment.items[].field.id`.
 * @property pageId Page ID from `GET /sign`'s `assignment.items[].page.id`.
 * @property value Text captured for the field, such as a name or date. It is sent as [jsonValue],
 * which the Boolean and Number constructors set for `checkbox` and `number` fields.
 */
data class SignAssignmentItemRequest(
    @SerializedName("itemId") val itemId: String,
    @SerializedName("fieldId") val fieldId: String,
    @SerializedName("pageId") val pageId: String,
    @Transient val value: String,
) {
    /**
     * JSON `value` that is sent: text, a number, a boolean, or null to leave an optional field empty.
     * Reapply after data-class copy.
     */
    @SerializedName("value")
    var jsonValue: Any? = value

    /** Answers a `checkbox` field with JSON `true` (ticked) or `false`; a required one must be ticked. */
    constructor(itemId: String, fieldId: String, pageId: String, checked: Boolean) : this(itemId, fieldId, pageId, checked.toString()) {
        jsonValue = checked
    }

    /** Answers a `number` field with a JSON number. */
    constructor(itemId: String, fieldId: String, pageId: String, number: Number) : this(itemId, fieldId, pageId, number.toString()) {
        jsonValue = number
    }
}

/**
 * JSON body for `POST /verify?signer-access-code=...`.
 *
 * @property verificationCode One-time password delivered to the signer. It is serialized using
 * the API's exact hyphenated `verification-code` key; the signer access code is a query parameter,
 * never part of this body.
 */
data class VerifySignerEmailRequest(
    @SerializedName("verification-code") val verificationCode: String,
) {
    /** Returns a diagnostic representation with the one-time code redacted. */
    override fun toString(): String = "VerifySignerEmailRequest(verificationCode=***)"
}

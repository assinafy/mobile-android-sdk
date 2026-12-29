package com.assinafy.sdk.request

import com.google.gson.annotations.SerializedName
import java.math.BigDecimal

/**
 * A value assigned to one editor field while creating a document from a template.
 *
 * @property fieldId Template editor-field identifier.
 * @property value Nonempty text rendered into the document. It is sent as [jsonValue], which the
 * Number constructor and [ticked] set for number and checkbox fields.
 */
data class TemplateEditorField(
    @SerializedName("field_id") val fieldId: String,
    @Transient val value: String,
) {
    /** JSON `value` that is sent: text, a number, or `true`. Reapply after data-class copy. */
    @SerializedName("value")
    var jsonValue: Any = value

    /** Fills a number field with a JSON number. */
    constructor(fieldId: String, number: Number) : this(fieldId, number.toString()) {
        jsonValue = number
    }

    /** Factories for values without a text form. */
    companion object {
        /** Ticks a checkbox field with JSON `true`, the only boolean the API accepts here. */
        fun ticked(fieldId: String): TemplateEditorField = TemplateEditorField(fieldId, "true").apply { jsonValue = true }
    }
}

/**
 * Document and assignment values used when instantiating a template.
 *
 * @property signers Existing or inline email signers for every Signer role and optional CopyReceiver roles; omit Editor.
 * @property name Optional generated-document name.
 * @property message Optional message shown to signers.
 * @property expiresAt Optional ISO-8601 assignment deadline.
 * @property editorFields Optional values rendered into template editor fields.
 * @property tags Tag names merged with the template's default document tags.
 * @property maxTotalCredits Maximum credits the server may spend; a higher price fails without charging.
 * @property idempotencyKey Stable caller key for retrying this creation explicitly after a lost response.
 */
data class CreateDocumentFromTemplateRequest(
    @SerializedName("signers") val signers: List<TemplateSigner>,
    @SerializedName("name") val name: String? = null,
    @SerializedName("message") val message: String? = null,
    @SerializedName("expires_at") val expiresAt: String? = null,
    @SerializedName("editor_fields") val editorFields: List<TemplateEditorField>? = null,
    @SerializedName("tags") val tags: List<String>? = null,
    @SerializedName("max_total_credits") val maxTotalCredits: BigDecimal? = null,
    @Transient val idempotencyKey: String? = null,
) {
    /** Require a signature image for virtual signing except with a digital certificate. Pricing is unchanged. Reapply after data-class copy. */
    @SerializedName("require_signature_image")
    var requireSignatureImage: Boolean? = null

    /** Hide the signers from each other on paid plans. Certificate signers are not supported. Reapply after data-class copy. */
    @SerializedName("hide_signers")
    var hideSigners: Boolean? = null

    /** Also hide how many signers there are. Requires [hideSigners]. Reapply after data-class copy. */
    @SerializedName("hide_signer_count")
    var hideSignerCount: Boolean? = null

    @SerializedName("team_id")
    internal var teamId: String? = null

    internal fun withSigners(signers: List<TemplateSigner>) =
        copy(signers = signers).also {
            it.requireSignatureImage = requireSignatureImage
            it.hideSigners = hideSigners
            it.hideSignerCount = hideSignerCount
        }
}

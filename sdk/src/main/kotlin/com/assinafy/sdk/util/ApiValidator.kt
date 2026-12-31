package com.assinafy.sdk.util

import com.assinafy.sdk.AssignmentMethod
import com.assinafy.sdk.MessageLanguage
import com.assinafy.sdk.NotificationMethod
import com.assinafy.sdk.ReminderFrequency
import com.assinafy.sdk.SignerCapacity
import com.assinafy.sdk.ValidationCode
import com.assinafy.sdk.VerificationMethod
import com.assinafy.sdk.exceptions.ValidationException

internal object ApiValidator {

    private const val CLOCK_TOLERANCE = 600L
    private val languageTag = Regex("[a-zA-Z]{2}(-[a-zA-Z]{2})?")
    private val month = Regex("\\d{4}-(0[1-9]|1[0-2])")

    fun requireMonth(value: String?) {
        if (value != null && !month.matches(value)) throw ValidationException("Month must use YYYY-MM format")
    }

    fun messageLanguage(value: String): String {
        val tag = value.trim()
        if (!languageTag.matches(tag)) throw ValidationException("Expected a Portuguese or English language tag")
        return when (tag.take(2).lowercase()) {
            MessageLanguage.ENGLISH -> MessageLanguage.ENGLISH
            MessageLanguage.PORTUGUESE.take(2) -> MessageLanguage.PORTUGUESE
            else -> throw ValidationException("Unsupported message language")
        }
    }

    /** The API holds the exact window; the tolerance keeps a device clock that is minutes off from refusing a valid time. */
    fun requireSendAt(epochSeconds: Long) {
        val now = System.currentTimeMillis() / 1_000
        if (epochSeconds !in (now + 3_600 - CLOCK_TOLERANCE)..(now + 90 * 86_400 + CLOCK_TOLERANCE)) {
            throw ValidationException("Send time must be one hour to 90 days ahead in Unix seconds")
        }
    }

    fun requireNonBlank(
        value: String?,
        name: String,
    ): String {
        if (value.isNullOrBlank()) {
            throw ValidationException("$name is required")
        }
        return value.trim()
    }

    fun requireAccountId(
        explicit: String?,
        default: String?,
    ): String {
        val id = explicit ?: default
        if (id.isNullOrBlank()) {
            throw ValidationException(
                "Account ID is required. Provide it as a parameter or set a default in the client.",
            )
        }
        return id.trim()
    }

    fun distinctIds(
        values: List<String>,
        label: String,
    ): List<String> {
        val ids = values.map { requireNonBlank(it, label) }
        if (ids.isEmpty() || ids.distinct().size != ids.size) throw ValidationException("$label list must be nonempty and distinct")
        return ids
    }

    fun requireAtLeastOne(
        items: List<*>,
        name: String,
    ) {
        if (items.isEmpty()) {
            throw ValidationException("At least one $name is required")
        }
    }

    fun requireCapacity(value: String?) {
        if (value != null && value !in SignerCapacity.ALL) throw ValidationException("Unsupported signer capacity")
    }

    fun requireTransferReason(value: String): String = requireNonBlank(value, "Transfer reason").also {
        if (it.codePointCount(0, it.length) > 255) throw ValidationException("Transfer reason must not exceed 255 characters")
    }

    fun requireDeclineReason(value: String): String = requireNonBlank(value, "Decline reason").also {
        if (it.codePointCount(0, it.length) > 2_000) throw ValidationException("Decline reason must not exceed 2000 characters")
    }

    /** Validates the API's optional, contiguous, one-based sequential-signing steps. */
    fun requireValidSigningSteps(steps: List<Int?>) {
        if (steps.all { it == null }) return
        if (steps.any { it == null }) {
            throw ValidationException("Signing step is required for every signer when any step is supplied")
        }
        val values = steps.filterNotNull()
        val distinct = values.distinct().sorted()
        if (distinct.withIndex().any { (index, value) -> value != index + 1 }) {
            throw ValidationException("Signing steps must form a contiguous sequence starting at 1")
        }
    }

    /**
     * Validates the API's signer verification/notification coupling rules. A nonempty
     * [notifications] list must hold exactly one method, and `Email`/`Whatsapp` verification must be
     * paired with the same notification channel; `DigitalCertificate` accepts either. Omitting a
     * side leaves it for the API to infer, and omitting both defaults to `Email`.
     */
    fun requireValidSignerChannels(
        verification: String?,
        notifications: List<String>?,
    ) {
        if (verification != null && verification !in VerificationMethod.ALL) {
            throw ValidationException("Unsupported verification method: $verification")
        }
        if (notifications.isNullOrEmpty()) return
        if (notifications.size != 1 || notifications.single() !in NotificationMethod.ALL) {
            throw ValidationException("Exactly one notification method (Email or Whatsapp) is required")
        }
        if (verification != null && verification in setOf(VerificationMethod.EMAIL, VerificationMethod.WHATSAPP) && verification !in notifications) {
            throw ValidationException("Verification and notification methods must match")
        }
    }

    /** Requires every digital-certificate signer to be the only signer in its signing step. */
    fun requireDigitalCertificateStepIsolation(signers: List<Pair<String?, Int?>>) {
        val stepCounts = signers.groupingBy { it.second ?: 1 }.eachCount()
        if (signers.any { (verification, step) ->
                verification == VerificationMethod.DIGITAL_CERTIFICATE && stepCounts.getValue(step ?: 1) > 1
            }
        ) {
            throw ValidationException("A DigitalCertificate signer must be alone in its signing step")
        }
    }

    fun requireDigitalCertificateVirtualAssignment(
        method: String,
        verificationMethods: List<String?>,
    ) {
        if (method != AssignmentMethod.VIRTUAL && VerificationMethod.DIGITAL_CERTIFICATE in verificationMethods) {
            throw ValidationException(
                "DigitalCertificate signers require a virtual assignment",
                mapOf(
                    "code" to ValidationCode.DIGITAL_CERTIFICATE_REQUIRES_VIRTUAL_ASSIGNMENT,
                    "method" to method,
                ),
            )
        }
    }

    /** Hiding the count needs hidden signers, and certificate signers share one signed file. */
    fun requireSignerPrivacy(
        hideSigners: Boolean?,
        hideSignerCount: Boolean?,
        verificationMethods: List<String?> = emptyList(),
    ) {
        if (hideSignerCount == true && hideSigners != true) throw ValidationException("Hiding the signer count requires hidden signers")
        if (hideSigners == true && VerificationMethod.DIGITAL_CERTIFICATE in verificationMethods) {
            throw ValidationException("Hidden signers do not support DigitalCertificate verification")
        }
    }

    fun requireCreditCeiling(value: java.math.BigDecimal?) {
        if (value != null && value.signum() < 0) throw ValidationException("Credit ceiling must not be negative")
    }

    fun requireReminderFrequency(value: String?) {
        if (value != null && value !in ReminderFrequency.ALL) {
            throw ValidationException("Reminder frequency must be daily or weekly")
        }
    }

    fun requireIdempotencyKey(value: String?) {
        if (value != null && (value.isBlank() || value.any { it.code !in 32..126 })) {
            throw ValidationException("Idempotency key must be nonblank printable ASCII")
        }
    }

    fun requireEmbeddedMethod(
        embedded: Boolean?,
        verification: String?,
    ) {
        if (embedded == true && verification != null && verification !in setOf(VerificationMethod.EMAIL, VerificationMethod.WHATSAPP)) {
            throw ValidationException("Embedded signing requires Email or Whatsapp verification")
        }
    }
}

package com.assinafy.sdk.util

import com.assinafy.sdk.AssignmentMethod
import com.assinafy.sdk.NotificationMethod
import com.assinafy.sdk.VerificationMethod
import com.assinafy.sdk.exceptions.ValidationException
import com.assinafy.sdk.request.AssignmentFieldPlacement
import com.assinafy.sdk.request.CreateAssignmentRequest
import com.assinafy.sdk.request.SignerReference

internal object AssignmentValidation {
    /** Retains the validation entry point for Java callers compiled before 2.16. */
    fun validateRequest(request: CreateAssignmentRequest, estimate: Boolean) {
        normalise(request, estimate)
    }

    fun normalise(request: CreateAssignmentRequest, estimate: Boolean = false): Map<String, Any?> {
        ApiValidator.requireCreditCeiling(request.maxTotalCredits)
        ApiValidator.requireReminderFrequency(request.reminder)
        ApiValidator.requireIdempotencyKey(request.idempotencyKey)
        val method = ApiValidator.requireNonBlank(request.method, "Assignment method")
        if (method != AssignmentMethod.VIRTUAL && method != AssignmentMethod.COLLECT) {
            throw ValidationException("Assignment method must be virtual or collect")
        }
        val hasApprovers = !request.approvers.isNullOrEmpty()
        if (request.signers.isEmpty() && (estimate || hasApprovers || method == AssignmentMethod.VIRTUAL)) {
            throw ValidationException("At least one signer is required")
        }
        if (estimate && hasApprovers && request.signers.all { it.id == null }) {
            throw ValidationException("Pricing approvers requires a signer ID")
        }
        val signers = request.signers.map { signer ->
            ApiValidator.requireCapacity(signer.signAs)
            ApiValidator.requireValidSignerChannels(signer.verificationMethod, signer.notificationMethods)
            ApiValidator.requireEmbeddedMethod(signer.embedded, signer.verificationMethod)
            if (estimate && signer.id == null) {
                signer
            } else {
                signer.copy(id = ApiValidator.requireNonBlank(signer.id, "Signer ID"))
            }
        }
        ApiValidator.requireDigitalCertificateVirtualAssignment(method, signers.map(SignerReference::verificationMethod))
        ApiValidator.requireSignerPrivacy(request.hideSigners, request.hideSignerCount, signers.map(SignerReference::verificationMethod))
        val entries = request.entries?.map { entry ->
            entry.copy(
                pageId = ApiValidator.requireNonBlank(entry.pageId, "Assignment page ID"),
                fields = entry.fields.map(::normaliseField),
            )
        }
        val fields = entries.orEmpty().flatMap { it.fields }
        val owners = fields.map { it.signerId }.toSet()
        val collect = method == AssignmentMethod.COLLECT
        if (collect && !estimate) {
            if (fields.isEmpty()) throw ValidationException("At least one field-placement entry is required for a collect assignment")
            if (fields.any { it.displaySettings == null }) throw ValidationException("Collect fields require display settings")
        }
        val byId = signers.groupBy { it.id?.lowercase() }.filterKeys { it != null }
        for (group in byId.values) {
            if (group.size > 1) validateCapacities(group, if (collect) fields else emptyList())
        }
        if (!estimate && collect && !owners.containsAll(signers.map { it.id })) {
            throw ValidationException("Every collect assignment signer must own at least one field")
        }
        val participants = byId.values.map { it.first() } + signers.filter { it.id == null }
        ApiValidator.requireValidSigningSteps(participants.map(SignerReference::step))
        ApiValidator.requireDigitalCertificateStepIsolation(participants.map { it.verificationMethod to it.step })

        val used = byId.keys.filterNotNull().toMutableSet()
        if (collect) owners.mapTo(used) { it.lowercase() }
        val approvers = request.approvers?.map { reviewer ->
            val id = ApiValidator.requireNonBlank(reviewer.id, "Approver ID")
            if (!used.add(id.lowercase())) throw ValidationException("Approvers must be distinct from each other and all signers")
            if (reviewer.verificationMethod != VerificationMethod.EMAIL && reviewer.verificationMethod != VerificationMethod.WHATSAPP) {
                throw ValidationException("Approvers require Email or Whatsapp verification")
            }
            reviewer.copy(id = id)
        }
        return buildMap {
            put("method", method)
            if (signers.isNotEmpty()) put("signers", signers)
            entries?.let { put("entries", it) }
            approvers?.let { put("approvers", it) }
            request.allowHandoff?.let { put("allow_handoff", it) }
            request.hideSigners?.let { put("hide_signers", it) }
            request.hideSignerCount?.let { put("hide_signer_count", it) }
            if (!estimate) {
                request.maxTotalCredits?.let { put("max_total_credits", it) }
                request.message?.let { put("message", it) }
                request.expiresAt?.let { put("expires_at", it.trim()) }
                request.requireSignatureImage?.let { put("require_signature_image", it) }
                request.requireScrollToEnd?.let { put("require_scroll_to_end", it) }
                request.reminder?.let { put("reminder", it) }
                request.copyReceivers?.let { put("copy_receiver_ids", it.map { id -> ApiValidator.requireNonBlank(id, "Copy receiver signer ID") }) }
            }
        }
    }

    private fun SignerReference.signingSettings(): SignerReference {
        val channel = notificationMethods?.singleOrNull()
            ?: if (verificationMethod == VerificationMethod.WHATSAPP) NotificationMethod.WHATSAPP else NotificationMethod.EMAIL
        return copy(
            verificationMethod = verificationMethod ?: channel,
            notificationMethods = listOf(channel),
            embedded = embedded ?: false,
            signAs = null,
        )
    }

    private fun validateCapacities(group: List<SignerReference>, fields: List<AssignmentFieldPlacement>) {
        val first = group.first()
        val second = group[1]
        if (group.size != 2 ||
            first.signAs == null ||
            second.signAs == null ||
            first.signAs == second.signAs ||
            first.signingSettings() != second.signingSettings()
        ) {
            throw ValidationException("A repeated signer needs two distinct capacities and matching settings")
        }
        if (fields.isNotEmpty()) {
            val placed = fields.filter { it.signerId == first.id }.map { it.signAs }.toSet()
            if (placed != setOf(first.signAs, second.signAs)) {
                throw ValidationException("Assign every field to a declared capacity and place at least one field per capacity")
            }
        }
    }

    private fun normaliseField(field: AssignmentFieldPlacement): AssignmentFieldPlacement {
        ApiValidator.requireCapacity(field.signAs)
        field.fieldName?.let {
            if (it.codePointCount(0, it.length) > 255) throw ValidationException("Field name must not exceed 255 characters")
        }
        field.displaySettings?.let { settings ->
            if (listOf(settings.left, settings.top, settings.width, settings.height, settings.fontSize).any { !it.isFinite() } ||
                settings.left < 0 ||
                settings.top < 0 ||
                settings.width <= 0 ||
                settings.height <= 0 ||
                settings.fontSize <= 0
            ) {
                throw ValidationException("Invalid assignment field display settings")
            }
        }
        return field.copy(
            signerId = ApiValidator.requireNonBlank(field.signerId, "Assignment field signer ID"),
            fieldId = ApiValidator.requireNonBlank(field.fieldId, "Assignment field ID"),
        ).also {
            it.signAs = field.signAs
            it.fieldName = field.fieldName
            it.fieldRequired = field.fieldRequired
        }
    }
}

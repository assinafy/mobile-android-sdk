package com.assinafy.sdk.live

import com.assinafy.sdk.AssinafyClient
import com.assinafy.sdk.AssinafyClientConfig
import com.assinafy.sdk.DocumentArtifact
import com.assinafy.sdk.DocumentExpansion
import com.assinafy.sdk.DocumentStatus
import com.assinafy.sdk.NotificationMethod
import com.assinafy.sdk.SdkConstants
import com.assinafy.sdk.VerificationMethod
import com.assinafy.sdk.WebhookEvent
import com.assinafy.sdk.exceptions.ApiException
import com.assinafy.sdk.models.DocumentContract
import com.assinafy.sdk.models.DocumentDetails
import com.assinafy.sdk.oauth.OAuthScope
import com.assinafy.sdk.request.ContractListParams
import com.assinafy.sdk.request.CreateAssignmentRequest
import com.assinafy.sdk.request.CreateDocumentFromTemplateRequest
import com.assinafy.sdk.request.CreateEnvelopeRequest
import com.assinafy.sdk.request.CreateFieldRequest
import com.assinafy.sdk.request.CreateSignerRequest
import com.assinafy.sdk.request.CreateWebhookEndpointRequest
import com.assinafy.sdk.request.CreateWorkspaceRequest
import com.assinafy.sdk.request.EnvelopeDocumentRequest
import com.assinafy.sdk.request.FieldValidationEntry
import com.assinafy.sdk.request.ListParams
import com.assinafy.sdk.request.RenewContractRequest
import com.assinafy.sdk.request.SignerReference
import com.assinafy.sdk.request.TemplateSigner
import com.assinafy.sdk.request.TerminateContractRequest
import com.assinafy.sdk.request.UpdateContractRequest
import com.assinafy.sdk.request.UpdateEnvelopeRequest
import com.assinafy.sdk.request.UpdateFieldRequest
import com.assinafy.sdk.request.UpdateNotificationPreferencesRequest
import com.assinafy.sdk.request.UpdateSignerRequest
import com.assinafy.sdk.request.UpdateWebhookEndpointRequest
import com.assinafy.sdk.request.UpdateWorkspaceRequest
import com.assinafy.sdk.request.UploadAndRequestSignaturesRequest
import com.assinafy.sdk.request.WebhookDispatchParams
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.util.UUID

/**
 * Opt-in end-to-end checks against a live Assinafy deployment. Base credentials enable the mandatory
 * read-only contract test; mutating tests additionally require `ASSINAFY_LIVE_WRITES=true` and use
 * only unique disposable records or state restored after each scenario.
 *
 * No secret or test identity is embedded in source. Optional signer-link checks require a
 * disposable `ASSINAFY_SIGNER_ACCESS_CODE`; tests that need existing documents or templates state
 * that fixture requirement through a JUnit assumption.
 */
@Suppress("DEPRECATION")
class LiveIntegrationTest {

    private val apiKey = System.getenv("ASSINAFY_API_KEY").orEmpty()
    private val accountId = System.getenv("ASSINAFY_ACCOUNT_ID").orEmpty()
    private val baseUrl = System.getenv("ASSINAFY_BASE_URL").orEmpty()
    private val liveRequired = System.getenv("ASSINAFY_REQUIRE_LIVE") == "true"
    private val writesEnabled = System.getenv("ASSINAFY_LIVE_WRITES") == "true"
    private val testEmail = System.getenv("ASSINAFY_TEST_EMAIL").orEmpty()
    private val secondTestEmail = System.getenv("ASSINAFY_TEST_EMAIL_2").orEmpty()
    private val signerAccessCode = System.getenv("ASSINAFY_SIGNER_ACCESS_CODE").orEmpty()

    @BeforeEach
    fun requireCredentials() {
        val credentialsSupplied = apiKey.isNotBlank() && accountId.isNotBlank() && baseUrl.isNotBlank()
        check(!liveRequired || credentialsSupplied) {
            "The required live suite is missing ASSINAFY_API_KEY, ASSINAFY_ACCOUNT_ID or ASSINAFY_BASE_URL"
        }
        assumeTrue(
            credentialsSupplied,
            "Set ASSINAFY_API_KEY, ASSINAFY_ACCOUNT_ID and ASSINAFY_BASE_URL to run live integration tests",
        )
        Thread.sleep(2_000) // Pace scenarios within the host's per-minute request limit.
    }

    private fun client(): AssinafyClient = AssinafyClient.create(
        AssinafyClientConfig(apiKey = apiKey, accountId = accountId, baseUrl = baseUrl, timeoutMs = 60_000L),
    )

    /**
     * Confirms the two discovery documents the OAuth flow is bootstrapped from still describe what
     * `client.oauth` sends. The requests themselves carry no credential, but this stays behind the
     * same opt-in gate as the rest of the live suite so `:sdk:test` remains an offline unit run.
     */
    @Test
    fun `oauth discovery documents describe the flow this SDK implements`() = runBlocking<Unit> {
        val sdk = AssinafyClient.create(AssinafyClientConfig(baseUrl = baseUrl, timeoutMs = 60_000L))

        val resource = sdk.oauth.protectedResourceMetadata()
        assertThat(resource.resource).startsWith("https://")
        val issuer = resource.authorizationServer
        assertThat(issuer).isNotNull()
        assertThat(resource.bearerMethodsSupported).contains("header")

        val server = sdk.oauth.authorizationServerMetadata(issuer)
        assertThat(server.issuer).isEqualTo(issuer)
        // PKCE is mandatory and S256 is the only accepted method, which is what PkcePair produces.
        assertThat(server.codeChallengeMethodsSupported).containsExactly("S256")
        assertThat(server.grantTypesSupported).contains("authorization_code", "refresh_token")
        assertThat(server.responseTypesSupported).contains("code")
        // A public client authenticates with PKCE alone; "none" is what makes that possible.
        assertThat(server.tokenEndpointAuthMethodsSupported).contains("none")
        // OAuthResource posts to "/oauth/token" relative to the client's base URL, so the published
        // token endpoint must be exactly that.
        assertThat(server.tokenEndpoint).isEqualTo(baseUrl.trimEnd('/') + "/oauth/token")
        assertThat(server.authorizationEndpoint).startsWith(issuer)

        val scopes = server.scopesSupported.orEmpty()
        assertThat(scopes).contains(
            OAuthScope.DOCUMENTS_READ,
            OAuthScope.DOCUMENTS_WRITE,
            OAuthScope.TEMPLATES_READ,
            OAuthScope.TEMPLATES_WRITE,
            OAuthScope.ACCOUNT_READ,
            OAuthScope.OPENID,
            OAuthScope.PROFILE,
            OAuthScope.EMAIL,
            OAuthScope.OFFLINE_ACCESS,
        )
    }

    @Suppress("DEPRECATION")
    @Test
    fun `authenticated catalog and account reads match the live API`() = runBlocking<Unit> {
        val sdk = client()

        val workspaces = sdk.workspaces.list()
        assertThat(workspaces.data.any { it.id == accountId }).isTrue()
        assertThat(sdk.workspaces.get(accountId).id.isNotBlank()).isTrue()
        sdk.workspaces.getTheme(accountId)
        sdk.workspaces.getLogo(accountId)

        val documents = sdk.documents.list(ListParams(perPage = 5))
        assertThat(documents.data.all { it.id.isNotBlank() }).isTrue()
        sdk.documents.search(query = "sdk", perPage = 5)
        val statuses = sdk.documents.getStatuses()
        assertThat(statuses.isNotEmpty() && statuses.all { it.code.isNotBlank() }).isTrue()

        val signers = sdk.signers.list(ListParams(perPage = 5))
        assertThat(signers.data.all { it.id.isNotBlank() }).isTrue()
        val assignments = sdk.assignments.list(ListParams(perPage = 5), accountId)
        assertThat(assignments.data.all { it.id.isNotBlank() }).isTrue()

        val fields = sdk.fields.list(includeInactive = true, includeStandard = true)
        assertThat(fields.all { it.id.isNotBlank() }).isTrue()
        val fieldTypes = sdk.fields.listTypes()
        assertThat(fieldTypes.isNotEmpty() && fieldTypes.all { it.type.isNotBlank() }).isTrue()

        val templates = sdk.templates.list(ListParams(perPage = 5))
        assertThat(templates.data.all { it.id.isNotBlank() }).isTrue()
        sdk.tags.list()
        sdk.tags.list(search = "sdk")

        assertThat(sdk.users.getCurrent().id.isNotBlank()).isTrue()
        sdk.authentication.getApiKey()

        sdk.webhooks.get()
        val eventTypes = sdk.webhooks.listEventTypes()
        assertThat(eventTypes.isNotEmpty() && eventTypes.all { it.id.isNotBlank() }).isTrue()
        sdk.webhooks.listDispatches(ListParams(perPage = 5))
        sdk.webhooks.listDispatches(WebhookDispatchParams(perPage = 5))

        try {
            assertThat(sdk.documents.verify("sdk-live-invalid-${UUID.randomUUID()}").isValid).isFalse()
        } catch (error: ApiException) {
            assertThat(error.statusCode).isEqualTo(404)
        }
    }

    @Test
    fun `contract lists and lifecycle catalogs are readable`() = runBlocking<Unit> {
        val sdk = client()
        val contracts = sdk.contracts.list(ContractListParams(perPage = 5, expandDocument = true, sort = "-updated_at"))
        assertThat(contracts.data.all { it.documentId.isNotBlank() && it.status.isNotBlank() }).isTrue()
        val events = sdk.webhooks.listEventTypes().map { it.id }
        assertThat(events).contains(WebhookEvent.DOCUMENT_CONTRACT_UPDATED, WebhookEvent.DOCUMENT_CONTRACT_RENEWED)
        val preferences = sdk.users.getNotificationPreferences()
        assertThat(preferences.contractRenewalNotice).isNotNull()
        assertThat(preferences.contractExpiring).isNotNull()
        assertThat(preferences.contractExpired).isNotNull()
        assertThat(preferences.contractRenewed).isNotNull()
    }

    @Test
    fun `existing contract details and family are readable when present`() = runBlocking<Unit> {
        val sdk = client()
        val contract = sdk.contracts.list(ContractListParams(perPage = 1)).data.firstOrNull()
        assumeTrue(contract != null, "Account needs an existing contract fixture")
        assertThat(sdk.contracts.get(contract!!.documentId).documentId.isNotBlank()).isTrue()
        assertThat(sdk.contracts.related(contract.documentId).documentId.isNotBlank()).isTrue()
    }

    @Test
    fun `email pricing is readable without sending invitations`() = runBlocking<Unit> {
        checkPricing(VerificationMethod.EMAIL, NotificationMethod.EMAIL)
    }

    @Test
    fun `whatsapp pricing is readable without sending invitations`() = runBlocking<Unit> {
        checkPricing(VerificationMethod.WHATSAPP, NotificationMethod.WHATSAPP)
    }

    @Test
    fun `biometric pricing is readable for both notification channels`() = runBlocking<Unit> {
        checkPricing(VerificationMethod.ID_DOCUMENT_FACE_MATCH_BASIC, NotificationMethod.EMAIL)
        checkPricing(VerificationMethod.ID_DOCUMENT_FACE_MATCH_BASIC, NotificationMethod.WHATSAPP)
    }

    @Test
    fun `certificate pricing is readable for both notification channels`() = runBlocking<Unit> {
        checkPricing(VerificationMethod.DIGITAL_CERTIFICATE, NotificationMethod.EMAIL)
        checkPricing(VerificationMethod.DIGITAL_CERTIFICATE, NotificationMethod.WHATSAPP)
    }

    private suspend fun checkPricing(verification: String, notification: String) {
        val sdk = client()
        val document = sdk.documents.list(ListParams(status = DocumentStatus.METADATA_READY, perPage = 1)).data.firstOrNull()
        assumeTrue(document != null, "Account needs an unassigned metadata_ready document for pricing")
        val estimate = planLimited("Verification method is not enabled for this workspace") {
            sdk.assignments.estimateCost(
                document!!.id,
                CreateAssignmentRequest(
                    method = com.assinafy.sdk.AssignmentMethod.VIRTUAL,
                    signers = listOf(SignerReference(verificationMethod = verification, notificationMethods = listOf(notification))),
                ),
            )
        }
        assertThat(estimate.documents).isEqualTo(1)
        assertThat(estimate.totalCredits).isGreaterThanOrEqualTo(0.0)
    }

    @Test
    fun `account statistics are readable when deployed`() = runBlocking<Unit> {
        val rows = optionalEndpoint("Account statistics") { client().workspaces.getStats(accountId) }
        assertThat(rows.all { it.period.isNotBlank() }).isTrue()
    }

    @Test
    fun `user statistics are readable when deployed`() = runBlocking<Unit> {
        val rows = optionalEndpoint("User statistics") { client().users.getStats() }
        assertThat(rows.all { it.period.isNotBlank() }).isTrue()
    }

    @Test
    fun `notification preferences are readable when deployed`() = runBlocking<Unit> {
        optionalEndpoint("Notification preferences") { client().users.getNotificationPreferences() }
    }

    @Test
    fun `webhook endpoints are readable when deployed`() = runBlocking<Unit> {
        val sdk = client()
        val endpoints = optionalEndpoint("Webhook endpoints") { sdk.webhooks.listEndpoints() }
        endpoints.forEach { assertThat(sdk.webhooks.getEndpoint(it.id)?.url).isEqualTo(it.url) }
        endpoints.firstOrNull()?.let { endpoint ->
            sdk.webhooks.listDispatches(WebhookDispatchParams(endpointId = endpoint.id, perPage = 5))
        }
    }

    @Test
    fun `two-factor status is readable when deployed`() = runBlocking<Unit> {
        val status = optionalEndpoint("Two-factor methods") { client().authentication.listMfaMethods() }
        assertThat(status.recoveryCodesRemaining).isGreaterThanOrEqualTo(0)
    }

    @Test
    fun `disposable signed webhook endpoint lifecycle is reversible`() = runBlocking<Unit> {
        requireWrites()
        val sdk = client()
        val url = "https://example.com/assinafy-sdk-live/${UUID.randomUUID()}"
        var endpointId: String? = null

        reversible(
            block = {
                val created = optionalEndpoint("Webhook endpoints") {
                    planLimited("The workspace plan's webhook endpoint limit") {
                        sdk.webhooks.createEndpoint(
                            CreateWebhookEndpointRequest(
                                url = url,
                                email = "ops@example.com",
                                events = listOf(WebhookEvent.DOCUMENT_READY),
                                name = "SDK live",
                                isActive = false,
                                signingEnabled = true,
                            ),
                        )
                    }
                }
                endpointId = created.id
                assertThat(created.signingEnabled).isTrue()
                assertThat(!created.secret.isNullOrBlank()).isTrue()
                val secret = sdk.webhooks.getEndpointSecret(created.id).secret
                assertThat(secret.startsWith("whsec_")).isTrue()
                val rotated = sdk.webhooks.rotateEndpointSecret(created.id).secret
                assertThat(rotated.startsWith("whsec_") && rotated != secret).isTrue()
                val updated = sdk.webhooks.updateEndpoint(created.id, UpdateWebhookEndpointRequest(signingEnabled = false))
                assertThat(updated.signingEnabled).isFalse()
            },
            cleanup = {
                val ids = runCatching { sdk.webhooks.listEndpoints() }.getOrDefault(emptyList())
                    .filter { it.id == endpointId || it.url == url }
                    .map { it.id }
                cleanUpAll(*ids.map { id -> suspend { sdk.webhooks.deleteEndpoint(id) } }.toTypedArray())
            },
        )
    }

    @Test
    fun `existing signer detail and email lookup are readable when present`() = runBlocking<Unit> {
        val sdk = client()
        val signer = sdk.signers.list(ListParams(perPage = 25)).data.firstOrNull()
        assumeTrue(signer != null, "Account needs an existing signer fixture")

        assertThat(sdk.signers.get(signer!!.id).id.isNotBlank()).isTrue()
        val signerWithEmail = sdk.signers.list(ListParams(perPage = 100)).data.firstOrNull { !it.email.isNullOrBlank() }
        assumeTrue(signerWithEmail != null, "Account needs an existing signer with an email fixture")
        assertThat(sdk.signers.findByEmail(signerWithEmail!!.email!!)?.id?.isNotBlank()).isTrue()
    }

    @Test
    fun `existing field validation reads are operational when present`() = runBlocking<Unit> {
        val sdk = client()
        val field = sdk.fields.list(includeInactive = true, includeStandard = true).firstOrNull()
        assumeTrue(field != null, "Account needs an existing field fixture")

        assertThat(sdk.fields.get(field!!.id).id.isNotBlank()).isTrue()
        sdk.fields.validate(field.id, null)
        val results = sdk.fields.validateMultiple(listOf(FieldValidationEntry(field.id, null)))
        assertThat(results.size).isEqualTo(1)
    }

    @Test
    fun `existing document projections are readable when present`() = runBlocking<Unit> {
        val sdk = client()
        val listed = sdk.documents.list(ListParams(perPage = 25)).data.firstOrNull()
        assumeTrue(listed != null, "Account needs an existing document fixture")

        val details = sdk.documents.details(listed!!.id)
        assertThat(details.id.isNotBlank()).isTrue()
        assertThat(sdk.documents.get(details.id).id.isNotBlank()).isTrue()
        sdk.documents.activities(details.id)
        sdk.documents.listTags(details.id)
        sdk.documents.getPublic(details.id)
        sdk.documents.isFullySigned(details.id)
        sdk.documents.getSigningProgress(details.id)
    }

    @Test
    fun `existing ready document artifacts are downloadable when present`() = runBlocking<Unit> {
        val sdk = client()
        var ready: DocumentDetails? = null
        for (document in sdk.documents.list(ListParams(perPage = 25)).data) {
            val details = sdk.documents.details(document.id)
            if (details.status in DocumentStatus.READY && !details.pages.isNullOrEmpty()) {
                ready = details
                break
            }
        }
        assumeTrue(ready != null, "Account needs a ready document with a rendered page fixture")

        val original = sdk.documents.download(ready!!.id, DocumentArtifact.ORIGINAL)
        assertThat(original.copyOf(PDF_MAGIC.size).contentEquals(PDF_MAGIC)).isTrue()
        assertThat(sdk.documents.thumbnail(ready.id).isNotEmpty()).isTrue()
        assertThat(sdk.documents.downloadPage(ready.id, requireNotNull(ready.pages).first().id).isNotEmpty()).isTrue()
    }

    @Test
    fun `template detail and estimate are operational when a template exists`() = runBlocking<Unit> {
        val sdk = client()
        val listed = sdk.templates.list(ListParams(perPage = 25)).data.firstOrNull()
        assumeTrue(listed != null, "Account needs an existing template fixture")

        val template = sdk.templates.get(listed!!.id)
        assertThat(template.id.isNotBlank()).isTrue()
        val roles = template.roles.orEmpty()
        assumeTrue(roles.isNotEmpty(), "Template fixture needs at least one signer role")
        sdk.documents.estimateCostFromTemplate(
            template.id,
            roles.map {
                TemplateSigner(
                    roleId = it.id,
                    verificationMethod = com.assinafy.sdk.VerificationMethod.EMAIL,
                    notificationMethods = listOf(com.assinafy.sdk.NotificationMethod.EMAIL),
                )
            },
        )
    }

    @Test
    fun `signer-link reads are operational with a disposable access code`() = runBlocking<Unit> {
        assumeTrue(
            signerAccessCode.isNotBlank(),
            "Set ASSINAFY_SIGNER_ACCESS_CODE for a disposable signer-link fixture",
        )
        val sdk = client()

        val signer = sdk.signerDocuments.self(signerAccessCode)
        assertThat(signer.id.isNotBlank()).isTrue()
        assertThat(sdk.signers.getSelf(signerAccessCode).id.isNotBlank()).isTrue()
        val documents = sdk.signerDocuments.list(signer.id, signerAccessCode, ListParams(perPage = 5))
        assumeTrue(documents.data.isNotEmpty(), "Signer access-code fixture needs at least one document")
        assertThat(sdk.signerDocuments.getCurrent(signer.id, signerAccessCode).id.isNotBlank()).isTrue()
        sdk.signerDocuments.search(signer.id, signerAccessCode, search = "sdk")
    }

    @Test
    fun `signer can stop automatic reminders idempotently`() = runBlocking<Unit> {
        requireWrites()
        assumeTrue(
            signerAccessCode.isNotBlank(),
            "Set ASSINAFY_SIGNER_ACCESS_CODE for a disposable signer-link fixture",
        )
        val sdk = client()

        sdk.signerDocuments.stopReminders(signerAccessCode)
        sdk.signerDocuments.stopReminders(signerAccessCode)
    }

    @Test
    fun `signer-link document artifact is downloadable when present`() = runBlocking<Unit> {
        assumeTrue(
            signerAccessCode.isNotBlank(),
            "Set ASSINAFY_SIGNER_ACCESS_CODE for a disposable signer-link fixture",
        )
        val sdk = client()
        val signer = sdk.signerDocuments.self(signerAccessCode)
        val documents = sdk.signerDocuments.list(signer.id, signerAccessCode, ListParams(perPage = 25))

        val downloadable = documents.data.firstOrNull { it.artifacts?.original != null }
        assumeTrue(downloadable != null, "Signer access-code fixture needs a document with an original artifact")
        assertThat(
            sdk.signerDocuments.download(signer.id, downloadable!!.id, DocumentArtifact.ORIGINAL, signerAccessCode)
                .copyOf(PDF_MAGIC.size)
                .contentEquals(PDF_MAGIC),
        ).isTrue()
    }

    @Test
    fun `signer-link signature is downloadable when present`() = runBlocking<Unit> {
        assumeTrue(
            signerAccessCode.isNotBlank(),
            "Set ASSINAFY_SIGNER_ACCESS_CODE for a disposable signer-link fixture",
        )
        val sdk = client()
        val signer = sdk.signerDocuments.self(signerAccessCode)
        assumeTrue(signer.hasSignature == true, "Signer access-code fixture needs a stored signature")

        assertThat(sdk.signerDocuments.downloadSignature(signerAccessCode).isNotEmpty()).isTrue()
        assertThat(sdk.signers.downloadSignature(signerAccessCode, com.assinafy.sdk.SignatureType.SIGNATURE).isNotEmpty()).isTrue()
    }

    @Test
    fun `notification preference update is restored`() = runBlocking<Unit> {
        requireWrites()
        val sdk = client()
        val original = optionalEndpoint("Notification preferences") { sdk.users.getNotificationPreferences() }

        reversible(
            block = {
                val updated = sdk.users.updateNotificationPreferences(
                    UpdateNotificationPreferencesRequest(documentCompleted = !original.documentCompleted),
                )
                assertThat(updated.documentCompleted).isNotEqualTo(original.documentCompleted)
            },
            cleanup = {
                sdk.users.updateNotificationPreferences(
                    UpdateNotificationPreferencesRequest(documentCompleted = original.documentCompleted),
                )
            },
        )
    }

    @Test
    fun `disposable field lifecycle is reversible`() = runBlocking<Unit> {
        requireWrites()
        val sdk = client()
        val suffix = UUID.randomUUID().toString().take(8)
        val fieldTypes = sdk.fields.listTypes()
        val fieldType = fieldTypes.firstOrNull { it.type !in NON_CUSTOM_FIELD_TYPES } ?: fieldTypes.first()
        val names = listOf("SDK live field $suffix", "SDK live field updated $suffix")
        var fieldId: String? = null

        reversible(
            block = {
                val created = sdk.fields.create(
                    CreateFieldRequest(name = names.first(), type = fieldType.type, isRequired = false),
                )
                fieldId = created.id
                assertThat(sdk.fields.get(created.id).id.isNotBlank()).isTrue()
                sdk.fields.validate(created.id, "sdk-live")
                val results = sdk.fields.validateMultiple(listOf(FieldValidationEntry(created.id, "sdk-live")))
                assertThat(results.size).isEqualTo(1)
                val updated = sdk.fields.update(
                    created.id,
                    UpdateFieldRequest(name = names.last()),
                )
                assertThat(updated.name.endsWith(suffix)).isTrue()
                assertThat(
                    sdk.fields.list(includeInactive = true, includeStandard = true).any { it.id == created.id },
                ).isTrue()
            },
            cleanup = {
                val ids = sdk.fields.list(includeInactive = true, includeStandard = true)
                    .filter { it.id == fieldId || it.name in names }
                    .map { it.id }
                    .toSet()
                cleanUpAll(*ids.map { id -> suspend { sdk.fields.delete(id) } }.toTypedArray())
            },
        )
    }

    @Test
    fun `disposable signer lifecycle is reversible`() = runBlocking<Unit> {
        requireWrites()
        val sdk = client()
        val suffix = UUID.randomUUID().toString().take(8)
        val names = listOf("SDK live signer $suffix", "SDK live signer updated $suffix")
        var signerId: String? = null

        reversible(
            block = {
                val created = sdk.signers.create(CreateSignerRequest(fullName = names.first(), governmentId = "390.533.447-05"))
                signerId = created.id
                assertThat(sdk.signers.get(created.id).id.isNotBlank()).isTrue()
                val updated = sdk.signers.update(
                    created.id,
                    UpdateSignerRequest(fullName = names.last()),
                )
                assertThat(updated.fullName?.endsWith(suffix)).isTrue()
                assertThat(sdk.signers.list(ListParams(search = suffix, perPage = 5)).data.isNotEmpty()).isTrue()
            },
            cleanup = {
                val ids = sdk.signers.list(ListParams(search = suffix, perPage = 100)).data
                    .filter { it.id == signerId || it.fullName?.let(names::contains) == true }
                    .map { it.id }
                    .toSet()
                cleanUpAll(*ids.map { id -> suspend { sdk.signers.delete(id) } }.toTypedArray())
            },
        )
    }

    @Test
    fun `disposable document upload and rename lifecycle is reversible`() = runBlocking<Unit> {
        requireWrites()
        val sdk = client()
        val suffix = UUID.randomUUID().toString().take(8)
        val fileName = "sdk-live-$suffix.pdf"
        val renamedFileName = "sdk-live-renamed-$suffix.pdf"
        val documentIds = linkedSetOf<String>()

        reversible(
            block = {
                val uploaded = sdk.documents.upload(minimalPdf(suffix), fileName)
                documentIds += uploaded.id
                val ready = sdk.documents.waitUntilReady(uploaded.id)
                assertThat(ready.status in DocumentStatus.READY).isTrue()

                val renamed = sdk.documents.rename(ready.id, renamedFileName)
                assertThat(renamed.name).isEqualTo(renamedFileName)
                assertThat(
                    sdk.documents.download(renamed.id, DocumentArtifact.ORIGINAL)
                        .copyOf(PDF_MAGIC.size)
                        .contentEquals(PDF_MAGIC),
                ).isTrue()
                assertThat(sdk.documents.thumbnail(renamed.id).isNotEmpty()).isTrue()
                val page = sdk.documents.details(renamed.id).pages?.firstOrNull()
                assertThat(page != null).withFailMessage("Uploaded PDF did not produce a rendered page").isTrue()
                assertThat(sdk.documents.downloadPage(renamed.id, page!!.id).isNotEmpty()).isTrue()
            },
            cleanup = {
                recoverDocuments(sdk, documentIds, fileName, renamedFileName)
                    .forEach { deleteDocumentWhenReady(sdk, it) }
            },
        )
    }

    @Test
    fun `disposable upload assignment tag and notification lifecycle is reversible`() = runBlocking<Unit> {
        requireWritesAndEmails()
        val sdk = client()
        val suffix = UUID.randomUUID().toString().take(8)
        val fileName = "sdk-live-$suffix.pdf"
        val estimateFileName = "sdk-live-estimate-$suffix.pdf"
        val emails = listOf(testEmail, secondTestEmail)
        val signerNames = listOf("SDK live signer one $suffix", "SDK live signer two $suffix")
        val preexistingSignerIds = emails.map { sdk.signers.findByEmail(it)?.id }
        val documentIds = linkedSetOf<String>()
        var workflowSignerIds = emptyList<String>()
        var tagId: String? = null

        reversible(
            block = {
                workflowSignerIds = emails.indices.map { index ->
                    sdk.signers.create(CreateSignerRequest(signerNames[index], emails[index])).id
                }
                val signerRefs = workflowSignerIds.map { SignerReference.ofId(it) }
                val estimateDocument = sdk.documents.upload(minimalPdf("estimate-$suffix"), estimateFileName)
                documentIds += estimateDocument.id
                sdk.documents.waitUntilReady(estimateDocument.id)
                sdk.assignments.estimateCost(estimateDocument.id, CreateAssignmentRequest(signers = signerRefs))

                val workflow = sdk.uploadAndRequestSignatures(
                    UploadAndRequestSignaturesRequest(
                        fileData = minimalPdf(suffix),
                        fileName = fileName,
                        signers = emails.indices.map {
                            UploadAndRequestSignaturesRequest.SignerEntry(signerNames[it], emails[it])
                        },
                        message = "Automated SDK verification",
                        accountId = accountId,
                    ),
                )
                documentIds += workflow.document.id
                workflowSignerIds = workflow.signerIds
                assertThat(workflow.signerIds.size).isEqualTo(2)

                val document = sdk.documents.waitUntilReady(workflow.document.id)
                assertThat(document.status in DocumentStatus.READY).isTrue()

                assertThat(
                    sdk.documents.download(document.id, DocumentArtifact.ORIGINAL)
                        .copyOf(PDF_MAGIC.size)
                        .contentEquals(PDF_MAGIC),
                ).isTrue()
                assertThat(sdk.documents.thumbnail(document.id).isNotEmpty()).isTrue()
                val page = sdk.documents.details(document.id).pages?.firstOrNull()
                assertThat(page != null).withFailMessage("Uploaded PDF did not produce a rendered page").isTrue()
                assertThat(sdk.documents.downloadPage(document.id, page!!.id).isNotEmpty()).isTrue()
                sdk.documents.activities(document.id)
                sdk.documents.getPublic(document.id)
                sdk.documents.getSigningProgress(document.id)
                sdk.documents.isFullySigned(document.id)

                val assignment = workflow.assignment
                val nextMonth = java.time.Instant.now().plus(30, java.time.temporal.ChronoUnit.DAYS)
                    .truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString()
                assertThat(sdk.assignments.resetExpiration(document.id, assignment.id, nextMonth).expiresAt).isNotNull()
                assertThat(sdk.assignments.resetExpiration(document.id, assignment.id, null).expiresAt).isNull()
                sdk.assignments.listWhatsappNotifications(document.id, assignment.id)
                sdk.assignments.estimateResendCost(document.id, assignment.id, workflow.signerIds.first())
                sdk.assignments.resendNotification(document.id, assignment.id, workflow.signerIds.first())
                val delivery = sdk.documents.sendAccessToken(document.id, testEmail)
                assertThat(delivery.channel).isEqualTo("email")
                assertThat(delivery.recipient == testEmail).isTrue()
                assertThat(delivery.document.id).isEqualTo(document.id)

                val signerId = workflow.signerIds.first()
                assertThat(sdk.signers.listDocumentsAsWorkspace(signerId, ListParams(perPage = 100)).data.map { it.id })
                    .contains(document.id)
                sdk.signers.searchDocumentsAsWorkspace(signerId, document.name)

                val tag = sdk.tags.create("SDK live tag $suffix", "336699")
                tagId = tag.id
                val updatedTag = sdk.tags.update(tag.id, name = "SDK live tag updated $suffix", color = "993366")
                assertThat(sdk.tags.list(search = suffix).any { it.id == tag.id }).isTrue()
                sdk.documents.addTags(document.id, listOf(updatedTag.name))
                assertThat(sdk.documents.listTags(document.id).any { it.id == tag.id }).isTrue()
                sdk.documents.replaceTags(document.id, listOf(updatedTag.name))
                assertThat(sdk.documents.listTags(document.id).any { it.id == tag.id }).isTrue()
                sdk.documents.detachTag(document.id, tag.id)
                sdk.documents.replaceTags(document.id, emptyList())
                assertThat(sdk.documents.listTags(document.id)).isEmpty()
            },
            cleanup = {
                cleanUpAll(
                    {
                        val tagIds = sdk.tags.list(search = suffix)
                            .filter {
                                it.id == tagId ||
                                    it.name == "SDK live tag $suffix" ||
                                    it.name == "SDK live tag updated $suffix"
                            }
                            .map { it.id }
                            .toSet()
                        tagIds.forEach { tag ->
                            documentIds.forEach { document ->
                                runCatching { sdk.documents.detachTag(document, tag) }
                            }
                            sdk.tags.delete(tag, force = true)
                        }
                    },
                    {
                        recoverDocuments(sdk, documentIds, fileName, estimateFileName)
                            .forEach { deleteDocumentWhenReady(sdk, it) }
                    },
                    {
                        emails.indices.forEach { index ->
                            if (preexistingSignerIds[index] == null) {
                                val signer = workflowSignerIds.getOrNull(index)?.let { id ->
                                    runCatching { sdk.signers.get(id) }.getOrNull()
                                } ?: sdk.signers.findByEmail(emails[index])
                                if (signer?.fullName == signerNames[index]) sdk.signers.delete(signer.id)
                            }
                        }
                    },
                )
            },
        )
    }

    @Test
    fun `template document creation is reversible when a compatible template exists`() = runBlocking<Unit> {
        requireWritesAndEmails()
        val sdk = client()
        val listedTemplate = sdk.templates.list(ListParams(perPage = 25)).data.firstOrNull()
        assumeTrue(listedTemplate != null, "Account needs an existing template fixture")
        val template = sdk.templates.get(listedTemplate!!.id)
        assumeTrue(
            !template.roles.isNullOrEmpty() && template.roles.size <= 2,
            "Account needs a compatible template fixture with one or two signer roles",
        )
        val suffix = UUID.randomUUID().toString().take(8)
        val emails = listOf(testEmail, secondTestEmail)
        val signerNames = listOf("SDK template signer one $suffix", "SDK template signer two $suffix")
        val preexistingSignerIds = emails.map { sdk.signers.findByEmail(it)?.id }
        val resolvedSignerIds = mutableListOf<String>()
        val documentName = "SDK live template document $suffix"
        var documentId: String? = null

        reversible(
            block = {
                template.roles!!.indices.forEach { index ->
                    resolvedSignerIds += sdk.signers.create(
                        CreateSignerRequest(fullName = signerNames[index], email = emails[index]),
                    ).id
                }
                val signers = template.roles.mapIndexed { index, role ->
                    TemplateSigner(
                        roleId = role.id,
                        id = resolvedSignerIds[index],
                        verificationMethod = com.assinafy.sdk.VerificationMethod.EMAIL,
                        notificationMethods = listOf(com.assinafy.sdk.NotificationMethod.EMAIL),
                        step = 1,
                    )
                }
                sdk.documents.estimateCostFromTemplate(template.id, signers)
                val created = sdk.documents.createFromTemplate(
                    template.id,
                    signers,
                    CreateDocumentFromTemplateRequest(
                        signers = signers,
                        name = documentName,
                        message = "Automated SDK verification",
                    ),
                )
                documentId = created.id
                assertThat(sdk.documents.waitUntilReady(created.id).id).isEqualTo(created.id)
            },
            cleanup = {
                cleanUpAll(
                    {
                        recoverDocuments(sdk, setOfNotNull(documentId), documentName)
                            .forEach { deleteDocumentWhenReady(sdk, it) }
                    },
                    {
                        template.roles!!.indices.forEach { index ->
                            if (preexistingSignerIds[index] == null) {
                                val signer = resolvedSignerIds.getOrNull(index)?.let { id ->
                                    runCatching { sdk.signers.get(id) }.getOrNull()
                                } ?: sdk.signers.findByEmail(emails[index])
                                if (signer?.fullName == signerNames[index]) sdk.signers.delete(signer.id)
                            }
                        }
                    },
                )
            },
        )
    }

    @Test
    fun `disposable workspace branding and signed webhook lifecycle is reversible`() = runBlocking<Unit> {
        requireWrites()
        val sdk = client()
        val name = "SDK live workspace ${UUID.randomUUID()}"
        var workspaceId: String? = null
        reversible(
            block = {
                val workspace = sdk.workspaces.create(CreateWorkspaceRequest(name))
                workspaceId = workspace.id
                val id = workspace.id
                assertThat(sdk.workspaces.get(id).name).isEqualTo(name)
                assertThat(sdk.workspaces.update(id, UpdateWorkspaceRequest(name = "$name updated")).name).isEqualTo("$name updated")
                sdk.workspaces.getTheme(id)
                val png = java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAAC0lEQVR4nGNgAAIAAAUAAXpeqz8AAAAASUVORK5CYII=")
                sdk.workspaces.uploadLogo(id, png, "sdk-live.png")
                assertThat(sdk.workspaces.getLogo(id)).isNotEmpty()
                sdk.workspaces.deleteLogo(id)
                assertThat(sdk.workspaces.getLogo(id)).isNull()
                sdk.workspaces.getStats(id)
                val url = "https://example.com/sdk-live/${UUID.randomUUID()}?source=android&mode=test"
                val endpoint = sdk.webhooks.createEndpoint(
                    CreateWebhookEndpointRequest(url, "ops@example.com", listOf(WebhookEvent.DOCUMENT_READY), isActive = false, signingEnabled = true),
                    id,
                )
                val secret = sdk.webhooks.getEndpointSecret(endpoint.id, id).secret
                assertThat(secret.startsWith("whsec_")).isTrue()
                endpoint.secret?.let { assertThat(it == secret).isTrue() }
                assertThat(sdk.webhooks.getEndpoint(endpoint.id, id)?.id == endpoint.id).isTrue()
                assertThat(sdk.webhooks.listEndpoints(accountId = id).size).isEqualTo(1)
                val rotated = sdk.webhooks.rotateEndpointSecret(endpoint.id, id).secret
                assertThat(rotated != secret).isTrue()
                sdk.webhooks.updateEndpoint(endpoint.id, UpdateWebhookEndpointRequest(signingEnabled = false), id)
                val enabled = sdk.webhooks.updateEndpoint(endpoint.id, UpdateWebhookEndpointRequest(signingEnabled = true), id)
                assertThat(enabled.signingEnabled).isTrue()
                val renewedSecret = sdk.webhooks.getEndpointSecret(endpoint.id, id).secret
                assertThat(renewedSecret != rotated).isTrue()
                enabled.secret?.let { assertThat(it == renewedSecret).isTrue() }
                sdk.webhooks.deleteEndpoint(endpoint.id, id)
                assertThat(sdk.webhooks.listEndpoints(accountId = id)).isEmpty()
            },
            cleanup = {
                val ids = sdk.workspaces.list().data.filter { it.id == workspaceId || it.name == name || it.name == "$name updated" }.map { it.id }
                cleanUpAll(*ids.map { id -> suspend { sdk.workspaces.delete(id, force = true) } }.toTypedArray())
            },
        )
    }

    @Test
    fun `disposable tag color lifecycle is reversible`() = runBlocking<Unit> {
        requireWrites()
        val sdk = client()
        val name = "SDK live tag ${UUID.randomUUID()}"
        var tagId: String? = null
        reversible(
            block = {
                val tag = sdk.tags.create(name, "#336699")
                tagId = tag.id
                assertThat(tag.color).isEqualTo("336699")
                assertThat(sdk.tags.update(tag.id, color = "993366").color).isEqualTo("993366")
                assertThat(sdk.tags.update(tag.id, clearColor = true).color).isNull()
            },
            cleanup = {
                val ids = sdk.tags.list(search = name).filter { it.id == tagId || it.name == name }.map { it.id }
                cleanUpAll(*ids.map { id -> suspend { sdk.tags.delete(id) } }.toTypedArray())
            },
        )
    }

    @Test
    fun `verification method estimates expose plan feature gates`() = runBlocking<Unit> {
        requireWrites()
        val sdk = client()
        val name = "sdk-live-pricing-${UUID.randomUUID()}.pdf"
        val ids = linkedSetOf<String>()
        reversible(
            block = {
                val doc = sdk.documents.upload(minimalPdf("pricing"), name)
                ids += doc.id
                sdk.documents.waitUntilReady(doc.id)
                com.assinafy.sdk.VerificationMethod.ALL.filter { it != com.assinafy.sdk.VerificationMethod.ID_DOCUMENT_FACE_MATCH_BASIC }.forEach { verification ->
                    try {
                        val estimate = sdk.assignments.estimateCost(doc.id, CreateAssignmentRequest(signers = listOf(SignerReference(verificationMethod = verification))))
                        assertThat(estimate.totalCredits).isNotNull()
                    } catch (error: ApiException) {
                        assertThat(error.statusCode).describedAs("Verification feature gate for %s", verification).isEqualTo(403)
                    }
                }
            },
            cleanup = { recoverDocuments(sdk, ids, name).forEach { deleteDocumentWhenReady(sdk, it) } },
        )
    }

    @Test
    fun `webhook URL operations and one-time secrets are operational when deployed`() = runBlocking<Unit> {
        requireWrites()
        val sdk = client()
        var workspaceId: String? = null
        reversible(
            block = {
                val workspace = sdk.workspaces.create(CreateWorkspaceRequest("SDK live workspace ${UUID.randomUUID()}"))
                workspaceId = workspace.id
                val id = workspace.id
                val url = "https://example.com/sdk-live/${UUID.randomUUID()}?source=android&mode=test"
                val endpoint = sdk.webhooks.createEndpoint(
                    CreateWebhookEndpointRequest(url, "ops@example.com", listOf(WebhookEvent.DOCUMENT_READY), isActive = false, signingEnabled = true),
                    id,
                )
                val unmatched = sdk.webhooks.listEndpoints(accountId = id, url = "https://example.com/not-registered")
                assumeTrue(unmatched.isEmpty(), "This host does not deploy exact-URL webhook filtering/deletion and one-time creation secrets")
                assertThat(sdk.webhooks.listEndpoints(accountId = id, url = url).size).isEqualTo(1)
                assertThat(!endpoint.secret.isNullOrBlank()).isTrue()
                assertThat(sdk.webhooks.getEndpointSecret(endpoint.id, id).secret == endpoint.secret).isTrue()
                sdk.webhooks.deleteEndpointByUrl(url, id)
                assertThat(sdk.webhooks.listEndpoints(accountId = id, url = url)).isEmpty()
            },
            cleanup = { workspaceId?.let { sdk.workspaces.delete(it, force = true) } },
        )
    }

    @Test
    fun `biometric estimate is operational when deployed`() = runBlocking<Unit> {
        requireWrites()
        val sdk = client()
        assumeTrue(
            sdk.documents.getStatuses().any { it.code == DocumentStatus.PENDING_IDENTITY_REVIEW },
            "Biometric verification is not deployed in this host's document-status catalog",
        )
        val name = "sdk-live-biometric-pricing-${UUID.randomUUID()}.pdf"
        val ids = linkedSetOf<String>()
        reversible(
            block = {
                val doc = sdk.documents.upload(minimalPdf("biometric-pricing"), name)
                ids += doc.id
                val estimate = planLimited("Biometric verification entitlement") {
                    sdk.assignments.estimateCost(
                        doc.id,
                        CreateAssignmentRequest(signers = listOf(SignerReference(verificationMethod = com.assinafy.sdk.VerificationMethod.ID_DOCUMENT_FACE_MATCH_BASIC))),
                    )
                }
                assertThat(estimate.totalCredits).isNotNull()
            },
            cleanup = { recoverDocuments(sdk, ids, name).forEach { deleteDocumentWhenReady(sdk, it) } },
        )
    }

    @Test
    fun `extended workspace reads expose usage envelopes origins and notification settings`() = runBlocking<Unit> {
        val sdk = client()
        assertThat(sdk.workspaces.getUsage(accountId).balances).isNotNull()
        assertThat(sdk.workspaces.get(accountId, expandSigningFeatures = true).signingFeatures).isNotNull()
        assertThat(sdk.workspaces.getNotificationPolicy(accountId).events).isNotEmpty()
        assertThat(sdk.users.getPushPreferences()).isNotEmpty()
        sdk.envelopes.list(ListParams(perPage = 5))
        sdk.embeddedSigning.listOrigins()
    }

    @Test
    fun `isolated embed origin can be added changed and removed`() = runBlocking<Unit> {
        requireWrites()
        val sdk = client()
        val origin = "https://sdk-${UUID.randomUUID()}.example.test"
        var id: String? = null
        reversible(
            block = {
                id = sdk.embeddedSigning.addOrigin(origin).id
                assertThat(sdk.embeddedSigning.listOrigins().any { it.id == id }).isTrue()
                assertThat(sdk.embeddedSigning.updateOrigin(requireNotNull(id), "$origin:8443").origin == "$origin:8443").isTrue()
            },
            cleanup = {
                val created = id ?: sdk.embeddedSigning.listOrigins().firstOrNull { it.origin == origin }?.id
                created?.let { sdk.embeddedSigning.deleteOrigin(it) }
            },
        )
    }

    @Test
    fun `isolated email envelope and contract lifecycle completes and cleans up`() = runBlocking<Unit> {
        requireWrites()
        assumeTrue(testEmail.isNotBlank(), "Set ASSINAFY_TEST_EMAIL to an authorized disposable recipient")
        val sdk = client()
        val marker = "sdk-flow-${UUID.randomUUID()}"
        val names = (1..3).map { "$marker-$it.pdf" }
        val documents = mutableSetOf<String>()
        var envelopeId: String? = null
        var createdSignerId: String? = null
        reversible(
            block = {
                val existing = sdk.signers.findByEmail(testEmail)
                val signer = existing ?: sdk.signers.create(CreateSignerRequest(fullName = "SDK Integration", email = testEmail)).also { createdSignerId = it.id }
                names.forEach { name ->
                    val uploaded = sdk.documents.upload(minimalPdf(marker), name)
                    documents += uploaded.id
                    sdk.documents.waitUntilReady(uploaded.id)
                }
                val ids = documents.toList()
                val contract = sdk.contracts.update(ids[0], UpdateContractRequest(counterpartyName = "SDK Integration", value = BigDecimal("1.00"), endDate = "2027-12-31")) as DocumentContract
                assertThat((sdk.contracts.get(ids[0]) as DocumentContract).value).isEqualByComparingTo(BigDecimal("1.00"))
                val renewed = sdk.contracts.renew(ids[0], RenewContractRequest(term = contract.term, updatedAt = contract.updatedAt))
                assertThat(renewed.term).isEqualTo(requireNotNull(contract.term) + 1)
                assertThat(sdk.contracts.terminate(ids[0], TerminateContractRequest("Integration fixture completed", renewed.updatedAt)).status).isEqualTo(com.assinafy.sdk.ContractStatus.TERMINATED)
                val request = CreateEnvelopeRequest(
                    name = marker,
                    signers = listOf(SignerReference(id = signer.id, embedded = true)),
                    documents = ids.take(2).map { EnvelopeDocumentRequest(it, listOf(signer.id)) },
                    maxTotalCredits = BigDecimal.ZERO,
                    idempotencyKey = marker,
                )
                val cost = sdk.envelopes.estimateCost(request)
                assertThat(cost.hasSufficientResources != false).isTrue()
                val envelope = sdk.envelopes.create(request)
                envelopeId = envelope.id
                assertThat(sdk.envelopes.create(request).id == envelope.id).isTrue()
                assertThat(sdk.envelopes.get(envelope.id).documents.size).isEqualTo(2)
                assertThat(sdk.envelopes.list(ListParams(search = marker)).data.any { it.id == envelope.id }).isTrue()
                val reordered = sdk.envelopes.update(envelope.id, UpdateEnvelopeRequest(name = "$marker updated", clearMessage = true, documentIds = ids.take(2).reversed()))
                assertThat(reordered.name == "$marker updated").isTrue()
                assertThat(reordered.message).isNull()
                assertThat(reordered.documents.map { it.id } == ids.take(2).reversed()).isTrue()
                val document = sdk.documents.details(ids[0], setOf(DocumentExpansion.ENVELOPE, DocumentExpansion.ENVELOPE_ID))
                assertThat(document.envelopeId == envelope.id).isTrue()
                val assignment = requireNotNull(document.assignment)
                val session = sdk.embeddedSigning.createSession(ids[0], assignment.id, signer.id)
                assertThat(session.url.startsWith("https://")).isTrue()
                assertThat(session.expiresAt).isNotNull()
                assertThat(sdk.envelopes.resendNotification(envelope.id, signer.id).isSent).isTrue()
                sdk.envelopes.addDocument(envelope.id, EnvelopeDocumentRequest(ids[2], listOf(signer.id)), BigDecimal.ZERO)
                assertThat(sdk.envelopes.get(envelope.id).documents.size).isEqualTo(3)
                assertThat(sdk.envelopes.removeDocument(envelope.id, ids[2]).documents.none { it.id == ids[2] }).isTrue()
                val zip = sdk.envelopes.download(envelope.id, DocumentArtifact.ORIGINAL)
                java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(zip)).use { stream ->
                    var files = 0
                    while (stream.nextEntry != null) {
                        assertThat(stream.readBytes().take(PDF_MAGIC.size)).containsExactlyElementsOf(PDF_MAGIC.toList())
                        files++
                    }
                    assertThat(files).isEqualTo(2)
                }
                assertThat(sdk.envelopes.activities(envelope.id, ListParams(perPage = 100)).data.any { it.documentId in ids }).isTrue()
                sdk.envelopes.cancel(envelope.id)
                sdk.envelopes.delete(envelope.id)
                envelopeId = null
                assertThat(sdk.documents.details(ids[0], setOf(DocumentExpansion.ENVELOPE_ID)).envelopeId).isNull()
            },
            cleanup = {
                cleanUpAll(
                    {
                        val eid = envelopeId ?: sdk.envelopes.list(ListParams(search = marker)).data.firstOrNull { it.name == marker || it.name == "$marker updated" }?.id
                        eid?.let {
                            sdk.envelopes.cancel(it)
                            sdk.envelopes.delete(it)
                        }
                    },
                    {
                        recoverDocuments(sdk, documents, *names.toTypedArray()).forEach { id ->
                            repeat(2) {
                                try {
                                    sdk.documents.delete(id)
                                } catch (error: ApiException) {
                                    if (error.statusCode != 404) throw error
                                }
                            }
                        }
                    },
                    { createdSignerId?.let { sdk.signers.delete(it) } },
                )
            },
        )
    }

    private fun requireWrites() {
        assumeTrue(writesEnabled, "Set ASSINAFY_LIVE_WRITES=true to run reversible write tests")
    }

    private fun requireWritesAndEmails() {
        requireWrites()
        assumeTrue(
            testEmail.isNotBlank() && secondTestEmail.isNotBlank(),
            "Set ASSINAFY_TEST_EMAIL and ASSINAFY_TEST_EMAIL_2 to disposable recipients for notification success paths",
        )
    }

    private suspend fun recoverDocuments(
        sdk: AssinafyClient,
        knownIds: Set<String>,
        vararg exactNames: String,
    ): Set<String> {
        val result = knownIds.toMutableSet()
        exactNames.forEach { name ->
            sdk.documents.search(query = name, perPage = 100).data
                .filter { it.name == name }
                .forEach { result += it.id }
        }
        return result
    }

    private suspend fun deleteDocumentWhenReady(sdk: AssinafyClient, documentId: String) {
        runCatching { sdk.documents.waitUntilReady(documentId) }
        sdk.documents.delete(documentId)
    }

    private suspend fun reversible(
        block: suspend () -> Unit,
        cleanup: suspend () -> Unit,
    ) {
        var failure: Throwable? = null
        try {
            block()
        } catch (caught: Throwable) {
            failure = caught
        }
        try {
            cleanup()
        } catch (caught: Throwable) {
            if (failure == null) failure = caught else failure.addSuppressed(caught)
        }
        failure?.let { throw it }
    }

    private suspend fun cleanUpAll(vararg actions: suspend () -> Unit) {
        var failure: Throwable? = null
        actions.forEach { action ->
            try {
                action()
            } catch (caught: Throwable) {
                if (failure == null) failure = caught else failure.addSuppressed(caught)
            }
        }
        failure?.let { throw it }
    }

    private suspend fun <T> optionalEndpoint(
        name: String,
        block: suspend () -> T,
    ): T = try {
        block()
    } catch (error: ApiException) {
        assumeTrue(error.statusCode != 404, "$name is not deployed on this host")
        throw error
    }

    // A 403 here is the account's plan gate (an endpoint limit already reached), not an SDK defect.
    private suspend fun <T> planLimited(
        name: String,
        block: suspend () -> T,
    ): T = try {
        block()
    } catch (error: ApiException) {
        assumeTrue(error.statusCode != 403, "$name is reached on this account: ${error.message}")
        throw error
    }

    private companion object {
        val PDF_MAGIC = "%PDF-".toByteArray(Charsets.US_ASCII)
        val NON_CUSTOM_FIELD_TYPES = setOf("signature", "initial", "signature_date")

        fun minimalPdf(marker: String): ByteArray {
            val objects = listOf(
                "<< /Type /Catalog /Pages 2 0 R >>",
                "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 200 200] /Contents 4 0 R >>",
                "<< /Length 0 >>\nstream\n\nendstream",
            )
            val pdf = StringBuilder("%PDF-1.4\n% sdk-live-$marker\n")
            val offsets = objects.mapIndexed { index, body ->
                pdf.length.also { pdf.append("${index + 1} 0 obj\n$body\nendobj\n") }
            }
            val xrefOffset = pdf.length
            pdf.append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
            offsets.forEach { pdf.append(it.toString().padStart(10, '0')).append(" 00000 n \n") }
            pdf.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n")
            return pdf.toString().toByteArray(Charsets.US_ASCII)
        }

        init {
            check(minimalPdf("self-check").copyOf(PDF_MAGIC.size).contentEquals(PDF_MAGIC))
            check(SdkConstants.DEFAULT_BASE_URL.isNotBlank())
        }
    }
}

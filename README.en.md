# Assinafy Android SDK

*[Leia em português](README.md) · English*

Coroutine-first Kotlin client for the [Assinafy API v1](https://api.assinafy.com.br/v1/docs). It covers documents, signers, assignments, public signing, OAuth 2.1/PKCE, biometrics, ICP-Brasil A1/A3 certificates, templates, contracts, users, tags, fields, and webhooks. Every network method is `suspend`.

## Requirements and installation

- Android API 21+, Java 17, TLS 1.2+, OkHttp 5, Gson, kotlinx-coroutines-core.
- SDK build: Kotlin 2.5.0, Gradle 9.9.4, AGP 9.5.3, and JDK 25 LTS.

```kotlin
dependencies { implementation("com.assinafy:assinafy-android-sdk:2.19.0") }
```

The AAR declares `INTERNET` and ships consumer R8 rules. See [API_REFERENCE.md](docs/API_REFERENCE.md) for every operation and payload, [API_COVERAGE.md](docs/API_COVERAGE.md) for the endpoint map, and [TESTING.md](docs/TESTING.md) for test tiers.

## Credentials and clients

API keys and account tokens are backend secrets: never put them in an APK, logs, analytics, or device storage. A distributed app either uses public OAuth with PKCE to act in the user's workspace or receives only application-specific data from your backend. A signer access code is also a credential and belongs only to the signing session.

```kotlin
val backend = AssinafyClient.create(apiKey = apiKey, accountId = accountId)
val signerClient = AssinafyClient.create(AssinafyClientConfig())
```

The client keeps authenticated, login/OAuth, and public-signing transports separate. Credentials are stripped on cross-origin redirects; mutations do not follow redirects, do not retry automatically, and use one-shot bodies. Reuse one client per configuration.

## Public OAuth 2.1 with PKCE

Register a **Public** application, an exact HTTPS redirect URI, and the required scopes. Android cannot keep a `client_secret`; the SDK rejects any non-null value.

```kotlin
val oauth = OAuthConfig(
    clientId = clientId,
    redirectUri = "https://app.example/oauth/callback",
    scopes = listOf(OAuthScope.DOCUMENTS_READ, OAuthScope.DOCUMENTS_WRITE, OAuthScope.OFFLINE_ACCESS),
)
val oauthClient = AssinafyClient.create(AssinafyClientConfig(oauth = oauth))
val attempt = oauthClient.oauth.authorizationRequest() // open attempt.url in a Custom Tab
val code = oauthClient.oauth.parseCallback(callbackUri, attempt) // validates URI, state, and iss
val tokens = oauthClient.oauth.exchangeCode(code, attempt.pkce.codeVerifier)
val authorized = AssinafyClient.create(AssinafyClientConfig(token = tokens.accessToken, accountId = accountId))
```

The code expires in 60 seconds. Keep `state` and the verifier only until exchange. Access tokens last one hour. When `offline_access` is granted, each `refresh(latestRefreshToken)` returns a new refresh token and retires the old one; persist the new pair atomically and never replay an uncertain refresh. `revoke` ends the connection. `ApiException.challenge` reports a missing scope; reconnect with that scope instead of retrying.

For other environments, read `protectedResourceMetadata()` and set `OAuthConfig.authorizationServerUrl` and `resource` to its advertised values; aliases may differ from the API host. Production uses `https://auth.assinafy.com.br`. Login with MFA throws `MfaRequiredException`; finish with `authentication.verifyMfa(...)`.

To restrict access from the first upload, select a team with `backend.teams.list()` and pass `teamId = team.id` to `documents.upload` or `createFromTemplate`. Without a team, the whole workspace can see the document. Use the same team for every document in an envelope. OAuth uses `teams:read` for listing and `teams:write` for owner administration. Use `teams.moveTemplate` with `templates:write` to change the team for future sends. A filed template always determines the document team.

## Complete flow: document to certificate

Run these account operations on a trusted backend or with an authorized OAuth token. Upload accepts PDF, DOC, DOCX, and ODT files up to 25 MB; office formats are converted to PDF.

```kotlin
val uploaded = backend.documents.upload(pdfBytes, "agreement.pdf")
val document = backend.documents.waitUntilReady(uploaded.id)
val signer = backend.signers.create(CreateSignerRequest("Example Person", "person@example.com"))
val request = CreateAssignmentRequest(signers = listOf(SignerReference.ofId(signer.id)), maxTotalCredits = BigDecimal.ZERO)
val estimate = backend.assignments.estimateCost(document.id, request)
require(estimate.hasSufficientResources == true && estimate.totalCredits == 0.0)
request.idempotencyKey = requestId
val assignment = backend.assignments.create(document.id, request)
val invitationUrl = assignment.signingUrls?.firstOrNull { it.signerId == signer.id }?.url
```

Generate and store a unique `requestId` per document before sending. Reuse the key only after a lost creation response. OAuth also needs `documents:read` to retrieve the assignment. Uploads, signers, fields, tags, teams and workspaces accept their own key too. For `collect`, place at least one field per signer in `entries` with `DisplaySettings`, using IDs from `document.pages` and `fields.list()`. For `virtual`, confirm signer data and pass an empty list as `fieldValues`.

| Verification | Notification | Requirements and completion |
|---|---|---|
| `Email` | `Email` | Email OTP; free default |
| `Whatsapp` | `Whatsapp` | WhatsApp OTP; paid plan and notification charge |
| `IdDocumentFaceMatchBasic` | `Email` or `Whatsapp` | Valid CPF, entitlement, consent, and hosted capture |
| `DigitalCertificate` | `Email` or `Whatsapp` | CPF/CNPJ, entitlement, `virtual`, signer alone in the step; ICP-Brasil A1/A3 on the hosted page |

The API infers a missing method and defaults to Email. An empty list also requests inference. Each signer uses one channel. Use `estimateCost` for pricing. This example caps extra credits at zero.

The returned Email URL is an invitation-resend page, without document access. Use the `accessCode` from the delivered invitation without logging it. A signer may idempotently disable reminders with `stopReminders(accessCode)`. This example is for Email/Whatsapp; biometric and certificate signing follow the flows below:

```kotlin
val self = signerClient.signerDocuments.self(accessCode)
signerClient.signerDocuments.verifyEmail(accessCode, VerifySignerEmailRequest(otp))
val workflow = signerClient.signerDocuments.getWorkflow(accessCode)
require(workflow.role == ParticipantRole.SIGNER)
val documentToSign = signerClient.signerDocuments.getCurrent(self.id, accessCode)
signerClient.signerDocuments.confirmData(documentToSign.id, accessCode, ConfirmSignerDataRequest(email = "person@example.com"))
require(acceptedTerms)
signerClient.signerDocuments.acceptTerms(accessCode)
val page = signerClient.signerDocuments.getAssignment(accessCode, null, expandEnvelope = true, expandScrollToEnd = true)
require(confirmedSignature && (page.requireScrollToEnd != true || reachedEnd))
signerClient.signerDocuments.sign(page.id, requireNotNull(page.assignment).id, accessCode, fieldValues, scrolledToEnd = reachedEnd)
```
Set `acceptedTerms`, `confirmedSignature` and `reachedEnd` only from actual signer actions. Set `request.requireScrollToEnd = true` to require scrolling. For a `choice` field, submit the exact selected text; for a `checkbox`, pass a boolean to `SignAssignmentItemRequest`, and a number for numeric fields.
To require an image for virtual signing, set `requireSignatureImage = true` on the assignment, envelope or template request. Check `self.hasSignature` and `self.hasInitial`. Before signing, upload a missing image supplied by the signer with `signerClient.signerDocuments.uploadSignature(accessCode, png, SignatureType.SIGNATURE)`. Collect also needs initials via `SignatureType.INITIAL`. Certificate signers need neither image.
On paid plans, set `hideSigners = true` on the assignment, envelope or template to keep signers from seeing each other; `hideSignerCount = true` also withholds how many there are. Neither works with `DigitalCertificate`. For collect, `fieldName` and `fieldRequired` change a field's name and requirement on this document only.
For biometrics, read `getIdentityVerification(accessCode)`. Only when `canStart == true`, obtain explicit consent, call `startIdentityVerification(accessCode, consent = true)`, and open the hosted URL; never log or store it. Pending/InReview/Approved/Declined/Abandoned sessions cannot be replaced. The account reviews with `assignments.getIdentityVerification`, downloads only the named images for temporary use, and calls `reviewIdentityVerification`; rejection cancels the document.

For `DigitalCertificate`, open the delivered invitation in a compatible browser. Assinafy runs the A1/A3 handshake; the app never receives the private key or calls the browser-extension routes. After every signature and review completes:

```kotlin
val finalState = backend.documents.details(document.id) // after the DOCUMENT_READY webhook
require(finalState.status == DocumentStatus.CERTIFICATED)
val pdf = backend.documents.download(document.id, DocumentArtifact.CERTIFICATED)
val verification = backend.documents.verify(requireNotNull(finalState.verificationCode))
```

Before completion, `documents.cancel(document.id)` cancels signing while preserving files and history; `documents.delete(id, unassignedOnly = true)` guards deletion of still-unassigned uploads. Prefer webhooks over polling for `DOCUMENT_READY`, failures, signatures, identity, and contracts. Owners can check `workspaces.getDocumentRetention(accountId)` and permanently exempt a document with `documents.keep(id)`. Restore hidden documents with `workspaces.restoreHiddenDocument(accountId, id)` before erasure, scheduled 30 days after hiding. Disabling retention alone does not restore them.

If the plan includes automatic email reminders, set `request.reminder = ReminderFrequency.WEEKLY` before sending. At the signer’s request, call `signerClient.signerDocuments.setLanguage(accessCode, MessageLanguage.ENGLISH)` before verification. This changes their page and future emails in this workspace. To localize API responses alone, use `AssinafyClient.create(config, acceptLanguage = MessageLanguage.ENGLISH)`.

## Approval and signer changes

On paid plans, set `request.approvers = listOf(ApproverReference(reviewerId))` before estimating. Use distinct contacts who are not signers and choose Email or Whatsapp. Everyone must approve before the first signing invitation. A rejection ends the request.

After OTP verification, read `signerClient.signerDocuments.getWorkflow(accessCode)`. For `ParticipantRole.APPROVER`, present the document and record the explicit decision with `approve(accessCode, reachedEnd)` or `decline(documentId, assignmentId, accessCode, reason)`. Approval records no signature. For `ParticipantRole.SIGNER`, continue with the signing flow above.

To allow a one-time transfer, set `allowHandoff = true` on the assignment or envelope. Offer it only when `workflow.handoff` is available. Show the pending documents and pass their IDs in order to `handoff(accessCode, HandoffRequest(ids, name, reason, email = newEmail))`. For Whatsapp use `whatsappPhoneNumber`. The new recipient must verify separately. The old pending links expire.

The sender can use `assignments.previewReplacement(documentId, signerId)` followed by `replaceSigner(documentId, signerId, ReplaceSignerRequest(ids, newSignerId, reason, preview.credits))` with an existing contact. Use a backend API key or login token. Give a reason of up to 255 characters. On 409, refresh the preview and ask for confirmation again.

## Envelopes and embedded signing

To send multiple PDFs together, upload and wait for `metadata_ready` on each, then estimate and create:

```kotlin
val envelopeRequest = CreateEnvelopeRequest("Example", listOf(SignerReference.ofId(signer.id)), readyDocumentIds.map { EnvelopeDocumentRequest(it, listOf(signer.id)) }, idempotencyKey = envelopeRequestId)
val envelopeCost = backend.envelopes.estimateCost(envelopeRequest)
val ceiling = BigDecimal(requireNotNull(envelopeCost.totalCredits).toString())
val envelope = backend.envelopes.create(envelopeRequest.copy(maxTotalCredits = ceiling).apply {
    reminder = envelopeRequest.reminder
    allowHandoff = envelopeRequest.allowHandoff
    requireSignatureImage = envelopeRequest.requireSignatureImage
    hideSigners = envelopeRequest.hideSigners
    hideSignerCount = envelopeRequest.hideSignerCount
})
backend.envelopes.activities(envelope.id, ListParams(page = 1, perPage = 20))
```

Creation does not guarantee delivery: inspect notification history. Use `get`, `update`, `addDocument`, `removeDocument`, `resendNotification`, `cancel`, `download` and `delete`; deleting a closed envelope preserves documents. Reuse the key only for an explicit retry of the same creation. Templates also accept `idempotencyKey` and `maxTotalCredits`.

For embedding, register an HTTPS origin through `embeddedSigning.addOrigin` on your backend and create the assignment signer with `embedded=true` (Email/Whatsapp). Mint `createSession(documentId, assignmentId, signerId)` for each opening; load the URL once within five minutes in an iframe on that origin. Never log or prefetch it. A native app opens this hosted integration page; Assinafy exchanges its token internally.

`workspaces.get(accountId, expandSigningFeatures=true)` exposes plan entitlements; `getUsage` exposes balances, type and features. Owners can read and save billing details with `workspaces.getIdentity(accountId)` and `updateIdentity(accountId, request)` without OAuth. Alert policy and personal push preferences have separate methods unavailable to third-party OAuth. Signer downloads require the code and support only `original`; after signing, read `certifiedCopy` and use `resendCertifiedCopy` for delivery through the original channel.

## Scheduled sends and delivery

Omit `idempotencyKey` when scheduling assignments or envelopes. After `copy()`, reapply mutable options such as `reminder`, `approvers`, `allowHandoff`, `requireScrollToEnd`, `requireSignatureImage`, `hideSigners` and `hideSignerCount`.

With an active paid plan or contract, use `assignments.schedule(document.id, request, sendAt)` with Unix seconds one hour to 90 days ahead, or `scheduleEnvelope(scheduledRequest, sendAt)`. Nothing is sent or charged until execution. Follow `listScheduledSends`; `nextAttemptAt` identifies a pending send postponed by the daily limit. Cancel with `cancelScheduledSend`, or execute with `sendScheduledNow`; a refused immediate send remains pending. Expirations must be at least two hours after send time.

Pass `signAs = SignerCapacity.WITNESS` when constructing `SignerReference` for an immediate or scheduled assignment; read it with `getSignerCapacities`. Use `documents.setWatchers(document.id, contactIds)` for completion emails without access or files, and `assignments.getNotificationHistory(document.id)` for delivery/open times. Estimate an envelope reminder with `envelopes.estimateResendCost` before resending. See [payloads and host availability](docs/API_REFERENCE.md).

For email delivery failures, use `signerEmailFailed` in personal email preferences and `NotificationEvent.SIGNER_EMAIL_FAILED` in workspace policy. Push settings exclude this event.

Use `signAs` per envelope signer or template role. For two capacities on one assignment, repeat the exact ID with matching settings and two distinct explicit `signAs` values. For `collect`, set the capacity on each of that contact’s fields and cover both. The contact receives one invitation and signs once. Reapply `signAs` after copying a field or role.

## Webhooks

Create an HTTPS endpoint with `signingEnabled = true`, retain the one-time returned `secret`, and verify the raw body bytes. OAuth may create or rotate a secret but cannot read an existing one.

```kotlin
val endpoint = backend.webhooks.createEndpoint(
    CreateWebhookEndpointRequest("https://hooks.example/assinafy", "ops@example.com", events, signingEnabled = true),
)
val verifier = WebhookVerifier(requireNotNull(endpoint.secret))
require(verifier.verifySignature(rawBody, headers["webhook-id"], headers["webhook-timestamp"], headers["webhook-signature"]))
```

Subscribe to `WebhookEvent.SIGNATURE_REQUEST_DELIVERED` and `WebhookEvent.SIGNATURE_REQUEST_OPENED` for invitation and reminder emails. Automated scans can trigger opens. `testEndpoint` sends a test delivery. For overlap during rotation, use `rotateEndpointSecret(id, keepPrevious=true)` and switch before `previousSecretExpiresAt` (24 hours). Verification uses HMAC-SHA256, constant-time checking, and a 300-second replay window. Process the event only afterward and make consumers idempotent by `webhook-id`. For approvals and transfers, include `DOCUMENT_APPROVED`, `APPROVAL_REJECTED`, `SIGNER_HANDOFF` and `SIGNER_REPLACED`.

## Contract management

Upload the instrument, retain its ID, and save its terms. Money uses `BigDecimal`; send the last `updatedAt` with each mutation so stale writes return `409`.

```kotlin
val contract = backend.contracts.update(
    document.id,
    UpdateContractRequest(counterpartyName = "Example Company", value = BigDecimal("1250.00"), currency = "BRL", endDate = "2027-12-31"),
) as DocumentContract
val renewed = backend.contracts.renew(document.id, RenewContractRequest(term = contract.term, updatedAt = contract.updatedAt))
backend.contracts.terminate(document.id, TerminateContractRequest("Ended by agreement", renewed.updatedAt))
```

For amendments, send `parentDocumentId`, `relationType`, and only the delta, then use the regular signing flow. `related` returns the root and instruments; references replace the entire list; `clearFields` sends explicit null. Never replay mutations automatically.

## Resources, responses, and errors

`client` exposes `authentication`, `oauth`, `workspaces`, `teams`, `documents`, `signers`, `signerDocuments`, `assignments`, `templates`, `fields`, `tags`, `contracts`, `envelopes`, `embeddedSigning`, `users`, and `webhooks`. Normal responses unwrap `{status,message,data}`; OAuth uses flat RFC objects. Lists return `PaginatedResult`, with header metadata and the `per-page` query.

- `ValidationException`: input rejected before network I/O.
- Read `ApiException.statusCode`, `code`, `fieldErrors`, `challenge` and `retryAfter`. For `ApiErrorCode.SIGNATURE_MISSING`, request the image before the next signing attempt.
- `OAuthException`: flat OAuth error. On `userInfo`, `INVALID_TOKEN` asks for a refresh and `INSUFFICIENT_SCOPE` for a new connection.
- After `authentication.changePassword` with a login token, build a client with `accessToken` when the response carries one; the previous token stops working.
- `NetworkException`: I/O failure. Coroutine cancellation is preserved.

Only `GET`/`HEAD`/`OPTIONS` retry `429`, at most twice and for up to 30 seconds. Use structured scopes (`viewModelScope`, `lifecycleScope`) and never block the main thread.

## Build and tests

```shell
docker compose build build
docker compose run --rm build ./gradlew :sdk:assembleRelease :sdk:test :sdk:lintDebug :sdk:ktlintCheck :sdk:dokkaGeneratePublicationHtml :sdk:publishReleasePublicationToMavenLocal :consumer-smoke:assembleRelease -Pversion=0.0.0-ci-SNAPSHOT --no-daemon
```

Live tests are opt-in, use the `ASSINAFY_*` variables documented in [TESTING.md](docs/TESTING.md), and disable writes by default. The project follows SemVer; see [CHANGELOG.md](CHANGELOG.md).

# Changelog

All notable changes to the Assinafy Android SDK will be documented in this file.

## [2.19.0] - 2026-12-31

### Added

- Read `role` and `allowHandoff` on `currentSigner` to tell an approver from a signer and offer a handoff.
- Named codes for embed session refusals on `ApiErrorCode`: `EMBED_NOT_ENABLED_FOR_SIGNER`, `EMBED_ALREADY_SIGNED`, `EMBED_DOCUMENT_NOT_READY`, `EMBED_DOCUMENT_UNAVAILABLE` and `EMBED_ORIGINS_MISSING`.

### Fixed

- `tags.list(search)` and `tags.list(expandUsage, search)` return every matching tag instead of the first 20.
- `documents.replaceTags` and `documents.addTags` are documented as taking tag names. Passing an ID creates a tag with that ID as its name.
- Webhook delivery filters accept a `from` or `to` of zero or below, which leaves that side unbounded.
- Scheduled sends near the one-hour and 90-day limits are no longer refused when the device clock is a few minutes off.
- Reject an HTTP URL for a new webhook endpoint and a new password under six characters before any request.
- Documentation of `documents.sendAccessToken`, of the `DocumentNotReady` and `DocumentClosed` refusals on `signerDocuments.getAssignment`, and of accepted logo formats.

## [2.18.0] - 2026-12-29

### Added

- Hide signers from each other, and optionally their count, on assignments, envelopes, template documents and scheduled sends.
- Set a field's name and whether it is required for a single document when placing it.
- Cancel previous signing links when replacing a signer's contact.
- Send an idempotency key when uploading documents and creating signers, fields, tags, teams and workspaces.
- Sign checkbox and number fields with JSON booleans and numbers, and fill template editor fields the same way.
- Page and sort tags, sort webhook deliveries, request usage counts on document tags and default document tags on templates.
- Search a signer's documents from the workspace with every document filter.
- Create inactive fields, change a field's type and requirement, and clear workspace branding colors.
- Read the replacement login token returned by a password change.
- Use `ApiErrorCode.GOOGLE_EMAIL_UNVERIFIED`, `FREE_PLAN_EMAIL_LIMIT_EXCEEDED` and `FREE_WORKSPACE_LIMIT`, and named constants for every document status used by readiness polling.

### Fixed

- Send status, method, tag, envelope, search and sort filters on every document and signer list that accepts them.
- Estimate collect assignments before placing fields, and price approvers when only some signers have an ID.
- Send signing steps and embedding when pricing template documents.
- Reject collect fields without display settings, inline template signers without a name, and approvers or schedules without signers before any request.
- Report an expired token or a missing scope on `userInfo` instead of a client error, and keep a token response that omits its lifetime.
- Accept webhook endpoints without a URL, deliveries without an event and identity reviews without a provider. These properties are now nullable.
- Report a list response without data as an error instead of an empty list.
- Require the reset token before resetting a password.
- Keep rejected webhook URLs out of exception details.

## [2.17.0] - 2026-12-24

### Added

- Require a signature image for virtual signing on assignments, envelopes and template documents, including scheduled sends and the upload workflow.
- Send an optional idempotency key when creating an assignment.
- Read and update signer email delivery failure alerts in personal email preferences and workspace policy.
- Subscribe to document approvals, rejected approvals, signer handoffs and sender replacements.
- Read API refusal codes and ordered field errors from `ApiException`, and use named document upload and processing states.

### Fixed

- Allow OAuth signer creation when the grant lacks the optional email lookup scope and preserve undeliverable email errors.
- Keep WhatsApp message content and phone numbers out of notification diagnostics.

## [2.16.0] - 2026-12-22

### Added

- Subscribe to email delivery and open events for signature invitations and reminders.
- Filter templates with the six lifecycle values in `TemplateStatus`.
- Request approvals before signing, read the verified participant's role and approve without signing.
- Allow a one-time handoff for eligible assignments and envelopes, or preview and replace a pending signer as the sender.
- Use two capacities for one contact on an assignment and specify capacities on collect fields, template roles and envelope signers.

### Fixed

- Preserve signer IDs, steps and embedding when estimating costs so the service prices a contact signing in two capacities once.
- Allow collect creation to infer participants from placed fields while checking that each listed signer owns a field.

## [2.15.0] - 2026-12-18

### Added

- Manage document retention, list and restore hidden documents, and exempt individual documents from erasure.
- Move templates between teams and read the team inherited by new documents.
- Read a signer’s document, original PDF, thumbnail and page images using only their access code.
- Define pick-one fields, require scrolling before signing, and open a specific document in an envelope.
- Request signed page images, certification queue state, tag usage counts and the root document of a contract family.
- Read available login factors, manage workspace MFA requirements and control personal plan-limit email alerts.

### Fixed

- Require a bearer token for OAuth UserInfo and initialize omitted signer lists in restricted document responses.
- Send template status, tag and sort filters and preserve language and password status in the current profile.
- Reject duplicate signer emails and blank copy-recipient identifiers before uploading a document.

## [2.14.0] - 2026-12-12

### Added

- Manage teams, membership, visibility and credential access. File documents at upload or template creation and move documents and envelopes between teams.
- Read and update workspace identity and read subscription type and features.
- Set a signer’s language, read saved language preferences and request localized API messages.
- Identify email and WhatsApp delivery failures with `NotificationErrorCode`.

### Changed

- Build with Kotlin 2.5.0 on JDK 25 LTS.

### Fixed

- Accept an empty notification list when the API infers a signer’s channel.
- Reject OAuth discovery responses whose issuer differs from the requested authorization server.
- Trim template role and signer identifiers before sending them.

## [2.13.0] - 2026-12-08

### Added

- Upload DOC, DOCX and ODT documents in addition to PDF, with the service converting office formats to PDF.
- Configure daily or weekly automatic reminders for assignments and envelopes, and let signers stop reminders.
- Guard document deletion with `unassigned_only` and expose reminder, delivery-failure and expiration webhook events.

### Changed

- Use ktlint Gradle plugin 15.0.0.

### Fixed

- Allow an individual collect-assignment page to have no fields when every signer owns a field elsewhere.
- Serialize assignment copy recipients as `copy_receiver_ids`.

## [2.12.0] - 2026-12-02

### Added

- Expose a scheduled send's `nextAttemptAt` when the service postpones a pending send.

### Changed

- Use Android Gradle Plugin 9.5.3 and Android SDK Build Tools 37.0.0.
- Describe WhatsApp notification pricing as plan-specific and direct callers to cost estimates.

### Fixed

- Require a signer access code for every signer document download, including the deprecated overload.
- Redact webhook destination URLs from diagnostics and reject embedded credentials, fragments and invalid ports.
- Reject OAuth client IDs with surrounding whitespace before a request is sent.

## [2.11.0] - 2026-11-30

### Added

- Cancel documents awaiting signatures or identity review while retaining their files and history.

### Changed

- Use Gradle 9.9.3, Android Gradle Plugin 9.5.2, and the Temurin 25.0.5.1 build image.
- Document the current 0.45-credit digital-certificate price reported by the API contract.

### Removed

- Personal API-key creation from the mobile SDK; masked key reads and revocation remain available.

## [2.10.0] - 2026-11-24

### Added

- Schedule assignments and envelopes, list scheduled sends, cancel pending sends, and send them immediately.
- Set and read document watchers, signer capacities, and notification delivery/open timestamps.
- Estimate envelope reminder costs without sending notifications.
- Validate single or multiple fields with signer access codes on the credential-free transport.
- Upload JPEG signatures through `signerDocuments.uploadSignature` while retaining the PNG overload.

### Changed

- Use Gradle 9.9.2, Dokka 2.3.0, and the pinned setup-java 6.3.0 action.

### Fixed

- Reject unsupported signature image kinds before uploading.
- Derive full signing completion from signer flags when the API omits the assignment summary.

## [2.9.0] - 2026-11-11

### Added

- Envelope creation, cost estimates, document ordering, activities, downloads, reminders and lifecycle operations.
- Embedded-signing origins and short-lived sessions, spending ceilings and creation idempotency keys.
- Workspace usage, signing entitlements, alert policy and personal push preferences.
- Signer branding, certified-copy delivery and token downloads, envelope expansions and filters.
- Webhook test delivery, overlapping secret rotation and dispatch duration; document certification timestamps.

### Fixed

- Signer confirmation sends contact numbers and explicit terms acceptance and handles empty success responses.
- Signer downloads carry the required access code; expired HTML links fail instead of returning PDF bytes.
- Nullable invitation URLs and reduced closed-signer projections are represented safely.
- Envelope and assignment validation rejects duplicate signers, unsupported embedded methods and invalid spending limits.

### Changed

- Use OkHttp 5.5.1, Android Gradle Plugin 9.5.1, Gradle 9.8.2 and the JDK 25.0.5 LTS build image.
- Retain Gson 2.14 for Android API 21 compatibility and update pinned CI actions.

## [2.8.2] - 2026-11-02

### Fixed

- Require every collect-assignment signer to own a field and normalize placement identifiers before sending the request.
- Derive signing progress from signer completion flags when an assignment summary is absent.
- Count Unicode code points in the 64-character tag-name limit.

## [2.8.1] - 2026-10-28

### Added

- GitHub Releases are created automatically from stable version tags after CI succeeds, using the matching changelog entry. Existing releases are preserved when a workflow is rerun.

## [2.8.0] - 2026-10-28

### Added

- Contract tracking: terms, filters, signed amendments, family reads, renewal and termination, with exact decimal values, explicit field clearing and optimistic concurrency.
- Contract lifecycle webhook events and owner notification preferences.
- Document-search sorting, paginated activities and the current workspace, assignment and webhook response fields.
- Inline template signers by email, name and WhatsApp number.

### Fixed

- Accept ISO-8601 WhatsApp delivery timestamps while preserving the epoch-seconds property.
- Allow clearing signer contact fields with empty strings and count Unicode characters in rename/decline limits.
- Let the API apply template role and certificate rules without requiring an additional template-read scope.
- Require HTTPS outside loopback for login, signer and OAuth clients; prevent transport paths from escaping the API root and disable HTTPS downgrade redirects.
- Redact signing and download URLs in model diagnostics; enforce exact OAuth issuer matching and case-insensitive authentication challenges.

### Changed

- Document asynchronous template creation, OAuth webhook-secret rotation and webhook hold/retry behavior.
- Use Android Gradle Plugin 9.3.3 and the published JDK 25 LTS container patch 25.0.4.1.

## [2.7.1] - 2026-10-19

### Fixed

- Assignment creation and cost estimation reject digital-certificate signers unless the assignment
  is virtual, using the stable `digital_certificate_requires_virtual_assignment` validation code.
- Template creation and estimation reject digital-certificate signers when placed fields would
  produce a collect assignment.

## [2.7.0] - 2026-10-16

### Added

- Biometric identity-document and face verification (`IdDocumentFaceMatchBasic`) in assignments and templates, with Email or WhatsApp invitations.
- Signer identity-verification status and hosted capture sessions requiring explicit consent.
- Account identity reviews, temporary evidence downloads, approval/rejection decisions, and identity webhook event constants.
- Exact-URL webhook endpoint filtering and deletion.
- `WebhookEndpoint.secret` preserves the one-time signing secret returned on creation when signing is enabled, including for OAuth applications.

### Fixed

- Template certificate signers must be alone in their signing step.
- Readiness polling recognizes documents awaiting identity review.
- Envelope errors preserve authentication challenges and rate-limit headers.
- Webhook verification rejects malformed base64 secrets and timestamp overflow.

### Changed

- Kotlin compiler 2.4.21; Java 17 consumer bytecode and Android API 21 minimum remain supported.
- Digital-certificate pricing examples use 0.5 credits per signature plus the notification; the cost estimate returns current prices.

## [2.6.1] - 2026-10-12

### Added

- `ApiException.retryAfter`, `rateLimitLimit`, `rateLimitRemaining` and `rateLimitReset` expose the
  `Retry-After` and `X-Rate-Limit-*` headers of a `429` (seconds; `null` when absent).
- `documents.sendAccessToken(documentId, email)` returns the new `AccessTokenDelivery`
  (`document`, `channel`, `recipient`).
- `signers.listDocumentsAsWorkspace(signerId, params)` and `signers.searchDocumentsAsWorkspace(signerId, search)`
  read a signer's documents with the workspace API key or bearer token.

### Changed

- Send-token requests send `{"channel": "email", "recipient": "<signer email>"}`. Email is the
  only channel the API offers, so `documents.sendToken(..., channel = "whatsapp")` now raises
  `ValidationException` before sending. Migration: call `sendAccessToken(documentId, signerEmail)`.
- `assignments.resetExpiration(documentId, assignmentId, null)` sends `{"expires_at": null}` to
  remove the expiration. A blank `expiresAt` now raises `ValidationException` instead of clearing it.
- The deprecated `UpdateSignerRequest.cpf` is sent as `government_id`, unchanged.
- Tag colors are sent without a leading `#`.

### Fixed

- A read retried after `429` with `Retry-After: 0` now waits the one-second backoff instead of
  retrying at once and meeting the same limit.

### Deprecated

- `documents.sendToken`; use `sendAccessToken`.

### Security

- Every method that takes a signer access code rejects a blank code before sending anything and
  sends only that code, never the API key or bearer token; workspace access to signer documents
  uses the new `AsWorkspace` methods.

## [2.6.0] - 2026-10-07

### Added

- Webhook endpoints: `webhooks.listEndpoints`, `createEndpoint`, `getEndpoint`, `updateEndpoint` and
  `deleteEndpoint`. An account has 1 endpoint, or up to 3 on paid plans.
- Webhook signing: `webhooks.getEndpointSecret` and `rotateEndpointSecret`, and
  `WebhookVerifier.verifySignature`, which checks Standard Webhooks `webhook-id`,
  `webhook-timestamp` and `webhook-signature` headers with a five-minute replay window.
- `WebhookDispatchParams.endpointId` filter and `WebhookDispatch.endpointId`.
- Two-factor authentication: `authentication.verifyMfa`, `listMfaMethods`, `startTotpEnrollment`,
  `confirmTotpEnrollment`, `regenerateRecoveryCodes` and `removeMfaMethod`.
- `MfaRequiredException`, thrown by `login` and `socialLogin` when a second factor is required.
- `CreateSignerRequest.governmentId`, `SignerSelf.governmentId`,
  `UploadAndRequestSignaturesRequest.SignerEntry.governmentId` and `OAuthTokens.issuedTokenType`.
- Constants `NotificationSenderType`, `CostBlockingReason`, `NotificationDeliveryStatus` and
  `MfaMethodType`.

### Changed

- `government_id` is sent as supplied; the API accepts CPF and CNPJ formatting, including
  alphanumeric CNPJ. The deprecated `CreateSignerRequest.cpf` is sent as `government_id`.
- `register`, `get` and `inactivate` act on the account's oldest webhook endpoint.

### Deprecated

- `WebhookVerifier.verify(payload, signature)`; use `verifySignature`.

## [2.5.2] - 2026-10-05

### Fixed

- Mutation requests disable all redirects and automatic connection retries.
- OAuth callbacks require the registered redirect address and reject duplicate parameters.
- Public OAuth registration, scope tokens and PKCE values are validated before requests.
- Malformed or incomplete OAuth responses raise `OAuthException.INVALID_RESPONSE`.
- Signer updates require a supplied field and reject blank names; decline reasons are limited to 2000 characters.
- Collect field placements require finite coordinates and dimensions; copy receiver IDs must be nonblank.
- Dot-segment path identifiers are rejected before sending requests.
- The minified consumer resolves the SDK version configured for the current build.

### Changed

- Build compiler: Kotlin 2.4.20, with Java 17 consumer bytecode and JDK 25 LTS runtime.
- API-key live tests default to sandbox; browser-assisted Public OAuth tests cover the connection lifecycle.
- Method reference and KDoc include expanded request and response payloads.

## [2.5.1] - 2026-09-25

### Changed

- Published to Maven Central. 2.4.1 (TLS 1.2 or newer) and 2.5.0 (OAuth changes) were tagged but never
  reached Maven Central; 2.5.1 carries both, and the SDK code is unchanged from 2.5.0.

### Removed

- The live environment job from CI. The opt-in live suite runs only from a local
  checkout with the `ASSINAFY_*` environment variables; no CI pipeline holds live credentials.

## [2.5.0] - 2026-09-25

### Migration

- Apps registered as `Confidential` must move to a new `Public` application, because an
  application's type cannot be changed: configure its `client_id` without `clientSecret`, discard the
  tokens issued to the old application, and have each user connect again. Until then every
  `client.oauth` call that uses the application raises `ValidationException`. See "Moving from a
  Confidential application" in the README.

### Added

- `DocumentVerification.agreementCode` carries the agreement code printed on the document certificate.
- `ApiException.challenge` carries the parsed `WWW-Authenticate: Bearer` challenge, so a `403` for a
  missing OAuth scope names the scope to reconnect with.
- `ApiHttpClient.postForm(path, fields)` sends an `application/x-www-form-urlencoded` body at most once.
  Its default implementation sends nothing and throws `UnsupportedOperationException`, so
  `ApiHttpClient` implementations written for earlier versions still compile and link.

### Changed

- OAuth token and revocation requests are form-encoded and sent exactly once. Neither the SDK nor
  OkHttp replays them after a dropped connection, a `408`/`503`, or a redirect, so a refresh never
  reuses a refresh token the server already rotated.
- `parseCallback` requires `iss` on every redirect, approvals and errors alike.
- `refresh` raises `OAuthException` `invalid_response` when a successful answer carries no new refresh
  token (missing, blank, or the one sent) instead of returning tokens without a usable replacement.

### Deprecated

- `OAuthConfig.clientSecret`, kept for source compatibility; it must stay `null`.

### Fixed

- Refresh-token lifetime: each refresh returns a refresh token valid for a fresh 30 days, and a
  connection expires only after 30 days without a refresh.
- Refresh guidance: after a failure that may have reached the server, never resend the same refresh
  token; continue only with a different, newer saved token, and otherwise ask the user to connect
  again. Only `UnknownHostException`, `ConnectException` and `SSLHandshakeException` are safe to
  retry. The example saves both returned tokens and builds later calls on the new access token.

### Security

- `client.oauth` never sends `client_secret`, which an APK cannot keep secret. A non-null
  `OAuthConfig.clientSecret` raises `ValidationException` before any request is sent.

## [2.4.1] - 2026-09-25

### Security

- The SDK's own HTTPS client now requires TLS 1.2 or newer; TLS 1.0 and 1.1 are refused. Clients supplied by the caller are unchanged.

## [2.4.0] - 2026-09-23

### Added

- `OAuthScope.WEBHOOKS_WRITE` requests permission to configure and deactivate a workspace webhook subscription.

## [2.3.0] - 2026-09-21

### Removed

- Sandbox support in the SDK and GitHub Actions. The live suite defaults to production.

## [2.2.0] - 2026-09-21

### Fixed

- Assignment creation and cost estimates require at least one signer for both `virtual` and `collect`, and send the `signers` key.

## [2.1.0] - 2026-09-20

### Added
- `client.oauth` implements the OAuth 2.1 authorization-code flow with mandatory PKCE, for
  applications acting in another user's workspace with that user's permission.
  `authorizationRequest` builds the authorization URL together with a fresh PKCE pair and `state`;
  `parseCallback` validates the redirect's `state` and `iss` before returning the code;
  `exchangeCode`, `refresh` and `revoke` cover the token lifecycle; `userInfo` reads OpenID Connect
  claims; `protectedResourceMetadata` and `authorizationServerMetadata` read the RFC 9728 and
  RFC 8414 discovery documents. An OAuth access token is used by passing it as
  `AssinafyClientConfig.token`.
- `OAuthConfig`, `OAuthTokens`, `PkcePair`, `UserInfo`, `ProtectedResourceMetadata`,
  `AuthorizationServerMetadata`, `OAuthChallenge` and `OAuthScope` model the flow.
  `PkcePair.generate()` produces an RFC 7636 verifier and its S256 challenge.
- `OAuthException` carries the flat `error`/`error_description` pair the OAuth endpoints return in
  place of the API's response envelope, with `isAccessDenied` and `isInvalidGrant` for the two cases
  callers branch on. `OAuthChallenge.parse` reads the `WWW-Authenticate` challenge that names a
  missing scope.
- `VerificationMethod` and `NotificationMethod` expose the signer channel values as constants,
  including `DigitalCertificate` for ICP-Brasil A1/A3 signing.
- `SignerReference.over(signerId, channel, step)` pairs a verification and notification channel, and
  `SignerReference.withDigitalCertificate(signerId, notifyBy, step)` requests certificate signing.
- `ApiHttpClient.getAbsolute(url)` fetches a full URL, for discovery documents published at the API
  host root and on the authorization server. Credentials remain restricted to the configured origin.

### Changed
- `README.md` is a self-contained guide covering the complete document lifecycle, the OAuth flow,
  and the signer channels, matching `README.en.md`.

## [2.0.3] - 2026-09-02

### Changed
- Release artifacts are signed and published publicly through Maven Central, so consumers no longer
  need GitHub Packages credentials.
- Release CI waits for Central validation and public availability, then builds the minified in-tree
  consumer using only the published coordinate.

## [2.0.2] - 2026-08-27

### Fixed
- `documents.sendToken` sends the required `recipient` and `channel` pair in one request; `channel` defaults to `email`.
- `assignments.create` and `assignments.estimateCost` accept exactly one notification method per
  signer, applying the same verification/notification coupling rules already enforced for documents
  created from a template.
- `documents.waitUntilReady` returns once a document reaches `certificating` instead of polling to
  its timeout; `DocumentStatus.READY` now lists every status from which metadata processing cannot
  advance further.

### Changed
- Continuous integration verifies with a fixed placeholder version, so cutting a release no longer
  requires editing the pipeline definitions.

## [2.0.1] - 2026-08-27

### Fixed
- Virtual assignments can now submit the contract-required empty signing item array after signer
  data confirmation.
- Assignment and template requests validate verification/notification coupling; assignments also validate digital-certificate step isolation.
- Custom API prefixes reject user information, query, and fragment components and resolve relative
  paths without string-concatenation ambiguity.
- The complete webhook event catalog is available through `WebhookEvent` constants.

### Changed
- Android Gradle Plugin 9.3.2, Temurin 25.0.4, and `setup-java` 6 are used by the build.

## [2.0.0] - 2026-08-21

### Breaking changes
- `DocumentListItem`, `DocumentUploadResponse`, `WorkspaceListItem`, and `TemplateListItem` are now
  Kotlin aliases of their complete models; 1.x consumers must recompile and handle nullable
  projection fields.
- Construct clients through `AssinafyClient.create`. Account and public/signer traffic use separate
  transports so long-lived credentials cannot reach public signing routes or cross-origin redirects.

### Added
- Typed resources for all current v1 account, assignment, authentication, document, field, signer,
  signing, tag, template, user, and webhook operations.
- Complete request/response models, user/account statistics (including digital-certificate counts),
  safe read-only rate-limit retries, coroutine cancellation, and credential-redacted diagnostics.
- API reference and Dokka documentation for the complete public surface.

### Changed
- Build baseline updated to stable Android API 37.0, Java 17 consumer bytecode, JDK 25 LTS, Gradle
  9.5, Android Gradle Plugin 9.3 with built-in Kotlin, and OkHttp 5.5.

## [1.2.0] - 2026-07-20

### Added
- **`documents.rename(id, name)`** → `PATCH /documents/{id}` (name required, ≤ 255 chars). Adds a
  `patch` verb to the HTTP transport (`ApiHttpClient`/`OkHttpApiClient`).
- **`documents.search(query?, status?, page?, perPage?, accountId?)`** → the lightweight
  `GET /accounts/{acc}/documents/search` endpoint (returns `DocumentListItem` pages).
- **`workspaces.getTheme(accountId)`** → `GET /accounts/{acc}/theme`, returning a new `AccountTheme`
  model, and **`workspaces.getLogo(accountId)`** → `GET /accounts/{acc}/logo` (raw bytes, or `null`
  when the account has no logo).

### Removed
- **`WebhookResource.delete()`** — `DELETE /accounts/{accountId}/webhooks/subscriptions` is not a
  routed endpoint (returns `404`), so the method could only ever throw at runtime. To stop
  deliveries, use `inactivate()` or overwrite the subscription with `register()`.

## [1.1.0] - 2026-06-05

### Fixed
- Consumer ProGuard/R8 rules ship in the AAR and preserve Gson model fields, `TypeToken` and reflection attributes.
- Binary response failures retain JSON or plain-text API error messages; empty binary responses raise an error.
- Optional model fields support null values, and empty response bodies raise an error.
- `findByEmail` searches every result page.
- Pagination headers are case-insensitive, and exception context preserves nullable response data.

### Added
- **Full request/response payload reference in the README** (placeholder payloads) plus KDoc across
  the public API.
- Constants for stringly-typed values: `DocumentArtifact.CERTIFICATE_PAGE`/`BUNDLE`, `SignatureType`,
  and `WebhookEvent`; `RegisterWebhookRequest.DEFAULT_EVENTS` and `Logger.NONE` are now public.
- `DocumentArtifacts.thumbnail` and assignment-context fields on `Signer` (`completed`,
  `verificationMethod`, `notificationMethods`, `step`, `notified`).
- Typed `ConfirmSignerDataRequest` overload for `DocumentResource.confirmSignerData`.
- **Opt-in `LiveIntegrationTest`** that exercises the real API when `ASSINAFY_API_KEY` /
  `ASSINAFY_ACCOUNT_ID` are set (skipped by default). Unit-test coverage expanded to 140 tests,
  including the OkHttp transport, `TemplateResource`, `waitUntilReady`, and webhook error handling.

### Changed
- The `AssinafyClient` primary constructor is now `internal`; construct via `AssinafyClient.create(...)`.
- `entries` / `editor_fields` request fields are typed as `List<Map<String, Any?>>` (R8-safe).
- `DEFAULT_MAX_WAIT_MS` raised to 120s (decoupled from the per-request timeout) for upload readiness.
- Dependency bumps: Gson 2.11.0, coroutines 1.9.0, JUnit 5.11.4, AssertJ 3.27.3.

### Tooling
- CI hardened: first-party GitHub Actions pinned to commit SHAs, Gradle wrapper validation added,
  formatting/dependency checks run on push, and `publish-snapshot` now `needs` the verification jobs
  and publishes a unique per-run `-SNAPSHOT` coordinate. Added Dependabot for Actions and Gradle.

## [1.0.2] - 2026-05-27

### Fixed
- **Duplicate-signer recovery.** `SignerResource.create` now treats the live duplicate-email error
  (HTTP **400**) as a signal to return the existing signer, keeping
  the call idempotent even under a create race.
- **`DocumentResource.isFullySigned`** no longer reports `true` for documents that are merely
  `metadata_ready` / `pending_signature`. It now requires the `certificated` status (or a complete
  assignment summary).
- **`AssignmentResource.resetExpiration`** accepts `null` to clear the expiration. The body is
  serialized with an explicit `{"expires_at": null}`.
- **Signature upload** now matches the documented contract: the image is sent as a raw binary body
  with `Content-Type: image/png` or `image/jpeg`. `uploadSignature` gained
  a `contentType` parameter (defaults to `image/png`).

### Added
- **Tags.** New `client.tags` resource (`list`, `create`, `update`, `delete`, with case-insensitive
  names and `force` delete) plus per-document attachment on `DocumentResource`
  (`listTags`, `addTags`, `replaceTags`, `detachTag`). `Tag` model added.
- **Assignment lifecycle.** `AssignmentResource.decline` and `listWhatsappNotifications`;
  `SignerReference.step` for sequential signing.
- **List filters.** `ListParams` gained `status`, `method`, and `tags` (serialized as a comma-separated
  `tags` value) for the documents/templates list endpoints.
- **Model completeness.** `DocumentDetails`/`DocumentListItem`/`DocumentUploadResponse` now surface
  `tags`, `signing_url`, and `template_id` as returned by the live API.

### Changed
- `AssinafyClient` constructor gained a `tags: TagResource` parameter (the factory wires it
  automatically). `ApiHttpClient.postSignature` takes a `contentType` argument.

### Tooling
- Added a project `.editorconfig` pinning ktlint to the IntelliJ IDEA code style so formatting is
  deterministic across ktlint versions. Version constant and Gradle `version` aligned to `1.0.2`. Removed the unused
  `targetSdk` from the library module (consumers own their own `targetSdkVersion`).

## [1.0.1] - 2026-05-11

### Fixed
- `ListParams.perPage` serializes as the `per-page` query key.
- Assignment responses expose `signing_urls` as `List<SigningUrl>` and `copy_receivers` as `List<Signer>`.
- `DocumentActivity` exposes ISO 8601 timestamps, an object-valued origin and its payload.
- Webhook dispatch timestamps use ISO 8601 strings; subscription URL and email are nullable.
- Workspace models expose `primary_color` and `secondary_color`.
- Webhook payloads expose `subject`, `object`, `origin` and `created_at`.
- `TemplateSigner.id` is required for document creation and optional for pricing.

### Removed
- `AssignmentResource.cancel()` (the endpoint `/accounts/{account_id}/signature-requests/{document_id}/cancel` returns 404 against the live API and is not in the public docs).

## [1.0.0] - 2026-05-06

### Added
- Initial release of the Assinafy Android SDK (Kotlin)
- `AssinafyClient` — primary entry point with configurable API key / token authentication
- `DocumentResource` — upload, list, details, download, thumbnail, activities, delete, `waitUntilReady`, `isFullySigned`, `getSigningProgress`, `createFromTemplate`, `estimateCostFromTemplate`, `verify`
- `SignerResource` — create (idempotent by email), get, list, update, delete, `findByEmail`
- `AssignmentResource` — create, `estimateCost`, `resetExpiration`, `resendNotification`, `estimateResendCost`
- `WebhookResource` — register, get, delete, inactivate, `listEventTypes`, `listDispatches`, `retryDispatch`
- `WorkspaceResource` — create, list, get, update, delete
- `TemplateResource` — list, get
- `WebhookVerifier` — HMAC-SHA256 signature verification, event parsing
- `uploadAndRequestSignatures` high-level helper
- Full Kotlin coroutines support (`suspend` functions throughout)
- Typed exceptions: `AssinafyException`, `ApiException`, `NetworkException`, `ValidationException`
- Pagination metadata parsed from `X-Pagination-*` response headers
- OkHttp-based HTTP client (`OkHttpApiClient`) with configurable timeout and interceptors
- Gson-based JSON serialisation / deserialisation
- Gradle Kotlin DSL build configuration
- Docker Compose test environment

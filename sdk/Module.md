# Module Assinafy Android SDK

Coroutine-based Kotlin client for the Assinafy v1 API. Start with `AssinafyClient.create`, then use
its typed account or credentialless signer resources. Account credentials belong only in trusted
processes; never embed them in a distributed Android application.

Every public declaration has KDoc. Exact HTTP methods, routes, authentication, request payloads,
response fields, and errors are centralized in the repository's
[API reference](https://github.com/assinafy/mobile-android-sdk/blob/main/docs/API_REFERENCE.md) and
[operation index](https://github.com/assinafy/mobile-android-sdk/blob/main/docs/API_COVERAGE.md).

Webhook endpoints (1, or up to 3 on paid plans) can sign deliveries with Standard Webhooks;
`WebhookVerifier.verifySignature` checks them on a server receiver. Users with two-factor
authentication finish `login` through `verifyMfa` after an `MfaRequiredException`, and manage their
authenticator and recovery codes through `authentication`.

For delegated workspace access, register a Public OAuth app and use PKCE. The client validates the
registered callback, parses flat token responses, refreshes rotating grants and revokes connections.
Kotlin 2.5.0 builds Java 17 consumer bytecode for Android API 21 and above.

Use `teams` to manage membership and visibility. Pass a team ID during upload or template creation
to limit access immediately. Workspace owners can maintain their identity and inspect member access.
Moving a template determines the team for future documents. Owners can require MFA for member
logins, choose document retention and restore hidden documents before erasure starts.
Paid plans can request approvals before signing and allow one-time signer handoff.
Read the verified participant's role with `signerDocuments.getWorkflow`. An approver can
approve or decline. A sender can preview and replace a pending signer with a workspace contact.
Signers may act in two capacities on one assignment with a single invitation and signature.
Assignments, templates and envelopes can require a stored signature image. Collect signing
requires signature and initials images. Certificate signing needs neither. Use an optional
idempotency key for immediate creation only. Inspect ApiException.code and fieldErrors on refusal.
Personal email and workspace policy settings include signer email delivery failures.
Assignments can require scrolling to the end. Report that action only after observing it on the
signing page. Pick-one fields use the choices stored when the assignment was created.
A signer can choose a persistent page and email language. The client's optional `acceptLanguage`
setting affects API messages only.

Identity-document and face verification uses hosted capture after explicit signer consent. The SDK
starts sessions, reads their state, downloads temporary reviewer evidence and submits account
review decisions. In-review signers can sign; certification waits for approval.

Contract tracking is exposed through `client.contracts`: create terms on an uploaded document, read
filtered pages, link signed amendments and renew or terminate with version preconditions. Monetary
amounts use BigDecimal and explicit clears preserve partial-update semantics. Contract events and
owner notification preferences accompany the signing workflow. All non-loopback API URLs require HTTPS.

Envelopes send ordered documents with one invitation per signer. Assignments and envelopes support
daily or weekly email reminders, and signers can disable them through their access code. Uploads
accept PDF, DOC, DOCX and ODT; guarded deletion can require a document to remain unassigned.
Embedded signing uses allowed origins and single-use sessions minted by a trusted backend. Creation
supports spending ceilings and explicit idempotency keys. Workspace entitlements, balances and notification policy are separate
from personal push preferences. Certified copies are delivered only to the original signing contact;
signer-facing downloads require a capability code, while account downloads remain authenticated.

Scheduled assignments and envelopes use `assignments.schedule` and `scheduleEnvelope`; list, cancel,
or send pending requests immediately through the same resource. Document watchers receive completion
notifications without document access. Signer capacities and delivery timestamps have separate reads.
These operations are part of the live contract.

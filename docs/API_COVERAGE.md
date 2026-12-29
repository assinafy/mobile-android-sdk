# Assinafy v1 operations

Integration mappings for the [live API contract](https://api.assinafy.com.br/v1/docs/openapi.json).

The current OpenAPI document defines 175 operations. This index also retains 12 deployed operations
that the document omits: 11 authentication, MFA, social-login and API-key routes plus the
single-template read. Of these 187 indexed operations, the SDK maps 185 directly: the hosted signing
page performs embed-token exchange, and distributed clients do not create personal API keys.

Account calls use an API key or scoped bearer token. Signer calls use the credential-free transport
and their access code. Download links carry their own token. Public OAuth uses PKCE without a client
secret; internal token-exchange grants are outside the Android client.

Creation of workspaces, teams, signers, fields, tags, uploaded documents, assignments, envelopes and
template documents accepts an optional `Idempotency-Key` header. For assignments, OAuth needs `documents:read` as well as
`documents:write` for a replay to return the original assignment. Scheduling accepts no key.
Assignments, envelopes and template documents support `require_signature_image`, `hide_signers` and
`hide_signer_count`. The settings also apply to scheduled assignments and envelopes. Personal email preferences and workspace policies
include `SignerEmailFailed`. Personal push preferences exclude it.

## Accounts

| Operation | SDK entry point | API security schemes |
|---|---|---|
| `GET /v1/accounts/{accountId}` | `workspaces.get` | apiKeyAuth, bearerAuth, oauth2 (account:read) |
| `PUT /v1/accounts/{accountId}` | `workspaces.update` | apiKeyAuth, bearerAuth |
| `DELETE /v1/accounts/{accountId}` | `workspaces.delete` | apiKeyAuth, bearerAuth |
| `GET /v1/accounts/{accountId}/theme` | `workspaces.getTheme` | apiKeyAuth, bearerAuth, oauth2 (account:read) |
| `GET /v1/accounts/{accountId}/customer` | `workspaces.getIdentity` | apiKeyAuth, bearerAuth |
| `PUT /v1/accounts/{accountId}/customer` | `workspaces.updateIdentity` | apiKeyAuth, bearerAuth |
| `GET /v1/accounts/{accountId}/usage` | `workspaces.getUsage` | apiKeyAuth, bearerAuth |
| `GET /v1/accounts/{accountId}/logo` | `workspaces.getLogo` | apiKeyAuth, bearerAuth, oauth2 (account:read) |
| `POST /v1/accounts/{accountId}/logo` | `workspaces.uploadLogo` | apiKeyAuth, bearerAuth |
| `DELETE /v1/accounts/{accountId}/logo` | `workspaces.deleteLogo` | apiKeyAuth, bearerAuth |
| `GET /v1/accounts` | `workspaces.list` | apiKeyAuth, bearerAuth, oauth2 |
| `POST /v1/accounts` | `workspaces.create` | apiKeyAuth, bearerAuth |
| `GET /v1/accounts/{accountId}/notification-policy` | `workspaces.getNotificationPolicy` | apiKeyAuth, bearerAuth |
| `PUT /v1/accounts/{accountId}/notification-policy` | `workspaces.updateNotificationPolicy` | apiKeyAuth, bearerAuth |
| `GET /v1/accounts/{accountId}/stats` | `workspaces.getStats` | apiKeyAuth, bearerAuth, oauth2 (account:read) |
| `GET /v1/accounts/{accountId}/document-retention` | `workspaces.getDocumentRetention` | apiKeyAuth, bearerAuth |
| `PUT /v1/accounts/{accountId}/document-retention` | `workspaces.setDocumentRetention` | apiKeyAuth, bearerAuth |
| `GET /v1/accounts/{accountId}/document-retention/hidden` | `workspaces.listHiddenDocuments` | apiKeyAuth, bearerAuth |
| `PUT /v1/accounts/{accountId}/document-retention/hidden/{documentId}/restore` | `workspaces.restoreHiddenDocument` | apiKeyAuth, bearerAuth |

## Documents

| Operation | SDK entry point | API security schemes |
|---|---|---|
| `GET /v1/documents/{documentId}/activities` | `documents.activities` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `GET /v1/accounts/{accountId}/documents` | `documents.list` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `POST /v1/accounts/{accountId}/documents` | `documents.upload` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `GET /v1/accounts/{accountId}/documents/search` | `documents.search` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `GET /v1/documents/statuses` | `documents.getStatuses` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `GET /v1/documents/{documentId}/retention` | `documents.getRetention` | apiKeyAuth, bearerAuth |
| `PUT /v1/documents/{documentId}/retention/keep` | `documents.keep` | apiKeyAuth, bearerAuth |
| `GET /v1/documents/{documentId}` | `documents.details` / `signerDocuments.details` | apiKeyAuth, bearerAuth, signerAccessCode, oauth2 (documents:read) |
| `PUT /v1/documents/{documentId}/cancel` | `documents.cancel` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `DELETE /v1/documents/{documentId}` | `documents.delete` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `PATCH /v1/documents/{documentId}` | `documents.rename` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `GET /v1/documents/{documentId}/download/{artifactName}` | `documents.download` / `signerDocuments.downloadOriginal` | apiKeyAuth, bearerAuth, signerAccessCode, oauth2 (documents:read) |
| `GET /v1/documents/{documentSignatureHash}/verify` | `documents.verify` | Public |
| `GET /v1/accounts/{accountId}/documents/{documentId}/tags` | `documents.listTags` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `PUT /v1/accounts/{accountId}/documents/{documentId}/tags` | `documents.replaceTags` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `POST /v1/accounts/{accountId}/documents/{documentId}/tags` | `documents.addTags` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `DELETE /v1/accounts/{accountId}/documents/{documentId}/tags/{tagId}` | `documents.detachTag` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `GET /v1/documents/{documentId}/thumbnail` | `documents.thumbnail` / `signerDocuments.thumbnail` | apiKeyAuth, bearerAuth, signerAccessCode, oauth2 (documents:read) |
| `GET /v1/documents/{documentId}/pages/{pageId}/download` | `documents.downloadPage` / `signerDocuments.downloadPage` | apiKeyAuth, bearerAuth, signerAccessCode, oauth2 (documents:read) |
| `POST /v1/accounts/{accountId}/templates/{templateId}/documents` | `documents.createFromTemplate` | apiKeyAuth, bearerAuth, oauth2 (templates:write) |
| `POST /v1/accounts/{accountId}/templates/{templateId}/documents/estimate-cost` | `documents.estimateCostFromTemplate` | apiKeyAuth, bearerAuth, oauth2 (templates:write) |

## Assignments

| Operation | SDK entry point | API security schemes |
|---|---|---|
| `GET /v1/documents/{documentId}/signers/{signerId}/replacement` | `assignments.previewReplacement` | apiKeyAuth, bearerAuth |
| `POST /v1/documents/{documentId}/signers/{signerId}/replacement` | `assignments.replaceSigner` | apiKeyAuth, bearerAuth |
| `GET /v1/assignments` | `assignments.list` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `POST /v1/documents/{documentId}/assignments` | `assignments.create` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `POST /v1/documents/{documentId}/assignments/estimate-cost` | `assignments.estimateCost` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `PUT /v1/documents/{documentId}/assignments/{assignmentId}/signers/{signerId}/resend` | `assignments.resendNotification` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `POST /v1/documents/{documentId}/assignments/{assignmentId}/signers/{signerId}/estimate-resend-cost` | `assignments.estimateResendCost` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `PUT /v1/documents/{documentId}/assignments/{assignmentId}/reset-expiration` | `assignments.resetExpiration` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `GET /v1/documents/{documentId}/assignments/{assignmentId}/signers/{signerId}/identity-verification` | `assignments.getIdentityVerification` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `GET /v1/documents/{documentId}/assignments/{assignmentId}/signers/{signerId}/identity-verification/images/{name}` | `assignments.downloadIdentityVerificationImage` | apiKeyAuth, bearerAuth |
| `POST /v1/documents/{documentId}/assignments/{assignmentId}/signers/{signerId}/identity-verification/review` | `assignments.reviewIdentityVerification` | apiKeyAuth, bearerAuth |
| `GET /v1/documents/{documentId}/assignments/{assignmentId}/whatsapp-notifications` | `assignments.listWhatsappNotifications` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |

## Authentication

| Operation | SDK entry point | API security schemes |
|---|---|---|
| `POST /v1/login` | `authentication.login` | Public |
| `PUT /v1/authentication/request-password-reset` | `authentication.requestPasswordReset` | Public |
| `PUT /v1/authentication/reset-password` | `authentication.resetPassword` | Public |
| `PUT /v1/authentication/change-password` | `authentication.changePassword` | apiKeyAuth, bearerAuth |
| `POST /v1/authentication/mfa/verify` | `authentication.verifyMfa` | Public |
| `GET /v1/users/self/mfa` | `authentication.listMfaMethods` | apiKeyAuth, bearerAuth |
| `POST /v1/users/self/mfa/totp` | `authentication.startTotpEnrollment` | apiKeyAuth, bearerAuth |
| `PUT /v1/users/self/mfa/totp/confirm` | `authentication.confirmTotpEnrollment` | apiKeyAuth, bearerAuth |
| `POST /v1/users/self/mfa/recovery-codes` | `authentication.regenerateRecoveryCodes` | apiKeyAuth, bearerAuth |
| `DELETE /v1/users/self/mfa/{customId}` | `authentication.removeMfaMethod` | apiKeyAuth, bearerAuth |
| `POST /v1/authentication/social-login` | `authentication.socialLogin` | Public |
| `POST /v1/auth/link-social-login` | `authentication.linkSocialLogin` | apiKeyAuth, bearerAuth |
| `GET /v1/users/api-keys` | `authentication.getApiKey` | apiKeyAuth, bearerAuth |
| `POST /v1/users/api-keys` | Not exposed by the mobile SDK | apiKeyAuth, bearerAuth |
| `DELETE /v1/users/api-keys` | `authentication.deleteApiKey` | apiKeyAuth, bearerAuth |

## Contracts

| Operation | SDK entry point | API security schemes |
|---|---|---|
| `GET /v1/accounts/{accountId}/contracts` | `contracts.list` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `GET /v1/accounts/{accountId}/documents/{documentId}/contract` | `contracts.get` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `PUT /v1/accounts/{accountId}/documents/{documentId}/contract` | `contracts.update` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `GET /v1/accounts/{accountId}/documents/{documentId}/contract/related` | `contracts.related` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `POST /v1/accounts/{accountId}/documents/{documentId}/contract/renew` | `contracts.renew` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `POST /v1/accounts/{accountId}/documents/{documentId}/contract/terminate` | `contracts.terminate` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |

## Embedded Signing

| Operation | SDK entry point | API security schemes |
|---|---|---|
| `GET /v1/accounts/{accountId}/embed-origins` | `embeddedSigning.listOrigins` | apiKeyAuth, bearerAuth |
| `POST /v1/accounts/{accountId}/embed-origins` | `embeddedSigning.addOrigin` | apiKeyAuth, bearerAuth |
| `PUT /v1/accounts/{accountId}/embed-origins/{originId}` | `embeddedSigning.updateOrigin` | apiKeyAuth, bearerAuth |
| `DELETE /v1/accounts/{accountId}/embed-origins/{originId}` | `embeddedSigning.deleteOrigin` | apiKeyAuth, bearerAuth |
| `POST /v1/documents/{documentId}/assignments/{assignmentId}/signers/{signerId}/embed-sessions` | `embeddedSigning.createSession` | apiKeyAuth, bearerAuth |
| `POST /v1/embed/sessions/{token}/exchange` | `Hosted embed page only; integrations use embeddedSigning.createSession` | Public |

## Envelopes

| Operation | SDK entry point | API security schemes |
|---|---|---|
| `GET /v1/accounts/{accountId}/envelopes` | `envelopes.list` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `POST /v1/accounts/{accountId}/envelopes` | `envelopes.create` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `POST /v1/accounts/{accountId}/envelopes/estimate-cost` | `envelopes.estimateCost` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `GET /v1/accounts/{accountId}/envelopes/{envelopeId}` | `envelopes.get` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `DELETE /v1/accounts/{accountId}/envelopes/{envelopeId}` | `envelopes.delete` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `PATCH /v1/accounts/{accountId}/envelopes/{envelopeId}` | `envelopes.update` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `GET /v1/accounts/{accountId}/envelopes/{envelopeId}/activities` | `envelopes.activities` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `GET /v1/accounts/{accountId}/envelopes/{envelopeId}/download/{artifactName}` | `envelopes.download` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `PUT /v1/accounts/{accountId}/envelopes/{envelopeId}/cancel` | `envelopes.cancel` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `PUT /v1/accounts/{accountId}/envelopes/{envelopeId}/signers/{signerId}/resend` | `envelopes.resendNotification` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `POST /v1/accounts/{accountId}/envelopes/{envelopeId}/documents` | `envelopes.addDocument` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `DELETE /v1/accounts/{accountId}/envelopes/{envelopeId}/documents/{documentId}` | `envelopes.removeDocument` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |

## Fields

| Operation | SDK entry point | API security schemes |
|---|---|---|
| `GET /v1/accounts/{accountId}/fields` | `fields.list` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `POST /v1/accounts/{accountId}/fields` | `fields.create` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `GET /v1/accounts/{accountId}/fields/{fieldId}` | `fields.get` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `PUT /v1/accounts/{accountId}/fields/{fieldId}` | `fields.update` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `DELETE /v1/accounts/{accountId}/fields/{fieldId}` | `fields.delete` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `POST /v1/accounts/{accountId}/fields/{fieldId}/validate` | `fields.validate / validateAsSigner` | apiKeyAuth, bearerAuth, signerAccessCode, oauth2 (documents:write) |
| `POST /v1/accounts/{accountId}/fields/validate-multiple` | `fields.validateMultiple / validateMultipleAsSigner` | apiKeyAuth, bearerAuth, signerAccessCode, oauth2 (documents:write) |
| `GET /v1/field-types` | `fields.listTypes` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |

## Users

| Operation | SDK entry point | API security schemes |
|---|---|---|
| `GET /v1/users/self/notification-preferences` | `users.getNotificationPreferences` | apiKeyAuth, bearerAuth |
| `PUT /v1/users/self/notification-preferences` | `users.updateNotificationPreferences` | apiKeyAuth, bearerAuth |
| `GET /v1/users/self/push-preferences` | `users.getPushPreferences` | apiKeyAuth, bearerAuth |
| `PUT /v1/users/self/push-preferences` | `users.updatePushPreferences` | apiKeyAuth, bearerAuth |
| `GET /v1/users/self/stats` | `users.getStats` | apiKeyAuth, bearerAuth |
| `GET /v1/users/self` | `users.getCurrent` | apiKeyAuth, bearerAuth |

## OAuth

| Operation | SDK entry point | API security schemes |
|---|---|---|
| `POST /v1/oauth/token` | `oauth.exchangeCode / refresh` | Public |
| `POST /v1/oauth/revoke` | `oauth.revoke` | Public |
| `GET /v1/oauth/userinfo` | `oauth.userInfo` | oauth2 (openid) |
| `GET /.well-known/oauth-protected-resource` | `oauth.protectedResourceMetadata` | Public |

## Signing

| Operation | SDK entry point | API security schemes |
|---|---|---|
| `GET /v1/public/documents/{documentId}` | `documents.getPublic` | Public |
| `PUT /v1/public/documents/{documentId}/send-token` | `documents.sendAccessToken` | Public |
| `GET /v1/signers/workflow` | `signerDocuments.getWorkflow` | signerAccessCode |
| `POST /v1/signers/approve` | `signerDocuments.approve` | signerAccessCode |
| `POST /v1/signers/handoff` | `signerDocuments.handoff` | signerAccessCode |
| `GET /v1/signers/self` | `signerDocuments.self` | signerAccessCode |
| `GET /v1/sign/theme` | `signerDocuments.getTheme` | signerAccessCode |
| `GET /v1/sign/logo` | `signerDocuments.getLogo` | signerAccessCode |
| `GET /v1/signers/identity-verification` | `signerDocuments.getIdentityVerification` | signerAccessCode |
| `POST /v1/signers/identity-verification` | `signerDocuments.startIdentityVerification` | signerAccessCode |
| `GET /v1/signers/{signerId}/document` | `signerDocuments.getCurrent` | signerAccessCode |
| `GET /v1/sign` | `signerDocuments.getAssignment` | signerAccessCode |
| `POST /v1/documents/{documentId}/assignments/{assignmentId}` | `signerDocuments.sign` | signerAccessCode |
| `PUT /v1/documents/{documentId}/assignments/{assignmentId}/reject` | `signerDocuments.decline` | signerAccessCode |
| `PUT /v1/signers/documents/sign-multiple` | `signerDocuments.signMultiple` | signerAccessCode |
| `PUT /v1/signers/documents/decline-multiple` | `signerDocuments.declineMultiple` | signerAccessCode |
| `POST /v1/verify` | `signerDocuments.verifyEmail` | signerAccessCode |
| `PUT /v1/documents/{documentId}/signers/confirm-data` | `signerDocuments.confirmData` | signerAccessCode |
| `PUT /v1/signers/accept-terms` | `signerDocuments.acceptTerms` | signerAccessCode |
| `PUT /v1/signers/language` | `signerDocuments.setLanguage` | signerAccessCode |
| `PUT /v1/signers/stop-reminders` | `signerDocuments.stopReminders` | signerAccessCode |
| `POST /v1/signature` | `signerDocuments.uploadSignature` | signerAccessCode |
| `GET /v1/signature/{signatureType}` | `signerDocuments.downloadSignature` | signerAccessCode |
| `GET /v1/signers/{signerId}/documents` | `signerDocuments.list`, `signers.listDocumentsAsWorkspace` | apiKeyAuth, bearerAuth, signerAccessCode |
| `GET /v1/signers/{signerId}/documents/search` | `signerDocuments.search`, `signers.searchDocumentsAsWorkspace` | apiKeyAuth, bearerAuth, signerAccessCode |
| `GET /v1/signers/{signerId}/documents/{documentId}/download/{artifactName}` | `signerDocuments.download` | signerAccessCode |
| `POST /v1/sign/certified-copy` | `signerDocuments.resendCertifiedCopy` | signerAccessCode |
| `GET /v1/signers/downloads/{token}` | `signerDocuments.downloadCertifiedCopy` | Public |
| `GET /v1/signers/downloads/{token}/pades` | `signerDocuments.downloadCertifiedCopy(token, pades = true)` | Public |
| `POST /v1/signers/downloads/{token}/resend` | `signerDocuments.resendCertifiedCopyByToken` | Public |

## Signers

`signers.create` can reuse a contact by email with `documents:read`. When the optional lookup
reports that this scope is missing, the SDK submits the creation once with `documents:write`.

| Operation | SDK entry point | API security schemes |
|---|---|---|
| `GET /v1/accounts/{accountId}/signers` | `signers.list` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `POST /v1/accounts/{accountId}/signers` | `signers.create` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `GET /v1/accounts/{accountId}/signers/{signerId}` | `signers.get` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `PUT /v1/accounts/{accountId}/signers/{signerId}` | `signers.update` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `DELETE /v1/accounts/{accountId}/signers/{signerId}` | `signers.delete` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |

## Tags

| Operation | SDK entry point | API security schemes |
|---|---|---|
| `GET /v1/accounts/{accountId}/tags` | `tags.list` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `POST /v1/accounts/{accountId}/tags` | `tags.create` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `PUT /v1/accounts/{accountId}/tags/{tagId}` | `tags.update` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `DELETE /v1/accounts/{accountId}/tags/{tagId}` | `tags.delete` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |

## Templates

| Operation | SDK entry point | API security schemes |
|---|---|---|
| `GET /v1/accounts/{accountId}/templates` | `templates.list` | apiKeyAuth, bearerAuth, oauth2 (templates:read) |
| `GET /v1/accounts/{accountId}/templates/{templateId}` | `templates.get` | apiKeyAuth, bearerAuth |

## Webhooks

Subscriptions and endpoints can request `signature_request_delivered` and `signature_request_opened` for email invitations and reminders.

| Operation | SDK entry point | API security schemes |
|---|---|---|
| `GET /v1/accounts/{accountId}/webhooks/subscriptions` | `webhooks.get` | apiKeyAuth, bearerAuth, oauth2 (account:read) |
| `PUT /v1/accounts/{accountId}/webhooks/subscriptions` | `webhooks.register` | apiKeyAuth, bearerAuth, oauth2 (webhooks:write) |
| `PUT /v1/accounts/{accountId}/webhooks/inactivate` | `webhooks.inactivate` | apiKeyAuth, bearerAuth, oauth2 (webhooks:write) |
| `GET /v1/webhooks/event-types` | `webhooks.listEventTypes` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `GET /v1/accounts/{accountId}/webhooks` | `webhooks.listDispatches` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `POST /v1/accounts/{accountId}/webhooks/{historyId}/retry` | `webhooks.retryDispatch` | apiKeyAuth, bearerAuth, oauth2 (webhooks:write) |
| `GET /v1/accounts/{accountId}/webhooks/endpoints` | `webhooks.listEndpoints` | apiKeyAuth, bearerAuth, oauth2 (account:read) |
| `POST /v1/accounts/{accountId}/webhooks/endpoints` | `webhooks.createEndpoint` | apiKeyAuth, bearerAuth, oauth2 (webhooks:write) |
| `DELETE /v1/accounts/{accountId}/webhooks/endpoints` | `webhooks.deleteEndpointByUrl` | apiKeyAuth, bearerAuth, oauth2 (webhooks:write) |
| `GET /v1/accounts/{accountId}/webhooks/endpoints/{endpointId}` | `webhooks.getEndpoint` | apiKeyAuth, bearerAuth, oauth2 (account:read) |
| `PUT /v1/accounts/{accountId}/webhooks/endpoints/{endpointId}` | `webhooks.updateEndpoint` | apiKeyAuth, bearerAuth, oauth2 (webhooks:write) |
| `DELETE /v1/accounts/{accountId}/webhooks/endpoints/{endpointId}` | `webhooks.deleteEndpoint` | apiKeyAuth, bearerAuth, oauth2 (webhooks:write) |
| `GET /v1/accounts/{accountId}/webhooks/endpoints/{endpointId}/secret` | `webhooks.getEndpointSecret` | apiKeyAuth, bearerAuth |
| `POST /v1/accounts/{accountId}/webhooks/endpoints/{endpointId}/secret/rotate` | `webhooks.rotateEndpointSecret` | apiKeyAuth, bearerAuth, oauth2 (webhooks:write) |
| `POST /v1/accounts/{accountId}/webhooks/endpoints/{endpointId}/test` | `webhooks.testEndpoint` | apiKeyAuth, bearerAuth, oauth2 (webhooks:write) |

## Additional integration behavior

`templates.get` retains the deployed single-template read although it is absent from OpenAPI.
Certificate start/complete routes require the Web PKI browser extension; use the hosted signing
page for A1/A3 completion. Public request/response examples, overloads and compatibility extensions
are described in [API_REFERENCE.md](API_REFERENCE.md). Test prerequisites and live-test boundaries
are described in [TESTING.md](TESTING.md).

## Scheduled sending and delivery

These operations are part of the live contract.

| Operation | SDK entry point | API security schemes |
|---|---|---|
| `GET /v1/documents/{documentId}/signer-capacities` | `assignments.getSignerCapacities` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `GET /v1/documents/{documentId}/notification-history` | `assignments.getNotificationHistory` | apiKeyAuth, bearerAuth, oauth2 (documents:read) |
| `POST /v1/documents/{documentId}/scheduled-sends` | `assignments.schedule` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `POST /v1/accounts/{accountId}/scheduled-sends` | `assignments.scheduleEnvelope` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `GET /v1/accounts/{accountId}/scheduled-sends` | `assignments.listScheduledSends` | apiKeyAuth, bearerAuth, oauth2 (documents:read, documents:write) |
| `PUT /v1/accounts/{accountId}/scheduled-sends/{scheduledSendId}/cancel` | `assignments.cancelScheduledSend` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `PUT /v1/accounts/{accountId}/scheduled-sends/{scheduledSendId}/send` | `assignments.sendScheduledNow` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `GET /v1/documents/{documentId}/watchers` | `documents.listWatchers` | apiKeyAuth, bearerAuth |
| `PUT /v1/documents/{documentId}/watchers` | `documents.setWatchers` | apiKeyAuth, bearerAuth |
| `POST /v1/accounts/{accountId}/envelopes/{envelopeId}/signers/{signerId}/estimate-resend-cost` | `envelopes.estimateResendCost` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |

## Teams

| Operation | SDK entry point | API security schemes |
|---|---|---|
| `GET /v1/accounts/{accountId}/teams` | `teams.list` | apiKeyAuth, bearerAuth, oauth2 (teams:read) |
| `POST /v1/accounts/{accountId}/teams` | `teams.create` | apiKeyAuth, bearerAuth, oauth2 (teams:write) |
| `PUT /v1/accounts/{accountId}/teams/{teamId}` | `teams.update` | apiKeyAuth, bearerAuth, oauth2 (teams:write) |
| `DELETE /v1/accounts/{accountId}/teams/{teamId}` | `teams.delete` | apiKeyAuth, bearerAuth, oauth2 (teams:write) |
| `PUT /v1/accounts/{accountId}/teams/{teamId}/move` | `teams.moveAll` | apiKeyAuth, bearerAuth, oauth2 (teams:write) |
| `POST /v1/accounts/{accountId}/teams/{teamId}/members` | `teams.addMembers` | apiKeyAuth, bearerAuth, oauth2 (teams:write) |
| `DELETE /v1/accounts/{accountId}/teams/{teamId}/members/{userId}` | `teams.removeMember` | apiKeyAuth, bearerAuth, oauth2 (teams:write) |
| `GET /v1/accounts/{accountId}/members/{userId}/credentials` | `teams.getCredentialReach` | apiKeyAuth, bearerAuth |
| `PUT /v1/accounts/{accountId}/members/{userId}/credentials` | `teams.updateCredentialReach` | apiKeyAuth, bearerAuth |
| `PUT /v1/documents/{documentId}/team` | `teams.moveDocument` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `PUT /v1/accounts/{accountId}/envelopes/{envelopeId}/team` | `teams.moveEnvelope` | apiKeyAuth, bearerAuth, oauth2 (documents:write) |
| `PUT /v1/accounts/{accountId}/templates/{templateId}/team` | `teams.moveTemplate` | apiKeyAuth, bearerAuth, oauth2 (templates:write) |

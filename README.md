# SDK Android da Assinafy

*Português · [Read in English](README.en.md)*

Cliente Kotlin coroutine-first para a [API Assinafy v1](https://api.assinafy.com.br/v1/docs). Cobre documentos, signatários, assignments, assinatura pública, OAuth 2.1/PKCE, biometria, certificado ICP-Brasil A1/A3, templates, contratos, usuários, tags, campos e webhooks. Todos os métodos de rede são `suspend`.

## Requisitos e instalação

- Android API 21+, Java 17, TLS 1.2+, OkHttp 5, Gson, kotlinx-coroutines-core.
- Build do SDK: Kotlin 2.5.0, Gradle 9.9.4, AGP 9.5.3 e JDK 25 LTS.

```kotlin
dependencies { implementation("com.assinafy:assinafy-android-sdk:2.19.0") }
```

O AAR declara `INTERNET` e inclui regras R8 de consumidor. Veja [API_REFERENCE.md](docs/API_REFERENCE.md) para toda operação e payload, [API_COVERAGE.md](docs/API_COVERAGE.md) para o mapa de endpoints e [TESTING.md](docs/TESTING.md) para os testes.

## Credenciais e clientes

Chaves de API e tokens de conta são segredos de back-end: nunca os coloque no APK, logs, analytics ou armazenamento do dispositivo. Um app distribuído usa OAuth público com PKCE para agir no workspace do usuário, ou recebe do seu back-end apenas os dados necessários. O código de acesso do signatário também é uma credencial e só pertence à sessão de assinatura.

```kotlin
val backend = AssinafyClient.create(apiKey = apiKey, accountId = accountId)
val signerClient = AssinafyClient.create(AssinafyClientConfig())
```

O cliente mantém transportes separados para operações autenticadas, login/OAuth e assinatura pública. Credenciais são removidas em redirecionamentos para outra origem; mutações não seguem redirects, não usam retry automático e têm corpo one-shot. Reutilize uma instância por configuração.

## OAuth 2.1 público com PKCE

Registre uma aplicação **Public**, uma URI HTTPS exata e os escopos necessários. Android não consegue guardar `client_secret`; o SDK recusa qualquer valor não nulo.

```kotlin
val oauth = OAuthConfig(
    clientId = clientId,
    redirectUri = "https://app.example/oauth/callback",
    scopes = listOf(OAuthScope.DOCUMENTS_READ, OAuthScope.DOCUMENTS_WRITE, OAuthScope.OFFLINE_ACCESS),
)
val oauthClient = AssinafyClient.create(AssinafyClientConfig(oauth = oauth))
val attempt = oauthClient.oauth.authorizationRequest() // abra attempt.url em Custom Tab
val code = oauthClient.oauth.parseCallback(callbackUri, attempt) // valida URI, state e iss
val tokens = oauthClient.oauth.exchangeCode(code, attempt.pkce.codeVerifier)
val authorized = AssinafyClient.create(AssinafyClientConfig(token = tokens.accessToken, accountId = accountId))
```

O código expira em 60 segundos. Guarde `state` e o verifier só até a troca. O access token dura uma hora. Se `offline_access` foi consentido, cada `refresh(latestRefreshToken)` devolve um refresh token novo e invalida o anterior; persista o novo par atomicamente e nunca repita um refresh incerto. `revoke` encerra a conexão. Escopo insuficiente retorna `ApiException.challenge`; reconecte pedindo o escopo indicado, sem retry.

Em outros ambientes, leia `protectedResourceMetadata()` e configure `OAuthConfig.authorizationServerUrl` e `resource` com os valores anunciados; eles podem diferir do host da API. Produção usa `https://auth.assinafy.com.br`. Login com MFA lança `MfaRequiredException`; conclua com `authentication.verifyMfa(...)`.

Para limitar o acesso desde o upload, escolha uma equipe com `backend.teams.list()` e passe `teamId = equipe.id` a `documents.upload` ou `createFromTemplate`. Sem equipe, todo o espaço vê o documento. Use a mesma equipe para os documentos de um envelope. OAuth usa `teams:read` para listar e `teams:write` para administrar equipes como proprietário. Use `teams.moveTemplate` com `templates:write` para mudar a equipe dos próximos envios. Quando o template tem equipe, os documentos herdam essa equipe.

## Fluxo completo: documento até certificado

As operações de conta abaixo rodam no back-end confiável ou com OAuth autorizado. O upload aceita PDF, DOC, DOCX e ODT até 25 MB; formatos de escritório são convertidos em PDF.

```kotlin
val uploaded = backend.documents.upload(pdfBytes, "contrato.pdf")
val document = backend.documents.waitUntilReady(uploaded.id)
val signer = backend.signers.create(CreateSignerRequest("Pessoa Exemplo", "pessoa@example.com"))
val request = CreateAssignmentRequest(signers = listOf(SignerReference.ofId(signer.id)), maxTotalCredits = BigDecimal.ZERO)
val estimate = backend.assignments.estimateCost(document.id, request)
require(estimate.hasSufficientResources == true && estimate.totalCredits == 0.0)
request.idempotencyKey = requestId
val assignment = backend.assignments.create(document.id, request)
val invitationUrl = assignment.signingUrls?.firstOrNull { it.signerId == signer.id }?.url
```

Use um `requestId` único por documento e guarde-o antes do envio. Reutilize a chave apenas se a resposta da criação se perder. Com OAuth, peça também `documents:read` para recuperar o assignment. Uploads, signatários, campos, tags, times e workspaces também aceitam uma chave própria. Para `collect`, posicione ao menos um campo de cada signatário em `entries` com `DisplaySettings`, usando os IDs de `document.pages` e `fields.list()`. Para `virtual`, confirme os dados e passe uma lista vazia em `fieldValues`.

| Verificação | Notificação | Requisitos e conclusão |
|---|---|---|
| `Email` | `Email` | OTP por e-mail; padrão gratuito |
| `Whatsapp` | `Whatsapp` | OTP por WhatsApp; plano pago e custo de notificação |
| `IdDocumentFaceMatchBasic` | `Email` ou `Whatsapp` | CPF válido, entitlement, consentimento e captura hospedada |
| `DigitalCertificate` | `Email` ou `Whatsapp` | CPF/CNPJ, entitlement, assignment `virtual`, signatário sozinho no step; assinatura ICP-Brasil A1/A3 na página hospedada |

A API infere o método ausente e usa Email por padrão. Uma lista vazia também pede inferência. Cada signatário usa um canal. Consulte o preço com `estimateCost`. O exemplo limita o gasto a zero créditos.

O link retornado por Email é uma página de reenvio, sem acesso ao documento. Use o `accessCode` do convite entregue ao signatário, sem registrá-lo. O signatário pode desativar lembretes idempotentemente com `stopReminders(accessCode)`. O exemplo seguinte é para Email/Whatsapp; biometria e certificado seguem os fluxos abaixo:

```kotlin
val self = signerClient.signerDocuments.self(accessCode)
signerClient.signerDocuments.verifyEmail(accessCode, VerifySignerEmailRequest(otp))
val workflow = signerClient.signerDocuments.getWorkflow(accessCode)
require(workflow.role == ParticipantRole.SIGNER)
val documentToSign = signerClient.signerDocuments.getCurrent(self.id, accessCode)
signerClient.signerDocuments.confirmData(documentToSign.id, accessCode, ConfirmSignerDataRequest(email = "pessoa@example.com"))
require(acceptedTerms)
signerClient.signerDocuments.acceptTerms(accessCode)
val page = signerClient.signerDocuments.getAssignment(accessCode, null, expandEnvelope = true, expandScrollToEnd = true)
require(confirmedSignature && (page.requireScrollToEnd != true || reachedEnd))
signerClient.signerDocuments.sign(page.id, requireNotNull(page.assignment).id, accessCode, fieldValues, scrolledToEnd = reachedEnd)
```
Use `acceptedTerms`, `confirmedSignature` e `reachedEnd` apenas para ações reais do signatário. Defina `request.requireScrollToEnd = true` para exigir rolagem. Em campos `choice`, envie o texto exato de uma opção; em `checkbox`, passe um booleano a `SignAssignmentItemRequest` e, em campos numéricos, um número.
Para exigir imagem na assinatura virtual, defina `requireSignatureImage = true` no assignment, envelope ou template. Consulte `self.hasSignature` e `self.hasInitial`. Antes de assinar, envie a imagem fornecida pelo signatário com `signerClient.signerDocuments.uploadSignature(accessCode, png, SignatureType.SIGNATURE)` caso falte. Em `collect`, envie também a rubrica com `SignatureType.INITIAL` se necessário. Certificados dispensam imagens.
Em planos pagos, defina `hideSigners = true` no assignment, envelope ou template para que os signatários não vejam uns aos outros; `hideSignerCount = true` oculta também a quantidade. Não use com `DigitalCertificate`. Em `collect`, `fieldName` e `fieldRequired` ajustam o nome e a obrigatoriedade do campo somente neste documento.
Para biometria, leia `getIdentityVerification(accessCode)`. Somente quando `canStart == true`, obtenha consentimento explícito, chame `startIdentityVerification(accessCode, consent = true)` e abra a URL hospedada; não a registre nem armazene. Sessões Pending/InReview/Approved/Declined/Abandoned não são substituídas. A conta revisa com `assignments.getIdentityVerification`, baixa apenas as imagens nomeadas para uso temporário e decide com `reviewIdentityVerification`; rejeição cancela o documento.

Para `DigitalCertificate`, abra o convite entregue ao signatário em navegador compatível. A Assinafy conduz o handshake A1/A3; o app não recebe a chave privada nem chama as rotas da extensão. Após todos assinarem e as revisões terminarem:

```kotlin
val finalState = backend.documents.details(document.id) // depois do webhook DOCUMENT_READY
require(finalState.status == DocumentStatus.CERTIFICATED)
val pdf = backend.documents.download(document.id, DocumentArtifact.CERTIFICATED)
val verification = backend.documents.verify(requireNotNull(finalState.verificationCode))
```

Antes da conclusão, `documents.cancel(document.id)` cancela a coleta preservando arquivos e histórico; `documents.delete(id, unassignedOnly = true)` protege a exclusão de uploads ainda não atribuídos. Prefira webhooks a polling para `DOCUMENT_READY`, falhas, assinatura, identidade e contratos. Proprietários consultam `workspaces.getDocumentRetention(accountId)` e podem preservar um documento com `documents.keep(id)`. Use `workspaces.restoreHiddenDocument(accountId, id)` antes da exclusão definitiva, prevista para 30 dias após a ocultação. Desativar a retenção não restaura documentos.

Se o plano oferecer lembretes automáticos por e-mail, defina `request.reminder = ReminderFrequency.WEEKLY` antes de enviar. A pedido do signatário, use `signerClient.signerDocuments.setLanguage(accessCode, MessageLanguage.ENGLISH)` antes da verificação. A escolha vale para a página e os próximos e-mails nesse espaço. Para traduzir apenas as respostas da API, use `AssinafyClient.create(config, acceptLanguage = MessageLanguage.PORTUGUESE)`.

## Aprovação e troca de signatário

Em planos pagos, defina `request.approvers = listOf(ApproverReference(reviewerId))` antes de estimar. Use contatos distintos dos signatários, com Email ou Whatsapp. Todos precisam aprovar antes do primeiro convite de assinatura. A recusa encerra o pedido.

Depois do OTP, consulte `signerClient.signerDocuments.getWorkflow(accessCode)`. Para `ParticipantRole.APPROVER`, apresente o documento e registre a decisão expressa com `approve(accessCode, reachedEnd)` ou `decline(documentId, assignmentId, accessCode, reason)`. A aprovação não gera assinatura. Para `ParticipantRole.SIGNER`, siga o fluxo de assinatura acima.

Para permitir uma transferência, defina `allowHandoff = true` no pedido ou envelope. Só ofereça a opção quando `workflow.handoff` estiver disponível. Mostre os documentos e envie os IDs na mesma ordem com `handoff(accessCode, HandoffRequest(ids, name, reason, email = newEmail))`. Para Whatsapp, use `whatsappPhoneNumber`. O novo destinatário precisa se verificar. Os links pendentes anteriores expiram.

O remetente pode usar `assignments.previewReplacement(documentId, signerId)` e depois `replaceSigner(documentId, signerId, ReplaceSignerRequest(ids, newSignerId, reason, preview.credits))` com um contato existente. Use chave de API no backend ou token de login. Informe o motivo em até 255 caracteres. Em caso de 409, atualize a prévia e peça nova confirmação.

## Envelopes e assinatura incorporada

Para enviar vários PDFs juntos, faça upload e aguarde `metadata_ready` em todos, estime e crie:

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

A criação não garante entrega: consulte o histórico de notificações. Use `get`, `update`, `addDocument`, `removeDocument`, `resendNotification`, `cancel`, `download` e `delete`; excluir um envelope fechado preserva os documentos. Reutilize a chave somente ao repetir explicitamente a mesma criação. Templates também aceitam `idempotencyKey` e `maxTotalCredits`.

Para incorporar, registre uma origem HTTPS com `embeddedSigning.addOrigin` no backend e crie o signatário do assignment com `embedded=true` (Email/Whatsapp). Gere `createSession(documentId, assignmentId, signerId)` a cada abertura; carregue a URL uma vez, em cinco minutos, num iframe da origem autorizada. Não a registre nem faça prefetch. O app nativo abre essa página de integração hospedada; a Assinafy troca o token internamente.

`workspaces.get(accountId, expandSigningFeatures=true)` mostra permissões do plano; `getUsage` mostra saldos, tipo e recursos do plano. O proprietário consulta e altera os dados fiscais com `workspaces.getIdentity(accountId)` e `updateIdentity(accountId, request)`, sem OAuth. Política de alertas e preferências pessoais de push têm métodos separados, indisponíveis a OAuth de terceiros. Downloads do signatário exigem código e permitem apenas `original`; após assinar, consulte `certifiedCopy` e use `resendCertifiedCopy` para receber a cópia pelo canal original.

## Envios agendados e entrega

Para agendar assignments ou envelopes, omita `idempotencyKey`. Ao usar `copy()`, reaplique as opções mutáveis, como `reminder`, `approvers`, `allowHandoff`, `requireScrollToEnd`, `requireSignatureImage`, `hideSigners` e `hideSignerCount`.

Com um plano pago ou contrato ativo, use `assignments.schedule(document.id, request, sendAt)` com segundos Unix de uma hora a 90 dias no futuro, ou `scheduleEnvelope(scheduledRequest, sendAt)`. Nada é enviado ou cobrado antes da execução. Acompanhe `listScheduledSends`; `nextAttemptAt` indica um envio pendente adiado pelo limite diário. Cancele com `cancelScheduledSend` ou execute com `sendScheduledNow`; uma tentativa imediata recusada continua pendente. A expiração deve ocorrer pelo menos duas horas após o envio.

Passe `signAs = SignerCapacity.WITNESS` ao criar `SignerReference` para uma assinatura imediata ou agendada; consulte `getSignerCapacities`. Use `documents.setWatchers(document.id, contactIds)` para avisos de conclusão sem acesso ou arquivos, e `assignments.getNotificationHistory(document.id)` para horários de entrega/abertura. Consulte `envelopes.estimateResendCost` antes de reenviar um lembrete. Veja [payloads e disponibilidade por host](docs/API_REFERENCE.md).

Para receber alertas de falha por e-mail, configure `signerEmailFailed` nas preferências pessoais e `NotificationEvent.SIGNER_EMAIL_FAILED` na política da conta. Essa opção não se aplica ao push.

Em envelopes e templates, use `signAs` por signatário ou papel. Para assinar em duas qualidades, repita o mesmo ID no assignment com configurações iguais e dois valores distintos de `signAs`. Em `collect`, identifique a qualidade em cada campo desse contato e cubra ambas. O contato recebe um convite e assina uma vez. Reaplique `signAs` após copiar um campo ou papel.

## Webhooks

Crie um endpoint HTTPS com `signingEnabled = true`, guarde o `secret` retornado uma única vez e use os bytes crus do corpo. OAuth pode criar/rotacionar o segredo, mas não reler um segredo existente.

```kotlin
val endpoint = backend.webhooks.createEndpoint(
    CreateWebhookEndpointRequest("https://hooks.example/assinafy", "ops@example.com", events, signingEnabled = true),
)
val verifier = WebhookVerifier(requireNotNull(endpoint.secret))
require(verifier.verifySignature(rawBody, headers["webhook-id"], headers["webhook-timestamp"], headers["webhook-signature"]))
```

Para acompanhar e-mails de convite e lembrete, inclua `WebhookEvent.SIGNATURE_REQUEST_DELIVERED` e `WebhookEvent.SIGNATURE_REQUEST_OPENED`. Uma abertura pode vir de um robô. `testEndpoint` envia uma entrega de teste. Para trocar segredos sem interrupção, use `rotateEndpointSecret(id, keepPrevious=true)` e conclua a troca antes de `previousSecretExpiresAt` (24 horas). A verificação aplica HMAC-SHA256, comparação constante e janela antirreplay de 300 segundos. Só processe o evento depois dela e torne o consumidor idempotente por `webhook-id`. Para acompanhar aprovações e trocas, inclua `DOCUMENT_APPROVED`, `APPROVAL_REJECTED`, `SIGNER_HANDOFF` e `SIGNER_REPLACED`.

## Gestão de contratos

Faça upload do instrumento, guarde o ID e salve os termos. Dinheiro usa `BigDecimal`; envie o último `updatedAt` em toda mutação para receber `409` em escrita obsoleta.

```kotlin
val contract = backend.contracts.update(
    document.id,
    UpdateContractRequest(counterpartyName = "Empresa Exemplo", value = BigDecimal("1250.00"), currency = "BRL", endDate = "2027-12-31"),
) as DocumentContract
val renewed = backend.contracts.renew(document.id, RenewContractRequest(term = contract.term, updatedAt = contract.updatedAt))
backend.contracts.terminate(document.id, TerminateContractRequest("Encerrado por acordo", renewed.updatedAt))
```

Para aditivos, envie `parentDocumentId`, `relationType` e apenas o delta, depois use o fluxo normal de assinatura. `related` devolve a raiz e instrumentos; referências substituem a lista inteira; `clearFields` envia `null` explícito. Não repita mutações automaticamente.

## Recursos, respostas e erros

`client` expõe `authentication`, `oauth`, `workspaces`, `teams`, `documents`, `signers`, `signerDocuments`, `assignments`, `templates`, `fields`, `tags`, `contracts`, `envelopes`, `embeddedSigning`, `users` e `webhooks`. Respostas comuns são desembrulhadas de `{status,message,data}`; OAuth é RFC flat. Listas devolvem `PaginatedResult`, com metadados dos headers e query `per-page`.

- `ValidationException`: entrada rejeitada antes da rede.
- Em `ApiException`, consulte `statusCode`, `code`, `fieldErrors`, `challenge` e `retryAfter`. Para `ApiErrorCode.SIGNATURE_MISSING`, peça a imagem antes de uma nova assinatura.
- `OAuthException`: erro OAuth flat. Em `userInfo`, `INVALID_TOKEN` pede refresh e `INSUFFICIENT_SCOPE`, nova conexão.
- Após `authentication.changePassword` com token de login, crie um cliente com `accessToken` quando ele vier na resposta; o token anterior deixa de valer.
- `NetworkException`: falha de I/O. Cancelamento de coroutine é preservado.

Somente `GET`/`HEAD`/`OPTIONS` repetem `429`, no máximo duas vezes e até 30 segundos. Use escopo estruturado (`viewModelScope`, `lifecycleScope`) e não bloqueie a main thread.

## Build e testes

```shell
docker compose build build
docker compose run --rm build ./gradlew :sdk:assembleRelease :sdk:test :sdk:lintDebug :sdk:ktlintCheck :sdk:dokkaGeneratePublicationHtml :sdk:publishReleasePublicationToMavenLocal :consumer-smoke:assembleRelease -Pversion=0.0.0-ci-SNAPSHOT --no-daemon
```

Testes live são opt-in, usam as variáveis `ASSINAFY_*` descritas em [TESTING.md](docs/TESTING.md) e mantêm escritas desativadas por padrão. O projeto segue SemVer e mantém as mudanças em [CHANGELOG.md](CHANGELOG.md).

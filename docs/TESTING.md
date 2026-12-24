# Building and testing

## Supported build environment

- Gradle Wrapper 9.9.4; use `./gradlew`, not a machine-wide Gradle installation.
- JDK 25 LTS to run Gradle and Android Gradle Plugin 9.5.3 with built-in Kotlin support and Kotlin compiler 2.5.0.
- Java 17 toolchain and bytecode for the published library.
- Android SDK platform 37.0 and Build Tools 37.0.0.
- Android API 21 minimum at runtime. The consuming application owns `targetSdk`.

The wrapper distribution checksum is pinned in `gradle/wrapper/gradle-wrapper.properties`. The
container base image and Android command-line tools are also checksum/digest pinned.

## Local verification

Install JDK 25 and Android SDK platform 37.0, make the Java 17 toolchain discoverable to Gradle,
then run:

```shell
./gradlew \
  :sdk:assembleRelease \
  :sdk:test \
  :sdk:lintDebug \
  :sdk:ktlintCheck \
  :sdk:dokkaGeneratePublicationHtml \
  :sdk:publishReleasePublicationToMavenLocal \
  :consumer-smoke:assembleRelease \
  --no-daemon \
  --stacktrace
```

Useful focused checks:

```shell
./gradlew :sdk:testDebugUnitTest --no-daemon
./gradlew :sdk:lintDebug :sdk:ktlintCheck --no-daemon
./gradlew :sdk:dokkaGeneratePublicationHtml --no-daemon
./gradlew :sdk:assembleRelease --no-daemon
```

AGP 9.5.3 exposes the library's configured debug unit-test variant; `:sdk:test` is the aggregate
task and runs every configured unit-test variant.

Test reports are written below `sdk/build/reports/tests/` and
`sdk/build/test-results/`. Android lint writes `sdk/build/reports/lint-results-debug.*`; the release
AAR is below `sdk/build/outputs/aar/`. The consumer smoke publishes that AAR to Maven Local, resolves
the published coordinates from a separate minified app, and writes its unsigned APK below
`consumer-smoke/build/outputs/apk/release/`.

Unit tests replace the transport with `MockApiHttpClient` and assert the method, path, query and
serialized body of every request as well as the parsed response. Among them, `WebhookEndpointTest`
covers the webhook endpoint and signing-secret operations and the `endpoint_id` dispatch filter;
`WebhookSignatureTest` checks `WebhookVerifier.verifySignature` against the Standard Webhooks
specification's published test vector, plus tampering, replay-window and malformed-secret cases;
`MfaTest` covers the two-factor operations and the `MfaRequiredException` raised by login.
`IdentityVerificationTest` covers consent, credential separation, hosted session states, complete
account-review evidence, temporary binary downloads, decisions, note limits and biometric templates.
`TeamResourceTest` covers team visibility, moves, membership, access flags, owner identity and signer language.
`OkHttpApiClientTest` checks multipart team filing and localized requests on both transports.
The webhook suite also checks one-time secrets, URL filtering/deletion, invalid base64 and timestamp overflow.

## Reproducible Docker build

Docker is the shortest path when the host does not have the required JDK and Android SDK:

```shell
docker compose build --pull
docker compose run --rm test
docker compose run --rm build
```

The `test` service runs the SDK tests. The `build` service runs the complete module build, including
compilation, tests, Android lint, and packaging tasks selected by Gradle's `build` lifecycle.

## Opt-in live integration tests

Live tests are skipped by JUnit assumptions unless their environment is supplied. Keep every value
in a local secret manager or a temporary owner-readable environment file; never put values in Gradle files, shell history,
test source, commits, reports, or issue comments.

| Environment variable | Purpose |
|---|---|
| `ASSINAFY_API_KEY` | API credential |
| `ASSINAFY_ACCOUNT_ID` | Existing account used by the checks |
| `ASSINAFY_BASE_URL` | v1 endpoint override; defaults to `https://sandbox.assinafy.com.br/v1` |
| `ASSINAFY_TEST_EMAIL` | First test recipient for flows that require one |
| `ASSINAFY_TEST_EMAIL_2` | Second test recipient for multi-signer flows |
| `ASSINAFY_SIGNER_ACCESS_CODE` | Optional disposable signer-flow code |
| `ASSINAFY_REQUIRE_LIVE` | Fail instead of skip when base live credentials are absent; set locally |
| `ASSINAFY_LIVE_WRITES` | Explicit opt-in gate for tests that create, update, or delete real data |

After setting the needed variables outside the repository, run the read-only suite:

```shell
./gradlew \
  :sdk:testDebugUnitTest \
  --tests 'com.assinafy.sdk.live.*' \
  --rerun-tasks \
  --no-daemon \
  --stacktrace
```

The read-only smoke test exercises document statuses/search, account details/theme/logo, signer
listing, fields, templates, users, webhook history/event types, and tags. It does not send messages
or modify account state. Separate read-only tests list webhook endpoints (with an `endpoint_id`
dispatch filter) and read the two-factor status.

The discovery check sends no credential, but shares the suite's API-key/account opt-in gate so
ordinary unit runs remain offline. It reads the resource metadata and the issuer it advertises.
An optional endpoint that returns 404 is reported as a named JUnit skip ("… is not deployed on this
host"); the webhook endpoint and two-factor tests skip this way on a host that has not deployed
those routes. Fixture-dependent tests
also report a skip when the account has no suitable document, signer, or template.

Write tests require the additional `ASSINAFY_LIVE_WRITES` opt-in. They exercise reversible
preference, field, signer (with `government_id`), document, assignment, notification, tag, and
compatible-template flows. With a disposable `ASSINAFY_SIGNER_ACCESS_CODE`, they also stop signer
reminders twice to confirm the operation is idempotent. The signed webhook endpoint lifecycle creates an inactive endpoint
with signing enabled, read and rotate its secret, disable signing, and delete it.
Additional write checks use an isolated disposable workspace for branding and signed endpoint
creation, rotation, re-enabling signing and deletion. Separate checks exercise exact-URL filtering/deletion, one-time secrets, tag
colors and verification-method estimates. Hosts without the biometric status catalog or exact-URL filtering report named feature-deployment skips. A 403 on an estimate is recorded as a feature gate,
not successful paid-method execution. Notification tests skip unless both disposable recipient
addresses are supplied. Biometric capture/review completion needs an entitled host and purpose-created
signer session; certificate completion runs in Assinafy's web flow.
Live scenarios are paced to stay within the shared host's per-minute request limit.
Every created record uses a unique SDK test name and cleanup runs even after a failed assertion. Run
them only against an isolated live account; confirm the base URL and account before enabling the
gate.

Never use live automation to rotate/revoke API keys, change passwords, delete an existing account,
overwrite an existing webhook, or submit a real signature. Password, social-login, OTP, signer-code,
and notification success paths require purpose-created disposable state; unit contract tests cover
their exact requests when such state is unavailable.

## Browser-assisted Public OAuth lifecycle

`LiveOAuthTest` uses production auth and a Public OAuth app; it requires no API key. The requested
scopes are `documents:read`, `account:read`, `openid` and `offline_access`. It reads the selected
workspace and documents, checks the missing-scope challenge, refreshes once, reads with the rotated
access token, revokes the latest tokens in `finally`, and checks that the revoked grant is refused.
It never replays the old refresh token while the connection is active.

| Variable | Purpose |
|---|---|
| `ASSINAFY_OAUTH_CLIENT_ID` | Public app identifier; never a client secret |
| `ASSINAFY_OAUTH_REDIRECT_URI` | Registered HTTPS callback ending in `/callback` |
| `ASSINAFY_OAUTH_CALLBACK_DIR` | Directory visible to the test JVM, containing callback/URL files |

Prepare an empty directory outside the checkout with permissions `0700`. A local callback server
must write the incoming `/callback?...` request target to `callback.txt` atomically and with
permissions `0600`, without logging the URL or authorization code. For example:

```python
import os
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

callback_dir = Path(os.environ["ASSINAFY_OAUTH_CALLBACK_DIR"])

class Callback(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path.startswith("/callback?"):
            temporary = callback_dir / "callback.tmp"
            with os.fdopen(os.open(temporary, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), "w") as output:
                output.write(self.path)
            temporary.replace(callback_dir / "callback.txt")
        self.send_response(200)
        self.end_headers()
        self.wfile.write(b"OAuth callback received. You may close this tab.")

    def log_message(self, *args):
        pass

HTTPServer(("127.0.0.1", 18763), Callback).serve_forever()
```

Run this listener, then `cloudflared tunnel --url http://127.0.0.1:18763`. Register the tunnel's
HTTPS `/callback` URL in a temporary Public app at `app.assinafy.com.br`, with the four scopes above.
Set the client ID and redirect URI outside the checkout, then start:

```shell
docker compose run --rm \
  -v "$ASSINAFY_OAUTH_CALLBACK_DIR:/oauth-test" \
  -e ASSINAFY_OAUTH_CLIENT_ID \
  -e ASSINAFY_OAUTH_REDIRECT_URI \
  -e ASSINAFY_OAUTH_CALLBACK_DIR=/oauth-test \
  build ./gradlew :sdk:testDebugUnitTest \
  --tests 'com.assinafy.sdk.live.LiveOAuthTest' --no-daemon
```

The SDK writes `authorization-url.txt` to the mounted directory. Open that URL in the system
browser, sign in to production auth and approve the temporary app for a test workspace. The test
waits up to ten minutes, exchanges the returned code immediately, and keeps the verifier and tokens
in memory. Stop the callback server and tunnel and remove the temporary directory after the run.
A failed token exchange may require a new browser authorization; do not reuse a code or refresh token.

Email and WhatsApp OTP success paths require controlled disposable recipients. Assinafy handles
A1/A3 certificate signing through its web signing flow; certificate completion is outside the SDK
test scope. SDK tests cover certificate-signing request serialization, channel validation and the
same webhook handling used by other signature methods. A passing offline suite does not establish
successful live OTP delivery. No existing account, credential, or subscription is deleted by this test.

## Continuous integration

GitHub Actions runs the complete Gradle verification set. Actions are commit-SHA pinned, checkout
persistence is disabled, job
permissions are read-only, concurrency cancels superseded pull-request work, and reports are uploaded
from the actual Android/Gradle output paths.

GitHub Actions does not run the live suite. It stays opt-in and runs from a local checkout with the
`ASSINAFY_*` environment variables, keeping live credentials out of every pipeline and fork.

## Release verification

Before the first Maven Central release, verify ownership of the `com.assinafy` namespace in Central
Portal and configure these protected release-pipeline variables:

| CI variable | Value |
|---|---|
| `CENTRAL_USERNAME` | A newly generated Central Portal user token name |
| `CENTRAL_PASSWORD` | The matching Central Portal user token password |
| `MAVEN_SIGNING_KEY_FILE` | File variable containing the ASCII-armored GPG private key |
| `MAVEN_SIGNING_PASSWORD` | Password for that GPG private key |

`MAVEN_SIGNING_KEY` may be used instead of the file variable. Never commit or print any of these
values. Before saving the private key, publish and re-fetch its unexpired public key from a
[keyserver accepted by Central](https://central.sonatype.org/publish/requirements/gpg/), then verify
a test signature uses the primary signing key rather than a signing subkey.

The protected `publish-release` job runs only for a protected semantic-version tag, uploads the
signed bundle with automatic publishing, and waits for Central to report `PUBLISHED`. The following
`verify-release` job waits for public availability and resolves the artifact in the minified
consumer app. If public propagation is transiently slow, retry only `verify-release`.

The GitHub CI workflow also runs for `v*` tags. After its full verification job passes, the
`release` job creates a GitHub Release using the matching `CHANGELOG.md` section. Tags must be
`vMAJOR.MINOR.PATCH` and match the version in `sdk/build.gradle.kts`; missing or empty notes fail
the job. Rerunning an existing release leaves it unchanged. Release creation uses `GITHUB_TOKEN`
with `contents: write` only in that job; verification keeps `contents: read`, SHA-pinned actions
and `persist-credentials: false`. No extra GitHub secret is needed.

GitHub Releases and Maven Central publishing run independently. A GitHub Release means GitHub CI
passed; release verification confirms Maven Central availability. Push `main` and the new annotated
tag only after approval, then check both services.

The release-script checks run without network access or credentials:

```shell
python3 -B -m unittest discover -s .github/scripts -p 'test_*.py'
```

Before tagging:

1. Run the full local verification command from a clean checkout.
2. Confirm no credential-like value or personal address is tracked.
3. Inspect the generated POM and AAR under `sdk/build/`.
4. Confirm `:consumer-smoke:assembleRelease` resolved the Maven-local artifact and ran R8.
5. Run read-only live checks; enable disposable writes only when the live account is confirmed.
6. Confirm the tag version is new; Maven Central versions cannot be replaced or deleted.
7. Push `main` and the new protected `vMAJOR.MINOR.PATCH` tag; require publishing, verification and
   the GitHub Release job to pass.

## Contract tracking and production reads

ContractResourceTest covers all six operations, every request field, omitted versus explicit null,
root/amendment responses, exact amounts, pagination, invalid input, version conflicts and cancellation.
The live suite reads contract lists and, when an existing fixture is available, contract/family details.
It never creates, renews or terminates production contracts with ASSINAFY_LIVE_WRITES=false.
Pricing checks cover Email, WhatsApp, biometric verification and certificates without creating an
assignment or sending invitations; they require an existing unassigned `metadata_ready` document.
Biometric/certificate checks include both notification channels.

A local .env may hold ASSINAFY_BASE_URL, ASSINAFY_API_KEY and ASSINAFY_ACCOUNT_ID; keep it mode 0600.
It is excluded from Git and Docker build contexts. Pass it explicitly with Docker's --env-file option;
the ordinary build does not load it. Use the read-only live gate against the target deployment.
Recipient-dependent OTP, hosted biometric capture, A1/A3 completion
and a fresh interactive Public OAuth consent require their separate fixtures; skipped tests are not
successful live coverage. Android API/R8 compilation does not replace execution on a physical device.

## Envelope and embedding scenarios

`EnvelopeResourceTest` and `IntegrationExtensionsTest` assert complete request bodies, paths,
filters, explicit nulls, idempotency headers, plan projections and credential-free signer requests.
Transport tests ensure idempotent creation still sends only once and HTML expiry pages fail binary reads.
Gson stays on 2.14 because 2.15 requires API 24; the library continues supporting API 21.

The isolated email-envelope live scenario uses one authorized `ASSINAFY_TEST_EMAIL`. It reuses an
existing matching signer without updating or deleting it; only a signer newly created by the test
is removed. It uploads three test PDFs, exercises contract terms/renewal/termination, estimates and
creates an envelope, repeats its idempotency key, updates order, mints an embed session, sends an
email reminder, adds/removes a document, downloads a ZIP, reads activities, cancels and deletes.
Cleanup targets only that scenario's unique names. A separate test creates, updates and removes its
own embed origin. Shared hooks, origins and preference settings are left intact by these scenarios.
Both need `ASSINAFY_LIVE_WRITES=true`. The envelope scenario requires a registered HTTPS embed
origin for the entire run, the relevant plan features and enough document and signer-email
allowance for invitations and reminders. The origin test removes its own registration on exit.

With an owner-readable ignored `.env` file, select only these write scenarios explicitly:

```shell
docker run --rm --platform linux/amd64 --env-file .env -e ASSINAFY_LIVE_WRITES=true \
  -v "$PWD:/app" mobile-android-sdk-build ./gradlew :sdk:testDebugUnitTest \
  --tests '*LiveIntegrationTest.isolated email envelope*' \
  --tests '*LiveIntegrationTest.isolated embed origin*' --no-daemon
```

These scenarios verify preparation, delivery requests and cleanup; they never submit a signature,
biometric consent or certificate. OTP completion, completed-copy delivery, fresh OAuth approval,
biometric capture/review and device-runtime tests need their own interactive fixtures. Mocked tests
and minified consumer compilation do not substitute for those success paths.

Scheduled-send request tests cover assignment/envelope bodies, pagination, capacity validation and
conflicts without mutation replay. Delivery tests cover watcher replacement/clearing, notification
timestamps, envelope reminder pricing, and PNG/JPEG uploads. Use the selected host's own credentials.

## Retention and signing fixtures

`DocumentLifecycleTest` checks explicit null and false values, owner-only routes, hidden-document
pagination, erasure errors, choice validation, signing declarations and optional projections.
Use a dedicated eligible workspace for retention changes. A policy update can affect older documents
and send notices. Restore only a document created for the test. Moving a template changes the
visibility of future sends, so use a disposable template. Never simulate signer consent or scrolling.
Use a delivered link with an A1-certified copy to exercise the optional PAdES download.

## Signature images and delivery settings

Use an unassigned document and a disposable email contact. Estimate the virtual assignment,
set a credit ceiling, enable `requireSignatureImage` and create it with a unique `idempotencyKey`.
An explicit same-key request should return the same assignment without a second invitation.
For schedules, omit the key and cancel the pending send before its deadline. Use the template
request overload to price the image setting. Check `SignerEmailFailed` in personal email settings
and workspace policy. It must be absent from push preferences. Keep shared settings unchanged.

A signer without stored images can receive `SignatureMissing` on a virtual document with the
requirement enabled. Collect signing also requires initials. Use only the signer's own images
and explicit consent. Keep live test files and credentials outside the repository.

## Approvals and transfers

`SigningWorkflowTest` exercises both transports, explicit approval, channel selection, ordered
document IDs, credit ceilings, stale replacements, and signing capacities in estimates and sends.
For end-to-end tests use disposable documents, contacts and a paid workspace. Include a reviewer
and enable handoff. Check that the first signing invitation waits for approval. Verify the recipient
through the intended channel before reading their workflow. Transfer only after confirmation.
Check the new recipient must verify independently and old pending links expire. Test sender
replacement on a separate eligible request with the previewed document order and credit ceiling.
Cancel open requests and remove only the records created for the test.

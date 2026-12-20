# Backend security audit

## Phase 1 baseline

Reviewed the tracked Java 21 and Spring Boot 4.1.1 backend at `a1ea584a7faa44be008f2a2bfa8427668542f377` on 2026-12-16. The review covered controllers, DTOs, services, persistence, authentication and authorization, AI and receipt handling, exports, configuration, Maven and Docker, CI presence, documentation, tests, and all 21 commits reachable from the local refs. The separate frontend's completed integration documentation informed the compatibility review. See the [API contract](FRONTEND_INTEGRATION_CONTRACT.md) and [test report](SECURITY_TEST_REPORT.md).

The most urgent source findings concern authentication abuse controls, financial data integrity when closing a month, and server-side receipt validation. The baseline table preserves the state observed during Phase 1. The remediation log records later changes. Severity reflects expected impact and exposure based on the source. Production exploitability and actual attack history were outside the evidence collected.

## Confirmed source findings

Paths ending in `.java` below are relative to `src/main/java/com/gitu/expense_tracker/`. Line numbers refer to the baseline commit. Each evidence entry is from static inspection unless stated otherwise.

| ID | Severity | Finding and affected lines | Root cause and impact | Existing protection and verification evidence | Remediation and status |
| --- | --- | --- | --- | --- | --- |
| BE-01 | High | Missing application-level abuse controls, `security/SecurityConfig.java:34–44`, `controller/AuthController.java:20–34`, `controller/ExpenseController.java:77–96,152–206,228–275` | Public login and registration and costly authenticated operations lack request budgets. Automated attempts or repeated AI/export requests can consume compute and provider quota. Hosting-level controls remain unverified. | BCrypt, bearer authentication, outbound connect/read timeouts, and upload size limits exist. The filter chain and controllers contain no application-level throttling or concurrency limit. | Add bounded per-account and trusted-client throttles, plus AI concurrency limits and a stable 429 response with `Retry-After`. **OPEN**, Phases 2 and 7. |
| BE-02 | Medium | Account enumeration and uneven login work, `service/AuthService.java:33–56`, `exception/GlobalExceptionHandler.java:89–98` | Duplicate registration has a distinct 409 response. BCrypt work is conditional on a user being found, so generic login errors alone leave a potential timing signal. | Email is normalized, the declared email index is unique, and both login failure cases use a generic 401. Code paths were verified. Timing magnitude and live index state remain unmeasured. | Equalize login work using a dummy hash and coordinate any change to duplicate registration with the frontend. **OPEN**, Phase 2. |
| BE-03 | Medium | Password validation does not match BCrypt byte limits, `dto/RegisterRequest.java:12–15`, `dto/LoginRequest.java:6–13`, `service/AuthService.java:39–55` | Registration checks character count and login only checks nonblank. Multibyte input can pass the DTO while exceeding the encoder's byte limit. Login email also lacks the registration length cap. | Registration enforces minimum length and login/register use BCrypt. Existing tests cover neither password byte boundaries nor legacy login compatibility. | Apply explicit UTF-8 byte validation and bound login input while preserving existing valid credentials. **OPEN**, Phase 2. |
| BE-04 | Medium | JWT lifecycle and configuration gaps, `security/JwtService.java:21–58`, `security/JwtAuthenticationFilter.java:29–50`, `src/main/resources/application.properties:11–13` | Key validity is checked on token use. Tokens carry email and lack configured issuer/audience checks and server-side logout revocation. A copied valid bearer remains usable until expiry under normal account state. | JJWT validates signatures and issued expirations. The filter reloads the account and checks email, and suppresses malformed-token details. Existing JWT tests passed. No signature bypass was established. | Fail fast on invalid configuration, define a compatible issuer/audience transition, minimize claims, and plan key rotation and revocation. **OPEN**, Phase 3. |
| BE-05 | High | Non-atomic archive and delete, `controller/ExpenseController.java:104–141` | Paged aggregation, archive insertion, and owner-wide deletion are separate operations. Overlapping writes can be deleted without being included in the snapshot, and a failure or retry can leave duplicate or inconsistent archives. | All queries are owner scoped. Archive save precedes delete, protecting against an archive-save failure. There is no transaction or idempotency boundary in this path. No production data loss was observed or investigated. | Design snapshot-consistent, idempotent archive closing with a transaction or equivalent and verify rollback on isolated MongoDB. **OPEN**, Phases 5 and 6. |
| BE-06 | High | Receipt trust before external processing, `service/ScreenshotService.java:37–73,94–120`, `controller/ExpenseController.java:181–206` | The service accepts the client MIME declaration and base64-encodes the original bytes before checking content or dimensions. Unsupported or malformed content and unnecessary image metadata can be sent to the provider. | Backend caps file and request size at 5 MB, allows only declared PNG/JPEG/WebP MIME types, and rejects empty files. The one upload unit test passed and covers an unsupported declared type. | Verify actual format, dimensions and decode bounds before sending. Strip unnecessary metadata while preserving frontend-supported formats. **OPEN**, Phase 10. |
| BE-07 | Medium | Inconsistent monetary and upload validation, `controller/ExpenseController.java:181–206,278–284`, `dto/ExpenseRequest.java:12–22`, `service/ScreenshotService.java:109–119` | The AI path stringifies untyped fields and uses precision/scale checks that do not enforce the same upper magnitude as manual entry. Validated extracted data is recorded immediately, so an incorrect extraction can become a financial record. | Both paths require positive amounts and bounded descriptions, and categories are allowlisted. Manual DTO validation tests passed. | Use the same strict decimal policy in both paths, validate response field types and sizes, and coordinate any review/confirm workflow separately. **OPEN**, Phases 6, 9 and 10. |
| BE-08 | Medium | Unbounded aggregate and export work, `controller/ExpenseController.java:144–177,228–299` | Offsets have no maximum. Insight and export traverse all owner records, and export buffers both the workbook and its result. Repeated requests can raise memory and database load. | Reads are owner scoped and page size is capped at 1,000. XLSX user text is stored in string cells, with an additional formula-prefix guard. | Set query and export budgets, use a stable bounded cursor or stream exports, and confirm frontend behavior at the limit. **OPEN**, Phases 6 and 7. |
| BE-09 | Medium | AI trust and failure handling gaps, `service/CategoryService.java:35–82`, `service/SavingsService.java:30–69`, `service/ScreenshotService.java:53–122`, `AppConfig.java:19–24` | Provider destination is configuration-driven without explicit HTTPS or host validation in code. Prompts include user data. Provider response types and output size lack consistent checks, and provider failures take different paths. Configuration control is required to redirect the key. | Groq credentials stay server-side in the reviewed design. Category output is allowlisted, the screenshot call limits completion tokens, and outbound timeouts are 5 seconds connect and 30 seconds read. No AI tools or model-controlled destination were identified. | Validate provider destination, minimize prompts, enforce typed bounded output and standardize fallbacks and safe errors. **OPEN**, Phase 9. |
| BE-10 | Medium | Local files can enter the Docker build context, `Dockerfile:1–10`, `.gitignore:1–33`, missing `.dockerignore` | Broad `COPY . .` can copy Git metadata, build output, or local sensitive configuration into build layers when building from a populated local checkout. Environment files also lack an explicit Git ignore rule. | Multi-stage build and non-root runtime copy only the JAR into the final image. No committed credential was established by the Phase 1 scans. | Exclude sensitive metadata and local files from Docker and Git, narrow `COPY`, update the pinned base images, and scan the result. **OPEN**, Phases 11 and 12. |
| BE-11 | Medium | Known affected POI dependency, `pom.xml:66–70`, `controller/ExpenseController.java:228–275` | `poi-ooxml:5.2.5` is in the affected range for CVE-2025-31672. The advisory concerns OOXML parsing, while the reviewed application creates XLSX exports and has no user-supplied Office parser route. | Dependency version and advisory were verified. Application reachability for this advisory was not demonstrated. Transitive and container analysis remain pending. | Move to a maintained patched version and verify export compatibility. **OPEN**, Phase 12. [Apache POI advisory](https://poi.apache.org/index.html?lang=eng) |
| BE-12 | Low | Inconsistent safe errors and observability, `exception/GlobalExceptionHandler.java:100–118`, `security/SecurityConfig.java:48–62` | The broad `IllegalArgumentException` handler returns exception messages, and the catch-all emits a generic 500 without an application diagnostic. The baseline context also initialized Spring's generated development user. | The generic 500 does not expose a stack trace in its response, and custom bearer configuration does not enable form or HTTP Basic login. Existing tests do not exercise error responses. | Allowlist public error messages, add redacted diagnostics and request correlation, and remove unused generated-user auto-configuration after regression checks. **OPEN**, Phases 2 and 13. |
| BE-13 | Low | Archive response exposes persistence shape, `controller/ExpenseController.java:144–149`, `entity/MonthlyArchive.java:13–22` | Returning the entity makes `ownerId` and future persistence fields part of serialization. Current owner-scoped access limits the exposure to the account's own metadata. | Regular expenses and authentication use explicit DTOs. Frontend documentation shows archive rendering does not require the owner identifier. | Return an explicit archive DTO and verify frontend shape. **OPEN**, Phase 4. |
| BE-14 | Low | No backend CI workflow or automated security gates, `.github/workflows/` absent at baseline, `Dockerfile:5` | Docker packaging skips tests and this repo has no tracked GitHub Actions workflow. Existing eight tests do not cover cross-account queries, auth HTTP behavior, CORS, transactional integrity, or real uploads. | Isolated Maven build and baseline tests pass. No other hosted gate was verified. | Add integration tests and CI with restricted permissions, dependency and secret scanning, and container verification. **OPEN**, Phases 14 and 15. |

## Unverified risks and existing controls

| ID | Risk | Evidence and verification required |
| --- | --- | --- |
| BE-R01 | High, Atlas trust and integrity | Review the actual network access list, TLS, database roles, backups, restore readiness, and installed indexes with authorized read-only access. The reviewed typed repository methods derive owner identity from the JWT principal. No unscoped expense lookup or query-string construction was found in the reviewed routes. Cross-account behavior and index enforcement need isolated integration tests. |
| BE-R02 | Medium, Render/browser boundary | Check production and preview origins, TLS and forwarded headers, authenticated caching policy, and browser-visible CORS behavior. Current code configures explicit default origins without credentialed CORS. Request headers are wildcarded, and no `Retry-After` exposure is present. CSRF is disabled for the current stateless bearer design. A future cookie design requires separate CSRF controls. |
| BE-R03 | Medium, build chain and host settings | Wrapper distribution integrity is unpinned in its properties. Image scanning, container startup, JDK patch verification, branch protection, deployment history and production configuration remain unverified. Docker was unavailable because its local Linux engine was stopped. |
| BE-R04 | Low, historical endpoint metadata | Gitleaks found zero matches. A targeted scan found one historical example blob with placeholder credentials and a database hostname whose status could not be verified. Example path `src/main/resources/application.properties.example`, historical snapshot `7d8d26d529fec2e80647c974d4a08690e7363586`. No endpoint or credential was tested. Review the hostname in Phase 11 without printing it. |

## Standards and order of work

- Authentication, access control, cryptography, supply chain, configuration and logging map to the [OWASP Top 10](https://owasp.org/Top10/2025/).
- Owner checks, authentication, resource consumption, API configuration and upstream AI handling map to API1, API2, API4, API8 and API10. [OWASP API Security Top 10](https://owasp.org/API-Security/editions/2023/en/0x11-t10/)
- Instructions from untrusted text or images, sensitive inputs, provider output validation and inference quotas map to prompt injection, sensitive information disclosure, improper output handling and unbounded consumption. The repository contains no model-controlled tools. [OWASP GenAI Security Project](https://genai.owasp.org/llm-top-10/)

Start with password and login defenses, then JWT and owner isolation, persistence and financial integrity, quotas and HTTP controls, and AI and receipts in their approved order. Production readiness requires an isolated end-to-end frontend/backend check and deployment and rollback verification.

## Phase 2 remediation

| ID | Status | Change and remaining work |
| --- | --- | --- |
| BE-01 | OPEN | Per-account and trusted-client throttling, rate-limit responses and operational monitoring remain Phase 7 work. |
| BE-02 | PARTIALLY FIXED | Unknown-account sign-ins run BCrypt with a process-local dummy hash and return the same 401 as known accounts with an incorrect password. Stored BCrypt costs can vary and this change does not certify that endpoint timing is indistinguishable. The separate registration 409 remains for frontend compatibility. |
| BE-03 | FIXED LOCALLY | Both auth flows validate the 72-byte UTF-8 BCrypt bound and reject invalid encoding. Login also applies the established email length cap. Existing valid BCrypt hashes remain usable. |
| BE-12 | PARTIALLY FIXED | Removed Spring Boot's unused generated-user setup. Write-only request credential fields and redacted diagnostics protect plaintext and hashes from ordinary serialization or debug output. General HTTP error and logging work remains Phase 13. |

## Phase 3 remediation

| ID | Status | Change and remaining work |
| --- | --- | --- |
| BE-04 | PARTIALLY FIXED | Initialize and validate signing configuration at startup. Require a signed token using the configured algorithm, application issuer and audience, a bounded subject and lifetime, and a current account. Remove email from new tokens. Local cryptographic and HTTP coverage is documented in the [test report](SECURITY_TEST_REPORT.md). Hosted configuration and frontend integration remain pending. Browser logout does not revoke a copied token, so replay remains possible until expiration, account removal or a signing-key rotation. |

The production cutover requires verified secret provisioning and a coordinated sign-in reset for sessions issued before Phase 3. The same applies to rollback for sessions issued by the candidate. Token rotation, changes to production settings and a refresh or revocation service were outside this phase.

## Phase 4 remediation

| ID | Status | Change and remaining work |
| --- | --- | --- |
| BE-13 | FIXED LOCALLY | The archive list uses an explicit response DTO that omits the owner's persistence identifier. The documented frontend fields are preserved. |
| BE-15 | FIXED LOCALLY | Previously category editing loaded an owner-scoped document and then performed a broad document save. Between those operations, a concurrent deletion could make the category edit recreate the record. The candidate atomically matches both owner and expense ID, sets only the category, and has upsert disabled. No cross-account write was established from the previous flow. |
| BE-R01 | PARTIALLY VERIFIED | The candidate was exercised with two synthetic accounts against a disposable local MongoDB. Atlas roles, network policy, installed production indexes, backups and restore procedures remain Phase 5 work. |

The API's public routes are now method-specific. Account lists and derived outputs use owner-scoped queries. Single deletes preserve identical success responses for absent and foreign records. Phase 4 does not make archive-and-clear transactional. See BE-05 for that separate integrity issue.

## Phase 5 remediation

| ID | Severity and status | Evidence, impact and remaining work |
| --- | --- | --- |
| BE-R01a | High, MANUAL ACTION REQUIRED | The Atlas project has a single access-list entry for `0.0.0.0/0`. The database listener has no source-network restriction. Atlas authentication and TLS still apply. Obtain the actual Render outbound CIDRs and separately authorize the controlled restriction and connectivity check. |
| BE-R01b | High, MANUAL ACTION REQUIRED | A legacy database user still has `atlasAdmin` without a cluster scope. Another account has cluster-scoped `readWrite` on the application database. Active use by Render and remaining legacy dependencies are unverified. Confirm the runtime and backup identities before separately authorizing any legacy account change. |
| BE-R01c | Medium, PARTIALLY VERIFIED | Read-only Atlas metadata shows an email index and two-key owner/date indexes. It omits the production unique flag. The candidate locally verifies the unique index and adds owner/date/ID indexes under distinct names for the existing sort. Existing Atlas indexes have not been replaced or dropped. A production backup and restore drill remains pending. |
| BE-16 | Medium, FIXED LOCALLY | Remote database connections could be configured without application-enforced authentication or TLS verification. The candidate validates effective driver settings before creating the client, rejects hostname bypass, and suppresses the driver's INFO-level client configuration dump. Atlas itself already requires TLS. Hosted startup under the candidate remains unverified. |
| BE-08 | Medium, PARTIALLY FIXED | Public list offsets are bounded, expense and archive reads use slices and a per-query execution limit, and IDs match the frontend path allowlist. Typed repository and Criteria inputs remain literal values. Bulk archive, insight and export operations still traverse the account's full history. Full-work limits, transactionality (BE-05), and create-idempotency are separate Phase 6/7 work. |

The [deployment runbook](DEPLOYMENT_SECURITY.md) records the Atlas evidence, staged CIDR restriction and rollback, legacy accounts, index rollout, and backup and recovery. No changes were applied to Atlas or Render.

## Phase 6 remediation

| ID | Status | Evidence and remaining work |
| --- | --- | --- |
| BE-05 | FIXED LOCALLY | Archive creation and owner-scoped deletion share a MongoDB snapshot transaction and majority commit. The previous split write is removed. Verify staging replica-set behavior and rollout before production. |
| BE-07 | PARTIALLY FIXED | Manual and receipt amounts share a positive, bounded decimal rule. Manual dates accept strict calendar strings, and financial aggregations use decimal arithmetic. Receipt review before save remains separate work. |
| BE-17 | PARTIALLY FIXED | Manual creates can use an account-scoped key backed by an additive partial unique index. The backend does not deduplicate requests lacking a key or retain keys after deletion. The frontend has no key integration and receipt retries still lack server-side idempotency. |
| BE-08 | PARTIALLY FIXED | JSON bodies are capped, and expense totals avoid binary conversion until the XLSX boundary. Values beyond Excel's safe numerical precision use exact text cells. A total-work cap for large account operations is still pending. |

Incorrect JSON field types and malformed input receive safe 400 responses. Oversized JSON receives 413. Existing historical values are read without rewriting or rounding records. Values outside the aggregation safety bounds return a generic error instead of creating an incomplete archive.

## Phase 7 remediation

| ID | Status | Evidence and remaining work |
| --- | --- | --- |
| BE-01 | PARTIALLY FIXED | Bounded account, peer and instance rate windows protect authentication and authenticated operations. AI and bulk routes have nonblocking concurrency caps. Local 429 and CORS behavior is covered by tests. Restart persistence, multi-instance enforcement, and verified per-client ingress attribution remain open. |
| BE-08 | PARTIALLY FIXED | Archive and export share a per-account rate budget and instance concurrency cap. An individual bulk request can still traverse a large account. |

The [deployment runbook](DEPLOYMENT_SECURITY.md#application-rate-limits--phase-7) records limits, proxy assumptions, and hosted verification.

## Phase 8 remediation

| ID | Status | Evidence and remaining work |
| --- | --- | --- |
| BE-R02 | PARTIALLY VERIFIED | Confirmed the live baseline's public HTTP redirect to HTTPS and HSTS, no-store, nosniff, and frame-denial headers. Candidate behavior is covered by local tests. Preview origins, hosted browser access, and candidate responses at Render's edge remain to be verified. |
| BE-18 | FIXED LOCALLY | The candidate rejects wildcard and malformed origin configuration, restricts preflight request headers to those needed by supported clients, and defaults to only the Netlify origin on Render. Bearer-only stateless behavior remains explicit. The candidate sets no-referrer and an API-document CSP in addition to HSTS, nosniff, frame denial and no-store. |

## Phase 9 remediation

| ID | Status | Evidence and remaining work |
| --- | --- | --- |
| BE-09 | FIXED LOCALLY | All AI requests share one pinned HTTPS destination, redirect rejection, bounded transport, limited output tokens, strict response checks, and safe fallbacks. No tool or model-generated operation runs. Hosted Groq compatibility and provider policy remain open. |
| BE-07 | PARTIALLY FIXED | The receipt schema permits only a bounded description and valid decimal amount. Receipt categorization stays local and the server owns date and identity. Explicit upload still saves one expense under the existing contract. |
| BE-06 | OPEN | Actual receipt file signature, dimensions, image safety and metadata need Phase 10 verification. |

Manual categorization treats the description as data and masks common identifiers before sending it. AI suggestions stay advisory. The existing receipt flow cannot provide a pre-save review without a coordinated API and frontend change. [Frontend contract](FRONTEND_INTEGRATION_CONTRACT.md#receipt-and-release-compatibility)

## Phase 10 remediation

| ID | Severity | Status | Evidence and remaining work |
| --- | --- | --- | --- |
| BE-06 | High | FIXED LOCALLY | `service/ReceiptImage.java` validates file length, declared MIME, container and still-image content. It checks dimensions before pixel decoding and permits one normalization at a time per instance. `controller/ExpenseController.java` enforces one uploaded file under `image`. `service/ScreenshotService.java` forwards normalized JPEG pixels only. Tests cover supported images, harmless disguised input, truncated and oversized images, authorization, and metadata removal. Hosted memory and OCR behavior remain release checks. |

Incoming filenames are ignored by application code. Servlet-managed multipart files use the request lifecycle, and ImageIO uses memory streams. Uploaded binaries and source metadata are excluded from expense documents and application logs. Visible receipt content remains in scope for Groq processing. Keep the WebP decoder and Java runtime patched. [OWASP file-upload guidance](https://cheatsheetseries.owasp.org/cheatsheets/File_Upload_Cheat_Sheet.html) · [WebP container specification](https://developers.google.com/speed/webp/docs/riff_container)

## Phase 11 remediation

| ID | Severity | Status | Evidence and remaining work |
| --- | --- | --- | --- |
| BE-10 | Medium | FIXED AND VERIFIED | `.gitignore` excludes local credentials and key material. `.dockerignore` and explicit Dockerfile copies limit the build to production inputs. A real Docker context export excluded synthetic secret files and produced the expected 49 production inputs. |
| BE-19 | Medium | FIXED AND VERIFIED | Packaged-application probes demonstrated that the MongoDB driver logged a synthetic invalid option value through a warning or parse exception. `MongoSecurityConfig.java` now returns a generic root cause for invalid URIs and `application.properties` disables the driver's URI-parser logger. Candidate probes confirmed both paths omit the input. Runtime MongoDB TLS enforcement and supported configuration remain intact. |
| BE-R04 | Low | MANUAL ACTION REQUIRED | `src/main/resources/application.properties.example` contained placeholder MongoDB user information and historical endpoint metadata in snapshots `7d8d26d529fe`, `23f8c94dee3f`, `d0ed52dbcfcf`, `706bff99c872`, `0d6609ea1e5b`, and `5d855e618112`. No actual credential was confirmed. The repository owner can classify the hostname privately. No production credential rotation or history rewrite was performed. |

Redacted Gitleaks checks and a focused review covered the reachable local history. Local tests used synthetic values only. Dependency advisories, base-image maintenance, and vulnerability scanning are scoped to Phase 12. [Test report](SECURITY_TEST_REPORT.md#phase-11--secrets-and-repository-security)

## Phase 12 remediation

Severity reflects the component advisory and its use in this backend. The baseline and candidate images were scanned locally. The findings do not identify which dependencies are present in the live Render image.

| ID | Severity | Affected components and advisories | Candidate and applicability |
| --- | --- | --- | --- |
| BE-11 | Medium | `poi-ooxml` 5.2.5, CVE-2025-31672. Transitive `commons-compress` 1.25.0, CVE-2024-25710 and CVE-2024-26308. | **FIXED AND VERIFIED.** POI 6.0.1 resolves Commons Compress 1.28.0. The application writes and exports OOXML. It has no Office document upload or DUMP/Pack200 unpacking route. Workbook generation, owner isolation and exact financial values are covered by regression tests. [Apache POI](https://poi.apache.org/) · [Commons Compress advisories](https://commons.apache.org/proper/commons-compress/security.html) |
| BE-20 | High | Embedded Tomcat 11.0.24. Scanner matches included CVE-2026-65182, CVE-2026-65637, CVE-2026-65905 and CVE-2026-68525. Apache's later bulletins also list 11.0.24 and the Boot 4.1.3-managed 11.0.27 in affected ranges, including CVE-2026-136767 and CVE-2026-137918. | **FIXED AND VERIFIED.** All embedded Tomcat modules use 11.0.30. HTTP parsing matters at the Render proxy boundary. The repository configures Spring bearer authentication and does not configure Tomcat DIGEST/FORM, WebDAV, AJP, clustering, WebSocket routes or upstream HTTP/2. Handler and deployment reachability were not inferred from version matches. [Apache Tomcat 11 advisories](https://tomcat.apache.org/security-11.html) |
| BE-21 | High | Jackson core and databind 3.1.5 and 2.21.5. Matched CVE-2026-89407, CVE-2026-89425, CVE-2026-19032, CVE-2026-68497, CVE-2026-83557, CVE-2026-91776 and CVE-2026-91777. | **FIXED AND VERIFIED.** Spring Boot 4.1.3 manages aligned Jackson 3.1.8 and 2.21.8 lines. HTTP and provider JSON are untrusted and use bounded input. Existing DTOs do not request path or calendar binding, object references or polymorphic type IDs. Both installed Jackson lines were checked. [Jackson core advisory](https://github.com/advisories/GHSA-7hhh-6rmp-j9qf) · [Jackson databind advisory](https://github.com/advisories/GHSA-cxp5-3px4-pw24) |
| BE-22 | High | Temurin 21.0.5 and the baseline Alpine 3.21 container. The older Java release predates the x64 patch for CVE-2026-114938. Trivy reports Alpine 3.21 has reached end of support. | **FIXED AND VERIFIED.** Patched Temurin 21.0.13.1+2 on Alpine 3.24 for both stages. Both base digests are pinned. The runtime remains non-root with a read-only application JAR. [Adoptium release](https://adoptium.net/pt-BR/news/2026/11/eclipse-temurin-8u514-110331-170211-210131-25051-27011-available) |
| BE-R03 | Medium | Maven Wrapper download lacked a pinned checksum. | **PARTIALLY FIXED.** The wrapper now verifies the download against a pinned SHA-256. A wrong-checksum fixture was rejected. Hosted branch protections and candidate deployment remain release checks. [Maven Wrapper checksum guidance](https://maven.apache.org/tools/wrapper/) |

The unrefreshed Alpine 3.24 base still contained 39 package/advisory matches. The signed in-release updates upgraded BusyBox and its subpackages from 1.37.0-r31 to r34 (CVE-2026-140044), OpenSSL and its libraries from 3.5.9-r1 to 3.5.10-r0 (CVE-2026-107494, CVE-2026-124709, CVE-2026-121482, CVE-2026-84786, CVE-2026-107493, CVE-2026-120666, CVE-2026-84785), Expat from 2.10.0-r0 to 2.11.0-r0 (CVE-2026-124317, CVE-2026-128241, CVE-2026-134703), SQLite libraries from 3.53.4-r0 to 3.54.1-r1 (CVE-2026-119371 through CVE-2026-119379 as listed by Trivy, and CVE-2026-119586 and CVE-2026-119591), and zlib from 1.3.2-r1 to 1.4-r0 (CVE-2026-4738). BusyBox provides the HTTP health-check tool. The application exposes no general shell, OpenSSL command, SQLite, or arbitrary archive handler. Component presence does not establish reachability. The final local image scan reported zero matches for the 73 Alpine packages and 80 packaged Java components in its inventory. [Alpine security database](https://secdb.alpinelinux.org/)

## Phase 13 remediation

| ID | Severity | Previous behavior | Current status and evidence |
| --- | --- | --- | --- |
| BE-12 | Medium | The broad handler in `exception/GlobalExceptionHandler.java` accepted arbitrary argument-error messages. API handlers and filters echoed raw request paths. Unexpected errors had no application correlation or structured diagnostic. | **FIXED AND VERIFIED** in the backend candidate. `exception/ApiError.java` builds responses with known route templates, safe messages and no-store. Trusted client validation still returns 400. Unexpected failures return a generic 500, and transient database failures return a generic 503. `security/ApiRequestFilter.java` creates an independent request ID, and `security/SecurityEvents.java` emits fixed JSON event names with bounded sampling. Tests covered header spoofing with synthetic values, private data redaction, missing and denied routes, health and unavailable Actuator paths. |

The API error envelope, bearer challenges and rate-limit retry headers are preserved. Existing no-op owner-scoped deletes still give their normal response and do not reveal whether another account owns a record. Render edge errors and container rejections before Spring Security can have a separate response format. Hosted log ingestion and alert delivery remain release checks.

## Phase 14 verification

| ID | Status | Evidence and remaining work |
| --- | --- | --- |
| BE-14 | PARTIALLY FIXED | The backend now has a repeatable security test runner that creates a digest-pinned MongoDB replica set on host loopback, verifies fresh Surefire reports with zero skips, and stops the fixture. New tests cover real MongoDB registration and login, bearer rejection at the HTTP filter, scalar request validation and unchanged account records, and the receipt workflow through real image normalization with a mocked provider. Hosted CI enforcement remains Phase 15 work. |

Spring integration tests override runtime signing and provider configuration with local test settings. The authorization suite targets its own namespace in the disposable database. Docker and Maven verification ran locally. The [coverage matrix and results](SECURITY_TEST_REPORT.md#phase-14--automated-security-testing) record the checks and their boundaries.

## Phase 15 remediation

| ID | Severity | Previous behavior | Current status and evidence |
| --- | --- | --- | --- |
| BE-14 | Low | The backend repository had no tracked GitHub Actions workflow or dependency update configuration. Full verification required a manual local run. | **PARTIALLY FIXED.** The candidate defines the full Maven and replica-set tests, Git secret scanning, Maven SBOM scanning, and a local runtime build and scan. The workflow uses read-only permissions, immutable action and scanner pins, and ordinary pull-request triggers. Dependabot is configured for the three backend ecosystems. Local commands and lint passed. See the Phase 16 entry for hosted results. |

The workflow leaves Render settings intact. Before the final release, verify that branch protection enforces the backend check. [Deployment runbook](DEPLOYMENT_SECURITY.md#backend-cicd--phase-15)

## Phase 16 release verification

| ID | Status | Verification and remaining work |
| --- | --- | --- |
| BE-14, BE-R03 | PARTIALLY FIXED | The exact Phase 15 hosted workflow passed Maven, Git secret scanning, the Maven SBOM gate and the Docker build and scan. GitHub reported backend `main` as unprotected. Verify enforcement of required backend checks through separately approved repository settings. |
| BE-R01 | MANUAL ACTION REQUIRED | Read-only Atlas metadata confirmed MongoDB 8.0 on Atlas Free, a wildcard network entry, and both an elevated legacy account and a database-scoped account. Confirm the deployed runtime account, restrict ingress, and verify production indexes and a tested restore before rollout. The local transaction checks used a pinned MongoDB 8.0 replica set with synthetic data. |
| BE-R02 | BLOCKED | Render remains on the baseline commit without a security branch deployment in the latest ten records. Chromium exercised both approved candidates with a disposable local backend. Live health and CORS probes timed out from the verification environment. Authenticated hosted workflow, ingress behavior, effective provider configuration and log delivery still need isolated staging and approval. |

See the [final finding table](SECURITY_RELEASE_REPORT.md#findings-and-verification) for the consolidated dispositions. The findings and tests apply to the candidate. Production remains on the baseline.

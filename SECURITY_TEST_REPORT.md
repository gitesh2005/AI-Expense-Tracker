# Backend security test report

## Phase 1 baseline — 2026-12-16

Source revision `a1ea584a7faa44be008f2a2bfa8427668542f377`. Ran `mvnw.cmd -B -ntp -Dmaven.repo.local=<isolated-cache> clean verify` in a fresh `git archive` of the revision, using Maven Wrapper 3.3.4 with Maven 3.9.16 and checksum-verified Eclipse Temurin Java 21.0.13.1. Overrode MongoDB and Groq destinations to loopback and used synthetic authentication configuration. Disabled index creation in the test process. The context test reported a connection refusal from the deliberately unavailable loopback MongoDB endpoint and still passed. It verifies Spring context initialization only.

| Existing suite | Passed | Failed or errored | Skipped |
| --- | ---: | ---: | ---: |
| CategoryServiceFallbackTest | 2 | 0 | 0 |
| ExpenseRequestValidationTest | 2 | 0 | 0 |
| ExpenseTrackerApplicationTests | 1 | 0 | 0 |
| JwtServiceTest | 2 | 0 | 0 |
| ScreenshotServiceValidationTest | 1 | 0 | 0 |
| **Total** | **8** | **0** | **0** |

Maven exited 0 with `BUILD SUCCESS` and produced a repackaged `expense-tracker-0.0.1-SNAPSHOT.jar`. Baseline compiler and Mockito warnings are deferred to their owning phases. No runtime code changed in this phase.

## Security and operational checks

| Check | Actual result |
| --- | --- |
| Gitleaks 8.30.1, `git --log-opts="--all --full-history -m" --redact=100` | 21 locally reachable commits scanned, zero reported matches. |
| Gitleaks 8.30.1, `dir src` and `git --staged`, both with `--redact=100` | Zero reported matches in the source and Phase 1 documentation. |
| Additional targeted Git blob scan for credential patterns | 80 unique blobs in 21 commits. One historical MongoDB example blob had placeholder credential fields and an unverified hostname. No credential value is reproduced. |
| Docker server availability, `docker version --format '{{.Server.Version}}'` | Command exited 1. Docker Desktop's local Linux engine pipe was unavailable. Docker build, startup and image scan were not run. |
| Read-only `git ls-remote --heads origin` for both relevant refs | Remote `main` matched the original local baseline. Remote `security/backend-hardening` did not exist at the audit checkpoint. |

The baseline has no end-to-end coverage for login and registration, two-account ID isolation, backend upload content and dimensions, transaction rollback, hosted CORS, or browser-to-candidate compatibility. No authenticated production requests or cloud/DB changes were made. No live deployment records, Atlas settings or dependency-wide vulnerability verdict were verified. See [open findings](SECURITY_AUDIT.md).

## Phase 2 — Authentication and password security

Ran `mvnw.cmd -o -B -ntp -Dmaven.repo.local=<isolated-cache> clean verify` against a fresh isolated copy with only reviewed source changes, Java 21, synthetic auth configuration and loopback MongoDB and Groq. The initial sandboxed run stalled during the authentication suite after Mockito attached its agent. It was canceled. The approved isolated rerun exited 0 with `BUILD SUCCESS` and a repackaged JAR.

| Suites | Passed | Failed or errored | Skipped |
| --- | ---: | ---: | ---: |
| Existing five baseline suites | 8 | 0 | 0 |
| AuthControllerTest | 8 | 0 | 0 |
| **Total** | **16** | **0** | **0** |

The new MockMvc tests cover 72-byte UTF-8 registration, over-limit credentials, invalid registration fields, legacy BCrypt login and email normalization, duplicate pre-check and database conflict responses, generic failures with BCrypt work for missing users, and credential and hash redaction. The existing Spring context test initialized successfully. The completed log contained no generated Spring password warning.

The HTTP tests use a mocked repository and a synthetic token response. They verify the auth controller and service contract. Real MongoDB uniqueness, production timing, and deployed frontend login and registration remain unverified. Redacted Gitleaks 8.30.1 source and staged scans were part of the Phase 2 Git review.

## Phase 3 — JWT security

Ran `mvnw.cmd -o -B -ntp -Dmaven.repo.local=<isolated-cache> clean verify` in an isolated snapshot with Temurin Java 21, a synthetic signing key and loopback MongoDB and Groq. The first run reported 13 errors because JJWT 0.12.6 rejects clearing its signature registry. The final code validates the expected algorithm in the key locator before supplying the signing key. The clean rerun exited 0, reported `BUILD SUCCESS`, and produced the repackaged JAR.

| Suites | Passed | Failed or errored | Skipped |
| --- | ---: | ---: | ---: |
| Existing suites other than the expanded JWT unit suite | 14 | 0 | 0 |
| JwtServiceTest | 8 | 0 | 0 |
| JwtAuthenticationTest | 4 | 0 | 0 |
| **Total** | **26** | **0** | **0** |

The JWT unit suite covers missing/short signing configuration, lifetime configuration, issuer and audience, legacy claims, missing subject and dates, expired and future-issued tokens, malformed and oversized tokens, signature changes, an unconfigured algorithm, and key mismatch. The authenticated HTTP suite checks the real security filter chain with mocked repositories, verifies a single account lookup and owner-scoped expense query, and checks 401 responses for missing, malformed, duplicate and removed-account credentials. The registration and login response regression tests continued to pass.

Production secret strength, deployment behavior for old sessions, live browser integration, and database-backed account behavior remain pending. No phase changes were deployed. The source and staged changes were checked with redacted Gitleaks 8.30.1.

## Phase 4 — Broken access control and IDOR prevention

Ran `mvnw.cmd -o -B -ntp -Dmaven.repo.local=<isolated-cache> clean verify` in an isolated snapshot with Java 21 and MongoDB Community 8.0.40, verified against MongoDB's published SHA-256. The port supplied to the suite through `AUTHORIZATION_TEST_MONGO_PORT` was selected for a disposable process bound to `127.0.0.1`. The suite overrides the MongoDB URI with its generated loopback database and removes only that fixture database. The wrapper stops its disposable MongoDB process afterward. The initial launch failed with a Windows-incompatible server option. The first Maven attempt then caught a cleanup call on the wrong Spring Data interface. The corrected run exited 0 with `BUILD SUCCESS`.

| Suites | Passed | Failed or errored | Skipped |
| --- | ---: | ---: | ---: |
| Existing backend suites | 26 | 0 | 0 |
| ExpenseAuthorizationTest | 8 | 0 | 0 |
| **Total** | **34** | **0** | **0** |

The new suite exercises the real Spring Security chain and MongoDB mappings using two synthetic accounts. It covers expense and archive lists, atomic category updates, individual and bulk deletion, archival totals, insights, XLSX export, manual and receipt creation, and the method-specific public routes. Receipt extraction and savings advice use test doubles. Atlas roles, production indexes and browser-to-hosted-backend verification remain pending.

To rerun the database tests, set `AUTHORIZATION_TEST_MONGO_PORT` to a disposable MongoDB listener on loopback and provide synthetic `JWT_SECRET` configuration before running Maven. The database suite is skipped when the port flag is absent. It was enabled for the recorded result. Redacted Gitleaks scans covered the source and staged changes.

## Phase 5 — MongoDB database security

Ran `mvnw.cmd -o -B -ntp -Dmaven.repo.local=<isolated-cache> clean verify` from an isolated snapshot on Java 21, with a synthetic signing key and disposable loopback MongoDB Community 8.0.40. The full suite initially passed 40 tests. After adding sorted-index explain assertions and a multi-slice regression test, the final clean run passed 41 tests, with no failures or skips. It exited 0, reported `BUILD SUCCESS`, and produced the repackaged backend JAR.

| Suites | Passed | Failed or errored | Skipped |
| --- | ---: | ---: | ---: |
| Existing suites other than the expanded database-backed authorization suite | 26 | 0 | 0 |
| ExpenseAuthorizationTest | 11 | 0 | 0 |
| MongoSecurityConfigTest | 4 | 0 | 0 |
| **Total** | **41** | **0** | **0** |

Driver-setting tests cover remote credentials and TLS, hostname validation, loopback compatibility, and startup validation using Boot's effective settings. The disposable database tests cover the existing authorization scenarios, path and offset limits, an installed unique email index with duplicate insert rejection, both index key orders and hinted query plans without a blocking sort, and account archive traversal across multiple slices. The cloud checks read Atlas metadata only. Production authentication, exact Render outbound CIDRs, restricted connectivity and the isolated restore drill remain pending. Gitleaks was run on the source and staged changes with redaction enabled.

## Phase 6 — API input validation and financial integrity

Ran `mvnw.cmd -o -B -ntp -Dmaven.repo.local=<isolated-cache> clean verify` on Java 21 with a synthetic signing key and disposable MongoDB 8.0.40. The database was a single-node replica set named `expense-test`, bound only to loopback, and the application used generated fixture databases. The harness stopped its MongoDB process afterward. A first pass succeeded with 47 tests. The final clean run passed 50 tests and built the repackaged JAR.

| Suites | Passed | Failed or errored | Skipped |
| --- | ---: | ---: | ---: |
| Existing suites outside the expanded database-backed suite | 30 | 0 | 0 |
| ExpenseAuthorizationTest | 16 | 0 | 0 |
| ExpenseInputTest | 4 | 0 | 0 |
| **Total** | **50** | **0** | **0** |

The tests cover decimal and calendar boundaries, malformed JSON field types, oversized bodies, duplicate receipt parts, oversized receipt amounts, concurrent key replay and account scoping, archive rollback, snapshot behavior under a concurrent insert, and exact spreadsheet output. Transaction fault injection was explicitly enabled via `AUTHORIZATION_TEST_MONGO_FAILPOINTS=true` only on the disposable replica set. For local reruns, use `AUTHORIZATION_TEST_MONGO_PORT` with a loopback listener on the `expense-test` replica set. Only enable fault injection when the test-only server was started with `enableTestCommands`.

No live Atlas writes or production deployments were tested. Provider responses were stubbed in the HTTP database suite. Hosted connectivity, receipt-image decoding, existing data review and frontend use of the optional retry header remain separate. Gitleaks source and staged scans used redaction.

## Phase 7 — Rate limiting and abuse prevention

Ran `mvnw.cmd -o -B -ntp -Dmaven.repo.local=<isolated-cache> clean verify` on Java 21 in an isolated snapshot with the disposable loopback MongoDB replica set and synthetic credentials. An initial run passed 57 tests. The final clean run included the additional authenticated and bulk quota test and produced the repackaged JAR.

| Suites | Passed | Failed or errored | Skipped |
| --- | ---: | ---: | ---: |
| Existing suites | 50 | 0 | 0 |
| ApiRateLimitsTest | 5 | 0 | 0 |
| ApiRateLimitHttpTest | 3 | 0 | 0 |
| **Total** | **58** | **0** | **0** |

Tests cover expiry and retry rounding, identity-map capacity, a shared registration budget, concurrency permit release on failure, per-account general and bulk quotas, account normalization, registration checks before body validation, ignored forwarding headers, AI route budgets, 429 JSON and browser-visible retry metadata, and CORS preflight. Source and staged diffs were scanned with redacted Gitleaks. No production traffic, configuration change or deployment was performed. Hosted ingress attribution, restart behavior in the target environment and browser verification remain release checks.

## Phase 8 — CORS, HTTPS, CSRF and HTTP security

Ran `mvnw.cmd -o -B -ntp -Dmaven.repo.local=<isolated-cache> clean verify` on Java 21 twice using an isolated snapshot, synthetic credentials and a disposable loopback replica set. The final run aligned HSTS subdomain coverage with the live baseline. It exited 0 and produced the repackaged JAR.

| Suites | Passed | Failed or errored | Skipped |
| --- | ---: | ---: | ---: |
| Phase 7 regression suites | 58 | 0 | 0 |
| New CORS configuration tests | 3 | 0 | 0 |
| New HTTP security tests | 4 | 0 | 0 |
| Additional standalone HSTS test | 1 | 0 | 0 |
| **Total** | **66** | **0** | **0** |

Tests verify strict and default origin configuration, successful approved preflights, blocked origins and unapproved methods and headers, browser-readable retry and download headers, no credentialed CORS, bearer-required mutations, no-store on success and 401, CSP and other security headers, and HSTS behind Render and on secure standalone requests. A forwarded scheme header cannot activate HSTS on local HTTP.

For the existing public Render health endpoint, HTTP returned 301 to HTTPS. The first HTTPS attempt timed out at 35 seconds. A retry returned 200 with one-year HSTS including subdomains, no-store, nosniff and frame denial. This verifies the baseline only. Candidate hosted browser behavior and preview allowlists remain release checks. No hosted API mutations or deployment were run. Source and staged changes were scanned with redacted Gitleaks.

## Phase 9 — Groq AI security

Ran `mvnw.cmd -o -B -ntp -Dmaven.repo.local=<isolated-cache> clean verify` on Java 21 with a disposable loopback MongoDB replica set, no configured live Groq credentials and mocked provider calls. The final run exited 0 and produced the repackaged JAR.

| Suites | Passed | Failed or errored | Skipped |
| --- | ---: | ---: | ---: |
| Existing regression tests outside the consolidated provider suites | 63 | 0 | 0 |
| GroqSecurityTest, including the three carried-forward provider scenarios | 10 | 0 | 0 |
| **Total** | **73** | **0** | **0** |

The Groq suite covers the destination allowlist, rejected redirects, bounded responses, malformed responses, tool-call rejection, single-attempt timeout fallback, locally categorized expenses when the service is disabled, strict receipt amounts and field ownership, and minimized advisory inputs. Current Groq credentials, actual model access, provider retention and live provider response behavior were not tested. Source and staged changes were scanned with redacted Gitleaks.

## Phase 10 — Screenshot and file-upload security

Ran `mvnw.cmd -B -ntp -Dmaven.repo.local=<isolated-cache> clean verify` and repeated with `-o` using headless Java 21, an isolated checkout, an embedded loopback servlet, a disposable MongoDB replica set, and mocked Groq. The final run exited 0 and produced the repackaged JAR.

| Suites | Passed | Failed or errored | Skipped |
| --- | ---: | ---: | ---: |
| Phase 9 regression tests | 73 | 0 | 0 |
| ReceiptImageTest | 7 | 0 | 0 |
| New upload authorization and real multipart HTTP checks | 2 | 0 | 0 |
| **Total** | **82** | **0** | **0** |

The image tests cover still PNG, JPEG, basic and extended WebP, MIME and image mismatches, unsupported and harmless disguised data, truncation, empty input, byte limits, dimension limits, subsampling, transparency, and removal of source metadata. The endpoint tests verify bearer authentication, rejection of extra file fields before provider processing, and 413 for a 5 MiB file whose multipart envelope exceeds the request cap. Existing owner-scoped receipt saving and safe rate-limit tests also passed.

Two intermediate runs showed Tomcat could close the connection before the client read the 413 because its default discard budget was below the upload limit. The final run verified the structured 413 with a bounded 6 MiB discard budget. The 5 MiB acceptance limit stayed in place.

Redacted Gitleaks source and staged scans found no matches. The Docker client could not connect to its Linux engine. Container build, hosted frontend and Groq integration, and production temp-file and memory behavior remain release verification. No production database or provider requests were issued.

## Phase 11 — Secrets and repository security

Ran `mvnw.cmd -o -B -ntp -Dmaven.repo.local=<isolated-cache> clean verify` on Java 21 with synthetic credentials and a disposable loopback replica set. The repackaged JAR was produced. **83 tests passed, with 0 failures and 0 skipped.** The added regression verifies that a malformed MongoDB URI option fails with a generic root cause.

Executed six synthetic packaged-JAR startup probes for malformed MongoDB user information, port, numeric and boolean options, a short JWT signing value, and an invalid configured Groq endpoint. On the Phase 10 baseline, two MongoDB option probes printed the synthetic marker. The candidate emitted the marker in zero of the six probes. Five invalid startup configurations failed. The loopback connection with an invalid boolean option retained the driver's fallback and no longer emitted its URI warning. Existing remote TLS requirements remain enforced.

Ran Gitleaks 8.30.1 with full redaction on the staged diff, Docker build source, packaged application code and resources, and reachable Git history. Gitleaks reported no matches and scanned 27 commits with patches. A focused scan inspected all 31 locally reachable snapshots and 225 unique blobs from before the Phase 11 commit. It found no actual credentials and identified six historical snapshots containing the same placeholder Atlas URI with endpoint metadata. The [audit finding](SECURITY_AUDIT.md#phase-11-remediation) records the paths and revisions without the hostname. Verified that Git ignores the local credential fixtures and permits the tracked value-free template.

Local Docker 29.9.3 built both stages. A Docker context export contained 49 expected build inputs and omitted the synthetic local credentials, Git data, temporary outputs, and test files. Inspected builder and runtime layer paths and image metadata and history for local credential artifacts or build arguments. The wrapper's bundled Maven default settings file was identified separately. Builder and runtime app JARs were byte-identical. The packaged application scan found no matches, and the no-network container health check passed with a synthetic signing value absent from logs. This was an application secret review. Third-party dependency and base-image vulnerability checks remain Phase 12 work.

No live MongoDB, Groq or Render settings were used in the tests. Hosted startup behavior and the historical hostname classification remain pending. The Render service and GitHub main remained on the existing production baseline when this phase started.

## Phase 12 — Dependency and Docker security

Ran Java 21 Maven Wrapper `clean verify` and the Maven Dependency Plugin `3.10.0:tree` in an isolated checkout with a disposable loopback MongoDB replica set and mock Groq. The final build passed **83 tests with 0 failures and 0 skipped** and produced the repackaged JAR. The regression suite includes XLSX correctness, auth and account isolation, HTTP behavior, multipart limits, and receipt formats. The correct Maven 3.9.16 download passed the pinned checksum and a deliberate wrong-checksum test exited 1.

| Scan | Baseline | Final candidate |
| --- | --- | --- |
| OSV on the resolved Maven tree, all scopes | 121 coordinates, 21 package/advisory matches | 122 coordinates, 0 matches |
| Trivy 0.77.0 runtime image, Java | 79 components, 21 matches | 80 components, 0 matches |
| Trivy 0.77.0 runtime image, Alpine | 71 packages, 258 matches | 73 packages, 0 matches |
| Trivy runtime image secrets | 0 matches | 0 matches |

The baseline Alpine release was end-of-life, which limits scanner coverage. The first Alpine 3.24 image retained 39 OS-package matches. The final run scanned the signed in-release updates. The Trivy vulnerability DB timestamp was 2026-12-17 01:08 UTC. The Tomcat vendor bulletin also identified newer advisories beyond the initial OSV results. All embedded modules resolve to 11.0.30. Scanner results are snapshot evidence.

The Docker 29.9.3 build passed. The final container reported Temurin 21.0.13.1+2 on Alpine 3.24.4. It passed a local health check on a published loopback port with `PORT=18765`, and the protected expenses endpoint returned 401 without a bearer token. The container ran as a non-root user with a read-only root filesystem and writable `/tmp`. The image exposes only 8080/tcp, and its root-owned JAR is mode `0444`. Maven and javac were absent. A network-isolated Alpine smoke test decoded a synthetic WebP and normalized it to JPEG. Redacted Gitleaks checks of source and staged changes found zero matches.

The Render service was inspected read-only. Candidate deployment, live frontend integration, and hosted TLS, ingress and runtime checks remain pending.

## Phase 13 — Error handling, logging and monitoring

Ran Java 21 Maven Wrapper `clean verify` with an isolated checkout, a disposable loopback MongoDB replica set, mocked Groq and synthetic credentials. The final run built the repackaged JAR and passed **87 tests with 0 failures and 0 skipped**. The four added HTTP tests cover server-generated IDs and CORS exposure, exception-message redaction, database failures in authentication and MVC, safe route templates, 403 and 404 responses, minimal health, and the unavailable Actuator environment route. Existing rate-limit and receipt regressions passed.

Parsed the local JSON logs and observed all ten configured security event types. The runtime application events used the generated request ID. A direct AI service unit test emitted its event without an HTTP request context. The production JAR inventory contained no Actuator libraries.

Docker built the candidate locally. A loopback container probe received a minimal health response and a 401 with a server-generated ID, then matched the same ID to the `INVALID_BEARER` and `AUTHENTICATION_REQUIRED` JSON events. A synthetic value supplied in the request URL and headers was absent from the error and logs. Gitleaks source and staged scans ran with full redaction and found no matches.

No production writes, deployments, or log configuration changes were performed. Render log ingestion, access and retention, provider or edge errors, and hosted alerting have separate verification requirements.

## Phase 14 — Automated security testing

Ran `pwsh -File ./scripts/test-security.ps1` with Java 21, the pinned Maven Wrapper, Docker, and the digest-pinned MongoDB 8.0.40 test image. The runner started a disposable replica set on a loopback host port and ran Maven `verify`. It validated fresh Surefire reports, including the database suite and transaction failpoint cases, and stopped the container. The full run passed **94 tests, with 0 failures and 0 skips**, and produced the packaged backend JAR.

| Checklist | Evidence |
| --- | --- |
| Authentication | `AuthControllerTest` verifies password validation, existing BCrypt compatibility and generic credential errors. `ExpenseAuthorizationTest` now verifies real database registration and login, BCrypt storage, response redaction, and owner authentication using the login token. `JwtServiceTest` and `JwtAuthenticationTest` cover missing, malformed, expired, tampered and incompatible-algorithm tokens. |
| Ownership and financial regressions | `ExpenseAuthorizationTest` covers scoped retrieval, creation, category updates, deletes, insights, monthly archive summaries, transactional rollback and export. It confirms that client owner fields and parameters cannot select another account. Workbook tests retain exact values and owner scoping. |
| Input and query boundaries | `ExpenseInputTest`, `ExpenseRequestValidationTest` and `ExpenseAuthorizationTest` cover amounts, sizes, identifiers, dates and bounded pagination. Harmless object-shaped fixtures at scalar request fields are rejected before changing records. Ownership selectors are derived from the verified principal. |
| AI and uploads | `GroqSecurityTest` covers malformed responses, timeout fallback, size bounds and owner-field rejection. `ReceiptImageTest` covers file formats, invalid bytes, dimensions and size limits. New `ReceiptWorkflowTest` runs the real HTTP receipt flow and normalizer against mocked Groq, verifies normalized JPEG input and the saved owner, and verifies that rejected uploads, provider output or unavailable inference cause no expense write. |
| API and response compatibility | `ApiHttpSecurityTest`, `ApiCorsConfigurationTest` and `ApiRateLimitHttpTest` cover approved and denied origins, 429 and retry headers, safe errors and correlation IDs, no-store, and the public health response. Database and receipt tests check frontend-facing response shapes. |

Local Docker built the production image and passed a network-isolated health smoke check with a test signing secret and a non-default port. Redacted Gitleaks checks covered source, tooling and the staged diff, with zero matches. The provider boundary was mocked. Hosted Render, Atlas, Groq and browser integration remain release checks.

## Phase 15 — Backend CI/CD security

| Local verification | Result |
| --- | --- |
| Workflow validation | Checksum-verified actionlint 1.7.12 passed. Dependabot configuration passed public schema validation. Both GitHub Action SHAs and scanner image digests were checked against their official releases or registries. |
| Java 21 Maven builds and tests | The CI-equivalent PowerShell runner with a disposable MongoDB replica set completed Maven `verify`. **94 passed, 0 failed, 0 skipped.** |
| Redacted Gitleaks 8.30.1 | The pinned container scanned 31 commits with no findings. Source and the staged diff also produced zero matches. |
| Maven dependency scan | CycloneDX 2.9.3 generated 122 components, including JUnit test scope. The pinned Trivy 0.77.0 gate reported zero High or Critical findings. An isolated SBOM containing only known-vulnerable package metadata exited 1 as expected. Trivy warned that it does not consume several SBOM digest algorithms. This gate matches vulnerability data against package coordinates and versions. |
| Runtime image gate | Docker built the backend image locally. The pinned Trivy gate passed for the Alpine runtime and Java archive with zero High or Critical vulnerability findings and no matching secret findings. |

GitHub Actions run `49988578469`, job `154086451285`, passed every step for exact commit `a8e8a7bb7713b6e7ed39732bcdd36364638595a9`. No image was published. Render was inspected read-only. [Hosted CI run](https://github.com/gitesh2005/AI-Expense-Tracker/actions/runs/49988578469) · [Job detail](https://github.com/gitesh2005/AI-Expense-Tracker/actions/runs/49988578469/job/154086451285)

## Phase 16 — Deployment compatibility and final verification

The baseline for runtime verification is backend `a8e8a7b` and frontend `8fa6108`. Phase 16 changes documentation only.

| Verification | Result |
| --- | --- |
| `pwsh -File ./scripts/test-security.ps1` with Java 21, Maven Wrapper and a digest-pinned MongoDB 8.0 replica set | Maven `verify` passed. **94 passed, 0 failed, 0 skipped**, including 20 MongoDB-backed tests. JAR SHA-256 `e474628b7c0a609966a655629ab301628ab98fed1b9f54c38b935eb922552e7d`. |
| Docker production build and isolated runtime | Built and started Linux/amd64 as non-root user `app`. Local image index `sha256:0c9fd8ecd1714778e76f51b74410632496294424a4aca1191f1223a9e5ec48f8`. The browser workflow used this image with a disposable database and synthetic accounts. |
| Redacted Gitleaks history, source, staged documentation and frontend bundle checks | **0 findings** across 32 reachable backend commits, backend source, staged Phase 16 documentation, and frontend production assets. Historical infrastructure metadata from Phase 11 remains documented. |
| Trivy image scan and frontend `npm audit --json` | **0 vulnerability or secret findings** in the backend image. Trivy inventoried 73 Alpine and 80 Java packages. The frontend advisory audit returned zero findings across all severities. |
| Frontend ESLint and `npm run build` at the exact security commit | Both passed. Vite emitted a non-blocking warning for a minified chunk over 500 kB. The configured production API URL resolves to the existing Render origin in the build. |
| Isolated Chromium frontend and backend compatibility | **6 workflow checkpoints passed.** The frontend used its development proxy for the API and made additional direct cross-origin browser requests to the isolated image. See coverage below. |
| Public Render health and CORS probes | Read-only HTTPS requests timed out from this verification environment. No conclusion about production availability or hosted candidate CORS can be drawn from those probes. |

Chromium verified browser registration and login, bearer storage in the active tab, an allowed origin and a denied origin, response correlation and no-store, invalid-date handling, expense creation, categorization fallback, an exact decimal amount, edit and XLSX export. It also verified receipt failure without a write and safe insight fallback with the provider disabled. Both a historical BCrypt account and a historical numeric expense remained usable. The test checked account switching, cross-account update denial, transactional archive, archive deletion and expiry using the browser clock with a backend-issued token. The full Maven suite also covered rate limits, request normalization, successful receipt persistence with a mocked provider, and transaction rollback.

Hosted staging, live provider success, Atlas runtime identity and indexes, dashboard alerts, and cross-browser workflows against hosted candidates remain unverified. The completed Chromium run exercised the real candidate image and disposable MongoDB. No project repository was modified on the frontend side, and no production accounts or data were accessed.

## Final Phase 2 hosted integration evidence

The saved logs record **eight browser checkpoints and one separate API checkpoint passed** against the isolated Free Render, Netlify and Atlas staging services. Deployed backend commit `bac5f9004407e14d5be7b03c0a20f19ccef07e80` and frontend artifact from `a04048e91abd30e380b39817242fed07b40a1e8f` were verified. The backend's subsequent checkpoint `0d45b6b283fe500bac205cba39feae2299a4c39a` changed only documentation and passed all hosted CI steps. [Backend CI](https://github.com/gitesh2005/AI-Expense-Tracker/actions/runs/50028987398)

The checks covered authentication and actual server-side token expiry, allowed and denied origins, browser-visible retry headers, request correlation and no-store, account isolation, exact expense amounts and archive totals, expense editing and deletion, XLSX export, transactional archiving, manual-create idempotent replay, and safe receipt fallback without a write. The tests used synthetic accounts. The December 18 review preserved these results without rerunning the hosted tests.

Live Groq success, alert delivery and retention, and rollback across known-good hosted versions remain unverified. Staging is suspended pending further approved work. [Final hardening tracker](FINAL_HARDENING_PROGRESS.md#final-phase-2-hosted-execution)

## Final Phase 3 local verification

- `scripts/test-security.ps1` with the local JDK 21, Maven cache and Docker isolated Mongo replica set passed. Maven reported 99 tests, zero failures, zero errors and zero skips. Packaging succeeded.
- Local Docker build `expense-tracker-backend:final-phase3-local` succeeded. Image manifest list digest `sha256:1f27d4214482267a76f57a83fcd333e068aca825d88cb81552c0c7c94483226a`.
- Local tests cover neutral registration and account preservation, refresh rotation and replay, idempotent retry, logout revocation, independent sessions, idle and absolute expiry, origin and marker enforcement, trusted peer parsing and atomic shared authentication limits.
- Redacted Gitleaks scan of the staged patch found no leaks.
- The exact Phase 3 backend run passed all hosted checks, including tests, Maven dependencies, container build and image scan. The deployed backend passed the synthetic Chromium registration and session smoke through the paired Netlify candidate. The renewed bearer accessed the ledger after the original bearer expired, and returned 401 immediately after logout while still unexpired. See the [hosted verification record](FINAL_HARDENING_PROGRESS.md#hosted-verification-and-git-handoff). [Backend CI](https://github.com/gitesh2005/AI-Expense-Tracker/actions/runs/50241911852)
- Mandatory production release blockers remain pending: live Groq functionality with an isolated staging credential, alert delivery and log retention, and rollback across two known-good staging versions.

## Final Phase 4 local correctness verification

The full `scripts/test-security.ps1` suite passed 101 tests with zero failures or skips on a disposable MongoDB replica set. Maven produced the executable jar and the local Docker build passed. The first run exposed a concurrent MongoDB transaction conflict. The final run passed after bounded retries and durable outcome reconciliation. The receipt preview, concurrent keyed save, retention after deletion and archiving, full-ledger totals and stable cursor tests use synthetic data. Existing transaction rollback and exact XLSX coverage also passed. The paired hosted candidate still requires verification. [Phase 4 checkpoint](FINAL_HARDENING_PROGRESS.md#phase-4-implementation-and-verification-checkpoint)

The exact hosted CI runs passed. The paired staging smoke verified the provider fallback, a browser-injected receipt preview with live save and lost-response retry, XLSX and archive decimals, and archival replay protection. A separately seeded 1,001-row synthetic ledger verified the complete cursor boundary and matching 10.01 dashboard and archive totals. Live Groq success remains unverified. [Hosted record](FINAL_HARDENING_PROGRESS.md#phase-4-hosted-verification)

## Final Phase 5 candidate verification

`scripts/test-security.ps1` passed all 102 tests on a disposable MongoDB replica set, with no failures or skips. Maven packaging and the local Docker build succeeded. A new regression verified an authenticated ledger request extends the server idle deadline after the activity touch interval. The 1,002-row fixture verified exact totals and the last numeric cell of the generated XLSX after more than one workbook row window. Existing XLSX safe text, historical precision, account ownership, and archival transaction tests passed. No source changed in the frontend. Candidate hosted CI and the staging before-and-after comparison remain pending. [Performance baseline](PERFORMANCE_VERIFICATION.md)

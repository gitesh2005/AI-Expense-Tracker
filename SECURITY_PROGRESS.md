# Backend security hardening progress

- Repository `D:\Ai-Expense-Tracker\AI-Expense-Tracker`
- Remote `https://github.com/gitesh2005/AI-Expense-Tracker.git`
- Dedicated branch `security/backend-hardening`
- Baseline local and remote `main` `a1ea584a7faa44be008f2a2bfa8427668542f377`
- Phase 1 checkpoint `d03aa3530054d888e1737b336e883cd15a320d25` was verified at the remote security branch tip after the manual push. Remote and local `main` remained at the baseline.
- Phase 2 checkpoint `d489855314a3dc37c638f80570ced13ce7c98e65` was verified at the remote security branch tip after the manual push. Remote and local `main` remained at the baseline.
- Phase 3 checkpoint `953858517a1d94150c37cccd4b87de6760073862` was verified at the remote security branch tip after the manual push. Remote and local `main` remained at the baseline.
- Phase 4 checkpoint `8461eb80dbb714a5fcd4d1c52e22d2e3b1635a61` was verified at the remote security branch tip after the manual push. Remote and local `main` remained at the baseline.
- Phase 5 checkpoint `bd70a347567d1d2dda6e41845b2a22e8a6ffe559` was verified at the remote security branch tip after the manual push. Remote and local `main` remained at the baseline.
- Phase 6 checkpoint `12640cc3e6b617e085c1a6416f98c3d544706396` was verified at the remote security branch tip after the manual push. Remote and local `main` remained at the baseline.
- Phase 7 checkpoint `e53122c2061bdc26e3c1abbbbc3944a1696e45f0` was verified at the remote security branch tip after the manual push. Remote and local `main` remained at the baseline.
- Phase 8 checkpoint `d3761babea2ccb71516b8813efad85c178ed0416` was verified at the remote security branch tip after the manual push. Remote and local `main` remained at the baseline.
- Phase 9 checkpoint `3202935aaf1b4d0331209e083edef000fe73dd6b` was verified at the remote security branch tip after the manual push. Remote and local `main` remained at the baseline.
- Phase 10 checkpoint `3df214a3958c5f8b85bc05f13ed7371d9948bfaa` was verified at the remote security branch tip after the manual push. Remote and local `main` remained at the baseline.
- Phase 11 checkpoint `a481ba1b0e2e05e4391ff199a3b50db83eacd9f9` was verified at the remote security branch tip after the manual push. Remote and local `main` remained at the baseline.
- Phase 12 checkpoint `1c911bfb637dc9d0b10dcecbb9a9f1b3ae215a44` was verified at the remote security branch tip after the manual push. Remote and local `main` remained at the baseline.
- Phase 13 checkpoint `cea9a33495376379ad9f2303e11079a3d495e1dd` was verified at the remote security branch tip after the manual push. Remote and local `main` remained at the baseline.
- Phase 14 checkpoint `5eb0f98ce12ce46510322bdbe91beaea026e3029` was verified at the remote security branch tip after the manual push. Remote and local `main` remained at the baseline.
- Phase 15 checkpoint `a8e8a7bb7713b6e7ed39732bcdd36364638595a9` was verified at the remote security branch tip. [Exact GitHub-hosted CI run](https://github.com/gitesh2005/AI-Expense-Tracker/actions/runs/49988578469)
- Render's production service in My Workspace follows `main`. Its latest live deployment stayed at the baseline, and the ten most recent records contained no security-branch deployment.
- Frontend security phases are complete and their repository remains separate. Read the frontend integration documentation for compatibility before proposing API changes.

| Phase | Scope | Status | Approval |
| ---: | --- | --- | --- |
| 1 | Complete backend repository audit | COMPLETED | Approved and executed |
| 2 | Authentication and password security | COMPLETED | Explicit approval received and executed |
| 3 | JWT security | COMPLETED | Explicit approval received and executed |
| 4 | Broken access control and IDOR prevention | COMPLETED | Explicit approval received and executed |
| 5 | MongoDB database security | PARTIALLY COMPLETED | Repository work verified. Production access changes and smoke checks require separate approval |
| 6 | API input validation and financial integrity | COMPLETED | Explicit approval received and repository changes verified |
| 7 | Rate limiting and abuse prevention | COMPLETED | Explicit approval received and repository changes verified |
| 8 | CORS, HTTPS, CSRF and HTTP security | COMPLETED | Explicit approval received and repository changes verified |
| 9 | Groq AI security | COMPLETED | Explicit approval received and repository changes verified |
| 10 | Screenshot and file-upload security | COMPLETED | Explicit approval received and repository changes verified |
| 11 | Secrets and repository security | COMPLETED | Explicit approval received and repository changes verified |
| 12 | Dependency and Docker security | COMPLETED | Explicit approval received and repository changes verified |
| 13 | Error handling, logging and monitoring | COMPLETED | Explicit approval received and repository changes verified |
| 14 | Automated security testing | COMPLETED | Explicit approval received and repository changes verified |
| 15 | Backend CI/CD security | COMPLETED | Approved, pushed and exact hosted CI verified. Required-check enforcement is a release gate |
| 16 | Deployment compatibility and final verification | PARTIALLY COMPLETED | Approved and local verification complete. Hosted integration needs separate approval and access |

## Phase 1 checkpoint

Security fixes await their approved phases. The audit, security guidance, test evidence, and frontend-facing contract are documented. See [findings and severity](SECURITY_AUDIT.md), the [test report](SECURITY_TEST_REPORT.md), and the [frontend contract](FRONTEND_INTEGRATION_CONTRACT.md).

High priority findings are the lack of application-level abuse controls (BE-01), non-atomic archive and deletion (BE-05) and receipt content validation (BE-06). Open findings BE-02–BE-04 and BE-07–BE-14 cover authentication, JWT, amount validation, expensive reads and exports, AI inputs/outputs, build context, dependencies, errors, archive serialization and CI. Atlas controls, Render/HTTP behavior, build chain and historical metadata remain unverified (BE-R01–BE-R04).

Maven clean verify passed, 8 passed, 0 failed, 0 skipped. Gitleaks reported zero matches across 21 locally reachable commits. Docker runtime and scanning, cloud settings, and live frontend/backend compatibility are pending. The production merge requires successful end-to-end integration verification with an isolated or explicitly approved environment. No production variables or data were changed.

Continue one approved phase at a time. Commit reviewed and tested changes locally on this backend branch. Give the user an explicit PowerShell push command, then verify the push after their confirmation. Wait for separate approval to begin the following phase. Production deploys, repository merges, and cloud or credential changes require separate authorization.

## Phase 2 checkpoint

Phase 2 makes the existing BCrypt cost explicit, validates UTF-8 password input before hashing, protects credentials in serialization and diagnostics, disables the unused generated Spring user, and brings BCrypt work closer for missing and known accounts. The registration conflict response and existing valid login hashes are preserved. BE-03 is fixed locally. BE-02 and BE-12 are partially fixed, and BE-01 remains open for Phase 7. See [remediation status](SECURITY_AUDIT.md#phase-2-remediation).

The isolated offline Maven build passed all 16 tests, including eight new authentication tests. Gitleaks was run on the staged Phase 2 change. Isolated MongoDB integration and final browser verification remain pending. No frontend, production data or cloud configuration changes were required.

The Phase 2 checkpoint is verified on GitHub. The Render service continued to run the baseline.

## Phase 3 checkpoint

Signing configuration now fails fast, the verifier accepts only the configured HMAC algorithm, and protected calls require signature validation, issuer, audience, subject, a valid token lifetime, and a current account. Email stays in the auth response and is omitted from newly issued claims. BE-04 is partially fixed because per-token revocation remains unavailable and hosted configuration and browser verification are pending. Once deployed, this change requires users with old bearer tokens to sign in again. See the [frontend contract](FRONTEND_INTEGRATION_CONTRACT.md#authentication-cors-and-errors).

The isolated offline Maven build passed 26 tests with no skips or failures. The first run detected an incompatible JJWT registry API call, which was replaced with algorithm validation in the key locator before rerunning. Gitleaks source and staged scans are part of the Git review. No frontend, production data, or cloud settings were modified.

The Phase 3 checkpoint is verified on GitHub. The Render service continued to run the baseline.

## Phase 4 checkpoint

Category updates now atomically match ID and authenticated owner, modify only the requested category, and do not upsert (BE-15). Archive lists omit the persistence owner identifier (BE-13). Public authentication and health routes use method-specific rules. Empty 200 responses for single deletions preserve the frontend contract and conceal whether a foreign or absent record exists. Monthly archive transactionality (BE-05) remains pending.

The isolated Java 21 build passed 34 tests, including eight real MongoDB two-account tests, with no failures or skips. The receipt and insight providers were stubbed. MongoDB used a disposable loopback process and a generated fixture database. Hosted Atlas configuration and browser integration remain unverified. No frontend, production data or cloud configuration changed.

The Phase 4 checkpoint is verified on GitHub. The Render service continued to run the baseline.

## Phase 5 checkpoint

The repository candidate requires authenticated remote MongoDB connections with verified TLS, suppresses the driver's INFO settings dump, and adds stable owner/date/ID indexes without dropping existing indexes. Public page offsets and record ID syntax are bounded. Owner queries use slices with a per-query execution limit. The isolated Maven build passed 41 tests, including 11 disposable MongoDB tests and four connection-policy tests. Redacted source and staged scans are part of the Git review.

Read-only Atlas metadata confirmed the wildcard allowlist and the legacy administrator account. It confirmed the configured restricted account and existing index keys, but did not establish the deployed runtime identity or email index uniqueness in production. Render's documented service-specific outbound tab required dashboard sign-in. Narrow-only connectivity, production account changes and the recovery drill remain pending separate authorization. No production records, network policies, accounts, or deployment settings were changed. See the [deployment runbook](DEPLOYMENT_SECURITY.md) and [audit findings](SECURITY_AUDIT.md#phase-5-remediation).

The Phase 5 checkpoint is verified on GitHub. The Render service continued to run the baseline.

## Phase 6 checkpoint

Manual and receipt amounts now share an exact, bounded decimal rule. Strict JSON field types and calendar dates, a 16 KiB JSON body cap, and one-image receipt validation preserve the current frontend payloads. Insight totals retain BigDecimal values, and XLSX falls back to exact text when numeric cells cannot preserve a historical amount or total. Archive-and-clear uses a MongoDB snapshot transaction. An optional account-scoped manual-create idempotency key is backed by a partial unique index.

The isolated Java 21 Maven build passed 50 tests with no failures or skips. Disposable replica-set tests verified rollback on delete failure, retention of expenses added after the snapshot, concurrent keyed creation, and exact export of values beyond Excel's numeric precision. Source and staged secret scans are part of the Git review. No frontend, production data or cloud configuration changed.

Staging replica-set verification, optional frontend retry-key adoption, receipt retry protection and the open Phase 5 Atlas changes remain pending. The Phase 6 checkpoint is verified on GitHub. The Render service continued to run the baseline.

## Phase 7 checkpoint

Added bounded process-local rate limits for authentication and authenticated API requests, with separate account rate and instance concurrency limits for AI and bulk work. The frontend can read `Retry-After` on approved-origin 429 responses. Login windows expire without extending on rejection. Forwarded headers do not control client attribution. The local build passed 58 tests with no failures or skips. Source and staged secret scans are part of the Git review.

Production has no phase changes deployed. Render's proxy can pool clients by connected peer, and hosted quota behavior should be tuned with legitimate traffic in staging. Counter state resets on restart, does not coordinate across replicas, and authenticated requests resolve the current account before applying per-account limits. See the [deployment runbook](DEPLOYMENT_SECURITY.md#application-rate-limits--phase-7).

The Phase 7 checkpoint is verified on GitHub. The Render service continued to run the baseline.

## Phase 8 checkpoint

CORS now validates exact configured origins and allows only the methods and headers used by supported clients. The Render default is the deployed Netlify site. Local backend runs still support the Vite origin. Approved browsers can read retry and download metadata. Bearer-only stateless handling remains explicit. Security headers protect financial responses, token responses and errors from caching, framing, sniffing and referral leakage.

The isolated Java 21 Maven build passed 66 tests with no failures or skips. Read-only checks confirmed the live baseline public HTTP redirect and HTTPS headers. The first HTTPS check timed out and the retry succeeded. Source and staged scans are part of the Git review. Candidate hosted behavior, any preview origins and browser integration remain pending. No frontend, production data, or cloud settings changed.

The Phase 8 checkpoint is verified on GitHub. The Render service continued to run the baseline.

## Phase 9 checkpoint

Groq calls use a pinned destination and a bounded client with a single application attempt. Provider output is validated before use. Receipt fields cannot set ownership or date, and receipt categorization stays local. The candidate updates the default receipt model to Groq's documented replacement. The existing upload still saves one expense, and a pre-save confirmation flow requires coordinated frontend work.

The isolated Maven build passed 73 tests. It used mocked provider responses, synthetic credentials, and disposable MongoDB. No live Groq calls, frontend edits, cloud settings changes or deployment were performed. Hosted model overrides, provider behavior and data retention remain staging checks. See the [deployment runbook](DEPLOYMENT_SECURITY.md#groq-configuration--phase-9).

The Phase 9 checkpoint is verified on GitHub. Render continued to run the baseline.

## Phase 10 checkpoint

The existing bearer-authenticated receipt endpoint accepts exactly one uploaded file under `image`. The backend independently checks file size, declared MIME, the actual image container and dimensions. It bounds concurrent decoding, normalizes still PNG, JPEG and WebP to a fresh JPEG, and removes original filenames and embedded metadata from the provider payload. Groq still receives the visible receipt pixels and the application saves only validated expense fields for the authenticated owner. No remote receipt URL is accepted.

The Java 21 Maven build and local regressions are recorded in the [test report](SECURITY_TEST_REPORT.md#phase-10--screenshot-and-file-upload-security). BE-06 is fixed locally. Staging browser uploads, Groq extraction quality, retention, deployed memory behavior, and the container build remain release checks. Previously open Atlas, deployment, and repository history items remain in the [findings inventory](SECURITY_AUDIT.md). The frontend and production systems were untouched.

The Phase 10 checkpoint is verified on GitHub. Render continued to run the baseline.

## Phase 11 checkpoint

Added a value-free backend environment template, Git ignore rules for local credential files, and a restricted Docker context with explicit production copies. MongoDB parse failures now carry a generic startup message, and URI-parser warnings are disabled to keep configured URI fragments out of logs. Runtime variable names and API behavior were preserved.

Maven passed 83 tests with no failures or skips on loopback-only test infrastructure. Startup probes verified candidate log redaction. The historical placeholder connection string in BE-R04 retains endpoint metadata requiring private owner classification. No production settings, data, credentials or Git history changed. See the [test report](SECURITY_TEST_REPORT.md#phase-11--secrets-and-repository-security).

The Phase 11 checkpoint is verified on GitHub. Render continued to run the baseline.

## Phase 12 checkpoint

Updated Spring Boot, POI and embedded Tomcat. Both Docker stages use patched, digest-pinned Temurin 21 on Alpine 3.24 and apply signed OS updates. The image has a non-root runtime and root-owned read-only application JAR. Maven Wrapper downloads are checksum-verified.

Maven passed 83 tests with no failures or skips. The final Maven tree had no OSV matches, and Trivy reported zero vulnerability or secret matches in the final local runtime image. Local container checks verified Java, file permissions, a non-default Render-style port, protected 401 responses and receipt normalization. Hosted rollout, live integration, production image verification and branch protection remain release checks. See the [audit](SECURITY_AUDIT.md#phase-12-remediation) and [test report](SECURITY_TEST_REPORT.md#phase-12--dependency-and-docker-security).

The Phase 12 checkpoint is verified on GitHub. Render continued to run the baseline.

## Phase 13 checkpoint

The backend uses safe messages and route templates in API errors. A server-generated request ID correlates responses and sampled JSON security events. The public health response is minimal, and the packaged backend contains no Actuator libraries.

The full Java 21 Maven run passed 87 tests with no failures or skips. A local Docker build and loopback smoke test verified response/log correlation without exposing synthetic header data. Gitleaks checks of source and staged changes found no leaks. Hosted monitoring, edge error behavior and full integration remain release checks. No frontend or deployment configuration changed. See the [test report](SECURITY_TEST_REPORT.md#phase-13--error-handling-logging-and-monitoring).

The Phase 13 checkpoint is verified on GitHub. Render continued to run the baseline.

## Phase 14 checkpoint

Added a repeatable Docker-based security test runner and shared isolated Spring test settings. Added seven automated checks for database registration and login, scalar validation, JWT rejection at the HTTP boundary, and authenticated receipt processing with real normalization and a mocked Groq boundary.

All 94 tests passed, with no failures or skips. The production Docker build and isolated health smoke passed. Redacted source and staged scans found no secrets. The API, production application code and Dockerfile were unchanged. CI enforcement, hosted browser integration and the approved rollout remain pending. See the [test report](SECURITY_TEST_REPORT.md#phase-14--automated-security-testing).

The Phase 14 checkpoint is verified on GitHub. Render continued to run the baseline.

## Phase 15 checkpoint

Added a read-only GitHub Actions workflow for backend pushes and pull requests, and weekly Maven, Docker and GitHub Actions Dependabot updates. The workflow runs the full local-fixture suite, redacted Git secret scanning, resolved Maven dependency scanning and a local Docker build and scan. It contains no deployment steps.

Actionlint and Dependabot schema validation passed. Maven passed 94 tests with no failures or skips. Local Gitleaks and both Trivy gates passed. The Maven scan also rejected a disposable known-vulnerable inventory fixture. See the [test report](SECURITY_TEST_REPORT.md#phase-15--backend-cicd-security).

The manual Phase 15 push was verified on GitHub. All hosted CI steps passed. Backend and frontend `main` and Render production remained at their baselines. GitHub reports backend `main` as unprotected.

## Phase 16 checkpoint

Resumed the interrupted verification with the tested backend source at `a8e8a7bb7713b6e7ed39732bcdd36364638595a9` and the read-only frontend security commit at `8fa610812993672530e07abc760ee86798c6f51c`. The frontend repository, backend runtime code, and cloud settings were left intact. Phase 16 updates six documentation files. The local Phase 16 checkpoint is the commit containing this entry. The last verified remote security tip before its manual push is `a8e8a7bb7713b6e7ed39732bcdd36364638595a9`.

Maven `verify` passed 94 tests, including 20 MongoDB-backed tests, with zero failures and skips. The local production Docker image built and ran as a non-root user. Trivy found zero vulnerability and secret matches. Gitleaks found zero matches in 32 reachable commits, backend source, frontend production assets and the Phase 16 staged documentation. Frontend lint, production build and npm advisory audit passed. Six isolated Chromium workflow checkpoints passed, including registration, legacy BCrypt login, financial operations, account isolation, receipt and insight fallback, and expiry.

The release remains on hold. Public Render health and CORS preflight probes timed out from the verification environment. Authenticated hosted integration, real Groq calls, Atlas identity and network restrictions, recovery and indexes, branch rules, and production alert delivery remain open. The [release report](SECURITY_RELEASE_REPORT.md) preserves the full finding inventory and dispositions. The [test report](SECURITY_TEST_REPORT.md#phase-16--deployment-compatibility-and-final-verification) records test scope. The [deployment runbook](DEPLOYMENT_SECURITY.md#phase-16-release-sequence-and-rollback) gives the release gates and rollback sequence.

Pending Git operation is the user-run manual push. After confirmation, verify the Phase 16 commit and its hosted run, check both `main` baselines and review Render deployment history again.

```powershell
git -C "D:\Ai-Expense-Tracker\AI-Expense-Tracker" push origin refs/heads/security/backend-hardening:refs/heads/security/backend-hardening
```

Phase 16 is the last audit phase. The next verification step is an explicitly approved rehearsal against isolated hosted infrastructure with synthetic accounts. Production merge, deployment, cloud changes and credential rotation need separate approval.

## Final remediation roadmap

The Phase 16 manual push and exact hosted CI now stand verified at backend `7e65a7b6187ed8135f4de81420e84a10c9966e78`. The matched frontend checkpoint remains `8fa610812993672530e07abc760ee86798c6f51c`. Both `main` refs remain at their baselines. [Backend CI](https://github.com/gitesh2005/AI-Expense-Tracker/actions/runs/50019994796) · [Frontend CI](https://github.com/gitesh2005/AI-Expense-Tracker-Frontend/actions/runs/49760108550)

Final Phase 1 read-only verification and the staging plan are recorded in [FINAL_HARDENING_PROGRESS.md](FINAL_HARDENING_PROGRESS.md). Its status is PARTIALLY COMPLETED because private dashboard evidence, the live database identity and backup and restore evidence remain open. Final Phase 2 requires explicit approval of the staging scope. Production remains on hold.

Final Phase 2 was approved for the USD 0 isolated staging plan using synthetic data. The manual Final Phase 1 push at `bac5f9004407e14d5be7b03c0a20f19ccef07e80` and its hosted CI passed. The pre-deployment checkpoint created a separate Atlas Free staging cluster and Netlify Free site and verified the frontend staging build locally. [Final Phase 2 checkpoint](FINAL_HARDENING_PROGRESS.md#final-phase-2--hosted-staging-and-authenticated-integration)

The hosted run passed the core synthetic browser and API smoke checks. Both exact Phase 2 checkpoint builds passed hosted CI. The resumed review found the staging Render API active after an intervening resume event, restored its suspension, and verified that both production deploy IDs were unchanged. Render and Netlify showed USD 0.00 at review time. Live Groq, alert delivery, and rollback rehearsal remain pending. [Hosted verification](FINAL_HARDENING_PROGRESS.md#final-phase-2-hosted-execution)

Unexpected session expiration is queued for Final Phase 3. The user reported a sign-in prompt possibly within one to two minutes. Production applicability, cause and severity remain unverified. The documented 120-second staging test setting was specific to isolated verification. Investigation, policy decisions and implementation await explicit Phase 3 approval. [Finding and acceptance criteria](FINAL_HARDENING_PROGRESS.md#final-phase-3-intake--unexpected-session-expiration)

### Final Phase 3 local checkpoint

Session lifecycle, registration disclosure and authentication abuse controls are implemented and locally verified. Both exact code commits passed hosted CI. The staged browser verified neutral registration, renewal, and server-side logout revocation before natural token expiration. See the [Final Phase 3 tracker](FINAL_HARDENING_PROGRESS.md#final-phase-3--remaining-application-security).

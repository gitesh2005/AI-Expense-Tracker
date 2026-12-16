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

# Backend security release review

## Release decision

The backend candidate has passed local regression, container verification, and the core authenticated hosted smoke tests with the paired frontend in isolated staging. **Production merge and rollout remain blocked** pending live Groq and alert verification, rollback rehearsal, required CI enforcement, production Atlas controls and recovery evidence, and explicit release approval. The frontend and backend are separate repositories and require separate approvals. [Final Phase 2 evidence](FINAL_HARDENING_PROGRESS.md#final-phase-2-hosted-execution)

The backend runtime tested here is [Phase 15 `a8e8a7b`](https://github.com/gitesh2005/AI-Expense-Tracker/commit/a8e8a7bb7713b6e7ed39732bcdd36364638595a9). Phase 16 records evidence and the release plan. The frontend input is the read-only [security commit `8fa6108`](https://github.com/gitesh2005/AI-Expense-Tracker-Frontend/commit/8fa610812993672530e07abc760ee86798c6f51c). Backend `main` and production Render remained at `a1ea584a7faa44be008f2a2bfa8427668542f377`. Frontend `main` remained at `c898e2fe58ec21b39b1e3f8ed20a494f877fa651`. Render's production service follows `main` and has pull-request previews disabled. [Phase 15 successful hosted run](https://github.com/gitesh2005/AI-Expense-Tracker/actions/runs/49988578469) · [Render service](https://dashboard.render.com/web/srv-dajcg70jo6nc73daidi0)

## Findings and verification

Statuses apply to the candidate, with hosted dependencies called out separately. The [audit inventory](SECURITY_AUDIT.md) records affected lines, root causes and the phase-by-phase mitigations.

| Finding ID | Severity | Vulnerability or risk | Previous status | Current status | Evidence |
| --- | --- | --- | --- | --- | --- |
| BE-01 | High | Unbounded abuse of auth and costly routes | Open | PARTIALLY FIXED | Local account and peer limits, shared work caps and 429 passed. Counters are process-local. Hosted peer attribution and quota tuning remain open. |
| BE-02 | Medium | Account enumeration and uneven credential work | Open | PARTIALLY FIXED | Generic login failures and dummy BCrypt verified. Duplicate registration still returns 409. Existing BCrypt costs vary. |
| BE-03 | Medium | Password byte bounds and credential handling | Open | FIXED AND VERIFIED | UTF-8 bounds, BCrypt storage, legacy verification and safe responses tested. |
| BE-04 | Medium | JWT validation and lifecycle gaps | Open | PARTIALLY FIXED | Algorithm, claims, lifetime and account checks verified. An already copied valid bearer can survive client logout until expiry or revocation through account or signing-key changes. |
| BE-05 | High | Archive and delete could leave inconsistent data | Open | FIXED AND VERIFIED | Local replica-set rollback, concurrent inserts and exact totals verified. Confirm Atlas permissions and transactions in isolated staging. |
| BE-06 | High | Receipt bytes trusted before processing | Open | FIXED AND VERIFIED | Limits, MIME and signatures, dimensions and re-encoding verified locally. Hosted OCR quality and memory behavior remain release checks. |
| BE-07 | Medium | Inconsistent financial and AI input validation | Open | PARTIALLY FIXED | Shared strict decimal and date constraints, bounded AI output and owner-scoped persistence verified. Receipt upload still saves before review. |
| BE-08 | Medium | Unbounded list and bulk work | Open | PARTIALLY FIXED | Bounded list pagination and bulk limits verified. A single export, insight or archive operation can traverse a large account. |
| BE-09 | Medium | AI endpoint and provider output trust | Open | FIXED AND VERIFIED | Pinned HTTPS destination, bounded responses, validated fields and safe fallbacks verified with mocks and local provider-disabled behavior. Live Groq remains a release check. |
| BE-10 | Medium | Local credentials could enter Git or image layers | Open | FIXED AND VERIFIED | Restricted build context, secret scans and runtime image review passed. |
| BE-11 | Medium | Affected POI and Commons Compress | Open | FIXED AND VERIFIED | POI 6.0.1 and Commons Compress 1.28.0, with passing XLSX regression. |
| BE-12 | Medium | Raw error detail and missing request correlation | Open | FIXED AND VERIFIED | Safe messages, template paths, server-generated request IDs and sampled redacted JSON logs verified. Hosted alerting and retention remain open. |
| BE-13 | Low | Archive response exposed internal ownership | Open | FIXED AND VERIFIED | DTO excludes owner ID and preserves frontend archive fields. |
| BE-14 | Low | Missing backend CI and review gate | Open | PARTIALLY FIXED | Exact Phase 15 GitHub-hosted test and scan job passed. GitHub reports backend `main` as unprotected. |
| BE-15 | Medium | Category updates could recreate concurrently deleted records | Open | FIXED AND VERIFIED | Owner-and-ID scoped atomic update with no upsert. Cross-account mutations remain denied. |
| BE-16 | Medium | Remote MongoDB TLS and credential configuration gaps | Open | FIXED AND VERIFIED | Effective remote driver settings checked at startup. Hosted credentials, TLS and Atlas connectivity still need staging evidence. |
| BE-17 | Medium | Duplicate writes during retries | Open | PARTIALLY FIXED | Optional per-owner manual-create idempotency tested. The frontend does not send the header. Receipt saves are unkeyed. |
| BE-18 | Medium | Weak CORS and transport defaults | Open | FIXED AND VERIFIED | Local origin allowlist, preflight, bearer-only behavior and security response headers verified. Hosted browser and edge behavior remain release checks. |
| BE-19 | Medium | MongoDB URI fragments could enter logs | Confirmed | FIXED AND VERIFIED | URI parser warning suppression and safe errors confirmed with synthetic startup probes. |
| BE-20 | High | Affected Tomcat revisions | Confirmed | FIXED AND VERIFIED | Tomcat 11.0.30 and passing HTTP regressions. |
| BE-21 | High | Affected Jackson components | Confirmed | FIXED AND VERIFIED | Jackson 3.1.8 and 2.21.8 and passing parsing regressions. |
| BE-22 | High | Old Java and unsupported Alpine base | Confirmed | FIXED AND VERIFIED | Patched Temurin 21 and Alpine 3.24 with signed package updates. Local image scan and runtime verified. |
| BE-R01a | High | Atlas wildcard source access | Confirmed | MANUAL ACTION REQUIRED | Read-only metadata still shows a wildcard. Confirm Render egress and validate scoped access in staging first. |
| BE-R01b | High | Legacy elevated Atlas database user | Confirmed | MANUAL ACTION REQUIRED | Read-only metadata still shows an elevated user and a cluster-scoped application user. Verify the active identity and legacy dependencies before reducing grants. |
| BE-R01c | Medium | Production index and recovery evidence incomplete | Pending | MANUAL ACTION REQUIRED | Verify installed email uniqueness, additive candidate indexes, backups and a restoration drill. |
| BE-R02 | Medium | Hosted Render, browser and proxy compatibility | Pending | PARTIALLY FIXED | Core authenticated workflows passed on the isolated hosted pair. Live Groq, alert delivery, rollback rehearsal, and production validation remain release gates. |
| BE-R03 | Medium | Build chain and hosted protection gaps | Pending | PARTIALLY FIXED | Wrapper checksum, pinned container bases and green CI confirmed. Required checks and rollout approval remain open. |
| BE-R04 | Low | Historical Atlas endpoint metadata | Pending | MANUAL ACTION REQUIRED | Placeholder credentials and endpoint metadata documented. No active credential was established. Confirm the endpoint privately. |

## Before and after

- The candidate keeps the existing registration and login API, verifies BCrypt byte limits and bounded JWTs, and uses the current account for owner-scoped reads and writes. Deployment and rollback each require planning for clients to sign in again.
- Receipt intake now validates content and dimensions and sends re-encoded pixels without the original metadata. AI calls have bounded inputs and outputs. The authenticated receipt operation still saves one expense on success.
- Monthly archive and deletion share a transaction. Exact decimal handling, bounded public queries, rate limits and read-only monitoring events protect normal financial workflows.
- Builds verify Maven's download checksum and use pinned Java images, restricted Docker inputs, redacted scans, and a tested CI workflow. No part of the workflow publishes an image or deploys it.

See the [test report](SECURITY_TEST_REPORT.md#phase-16--deployment-compatibility-and-final-verification) for actual test counts and artifact evidence, the [frontend contract](FRONTEND_INTEGRATION_CONTRACT.md) for compatibility, and the [deployment runbook](DEPLOYMENT_SECURITY.md#phase-16-release-sequence-and-rollback) for the staging, production and recovery sequence.

## Backend phase commits

All entries through Phase 15 were verified on GitHub. The Phase 16 commit hash is recorded by Git when this report is committed.

| Phase | Backend commit |
| --- | --- |
| 1 — Repository audit | `d03aa35` |
| 2 — Authentication and passwords | `d489855` |
| 3 — JWT | `9538585` |
| 4 — Access control | `8461eb8` |
| 5 — MongoDB | `bd70a34` |
| 6 — Input and financial integrity | `12640cc` |
| 7 — Rate limiting | `e53122c` |
| 8 — Browser and transport policy | `d3761ba` |
| 9 — Groq | `3202935` |
| 10 — Screenshot uploads | `3df214a` |
| 11 — Secrets and repository | `a481ba1` |
| 12 — Dependencies and Docker | `1c911bf` |
| 13 — Errors and monitoring | `cea9a33` |
| 14 — Automated tests | `5eb0f98` |
| 15 — CI/CD | `a8e8a7b` |
| 16 — Final verification | This local documentation checkpoint |

Phase 16 creates this release report and updates the audit, test report, compatibility contract, runbook and progress tracker. All earlier implementation files remain identifiable in their phase commits. The exact manual push refspec and the repository path are recorded in the [progress tracker](SECURITY_PROGRESS.md).

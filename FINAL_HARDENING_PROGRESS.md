# Final hardening progress

This tracker follows the 32 original frontend and backend phases. The two repositories retain separate security branches, local-only phase commits, manual pushes and separate phase approvals.

| Final phase | Scope | Status | Approval and checkpoint |
| ---: | --- | --- | --- |
| 1 | Cloud infrastructure security | PARTIALLY COMPLETED | Read-only checks and staging plan completed. Owner evidence remains open. |
| 2 | Hosted staging and authenticated integration | AWAITING USER APPROVAL | The isolated resources and origin strategy below require explicit approval before provisioning or deployment. |
| 3 | Remaining application security | NOT STARTED | Wait for explicit phase approval. |
| 4 | Financial data correctness and reliability | NOT STARTED | Wait for explicit phase approval. |
| 5 | Performance and scalability optimization | NOT STARTED | Wait for explicit phase approval. |
| 6 | Production release and rollback | NOT STARTED | Release and production actions require separate explicit approval. |

## Final Phase 1 — Cloud infrastructure security

### Candidate and production checkpoints

| Repository | Reviewed security ref | Hosted Actions | Production `main` |
| --- | --- | --- | --- |
| Backend | `security/backend-hardening` at `7e65a7b6187ed8135f4de81420e84a10c9966e78` | Exact run succeeded. [Run 50019994796](https://github.com/gitesh2005/AI-Expense-Tracker/actions/runs/50019994796) | `a1ea584a7faa44be008f2a2bfa8427668542f377` |
| Frontend | `security/frontend-hardening` at `8fa610812993672530e07abc760ee86798c6f51c` | Exact run succeeded. [Run 49760108550](https://github.com/gitesh2005/AI-Expense-Tracker-Frontend/actions/runs/49760108550) | `c898e2fe58ec21b39b1e3f8ed20a494f877fa651` |

The backend checkout is `D:\Ai-Expense-Tracker\AI-Expense-Tracker`. Its origin is the backend GitHub repository. The separate frontend checkout remained untouched on its local `main`. Frontend evidence came from the pinned security revision and remote metadata. This documentation checkpoint does not change application or build inputs.

### Evidence and release gates

| Area | Confirmed through read-only inspection | Remaining evidence or action |
| --- | --- | --- |
| GitHub required checks | Both exact candidate runs succeeded. Both `main` refs report `protected: false`, the effective-rule arrays are empty, and no rulesets were returned by either repository's public API. Both candidate SHAs have zero GitHub deployment records. | Under separate approval, require `Verify backend` and `Verify frontend` on their respective `main` rules. Check enforcement and deploy triggers before merge. |
| Render production | My Workspace serves baseline deploy `dep-dcge09bl550s73epqqp0`. The service is Free Docker in Oregon, follows `main`, auto-deploys on commits, disables pull-request previews and has no custom HTTP health path. The service has database, JWT, CORS and Groq settings by key name. | The connector does not expose outbound CIDRs or env values. Obtain the exact production service ranges from **Connect → Outbound**. The service's inbound access policy is separate. Verify effective origin settings and authenticated readiness in an approved rehearsal. [Render service](https://dashboard.render.com/web/srv-dajcg70jo6nc73daidi0) · [Outbound IP documentation](https://render.com/docs/outbound-ip-addresses) |
| Atlas access and identity | The Free MongoDB 8.0 cluster is idle in AWS US West. Its only source-network rule is the IPv4 wildcard. One database user has an unscoped `atlasAdmin` role. Another has cluster-scoped application-database `readWrite`. | **High severity.** The presence of the scoped user does not establish the active Render identity. The live setting uses the database URI alias by key name, but the connector omits its value. An authorized owner must confirm a redacted match to the scoped or elevated role, verify a fresh connection, and check legacy dependencies such as backup, scripts and developer access. Do not infer disuse from the role list. Network and access changes require separate approval. |
| Atlas indexes | Metadata-only index reads found the existing `users.email`, `expenses.owner_expense_date_idx`, and `monthly_archive.owner_archived_date_idx` indexes. The two expected owner/date indexes have the expected existing key order. The production collection metadata did not show the candidate's additive owner/date/ID and idempotency indexes. | The connector omits the email index's unique flag and index options. Verify them with approved metadata access. Test unique constraints, candidate index provisioning, and transaction permissions with a scoped account in staging before an approved release. No index should be dropped to test this. |
| Backup and recovery | Atlas plan and cluster metadata were readable. Managed backup enrollment, last successful backup, a restore drill, and measured recovery objectives were unavailable. | Obtain redacted backup inventory and recovery evidence. For a no-cost path, use separately approved encrypted logical backups and an isolated restore target. Synthetic staging proves the procedure. A production-data restore drill needs its own restricted target and authorization outside synthetic staging. [Atlas backup options](https://www.mongodb.com/docs/atlas/backup-restore-cluster/) |
| Netlify public headers and private settings | HTTPS HEAD to `/` and `/index.html` returned 200 with HSTS and shell revalidation. The public HTML does not emit the candidate CSP, frame protection, nosniff, referrer or permissions policy. Netlify and Render Dashboard browser sessions required sign-in. | Verify the private Netlify production branch, automatic publish and preview settings, publish directory, current deploy ID and billing headroom through authorized dashboard evidence. Verify actual headers on a separate staging site. [Netlify custom headers](https://docs.netlify.com/manage/routing/headers/) |

### Staging resource proposal and approval boundary

The target cost is **USD 0**, conditional on account availability and verified quota. Resource names are proposed and subject to platform availability. Reserve no resources yet. Stop for approval if a free resource, quota isolation or required access control is unavailable.

| Proposed resource | Isolation and configuration | Credentials, access and cost |
| --- | --- | --- |
| Render Free Docker web service `ai-expense-tracker-staging`, Oregon | Separate service with manual deployments, pull-request previews off, no production environment groups, and `/api/health` for liveness. Pin the reviewed backend revision. Use only the exact verified Netlify staging origin in `CORS_ALLOWED_ORIGINS`. Compare a replacement with the prior staging artifact when rehearsing rollback. | Render workspace deploy permission, GitHub read access to the backend candidate, a unique staging MongoDB URI and a newly generated staging JWT signing secret. Budget zero within the workspace's remaining free compute, build and outbound allowances. Verify shared allowances before provisioning. |
| Atlas project `AI Expense Tracker Staging`, one Free cluster `ExpenseTrackerStaging`, database `expense_tracker_staging` | Separate project and database containing synthetic accounts and synthetic historical fixtures only. Use a cluster-scoped `readWrite` staging account for the application database. Configure access for the staging service's verified egress and any explicitly approved, expiring fixture path. Keep the wildcard off this new project. Verify index setup under the staging role. | Atlas project and database-user provisioning permission. Create a staging-only credential directly in secure storage. One Free cluster per project under the standard limit. Use logical backup/restore rehearsal without premium backup enrollment. [Atlas Free limits](https://www.mongodb.com/docs/atlas/reference/free-shared-limitations/) |
| Separate Netlify static site `ai-expense-tracker-staging` | Separate site and origin, no production domain or environment settings. Publish only a manually approved `dist` build carrying the staging header policy. Confirm available access controls or use a short-lived synthetic-only site with explicitly approved access exposure. | Netlify site admin/deploy access and GitHub read access to the frontend candidate if repository-linked. Browser settings contain a public URL only. Budget zero within verified Free credits or applicable legacy quota. Avoid a workspace setup where exhausting staging quota could interrupt production. [Netlify Free pricing](https://docs.netlify.com/manage/billing/billing-for-credit-based-plans/credit-based-pricing-plans/) |
| Optional Groq staging project/key `expense-tracker-staging` | Run credential-free fallback first. Enable live tests with only a few synthetic text and receipt samples, no production key and no production data. Verify model entitlement, request budget and retention before use. | Groq project/key permission. Keep the key in Render staging only. Budget zero only if an approved Free account and required models are available. Skip live provider testing and keep its gate open if a paid plan would be needed. [Groq rate limits](https://console.groq.com/docs/rate-limits) |

The production frontend build pins the Render origin in both its client allowlist and CSP. A build variable alone will not connect it to staging. Preserve the exact reference revisions above. In Final Phase 2, obtain approval for a reviewed **staging-only origin configuration** that binds one exact HTTPS API origin in the staging client and header. Record the resulting build's SHA separately and verify that production output still pins the original API origin. Treat tests of the derived staging artifact and the exact existing production artifact as distinct evidence. Use the exact production artifact for policy and rendering checks with synthetic mocked responses, and the staging artifact for native authenticated cross-origin tests against the exact backend candidate. Do not route staging browser credentials through production or loosen the production policy.

### Verification and handoff

- Read-only commands checked both Git roots and remotes, branch refs, GitHub Actions runs, effective rules and deployment records. The hosting and Atlas connectors supplied configuration and index metadata only. Public HTTPS HEAD checked Netlify response headers.
- This phase changes the two tracking documents only. Existing build, regression and hosted CI evidence was verified at the pinned commits. Application tests and benchmarks were not rerun for documentation.
- Keep production release on hold. Obtain redacted owner evidence for Render outbound ranges and whether the runtime identity is the scoped account, Atlas uniqueness and recovery readiness, and Netlify triggers and quota. Then confirm the approved isolation, origin strategy and provisioning scope before starting Final Phase 2.
- The backend documentation checkpoint is a separate local commit. The user runs the manual push and the remote commit will be rechecked after confirmation.

```powershell
git -C "D:\Ai-Expense-Tracker\AI-Expense-Tracker" push origin refs/heads/security/backend-hardening:refs/heads/security/backend-hardening
```

# Deployment security

## MongoDB Atlas checkpoint — Phase 5

The read-only Atlas check confirmed one Free cluster on AWS, a single project access-list entry of `0.0.0.0/0`, a legacy account with `atlasAdmin`, and an application database account with `readWrite` on `expense_tracker` scoped to the cluster. These are granted roles. The account actually used by the deployed Render process and any clients still using the legacy account remain unverified. Render metadata confirmed the service is in Oregon and deploys from `main`. The service-specific outbound list requires a dashboard session. The connector did not expose it and the dashboard browser opened to sign-in.

Read-only index inspection confirmed the Atlas `users.email` index and the existing two-key owner/date indexes on expenses and archives. The Atlas connector returns index names and keys but omits the unique flag. Verify the installed email index's uniqueness in Atlas before relying on it for registration race protection. The isolated candidate verified that duplicate email insertion is rejected.

The application requires authentication and TLS for remote databases and refuses disabled TLS hostname checks. Loopback remains available for local development and tests. Keep the credentials in Render's secret configuration and use the canonical `SPRING_MONGODB_URI`. The legacy variable remains a compatibility fallback. Before rollout, privately confirm the configured database and account name without copying the URI, password, or any credential into an issue, chat, shell history, or log.

## Planned network and account change

These steps require separate production change approval. No access-list or database-user changes were made in Phase 5.

1. Open **Connect → Outbound** on the actual Render backend service and record all listed CIDRs. Verify whether the service uses shared region CIDRs or an assigned dedicated set. The service's inbound allowlist cannot be used for this. Record any approved backup or admin client ranges and configure only the necessary destinations. [Render outbound IPs](https://render.com/docs/outbound-ip-addresses)
2. Confirm the running application uses the cluster-scoped account with only the database's `readWrite` role by inspecting the configured username privately and verifying a normal database-backed read with that deployment. Inventory other services, scripts, backup jobs, and local connection profiles that may still use the old admin account. Atlas database access history is unavailable on Free clusters, so lack of recent activity in the dashboard cannot establish that the account is unused. [Atlas access history](https://www.mongodb.com/docs/atlas/access-tracking/)
3. On isolated infrastructure, test a candidate with an explicit allowlist and no wildcard. During a separately approved production window, add the exact required CIDRs while retaining the current rule, then verify the entries are active. That overlap verifies the entries exist. It does not verify that Render can connect without the wildcard.
4. After explicit approval to remove the wildcard, apply the narrower rule and verify a **new** database connection from the actual Render service. Use an approved synthetic test account and normal authenticated reads, and monitor connection, authentication, and response errors through an agreed observation window. Check that backup and admin paths still work. A health-only response or a reused connection is insufficient. If connectivity fails, restore the explicitly pre-approved previous rule for the rollback window or add the missing verified narrow CIDR, then confirm fresh connections and document the cause. Make any temporary broad rollback entry expire.
5. Once the dependency inventory, recovery credentials, and monitored checks confirm the legacy admin account can be retired, remove or reduce its rights in a separate authorized change. Keep everyday application, backup and administrative credentials separate. Recheck privileges and connectivity after each change.

## Index rollout

The candidate adds distinct owner/date/ID indexes that match the list sort without renaming or dropping the existing indexes. Verify collection and index storage headroom on Atlas Free before rollout. Confirm the application identity can create the candidate's indexes or arrange approved pre-creation. Verify the new names, key order and representative scoped query plans, and retain the previous indexes during rollback. Review any duplicate or nonconforming emails in an isolated copy before changing unique index provisioning. [Atlas Free limits](https://www.mongodb.com/docs/atlas/reference/free-shared-limitations/)

## Financial write rollout — Phase 6

- Archive-and-clear requires a MongoDB replica set with transaction support. Verify the effective staging connection and both collections before rollout. The service uses snapshot reads and majority commit. On a standalone MongoDB server the archive operation fails without clearing records. A failed archive response is ambiguous if connectivity is lost during commit, so refresh the account's expenses and archives before retrying. [MongoDB transactions](https://www.mongodb.com/docs/manual/core/transactions/)
- Verify the new partial unique `owner_create_key_idx` on `expenses` before exposing the optional manual-create retry header to clients. Its key covers owner plus request key and excludes documents without a string key, including existing expenses. Retain the additive index and data during rollback. Review legacy malformed financial records in an isolated environment before any repair and leave production records untouched during testing.

## Application rate limits — Phase 7

| Scope | Per-instance policy |
| --- | --- |
| Login | 5 validly formed attempts per normalized account, 60 requests per connection peer, and 120 across the instance per minute |
| Registration | 15 requests per connection peer and 30 across the instance per minute |
| Authenticated API | 100 requests per authenticated account per minute |
| AI creation, receipt and insights combined | 10 requests per authenticated account per minute and up to 4 concurrent requests across the instance |
| Archive and export combined | 3 requests per authenticated account per minute and up to 2 concurrent requests across the instance |

Windows start with the first request and expire after one minute. Rejections do not extend expirations. Validly formed login attempts count before BCrypt whether they succeed or fail. Requests admitted by a wider budget can consume it even when a narrower budget rejects. Work rejected for concurrency can also consume rate quota. A full identity map rejects new identities until a slot expires. The six keyed maps are each capped at 2,048 entries and remove expired entries on use. Saturated concurrency returns 429 with a two-second retry hint. Authenticated quotas run after JWT and account lookup. Health and CORS preflights are exempt.

Rate limiting uses the direct connection peer and keeps Spring forwarded-header processing disabled. Header values supplied by a client cannot create new rate buckets. Render proxies can share a peer address across clients, so the peer budgets are aggregate in that case. Review legitimate authentication traffic in staging before rollout. Per-client IP attribution requires a separately verified trusted-proxy or edge policy, including testing from direct or private paths. [Render proxy behavior](https://render.com/articles/how-render-handles-ddos-attacks)

Counters reset on restart and are independent across instances. Concurrency permits are process-local and held until the synchronous handler finishes. Keep an edge or shared limiter under consideration if the app scales out or needs to absorb larger volumes. Hosted CORS, quota tuning and source-network attribution remain release checks.

## Atlas Free backup and recovery

- Set a baseline of daily backups with seven daily and four weekly copies, adjusted to the project's recovery needs and storage policy. Export only the application database using MongoDB Database Tools with a separate account scoped to read the application database and its index metadata. Use secret storage or a tightly restricted tools configuration file. Keep passwords and connection strings out of command arguments and output. Encrypt each archive at creation or immediately within its restricted destination, and store it off the Render host. A compressed archive still requires encryption. Record the timestamp, scope, tool version, checksum and retention expiry in the backup inventory. [MongoDB backup and restore](https://www.mongodb.com/docs/atlas/backup-restore-cluster/)
- For Free clusters use an app-database logical dump. Skip the `admin` database and oplog-dependent options. A live dump can span concurrent writes across collections, so schedule a quiet window or an approved write pause if a consistent cross-collection snapshot is required. Back up the rules and role design separately as redacted operational configuration. [Atlas command limits](https://www.mongodb.com/docs/atlas/unsupported-commands/)
- Exercise a restore monthly and before risky changes. Restore to a disposable isolated database or a separate test deployment using a distinct destination namespace. Verify the checksum, restore exit status, document counts per expected collection, unique and owner-scoped indexes, and a two-user application smoke test. Keep restored production data inside the authorized environment with restricted access and remove the disposable restoration according to retention policy. Use synthetic data for routine test runs. Do not overwrite the production database during a drill. [MongoDB restore tools](https://www.mongodb.com/docs/database-tools/mongorestore/)
- Before a real recovery, obtain approval, preserve the affected database, restore and validate the backup in isolation, and agree on a cutover and rollback target. Redirect the application only in an approved window and verify sign-in, owner-scoped reads, recent expense totals and archives. Record measured recovery time and data loss.

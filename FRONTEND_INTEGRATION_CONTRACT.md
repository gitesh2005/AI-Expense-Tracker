# Frontend integration contract

This contract describes the Final Phase 3 candidate. The backend base URL is `https://ai-expense-tracker-ow9p.onrender.com`. The frontend production origin is `https://ai-expense-tracker-frontend.netlify.app`. The candidate passed authenticated verification through the isolated hosted staging pair. The production rollout and remaining release blockers are tracked separately. [Hosted verification record](FINAL_HARDENING_PROGRESS.md#hosted-verification-and-git-handoff)

## API

| Method and path | Request | Success |
| --- | --- | --- |
| `GET /api/health` | Public | 200, `{"status":"UP"}`. This is a liveness response. |
| `POST /api/auth/register` | Public JSON `{email,password}`. Valid email, at most 254 characters. Password minimum is eight Java string characters and the BCrypt input limit is 72 UTF-8 bytes. | Empty 202 for new and existing addresses. Invalid input returns 400. Sign in separately. |
| `POST /api/auth/login` | Public JSON `{email,password}`. Both fields required. Email limited to 254 characters and password to 72 UTF-8 bytes. | 200, `{token,user:{id,email}}`. Invalid credentials and unsupported password encoding return the same 401. |
| `POST /api/auth/logout` | Protected bearer, empty body. | 204. Revokes the owning bearer session. |
| `POST /api/auth/browser/login` | Same-origin proxy, exact approved `Origin`, `X-Expense-Session: 1` and the login JSON. | 200, same login response and a path-scoped secure refresh cookie. |
| `POST /api/auth/browser/{id}/refresh` | Same-origin proxy, same origin and marker, scoped cookie, and JSON `{attempt}` with a random 32-character lowercase hexadecimal value. | 200, updated login response and rotated cookie. |
| `POST /api/auth/browser/{id}/logout` | Same-origin proxy, same origin and marker, scoped cookie. | 204 and expires the scoped cookie. |
| `GET /api/expenses` | Bearer, optional `page` and `size` | 200, array of expense objects, default page 0 and size 1,000. |
| `POST /api/expenses` | Bearer, JSON `{description,amount,expenseDate?}`. Description 1–200 characters, amount a plain positive JSON decimal with at most 10 integer and two fractional digits, optional strict `YYYY-MM-DD` date defaults to server today. | 200, saved expense. Category is selected server-side. An optional `Idempotency-Key` enables a safe manual-create retry. |
| `PUT /api/expenses/{id}/category` | Bearer, JSON `{category}` | 200, updated expense. The server updates only the category on a record matching both ID and signed-in owner, and returns 404 on a miss. |
| `DELETE /api/expenses/{id}` | Bearer, no body | 200, empty body. Controller does not report an owner-scoped miss. |
| `DELETE /api/expenses` | Bearer, no body | 200, empty body. When expenses exist, the owner-scoped summary and deletion commit in one MongoDB transaction. |
| `GET /api/expenses/archives` | Bearer, optional `page` and `size` | 200, array with `id`, `monthLabel`, `totalAmount`, `categoryBreakdown` (JSON serialized as a string), and `archivedDate`. The candidate omits the unused persistence field `ownerId`. |
| `DELETE /api/expenses/archives/{id}` | Bearer, no body | 200, empty body. Controller does not report an owner-scoped miss. |
| `GET /api/expenses/insights` | Bearer | 200, `{suggestion}`, text only. |
| `POST /api/expenses/from-screenshot` | Bearer, exactly one multipart file under `image` | 200, saved expense. This operation already persists a record. |
| `GET /api/expenses/export` | Bearer | 200, XLSX attachment named `expenses.xlsx`. |

An expense contains `id`, `description`, `amount` (JSON number), `category`, and `expenseDate` (ISO date). Current categories are Food, Travel, Shopping, Bills, Entertainment, Health and Other. Page numbers are nonnegative and size ranges from 1 to 1,000. The starting offset `page × size` cannot exceed 100,000. IDs accept normal MongoDB ObjectIds and safe legacy strings matching the frontend's 1–128 character ASCII alphanumeric, underscore and hyphen rule. Invalid IDs and pagination bounds return 400. Existing default lists and array shapes are preserved.

Single expense and archive deletions remain idempotent. They return the same empty 200 for absent records and records owned by another account. Lists, insights, exports, and archive-and-clear always use the owner from the verified bearer session. Owner or resource IDs supplied in create bodies do not control ownership or server-issued IDs. The frontend filters and searches the account records it has already loaded. This candidate has no standalone search, admin or profile API.

Manual-create callers can send one opaque `Idempotency-Key` of 1–128 letters, digits, hyphens or underscores. Within an account, the same key and equivalent validated payload return the stored expense while that expense exists. A different payload under the same key returns 409. The Final Phase 4 frontend checkpoint sends this header and reuses it on explicit retry of the current normalized draft. Receipts still use the existing single-save route without persisted keys. Positive amounts remain required for new records, with no new currency or refund field.

## Authentication, CORS and errors

The neutral registration response closes the direct duplicate-email response. Existing passwords and account data are preserved. A complete ownership-verification flow would require a separate email activation design. Release the matching frontend and backend together so the registration and proxy contracts agree. The frontend's legacy 201 support is for local clients and historical fixtures.

Send `Authorization: Bearer <token>` only to the backend origin. New bound JWTs carry `sid` with the required `iss`, `aud`, `sub`, `iat` and numeric `exp`. Their lifetime is capped at 15 minutes and honors shorter `JWT_EXPIRATION_SECONDS` values. Previously issued candidate JWTs without `sid` retain only their remaining signed lifetime. The backend validates the signature, expiration, current account, and bound session on protected requests.

The browser cookie is Secure, HttpOnly and SameSite=Strict, with no Domain and path `/api/auth/browser/{id}`. Use the first-party Netlify rewrite for these routes. Verify that it preserves `Origin`, the browser marker, the cookie, `Set-Cookie`, and no-store. Browser authentication must stay uncacheable. Refresh rotates atomically, permits a retry using the same random attempt ID within 30 seconds, and revokes the session if an older valid credential is replayed outside that allowance. Server limits are 30 minutes of inactivity and seven days absolute. Logout revokes that session without signing out other independent sessions.

Protected-route 401 responses retain the JSON envelope and add `WWW-Authenticate: Bearer`. The browser drops the active session on definitive invalidation, preserves it through temporary connectivity or rate-limit errors while renewal remains possible, and never automatically replays expense mutations. A rollback should assume a fresh sign-in and rehearse the coordinated move before release.

The Render default CORS origin is the production Netlify origin. Local backend runs also default to allowing `http://localhost:5173`. Set `CORS_ALLOWED_ORIGINS` to a comma-separated list of exact origins for a deployment override. The allowed methods under `/api/**` are GET, HEAD, POST, PUT, DELETE and OPTIONS. Allowed request headers are `Accept`, `Authorization`, `Content-Type`, and `Idempotency-Key`. Approved origins can read `Retry-After`, `Content-Disposition` and the server-generated `X-Request-ID`. Browser requests use no credentialed CORS. Approve and verify each preview origin separately.

Protected expense routes use explicit bearer headers and no cookies. Successful authenticated responses and API errors carry no-store caching. Render terminates public TLS. `TRUSTED_INGRESS_CIDRS` defaults empty. Populate it only after confirming the immediate peer ranges and their sanitization of the configured client address header. `SHARED_AUTH_BUDGETS` defaults to false and can share authentication quotas through MongoDB after staging verification. Resource-intensive expense actions still use instance-local budgets.

The application error envelope uses `timestamp`, `status`, `error`, `message`, `path`, and `fieldErrors`. Application-produced 400 means invalid input, 401 invalid credentials or missing/invalid session, 403 forbidden, 404 unavailable resource, 409 conflict, 413 oversized request body, and 415 unsupported HTTP request media type. JSON requests have a 16 KiB cap. An unsupported declared image MIME within otherwise valid multipart can return 400. Application rate limits return 429 with a numeric `Retry-After` in seconds. Use it to guide the next user-initiated attempt. Preserve the existing policy against automatic retries for unkeyed or otherwise non-idempotent writes and keep the bearer session on 429. Hosting or upstream errors may have a different body format.

`path` carries a known route template such as `/api/expenses/{id}/category`, or `/api` before route matching. Keep it out of client navigation. The optional response header `X-Request-ID` can be included in a support report. The server supplies its own ID and does not need a client header. A 503 can also mean temporary database unavailability. Handle it as a temporary server error and preserve the session and current form data.

## Receipt and release compatibility

The backend validates still PNG, JPEG, and WebP. The declared MIME and encoded image must agree. Empty, malformed, animated, and unsupported images receive a safe 400. The file and entire multipart request have separate 5 MiB limits. The frontend's 4 KiB allowance for multipart overhead still applies. Both applications enforce 8,192 pixels per side and 24 million input pixels. A size violation can return 413. A transport may close early while discarding an oversized body, so the existing client network error handling remains useful. When local receipt processing is busy, the API may return 429 with `Retry-After`.

The server sends a freshly encoded JPEG to Groq and may subsample images above 6 million pixels. EXIF-driven orientation is discarded along with other source metadata, so upload receipts with upright pixels. Receipt extraction accepts a bounded description and positive decimal amount. Owner and date are server-selected, and receipt categories are assigned locally. Provider unavailability returns a safe 503, and invalid extraction returns 400. Manual category and savings advice fall back safely when Groq is unavailable.

The existing authenticated receipt upload still saves one expense and returns the documented expense shape. Preview before persistence requires a separately approved frontend and backend transition. Keep the UI clear that the current preview opens after the save.

Before a production merge, verify the approved frontend against a backend candidate using synthetic accounts and isolated persistence. Cover registration, login and expiration, two-account isolation, date and decimal handling, archive and export, receipt and insight workflows, CORS including error responses, and browser visibility of rate-limit headers. Record the candidate revision and results. Coordinate any incompatible API change before either repository adopts it.

The frontend's supported local integration mode uses its development proxy with `VITE_API_BASE_URL=/api` and an explicitly assigned isolated backend target. Changing `VITE_API_BASE_URL` alone in a production preview does not authorize a different API origin. A separate hosted production-build rehearsal requires an approved staging-origin strategy. The backend names the exported file `expenses.xlsx`, and the frontend gives the browser download a date-stamped filename.

Phase 16 exercised both candidates in Chromium with the built backend image and a disposable MongoDB replica set. Registration, current and historical login, account switching, backend-issued token expiry, exact decimal values, category edits, XLSX downloads and transactional archives worked. Direct browser requests confirmed allowed and denied origins, correlation and no-store locally. With Groq disabled, the frontend displayed safe insights and receipt errors, and the receipt request made no expense write. Hosted browser integration and live Groq success remain required before merge. [Verification evidence](SECURITY_TEST_REPORT.md#phase-16--deployment-compatibility-and-final-verification)

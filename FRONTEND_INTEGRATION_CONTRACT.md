# Frontend integration contract

This contract describes the backend candidate through Phase 16. The reviewed frontend security revision is `8fa610812993672530e07abc760ee86798c6f51c`. The backend base URL is `https://ai-expense-tracker-ow9p.onrender.com`. The frontend production origin is `https://ai-expense-tracker-frontend.netlify.app`. Authenticated hosted integration remains a release gate.

## API

| Method and path | Request | Success |
| --- | --- | --- |
| `GET /api/health` | Public | 200, `{"status":"UP"}`. This is a liveness response. |
| `POST /api/auth/register` | Public JSON `{email,password}`. Valid email, at most 254 characters. Password minimum is eight Java string characters and the BCrypt input limit is 72 UTF-8 bytes. | 201, `{token,user:{id,email}}`. Invalid input returns 400 and duplicate email returns 409. |
| `POST /api/auth/login` | Public JSON `{email,password}`. Both fields required. Email limited to 254 characters and password to 72 UTF-8 bytes. | 200, same auth response as registration. Invalid credentials and unsupported password encoding return the same 401. |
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

Manual-create callers can send one opaque `Idempotency-Key` of 1–128 letters, digits, hyphens or underscores. Within an account, the same key and equivalent validated payload return the stored expense while that expense exists. A different payload under the same key returns 409. The existing frontend does not send this header, so its request and success formats are unchanged. Receipts still use the existing single-save route without persisted keys. Positive amounts remain required for new records, with no new currency or refund field.

## Authentication, CORS and errors

Phase 2 retains the login and registration payloads, success shapes, legacy BCrypt verification, and duplicate-registration response. The existing frontend handles the 400, 401 and 409 statuses. The 72-byte rule can reject multibyte passwords before the frontend's character limit. No frontend change is required to handle this response. Render and browser verification remain pending for the candidate.

Send `Authorization: Bearer <token>` only to the backend origin. The default expiration is 3,600 seconds with a configured range of 1–86,400 seconds. Phase 3 requires `iss`, `aud`, `sub`, `iat` and `exp`. The API still returns `user.email` in login and registration responses, and the frontend already reads it there. The JWT keeps `exp` as a numeric claim for the frontend session timer.

On candidate rollout, pre-Phase-3 tokens receive a protected-route 401 because they lack the required claims. The existing frontend clears the session and prompts for sign-in. A rollback to the old parser also requires a fresh sign-in for newly issued tokens. Treat the cutover as a planned session reset and avoid serving the old and new versions in parallel for an extended period.

The backend checks signature, token lifetime, application audience and issuer, and current account existence. Protected-route 401 responses retain the JSON envelope and add `WWW-Authenticate: Bearer`. The public API allowlist contains the login and registration POSTs and health GET/HEAD. There is no refresh, cookie, server-side logout or per-token revocation API. A copied valid token can be replayed until its expiry, account removal or signing-key rotation.

The Render default CORS origin is the production Netlify origin. Local backend runs also default to allowing `http://localhost:5173`. Set `CORS_ALLOWED_ORIGINS` to a comma-separated list of exact origins for a deployment override. The allowed methods under `/api/**` are GET, HEAD, POST, PUT, DELETE and OPTIONS. Allowed request headers are `Accept`, `Authorization`, `Content-Type`, and `Idempotency-Key`. Approved origins can read `Retry-After`, `Content-Disposition` and the server-generated `X-Request-ID`. Browser requests use no credentialed CORS. Approve and verify each preview origin separately.

The API uses explicit bearer headers with no authenticated cookies or sessions. The frontend should keep credential mode disabled and use the HTTPS API URL directly. Successful authenticated responses and API errors carry no-store caching. Render handles public HTTP redirects and TLS before forwarding internally. App policy does not infer the public scheme or client address from caller-supplied headers.

The application error envelope uses `timestamp`, `status`, `error`, `message`, `path`, and `fieldErrors`. Application-produced 400 means invalid input, 401 invalid credentials or missing/invalid session, 403 forbidden, 404 unavailable resource, 409 conflict, 413 oversized request body, and 415 unsupported HTTP request media type. JSON requests have a 16 KiB cap. An unsupported declared image MIME within otherwise valid multipart can return 400. Application rate limits return 429 with a numeric `Retry-After` in seconds. Use it to guide the next user-initiated attempt. Preserve the existing policy against automatic retries for unkeyed or otherwise non-idempotent writes and keep the bearer session on 429. Hosting or upstream errors may have a different body format.

`path` carries a known route template such as `/api/expenses/{id}/category`, or `/api` before route matching. Keep it out of client navigation. The optional response header `X-Request-ID` can be included in a support report. The server supplies its own ID and does not need a client header. A 503 can also mean temporary database unavailability. Handle it as a temporary server error and preserve the session and current form data.

## Receipt and release compatibility

The backend validates still PNG, JPEG, and WebP. The declared MIME and encoded image must agree. Empty, malformed, animated, and unsupported images receive a safe 400. The file and entire multipart request have separate 5 MiB limits. The frontend's 4 KiB allowance for multipart overhead still applies. Both applications enforce 8,192 pixels per side and 24 million input pixels. A size violation can return 413. A transport may close early while discarding an oversized body, so the existing client network error handling remains useful. When local receipt processing is busy, the API may return 429 with `Retry-After`.

The server sends a freshly encoded JPEG to Groq and may subsample images above 6 million pixels. EXIF-driven orientation is discarded along with other source metadata, so upload receipts with upright pixels. Receipt extraction accepts a bounded description and positive decimal amount. Owner and date are server-selected, and receipt categories are assigned locally. Provider unavailability returns a safe 503, and invalid extraction returns 400. Manual category and savings advice fall back safely when Groq is unavailable.

The existing authenticated receipt upload still saves one expense and returns the documented expense shape. Preview before persistence requires a separately approved frontend and backend transition. Keep the UI clear that the current preview opens after the save.

Before a production merge, verify the approved frontend against a backend candidate using synthetic accounts and isolated persistence. Cover registration, login and expiration, two-account isolation, date and decimal handling, archive and export, receipt and insight workflows, CORS including error responses, and browser visibility of rate-limit headers. Record the candidate revision and results. Coordinate any incompatible API change before either repository adopts it.

The frontend's supported local integration mode uses its development proxy with `VITE_API_BASE_URL=/api` and an explicitly assigned isolated backend target. Changing `VITE_API_BASE_URL` alone in a production preview does not authorize a different API origin. A separate hosted production-build rehearsal requires an approved staging-origin strategy. The backend names the exported file `expenses.xlsx`, and the frontend gives the browser download a date-stamped filename.

Phase 16 exercised both candidates in Chromium with the built backend image and a disposable MongoDB replica set. Registration, current and historical login, account switching, backend-issued token expiry, exact decimal values, category edits, XLSX downloads and transactional archives worked. Direct browser requests confirmed allowed and denied origins, correlation and no-store locally. With Groq disabled, the frontend displayed safe insights and receipt errors, and the receipt request made no expense write. Hosted browser integration and live Groq success remain required before merge. [Verification evidence](SECURITY_TEST_REPORT.md#phase-16--deployment-compatibility-and-final-verification)

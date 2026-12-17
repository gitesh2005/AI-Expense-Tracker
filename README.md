# AI Expense Tracker — Backend

Spring Boot REST API for the AI Expense Tracker. Authenticated users can add
expenses manually or from a supported payment screenshot, review category and
monthly summaries, request AI savings suggestions, and export their data to
Excel.

## Live services

- **Frontend:** [ai-expense-tracker-frontend.netlify.app](https://ai-expense-tracker-frontend.netlify.app)
- **Backend API:** [ai-expense-tracker-ow9p.onrender.com](https://ai-expense-tracker-ow9p.onrender.com)

The hosted backend runs on Render's free tier, so the first request after
inactivity can take 30–60 seconds while it wakes up.

## Local setup

### Backend

1. Start MongoDB locally or create a MongoDB Atlas cluster.
2. The default MongoDB URI is `mongodb://localhost:27017/expense_tracker`.
   Set `SPRING_MONGODB_URI` in your environment to use a different database.
   The existing `SPRING_DATA_MONGODB_URI` variable also works. If both are
   set, `SPRING_MONGODB_URI` takes precedence.
3. Set `JWT_SECRET` to a unique cryptographically random value (at least 32 UTF-8
   bytes). The service validates signing configuration at startup. The optional
   `JWT_EXPIRATION_SECONDS` defaults to 3600 and accepts 1 through 86400 seconds.
   To enable Groq, set its private `GROQ_API_KEY` and set `GROQ_API_URL` to
   `https://api.groq.com/openai/v1/chat/completions`. Choose optional model
   overrides with `GROQ_MODEL` and `GROQ_SCREENSHOT_MODEL`. See
   [the backend environment template](.env.example) for variable names.
   Spring Boot reads the process environment. Leave optional variables unset
   when using their defaults. Keep real values in your local secret store or
   Render's runtime environment.
4. Leave `CORS_ALLOWED_ORIGINS` unset for the default frontend origins, or set
   a comma-separated list of exact trusted origins. Render defaults to the
   deployed Netlify frontend, and local runs also allow Vite on localhost.
5. Run the API:

   ```bash
   ./mvnw spring-boot:run
   ```

The API listens on `http://localhost:8080` by default. `GET /api/health` is a
public health check; all expense endpoints require a JWT returned by
`POST /api/auth/register` or `POST /api/auth/login`.
Use a MongoDB replica set for archive-and-clear, including when testing that
operation locally. Other workflows can still use a local standalone MongoDB.

### Render and MongoDB Atlas

1. In Atlas, open your cluster's **Connect → Drivers** screen and copy the
   connection string. Use an Atlas database user with `readWrite` access to
   the app database. Percent-encode reserved characters in the username and
   password. Put your existing database name in the path before `?` and keep
   the Atlas query options. For a new database, use `expense_tracker`.
   Remote connections require TLS, hostname verification, and database credentials.
2. Add the Render service's outbound IP ranges to the Atlas project's IP
   access list. See the [Render guide for MongoDB Atlas](https://render.com/docs/connect-to-mongodb-atlas).
3. In the Render backend service's **Environment** settings, set
   `SPRING_MONGODB_URI` to the full connection string and set `JWT_SECRET`.
   Save the environment and deploy the updated backend. The URI belongs in
   Render's environment settings.
4. Check the deploy logs for a successful MongoDB connection and application
   startup, then sign in through the frontend and load your expenses.
   A connection attempt to `localhost:27017` on Render means the service is
   using the local fallback. A MongoDB authentication error points to the
   database user or credentials. If Atlas server selection times out, check
   the outbound IP ranges and cluster status.

See [deployment security](DEPLOYMENT_SECURITY.md) for production access-list checks,
index rollout, and Atlas Free backup and recovery.

### Frontend

The frontend lives in the sibling `expense-tracker-frontend` directory. From
that directory:

```bash
npm ci
copy .env.example .env.local       # PowerShell: Copy-Item .env.example .env.local
npm run dev
```

The default `VITE_API_BASE_URL=/api` uses the Vite development proxy to forward
API calls to `http://localhost:8080`. Set `VITE_DEV_API_PROXY_TARGET` when the
backend runs on another local port. For a separately hosted frontend, set
`VITE_API_BASE_URL` to the deployed API's `/api` URL at build time.

## Features

- JWT authentication with account-scoped expenses and monthly archives
- AI auto-categorization and savings suggestions through Groq
- Voice input through the browser Speech Recognition API
- PNG, JPEG, or WebP payment screenshot upload (5 MB maximum)
- Manual category override, charts, monthly history, and Excel export

## Checks

Use PowerShell with Java 21 and a local Docker engine to run the full backend security suite.

```powershell
pwsh -File ./scripts/test-security.ps1
```

The runner starts a digest-pinned disposable MongoDB replica set on a loopback port, enables transaction fault checks only on that fixture, and removes the container afterward. It verifies fresh test reports and fails if a test is skipped. It does not require Atlas, Render, or Groq credentials. See the [backend test report](SECURITY_TEST_REPORT.md) for coverage and limitations.

For a quick run without the MongoDB fixture:

```bash
./mvnw test
```

Maven skips the replica-set suite when the fixture port is unset. Use the full runner for release verification. Frontend tests belong to the separate frontend repository.

The [backend security workflow](.github/workflows/backend-security.yml) runs on pushes and pull requests targeting `main` or `security/backend-hardening`. It verifies the full test suite, scans Git history and resolved Maven dependencies, and builds and scans the local runtime image on the runner. See the [CI release checks](DEPLOYMENT_SECURITY.md#backend-cicd--phase-15) before relying on the hosted check for a merge.

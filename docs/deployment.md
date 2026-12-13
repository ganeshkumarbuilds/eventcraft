# Deploy EventCraft on Render and Vercel

The [production verification record](production-verification.md) distinguishes live checks from local testing. This guide covers setup and redeployment. Use the GitHub repository `ganeshkumarbuilds/eventcraft`, branch `main`, for both services. Replace angle-bracket placeholders privately. Never use an example hostname or credential as a production value.

## 1. Verify the revision locally

With Docker running, execute these commands from the repository root in PowerShell. Stop on any failure.

```powershell
cd backend
.\mvnw.cmd -B -ntp clean verify
cd ..\frontend
npm.cmd ci
npm.cmd test
npm.cmd run build
cd ..
docker build -t eventcraft-backend:phase10 ./backend
```

Regression tests use disposable PostgreSQL containers. The multi-stage image builds the Spring Boot JAR with Maven on Java 21. Test execution is separate from image assembly. Only the packaged application enters the non-root Java 21 runtime. The backend context excludes test sources, local build output, launchers and environment files. Keep the repository root and private review material outside both hosting build roots.

## 2. Plan the origins and production database

Obtain approval before creating resources, connecting to Neon or starting production. A first deployment can start immediately when a service is created. Confirm costs and disable automatic deploys while coordinating the first rollout.

1. Choose the stable production frontend domain in Vercel or reserve a custom domain. Record its origin as `https://<frontend-host>`. Use the production domain even if previews have different URLs. Do not use a guessed Render hostname. If the domains are assigned during setup, keep the frontend unavailable to customers until both URLs have been configured and the final frontend build has been deployed.
2. In Neon's **Connect** dialog, verify the intended project, branch, database and role. Turn off connection pooling and select JDBC. Use the [direct host](https://neon.com/docs/connect/connect-from-any-app) without the `-pooler` suffix. Preserve TLS and the [pgJDBC channel binding parameter](https://jdbc.postgresql.org/documentation/use/).
3. Put only the host, database and connection options in the JDBC URL. For example, use `jdbc:postgresql://<direct-host>.neon.tech:5432/<database>?sslmode=verify-full&channelBinding=require`. Replace the entire hostname with the assigned direct host. Do not duplicate its suffix. Preserve the approved TLS mode. The guard accepts `require`, `verify-ca` or `verify-full`. Supply username and password separately.
4. Use a role scoped to this database with permissions for the approved Flyway migrations. Check the backup or recovery plan before first startup. Flyway applies pending migrations including V1 on an empty database, then Hibernate validates the schema. Do not run the migration manually, reset tables, alter V1 or enable Flyway clean. Hikari permits four connections per instance, minimum idle zero, idle timeout 60 seconds and acquisition timeout 30 seconds. Budget for overlapping instances during rollout.

## 3. Configure the Render backend

Create a Docker **Web Service** from the repository only when ready for production startup. [Render resolves Docker paths relative to the service root](https://render.com/docs/monorepo-support).

| Dashboard field | Value |
| --- | --- |
| Branch | `main` |
| Root Directory | `backend` |
| Runtime | Docker |
| Dockerfile Path | `./Dockerfile` |
| Docker Build Context Directory | `.` |
| Docker Command | Leave blank to use the image entrypoint |
| Health Check Path | Leave blank for the default TCP check |

The process binds to `0.0.0.0` on [Render's supplied PORT](https://render.com/docs/web-services), with 8080 as the fallback when unset. Do not hardcode the provider port. The [TCP check](https://render.com/docs/health-checks) confirms socket availability only. The API has no anonymous GET health endpoint. An unauthenticated GET to `/api/events` returns 401. Never use it as an HTTP health check.

### Render environment

Enter values in the service environment before the first deploy. Keep secrets in the hosting environment or a secret manager. [Render makes environment values available as Docker build arguments](https://render.com/docs/docker). Never declare credential build arguments, echo secrets or put them in image layers. Do not upload either local environment file.

| Variable | Production value |
| --- | --- |
| `SPRING_PROFILES_ACTIVE` | `prod` only. The default without an explicit selection is development. |
| `SPRING_DATASOURCE_URL` | Direct JDBC URL from step 2 |
| `SPRING_DATASOURCE_USERNAME` | Neon database role |
| `SPRING_DATASOURCE_PASSWORD` | Private Neon role password |
| `EVENTCRAFT_SECURITY_JWT_SIGNING_KEY` | New Base64 key, independent of development and test |
| `EVENTCRAFT_SECURITY_JWT_ISSUER` | Stable issuer, for example `https://<backend-host>` or a stable application URI |
| `EVENTCRAFT_SECURITY_JWT_AUDIENCE` | `eventcraft-api` |
| `EVENTCRAFT_SECURITY_JWT_ACCESS_TOKEN_TTL_SECONDS` | `3600` |
| `EVENTCRAFT_SECURITY_CORS_ALLOWED_ORIGINS` | `https://<frontend-host>` with no trailing slash, path, wildcard or preview pattern |
| `EVENTCRAFT_ADMIN_BOOTSTRAP_ENABLED` | `false` |

Generate 32 cryptographically random bytes and encode as standard Base64 in a trusted secret manager. Alternatively, on a private Windows machine with clipboard history and syncing off, run the following in PowerShell. Paste directly into the Render secret field, save privately and clear the clipboard. Do not send the key to chat or reuse a local key.

```powershell
$keyBytes = New-Object byte[] 32
$generator = [Security.Cryptography.RandomNumberGenerator]::Create()
try {
    $generator.GetBytes($keyBytes)
    Set-Clipboard -Value ([Convert]::ToBase64String($keyBytes))
} finally {
    $generator.Dispose()
    [Array]::Clear($keyBytes, 0, $keyBytes.Length)
}
# After pasting the value into the secret field, run separately
# Set-Clipboard -Value ([string]::Empty)
```

After approval, deploy and check startup for the intended profile, successful Flyway execution and JPA initialization. Record the assigned HTTPS service origin. Avoid copying raw provider logs, database addresses or tokens into reports.

## 4. Configure the Vercel frontend

Import the same GitHub repository as a separate Vercel project. Use the following [build settings](https://vercel.com/docs/builds) and [Node version](https://vercel.com/docs/functions/runtimes/node-js/node-js-versions).

| Dashboard field | Value |
| --- | --- |
| Production branch | `main` |
| Root Directory | `frontend` |
| Framework Preset | Vite |
| Node.js | `24.x` |
| Install Command | `npm ci` |
| Build Command | `npm run build` |
| Output Directory | `dist` |
| Production environment variable | `VITE_API_BASE_URL=https://<backend-host>/api` |

Use the actual Render HTTPS origin followed by exactly one `/api`. The Vite development proxy is absent from production. Vite embeds the value at build time, so redeploy the frontend after changing it. Never set database variables, JWT keys or bootstrap secrets in Vercel. Avoid connecting preview builds to the production API.

The [Vite SPA rewrite](https://vercel.com/docs/frameworks/frontend/vite) in `frontend/vercel.json` sends client routes to `/index.html`. Vercel [checks existing files first](https://vercel.com/docs/project-configuration/vercel-json), preserving built assets. Leave clean URLs unset. If the production domain changes, update the exact CORS origin in Render and restart the service. The CORS origin is the browser's frontend origin, not the API base URL.

## 5. Provision the first administrator

1. Start with bootstrap disabled. After basic connectivity checks, choose a new dedicated email and a strong unique password of at least 12 Unicode code points and at most 72 UTF-8 bytes. Store the credentials in a password manager.
2. For one approved Render deployment only, set `EVENTCRAFT_ADMIN_BOOTSTRAP_NAME`, `EVENTCRAFT_ADMIN_BOOTSTRAP_EMAIL`, `EVENTCRAFT_ADMIN_BOOTSTRAP_PASSWORD` and enable `EVENTCRAFT_ADMIN_BOOTSTRAP_ENABLED=true`. Existing users are never elevated.
3. Sign in privately to verify administrator access. Immediately set the flag to `false`, remove all three temporary fields and redeploy. Do the cleanup even if verification fails. Confirm a fresh sign-in still works. Do not add demo credentials to the frontend or README.

## 6. Live checks after approval

Use dedicated review accounts and events. A referenced event remains in booking history, so plan the test data before continuing.

1. Check HTTPS on both domains. Directly open and refresh `/login`, `/register`, `/events`, `/bookings` and `/admin`. Verify protected redirects, successful script and style loads, and no raw tokens in URLs.
2. Register and log in as a customer. Verify upcoming events and search. Confirm the dashboard is unavailable and the API rejects unauthorized mutations. Use an isolated session for the administrator.
3. Create a future event with five seats. Verify discovery and filters. Book two tickets as the customer and confirm three seats remain. Change the event price and verify the original booking total in My bookings.
4. Confirm another account cannot cancel that booking. Cancel as the owner, confirm five seats and a retained cancelled record. Verify duplicate cancellation cannot restore more seats.
5. Add seats and edit metadata. Verify the referenced event cannot be deleted and delete only a separate unreferenced review event. Record actual outcomes without credentials or personal data.

## Troubleshooting

- **Cold service or database**. The client allows 75 seconds for reads and authentication, and 30 seconds for other writes. Check Render startup and Neon compute readiness. Retry a read first. Check history or inventory before repeating any write whose result was uncertain.
- **Database startup fails**. Check the active profile, direct host, database, role, network access, TLS mode and exact `channelBinding=require` spelling. Inspect connection budgets and migration permissions. Never disable TLS or switch production to the development database to resolve an error.
- **Flyway or schema validation fails**. Pause rollout. Compare the migration history with the repository and investigate the first error. Preserve the database and applied migrations. A code rollback does not undo migrations.
- **CORS or authentication fails**. Compare the browser's Origin with Render's exact allowed origin. Check the issuer, audience, clock, token expiry and consistent signing key. Sign in again after key rotation.
- **API requests return HTML or 404**. Verify the production Vite variable includes `/api`, rebuild and inspect the requested host. For page refresh failures verify the Vercel project root and rewrite. For a failed TCP probe verify port binding and that the container entrypoint was not overridden.

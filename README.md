# PayLedger

PayLedger is a simulated INR wallet built with Java 25 (the latest LTS), Spring Boot, PostgreSQL and React. Create a wallet with ₹1,000, transfer funds to another handle, and inspect the resulting receipt and activity. The demo store accepts payments immediately.

![PayLedger wallet console](docs/wallet-console.png)

## Run on Windows

Install Docker Desktop with Linux containers and start it. Extract this repository, open the **PayLedger** folder in VS Code, and run in its PowerShell terminal:

```powershell
powershell -ExecutionPolicy Bypass -File .\setup.ps1
docker compose logs -f api
```

After “Started PayLedger”, press Ctrl+C to exit the logs. Open [the wallet](http://localhost:5173) or [Swagger UI](http://localhost:8080/swagger-ui/index.html). The setup script generates local secrets on first use. Docker downloads the Java, Node and PostgreSQL dependencies on the first build. Use `docker compose stop` to pause and `docker compose start` to resume with the same data.

**60-second walkthrough.** Register a lowercase handle and send ₹12.34 to `demo-store`. The available balance becomes ₹987.66. The dashboard shows the outgoing payment, opening credit, and a receipt ID. To see the recipient side, create another personal wallet in a second browser tab and send to that handle. Refresh the receiving wallet. Refreshing the browser signs you out because the access token lives in memory.

## Repository

| Path | Responsibility |
| --- | --- |
| backend/src/main/java/dev/payledger/auth | Registration, BCrypt, JWT issuance and verification, authentication budget |
| backend/src/main/java/dev/payledger/ledger | Current wallet snapshot and transfer HTTP contract |
| backend/src/main/resources/db/migration | Flyway migrations, journal, postings and balance updates |
| backend/src/test | Real HTTP and PostgreSQL integration tests |
| frontend/src | Responsive React + TypeScript console, Tailwind and component styling |
| bench | Reproducible k6 contention benchmark |
| .github/workflows | Pull-request and push verification |
| render.yaml | Free-plan API deployment configuration |

## How a payment commits

1. Spring Security verifies the HMAC-signed, one-hour JWT and issuer. The authenticated subject supplies the sending wallet ID. The client supplies the recipient, a positive integer amount in paise, and a UUID idempotency key.
2. PostgreSQL locks both wallet rows by ascending UUID. Requests moving money in opposite directions acquire locks in the same order. The transfer executes at PostgreSQL's default read-committed isolation level.
3. A previous successful request with the same sender and key returns its original receipt. Changing the amount or destination returns HTTP 409. An insufficient-funds request returns 422 and can be retried later.
4. The database updates both balances and appends one immutable transfer record within one transaction. A journal insert failure rolls back both balance changes. The unique sender/key constraint gives an additional database-level safeguard.
5. The `ledger_entry` view expands each transfer into two signed entries. One decreases the sending wallet by exactly the amount added to the receiving wallet. Opening credits use the same posting path with a designated treasury account. Customer wallets have a database-level nonnegative balance constraint.

The transfer table is the journal. Wallet balances are materialized for fast reads. Snapshot reads use repeatable-read isolation so balance and recent activity agree. The reconciliation query should return zero rows:

```sql
SELECT w.handle, w.balance, COALESCE(SUM(e.delta), 0) AS journal_balance
FROM wallet w LEFT JOIN ledger_entry e ON e.wallet_id = w.id
GROUP BY w.id
HAVING w.balance <> COALESCE(SUM(e.delta), 0);
```

## API

| Method | Path | Contract |
| --- | --- | --- |
| POST | /api/auth/register | JSON handle and password. Returns 201, token and handle |
| POST | /api/auth/login | Same credentials. Returns token and handle |
| GET | /api/wallet | Bearer token. Returns balance in paise and up to 50 newest receipts |
| POST | /api/transfers | Bearer token and Idempotency-Key. Returns 200 with the durable receipt |
| GET | /health | Public liveness check |
| GET | /v3/api-docs | Generated OpenAPI document |

Use Swagger's **Authorize** button after registration. A transfer body for ₹12.34 is `{"recipient":"demo-store","amount":1234}`. Generate a key in PowerShell with `[guid]::NewGuid()`. Replay the body with the same key to receive the same transfer ID. Use a fresh key for a new payment. For a future SeatLock checkout, persist the key before the first call and reuse it after timeouts.

Passwords require 10–64 characters and at most 72 UTF-8 bytes. The API applies a shared 60-attempt authentication burst limit per process, replenishing one token per second. CORS allows the configured frontend origin. No cookie session or payment credentials are used. This is a single-currency portfolio sandbox. Distributed abuse controls, refunds, and real payment processing are outside this release.

## Verify

Run integration tests with their own Compose project and database:

```powershell
docker compose -p payledger-test --profile tools run --rm tests
docker compose -p payledger-test down
```

With the main app running and its API ready, benchmark it locally:

```powershell
docker compose --profile tools run --rm benchmark
```

The test suite covers authentication, rejected requests, insert failure rollback, duplicate request races, overdraft contention, and reverse-direction transfers. The k6 scenario creates a fresh sender, submits 200 distinct one-paisa payments with 20 virtual users, and verifies the final balance. Its thresholds require all checks to pass, zero failed HTTP requests, and transfer p95 below one second. Run against a local instance for reproducibility. See [measured results](docs/verification.md).

## Publish the public demo

1. Push the repository contents to GitHub, with `render.yaml` and `.github` at its root. The local `.env` is ignored. CI runs Maven verification against PostgreSQL 16 and builds the frontend from its npm lockfile.
2. Create a **Neon Free** PostgreSQL project. Use its direct host, database, username and password. Flyway creates the schema on API startup.
3. Import the repository in **Vercel Hobby**, choose the `frontend` root and Vite preset. Build command: `npm run build`. Output: `dist`. Keep the assigned production origin for Render.
4. On **Render**, create a Blueprint from the repository. Keep the Free web-service plan. Fill the variables below. Generate a fresh signing secret for this deployment. Use the direct JDBC connection with TLS and the DB credentials in separate fields.
5. Set `VITE_API_URL` in the Vercel project's production environment to the assigned HTTPS Render origin. Redeploy the frontend because Vite embeds this variable at build time.
6. Open the public frontend in a private window. Register, transfer ₹12.34 to demo-store, confirm ₹987.66 remaining, and open the public API's /swagger-ui/index.html. Add the verified frontend and API URLs to your GitHub repository description.

| Render variable | Value |
| --- | --- |
| JDBC_URL | jdbc:postgresql://NEON_DIRECT_HOST/DATABASE?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory |
| DB_USER | Neon database role |
| DB_PASSWORD | Neon role password |
| JWT_SECRET | Base64-encoded cryptographically random 32 bytes |
| FRONTEND_ORIGIN | Exact Vercel HTTPS production origin with no trailing slash |

Generate a fresh signing secret in a private PowerShell terminal:

```powershell
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
$bytes = New-Object byte[] 32
$rng.GetBytes($bytes)
[Convert]::ToBase64String($bytes)
$rng.Dispose()
```

The free API can sleep between visits. Render may ask individual accounts to verify a card. No paid resource is required by the configuration. Redis and Upstash are reserved for SeatLock's expiring reservations. PayLedger keeps money movements and idempotency records durable in PostgreSQL.

Deployment references: [Render Free](https://render.com/docs/free) · [Neon plans](https://neon.com/pricing) · [Vercel Hobby](https://vercel.com/docs/plans/hobby)

# Verification results

Local run, 2 December 2026. Java 21, Spring Boot 3.5.13, PostgreSQL 16.16, k6 1.3.0. Requests passed through the real HTTP API, bearer authentication, JDBC connection pool and PostgreSQL journal.

| Check | Observed outcome |
| --- | --- |
| Maven verify | 6 JUnit integration tests passed, 0 failures or errors |
| Concurrent duplicate request | 32 requests using the same sender, key and body returned the same receipt ID. One ₹5 debit. Changing the amount returned 409. |
| Concurrent overdraft | 32 distinct ₹100 payments raced for ₹1,000. Exactly 10 succeeded and 22 returned 422. Closing sender balance was zero. |
| Opposite directions | 40 alternating payments completed. Each wallet retained its opening balance. |
| Atomic rollback | An intentional journal constraint violation after the two balance updates rolled back both changes. |
| Reconciliation | Each wallet's stored balance agreed with its journal postings. |
| Frontend build | TypeScript check and Vite production build succeeded. |
| Browser walkthrough | Chromium created a wallet at a 390px viewport, sent ₹12.34, displayed ₹987.66 and had no horizontal overflow. Desktop activity showed the recipient at 1440px. |
| OpenAPI | The running API returned its generated specification at /v3/api-docs. |

## Contended transfer benchmark

All 20 virtual users shared one sender and one recipient. Each of the 200 iterations sent one paisa with a distinct key. The test opened a fresh wallet and checked its closing balance.

| Metric | Value |
| --- | --- |
| Completed transfer requests | 200 of 200 |
| Failed HTTP requests including setup and teardown | 0 of 202 |
| Successful checks | 201 of 201 |
| Transfer-only p95 | 79.28 ms |
| Sender closing balance | 99,800 paise |

This is a short local contention test. Hosted network latency, cold starts and sustained production throughput were outside the measurement. The Java application, PostgreSQL, frontend and k6 ran directly. Docker Compose, Windows startup, GitHub Actions and public hosting require verification on their target platforms.

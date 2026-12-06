# Async Message Dispatcher

This Spring Boot app saves outbound messages and sends them in the background through a simulated provider. A slow provider does not make the client wait, and clients can check the result later. File-based H2 keeps messages across restarts without a separate database.

## Run it

Use Java 21 and Maven 3.9.2 or later. Check `mvn -version` to see which JDK Maven is using. The Maven Wrapper is also included. Run `.\mvnw.cmd` in PowerShell or `./mvnw` in a Unix shell in place of `mvn`. The wrapper downloads Maven 3.9.2 on first use if needed.

```powershell
mvn verify
mvn spring-boot:run
```

Use `mvn test` to run the tests by themselves. Tests use in-memory H2. The running app creates its database under `./data`.

## API

| Request | Behavior |
| --- | --- |
| `POST /api/messages` | Saves a message and returns 202 with its ID, status, creation time, and a `Location` header. A replay returns the existing ID and current status. |
| `GET /api/messages/{id}` | Returns the message, attempt count, timestamps, and latest error. Returns 404 for an unknown ID. |
| `GET /api/messages?page=0&size=20&status=DELIVERED` | Lists newest messages first, breaking ties by ID. The status filter is optional. Page size can be 1 to 100. |

Recipient and body must be nonblank and have limits of 128 and 4,000 characters. An optional `Idempotency-Key` header accepts 1 to 128 visible ASCII characters with no spaces. Reusing a key with the same recipient and body returns the saved message. Changing either field gives a 409. Client errors use HTTP problem details. Timestamps are UTC.

```powershell
$base = 'http://localhost:8080/api/messages'
$body = @{ recipient = '+17035550123'; body = 'Your appointment is confirmed.' } | ConvertTo-Json
$message = Invoke-RestMethod -Method Post -Uri $base -ContentType 'application/json' -Body $body
Invoke-RestMethod -Uri "$base/$($message.id)"
Invoke-RestMethod -Uri "${base}?page=0&size=20&status=DELIVERED"
```

Change the recipient and submit again to try each outcome. Check the status URL a few times to see the attempts.

| Recipient | Simulated behavior |
| --- | --- |
| `+17035550123` or any unlisted recipient | Delivers on the first attempt |
| `demo-retry` | Fails once and delivers on the second attempt |
| `demo-exhaust` | Keeps failing until the attempt limit is reached |
| `demo-permanent` | Fails permanently on the first attempt |

## How it works

The API saves the message before acknowledging it so an accepted request leaves a record even if the app stops before delivery. A single scheduled worker checks the database in batches. Polling keeps the setup small and lets the same worker pick up new messages, due retries, and interrupted attempts.

The database locks each candidate row while the worker checks eligibility and commits the claim. The provider call runs outside that transaction. A second transaction records the outcome only if the same attempt still owns the message. Temporary failures save the next eligible time using capped exponential backoff. Permanent failures and attempts that run out of retries are marked failed.

A unique database constraint handles competing requests with the same idempotency key. If an insert loses that race, the service reads the winning row after the failed transaction rolls back and checks its content.

## Configuration

Set these properties under `dispatcher` in `application.yml`. Spring Boot duration values accept units such as `ms` and `s`.

| Property | Default | Purpose |
| --- | --- | --- |
| `worker-enabled` | `true` | Allow scheduled processing |
| `poll-interval` | `500ms` | Delay between polling cycles |
| `batch-size` | `20` | Limit for each due or stale query |
| `max-attempts` | `3` | Total attempts, including the first |
| `initial-retry-delay` | `2s` | Delay before the first retry |
| `backoff-multiplier` | `2` | Factor for successive retries |
| `max-retry-delay` | `30s` | Upper limit for retry delays |
| `processing-timeout` | `60s` | Age at which a processing attempt can be recovered |
| `provider-latency` | `250ms` | Simulated time spent sending |

Keep the processing timeout comfortably above provider latency. Recovery counts the interrupted attempt against the limit and either schedules a retry or marks the message failed.

## Limits

The unique key prevents duplicate submissions, and the row lock prevents simultaneous claims of the same eligible message. External delivery can still happen twice if a provider accepts a message just before the app crashes. The worker may retry because there is no saved success. A slow attempt can also outlive the timeout. The attempt check protects the database state in that case, while the provider would need to deduplicate deliveries using the stable message ID.

The simulator sends nothing outside the app. H2 and Hibernate-managed schema updates keep local setup simple. A production database would normally use explicit schema migrations.

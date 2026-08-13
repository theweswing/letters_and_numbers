# 07 — Logging and Monitoring

Logging is a first-class requirement on this project, not an afterthought. Every request
produces a matched **start** and **end** log line, every multi-call flow is stitched together
by a shared trace id, every request reports how much time it spent in the database, and
**no log line ever contains personally identifiable information**.

Related: [06-SECURITY](./06-SECURITY.md) §12 defines what counts as PII;
[04-INFRASTRUCTURE](./04-INFRASTRUCTURE.md) §3 explains why logs stay out of CloudWatch.

---

## 1. Vocabulary — say what you mean by "transaction"

The word is overloaded three ways and conflating them produces unreadable logs. Use these
terms exactly:

| Term | Scope | Identifier | Example |
|---|---|---|---|
| **Flow** | A business operation spanning several HTTP calls | `traceId` | Playing a round: `start` → `submit` → `results` |
| **Request** | One HTTP call | `spanId` (within a `traceId`) | `POST /api/v1/letters/412/submit` |
| **DB transaction** | One `@Transactional` unit | `txId` (request-scoped counter) | The submit's insert-play-and-update-aggregates unit |

"Publish a log at the start and end of each transaction" means: **every request** gets a
`request.start` / `request.end` pair, and **every DB transaction** gets a `tx.begin` /
`tx.commit` (or `tx.rollback`) pair. Both are non-negotiable.

---

## 2. Trace propagation

### 2.1 One trace per flow, not per request

A round spans three API calls. If each got its own trace id, reconstructing what a player
experienced would mean joining on timestamps and hoping. So:

**The client generates one W3C `traceparent` per flow and sends it on every request in that
flow.** The server adopts the incoming trace id and mints a fresh span id per request.

```
POST /letters/412/start     traceparent: 00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01
POST /letters/412/submit    traceparent: 00-4bf92f3577b34da6a3ce929d0e0e4736-b7ad6b7169203331-01
GET  /letters/412/results/*  traceparent: 00-4bf92f3577b34da6a3ce929d0e0e4736-a2fb4a1d1a96d312-01
                                            └── same trace id ──┘   └── different span ──┘
```

Flows that get their own trace id: **a round** (start→submit→results), **registration**
(register→verify), **login** (login→merge). Everything else is a single-request flow and
gets a trace id generated server-side.

### 2.2 Server behaviour

- Accept `traceparent` (W3C Trace Context, preferred) **or** `X-Correlation-Id` (a bare
  32-hex-char id, for clients that aren't instrumented). If neither is present, generate.
- **Validate the incoming value**: it must match `^[0-9a-f]{32}$` for the trace id and
  `^[0-9a-f]{16}$` for the parent span. A malformed or oversized header is discarded and
  replaced, never logged verbatim — a client-controlled string that lands unfiltered in
  every log line is a log-injection vector.
- Always respond with `X-Trace-Id: <traceId>`. Surface it in the UI's error state so a
  player reporting a bug can quote one string that finds everything.
- Put `traceId`, `spanId`, and `parentSpanId` in the MDC for the life of the request.

Use Micrometer Tracing (Brave or OpenTelemetry bridge) rather than hand-rolling this — it
gives correct W3C parsing, MDC integration, and an upgrade path to real distributed tracing
if a second service ever appears.

### 2.3 Virtual threads and the MDC

MDC is `ThreadLocal`-backed. With virtual threads each request gets its own carrier, so MDC
works — **but it does not propagate across `@Async`, `CompletableFuture`, or executor
boundaries.** Any such hop must explicitly copy the context (Micrometer's
`ContextPropagation` / `ContextSnapshot` does this). A log line missing its `traceId` is
almost always this bug.

---

## 3. Log format

**Structured JSON to stdout.** One event per line, no multi-line stack traces in the
`message` field (use `stack_trace`). `logstash-logback-encoder` handles this.

### 3.1 Canonical fields

Every line carries these. Field names are fixed — inconsistent naming makes logs unqueryable.

| Field | Example | Notes |
|---|---|---|
| `ts` | `2026-09-04T14:03:11.412Z` | ISO-8601, UTC, milliseconds |
| `level` | `INFO` | |
| `logger` | `dev.lettersandnumbers.api.play.LetterPlayService` | |
| `thread` | `vt-worker-88` | |
| `event` | `request.end` | **Dotted, machine-readable. The primary filter key.** |
| `traceId` | `4bf92f3577b34da6a3ce929d0e0e4736` | §2 |
| `spanId` | `b7ad6b7169203331` | |
| `playerId` | `9a1c…-uuid` | Pseudonymous; see §5.2 |
| `service` | `api` | |
| `version` | `1.4.0+a1b2c3d` | Build sha — makes "when did this start" answerable |
| `env` | `prod` | |
| `message` | `round submitted` | Human prose. Never the place for structured data. |

Event-specific fields are added alongside, never packed into `message`. `message` is for a
human skimming; the fields are for querying.

### 3.2 Event naming

```
request.start        request.end
tx.begin             tx.commit            tx.rollback
db.statement         db.slow
round.start          round.submit         round.expire
auth.register        auth.login           auth.login.failed     auth.logout
player.merge
challenge.create     challenge.review
content.schedule     content.verify
security.ratelimited security.origin_rejected
```

A new event name is cheap. Overloading an existing one is expensive.

---

## 4. The required log pairs

### 4.1 Request start / end

Emitted by a servlet filter that wraps everything, including the error path. The `end` line
must be emitted in a `finally` block — an exception must never produce a start without an end.

```json
{"ts":"2026-09-04T14:03:11.370Z","level":"INFO","event":"request.start",
 "traceId":"4bf92f35…","spanId":"b7ad6b71…","playerId":"9a1c8e2f-…",
 "method":"POST","route":"/api/v1/letters/{puzzleId}/submit","puzzleId":412,
 "contentLength":31,"ipHash":"7c4a8d09ca37","userAgentFamily":"Mobile Safari"}

{"ts":"2026-09-04T14:03:11.412Z","level":"INFO","event":"request.end",
 "traceId":"4bf92f35…","spanId":"b7ad6b71…","playerId":"9a1c8e2f-…",
 "method":"POST","route":"/api/v1/letters/{puzzleId}/submit","status":200,
 "outcome":"SUCCESS","durationMs":42,
 "dbQueries":4,"dbMillis":11.3,"dbWriteMillis":8.1,"dbReadMillis":3.2,
 "appMillis":30.7}
```

Notes that matter:

- **`route` is the templated path**, never the concrete URI. `/letters/412/submit` as a
  field value produces unbounded cardinality and makes aggregation impossible.
- `outcome` is one of `SUCCESS | CLIENT_ERROR | SERVER_ERROR | REJECTED`, derived from
  status. It's redundant with `status` and worth it — it's the field you group by.
- `appMillis = durationMs - dbMillis` answers "are we slow, or is the database slow"
  without a join.
- Health-check and metrics endpoints are excluded, or they'll be 90% of the volume.

### 4.2 DB transaction begin / commit

A `TransactionSynchronization` (or an AOP aspect around `@Transactional`) emits:

```json
{"event":"tx.begin","traceId":"4bf92f35…","txId":1,"txName":"LetterPlayService.submit",
 "readOnly":false,"isolation":"READ_COMMITTED"}

{"event":"tx.commit","traceId":"4bf92f35…","txId":1,"txName":"LetterPlayService.submit",
 "durationMs":12.4,"statements":4,"dbMillis":11.3}
```

`tx.rollback` additionally carries `cause` — the exception class name, never its message
(messages leak data).

At `INFO` in production. If volume becomes a problem, drop read-only transactions to
`DEBUG` before dropping write transactions — writes are what you need during an incident.

### 4.3 Business events

Separate from the HTTP layer, because "the request succeeded" and "the round was submitted"
are different facts:

```json
{"event":"round.submit","traceId":"4bf92f35…","playerId":"9a1c8e2f-…",
 "game":"LETTERS","puzzleId":412,"puzzleNumber":412,"mode":"DAILY",
 "wordLength":8,"valid":true,"score":8,
 "elapsedMs":47310,"remainingMs":12690,"lateBy":null}
```

Log `wordLength`, not the word, in the request-path logs — the word is fine to store in the
database but putting every player's answer in the log stream serves no operational purpose
and makes the logs more sensitive than they need to be. (Aggregate word data lives in
`letter_puzzle_word_tally`, which is the right home for it.)

---

## 5. PII: what never appears in a log

### 5.1 The hard rules

**Never logged, under any circumstances, at any level:**

- Email addresses (or anything derived that is reversible)
- Passwords, password hashes, reset tokens — including inside exception messages
- JWTs, cookie values, `Authorization` / `Cookie` / `Set-Cookie` headers
- Raw IP addresses
- Display names
- Full request or response bodies
- Full user-agent strings (fingerprintable; log the parsed family only)

The primary control is **not passing PII to the logger in the first place**. A masking
filter is a safety net for the case where someone slips, not the mechanism you rely on.

### 5.2 Approved substitutes

| Instead of | Log | How |
|---|---|---|
| Email | `emailHash` | `HMAC-SHA256(pepper, lowercase(email))`, first 16 hex. Stable, correlatable, not reversible. Pepper is a secret from the environment. |
| Email (for triage) | `emailDomain` | `gmail.com`. Useful for spotting a bad signup wave. Not identifying on its own. |
| IP address | `ipHash` | `HMAC-SHA256(dailySalt, ip)`, first 12 hex. Salt rotates daily, so hashes are correlatable within a day and useless afterwards. |
| User agent | `userAgentFamily` | `Mobile Safari`, `Chrome`. Parsed, bucketed, low cardinality. |
| Player | `playerId` | The **full** UUID. Pseudonymous, not derived from any personal attribute, and it is the join key that makes support possible. Do not truncate — 8 hex characters collide well before 100k players. Never log it in the same line as `emailHash`, or the pair becomes linkable. |
| Display name | `displayNameLength` | Only if you genuinely need it for a validation bug. |

`playerId` in logs is a deliberate, documented trade-off: it is pseudonymous data, which is
why log retention is capped at 14 days (§9) and why logs live only on the origin host.

### 5.3 Enforcement

Three layers, because one is never enough:

1. **A `SafeLog` helper** exposing only allowlisted field builders. Reviewers should be
   suspicious of any `log.info("... {}", someDto)` — DTO `toString()` is how emails end up
   in logs.
2. **A Logback masking converter** as a backstop, regex-redacting anything that looks like
   an email, a JWT (`eyJ[A-Za-z0-9_-]{10,}`), a bearer token, or an IPv4/IPv6 literal in
   the rendered message, replacing with `[REDACTED]`. It costs a few microseconds and it
   has caught real leaks in every codebase that has ever added one.
3. **An automated test.** During the integration test suite, capture the entire log stream
   and assert it contains none of: the test fixture email addresses, the fixture passwords,
   any `eyJ` prefix, any `Bearer `, or any dotted-quad IP. This test is listed in
   [06-SECURITY](./06-SECURITY.md) §13 and it is the control that actually holds over time,
   because it fails the build the day someone adds a careless log line.

Also configure Spring so exception handling doesn't do the leaking for you: never return or
log a raw exception message from a validation failure on an email field, and disable
`server.error.include-message` / `include-stacktrace` in production responses.

---

## 6. Database timing

### 6.1 Capture

Wrap the `DataSource` with `datasource-proxy` (`net.ttddyy:datasource-proxy`). Its
`QueryExecutionListener` fires before and after every statement with the elapsed time.
That listener does two things:

1. Increments request-scoped counters — `dbQueries`, `dbMillis`, split by read vs write —
   held in a request-scoped bean, which the `request.end` line reads (§4.1).
2. Emits a `db.statement` event at `DEBUG` (off in production) and a `db.slow` event at
   `WARN` when a single statement exceeds **50 ms**.

```json
{"event":"db.slow","traceId":"4bf92f35…","txId":1,"durationMs":312,
 "operation":"SELECT","table":"letter_puzzle_word_tally","rows":1,
 "sqlHash":"a3f19c2e","sqlTemplate":"select word, plays from letter_puzzle_word_tally where letter_puzzle_id = ? order by plays desc limit ?"}
```

**Log the parameterised SQL template, never the bound parameter values.** Values are where
PII lives. `sqlHash` (a stable hash of the template) is the field to group by when asking
"which query is slow", since the template string is long and awkward as a grouping key.

### 6.2 What good looks like

Record these as expectations so regressions are visible:

| Endpoint | Expected `dbQueries` | Expected `dbMillis` p95 |
|---|---|---|
| `POST /session` | ≤ 2 | < 5 ms |
| `POST /{game}/*/start` | ≤ 3 | < 10 ms |
| `POST /{game}/*/submit` | ≤ 6 (play insert + two aggregate upserts + reads) | < 25 ms |
| `GET /{game}/*/results/crowd` | **≤ 3** | < 15 ms |
| `GET /{game}/*/results/me` | ≤ 2 | < 5 ms |
| `GET /archive` | ≤ 2 | < 15 ms |

The results endpoint is the one to watch: if `dbQueries` there grows with player count, the
aggregate tables aren't being used and the prototype's O(players) mistake has crept back in.
**Assert query counts in integration tests** — a log field that nobody checks is not a
control.

An N+1 detector (`dbQueries > 20` on any request) logs at `WARN` with the route. This
catches lazy-loading accidents the moment they ship.

---

## 7. Security and audit events

Always logged, at `INFO` or above, never sampled, never dropped:

| Event | Fields |
|---|---|
| `auth.register` | `playerId`, `emailHash`, `emailDomain`, `ipHash` |
| `auth.login` | `playerId`, `emailHash`, `ipHash`, `newDevice` |
| `auth.login.failed` | `emailHash`, `ipHash`, `reason` (`NO_ACCOUNT`\|`BAD_PASSWORD`\|`UNVERIFIED`), `consecutiveFailures` |
| `auth.password.reset.request` / `.complete` | `emailHash`, `ipHash` |
| `auth.logout` | `playerId` |
| `player.merge` | `sourcePlayerId`, `targetPlayerId`, `playsMoved`, `playsDiscarded` |
| `player.delete` | `playerId`, `playsAnonymised` |
| `security.ratelimited` | `route`, `limitKey` (`player`\|`ip`), `ipHash`, `playerId?` |
| `security.origin_rejected` | `route`, `originHash` |
| `admin.action` | `adminPlayerId`, `action`, `targetId` |

`auth.login.failed` deliberately carries a `reason` in the *log* even though the *HTTP
response* is deliberately uniform ([06-SECURITY](./06-SECURITY.md) §2.2). The response must
not leak account existence to an attacker; the log must tell you what happened. Different
audiences, different rules.

---

## 8. Metrics and alerting

### 8.1 Metrics (Micrometer → Prometheus format on a non-public port)

**RED, per route:**

- `http_server_requests_seconds{route,method,status,outcome}` — rate, errors, duration
- `db_statement_seconds{operation}` and `db_queries_per_request{route}`

**Business:**

- `rounds_started_total{game,mode}` / `rounds_submitted_total{game,mode}`
- `rounds_expired_total{game}` — a rise means a UI or clock bug
- `round_score{game}` distribution — a shift means the content difficulty drifted
- `players_new_total`, `accounts_created_total`
- `puzzles_scheduled_ahead{game}` — **gauge**; the single most important business metric,
  because running out of puzzles is a total outage with no error to catch
- `cheat_flags_total{game}` — implausibly fast plays

**Runtime:** JVM heap, GC pause, virtual thread counts, HikariCP pool usage (pending
connections is the early warning for database saturation), disk free, container restarts.

### 8.2 Alerts

Keep the list short. An alert you routinely ignore has negative value.

| Alert | Condition | Severity |
|---|---|---|
| Puzzles running out | `puzzles_scheduled_ahead < 60` | **Page** |
| Service down | health check failing 2 min | **Page** |
| Disk nearly full | free < 15% | **Page** (Postgres on the same volume) |
| Error rate | 5xx > 2% over 5 min | **Page** |
| Submit latency | p99 > 1 s over 10 min | Warn |
| Expired-round spike | `rounds_expired` > 3× 7-day baseline | Warn |
| Login failure spike | `auth.login.failed` > 100/5 min | Warn — credential stuffing |
| DB slow queries | `db.slow` > 10/min | Warn |
| Backup missing | no S3 object in 26 h | Warn |
| Cost | AWS Budgets at 80% of $20 | Warn |

### 8.3 Where it all goes

Cost discipline applies here too ([04-INFRASTRUCTURE](./04-INFRASTRUCTURE.md) §3):

- **v1:** stdout → Docker `json-file` driver (`max-size=10m`, `max-file=5`) on the host.
  Query with `docker logs | jq`. Prometheus + Grafana as containers on the same box if a
  dashboard is wanted; scraping localhost costs nothing.
- **Explicitly not CloudWatch Logs** — $0.50/GB ingestion is the classic way a $15 bill
  becomes a $60 one.
- **Upgrade when local grep stops being enough:** Grafana Cloud's free tier (metrics series
  plus log ingestion, no card required) via a Grafana Alloy agent. Still $0, and it moves
  alerting off the box being alerted on — which is the real argument for it.

---

## 9. Levels, retention, and volume

| Level | Use |
|---|---|
| `ERROR` | Unhandled exceptions, failed backups, DB unreachable. Something needs a human. |
| `WARN` | Expected-but-notable: slow queries, rate limits hit, expired rounds, N+1 detected. |
| `INFO` | `request.start`/`end`, `tx.begin`/`commit`, business events, security events. **The default.** |
| `DEBUG` | `db.statement`, cache decisions. Off in production; enable per-logger at runtime via Actuator, never globally. |
| `TRACE` | Local only. |

- **Retention 14 days** on the host, enforced by the Docker log driver's rotation. Logs
  contain pseudonymous `playerId`s, so they are not kept indefinitely.
- **Volume estimate:** ~6 lines per request (2 request + 2 tx + business + spare) at ~400
  bytes ≈ 2.5 KB/request. 5,000 daily players × ~8 requests ≈ 100 MB/day, ~1.4 GB at 14
  days. Comfortable on a 60 GB disk.
- **Sampling:** none at v1 — the volume doesn't justify the loss of fidelity. If it ever
  does, sample `request.start`/`end` for `GET` routes only, and never sample §7 events.
- Health checks, metrics scrapes, and static asset requests are excluded from request
  logging entirely.

---

## 10. Frontend logging

Minimal by design — the browser is not a good place to keep secrets or logs.

- A React error boundary reports uncaught errors to `POST /api/v1/client-errors` with:
  `traceId` (from the last `X-Trace-Id` seen), error name, component stack, route name,
  `userAgentFamily`. **Never** the error message if it could contain user input, never
  local storage contents, never the cookie.
- That endpoint is rate-limited to 5/min/player and its payload is capped at 4 KB.
- No third-party client-side logging or analytics ([06-SECURITY](./06-SECURITY.md) §12).
- Surface `X-Trace-Id` in the UI's error state: *"Something went wrong — reference
  `4bf92f35`."* One string, and support becomes a single log query.

---

## 11. Acceptance criteria

Add to the relevant roadmap milestones; verify each with a test, not by eye.

- [ ] Every request produces exactly one `request.start` and one `request.end` sharing a
      `spanId`, **including** requests that throw.
- [ ] Every `@Transactional` boundary produces `tx.begin` and exactly one of
      `tx.commit` / `tx.rollback`.
- [ ] A full round's three API calls share one `traceId`; a malformed inbound `traceparent`
      is discarded and replaced rather than propagated.
- [ ] `request.end` carries `dbQueries`, `dbMillis`, `dbReadMillis`, `dbWriteMillis`, and
      `appMillis`, and `dbMillis` matches the summed statement durations within 1 ms.
- [ ] `GET /results/crowd` executes ≤ 3 queries regardless of the number of plays on that
      puzzle — this is the field that catches the prototype's O(players) mistake creeping
      back in ([09-SCALING](./09-SCALING.md) §4.2).
- [ ] The log-scanning test (§5.3) passes: no emails, passwords, tokens, or raw IPs anywhere
      in the captured stream.
- [ ] `route` fields are templated; no concrete ids appear in the `route` value.
- [ ] `X-Trace-Id` is present on every response, including error responses.
- [ ] Every §7 security event fires under its triggering condition.
- [ ] `puzzles_scheduled_ahead` is exported and its alert is wired.

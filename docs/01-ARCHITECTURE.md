# 01 — Architecture

Assumes [00-OVERVIEW](./00-OVERVIEW.md). Algorithms live in
[02-CONTENT-GENERATION](./02-CONTENT-GENERATION.md); deployment in
[04-INFRASTRUCTURE](./04-INFRASTRUCTURE.md).

## 1. Repository layout

The rewrite lives alongside the prototype until Milestone 3, then the prototype moves to
`legacy/` (see [05-PROTOTYPE-NOTES](./05-PROTOTYPE-NOTES.md)).

```
letters-and-numbers/
├── pom.xml                     # parent POM, dependency management, Java 21
├── core/                       # pure Java. NO Spring, NO JPA, NO I/O.
│   └── src/main/java/dev/lettersandnumbers/core/
│       ├── letters/            # WordList, Signature, LetterSetScorer, WordValidator
│       ├── numbers/            # NumbersSolver, ExpressionTree, StepReplayer, Canonicaliser
│       └── shared/             # value types: Tile, GameType, Score
├── generator/                  # offline CLI. Depends on core. Produces seed data.
│   └── src/main/java/dev/lettersandnumbers/generator/
│       ├── LetterSetGenerator, NumberSetGenerator, SeedWriter, GeneratorCli
├── api/                        # Spring Boot application. Depends on core.
│   └── src/main/
│       ├── java/dev/lettersandnumbers/api/
│       │   ├── puzzle/  play/  player/  auth/  stats/  challenge/  archive/
│       │   ├── config/  security/  web/ (controllers + DTOs)
│       └── resources/db/migration/   # Flyway V1__…sql
├── frontend/                   # React + TS + Vite
│   └── src/
│       ├── api/                # generated OpenAPI client + query hooks
│       ├── games/letters/  games/numbers/   # state machines + components
│       ├── components/  routes/  lib/  styles/
├── infra/                      # Terraform
├── docs/
└── docker-compose.yml          # postgres + api + frontend dev
```

**Why `core` is Spring-free:** the solver and validator are the parts most worth unit
testing exhaustively and most likely to be reused by the generator, the API, and eventually
a CLI or Lambda. Keeping them free of framework and I/O makes them testable in microseconds.
Enforce it — add an ArchUnit test in `core` that fails if `org.springframework` or
`jakarta.persistence` appears on its classpath.

## 2. Backend stack

| Concern | Choice | Notes |
|---|---|---|
| Runtime | Java 21, virtual threads on (`spring.threads.virtual.enabled=true`) | |
| Web | Spring MVC | |
| Persistence | Spring Data JPA + Hibernate; native SQL for aggregates | |
| Migrations | Flyway, plain SQL only | Never `ddl-auto` beyond `validate` |
| Validation | Jakarta Bean Validation | |
| API docs | springdoc-openapi | Frontend types are **generated** from this |
| Auth | Spring Security with a custom cookie-token filter | §5 |
| Rate limiting | Bucket4j behind a `RateLimiter` interface | In-memory today; swappable without touching callers ([09-SCALING](./09-SCALING.md) §3.2) |
| Caching | Caffeine behind an interface; immutable puzzle content only | Never a bare static `Map` |
| Tests | JUnit 5, AssertJ, Testcontainers, ArchUnit | |
| Observability | Micrometer + Actuator, structured JSON logs | §9 |

Deliberately **not** used: Redis, Kafka, service mesh, GraphQL, Lombok (records cover it),
MapStruct (hand-written mappers are clearer at this size).

### 2.1 Properties that must hold

These exist so the cheap deployment in [04-INFRASTRUCTURE](./04-INFRASTRUCTURE.md) stays a
reversible choice. Each is nearly free to hold and expensive to retrofit; full reasoning in
[09-SCALING](./09-SCALING.md) §3.

- **Stateless.** No server-side sessions, no sticky sessions, no local filesystem writes.
- **No shared mutable in-memory state.** Immutable content caches are fine at any replica
  count; anything a second replica would need to agree on goes behind an interface.
- **Config entirely from the environment.** One image, every environment. No `if (prod)`.
- **No `@Scheduled` job that assumes a single instance.** If one becomes necessary, it is
  idempotent under concurrency or takes a Postgres advisory lock.
- **Graceful shutdown**, 30-second drain, readiness failing before the app stops accepting
  work — otherwise rolling deploys drop in-flight submits.

Adding shared mutable state, a scheduled method, or a local filesystem write is a **design
change**: raise it rather than adding it.

## 3. Data model

Postgres. All ids `bigint generated always as identity` except `player.id` which is `uuid`.

### 3.1 Content (write-once, generated offline)

```sql
create table letter_set (
  id              bigint primary key generated always as identity,
  signature       char(9)     not null unique,   -- sorted letters, the natural key
  nine_word       text        not null,          -- the canonical nine to reveal
  word_count      integer     not null,
  difficulty      smallint    not null,          -- 1..5, see 02-CONTENT-GENERATION §4
  vowel_count     smallint    not null,
  created_at      timestamptz not null default now()
);

create table letter_set_word (
  letter_set_id   bigint  not null references letter_set(id) on delete cascade,
  word            text    not null,
  length          smallint not null,
  primary key (letter_set_id, word)
);
create index on letter_set_word (letter_set_id, length);

create table number_set (
  id              bigint primary key generated always as identity,
  tiles           smallint[]  not null,          -- exactly 6, as generated (unshuffled)
  target          smallint    not null check (target between 101 and 999),
  large_count     smallint    not null,
  min_steps       smallint    not null,          -- exact, from the subset DP
  solution_count  integer     not null,          -- distinct canonical exact solutions
  reference_solution jsonb    not null,          -- [{a,op,b,result}, ...]
  difficulty      smallint    not null,
  created_at      timestamptz not null default now(),
  unique (tiles, target)
);
```

### 3.2 Scheduling

Two tables, not one polymorphic table. The polymorphic version needs nullable FKs and
runtime type checks; two tables let the database enforce correctness.

```sql
create table letter_puzzle (
  id              bigint primary key generated always as identity,
  puzzle_date     date    not null unique,
  puzzle_number   integer not null unique,       -- 1-based, for sharing: "Letters #412"
  letter_set_id   bigint  not null references letter_set(id),
  display_letters char(9) not null,              -- the shuffled order everyone sees
  unique (letter_set_id)                         -- a set is never reused
);

create table number_puzzle (
  id              bigint primary key generated always as identity,
  puzzle_date     date    not null unique,
  puzzle_number   integer not null unique,
  number_set_id   bigint  not null references number_set(id),
  display_tiles   smallint[] not null,
  unique (number_set_id)
);
```

`display_letters` / `display_tiles` are stored, not shuffled at request time, so every
player sees an identical board — which matters for the "same puzzle for everyone" promise
and for screenshots.

`puzzle_date` is the calendar date in **`America/New_York`**
([00-OVERVIEW](./00-OVERVIEW.md) §2.3). Resolve "today" through a single injected
`Clock` + `ZoneId` bean — never `LocalDate.now()` with the platform default, which will be
UTC in the container and silently serve tomorrow's puzzle five hours early. A `PuzzleClock`
service owning `today()` and `nextDropInstant()` is the only place this logic should exist,
and it is the natural unit under test for the DST transitions.

### 3.3 Players and accounts

```sql
create table player (
  id            uuid primary key default gen_random_uuid(),
  created_at    timestamptz not null default now(),
  last_seen_at  timestamptz not null default now(),
  display_name  text,
  timezone      text,                              -- reserved; unused in v1 (UTC)
  merged_into   uuid references player(id)          -- set when this player was absorbed
);

create table account (
  id             bigint primary key generated always as identity,
  player_id      uuid not null unique references player(id),
  email          citext not null unique,
  password_hash  text   not null,                  -- bcrypt, cost 12
  email_verified boolean not null default false,
  created_at     timestamptz not null default now()
);
```

### 3.4 Rounds and plays

A round is opened at `start` and closed at `submit`. Storing the open round server-side is
what makes the timer authoritative.

```sql
create table letter_play (
  id                bigint primary key generated always as identity,
  player_id         uuid    not null references player(id),
  letter_puzzle_id  bigint  not null references letter_puzzle(id),
  started_at        timestamptz not null,
  deadline_at       timestamptz not null,
  submitted_at      timestamptz,
  word              text,
  score             smallint,                      -- null until submitted
  valid             boolean,
  mode              text not null check (mode in ('DAILY','ARCHIVE')),
  counted_for_streak boolean not null default false,
  unique (player_id, letter_puzzle_id)             -- one attempt, ever
);

create table number_play (
  id                bigint primary key generated always as identity,
  player_id         uuid    not null references player(id),
  number_puzzle_id  bigint  not null references number_puzzle(id),
  started_at        timestamptz not null,
  deadline_at       timestamptz not null,
  submitted_at      timestamptz,
  steps             jsonb,                          -- validated step list as replayed
  result            integer,
  raw_differential  integer,                        -- |result - target|, uncapped
  score             smallint check (score between 0 and 10),  -- min(raw_differential, 10)
  solved            boolean,
  solution_signature text,                          -- canonical form, for tallies
  mode              text not null check (mode in ('DAILY','ARCHIVE')),
  counted_for_streak boolean not null default false,
  unique (player_id, number_puzzle_id)
);
```

The `unique (player_id, puzzle_id)` constraint is doing real work: it is the reason a
player cannot restart the clock, replay for a better score, or double-count stats. The
prototype had no such constraint.

### 3.5 Aggregates

Never compute stats by loading every play. The prototype shipped the entire result set to
the browser and tallied it in React — that is O(players) payload per page view and it will
fall over at a few thousand players. Maintain aggregates on write.

```sql
create table letter_puzzle_stats (
  letter_puzzle_id bigint primary key references letter_puzzle(id),
  plays            integer not null default 0,
  score_sum        integer not null default 0,
  invalid_plays    integer not null default 0,
  hist             integer[] not null default '{0,0,0,0,0,0,0,0,0,0}'  -- index = score 0..9
);

create table letter_puzzle_word_tally (
  letter_puzzle_id bigint not null references letter_puzzle(id),
  word             text   not null,
  plays            integer not null default 0,
  primary key (letter_puzzle_id, word)
);

create table number_puzzle_stats (
  number_puzzle_id bigint primary key references number_puzzle(id),
  plays            integer not null default 0,
  solved_plays     integer not null default 0,
  score_sum        integer not null default 0,
  -- index = capped score 0..10. Fixed 11 buckets, mirroring the Letters histogram.
  hist             integer[] not null default '{0,0,0,0,0,0,0,0,0,0,0}'
);

create table number_puzzle_solution_tally (
  number_puzzle_id   bigint not null references number_puzzle(id),
  solution_signature text   not null,
  plays              integer not null default 0,
  example_steps      jsonb  not null,
  primary key (number_puzzle_id, solution_signature)
);
```

Update both in the same transaction as the play insert, via `insert … on conflict … do
update set plays = tally.plays + 1`. Two extra round trips on submit; results become a
single-row read forever after.

**All aggregate writes go through one service, `PuzzleStatsWriter`.** Not because we need
the indirection today — the direct update is correct at our scale — but because there is
exactly one such row per puzzle per day, so every submit contends for the same row lock.
That is the first genuine ceiling this design has, and it is the one that gets *worse* when
you add application replicas. Routing every write through one seam means the fix (sharded
counters) is a swapped implementation rather than an excavation. See
[09-SCALING](./09-SCALING.md) §4.1. Do not scatter aggregate updates across services.

### 3.6 Streaks and challenges

```sql
create table streak (
  player_id      uuid not null references player(id),
  game           text not null check (game in ('LETTERS','NUMBERS')),
  current_length integer not null default 0,
  longest_length integer not null default 0,
  last_played_date date,
  primary key (player_id, game)
);

create table challenge (
  id             bigint primary key generated always as identity,
  letter_play_id bigint not null references letter_play(id),
  word           text   not null,
  letter_set_id  bigint not null references letter_set(id),
  status         text   not null default 'PENDING'
                 check (status in ('PENDING','APPROVED','REJECTED')),
  note           text,
  created_at     timestamptz not null default now(),
  reviewed_at    timestamptz,
  unique (letter_play_id)
);
```

> The prototype's `challenges` table had column `letter_result_id_id` (a double suffix from
> `t.bigint :letter_result_id` in the migration) while the model declared
> `belongs_to :letter_result`. The association never resolved. Watch for this class of bug.

## 4. API contract

Base path `/api/v1`. JSON only. `snake_case` never appears — camelCase throughout, matching
the generated TS client.

### 4.1 The critical sequencing rule

> **Solutions, word lists, targets-with-solutions, and other players' data are never in a
> response the player can receive before they have submitted.**

`GET /puzzles/today` returns metadata only — no tiles. Tiles arrive from `POST
/rounds/start`, which is the moment the clock starts. This is not paranoia; the prototype
fetched `letter_solutions` on mount, so the answers sat in the network tab the whole round.

### 4.2 Endpoints

**Session / identity**

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/session` | Mint or refresh the anonymous player cookie. Returns `PlayerSummary`. Idempotent. |
| `GET` | `/me` | Current player: id, displayName, hasAccount, streaks, counts. |
| `PATCH` | `/me` | Update `displayName`. |
| `POST` | `/auth/register` | Claim the current anonymous player with email + password. |
| `POST` | `/auth/login` | Adopt an account's player; merges the current anonymous player. |
| `POST` | `/auth/logout` | Clear the cookie, mint a fresh anonymous player. |

**Play**

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/puzzles/today` | `{ letters: PuzzleStub, numbers: PuzzleStub }`. `PuzzleStub` = `{puzzleId, puzzleNumber, date, status: NOT_STARTED\|IN_PROGRESS\|COMPLETED}`. **No tiles.** |
| `POST` | `/letters/{puzzleId}/start` | Opens the round. Returns `{tiles, startedAt, deadlineAt, serverNow}`. **Idempotent**: a second call returns the *original* `startedAt`. |
| `POST` | `/letters/{puzzleId}/submit` | Body `{word}`. Returns `LetterResult`. Rejects after `deadlineAt + 3s`. |
| `POST` | `/numbers/{puzzleId}/start` | Returns `{tiles, target, startedAt, deadlineAt, serverNow}`. |
| `POST` | `/numbers/{puzzleId}/submit` | Body `{steps: [{a, op, b}]}`. Server replays and scores. |
| `GET` | `/{game}/{puzzleId}/results/crowd` | **403 until the player has submitted.** Crowd stats, the nine, the full word list — **identical for every player**, so it is cacheable. `Cache-Control: public, max-age=30, stale-while-revalidate=120` for today; effectively immutable for past puzzles. |
| `GET` | `/{game}/{puzzleId}/results/me` | Same gating. The player's own word, score, and percentile. Tiny. `private, no-store`. |

The results split is deliberate and should not be collapsed back into one endpoint for
convenience. The crowd payload is the largest thing we serve and is byte-identical for
everyone who asks; separating it is what lets Cloudflare absorb the entire post-drop burst
later, and it contains no per-player data, so caching it is safe. Retrofitting this split
means changing a response shape after clients depend on it — see
[09-SCALING](./09-SCALING.md) §4.2.

**Archive, history, challenges**

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/archive?game=LETTERS&cursor=&limit=30` | Past puzzles with per-player played/unplayed flags. Keyset pagination. |
| `GET` | `/me/history?game=&cursor=` | The player's plays. |
| `GET` | `/me/stats` | Aggregate personal stats: distribution, average, best, play count. |
| `POST` | `/challenges` | Body `{letterPlayId, word, note}`. One per play. |

### 4.3 Response shapes

```jsonc
// POST /api/v1/letters/412/submit
{
  "playId": 99182,
  "word": "BARONETS",
  "valid": true,
  "score": 8,
  "submittedAt": "2026-09-04T14:03:11Z"
}

// GET /api/v1/letters/412/results/crowd  +  /results/me, shown merged for readability
{
  "puzzleNumber": 412,
  "date": "2026-09-04",
  "tiles": "TROBSNABE",                       // shuffled; the set's signature is "abbenorst"
  "you":  { "word": "BARONETS", "score": 8, "valid": true, "percentPlayedSameWord": 2.1 },
  "crowd": {
    "plays": 4180,
    "averageScore": 5.5,
    // index = score. Index 1 is always 0 — there are no one-letter words.
    "histogram": [312, 0, 118, 402, 980, 1120, 740, 420, 78, 10],
    "topWords": [ {"word":"SNORE","plays":610,"percent":14.6},
                  {"word":"BONES","plays":402,"percent":9.6} ],   // top 10
    "percentileOfYourScore": 97.6
  },
  "reveal": {
    "nine": "ABSORBENT",
    "wordsByLength": { "9": ["absorbent"], "8": ["baronets", "..."], ... }
  }
}

// POST /api/v1/numbers/412/submit
{
  "steps": [ {"a":100,"op":"*","b":4,"result":400},
             {"a":400,"op":"+","b":9,"result":409} ]
}
// -> 200
{
  "playId": 99183, "result": 409, "target": 409,
  "rawDifferential": 0, "score": 0, "solved": true,
  "solutionSignature": "+(9,×(4,100))"
}
// a miss: raw differential is reported honestly, score is capped at 10
{
  "playId": 99184, "result": 456, "target": 409,
  "rawDifferential": 47, "score": 10, "solved": false,
  "solutionSignature": "…"
}
// -> 422 on an illegal step
{ "error":"ILLEGAL_STEP", "stepIndex":1, "detail":"Tile 9 already used" }
```

### 4.4 Errors

`application/problem+json` (RFC 9457) everywhere. Stable machine-readable `error` codes:
`ROUND_NOT_STARTED`, `ROUND_EXPIRED`, `ALREADY_PLAYED`, `PUZZLE_NOT_AVAILABLE`,
`ILLEGAL_STEP`, `WORD_NOT_IN_SET`, `RESULTS_LOCKED`, `RATE_LIMITED`.

## 5. Auth and session handling

- The player identity cookie `ln_player` is a **signed, encrypted JWT** containing
  `{playerId, issuedAt}`. `HttpOnly`, `Secure`, `SameSite=Lax`, `Max-Age` 400 days
  (the browser cap), sliding renewal on each request more than a day old.
- Stateless by design — no server-side session store, therefore no Redis, therefore no
  ElastiCache bill. This is a cost decision as much as an architectural one.
- Registration attaches an `account` to the current `player`. The cookie does not change.
- Login issues a cookie for the account's `player`, then enqueues a merge of the previous
  anonymous player (transfer plays for puzzles the target player has not played; mark the
  source `merged_into`).
- Passwords: bcrypt cost 12. Rate-limit login to 10/min per IP and 5/min per email.
- **CSRF:** because the cookie is `SameSite=Lax` and every mutating endpoint is `POST`
  with `Content-Type: application/json`, cross-site form posts cannot reach us. Still add
  an `Origin` check filter on all mutating routes. Do not ship a CSRF token dance.

## 6. Anti-cheat

Proportionate, not perfect. This is a casual game; the goal is that a curious player poking
the network tab cannot trivially win, not that a determined scripter is stopped.

1. Tiles arrive only from `/start`; `/start` records `startedAt` server-side.
2. `/start` is idempotent per (player, puzzle) — a second call cannot reset the clock.
3. `/submit` rejects when `now > deadline_at + 3s` grace (clock skew + network).
   Rejected-late submissions still *close* the round with score 0 rather than leaving it open.
4. `unique (player_id, puzzle_id)` prevents second attempts.
5. Results endpoints return 403 until the player has a `submitted_at`.
6. Rate limit `/start` and `/submit` to 30/min per player.
7. The client is sent `serverNow` alongside `deadlineAt` and displays a timer derived from
   the offset, so a client with a wrong system clock still sees the right countdown.
8. Accept the residual risk: an automated client can still solve Letters instantly. Detect,
   do not block — flag plays whose `submitted_at - started_at < 2s` with a max-length word
   and exclude them from crowd aggregates.

## 7. Frontend architecture

### 7.1 Routes

```
/                    landing — today's two puzzles, play state for each
/letters             today's Letters (redirects to /letters/:date)
/numbers             today's Numbers
/letters/:date       a specific Letters puzzle (today or archive)
/numbers/:date
/archive             browsable past puzzles
/me                  history, streaks, personal stats
/rules
```

### 7.2 The round state machine

Both games share this shape; implement it once as a generic `useRound` hook parameterised
by game-specific reducer + renderer.

```
IDLE ──start──▶ REVEALING ──(animation done)──▶ PLAYING
                                                  │
                        ┌─────────────────────────┼───────────────┐
                        │                         │               │
                   (lock in)                 (time up)       (network error)
                        │                         │               │
                        ▼                         ▼               ▼
                    SUBMITTING ◀──────────────────┘          RETRYING ──▶ SUBMITTING
                        │
                        ▼
                     RESULTS
```

Rules that fall out of this and are easy to get wrong:

- The countdown is derived from `deadlineAt - (Date.now() + serverOffset)`, recomputed on
  every tick and on `visibilitychange`. Never a decrementing counter — the prototype used
  `setInterval` with a local variable, which drifts and pauses when a mobile tab
  backgrounds.
- On `time up`, the client submits whatever it has. If the tab was backgrounded past the
  deadline, the server has already got nothing; the submit will 422 and the round closes at 0.
  Communicate this in the UI rather than pretending.
- `SUBMITTING` must be idempotent-safe: retries carry the same round, and the server's
  unique constraint makes a duplicate submit a no-op that returns the existing play.

### 7.3 Letters-specific state

```ts
type LettersState = {
  tiles: { id: number; letter: string; used: boolean }[];
  entry: number[];              // tile ids, in entry order
  submitted: string | null;     // last locked-in word
};
```

Keyboard and click must both go through the same reducer actions
(`PRESS_LETTER`, `TAP_TILE`, `BACKSPACE`, `CLEAR`, `SUBMIT`). `PRESS_LETTER` resolves to the
lowest-index unused tile bearing that letter — this is the detail that makes typing feel
right with duplicate letters.

### 7.4 Numbers-specific state

```ts
type NumbersState = {
  pool: { id: number; value: number; used: boolean; derived: boolean }[];
  steps: { a: PoolId; op: Op; b: PoolId; result: number }[];
  pending: { a?: PoolId; op?: Op };   // partial step being built
  best: { value: number; stepIndex: number };  // closest to target so far
};
```

Every step appends a new `derived` tile to the pool. `UNDO_STEP` pops the last step and
frees its operands — the prototype's git history shows the back-arrow was the hardest part
of that UI ("back one step arrow is a pain"), and modelling steps as an append-only list
with a pure `undo` is what makes it easy.

Validate steps client-side for instant feedback, but the **server is the authority**. Never
score on the client.

### 7.5 API client

Generate TS types from the OpenAPI spec into `frontend/src/api/schema.d.ts` as a build step
(`openapi-typescript`). Hand-written types drift; generated ones fail the build when the
contract changes, which is exactly what you want across a backend/frontend split being built
by different agents.

## 8. Testing strategy

| Layer | Tool | What must be covered |
|---|---|---|
| `core` | JUnit 5 + AssertJ | Solver correctness against known Countdown puzzles; step replay rejecting every illegal move; word validation incl. duplicate letters; scoring both directions |
| `core` | jqwik (property-based) | *Every* generated number set is solvable; *every* generated letter set has words of all lengths 2–9. Property tests are the right tool — generation is the risky part. |
| `api` | Testcontainers + `@SpringBootTest` | Full round lifecycle; expiry; double-submit; results gating; merge on login; streak transitions across date boundaries |
| `api` | ArchUnit | `core` has no Spring/JPA; controllers never touch repositories directly |
| frontend | Vitest + RTL | Reducers exhaustively (they're pure — cheap and high value); timer offset logic |
| e2e | Playwright | Play both games start to finish; archive; register-and-claim; results gating (assert the word list is *absent* from network responses pre-submit) |

Backend line coverage target 80%, with `core` at 95% — it is small, pure, and where the
bugs that matter live.

## 9. Observability

- Actuator `/health` (liveness/readiness), `/metrics` (Prometheus format), both bound to a
  non-public port.
- Structured JSON logs to stdout with a request id; `docker` json-file driver with rotation.
  No CloudWatch Logs agent — ingestion charges are the sneakiest line item on a hobby bill.
- Custom metrics worth having from day one: rounds started/submitted per game, submit
  latency, expired-round rate, generator seed depth remaining (alert when fewer than 60
  future puzzles are scheduled).
- Errors: Sentry free tier, or skip it in v1 and read logs.

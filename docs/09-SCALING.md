# 09 — Scaling and Cutover

[04-INFRASTRUCTURE](./04-INFRASTRUCTURE.md) argues for a $15/month single box. That is only
a good decision if leaving it is easy. This document is what makes it easy.

**The thesis:** optionality is bought at design time for almost nothing and lost by accident
for a lot. A handful of invariants (§3), one genuinely hard problem identified early (§4),
and a rehearsed cutover (§5, §7) mean the cheap architecture is a *choice we can reverse in
an afternoon*, not a corner we painted ourselves into.

---

## 1. When does this actually matter?

Intuition says a $15 box falls over early. The arithmetic says otherwise, and it's worth
being precise so we scale on evidence rather than nerves.

**Assumptions**, stated so they can be argued with:

- ~8 API requests per player per day (session, today, 2× start, 2× submit, 2× results).
- Traffic is spiky — a daily game's load concentrates right after the 00:00 ET drop, then
  again over breakfast. Two burst shapes modelled: a sharp one (10% of DAU in the first
  5 minutes) and a broad one (25% in the first 30 minutes).

| DAU | Burst shape | Submits/s | Total rps |
|---:|---|---:|---:|
| 10,000 | 10% in 5 min | 7 | 27 |
| 10,000 | 25% in 30 min | 3 | 11 |
| 100,000 | 10% in 5 min | 67 | 267 |
| 100,000 | 25% in 30 min | 28 | 111 |
| 250,000 | 10% in 5 min | 167 | 667 |
| 250,000 | 25% in 30 min | 69 | 278 |
| 1,000,000 | 10% in 5 min | **667** | **2,667** |
| 1,000,000 | 25% in 30 min | 278 | 1,111 |

A Spring Boot app on 2 vCPU with virtual threads and a co-located Postgres handles the
100k-DAU row without breathing hard, provided reads are cached (§4.2). **We will not
outgrow the box by accident.** We'll outgrow it on a day we can see coming — a link
somewhere, a spike in signups — which is exactly the situation a rehearsed cutover is for.

The corollary matters just as much: **do not pre-build for the 1M row.** Every stage in §5
is a day's work when triggered, and a month of wasted work if done speculatively.

---

## 2. Stages

| Stage | Shape | Handles (approx) | Monthly | Work to get there |
|---|---|---:|---:|---|
| **0** | 1× Lightsail 2 GB, Postgres in a container | ~100k DAU | $15 | — (this is M8) |
| **1** | Lightsail 4 GB or 8 GB | ~200k DAU | $27–55 | Snapshot, resize, restart. **~15 minutes.** |
| **2** | App on Lightsail, Postgres on RDS `t4g.small` | ~300k DAU | $45 | Connection string + one migration window |
| **3** | ECS Fargate ×2–4 behind an ALB, RDS | ~1M DAU | $110–160 | Terraform module + DNS switch, if §3 held |
| **4** | Stage 3 + read replica + sharded counters + CDN-cached results | Several million | $200–300 | The §4 work, done when measured |
| **5** | Multi-AZ RDS, autoscaling tasks, multi-region CDN | — | $400+ | Cross that bridge |

Stages 0→1 and 1→2 need **no application changes at all**. That is the payoff for §3.
Stage 3 needs the invariants to have held. Stage 4 needs deliberate design work, which is
why §4 identifies it now even though we won't build it.

---

## 3. Invariants that preserve the option

**These are the whole document.** Each is nearly free to hold and expensive to retrofit.
Violating one doesn't break Stage 0 — it silently converts Stage 3 from a day into a month,
and you find out at the worst possible moment.

### 3.1 The application is stateless

No server-side sessions, no sticky sessions, no in-memory user state, no local filesystem
writes. Identity is a signed cookie ([01-ARCHITECTURE](./01-ARCHITECTURE.md) §5), which was
chosen for this reason as much as for the ElastiCache bill.

> **Test it:** run the app with `docker compose up --scale api=2` and play a full round.
> Every request must be able to land on either replica. This is in CI (§7).

### 3.2 Nothing in memory that must be shared

The one current violation is **in-memory rate limiting** (Bucket4j). At Stage 0 it's
correct; at Stage 3 with N replicas each replica enforces 1/N of the intended limit.

Handle it now, cheaply: put rate limiting behind a `RateLimiter` interface with an
`InMemoryRateLimiter` implementation. Swapping in a distributed backend later — or
delegating to Cloudflare rate limiting, which is free and needs no code — becomes a one-line
binding change instead of an excavation. Same rule for any cache: go through an interface,
never a bare static `Map`.

### 3.3 Configuration is entirely environmental

Database URL, signing keys, feature flags, the puzzle timezone — all from env vars, no
profile-specific code paths, no `if (prod)`. The **same image** runs on a laptop, on
Lightsail, and on Fargate. A "production build" that differs from the dev build is how
Stage 3 turns into a debugging session.

### 3.4 Scheduled work is safe at N > 1

Today nothing runs on a timer inside the app (the backup is a systemd unit, puzzle
scheduling is a manual CLI). **Keep it that way**, and if a `@Scheduled` job ever becomes
necessary, it must either be idempotent under concurrent execution or take a Postgres
advisory lock first. A cron job that quietly runs four times is the classic first bug of a
multi-replica deployment.

### 3.5 Writes are idempotent

`unique (player_id, puzzle_id)` already makes a duplicate submit a no-op that returns the
existing play. Behind a load balancer with client retries, this stops being a nicety and
starts being the thing that prevents double-counted stats.

### 3.6 Graceful shutdown

`server.shutdown=graceful` with a 30-second drain, and a readiness probe that fails
*before* the app stops accepting work. Without it, rolling deploys and autoscaling both
drop in-flight submits — and a dropped submit at second 59 of a round is the single most
infuriating bug this game can have.

### 3.7 Read-your-writes is never assumed away

Submit writes, then results reads. The moment a read replica exists (Stage 4), that read
must still hit the primary or a player will submit and be told they haven't played. Route
reads through a marker interface (`@Transactional(readOnly = true)`) from the start so the
routing decision has somewhere to attach — and keep the post-submit read on the primary.

### 3.8 The origin is replaceable

Cloudflare already fronts everything, so clients never learn the origin's address. Changing
the origin from a Lightsail IP to an ALB hostname is a DNS record. **Never** hardcode the
origin anywhere in the client, and never let a bare IP leak into a config, an email
template, or a CORS rule.

### 3.9 Lightsail is not a trap

Worth knowing before it's urgent: Lightsail instances can be **exported to EC2 AMIs**, and
Lightsail supports **VPC peering** with the main AWS VPC — so an RDS instance can be reached
from a Lightsail box during a Stage 2 migration without a public endpoint. Verify both
during M8 rather than discovering them under pressure.

---

## 4. The real bottleneck (it isn't the server)

Adding servers is the easy part. Here is the part that gets worse when you add servers.

### 4.1 Hot aggregate rows

Every submit does this:

```sql
update letter_puzzle_stats set plays = plays + 1, ... where letter_puzzle_id = ?;
```

There is **exactly one such row per puzzle per day**, and every player that day contends for
it. Row-level locks serialise those updates, so this is a hard ceiling that more application
replicas make *worse*, not better — more concurrency, same lock. The word tally table has
the same shape, concentrated on whichever words are popular.

Contended single-row updates in Postgres realistically sustain somewhere in the high
hundreds to low thousands per second. Comparing that to §1: fine through 250k DAU, the
binding constraint somewhere approaching 1M.

**Don't build the fix now — build the seam now.** All aggregate updates go through one
service method, `PuzzleStatsWriter`, with a single implementation. When it's needed, the fix
is swapped in behind that interface with no caller changes. The options, cheapest first:

1. **Sharded counters.** `letter_puzzle_stats_shard (puzzle_id, shard_no, ...)` with
   `shard_no = random(0, 15)`, summed on read. Cuts contention 16×, costs one `SUM` per
   results read (which is cached anyway). This is almost certainly the answer.
2. **Batched async aggregation.** Write plays synchronously, fold them into aggregates every
   few seconds. Adds staleness and a moving part.
3. **Nothing.** Measure first. `db.slow` events on that statement ([07](./07-LOGGING-AND-MONITORING.md) §6)
   are the signal, and they'll appear long before anything breaks.

### 4.2 Results are the same for everyone — cache them

This is the highest-leverage optimisation available and it should shape the API *now*,
because retrofitting it means changing a response shape.

A results payload is one big block identical for every player (crowd stats, the nine, the
word list) plus a tiny personal block. So split it:

```
GET /api/v1/letters/{puzzleId}/results/crowd    → identical for all; Cache-Control: public
GET /api/v1/letters/{puzzleId}/results/me       → tiny; private, no-store
```

The crowd payload for a *past* puzzle is immutable — cache it at the CDN edge effectively
forever, and it never touches our origin again. For *today's* puzzle it changes slowly, so
`public, max-age=30, stale-while-revalidate=120` absorbs the entire post-drop burst at
Cloudflare. The word list, which is the largest thing we serve, becomes free.

Keep the access check on `/me` (which is where the authorisation gate belongs anyway) and
have the client refuse to render crowd data without it — the crowd blob contains no
per-player data, so caching it publicly is safe, but a player shouldn't see it before
submitting. Gate `/crowd` on the same check for defence in depth; it only costs us edge
caching on *today's* puzzle, which is the small half of the win.

### 4.3 Puzzle content is immutable — cache it in the JVM

Letter sets, word lists, and number sets never change once generated. Load them into an
in-process cache (a plain `Map`, or Caffeine with a size bound) at startup. This removes
essentially all read load for validation. It's also why §3.2's "no shared in-memory state"
rule is about *mutable* state — an immutable content cache is fine at any replica count.

---

## 5. Cutover runbooks

### Stage 1 — vertical (≈15 minutes, no code change)

1. Snapshot the instance.
2. Create a larger bundle from the snapshot.
3. Attach the static IP to the new instance.
4. Verify health, then delete the old instance.

Rollback: reattach the IP to the old instance. Keep it for 24 hours.

### Stage 2 — database to RDS (one ~20-minute window)

1. Provision RDS `t4g.small` Postgres in a private subnet; peer the Lightsail VPC.
2. Enable logical replication from the container Postgres and let it catch up.
3. Put the app in maintenance mode (Cloudflare page rule).
4. Verify replication lag is zero; promote RDS.
5. Change `DB_URL`, restart, verify.
6. Exit maintenance.

Rollback: point `DB_URL` back at the container. Practise this once in staging.
**Gain:** managed backups and point-in-time recovery, which is worth the $12 on its own
merits once there are real players.

### Stage 3 — to ECS Fargate (a day, if §3 held)

1. `infra/stage3/` Terraform: VPC, ALB, ECS cluster, service with `desiredCount = 2`, target
   group, ACM cert. **Public subnets with `assignPublicIp` — no NAT Gateway** (the $32/month
   trap from [04-INFRASTRUCTURE](./04-INFRASTRUCTURE.md) §1); egress is only for image pulls
   and one optional API call.
2. Deploy the *same image*, pointed at the same RDS.
3. Bring it up alongside Lightsail. Both are live; nothing is serving it yet.
4. Shift Cloudflare's origin to the ALB. Watch error rate and p99.
5. Leave Lightsail running for 48 hours as a rollback target, then delete.

Rollback at any point: change the Cloudflare origin back. Under a minute.

**The whole reason this is a day and not a month is §3.** If sessions were server-side, or
rate limits were correctness-critical in memory, or a `@Scheduled` job assumed a single
instance, each becomes its own project — discovered under load.

---

## 6. Triggers

Scale on measurements, not anxiety. Every trigger below maps to a metric already defined in
[07-LOGGING-AND-MONITORING](./07-LOGGING-AND-MONITORING.md) §8.

| Signal | Threshold | Action |
|---|---|---|
| CPU sustained | > 60% for 3 days at peak | Stage 1 |
| Memory pressure / GC | Old-gen collections rising, heap > 75% | Stage 1 |
| Disk | < 30% free | Stage 1 or Stage 2 |
| `db.slow` on the aggregate update | > 10/min at peak | §4.1 sharded counters |
| p99 submit latency | > 500 ms for 3 days | Investigate before scaling |
| Deploy downtime becomes unacceptable | Judgement | Stage 3 |
| Backup/recovery risk becomes unacceptable | Judgement | Stage 2 |
| Origin bandwidth | Approaching the bundle's 3 TB | §4.2 caching first, *then* infrastructure |

Note the ordering bias: **caching and query fixes come before infrastructure.** §4.2 alone
is worth more than a stage of vertical scaling and costs nothing per month.

---

## 7. Keeping the option alive

An untested option is a hypothesis, exactly like an untested backup. Two cheap habits keep
this document true instead of aspirational:

1. **CI runs the app with two replicas.** A compose profile with `--scale api=2` behind a
   tiny nginx, running the full Playwright suite. This catches every §3 violation the day it
   lands rather than the day it matters. It is the single highest-value item here.
2. **Rehearse Stage 2 once, in staging, before it's needed.** It's the migration with a
   maintenance window and real data, so it's the one worth having done before.

Add to the definition of done: **any new shared mutable state, any `@Scheduled` method, and
any local filesystem write is a design change** — raise it, don't just add it. Those three
are how the option dies quietly.

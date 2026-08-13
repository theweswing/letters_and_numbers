# 03 — Roadmap

All four scope areas (core play, identity/streaks, archive, sharing/challenges) are in
scope for v1. This document slices them into milestones ordered by **risk first, then
dependency**, so the scariest unknowns are resolved while the project is still cheap to
redirect.

Each milestone is sized to be completable by one agent in one focused session, ends with
something demonstrable, and has explicit acceptance criteria. **A milestone is not done
until its acceptance criteria pass in CI.**

```
M0 Foundations
   └─ M1 Content pipeline ◀── highest risk, do it first
        └─ M2 Core API + identity
             ├─ M3 Frontend core loop
             │    └─ M4 Results & stats
             │         ├─ M5 Streaks, history, accounts
             │         │    └─ M6 Archive
             │         └─ M7 Sharing & challenges
             └─ M8 Deploy (can start in parallel after M2)
                  └─ M9 Polish & launch readiness
```

---

## M0 — Foundations

**Goal:** an empty but correct skeleton that builds, tests, and runs locally in one command.

### Step 0 — Quarantine the prototype. Do this first, in its own commit.

The 2022 Rails + React code is **reference material only**. It does not build, does not
deploy, and is excluded from every tool in the repository. Move it to `legacy/` and wire up
the exclusions *before* writing any scaffolding — otherwise every glob, lint config, CI
path filter, and Dependabot target gets retrofitted one annoyance at a time, and the new
tree is never actually clean.

Exact commands, deletions, and the full exclusion table are in
[05-PROTOTYPE-NOTES](./05-PROTOTYPE-NOTES.md) §4. In short: `git mv` the Rails app,
`client/`, the generator scripts and the OED text into `legacy/`; **delete**
`config/credentials.yml.enc` and the tracked `node_modules/`; add `legacy/` to
`.dockerignore`, the linters, the CI path filters, Dependabot, and the vulnerability
scanners; write `legacy/README.md`. Gitleaks is the one scanner that keeps scanning it.

### Then the skeleton

- Parent POM (Java 21) with `core`, `generator`, `api` modules; dependency management centralised.
- `frontend/` scaffolded with Vite + React 19 + TS + Tailwind v4.
- `docker-compose.yml`: Postgres 16, api, frontend dev server.
- Flyway wired; `V1__baseline.sql` creating the content and player tables from
  [01-ARCHITECTURE](./01-ARCHITECTURE.md) §3.
- GitHub Actions: build + test both stacks on PR; Testcontainers working in CI.
- Spotless (backend) and Biome or ESLint + Prettier (frontend), enforced in CI.
- **Logging skeleton** ([07](./07-LOGGING-AND-MONITORING.md)): JSON encoder, trace filter,
  `request.start`/`request.end` pair, MDC fields, masking converter.
- **Security scaffolding** ([06](./06-SECURITY.md)): gitleaks, Semgrep, Dependency-Check,
  and Trivy wired into CI; SHA-pinned Actions; `SECURITY.md` published.
- **Two-replica CI profile** ([09](./09-SCALING.md) §7): a compose profile running
  `--scale api=2` behind a tiny nginx. Empty now, but it must exist from day one — it is
  what stops the statelessness invariants from rotting.
- `README.md` rewritten from scratch: how to run it, nothing else. (The prototype's README
  moves to `legacy/README-original.md`.)

**Done when:**

- [ ] `docker compose up` serves a health check at `/api/v1/actuator/health` and a blank
      React page.
- [ ] `./mvnw verify` and `npm test` pass in CI on a clean checkout.
- [ ] **Nothing under `legacy/` is built, linted, scanned, or shipped.** Verify concretely:
      it appears in no build output, no Docker image layer, no lint report, and no
      Dependabot PR. A grep for `legacy` in the CI logs should find only the exclusions.
- [ ] No secrets and no `node_modules` are tracked anywhere in the tree.

---

## M1 — Content pipeline  ⚠️ highest risk, build first

**Goal:** thousands of validated puzzles sitting in the database.

Follow [02-CONTENT-GENERATION](./02-CONTENT-GENERATION.md) closely; it has verified numbers
to check against.

- `core.letters`: signature index, sub-multiset enumeration, word validation.
- `core.numbers`: subset-DP solver, step replayer, expression-tree canonicaliser.
- `generator`: `letters`, `numbers`, `schedule`, `verify` subcommands; deterministic given `--seed`.
- ENABLE + commonality lists vendored with recorded checksums.
- Seed loader populating `letter_set`, `letter_set_word`, `number_set`, and 730 days of
  `letter_puzzle` / `number_puzzle`.

**Acceptance criteria**

- [ ] Letter pipeline reproduces the §6 counts within ±2%: 23,396 candidates → 16,240 →
      14,695 → 12,688 → ~1,526.
- [ ] Property test: every generated letter set has ≥1 word at each length 2–9.
- [ ] Property test: every generated number set is solvable, `minSteps ≥ 3`, and the stored
      `referenceSolution` replays to exactly the target.
- [ ] Solver produces the known-correct answer for a set of hand-checked *Countdown* puzzles.
- [ ] Step replayer rejects: reusing a tile, non-exact division, non-positive subtraction,
      referencing an intermediate that doesn't exist yet, and empty step lists.
- [ ] `generator verify` runs clean and is a CI job.
- [ ] Rerunning with the same `--seed` produces byte-identical output.

---

## M2 — Core API and anonymous identity

**Goal:** both games fully playable over HTTP with curl. No UI.

- Anonymous player minting, `ln_player` cookie (signed, HttpOnly, Secure, SameSite=Lax),
  `POST /session`, `GET /me`.
- `PuzzleClock` resolving "today" in `America/New_York`, plus `nextDropInstant()`.
- `GET /puzzles/today` (metadata only — assert no tiles leak).
- `start` / `submit` for both games, with server-authoritative timing.
- Scoring for both games, delegating to `core`. Numbers stores `raw_differential` and a
  score capped at 10.
- Aggregate tables updated transactionally on submit.
- Problem+JSON error handling with the stable codes from
  [01-ARCHITECTURE](./01-ARCHITECTURE.md) §4.4.
- Rate limiting behind a `RateLimiter` interface (in-memory impl); Origin check filter;
  security headers; graceful shutdown with a 30s drain.
- All aggregate writes routed through a single `PuzzleStatsWriter`
  ([09](./09-SCALING.md) §4.1).
- `tx.begin`/`tx.commit` logging and DB timing capture
  ([07](./07-LOGGING-AND-MONITORING.md) §4.2, §6).
- springdoc-openapi publishing a spec.

**Acceptance criteria**

- [ ] A full round of each game can be played with curl: session → today → start → submit.
- [ ] Second `start` for the same (player, puzzle) returns the **original** `startedAt`.
- [ ] Submit after `deadline + 3s` is rejected **and closes the round at score 0**.
- [ ] Second submit returns the existing play; no duplicate row (unique constraint holds).
- [ ] No response before submission contains any solution, word list, or the set's nine.
      Assert this with an explicit test, not by inspection.
- [ ] Aggregates match a brute-force recount over `letter_play` in an integration test.
- [ ] ArchUnit: `core` has no Spring or JPA on its classpath.
- [ ] `PuzzleClock` returns the right date either side of 00:00 Eastern, on both DST
      transition days, with the container's default zone set to UTC.
- [ ] Numbers score is `min(rawDifferential, 10)`; both values are persisted and returned.
- [ ] Player A cannot read player B's data through any endpoint
      ([06](./06-SECURITY.md) §3).
- [ ] Every request emits a matched `request.start` / `request.end` with DB timings, and
      the log-scanning test finds no PII ([07](./07-LOGGING-AND-MONITORING.md) §11).
- [ ] **The full suite passes against two replicas** (`--scale api=2`), with requests in a
      single round deliberately landing on different instances.
- [ ] Graceful shutdown drains in-flight submits; readiness fails before the app stops
      accepting work.

---

## M3 — Frontend core loop

**Goal:** both games playable in a browser, end to end.

- **Pick a design direction** from [08-DESIGN](./08-DESIGN.md) and turn its custom
  properties into the Tailwind theme. Do this first — retrofitting a look is worse than
  building to one.
- Router, layout, `useRound` hook implementing the state machine
  ([01-ARCHITECTURE](./01-ARCHITECTURE.md) §7.2).
- Letters: tile pool, click + keyboard entry sharing one reducer, backspace, clear,
  submit, lock-in.
- Numbers: tile pool, operand selection, step list, derived tiles, undo, reset, submit.
- Server-offset countdown; correct behaviour when the tab is backgrounded.
- Generated OpenAPI TS client + TanStack Query hooks.

**Acceptance criteria**

- [ ] Typing `DARKENS` and clicking the same tiles produce identical state.
- [ ] Duplicate letters resolve to distinct tiles when typed.
- [ ] Countdown stays accurate after backgrounding the tab for 20 s.
- [ ] Numbers undo restores the exact prior state, including tile availability, at any depth.
- [ ] Reducers have exhaustive unit tests.
- [ ] Both light and dark mode are implemented and correct on every screen.
- [ ] The three round API calls share one `traceId`
      ([07](./07-LOGGING-AND-MONITORING.md) §2.1).
- [ ] Playwright: play both games start to finish, and assert no solution strings appear in
      any network response before submit.

---

## M4 — Results and stats

**Goal:** the payoff moment. This is the screen that makes the game shareable.

- Results split into `/results/crowd` (identical for everyone, cacheable) and `/results/me`
  (tiny, private), both 403-until-submitted. Do this now, not later — it is a response-shape
  change once clients depend on it ([09](./09-SCALING.md) §4.2).
- In-process cache for immutable puzzle content ([09](./09-SCALING.md) §4.3).
- Letters results: your word + score, average, score histogram, top 10 words, your word's
  percentage, percentile, the nine, browsable words-by-length.
- Numbers results: your capped score **and** raw differential, percent solved, average
  score, most common canonical solutions, reference solution.
- Charts (lightweight — Recharts or hand-rolled SVG; do **not** bring back Chart.js + MUI).
- Results are cacheable: `Cache-Control: private, max-age=30`.

**Acceptance criteria**

- [ ] Both `/results/crowd` and `/results/me` return 403 with `RESULTS_LOCKED` before
      submission.
- [ ] Stats are read with ≤3 queries regardless of player count — assert the `dbQueries`
      field from [07](./07-LOGGING-AND-MONITORING.md) §6.2, don't just eyeball it.
- [ ] Percentages sum correctly and handle the first-player-of-the-day case (n=1) without
      dividing by zero or claiming "100% of players played your word" in a misleading way.
- [ ] Words-by-length list is virtualised or paginated — some sets have 400+ words.
- [ ] `/results/crowd` carries correct `Cache-Control` and contains **no per-player data**;
      `/results/me` is `private, no-store`.

---

## M5 — Accounts, streaks, history

- `POST /auth/register` claiming the current anonymous player; login; logout.
- Player merge on login, with the conflict rule from
  [01-ARCHITECTURE](./01-ARCHITECTURE.md) §5.
- Streak computation per game on daily submits only.
- `/me` page: streaks, history, personal distribution, play count.

**Acceptance criteria**

- [ ] Registering preserves every existing anonymous play and streak.
- [ ] Logging in on a second device merges history without duplicating plays.
- [ ] Streak table transitions correctly across: consecutive days, a skipped day, a day
      played only in archive mode, the Eastern midnight boundary, and **both DST transition
      days** (the 23-hour and 25-hour days). Test each explicitly.
- [ ] Archive plays never advance a streak.
- [ ] Password hashing is bcrypt cost 12; breached-password check rejects known-leaked
      passwords; login rate limits fire ([06](./06-SECURITY.md) §2).
- [ ] Login and registration are response- and timing-neutral for unknown emails.
- [ ] Every §7 security event in [07](./07-LOGGING-AND-MONITORING.md) fires, carrying
      `emailHash` and `ipHash` — never the email or the IP.

---

## M6 — Archive

- `GET /archive` with keyset pagination and per-player played/unplayed flags.
- Archive route and puzzle-by-date play, reusing the M3 components unchanged.
- Archive rounds are marked `mode = ARCHIVE`; identical timer and validation rules.

**Acceptance criteria**

- [ ] An already-played puzzle cannot be replayed — it links straight to results.
- [ ] A future-dated puzzle returns `PUZZLE_NOT_AVAILABLE`, not tiles. Test this
      specifically; it is the obvious way to leak tomorrow's puzzle.
- [ ] Archive results show the same crowd stats as the daily view.

---

## M7 — Sharing and challenges

- Shareable result text (emoji grid, Wordle-style), `navigator.share` with clipboard
  fallback. **Must not spoil the answer.**
- OG image endpoint or static per-day card for link previews.
- Challenge submission from the results screen for a rejected word.
- A minimal admin review surface — an authenticated JSON endpoint plus a CLI is enough;
  do not build an admin SPA.

**Acceptance criteria**

- [ ] Share text contains score and puzzle number, never the word or the solution.
- [ ] One challenge per play, enforced by the unique constraint.
- [ ] Approving a challenge adds the word to `letter_set_word` for future plays and corrects
      the challenger's score. Confirm the historical-aggregates question in
      [00-OVERVIEW](./00-OVERVIEW.md) §5.3 before implementing.

---

## M8 — Deployment

Can begin in parallel once M2 is stable. See [04-INFRASTRUCTURE](./04-INFRASTRUCTURE.md).

- Terraform for Lightsail instance, static IP, DNS, Cloudflare.
- Multi-stage Docker build; ARM64 image (Graviton).
- `docker-compose.prod.yml`: Caddy + api + Postgres.
- Nightly `pg_dump` to S3 with lifecycle expiry; **restore tested, not just written**.
- GitHub Actions deploy on tag, authenticating via OIDC.
- AWS Budgets alarm at $20/month.
- Host hardening and origin firewall restricted to Cloudflare ranges
  ([06](./06-SECURITY.md) §11).
- Prometheus scrape + the alert set in [07](./07-LOGGING-AND-MONITORING.md) §8.2,
  including `puzzles_scheduled_ahead`.

**Acceptance criteria**

- [ ] `terraform apply` from zero produces a working environment.
- [ ] A backup has been restored into a scratch database and verified.
- [ ] TLS A-grade; every header in [06](./06-SECURITY.md) §6 present, CSP with no
      `unsafe-inline`.
- [ ] Origin is unreachable except via Cloudflare.
- [ ] Estimated monthly cost documented and under $20.

---

## M9 — Polish and launch readiness

- Accessibility: keyboard-only play for both games, ARIA live regions announcing the timer
  at 30/10/5 s, ≥44px tap targets, `prefers-reduced-motion`, contrast audit.
- Mobile layout for both boards; the Numbers step builder is the hard one on a small screen.
- PWA manifest + service worker for shell caching (this covers most of the "maybe an app"
  requirement without an app).
- Rules/how-to-play screens, first-run tutorial.
- Empty, error, and offline states; error state surfaces `X-Trace-Id`.
- `DELETE /me` and `GET /me/export` ([06](./06-SECURITY.md) §12).
- Privacy policy and `SECURITY.md` finalised.
- Load test: 500 concurrent submits at the top of the hour.
- Full security pass: OWASP ZAP baseline, header audit, and the
  [06](./06-SECURITY.md) §13 checklist green.

**Acceptance criteria**

- [ ] Lighthouse ≥ 90 on performance, accessibility, and best practices.
- [ ] Both games completable with keyboard only, verified with a screen reader.
- [ ] Load test passes with p99 submit latency < 500 ms.
- [ ] ≥ 90 days of puzzles scheduled ahead, with the alert wired.
- [ ] The Stage 2 cutover ([09](./09-SCALING.md) §5) has been rehearsed once in staging, so
      the migration with a maintenance window and real data isn't first attempted in anger.

---

## Sequencing notes for agents

- **Do not start M3 before M1 is verified.** Building UI against stubbed puzzles feels
  productive and then costs a rewrite when the real content shape lands.
- M4 depends on M2's aggregate tables being correct. If aggregates were skipped in M2,
  fix them in M2 rather than computing stats on read in M4.
- M8 can and should start early — deploying a nearly-empty app once is far easier than
  deploying a finished one for the first time.
- When a milestone reveals that a decision in [00-OVERVIEW](./00-OVERVIEW.md) §4 is wrong,
  stop and raise it. Don't quietly diverge; other agents are reading those decisions as
  settled.

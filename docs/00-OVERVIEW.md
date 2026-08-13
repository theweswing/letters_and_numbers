# 00 — Overview, Rules, and Locked Decisions

> **Read this first.** Every other document assumes the rules and decisions below.

## 1. What we are building

A daily browser game in the spirit of the British game show *Countdown*, structured like Wordle:
one puzzle per game per day, everyone gets the same puzzle, results are comparative and shareable.

Two games:

| | **Letters** | **Numbers** |
|---|---|---|
| Prompt | 9 letter tiles | 6 number tiles + a target |
| Time limit | 60 seconds | 60 seconds |
| Goal | Longest valid dictionary word | Reach the target exactly |
| Score | Word length (higher is better, max 9) | `min(\|result − target\|, 10)` (**lower** is better, 0 is perfect) |
| Guarantee | A 9-letter word always exists, and at least one word of every length 2–8 | An exact solution always exists |

The two games score in opposite directions on purpose. Do not "normalise" them; the
golf-score framing of Numbers is part of its character. Never display a combined score.

## 2. Exact rules

### 2.1 Letters

- The player is shown 9 letters, revealed all at once.
- Each tile may be used **at most once**. Duplicate letters in the set are independent tiles.
- Input is via clicking tiles **or** typing; the two must stay in sync against a shared tile pool.
- The player may submit repeatedly during the round. **The last submission before time
  expires is the one that counts.**
- Locking in a submission ends the round early for that player.
- A word is valid iff it appears in the precomputed word list for that letter set
  (see [02-CONTENT-GENERATION](./02-CONTENT-GENERATION.md)). Invalid or blank ⇒ score 0.
- After the round: reveal the player's score, the day's average, the score distribution,
  the most common words played, what percentage of players played the player's exact word,
  the nine-letter word, and a browsable list of every valid word grouped by length.

### 2.2 Numbers

- Tiles: **2 large + 4 small** is the default shape.
  - Large ∈ {25, 50, 75, 100}, **no repeats within a set**.
  - Small ∈ 1–10, each value may appear **at most twice** within a set.
  - The number of large tiles is a configurable, weighted parameter (0–4) so we can vary
    difficulty later. v1 ships weighted heavily toward 2.
- Target ∈ 101–999.
- The player builds the answer as a sequence of **steps**. Each step is
  `operand₁ op operand₂ → result`. The result becomes a new tile available to later steps.
- Constraints on every step (classic *Countdown* rules):
  - Each operand must be an unused original tile or an unused intermediate result.
  - Subtraction must produce a **positive** number (no zero, no negatives).
  - Division must be **exact** (no remainders, no fractions).
  - Intermediate results must be positive integers throughout.
- **Score = `min(|final result − target|, 10)`.** Exact ⇒ 0. Anything 10 or more away ⇒ 10.
  The real goal is getting into single digits; past that, a miss is a miss.
- The **raw differential is stored and displayed** alongside the score
  (*"You were 47 away — scored 10"*), so the player still gets honest feedback while the
  scored value stays in a tight, comparable range.
- The player may submit a non-exact answer and still score. If time expires without a
  submission, the closest value the player has produced is scored (matching the prototype's
  "submit tracks closest" behaviour, which was the right instinct). Producing nothing ⇒ 10.
- After the round: reveal the player's differential, the percentage of players who solved it
  exactly, the average differential, the most common solution shapes, and a reference solution.

### 2.3 Daily cadence, streaks, archive

- One Letters puzzle and one Numbers puzzle per calendar day.
- **The puzzle day boundary is 00:00 US Eastern (`America/New_York`).** A puzzle's
  `puzzle_date` is the calendar date *in that zone*; "today" is computed server-side as
  `LocalDate.now(ZoneId.of("America/New_York"))`. Every player worldwide gets the same
  puzzle at the same instant — the zone defines the boundary, not the player's location.

  Consequences to handle explicitly, because each is a bug waiting to happen:
  - The drop time in UTC **shifts with daylight saving** — 05:00 UTC in winter (EST),
    04:00 UTC in summer (EDT). Never hardcode an offset; always resolve through the
    `ZoneId`.
  - Timestamps are still stored as `timestamptz` in UTC. Only the *date derivation* uses
    the Eastern zone.
  - Streak continuity is evaluated on consecutive Eastern dates, so the DST transition days
    (23-hour and 25-hour days) must not break a streak. Test both explicitly.
  - The "next puzzle in HH:MM:SS" countdown is computed from a server-provided next-drop
    instant, not from the browser's midnight.
- **Streaks** advance only by playing a puzzle on its own release day. Archive plays are
  recorded in history and count toward global stats, but never toward a streak.
- Streaks are tracked **per game** (a Letters streak and a Numbers streak), not combined.
- A player may play any past puzzle they have not already played. Once played, a puzzle is
  closed for that player forever — no replays, no score improvement.

## 3. Identity model

Registration is **never required to play**. The progression is:

1. First visit ⇒ the server mints an anonymous `player` record and sets a long-lived cookie.
   The player has full history, stats, and streaks immediately.
2. At any point the player may **claim** that anonymous player by registering an email +
   password. This attaches an `account` to the existing `player` row — no data migration,
   no separate identity. This is exactly the shape of the prototype's `User` / `Profile`
   split and it was a good call; we keep it.
3. Logging in on a second device adopts the account's `player` id. If that device already
   had an anonymous player with history, we merge non-conflicting plays and prefer the
   account's play where both exist for the same puzzle.

## 4. Locked decisions

These are settled. An agent should not relitigate them without an explicit instruction.

| Area | Decision | Why |
|---|---|---|
| Backend language | **Java 21** (LTS) | Virtual threads, records, pattern matching, sealed types |
| Backend framework | **Spring Boot 3.3+**, Spring MVC (not WebFlux) | Virtual threads give the concurrency without reactive complexity |
| Build | **Maven**, multi-module | Requested |
| Database | **PostgreSQL 16** | Arrays, JSONB, and upserts all used by the design |
| Migrations | **Flyway** | Plain SQL, reviewable, no magic |
| Frontend | **React 19 + TypeScript + Vite** | Existing React components can be ported rather than rewritten |
| Styling | **Tailwind CSS v4** | Replaces MUI; far smaller bundle, no theme-provider ceremony |
| Server state | **TanStack Query** | Caching and retry for a flaky-mobile audience |
| Game state | **`useReducer` state machine** per game | The round is a genuine state machine; see [01-ARCHITECTURE](./01-ARCHITECTURE.md) §7 |
| Word list | **ENABLE** (public domain, ~173k words) for validation | No licensing risk, offline, deterministic |
| Nine-word gating | Gated on a common-word list so the reveal is satisfying | Validated: yields 4+ years of puzzles |
| Puzzle content | **Precomputed offline**, seeded into the DB | Zero runtime CPU cost, which is the whole cost story |
| Hosting | **Lightsail + Cloudflare**, scale path to ECS | ~$13/mo; see [04-INFRASTRUCTURE](./04-INFRASTRUCTURE.md) |
| Puzzle boundary | **00:00 `America/New_York`**, DST-aware | Puzzle lands at a sane hour for the primary audience |
| Numbers scoring | **Capped at 10** | Keeps scores in a comparable range; makes "single digits" the goal |
| Timer authority | **Server-authoritative** | The prototype's client-only timer was trivially cheatable |
| Solution delivery | Solutions are **never sent to the client before submission** | Same reason |

## 5. Open questions

Flag these to Wes rather than guessing.

1. **Non-US players and the Eastern boundary.** A fixed Eastern boundary means the puzzle
   drops at 05:00 for a UK player and lunchtime for an Australian one. Acceptable for v1
   (the audience is US), but if the game travels, the fix is a per-player timezone on the
   `player` row with changes rate-limited to once per 30 days so it can't be used to farm
   extra streak days. The `player.timezone` column exists for this; it is unused in v1.
2. **Challenge outcomes.** When a challenged word is approved, does the challenger's score
   get retroactively corrected, and do that day's aggregate stats get recomputed? Cheapest
   answer: approved words are added to the set's word list for *future* plays only, and the
   challenger gets their corrected score, but historical aggregates are left alone.
4. **Difficulty curve.** Should puzzle difficulty vary by day of week (easy Monday, hard
   Saturday, à la crosswords)? The generator computes a difficulty score either way, so this
   is purely a scheduling decision and can be made late.
5. **Mobile app.** The plan keeps the API strictly client-agnostic and ships a PWA, which
   covers most of the "maybe an app" need. A native wrapper is out of scope for v1.

## 6. Glossary

Used consistently across code and docs. Notably, **"game" is retired** — the prototype used
it for both the concept and the daily instance, which caused real confusion.

| Term | Meaning |
|---|---|
| **Game** | One of the two game *types*: `LETTERS` or `NUMBERS`. Never a daily instance. |
| **Set** | The reusable content: a letter set (9 letters + all its valid words) or a number set (6 tiles + target + solution data). Date-independent. |
| **Puzzle** | A set scheduled to a specific date. `puzzle #412 = letter set #8831 on 2026-09-04`. |
| **Round** | One player's single attempt at one puzzle, from `start` to `submit`. |
| **Play** | The persisted record of a completed round. |
| **Tile** | One letter or one number available to the player. |
| **Signature** | A word's letters sorted alphabetically (`darkens` → `adeknrs`). The join key for the whole letter pipeline. |
| **The nine** | The 9-letter word guaranteed to exist for a letter set. |

## 7. Non-goals for v1

- Multiplayer / head-to-head / live rooms.
- Leaderboards with global rankings (invites cheating pressure; stats are comparative, not competitive).
- Monetisation of any kind.
- Internationalisation. English only.
- Native mobile apps.

# 05 — Prototype Notes: What to Keep, What Broke, What It Taught Us

The 2022 Rails + React prototype (`legacy/` after M0) got two games playable and reached a
real results screen. That is further than most side projects get, and the design instincts
in it are mostly good. This document separates the instincts worth carrying forward from the
implementation details that should not be.

Read this before designing anything; several bugs below are the kind that get
re-implemented by anyone porting the code faithfully.

---

## 1. Ideas worth keeping

| From the prototype | Why it was right |
|---|---|
| `User` (anonymous) + `Profile` (optional credentials) as separate tables | Exactly the right identity shape — play first, register later, no data migration on registration. Carried forward as `player` + `account`. |
| Precomputing all valid words per letter set into a `letter_solutions` table | Validation becomes a hash lookup at runtime. This is why the app can run on a $12 box. |
| Generating the number target *forward* from tiles | Guarantees solvability by construction. We replace the method (with a solver) but keep the guarantee. |
| Weighting `×` and `÷` more heavily than `+` and `−` | Right instinct — multiplicative solutions are more satisfying. We express it better by weighting *target selection*, not the operand pool. |
| Requiring ≥ 3 operations | Right instinct; the implementation couldn't actually verify it. The subset DP can. |
| A challenge/appeal system for rejected words | Genuinely thoughtful. Any word-validation dictionary will be wrong sometimes, and giving players a channel converts frustration into data. |
| "Submit tracks closest" (final commit, `9e6b12f`) | The correct scoring behaviour for Numbers when time expires. |
| Golf scoring for Numbers, length scoring for Letters | Distinct, memorable, and true to the source material. |

---

## 2. Bugs found

Catalogued with file references, both to avoid re-implementing them and because several
point at design lessons.

### 2.1 Content generation

**`word_includes_letters?` uses equality where it needs `>=`** — `set_spawner.rb`

```ruby
if letters.count(given_letter) == word.count(given_letter)
```

This asks "does the set contain *exactly* as many of this letter as the word does," but the
question is "*at least* as many." So for the set `AAB`, the word `AB` is rejected — the set
has two `A`s, the word has one, `2 == 1` is false. Every generated set was filtered through
this predicate, so the word lists were wrong in a way that would have been very hard to
notice: they contained too few words, not obviously wrong ones.

**`find_all_letter_sets` is O(n²) over the dictionary** — `set_spawner.rb`

For each of ~23k nine-letter words, it iterates the full list of eights, then sevens, then
sixes, and so on. This is the reason generation was slow enough to be painful. The
signature-index approach in [02-CONTENT-GENERATION](./02-CONTENT-GENERATION.md) §2 replaces
~105,000 comparisons per candidate with ≤512 hash lookups.

**`valid_answer?` — two bugs that make both filters no-ops** — `set_spawner.rb`

```ruby
string = number.to_s
ones_digit = string[2]                       # third CHARACTER, not the ones digit
if number >= 100 && number <= 999 && number % 5 != 0 &&
     set.include?(ones_digit) == false       # String vs Array<Integer> — always true
```

The intent (avoid targets whose ones digit is sitting in the tile set) was sound. Neither
condition ever did anything.

**`spawn_number_set` samples large tiles with replacement**

```ruby
given_big = @bigs.sample(1)[0]   # inside a loop, no removal
```

Can produce `[100, 100, 7, 4, 4, 9]`, violating the stated no-duplicate-larges rule.

**`require ‘date’` uses typographic quotes** — bottom of `set_spawner.rb`. Syntax error; the
file cannot be loaded as-is.

**`set_perfect_test.rb` calls a dictionary API once per word with `sleep(1)`**

At 170k words that is roughly two days of wall time to validate one list. This is the
strongest argument for the offline-list approach: validation must be a local, deterministic,
millisecond operation.

### 2.2 Schema and models

**`challenges.letter_result_id_id`** — `db/migrate/20220306214401_create_challenges.rb`

The migration declared `t.bigint :letter_result_id`, which Rails suffixed again, producing
`letter_result_id_id`. The model declares `belongs_to :letter_result`, which looks for
`letter_result_id`. The association never resolved. Use `t.references` / explicit foreign
keys; in the rewrite, Flyway SQL makes the column name unambiguous.

**`letter_results.score` is a `string`** — a numeric score stored as text, which is why the
React stats code does string-length arithmetic to bucket scores.

**No unique constraint on (user, game)** — nothing prevented a player submitting multiple
results for the same day, which corrupts every aggregate. The rewrite makes
`unique (player_id, puzzle_id)` load-bearing.

**No indexes beyond the automatic FK indexes**, and no constraint that a `letter_game`'s
date is unique.

### 2.3 Controllers and auth

**`SessionsController#login` cannot work** — it calls `User.find_by(username: ...)` and
`user&.authenticate(...)`, but `User` has neither a `username` column nor `has_secure_password`.
Those live on `Profile`. Login was never functional.

**`UsersController#update` is `user.User.find(params[:id])`** — a typo that would raise
`NameError` on any call.

**Authorisation is entirely disabled** — `before_action :authorize` is commented out in
`ApplicationController`, and every controller's `skip_before_action` line is commented out
too. Every endpoint was public, including `GET /users` returning all users.

**`UsersController#show` dereferences a possibly-nil user** — `User.find_by(id: cookies.signed[:user_id])`
then immediately `user.id`. `NoMethodError` for any visitor without the cookie.

**`SessionsController#save` writes game results into the session cookie**, keyed by date.
Client-controlled, size-limited, and unqueryable.

### 2.4 Frontend

**Solutions were fetched before the round ended.** `LetterStats.js` and the landing
components fetch `/letter_sets/:id/letter_solutions`. Any player with the network tab open
had the full answer list. This single issue is why
[01-ARCHITECTURE](./01-ARCHITECTURE.md) §4.1 exists as a hard rule.

**The timer is client-side only and drifts.** `NumbersGame.js`:

```js
let totalSeconds = 30
let timeInterval = setInterval(setTime, 1000)
```

Three problems: `setInterval` drifts and stops firing reliably when a mobile tab
backgrounds; the value is a closure variable a player can edit in the console; and it's
**30 seconds**, while Letters uses 60 and the spec says 60 for both. Derive the countdown
from a server deadline instead.

**`10000` is used as a sentinel for "time is up"** — `setSeconds(10000)`, then
`if (seconds == 10000)`. A state machine with named states removes this whole category of
bug.

**Stats are computed in the browser from every result row.** `LetterStats.js` fetches
`/letter_games/:id/letter_results` — every play by every player — then tallies in JS. At
5,000 daily players that is a multi-megabyte download per results view, and it leaks other
players' data. Aggregate on write instead
([01-ARCHITECTURE](./01-ARCHITECTURE.md) §3.5).

**Score bucketing by string length** — `tallyScoreSpread` does `if (key.length === 7)` over
answer strings. Works, but only because the score *is* the length; it breaks the moment
scoring changes and it silently miscounts the `overallAnswers` key it has to special-case.

**Mixed `==` and `===` throughout**, plus `console.log` left in production paths.

**`App.js` renders nothing but a NavBar until `/me` resolves** — a blank page on every cold
load, and `createUser` is called with the fetched user as an argument then immediately
checks `if (!userData)`, so the guard is inverted from the caller's intent.

---

## 3. Lessons that shaped the rewrite

1. **The client cannot be trusted with the clock or the answers.** Both games leaked in the
   prototype. This drives the `start`/`submit` round model and the results gating.
2. **Aggregate on write.** Every "show the crowd's stats" feature is a scaling trap if
   computed on read.
3. **Generation is an offline concern.** Puzzle content is static data. Treating it as such
   removes essentially all runtime CPU cost, which is what makes a $12/month box viable.
4. **Invert the search.** The letter-set problem looked like "sample and test" and is
   actually "enumerate and index." Worth remembering as a general instinct when a generator
   is slow.
5. **Let the database enforce invariants.** One attempt per player per puzzle, unique dates,
   unique letter sets, foreign keys — every one of these was violable in the prototype.
6. **Name things once.** "Game" meant both the game type and the daily instance, and the
   confusion shows up in the routes (`/letter_games/:id/letter_results` versus
   `/users/:id/letter_games`). Hence the glossary in
   [00-OVERVIEW](./00-OVERVIEW.md) §6.
7. **Pure functions are the testable part.** The solver, the validator, and the reducers are
   where the real logic lives. Keeping them free of framework and I/O
   (the `core` module, the frontend reducers) is what makes them cheap to test exhaustively.

---

## 4. Quarantining the legacy code

**The old code is reference material and nothing else.** None of it ships, none of it
builds, none of it is linted, scanned, or dependency-managed. It exists so an agent can read
how an interaction worked before rewriting it.

This is **the first task of M0**, before any scaffolding. Doing it first means every
subsequent tool, glob, and CI config is written against a clean tree, rather than being
retrofitted with exclusions one annoyance at a time.

### 4.1 The move

```bash
mkdir legacy

# Rails backend
git mv app bin config db lib public spec Rakefile config.ru \
       Gemfile Gemfile.lock Procfile Procfile.dev .rspec .ruby-version legacy/

# React frontend + the root package.json that only existed to serve it
git mv client package.json package-lock.json legacy/

# Standalone generator scripts and the dictionary they parsed
git mv set_spawner.rb set_dates.rb set_perfect_test.rb zalgorithms.rb \
       oxford_english_dictionary.txt legacy/

# Prototype-era docs
git mv README.md legacy/README-original.md
git mv CONTRIBUTING.md legacy/
```

### 4.2 Delete rather than move

- **`config/credentials.yml.enc`** — the matching `master.key` was gitignored and never
  committed, so the file is undecryptable and useless. Keeping it buys nothing and
  guarantees a permanent secret-scanner finding. Delete it, and follow
  [06-SECURITY](./06-SECURITY.md) §9: treat every secret that has ever been in this
  repository as public and regenerate it.
- **`node_modules/`** — `node_modules/.package-lock.json` is tracked, which it never should
  have been. `git rm -r --cached node_modules` and delete the directory.
- **`.DS_Store`, `log/`, `tmp/`** — noise. The last two contain only `.keep` files.

### 4.3 Exclusions — legacy is invisible to every tool

Each of these has a specific failure it prevents. Set them all in the same commit as the move.

| Where | Rule | Prevents |
|---|---|---|
| `.dockerignore` | `legacy/` | 4.5 MB of dead weight in every image layer |
| `.gitattributes` | `legacy/** linguist-vendored` | GitHub reporting the repo as a Ruby project |
| `pom.xml` | never list `legacy` in `<modules>` | — (it contains no Java; just don't add it) |
| Biome / ESLint | `legacy/` in `ignore` | Thousands of lint errors on code nobody will fix |
| Prettier / Spotless | `legacy/` excluded | Reformatting churn in diffs |
| CI build workflows | `paths-ignore: ['legacy/**']` | Burning Actions minutes on reference material |
| `.github/dependabot.yml` | target `/api`, `/frontend`, `/infra`, `/` only | A permanent stream of PRs bumping Rails 6 gems |
| Semgrep, Trivy, Dependency-Check | exclude `legacy/` | Alert fatigue from CVEs in code that never runs |
| Root `.gitignore` | add `.DS_Store`, `node_modules/`, `target/`, `dist/`, `.idea/`, `.env*` | The junk that got committed last time |

**One deliberate exception: gitleaks still scans everything, including history.** Secret
scanning is the one check where the legacy tree is exactly where you'd want to look. If a
historical finding becomes permanent noise, allowlist that specific commit hash with a
comment saying why — never disable the scanner.

### 4.4 Write `legacy/README.md`

A short file so nobody has to reconstruct this from git archaeology:

> This is the 2022 Rails + React prototype. **It does not build, does not deploy, and is
> excluded from every tool in this repository.** It exists only as reference for how the
> game felt and which interactions were already solved. Before reading any of it, read
> `docs/05-PROTOTYPE-NOTES.md` — several files here contain bugs that are easy to
> faithfully reproduce. Nothing in this directory should be imported, copied, or run.

### 4.5 What's actually worth reading in there

- `client/src/components/NumbersGame.js`, `NumOptions.js`, `CurrentStep.js` — the
  step-building interaction, which is the hardest UI in the project. The commit messages
  ("back one step arrow is a pain", "buttons are fixed and almost perfect") mark exactly
  where the difficulty was.
- `client/src/components/LetterStats.js` — the results screen's information architecture is
  good, even though its implementation is O(players) and must not be copied.
- `set_spawner.rb` — read §2.1 above first, then read it to understand what the generator
  was reaching for.

**There is no data to migrate.** The prototype never ran in production. Do not write
migration tooling, and do not port the Rails schema — the schema in
[01-ARCHITECTURE](./01-ARCHITECTURE.md) §3 is a deliberate redesign, not an evolution.

Do not build on `oxford_english_dictionary.txt`
([02-CONTENT-GENERATION](./02-CONTENT-GENERATION.md) §5).

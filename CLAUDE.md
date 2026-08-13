# Letters & Numbers — Agent Working Agreement

A daily browser game (two games: **Letters** and **Numbers**) modelled on the game show
*Countdown*. Java 21 / Spring Boot / Maven backend, React + TypeScript + Vite frontend,
PostgreSQL, deployed to AWS Lightsail.

This file tells you how to work on this repo. The design lives in `docs/`.

---

## Start here

| Read | When |
|---|---|
| [`docs/00-OVERVIEW.md`](docs/00-OVERVIEW.md) | **Always.** Rules, glossary, locked decisions, open questions. |
| [`docs/01-ARCHITECTURE.md`](docs/01-ARCHITECTURE.md) | Any backend or frontend structural work. Data model and API contract. |
| [`docs/02-CONTENT-GENERATION.md`](docs/02-CONTENT-GENERATION.md) | Anything touching puzzle generation, the solver, or word validation. |
| [`docs/03-ROADMAP.md`](docs/03-ROADMAP.md) | **Before picking up work.** Milestones, ordering, acceptance criteria. |
| [`docs/04-INFRASTRUCTURE.md`](docs/04-INFRASTRUCTURE.md) | Deployment, Terraform, anything that costs money. |
| [`docs/05-PROTOTYPE-NOTES.md`](docs/05-PROTOTYPE-NOTES.md) | Before reading anything in `legacy/`. Several files there contain bugs that are easy to faithfully reproduce. |
| [`docs/06-SECURITY.md`](docs/06-SECURITY.md) | **Any endpoint, cookie, credential, or piece of player data.** |
| [`docs/07-LOGGING-AND-MONITORING.md`](docs/07-LOGGING-AND-MONITORING.md) | **Any request path, transaction, or log line.** |
| [`docs/08-DESIGN.md`](docs/08-DESIGN.md) | Any UI work. Mockups live in `docs/mockups/`. |
| [`docs/09-SCALING.md`](docs/09-SCALING.md) | Before adding shared state, a scheduled job, or a cache. Cutover runbooks. |

Pick up the lowest-numbered incomplete milestone in the roadmap. Milestones are ordered by
risk and dependency, not convenience.

---

## Non-negotiables

These exist because the prototype got each one wrong. Details in
[`docs/05-PROTOTYPE-NOTES.md`](docs/05-PROTOTYPE-NOTES.md).

1. **`legacy/` is read-only reference. Nothing more.** It is the 2022 prototype. It does not
   build, does not deploy, and is excluded from every linter, scanner, and CI job. Never
   import from it, copy from it, run it, or "fix" it. Read it to understand how an
   interaction worked, then write the replacement from scratch against these docs. If a
   tool starts reporting on `legacy/`, the fix is an exclusion, not a code change there.
2. **No solutions before submission.** No response a player can receive before submitting may
   contain the word list, the nine, a target's solution, or any other player's data. If you
   add an endpoint, write the test that asserts this.
3. **The server owns the clock.** Round timing comes from `started_at` / `deadline_at` on the
   server. The client renders a countdown derived from a server-provided offset. It never
   decides when time is up.
4. **The server owns scoring.** The client may validate for instant feedback; it never
   produces the score of record.
5. **Aggregate on write.** Never compute crowd stats by loading every play.
6. **The database enforces invariants.** One play per player per puzzle, unique puzzle dates,
   unique set assignments — as constraints, not as application checks.
7. **`core` stays pure.** No Spring, no JPA, no I/O in the `core` module. An ArchUnit test
   enforces it.
8. **Don't create expensive AWS resources.** No ALB, NAT Gateway, ElastiCache, Aurora, or
   multi-AZ anything. See [`docs/04-INFRASTRUCTURE.md`](docs/04-INFRASTRUCTURE.md) §3.
   The cheap deployment is a *reversible* choice, which is what rule 9 protects.
9. **Stay deployable on N replicas.** The app is stateless; there is no shared mutable
   in-memory state, no `@Scheduled` job that assumes one instance, no local filesystem
   write, and no config that isn't an env var. Adding any of those is a **design change** —
   raise it. See [`docs/09-SCALING.md`](docs/09-SCALING.md) §3. CI runs the suite against
   two replicas; that's the enforcement.
10. **No PII in logs. Ever.** No emails, passwords, tokens, cookies, raw IPs, display names,
    or request bodies — at any level, including inside exception messages. Use the approved
    substitutes in [`docs/07`](docs/07-LOGGING-AND-MONITORING.md) §5.2. A test scans the log
    stream and fails the build.
11. **Every request logs a start and an end.** Matched pair, `end` emitted in a `finally` so
    thrown requests still produce one, carrying `traceId`, `durationMs`, `dbQueries`, and
    `dbMillis`. Every `@Transactional` boundary logs `tx.begin` and `tx.commit`/`tx.rollback`.
12. **One `traceId` per flow, not per request.** A round's `start`→`submit`→`results` calls
    share a trace id. Every response carries `X-Trace-Id`.
13. **Dates resolve through `PuzzleClock`.** The puzzle day boundary is 00:00
    `America/New_York` and it is DST-aware. Never `LocalDate.now()` with the platform default.
14. **Security requirements are acceptance criteria**, not follow-up work. If a milestone
    adds an endpoint, the [`docs/06`](docs/06-SECURITY.md) §13 tests for it ship with it.

---

## Conventions

**Java**

- Java 21. Records for DTOs and value types. Sealed interfaces for closed hierarchies.
- No Lombok. No field injection — constructor injection only.
- Controllers are thin: parse, delegate to a service, map to a DTO. No repository access.
- Package by feature (`puzzle`, `play`, `player`, `auth`), not by layer.
- Flyway SQL migrations only, never modified after merge. `ddl-auto: validate`.
- Formatted by Spotless (google-java-format). CI fails on drift.

**TypeScript / React**

- Strict mode on. No `any`; use `unknown` and narrow.
- API types are **generated** from the OpenAPI spec into `src/api/schema.d.ts`. Never
  hand-write them.
- Game state lives in `useReducer` reducers that are pure and separately unit-tested.
- Server state is TanStack Query. Don't mirror it into component state.
- Tailwind utilities; a component only gets its own CSS if utilities genuinely can't express it.

**SQL / naming**

- `snake_case` tables and columns, singular table names (`letter_play`, not `letter_plays`).
- Timestamps are `timestamptz`, always UTC.
- API payloads are `camelCase`. The mapping happens at the DTO boundary.

**Git**

- Branch `m<N>/<short-description>`, e.g. `m1/letter-set-generator`.
- Conventional commits (`feat:`, `fix:`, `chore:`, `docs:`).
- One milestone per PR where practical; smaller is fine, larger is not.

---

## Commands

```bash
docker compose up -d              # postgres + api + frontend dev

./mvnw verify                     # backend build + all tests
./mvnw -pl core test              # fast inner loop for solver/validator work
./mvnw spotless:apply

cd frontend && npm run dev
cd frontend && npm test
cd frontend && npm run generate:api   # regenerate TS types from the OpenAPI spec

# content generation (see docs/02-CONTENT-GENERATION.md §4)
./mvnw -pl generator exec:java -Dexec.args="letters --wordlist=enable1.txt --out=seed/letter_sets.jsonl"
./mvnw -pl generator exec:java -Dexec.args="numbers --count=2000 --out=seed/number_sets.jsonl"
./mvnw -pl generator exec:java -Dexec.args="verify"
```

---

## Definition of done

A change is done when **all** of these hold:

- [ ] The milestone's acceptance criteria in [`docs/03-ROADMAP.md`](docs/03-ROADMAP.md) pass.
- [ ] Tests cover the new behaviour, including its failure modes. Pure logic in `core` and
      frontend reducers is tested exhaustively — it is cheap and it is where the real bugs live.
- [ ] `./mvnw verify` and `npm test` pass locally and in CI.
- [ ] Formatters and linters are clean.
- [ ] If the API changed: the OpenAPI spec and generated TS types are regenerated and committed.
- [ ] If the schema changed: a new Flyway migration exists; no existing migration was edited.
- [ ] New endpoints have a cross-player authorisation test and a no-leak test
      ([`docs/06`](docs/06-SECURITY.md) §13).
- [ ] New request paths emit the start/end pair with DB timings, and the log-scan test
      still passes ([`docs/07`](docs/07-LOGGING-AND-MONITORING.md) §11).
- [ ] UI work matches the chosen direction in [`docs/08-DESIGN.md`](docs/08-DESIGN.md) and
      works in both light and dark mode.
- [ ] If a decision in [`docs/00-OVERVIEW.md`](docs/00-OVERVIEW.md) §4 was contradicted:
      **stop and raise it** rather than diverging quietly. Other agents read those as settled.
- [ ] Docs updated if behaviour changed. Stale docs are worse than no docs.

---

## When you're unsure

- The open questions in [`docs/00-OVERVIEW.md`](docs/00-OVERVIEW.md) §5 are genuinely
  unresolved — surface them, don't invent an answer and build on it.
- Prefer the simple, cheap, reversible option. This project's constraint is a ~$15/month
  budget and one maintainer, not scale.
- If a "standard" pattern would add a recurring cost or a new piece of infrastructure, it is
  probably the wrong pattern here. Say so and propose the cheap version.

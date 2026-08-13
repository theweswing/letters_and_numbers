# Letters &amp; Numbers

A daily browser game, modelled on the game show *Countdown*. Two puzzles a day, the same
for everyone.

- **Letters** — nine tiles, sixty seconds, find the longest real word. Every set has a
  nine-letter word in it. Your score is your word's length.
- **Numbers** — six tiles and a target, sixty seconds, reach the target using `+ − × ÷`.
  Every target is reachable. Your score is how far off you were, capped at 10 — getting into
  single digits is the goal.

Play without an account; register later to keep your history across devices.

> **Status: pre-implementation.** The design is complete and the build hasn't started.
> Start at [`docs/03-ROADMAP.md`](docs/03-ROADMAP.md).

## Running it

```bash
docker compose up -d          # postgres + api + frontend dev server
./mvnw verify                 # backend build and tests
cd frontend && npm run dev
```

## Layout

```
core/        pure Java — solvers, validators, scoring. No Spring, no I/O.
generator/   offline CLI that produces puzzle content
api/         Spring Boot application
frontend/    React + TypeScript + Vite
infra/       Terraform
docs/        the design
legacy/      the 2022 prototype — reference only, builds nothing
```

## Documentation

| | |
|---|---|
| [`CLAUDE.md`](CLAUDE.md) | How to work on this repo. Conventions and definition of done. |
| [`docs/00-OVERVIEW.md`](docs/00-OVERVIEW.md) | Rules, glossary, locked decisions, open questions. |
| [`docs/01-ARCHITECTURE.md`](docs/01-ARCHITECTURE.md) | Modules, data model, API contract. |
| [`docs/02-CONTENT-GENERATION.md`](docs/02-CONTENT-GENERATION.md) | How puzzles are generated. |
| [`docs/03-ROADMAP.md`](docs/03-ROADMAP.md) | Milestones and acceptance criteria. |
| [`docs/04-INFRASTRUCTURE.md`](docs/04-INFRASTRUCTURE.md) | Deployment and cost control. |
| [`docs/05-PROTOTYPE-NOTES.md`](docs/05-PROTOTYPE-NOTES.md) | What the prototype got right and wrong. |
| [`docs/06-SECURITY.md`](docs/06-SECURITY.md) | Threat model and controls. |
| [`docs/07-LOGGING-AND-MONITORING.md`](docs/07-LOGGING-AND-MONITORING.md) | Logging standards and metrics. |
| [`docs/08-DESIGN.md`](docs/08-DESIGN.md) | Visual direction. Mockups in `docs/mockups/`. |
| [`docs/09-SCALING.md`](docs/09-SCALING.md) | Capacity model and cutover runbooks. |

## Licence

See [`LICENSE.md`](LICENSE.md).

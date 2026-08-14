# Security Policy

Letters & Numbers is a small hobby project with one maintainer. We still take reports
seriously and will respond promptly.

## Reporting a vulnerability

Email **wes.schierenbeck@gmail.com** with details and, if you can, steps to reproduce.
Please don't open a public GitHub issue for anything that isn't already public — see
[docs/06-SECURITY.md](docs/06-SECURITY.md) §14 for the internal incident-response process
this triggers.

_(TODO once the project has its own domain: switch this to a `security@` address on that
domain and set up mail forwarding, rather than a personal inbox.)_

- **Response time:** within 5 days.
- **Scope:** the `core`, `generator`, and `api` Java modules, the `frontend` React app, and
  the deployment configuration in `infra/`. **`legacy/` is out of scope** — it is a 2022
  prototype that does not build, does not deploy, and never runs; see
  [docs/05-PROTOTYPE-NOTES.md](docs/05-PROTOTYPE-NOTES.md).
- **What to expect:** an acknowledgement within 5 days, an assessment of severity and
  impact, and — for confirmed issues — a fix timeline. Credit is offered by default;
  tell us if you'd rather stay anonymous.

## Supported versions

Pre-launch: only the code on `main` is supported. There are no tagged releases yet.

## What we consider in scope

Anything matching the threat model in [docs/06-SECURITY.md](docs/06-SECURITY.md) §1:
answer/solution leaks before submission, authentication and session handling, broken
object-level authorisation (reading another player's data), injection, and anything that
could expose player emails or password hashes.

Low-severity findings (missing security headers on non-sensitive routes, best-practice
suggestions without a concrete exploit) are still welcome, just triaged at lower priority.

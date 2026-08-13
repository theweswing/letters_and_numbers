# legacy/ — the 2022 prototype

**This code does not build, does not deploy, and is excluded from every tool in this
repository.** It is here to be read, and for nothing else.

It is the original Rails 6 + React 17 prototype of Letters & Numbers. It got both games
playable and reached a real results screen, and several of its design instincts were right
— but it is not the foundation for the rewrite.

## Rules

- **Never import from it, copy from it, run it, or "fix" it.** Read it to understand how an
  interaction worked, then write the replacement from scratch against `docs/`.
- If a linter, scanner, or CI job starts reporting on this directory, the fix is an
  **exclusion**, not a change here.
- It is excluded from: Docker builds, Biome/ESLint, Prettier/Spotless, CI build workflows,
  Dependabot, Semgrep, Trivy, and OWASP Dependency-Check. It is **not** excluded from
  gitleaks — secret scanning is the one check where old code is exactly where you'd look.

## Read this first

**[`../docs/05-PROTOTYPE-NOTES.md`](../docs/05-PROTOTYPE-NOTES.md)** catalogues what's worth
keeping and every bug found in here — several of which are subtle enough to be faithfully
reproduced by anyone porting the code without reading it first. Notably:

- `set_spawner.rb`'s subset check uses `==` where it needs `>=`, so every generated word
  list was wrong.
- The number-set target quality filters never fired (two separate bugs in one condition).
- Login was never functional — it queries a column that doesn't exist on that model.
- Authorisation is commented out across every controller.
- The client fetched the answers before the round ended.

## What's actually worth reading

| Path | Why |
|---|---|
| `client/src/components/NumbersGame.js`, `NumOptions.js`, `CurrentStep.js` | The step-building interaction — the hardest UI in the project. The commit messages ("back one step arrow is a pain") mark where the difficulty was. |
| `client/src/components/LetterStats.js` | The results screen's information architecture is good. Its implementation is O(players) and must not be copied. |
| `set_spawner.rb` | What the content generator was reaching for. Read `docs/02-CONTENT-GENERATION.md` §2 for the algorithm that replaces it. |
| `oxford_english_dictionary.txt` | The dictionary the prototype parsed. Do not build on it — see `docs/02-CONTENT-GENERATION.md` §5. |

## Notes

- **There is no data to migrate.** This never ran in production. The schema in
  `docs/01-ARCHITECTURE.md` §3 is a deliberate redesign, not an evolution of `db/schema.rb`.
- `config/credentials.yml.enc` was deleted during the move: its `master.key` was gitignored
  and never committed, making the file permanently undecryptable. Every secret that has ever
  been in this repository should be treated as public and regenerated
  (`docs/06-SECURITY.md` §9).

# 06 — Security

Security requirements are **not optional acceptance criteria**. Every milestone in
[03-ROADMAP](./03-ROADMAP.md) that touches an endpoint, a cookie, or a piece of player data
must satisfy the relevant section here before it is done.

Related: [07-LOGGING-AND-MONITORING](./07-LOGGING-AND-MONITORING.md) covers PII in logs,
which is a security control as much as an operational one.

---

## 1. Threat model

Be honest about who actually attacks a daily word game. Building defences for the wrong
adversary wastes the budget and leaves the real holes open.

| Adversary | Motivation | Realistic? | Priority |
|---|---|---|---|
| **The curious player** | Opens devtools, finds the answers, wins | **Very** — the prototype was trivially beatable this way | **P0** |
| **The scripter** | Automates optimal play for streaks/bragging | Likely once there's a community | **P1** |
| **Credential stuffer** | Tests leaked email/password pairs against our login | Likely — automated, indiscriminate, hits everyone | **P0** |
| **Scraper** | Harvests the puzzle archive or word lists wholesale | Plausible; low harm but costs us bandwidth | **P2** |
| **Opportunistic scanner** | Sprays known CVEs and default creds at every IP | **Constant**, automated, indiscriminate | **P0** |
| **Volumetric DDoS** | Extortion or boredom | Unlikely at this scale | **P2** (Cloudflare absorbs it) |
| **Targeted attacker** | Specifically wants *this* app | Very unlikely | P3 |

**The two things that will actually happen** are cheating and credential stuffing. Weight
effort accordingly: answer-leak prevention and login hardening get real attention; exotic
threats get baseline hygiene.

**What we protect, in priority order:**

1. Player accounts (email + password — reused passwords make this our biggest liability to *others*)
2. Game integrity (answers, timing, scores)
3. Player play history (low sensitivity, but it's theirs)
4. Availability
5. The host itself (don't become someone's crypto miner or spam relay)

**What we deliberately don't hold**, because the safest data is data you never collected:
no real names, no addresses, no payment details, no phone numbers, no third-party OAuth
tokens, no analytics fingerprinting.

---

## 2. Authentication

### 2.1 Anonymous identity

- `player.id` is a v4 UUID from `gen_random_uuid()` — never sequential. A sequential id in a
  cookie invites enumeration of other players.
- The identity cookie `ln_player` carries a **signed and encrypted** JWT (JWE over JWS, or
  a signed token with no sensitive payload — the player id alone is pseudonymous, so a
  signed-only JWT is acceptable). It must not be a bare UUID: an unsigned cookie means
  anyone can impersonate any player by guessing or replaying an id.
- Cookie attributes, all mandatory:

  ```
  Set-Cookie: ln_player=<token>; HttpOnly; Secure; SameSite=Lax; Path=/; Max-Age=34560000
  ```

  `HttpOnly` means XSS cannot exfiltrate it. `Secure` means it never crosses plaintext.
  `SameSite=Lax` is our primary CSRF defence.
- Signing key: ≥256-bit random, from the environment, **never** a default or a value in
  git. Support two keys at once (current + previous) so rotation doesn't log everyone out.
  Rotate annually and after any suspected exposure.
- Tokens carry `iat` and a `kid`. Sliding renewal: reissue when the token is more than 24h
  old. Absolute cap 400 days (the browser maximum for `Max-Age` anyway).

### 2.2 Accounts

- **Passwords:** bcrypt, cost 12. Never SHA-anything, never unsalted, never reversible.
  Re-hash on login if the stored cost is below current policy.
- **Policy:** minimum 10 characters, no composition rules (they produce `Password1!` and
  nothing else). Check candidates against a breached-password list — the
  [Pwned Passwords k-anonymity range API](https://haveibeenpwned.com/API/v3#PwnedPasswords)
  is free, sends only a 5-character SHA-1 prefix, and stops the single most common real
  account compromise. Reject matches at registration and at password change.
- **Enumeration:** registration, login, and password reset must return the *same* response
  and take the *same* time regardless of whether the email exists. "That email is already
  registered" hands an attacker a customer list. Use a generic "check your email" for
  reset, and for registration return a neutral success that only the email confirms.
- **Timing:** always run the bcrypt comparison, even when no account matched, against a
  dummy hash. Otherwise response time leaks account existence.
- **Reset flow:** single-use, 32-byte random token, hashed at rest, 30-minute expiry,
  invalidated on use and on password change. Reset must invalidate all existing sessions
  for that player except optionally the current one.
- **Email verification** is required before an account can be used to log in on a *new*
  device — this is what stops an attacker registering an account against someone else's
  email address and later claiming it.

### 2.3 Login abuse

Layered, because any single limit is bypassable:

| Layer | Limit | Response |
|---|---|---|
| Per IP | 10 attempts / 15 min | 429 `RATE_LIMITED` |
| Per email | 5 failures / 15 min | 429, and the counter is *not* reset by a success from a different IP |
| Global failure rate | anomaly threshold | Alert; consider Cloudflare challenge |

Lockouts must be **temporary** (exponential backoff, capped at 1 hour), never permanent —
permanent lockout on failed attempts is a denial-of-service against the real user.

Log every authentication outcome (see [07](./07-LOGGING-AND-MONITORING.md) §7) with a
hashed IP, never the password, never the token.

### 2.4 The merge-on-login hazard

Logging in merges the current anonymous player into the account's player. This is a
**privilege-adjacent operation** and needs care:

- Merge only ever moves data *into* the authenticated player. Never the reverse.
- On conflict (both players played the same puzzle), the authenticated player's play wins
  and the anonymous one is discarded. Never overwrite an authenticated play.
- The source player is marked `merged_into` and its cookie is invalidated — it must not
  remain usable afterward.
- Merging is idempotent and transactional. A partial merge that leaves plays in both places
  will corrupt stats.

---

## 3. Authorisation

The rules are simple, which means there is no excuse for getting them wrong:

1. Every `/me/*` and `/{game}/{puzzleId}/*` endpoint resolves the player **from the cookie
   only**. A player id in a path, query, or body is never trusted — the prototype's
   `GET /users/:id/letter_results` pattern let anyone read anyone's history.
2. Results endpoints check `play.submitted_at IS NOT NULL` for *this* player before
   returning anything. This is an authorisation check, not a UI convenience.
3. Challenge review endpoints require an admin role. v1 admin is a single account flagged
   `is_admin`; do not build a role system for one user.
4. There are no cross-player reads anywhere in the API. Crowd stats are served from
   aggregate tables that contain no player identifiers — that design is a privacy control
   as well as a performance one.

Write an integration test per endpoint asserting that player A cannot read player B's data.
Broken object-level authorisation is the most common serious API vulnerability and it is
found by exactly this test.

---

## 4. Game integrity

Cheating is the P0 threat. The controls are in [01-ARCHITECTURE](./01-ARCHITECTURE.md) §6;
restated here as security requirements:

- Tiles and targets are served **only** by `POST /start`, which is what records `started_at`.
- Word lists, nines, reference solutions, and other players' data appear in **no** response
  before the requesting player has submitted. There must be an automated test that plays a
  round and asserts these strings are absent from every pre-submit response body.
- `unique (player_id, puzzle_id)` in the database, not in application code.
- Future-dated puzzles return `PUZZLE_NOT_AVAILABLE`. Test it explicitly — an off-by-one on
  a date comparison leaks tomorrow's puzzle.
- The archive endpoint must not include tiles either. It returns dates and play status only.
- Accept that a scripted client can still solve Letters instantly. **Detect, don't block**:
  flag implausible plays (submitted within 2s with a maximal word) and exclude them from
  aggregates, silently. Blocking produces an arms race and false positives; quietly
  excluding them protects the stats, which is the thing that actually matters.

---

## 5. Input handling and injection

- **SQL:** JPA/Hibernate with bound parameters everywhere. Native queries (used for
  aggregates) use `:named` parameters — **never** string concatenation, never `String.format`
  into SQL. Add a Semgrep rule that fails the build on string-concatenated SQL.
- **Validation at the boundary:** every request DTO is annotated (`@Size`, `@Pattern`,
  `@Min`) and validated with `@Valid`. Specifically:
  - `word`: `^[A-Za-z]{0,9}$`
  - `steps`: max 5 elements, each operand an integer in a plausible range, `op` a bound enum
  - `displayName`: length ≤ 24, no control characters, unicode-normalised (NFKC)
  - `email`: RFC-shaped, ≤ 254 chars, stored `citext`
- **Request size limits:** cap the body at 8 KB (`spring.servlet.multipart` and a servlet
  filter). No endpoint needs more. Uncapped JSON bodies are a cheap DoS.
- **JSON parsing:** Jackson with `FAIL_ON_UNKNOWN_PROPERTIES` enabled and polymorphic type
  handling **disabled**. Deserialisation gadget chains need polymorphic typing; not enabling
  it removes the whole class.
- **No file uploads anywhere.** If a feature seems to need one, raise it first.
- **Path traversal:** the app serves no user-influenced file paths. Caddy serves the static
  bundle from a fixed root.

---

## 6. Output, XSS, and browser hardening

React escapes by default. The risks are the places that bypass it:

- **`dangerouslySetInnerHTML` is banned.** Add an ESLint rule (`react/no-danger`) at error
  level. If a definition from the dictionary API is ever rendered, it is rendered as text.
- Never build URLs from user input for `href`/`src` (blocks `javascript:` URIs).
- **Content Security Policy**, served by Caddy on the document response:

  ```
  Content-Security-Policy:
    default-src 'self';
    script-src 'self';
    style-src 'self';
    img-src 'self' data:;
    font-src 'self';
    connect-src 'self';
    frame-ancestors 'none';
    base-uri 'none';
    form-action 'self';
    object-src 'none';
    upgrade-insecure-requests
  ```

  Note there is **no `unsafe-inline`**. Vite emits hashed assets, and Tailwind compiles to a
  stylesheet, so nothing inline is needed — keep it that way. If a third-party script is
  ever proposed, it needs a written justification; each one is a path to the players' session.

- Companion headers:

  ```
  Strict-Transport-Security: max-age=63072000; includeSubDomains; preload
  X-Content-Type-Options: nosniff
  Referrer-Policy: strict-origin-when-cross-origin
  Permissions-Policy: geolocation=(), camera=(), microphone=(), payment=(), interest-cohort=()
  Cross-Origin-Opener-Policy: same-origin
  Cross-Origin-Resource-Policy: same-origin
  ```

  `frame-ancestors 'none'` supersedes `X-Frame-Options`; set both if you like, but the CSP
  directive is the one that counts.

- **CORS:** the SPA is same-origin, so the correct CORS configuration is **none**. Do not
  add a permissive `@CrossOrigin` for local development convenience — use the Vite dev proxy
  instead. `Access-Control-Allow-Origin: *` combined with credentials is the single most
  common way an app like this gets owned.

---

## 7. CSRF

- Every state-changing endpoint is `POST`/`PATCH`/`DELETE` with
  `Content-Type: application/json`. A cross-origin HTML form cannot send that content type,
  and a cross-origin `fetch` requires a preflight we will not grant.
- `SameSite=Lax` on the identity cookie blocks cross-site cookie attachment on all
  non-top-level-navigation requests.
- Belt and braces: an `Origin`/`Sec-Fetch-Site` check filter on all mutating routes,
  rejecting anything not same-origin with 403.
- **No `GET` endpoint changes state.** `POST /session` mints a player; that is deliberately
  a POST for this reason.

That combination is sufficient. Do not add a synchroniser-token dance — it adds a failure
mode (token expiry mid-round) without adding protection here.

---

## 8. Rate limiting and abuse

Bucket4j, in-memory, keyed by player id where available and hashed IP otherwise. In-memory
is correct given the single-node design; if we ever scale out, Cloudflare rate limiting
moves up a layer rather than us adding Redis.

| Route | Limit |
|---|---|
| `POST /session` | 20 / hour / IP |
| `POST /auth/login` | §2.3 |
| `POST /auth/register` | 5 / hour / IP |
| `POST /{game}/*/start` | 30 / min / player |
| `POST /{game}/*/submit` | 30 / min / player |
| `GET /archive` | 60 / min / player |
| `POST /challenges` | 5 / day / player |
| Everything else | 120 / min / player |

Return `429` with `Retry-After`. Cloudflare handles volumetric abuse above this; these
limits exist to stop application-level abuse that looks like legitimate traffic.

Scraping the archive is rate-limited but not prevented — the content isn't secret once
played, and hostile bot detection is Cloudflare's job, not ours.

---

## 9. Secrets

- **Nothing secret in git. Ever.** `config/credentials.yml.enc` is committed in the
  prototype; treat every secret that has ever existed in this repository as public and
  regenerate it.
- Production secrets are environment variables from a `.env` file with `0600` permissions,
  owned by the app user, injected via Docker Compose `env_file`. Not baked into the image
  — anyone who can pull the image can read its layers.
- Required secrets: `JWT_SIGNING_KEY`, `JWT_PREVIOUS_KEY`, `DB_PASSWORD`, `SMTP_PASSWORD`,
  `S3_BACKUP_KEY`. All ≥32 bytes of CSPRNG output.
- CI uses **GitHub OIDC** to assume a narrowly scoped AWS role. No long-lived access keys
  in Actions secrets.
- Run `gitleaks` in CI on every PR, and as a pre-commit hook.
- Rotation: signing keys annually, database password on any team change, everything
  immediately on suspected exposure.

---

## 10. Dependencies and supply chain

- Dependabot on `pom.xml`, `package.json`, Dockerfiles, and GitHub Actions.
- **Pin GitHub Actions to commit SHAs**, not tags. A tag can be moved; that is a real and
  exercised attack path.
- OWASP Dependency-Check (backend) and `npm audit --audit-level=high` (frontend) in CI,
  failing on high or critical.
- Generate a CycloneDX SBOM at release and attach it to the tag.
- Keep the dependency list short. Every library is code we ship and cannot review. The
  stack in [01-ARCHITECTURE](./01-ARCHITECTURE.md) §2 is deliberately small; adding to it
  needs a reason.
- Base images: `eclipse-temurin:21-jre-alpine` (or distroless) and `postgres:16-alpine`,
  pinned by digest, rebuilt weekly so base-image CVEs actually get picked up.
- Container hardening: run as a non-root UID, read-only root filesystem, `no-new-privileges`,
  drop all capabilities, no `--privileged`, no Docker socket mounts.

---

## 11. Transport and infrastructure

- TLS 1.2 minimum, 1.3 preferred. Cloudflare terminates at the edge; the origin also
  serves TLS (Cloudflare "Full (strict)" mode) so the hop from edge to origin is encrypted
  and authenticated. Flexible mode is plaintext to the origin — never use it.
- Origin firewall: 80/443 **only from Cloudflare's published IP ranges**, refreshed
  periodically. This prevents attackers bypassing the edge by hitting the IP directly.
- SSH: key-only (`PasswordAuthentication no`, `PermitRootLogin no`), from one allow-listed
  address. Better still, use Lightsail's browser console and close 22 entirely.
- Postgres binds to the compose network only; **no published host port**.
- Unattended security upgrades enabled on the host.
- No secrets, keys, or dumps in `/tmp` or a world-readable path. Backups are encrypted
  server-side in S3 (SSE-S3 minimum) and the bucket blocks all public access.
- The IAM user for backups has `s3:PutObject` on one bucket prefix and nothing else.

---

## 12. Privacy and data protection

We collect little on purpose. Keep it that way.

| Data | Sensitivity | Retention |
|---|---|---|
| `player.id` (UUID) | Pseudonymous | Life of the account |
| Email | **PII** | Life of the account |
| Password hash | Credential | Life of the account |
| Display name | User-chosen, may be PII | Life of the account |
| Plays, scores, streaks | Low | Life of the account |
| IP address | **PII** | Never stored. Hashed with a rotating salt for rate limiting only, in memory. |
| User agent | Weak identifier | Not stored |

Requirements:

- **Deletion:** `DELETE /me` must actually delete — remove the account and player rows,
  anonymise plays by detaching them from the player (aggregates already counted them, and
  recomputing history would corrupt other players' stats). Complete within 30 days;
  do it immediately since it's cheap.
- **Export:** `GET /me/export` returns the player's own data as JSON. Cheap to build, and
  it satisfies the access right without a manual process.
- **No third-party analytics, no ad tech, no session recording, no fingerprinting.** If
  usage numbers are needed, count events server-side into aggregate tables.
- A short, plain-language privacy policy that is actually true. Because we don't do
  tracking, no cookie consent banner is required for the strictly-necessary identity cookie
  — but confirm this against current guidance before launch rather than assuming.
- Backups contain PII: encrypted at rest, 30-day lifecycle expiry, access limited to the
  one IAM principal.

---

## 13. Security testing in CI

| Check | Tool | Gate |
|---|---|---|
| Secret scanning | gitleaks | Fail on any finding |
| SAST | Semgrep (`p/java`, `p/react`, `p/owasp-top-ten`) | Fail on high |
| Dependency CVEs | OWASP Dependency-Check, `npm audit` | Fail on high/critical |
| Container CVEs | Trivy on the built image | Fail on high/critical |
| Headers & TLS | A scripted check against the staging URL | Fail on missing CSP/HSTS |
| DAST | OWASP ZAP baseline scan, nightly not per-PR | Alert |

Plus these as ordinary integration tests, because they encode our specific rules and no
scanner knows about them:

- [ ] Pre-submit responses contain no solutions, word lists, or nines
- [ ] Player A cannot read player B's data via any endpoint
- [ ] Expired-round submissions are rejected and close the round at 0
- [ ] A future-dated puzzle never returns tiles
- [ ] Login is timing-neutral and response-neutral for unknown emails
- [ ] Rate limits return 429 at the documented thresholds
- [ ] Auth cookie has HttpOnly, Secure, SameSite=Lax
- [ ] Logs contain no email, password, token, or raw IP ([07](./07-LOGGING-AND-MONITORING.md) §5)

---

## 14. Incident response

One maintainer, so keep this to something actually executable at 11pm.

1. **Detect** — alerts from [07](./07-LOGGING-AND-MONITORING.md) §8, or a report to a
   published `security@` address.
2. **Contain** — Cloudflare "Under Attack" mode, or `docker compose stop api`. A game being
   down for an hour is an acceptable cost of containment.
3. **Assess** — what was reachable, what was read, was any PII involved.
4. **Eradicate & recover** — patch, rotate every secret, redeploy from a known-good image,
   restore from backup if data integrity is in doubt.
5. **Notify** — if account data was exposed, tell affected players promptly and plainly,
   including what to do (change any reused password). Check the notification deadlines that
   apply in the relevant jurisdictions before you need them, not during.
6. **Write it up** — a short blameless note in `docs/incidents/`.

Publish a `SECURITY.md` at the repo root with a contact address and a commitment to respond
within 5 days. Most vulnerability reports for a project this size arrive by email from
someone being helpful.

---

## 15. OWASP Top 10 coverage

| Risk | Where it's handled |
|---|---|
| A01 Broken Access Control | §3, §4 — cookie-derived identity, results gating, per-endpoint cross-player tests |
| A02 Cryptographic Failures | §2.2 bcrypt-12, §9 key management, §11 TLS everywhere |
| A03 Injection | §5 bound parameters, DTO validation, Semgrep rule; §6 CSP and no `dangerouslySetInnerHTML` |
| A04 Insecure Design | This document plus [01-ARCHITECTURE](./01-ARCHITECTURE.md) §6; database-enforced invariants |
| A05 Security Misconfiguration | §6 headers, §11 host hardening, §10 container hardening |
| A06 Vulnerable Components | §10 Dependabot, Dependency-Check, Trivy, weekly base rebuilds |
| A07 Identification & Auth Failures | §2 breached-password checks, rate limits, enumeration resistance, secure cookies |
| A08 Software & Data Integrity | §10 SHA-pinned Actions, SBOM, signed images; §9 OIDC not static keys |
| A09 Logging & Monitoring Failures | [07-LOGGING-AND-MONITORING](./07-LOGGING-AND-MONITORING.md) in full |
| A10 SSRF | The app makes exactly one outbound call (the optional definitions API) to a hardcoded host. No user-supplied URL is ever fetched. Keep it that way. |

# 04 — Infrastructure, Deployment, and Cost Control

**The governing constraint: this is a hobby project.** Every choice below is made to keep
the monthly bill in the low teens of dollars while still being a real, deployable,
recoverable production system. Where a "proper" AWS pattern costs $50/month more than a
simpler one, the simpler one wins, and the upgrade path is documented rather than built.

> Prices are approximate, `us-east-1`, checked August 2026. Verify with the AWS Pricing
> Calculator before committing. Sources at the bottom.

---

## 1. The cost problem, stated plainly

The textbook AWS architecture for a Spring Boot API is ECS Fargate behind an ALB with RDS in
private subnets. Priced out at the smallest possible size:

| Component | Smallest viable | Monthly |
|---|---|---|
| Application Load Balancer | 1, idle | **~$18–22** (base hours alone, before LCUs) |
| Fargate task, 0.25 vCPU / 0.5 GB, 24/7 | $0.04048/vCPU-hr + $0.00444/GB-hr | ~$9 |
| RDS `db.t4g.micro` PostgreSQL | $0.016/hr | ~$12 |
| NAT Gateway (needed for private-subnet egress) | 1 | **~$32** + data |
| Route 53 hosted zone | 1 | $0.50 |
| **Total** | | **~$72–76/month** |

For a daily game with a few hundred players, that is roughly $70/month of AWS tax on ~$3 of
actual compute. The ALB and the NAT Gateway are the offenders, and neither buys us anything
at this scale — one always-on container behind one load balancer is not high availability,
it is a single point of failure with a monthly fee.

**So: don't buy them.**

---

## 2. Chosen topology (Phase 1)

```
            ┌──────────────────────────────────────┐
  Players ──▶  Cloudflare (free tier)              │
            │  DNS · TLS at edge · CDN · DDoS      │
            └────────────────┬─────────────────────┘
                             │  origin: static IPv4
            ┌────────────────▼─────────────────────┐
            │  Lightsail instance  $12/mo           │
            │  2 GB RAM · 2 vCPU · 60 GB SSD        │
            │  3 TB transfer included · ARM64       │
            │                                       │
            │  docker compose:                      │
            │    caddy    ─ TLS, static SPA, proxy  │
            │    api      ─ Spring Boot (JVM 21)    │
            │    postgres ─ PG 16, volume on disk   │
            └────────────────┬─────────────────────┘
                             │ nightly pg_dump
            ┌────────────────▼─────────────────────┐
            │  S3 bucket — backups, ~$0.10/mo       │
            │  lifecycle: expire after 30 days      │
            └───────────────────────────────────────┘
```

### Why each piece

**Lightsail over EC2.** Flat, predictable pricing with bandwidth included — 3 TB of transfer
in the $12 bundle. The single most common way a hobby AWS bill explodes is data transfer,
and Lightsail simply removes that failure mode. Billing is hourly but capped at the bundle
price, so a torn-down environment costs proportionally.

**Postgres in a container, not RDS.** Saves ~$12/month, which is half the budget. The
trade-off is real: no automated backups, no point-in-time recovery, no managed patching.
We accept it because §5's backup job covers the actual risk (data loss) and because the
migration path to RDS is a connection string change. Revisit if the game gets traction.

**Cloudflare instead of CloudFront + ALB.** The free tier gives TLS termination, global
caching, HTTP/3, and DDoS protection at $0, and it hides the origin IP. CloudFront's
perpetual free tier (1 TB out, 10M requests) is also excellent, but it does not remove the
need for an ALB or its own certificate management for a single-origin setup, and Cloudflare's
free DNS avoids the Route 53 hosted-zone fee too.

**Caddy, not nginx.** Automatic certificate management (for the origin cert), a four-line
config, and it serves the SPA and reverse-proxies `/api` without ceremony.

**ARM64 / Graviton.** Cheaper per unit of performance, and the JVM is fully supported.
Build multi-arch images or, more simply, build `linux/arm64` only.

### Estimated monthly cost

| Item | Monthly |
|---|---|
| Lightsail 2 GB bundle | $12.00 |
| Lightsail snapshots (2 × ~20 GB, $0.05/GB) | ~$2.00 |
| S3 backups + requests | ~$0.15 |
| Cloudflare (free plan) | $0.00 |
| Domain registration (~$12/yr amortised) | ~$1.00 |
| **Total** | **~$15/month** |

New Lightsail accounts get 3 months free on the $5–$12 Linux bundles, so the first quarter
is effectively ~$3/month.

---

## 3. Cost guardrails (set these up in M8, not later)

1. **AWS Budgets** — a $20/month budget with alerts at 50%, 80%, and 100% to email.
   This is the single highest-value thing in this document. Do it on day one.
2. **Billing alarm** in CloudWatch as a redundant trip wire.
3. **Never create**: NAT Gateway, ALB/NLB, ElastiCache, MSK, OpenSearch, Aurora, or a second
   AZ. Add a Terraform policy or a `deny` in the CI plan check for these resource types.
   An agent reaching for "the standard pattern" is the realistic way this bill grows.
4. **CloudWatch Logs off.** Logs go to stdout, captured by the Docker `json-file` driver
   with `max-size=10m, max-file=5`. CloudWatch ingestion is $0.50/GB and is the classic
   silent line item.
5. **S3 lifecycle rules** on the backup bucket — expire after 30 days. Backups that
   accumulate forever are the second classic silent line item.
6. **No ECR.** Push images to GitHub Container Registry (free for public, generous for
   private) and pull from the instance.
7. Tag every resource `project=letters-and-numbers` so the bill is attributable.

---

## 4. Terraform layout

```
infra/
├── main.tf              # provider, backend (S3 + DynamoDB lock, or local for v1)
├── lightsail.tf         # instance, static IP, firewall rules
├── s3.tf                # backup bucket, lifecycle, IAM user with put-only access
├── cloudflare.tf        # DNS records, page rules, cache config
├── budgets.tf           # the $20 budget and alerts
├── variables.tf
└── outputs.tf
```

Keep it small enough to read in one sitting. Firewall: allow 80/443 **from Cloudflare IP
ranges only** (Cloudflare publishes them; refresh periodically), and 22 from a single
allow-listed address. Do not expose Postgres — it is only reachable inside the compose
network.

---

## 5. Backups and recovery

The one place not to economise.

- Nightly `pg_dump -Fc` → gzip → S3, via a systemd timer on the instance.
- Weekly Lightsail instance snapshot (automatic snapshots, retained 7 days).
- Content (letter sets, number sets, puzzle schedule) is **regenerable** from the
  `generator` given the recorded seed — that data is not the risk. Player plays, accounts,
  and streaks are irreplaceable. The dump covers them.
- **Test the restore.** A backup that has never been restored is a hypothesis. M8 is not
  complete until a dump has been loaded into a scratch database and a query against it
  returns real rows.
- Recovery objectives, stated honestly: RPO 24 hours, RTO ~1 hour (restore snapshot,
  reapply dump). If that is unacceptable, the answer is RDS with PITR at +$12/month — a
  fine trade to make later, deliberately.

---

## 6. CI/CD

```
PR              → build both stacks, run all tests incl. Testcontainers, run `generator verify`
merge to main   → build + push ARM64 image to GHCR, tagged with the commit sha
tag v*          → SSH to the instance, pull the image, `docker compose up -d`, health check,
                  roll back to the previous tag if the health check fails
```

- Use GitHub Actions' OIDC to assume a narrowly-scoped AWS role — no long-lived access keys
  in secrets.
- Frontend builds to static files baked into the Caddy image (or synced to a volume);
  no separate frontend deploy.
- Zero-downtime is not a goal at this scale. A 10-second gap during deploy is acceptable
  and vastly simpler than blue/green. Deploy outside the daily play peak.

---

## 7. Scale path

**See [09-SCALING](./09-SCALING.md) for the full model, the invariants, and the cutover
runbooks.** Summary:

| Stage | Shape | Handles | Monthly |
|---|---|---:|---:|
| 0 | This document — 1× Lightsail, Postgres in a container | ~100k DAU | $15 |
| 1 | Bigger Lightsail bundle | ~200k DAU | $27–55 |
| 2 | App on Lightsail, Postgres on RDS | ~300k DAU | $45 |
| 3 | ECS Fargate ×2–4 + ALB + RDS | ~1M DAU | $110–160 |
| 4 | + read replica, sharded counters, CDN-cached results | Several million | $200–300 |

Stages 0→1 and 1→2 require **no application changes**. Stage 3 is roughly a day's work
*provided* the [09-SCALING](./09-SCALING.md) §3 invariants have been held — stateless app,
no shared mutable memory, env-only config, no single-instance scheduled jobs, graceful
shutdown, replaceable origin.

Two things to know before they're urgent, and to verify during M8: Lightsail instances can
be **exported to EC2 AMIs**, and Lightsail supports **VPC peering** with the main AWS VPC.
Neither the compute nor the data is trapped.

Do not build any of this now. Build it when a trigger in
[09-SCALING](./09-SCALING.md) §6 fires — and note the ordering bias in that table:
**caching and query fixes come before infrastructure**, because they cost nothing per month.

---

## 8. Security baseline

- TLS everywhere; HSTS; `Content-Security-Policy` with no `unsafe-inline`;
  `X-Content-Type-Options: nosniff`; `Referrer-Policy: strict-origin-when-cross-origin`.
- Secrets via environment variables injected from Lightsail instance metadata or a `.env`
  file with `600` permissions — **never committed**. Rotate the JWT signing key annually.
- Postgres reachable only on the compose network; no host port published.
- Dependabot on both `pom.xml` and `package.json`.
- The prototype committed `config/credentials.yml.enc`; when migrating, treat every secret
  that ever touched that repo as compromised and regenerate it.

---

## Sources

- [Amazon Lightsail Pricing](https://cloudburn.io/blog/amazon-lightsail-pricing)
- [AWS Fargate Pricing](https://aws.amazon.com/fargate/pricing/)
- [Elastic Load Balancing pricing](https://aws.amazon.com/elasticloadbalancing/pricing/)
- [AWS ALB Pricing Explained: A 2026 Guide](https://www.cloudzero.com/blog/aws-alb-pricing/)
- [db.t4g.micro pricing and specs — Vantage](https://instances.vantage.sh/aws/rds/db.t4g.micro)
- [Amazon RDS Free Tier includes db.t4g.micro](https://aws.amazon.com/about-aws/whats-new/2022/03/amazon-rds-free-tier-dbt3micro-graviton2-based-instances/)

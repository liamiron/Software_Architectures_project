# PROGRESS.md

Tracks milestone status and the technology register. Detailed stages: [docs/IMPLEMENTATION_PLAN.md](docs/IMPLEMENTATION_PLAN.md).
Rationale/ADRs: [ARCHITECTURE.md](ARCHITECTURE.md).

## Milestones

| # | Milestone | Status |
|---|---|---|
| M1 | Walking skeleton (infra + service skeletons + health) | ✅ Done |
| M2 | Bidding core (synchronous, concurrency-safe) | ⏳ Planned |
| M3 | Reliable events (outbox, DLQ) & fault-tolerant closing | ⏳ Planned |
| M4 | Stateless real-time broadcast (Redis Pub/Sub) | ⏳ Planned |
| M5 | Payment service (idempotent, append-only audit) | ⏳ Planned |
| M6 | Notification service (< 1 s alerts) | ⏳ Planned |
| M7 | Catalog service (object storage, read cache, watchlist) | ⏳ Planned |
| M8 | API gateway routing/auth & accessible React frontend | ⏳ Planned |
| M9 | Kubernetes, load testing, coverage gates, final report | ⏳ Planned |

## M1 checklist

- [x] Gradle multi-project monorepo with 4 domain services + API gateway
- [x] Shared multi-stage Dockerfile (only Docker needed on the host)
- [x] `docker-compose.yml`: PostgreSQL + RabbitMQ + 5 Spring Boot units, health-gated startup
- [x] Database-per-service with role-per-service and revoked cross-access
- [x] Declarative RabbitMQ topology: vhost, per-service users, `auction.events` + DLX/DLQ
- [x] Actuator health / liveness / readiness (db + rabbit) on every service; gateway `/health/{service}`
- [x] Testcontainers integration tests (health + data-isolation fitness function) and gateway routing test
- [x] `scripts/verify-m1.*` end-to-end check
- [x] All tests green (`scripts/test.ps1` — 26/26 tests passed) and verify script green (`scripts/verify-m1.ps1` — 41/41 checks passed)

## Technology register

| Component | Choice (version) | Introduced | Why (short) |
|---|---|---|---|
| Language / framework | Java 21, Spring Boot 4.2.1 | M1 | Course stack; Actuator probes out of the box |
| Build | Gradle 9.9.4 (wrapper), multi-project | M1 | Course stack; one command builds all services |
| API gateway | Spring Cloud Gateway (Spring Cloud 2026.0.1) | M1 | Same stack, WebSocket proxying, Redis rate limiter later |
| Relational DB | PostgreSQL 17 (alpine) | M1 | ACID, row locks / `SKIP LOCKED`, append-only via grants/triggers |
| Migrations | Flyway (per service) | M1 | Each service versions and owns its schema |
| Message broker | RabbitMQ 4.1 (management), quorum queues | M1 | Spec-mandated; durable topic exchange + DLX |
| Integration testing | Testcontainers 2.x, JUnit 5, AssertJ | M1 | Real containers, no in-memory fakes (guardrail 7) |
| Pub/Sub + read cache | Redis 7.2 (planned) | M4 | Stateless WebSocket fan-out across replicas; catalog cache |
| Object storage | MinIO, pinned tag (planned; SeaweedFS fallback) | M7 | S3-compatible local image storage |
| Email mock | Mailpit (planned) | M6 | Local SMTP sink, no external mail server |
| Load testing | k6 (planned) | M9 | Scriptable spike tests with p95/p99 thresholds |
| Architecture tests | ArchUnit (planned) | M2 | Layering + no-cycle fitness functions |
| Coverage | JaCoCo (planned) | M2 | ≥ 95 % bidding/payment, ≥ 85 % overall |

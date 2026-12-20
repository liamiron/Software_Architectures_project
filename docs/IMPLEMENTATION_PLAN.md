# Implementation Plan — Online Art Auction Platform

> Working plan that the implementing agent follows milestone by milestone.
> It refines (and re-orders) the coarse milestone list in
> [ARCHITECTURE_SPEC.md §8](ARCHITECTURE_SPEC.md) into **small, verifiable, lean stages**.
> Progress is tracked in [PROGRESS.md](../PROGRESS.md); design rationale lives in [ARCHITECTURE.md](../ARCHITECTURE.md).

## Guiding principles for the ordering

1. **Walking skeleton first, then deepen.** Milestone 1 only proves that every deployable unit builds, starts, and can reach its own data store and the broker. No business logic.
2. **Just-in-time infrastructure.** An infrastructure container is introduced in the milestone that first *needs* it (Redis in M4, object storage in M7). This keeps every milestone lean and every component justified by a working feature.
3. **Riskiest architecture characteristic first.** The bidding engine (concurrency, 0 % data loss, elasticity) is the core quantum, so it comes right after the skeleton.
4. **Events before consumers.** Reliable publishing (outbox + DLQ) is built before any consumer exists, so downstream services are built against a proven contract.
5. **Each service is built "inside-out":** domain → persistence → API → events → tests → fitness functions. Every milestone ends with green tests and a clean `docker compose up --build`.

## Milestone overview

```mermaid
flowchart LR
    M1["M1 Walking skeleton"] --> M2["M2 Bidding core"]
    M2 --> M3["M3 Reliable events and closing"]
    M3 --> M4["M4 Real-time broadcast"]
    M3 --> M5["M5 Payment service"]
    M4 --> M6["M6 Notification service"]
    M3 --> M7["M7 Catalog service"]
    M5 --> M8["M8 Gateway and frontend"]
    M6 --> M8
    M7 --> M8
    M8 --> M9["M9 K8s, load test, final report"]
```

| # | Milestone | Infra introduced | Main characteristics proven |
|---|---|---|---|
| M1 | Walking skeleton | PostgreSQL, RabbitMQ | Simplicity, data isolation, deployability |
| M2 | Bidding core (synchronous) | – | Strict concurrency, UTC, testability (≥ 95 %) |
| M3 | Reliable events & fault-tolerant closing | DLX/DLQ usage | 0 % data loss, fault tolerance |
| M4 | Stateless real-time broadcast | Redis (Pub/Sub) | Responsiveness, elasticity (multi-replica) |
| M5 | Payment service | Mock payment provider | Idempotency, auditability (≥ 95 %) |
| M6 | Notification service | Local mail mock (Mailpit) | Async alerts < 1 s |
| M7 | Catalog service | Object storage (MinIO), Redis cache | Scalability, browsing < 500 ms |
| M8 | Gateway & accessible frontend | – | Simplicity for elderly users, single entry point |
| M9 | Kubernetes, load testing, final report | k6, local K8s | Elasticity (HPA), failover < 10 s, coverage gates |

---

## M1 — Walking Skeleton (lean)

**Goal:** `docker compose up --build` starts all 5 Spring Boot units + PostgreSQL + RabbitMQ; every service reports `UP` for its own DB and the broker.

| Stage | Work | Exit criterion |
|---|---|---|
| 1.1 | Gradle multi-project (`services/*`), shared multi-stage Dockerfile | `./gradlew build` compiles all services |
| 1.2 | PostgreSQL with database-per-service + role-per-service (`REVOKE CONNECT FROM PUBLIC`) | Cross-service login is rejected |
| 1.3 | RabbitMQ with vhost, per-service users, `auction.events` topic exchange + DLX/DLQ (declarative) | Exchanges visible after boot |
| 1.4 | Actuator health (+ liveness/readiness), Flyway baseline per service, UTC JVM default | `/actuator/health` shows `db` and `rabbit` `UP` |
| 1.5 | Gateway skeleton: `/health/{service}` routes only | All services reachable through `:8080` |
| 1.6 | Testcontainers health tests, `scripts/verify-m1.*`, docs | Tests green, verify script green |

**Explicitly out of scope:** business endpoints, Redis, object storage, ArchUnit, coverage gates, frontend.

## M2 — Bidding Core (synchronous slice)

| Stage | Work |
|---|---|
| 2.1 | Package layering (`api` → `application` → `domain` ← `infrastructure`), ArchUnit layering + no-cycle tests |
| 2.2 | `Auction` / `Bid` domain model, Flyway schema, UTC `Clock` bean injected everywhere |
| 2.3 | `POST /api/auctions/{id}/bids`: single ACID transaction, `SELECT … FOR UPDATE` on the auction row, server-side UTC validation |
| 2.4 | Internal auction-seeding endpoint (temporary until `auction.created` arrives in M7) + `GET` current price / bid history |
| 2.5 | Multi-threaded last-second concurrency test against real PostgreSQL (Testcontainers) |
| 2.6 | JaCoCo with `>= 95 %` gate for `bidding-service` |

## M3 — Reliable Events & Fault-Tolerant Closing

| Stage | Work |
|---|---|
| 3.1 | Transactional outbox table written in the bid transaction (`bid.placed`, `bid.outbid`) |
| 3.2 | Outbox relay (`FOR UPDATE SKIP LOCKED`, publisher confirms, mandatory routing) — safe with N replicas |
| 3.3 | Closing scheduler protected by a distributed lock (ShedLock on PostgreSQL): `auction.ending_soon`, `auction.closed` |
| 3.4 | Crash/restart tests: kill relay mid-publish → event still delivered exactly once to a test queue; DLQ routing test |

## M4 — Stateless Real-Time Broadcast

| Stage | Work |
|---|---|
| 4.1 | Add Redis; after commit, publish price update to `auction:{id}` channel |
| 4.2 | WebSocket (STOMP or raw) endpoint; every replica subscribes to Redis and fans out to its local sessions |
| 4.3 | Test with 2 `bidding-service` replicas: bid on replica A → viewer on replica B receives update |

## M5 — Payment Service

| Stage | Work |
|---|---|
| 5.1 | Consumer queue for `auction.closed` with DLX, manual ack, retry policy |
| 5.2 | `payments` table with unique `auction_id` (idempotency), state machine |
| 5.3 | Append-only `payment_audit_log` (DB trigger + revoked UPDATE/DELETE grants) |
| 5.4 | Local mock payment provider with configurable failure rate / latency |
| 5.5 | Duplicate-delivery and failure-simulation tests, ArchUnit, JaCoCo `>= 95 %` |

## M6 — Notification Service

| Stage | Work |
|---|---|
| 6.1 | Consumers for `bid.outbid`, `auction.ending_soon`, `auction.closed`; notification history table |
| 6.2 | Real-time user push (WebSocket via Redis fan-out, same pattern as M4) — target < 1 s |
| 6.3 | Email alerts to a local Mailpit container (no external SMTP) |
| 6.4 | End-to-end latency test (event published → client receives) |

## M7 — Catalog Service

| Stage | Work |
|---|---|
| 7.1 | Add MinIO; `POST /api/artworks` multipart upload → object storage, metadata/URL in DB |
| 7.2 | `POST /api/auctions` + outbox → `auction.created`; bidding-service consumes it (replaces M2 seeding endpoint) |
| 7.3 | `GET /api/auctions` filtering + Redis read cache, invalidated on `bid.placed` / `auction.closed` |
| 7.4 | Watchlist endpoints; tests, ArchUnit, coverage |

## M8 — Gateway & Accessible Frontend

| Stage | Work |
|---|---|
| 8.1 | Full gateway routing (REST + WebSocket), simple token auth, Redis rate limiter |
| 8.2 | React app: browse/filter, artwork detail, live auction room (server-UTC-synced countdown), bid form |
| 8.3 | Instant notifications panel; accessibility pass (large fonts, high contrast, keyboard, ARIA) |

## M9 — Kubernetes, Load Testing & Final Report

| Stage | Work |
|---|---|
| 9.1 | `k8s/` manifests: Deployments (≥ 2 replicas), probes, Services, HPA for `bidding-service` |
| 9.2 | k6 last-60-seconds spike test (2,000 users, 500 bids/s) with p95/p99 thresholds |
| 9.3 | Aggregated coverage gate (`>= 85 %` overall), failover demo (< 10 s) |
| 9.4 | Final `ARCHITECTURE.md`: requirement → code mapping, all ADRs |

---

## Definition of Done (every milestone)

- [ ] All tests green (`scripts/test.ps1` / `scripts/test.sh`).
- [ ] `docker compose up --build` starts cleanly; milestone verify script passes.
- [ ] No guardrail from `AGENTS.md` §3 violated (data isolation, statelessness, UTC, 0 % data loss).
- [ ] `PROGRESS.md` updated; `ARCHITECTURE.md` section + ADRs with relative code links added.

# Implementation Plan — Online Art Auction Platform

> Working plan that the implementing agent follows milestone by milestone.
> It refines (and re-orders) the coarse milestone list in
> [ARCHITECTURE_SPEC.md §8](ARCHITECTURE_SPEC.md) into **small, verifiable, lean stages**.
> Progress is tracked in [PROGRESS.md](../PROGRESS.md); design rationale lives in [ARCHITECTURE.md](../ARCHITECTURE.md).

## Guiding principles for the ordering

1. **Walking skeleton first, then deepen.** Milestone 1 only proves that every deployable unit builds, starts, and can reach its own data store and the broker. No business logic.
2. **Just-in-time infrastructure.** An infrastructure container is introduced in the milestone that first *needs* it (Redis in M4, MinIO in M8). This keeps every milestone lean and every component justified by a working feature.
3. **Riskiest architecture characteristic first.** The bidding engine (concurrency, 0 % data loss, elasticity) is the core quantum, so it comes right after the skeleton.
4. **Early hands-on feedback (Swagger now, Walking UI right after M4).** Swagger UI provides immediate browser-based manual testing for backend APIs starting in M2; a thin, accessible React frontend is introduced in **M5** (right after real-time WebSockets in M4) and grown incrementally in M6–M8 instead of a big-bang UI at the end.
5. **Each service is built "inside-out":** domain → persistence → API → events → tests → fitness functions. Every milestone ends with green tests and a clean `docker compose up --build`.

## Milestone overview

```mermaid
flowchart LR
    M1["M1 Walking skeleton"] --> M2["M2 Bidding core + Swagger"]
    M2 --> M3["M3 Reliable events & closing"]
    M3 --> M4["M4 Real-time broadcast"]
    M4 --> M5["M5 Walking UI (React Live Room)"]
    M5 --> M6["M6 Payment service + UI"]
    M5 --> M7["M7 Notification service + UI"]
    M5 --> M8["M8 Catalog service + Full UI & Gateway"]
    M6 --> M9["M9 Anti-sniping (3s soft-close)"]
    M7 --> M9
    M8 --> M9
    M9 --> M10["M10 Collector Profiles & Switcher"]
    M10 --> M11["M11 K8s, load test, final report"]
```

| # | Milestone | Infra introduced | Main characteristics proven |
|---|---|---|---|
| M1 | Walking skeleton | PostgreSQL, RabbitMQ | Simplicity, data isolation, deployability |
| M2 | Bidding core (synchronous) + Swagger UI | – | Strict concurrency, UTC, testability (≥ 95 %), manual API testing |
| M3 | Reliable events & fault-tolerant closing | DLX/DLQ usage | 0 % data loss, fault tolerance |
| M4 | Stateless real-time broadcast | Redis (Pub/Sub) | Responsiveness, elasticity (multi-replica) |
| M5 | Walking UI (React Live Auction Room) | – | Simplicity & accessibility early; live two-tab manual testing |
| M6 | Payment service + UI status | Mock payment provider | Idempotency, auditability (≥ 95 %) |
| M7 | Notification service + UI alerts | – (reuses Redis Pub/Sub) | Async alerts < 1 s, zero broadcast write amplification |
| M8 | Catalog service + full UI & gateway | Object storage (MinIO), Redis cache | Scalability, browsing < 500 ms, auth & rate limiting |
| M9 | Anti-sniping / Soft-close (5s rule) | – | Fair last-second bidding, UTC atomicity, live countdown sync |
| M10 | Collector Profiles & Switcher | – | Persisted user profiles, frictionless identity switching, session continuity |
| M11 | Kubernetes, load testing, final report | k6, local K8s | Elasticity (HPA), failover < 10 s, coverage gates |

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

## M2 — Bidding Core (synchronous slice) + Swagger UI

| Stage | Work |
|---|---|
| 2.1 | Package layering (`api` → `application` → `domain` ← `infrastructure`), ArchUnit layering + no-cycle + statelessness tests |
| 2.2 | `Auction` / `Bid` domain model, Flyway schema, UTC `Clock` bean injected everywhere |
| 2.3 | `POST /api/auctions/{id}/bids`: single ACID transaction, `SELECT … FOR UPDATE` on the auction row, server-side UTC validation |
| 2.4 | Internal auction-seeding endpoint (temporary until `auction.created` arrives in M8) + `GET` current price / bid history |
| 2.5 | Multi-threaded last-second concurrency test against real PostgreSQL (Testcontainers) |
| 2.6 | JaCoCo with `>= 95 %` gate for `bidding-service` |
| 2.7 | Interactive OpenAPI / Swagger UI (`springdoc-openapi`) for hands-on manual testing in the browser |

## M3 — Reliable Events & Fault-Tolerant Closing

| Stage | Work |
|---|---|
| 3.1 | Transactional outbox table written in the bid transaction (`bid.placed`, `bid.outbid`) |
| 3.2 | Outbox relay (`FOR UPDATE SKIP LOCKED`, publisher confirms, mandatory routing) — safe with N replicas |
| 3.3 | Closing scheduler protected by a distributed lock (ShedLock on PostgreSQL): `auction.ending_soon`, `auction.closed` |
| 3.4 | Crash/restart tests: kill relay mid-publish → event still delivered; DLQ routing test |

## M4 — Stateless Real-Time Broadcast

| Stage | Work |
|---|---|
| 4.1 | Add Redis; after commit, publish price update to `auction:{id}` channel |
| 4.2 | WebSocket endpoint; every replica subscribes to Redis and fans out to its local sessions |
| 4.3 | Test with 2 `bidding-service` replicas: bid on replica A → viewer on replica B receives update |

## M5 — Walking UI (Accessible React Live Auction Room)

**Goal:** bring the frontend online early so every subsequent feature is immediately testable in the browser.

| Stage | Work |
|---|---|
| 5.1 | React + Vite app in `frontend/` containerized in `docker-compose.yml` + gateway WebSocket/REST routing |
| 5.2 | Live Auction Room screen: server-UTC-synced countdown, live current price via WebSocket, bid form, chronological bid history, dev "Seed Test Auction" helper (removed once Catalog arrives in M8) |
| 5.3 | Accessibility baseline for elderly/non-technical users: large readable typography, high contrast, keyboard navigation, ARIA live regions |

## M6 — Payment Service + UI Payment Status

| Stage | Work |
|---|---|
| 6.1 | Consumer queue for `auction.closed` with DLX, manual ack, retry policy |
| 6.2 | `payments` table with unique `auction_id` (idempotency), state machine |
| 6.3 | Append-only `payment_audit_log` (DB trigger + revoked UPDATE/DELETE grants) |
| 6.4 | Local mock payment provider with configurable failure rate / latency |
| 6.5 | Duplicate-delivery and failure-simulation tests, ArchUnit, JaCoCo `>= 95 %`, plus payment status display in UI |

## M7 — Notification Service + UI Instant Alerts

| Stage | Work |
|---|---|
| 7.1 | Consumers for `bid.outbid`, `auction.ending_soon`, `auction.closed`; `notification_db` history table (targeted 1-to-1 rows + single-row `ALL` broadcast for `ending_soon` to avoid N-user write amplification) |
| 7.2 | Real-time user push (WebSocket via Redis fan-out, same pattern as M4) — target `< 1 s` |
| 7.3 | End-to-end `< 1 s` latency test, idempotency, DLQ routing, ArchUnit & coverage (`>= 85 %`) |
| 7.4 | Live notifications bell, unread badge, history drawer, and `< 1 s` toast alerts in MUNA React UI |

## M8 — Catalog Service + Full UI & Gateway

| Stage | Work |
|---|---|
| 8.1 | Add MinIO; `POST /api/artworks` multipart upload → object storage, metadata/URL in DB |
| 8.2 | `POST /api/auctions` + outbox → `auction.created`; `bidding-service` consumes it (replaces M2 seeding endpoint) |
| 8.3 | `GET /api/auctions` **server-side search, filtering, and pagination** (`q` full-text/substring search across title/artist/style, style, price range, closing time, **and active/OPEN-only filtering**) executed in `catalog-service` so closed/expired auctions are never returned and searching works across the full dataset even when many open auctions exist and only a subset is displayed to the user (removing temporary client-side search/filtering & initial-load flash) + Redis read cache, invalidated on `bid.placed` / `auction.closed` |
| 8.4 | Watchlist endpoints; tests, ArchUnit, coverage |
| 8.5 | Full React UI (browse/filter catalog, artwork upload, watchlist) + gateway simple token auth & Redis rate limiter |

## M9 — Anti-Sniping / Soft-Close Countdown Extension (5-Second Rule)

**Goal:** ensure fair last-second bidding by guaranteeing at least 5 seconds remain on the auction clock whenever a valid bid is accepted in the final 5 seconds.

| Stage | Work |
|---|---|
| 9.1 | Domain rule in `bidding-service` (`Auction.placeBid`): if a valid bid is accepted with `endTimeUtc - serverNowUtc < 5s` (configurable minimum window), atomically extend `endTimeUtc = serverNowUtc + 5s` inside the existing `SELECT ... FOR UPDATE` transaction |
| 9.2 | Real-time & event propagation: broadcast updated `endTimeUtc` over Redis Pub/Sub → WebSocket (`BID_PLACED`), publish `auction.extended` (or include `endTimeUtc` in `bid.placed`) so `catalog-service` stays in sync, and reflect the live extension cleanly in the MUNA countdown UI |
| 9.3 | Unit & concurrency tests: prove simultaneous last-3-second bids extend `endTimeUtc` atomically without racing or deadlocking with `AuctionClosingService`, while maintaining `>= 95 %` JaCoCo coverage |

## M10 — Collector Profiles & Profile Switcher

**Goal:** replace manual free-text username editing with persisted collector profiles so users can switch between existing profiles or create a new one (username only) and stay on their last selected profile across page refreshes.

| Stage | Work |
|---|---|
| 10.1 | Backend persistence (inside `catalog-service` / `catalog_db` to preserve the strict 4-service topology): Flyway migration for `collector_profiles` table (`id`, `display_name UNIQUE`, `created_at_utc`), seeded with default demo profiles (e.g., `Maya Rivera`, `Daniel Cohen`, `Elena Rostova`), plus `GET /api/profiles` and `POST /api/profiles` routed via `api-gateway` |
| 10.2 | MUNA UI Profile Switcher: replace the editable name text input with a clean profile pill/button opening a modal/popover to pick any persisted profile or create a new profile (username only, saved to the backend) |
| 10.3 | Refresh continuity & token sync: remember the last selected profile across page reloads (`localStorage`), automatically switch the `Bearer muna:<profile>` header, watchlist, and `/ws/notifications/{userId}` subscription on profile change, plus backend & frontend tests |

## M11 — Kubernetes, Load Testing & Final Report

| Stage | Work |
|---|---|
| 11.1 | `k8s/` manifests: Deployments (≥ 2 replicas), probes, Services, HPA for `bidding-service` |
| 11.2 | k6 last-60-seconds spike test (2,000 users, 500 bids/s) with p95/p99 thresholds |
| 11.3 | Aggregated coverage gate (`>= 85 %` overall), failover demo (`< 10 s`) |
| 11.4 | Final `ARCHITECTURE.md`: requirement → code mapping, all ADRs |

---

## Definition of Done (every milestone)

- [ ] All tests green (`scripts/test.ps1` / `scripts/test.sh`).
- [ ] `docker compose up --build` starts cleanly; milestone verify script passes.
- [ ] No guardrail from `AGENTS.md` §3 violated (data isolation, statelessness, UTC, 0 % data loss).
- [ ] `PROGRESS.md` updated; `ARCHITECTURE.md` section + ADRs with relative code links added.

# PROGRESS.md

Tracks milestone status and the technology register. Detailed stages: [docs/IMPLEMENTATION_PLAN.md](docs/IMPLEMENTATION_PLAN.md).
Final architecture report and trade-offs: [ARCHITECTURE.md](ARCHITECTURE.md).

## Milestones

| # | Milestone | Status |
|---|---|---|
| M1 | Walking skeleton (infra + service skeletons + health) | ✅ Done |
| M2 | Bidding core (synchronous, concurrency-safe) + Swagger UI | ✅ Done |
| M3 | Reliable events (outbox, DLQ) & fault-tolerant closing | ✅ Done |
| M4 | Stateless real-time broadcast (Redis Pub/Sub) | ✅ Done |
| M5 | Walking UI (Accessible React Live Auction Room — MUNA) | ✅ Done |
| M6 | Payment service (idempotent, append-only audit) + UI status | ✅ Done |
| M7 | Notification service (< 1 s live alerts, zero-fanout broadcasts) + UI bell & toasts | ✅ Done |
| M8 | Catalog service (SeaweedFS S3, Redis cache, server-side search, watchlist) + full UI & gateway | ✅ Done |
| M9 | Anti-sniping / soft-close countdown extension (5-second rule) | ✅ Done |
| M10 | Collector profiles & profile switcher (persisted profiles, reload continuity) | ✅ Done |
| M11 | Kubernetes, load testing, coverage gates, final report | ✅ Done |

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

## M2 checklist

- [x] Hexagonal layering (`api` → `application` → `domain` ← `infrastructure`) with pure Java domain
- [x] ArchUnit fitness tests: layering, zero cyclic dependencies, no static mutable state
- [x] Flyway `V2__bidding_schema.sql` (`auctions` + `bids` with `UNIQUE(auction_id, sequence_number)`)
- [x] Pessimistic row-locking (`SELECT ... FOR UPDATE`) bid placement with server-side UTC `Clock`
- [x] REST endpoints (`POST/GET /api/auctions/{id}/bids`, `GET /api/auctions/{id}`, temporary `POST /api/internal/auctions`) + gateway route
- [x] Multi-threaded concurrency tests against real PostgreSQL (identical race, escalating storm, last-second UTC deadline)
- [x] JaCoCo `>= 95%` coverage gate passing (**100%** line & instruction coverage, **94.23%** branch coverage)
- [x] All tests green (`:bidding-service:check` + `:api-gateway:test`) and `scripts/verify-m1.ps1` + `scripts/verify-m2.ps1` green
- [x] Interactive Swagger UI (`springdoc-openapi 3.3.0`) manually verified in browser on `:8082` (direct + seeding) and `:8080` (via `api-gateway`)

## M3 checklist

- [x] Flyway `V3__outbox_and_closing.sql` (`outbox_events`, `shedlock`, `ending_soon_notified`, `closed_at_utc`)
- [x] Transactional outbox writes (`bid.placed`, `bid.outbid`, `auction.ending_soon`, `auction.closed`) inside the same ACID transaction
- [x] Multi-replica-safe `OutboxRelay` (`FOR UPDATE SKIP LOCKED` + RabbitMQ correlated publisher confirms + persistent delivery)
- [x] Distributed ShedLock auction closing & ending-soon schedulers (`FOR UPDATE SKIP LOCKED`, server-side UTC)
- [x] Real PostgreSQL + RabbitMQ Testcontainers tests: all 4 event contracts, publish-failure recovery (0% data loss), DLQ routing (`auction.events.dlx` → `auction.events.dlq`)
- [x] JaCoCo `>= 95%` coverage gate passing (**100%** line & instruction coverage, **94.44%** branch coverage)
- [x] Live Docker Compose verification (`scripts/verify-m2.ps1` 8/8 + `scripts/verify-m3.ps1` 9/9 passed)

## M4 checklist

- [x] Added `redis:7.2-alpine` on the `data` network (isolated from `api-gateway`) and included `redis` in `bidding-service` readiness probe
- [x] After-commit real-time broadcasting (`BID_PLACED`, `AUCTION_CLOSED`) via Redis Pub/Sub (`bidding:auction:*`)
- [x] Raw JSON WebSocket endpoint `/ws/auctions/{auctionId}` (with initial `AUCTION_SNAPSHOT` on connect) proxied via `api-gateway`
- [x] Real 2-replica cross-instance Testcontainers test (bid & close on Replica A → live WebSocket updates on Replica B)
- [x] JaCoCo `>= 95%` coverage gate passing (**100%** line coverage, **99.96%** instruction coverage)
- [x] Live Docker Compose verification (`scripts/verify-m4.ps1` — 8/8 checks passed)

## M5 checklist

- [x] **MUNA** React 19 + Vite + TypeScript web app in `frontend/` using the user-provided MUNA logo and botanical/gold/ochre/mint palette (`#0C3B2E`, `#6D9773`, `#B46617`, `#FFBA00`, `#EBF9F0`)
- [x] Offline-bundled expressive calligraphy/display typography (`@fontsource/fraunces`) + high-legibility UI font (`@fontsource/plus-jakarta-sans`), WCAG AAA contrast, large touch targets, `aria-live` announcements
- [x] Live Auction Room: server-UTC-synced countdown, live WebSocket price/closing updates, quick-bid buttons, chronological bid history, one-click test auction creation & shareable `?auction=<uuid>` room link
- [x] Multi-stage `frontend/Dockerfile` (`node:22-alpine` → `nginx:1.27-alpine`) added to `docker-compose.yml` (`http://localhost:3000`) with WebSocket proxy & CORS alignment
- [x] Vitest unit tests (`3/3` passed), `scripts/verify-m5.ps1` (`6/6` passed), and full live browser QA pass (`5/5` passed without reloads)

## M6 checklist

- [x] Flyway `V2__payment_schema.sql`: `payments` (`auction_id UNIQUE`) + `payment_audit_log` protected by PostgreSQL `BEFORE UPDATE` / `BEFORE DELETE` triggers
- [x] Hexagonal layering in `payment-service` + ArchUnit fitness tests (layering, zero cycles, no static mutable state)
- [x] RabbitMQ durable quorum consumer (`payment.auction.closed` → `auction.events.dlx`) handling `auction.closed` idempotently
- [x] Local `MockPaymentGateway` with simulated authorization latency (`1200ms`) and deterministic decline simulation (`0002` / `decline`)
- [x] Gateway `/api/payments/**` routing + MUNA winner `Complete Payment ↗` CTA & single-viewport `PaymentCheckoutView` (mock methods, processing spinner, receipt, decline retry, live audit log)
- [x] JaCoCo `>= 95%` coverage gate passing (**99.2%** line coverage, **99.26%** instruction coverage)
- [x] Live end-to-end verification (`scripts/verify-m6.ps1` — 8/8 checks passed across `bidding-service` → RabbitMQ → `payment-service`)

## M7 checklist

- [x] Flyway `V2__notification_schema.sql`: `notifications` table (`source_event_id UNIQUE`, composite index `(recipient_id, created_at_utc DESC)`) in isolated `notification_db`
- [x] Hexagonal layering in `notification-service` + ArchUnit fitness tests (layering, pure domain, zero cycles, no mutable static state)
- [x] Durable RabbitMQ quorum consumer (`notification.auction.events` → `auction.events.dlx`) handling `bid.outbid`, `auction.ending_soon`, and `auction.closed` idempotently
- [x] Zero write-amplification broadcast design: `auction.ending_soon` stores 1 shared row (`recipient_id = 'ALL'`) and fans out over Redis Pub/Sub (`notification:broadcast`)
- [x] Stateless `< 1 s` WebSocket push (`/ws/notifications/{userId}`) via Redis Pub/Sub + REST feed & read-state API routed via `api-gateway` (`/api/notifications/**`, `/ws/notifications/**`)
- [x] MUNA live notifications UI: sidebar & room bell with unread badge, single-viewport Notifications Drawer, and `< 1 s` live toast alerts with quick navigation
- [x] JaCoCo `>= 85%` coverage gate passing (**92.41%** line coverage, **94.98%** instruction coverage) across 17/17 tests (real PostgreSQL + RabbitMQ + Redis Testcontainers)
- [x] Live end-to-end verification (`scripts/verify-m7.ps1`) against running Docker Compose stack

## M8 checklist

- [x] Added `chrislusf/seaweedfs:3.85` (`object-storage`) S3-compatible object storage container on `data` network for high-resolution artwork images (never stored in PostgreSQL)
- [x] Flyway `V2__catalog_schema.sql`: `artworks`, `catalog_auctions`, `watchlist_items`, and transactional `outbox_events` in isolated `catalog_db`
- [x] Hexagonal layering in `catalog-service` + ArchUnit fitness tests (layering, pure domain, zero cycles, no mutable static state)
- [x] `POST /api/artworks` multipart upload to S3 + `GET /api/artworks/{id}/image` streaming + startup curated gallery seeding (4 MUNA paintings including 60-day anchor lot)
- [x] `POST /api/auctions` + transactional outbox (`auction.created`) consumed idempotently by `bidding-service` (`bidding.auction.created` quorum queue)
- [x] `GET /api/auctions` **server-side search (`q`), style/price/closing-time/watchlist filters, pagination, and active/OPEN-only filtering** + O(1) versioned Redis read cache invalidated on `auction.created`, `bid.placed`, and `auction.closed`
- [x] Server-side watchlist CRUD (`GET/POST/DELETE /api/watchlist`) replacing browser `localStorage`
- [x] `api-gateway` catalog routes, Bearer token auth filter (`Bearer muna:<userId>`), and Redis-backed sliding-window rate limiter (`X-RateLimit-*` + `429`)
- [x] Full MUNA React UI wired to `catalog-service` (removed temporary `/dev-seed/auctions` proxy; added real image file upload in Sell Art)
- [x] JaCoCo `>= 85%` coverage gate passing (**89.42%** line coverage, **88.08%** instruction coverage) across 11/11 tests + live `scripts/verify-m8.ps1`

## M9 checklist

- [x] Atomic 5-second soft-close domain rule in `Auction.placeBid`: valid bids accepted with `< 5s` remaining extend `endTimeUtc = serverNowUtc + 5s` inside `SELECT ... FOR UPDATE`
- [x] Real-time & event propagation: `PlaceBidResponse` (`endTimeUtc`, `extended`), Redis Pub/Sub → WebSocket live countdown sync, `bid.placed` → `catalog-service` monotonic `endTimeUtc` sync, and MUNA `AuctionRoomView` extension feedback
- [x] Unit & multi-threaded concurrency tests (`AuctionDomainTest`, `BiddingConcurrencyIntegrationTest`, `AntiSnipingAndCreatedEventIntegrationTest`) proving zero races/deadlocks with `AuctionClosingService` while passing the `>= 95%` JaCoCo gate (34/34 tests passed)
- [x] Live end-to-end verification (`scripts/verify-m9.ps1`) against running Docker Compose stack

## M10 checklist

- [x] Flyway `V3__collector_profiles.sql` in `catalog_db` (`collector_profiles` table seeded with `Maya Rivera`, `Daniel Cohen`, `Elena Rostova`) — preserves strict 4-service topology
- [x] `GET /api/profiles` and `POST /api/profiles` (idempotent case-insensitive creation, blank validation) in `catalog-service`, routed via `api-gateway`
- [x] MUNA `ProfileSwitcherModal` replacing manual text inputs in Catalog sidebar and Auction Room topbar, with `localStorage` reload continuity and instant auth/watchlist/WebSocket sync
- [x] Backend Testcontainers + ArchUnit + JaCoCo (`12/12` passed, gate `>= 85%`), frontend Vitest (`3/3` passed), and live `scripts/verify-m10.ps1`

## M11 checklist

- [x] Local Kubernetes manifests in `k8s/` (`00-namespace-and-config.yaml`, `10-infrastructure.yaml`, `20-services.yaml` with `replicas: 2` + tight probes, `30-hpa.yaml` targeting `bidding-service` `2..10` replicas)
- [x] Containerized k6 last-60-seconds spike test (`load-tests/last-60s-spike.js`, `scripts/run-load-test.ps1`) — live run passed all thresholds (`bid p95 = 78.89ms < 200ms`, `browse p95 = 74.01ms < 500ms`, `0.00%` 5xx)
- [x] Live 2-replica `bidding-service` failover test (`docker-compose.ha.yml`, `scripts/verify-m11.ps1`): `SIGKILL` recovery in **`0.76s`** (`< 10s` SLO) with `0%` data loss
- [x] Aggregated JaCoCo coverage gate (`scripts/verify-coverage.ps1`): **95.03% overall** (**100.00%** bidding, **99.20%** payment, **92.41%** notification, **89.95%** catalog)
- [x] Final [ARCHITECTURE.md](ARCHITECTURE.md) report with architecture structure, code references, trade-offs, measured results, and GenAI transparency section, plus updated [README.md](README.md)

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
| Pub/Sub + read cache | Redis 7.2 (alpine) | M4 | Stateless WebSocket fan-out across replicas; catalog cache in M8 |
| Object storage | SeaweedFS 3.85 (S3 gateway, `io.minio:minio:8.5.17` SDK) | M8 | S3-compatible local high-res image storage (Docker Hub fallback after MinIO image deprecation) |
| Load testing | k6 (`grafana/k6:0.56.0` in Docker) | M11 | Scriptable last-60s spike tests with p95/p99 thresholds |
| Orchestration | Kubernetes manifests + HPA (`autoscaling/v2`) | M11 | `replicas: 2`, `< 10s` failover probes, independent `bidding-service` scaling (`2..10`) |
| Architecture tests | ArchUnit 1.4.0 | M2 | Layering, no-cycle, and statelessness fitness functions |
| Coverage | JaCoCo 0.8.12 | M2 | ≥ 95 % bidding/payment, ≥ 85 % overall |
| API Docs / Manual UI | springdoc-openapi 3.3.0 (Swagger UI) | M2 | Interactive browser testing for backend APIs |
| Distributed scheduler lock | ShedLock 7.12.0 (PostgreSQL JDBC) | M3 | Coordinates auction closing across stateless replicas |
| Frontend | React 19, Vite 6, TypeScript, Nginx 1.27, Vitest | M5 | MUNA accessible live auction room with offline-bundled fonts |

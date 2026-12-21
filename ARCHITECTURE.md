# ARCHITECTURE.md — Online Art Auction Platform

> Living design report. Each milestone adds a section with direct links to the code that
> realises it and short ADRs explaining the trade-offs. Requirements: [docs/ARCHITECTURE_SPEC.md](docs/ARCHITECTURE_SPEC.md).
> Delivery plan: [docs/IMPLEMENTATION_PLAN.md](docs/IMPLEMENTATION_PLAN.md).

## Architecture at a glance

Hybrid **service-based + event-driven** architecture, partitioned by domain: 4 backend services,
1 API gateway, and 1 React frontend (**MUNA**). Services never share a database; they integrate only via the
`auction.events` RabbitMQ topic exchange (async) or HTTP APIs (sync).

![MUNA System Architecture](docs/architecture-diagram.svg)

> Additional Mermaid topology, sequence, and Kubernetes HPA diagrams live in [docs/ARCHITECTURE_DIAGRAMS.md](docs/ARCHITECTURE_DIAGRAMS.md).

```mermaid
flowchart TB
    client["Browser"] -->|":8080 only"| gw["api-gateway"]
    subgraph edge["Docker network: edge"]
        gw
        cat["catalog-service"]
        bid["bidding-service"]
        notif["notification-service"]
        pay["payment-service"]
    end
    gw --> cat & bid & notif & pay
    subgraph data["Docker network: data"]
        pg[("PostgreSQL<br/>catalog_db, bidding_db,<br/>notification_db, payment_db")]
        mq{{"RabbitMQ<br/>vhost auction<br/>auction.events + DLX"}}
    end
    cat & bid & notif & pay --> pg
    cat & bid & notif & pay --> mq
```

---

## Milestone 1 — Walking Skeleton

**Goal:** every deployable unit builds, starts with one command and proves connectivity to its own
data store and to the broker. No business logic (by design — see the lean plan).

### What was built

| Concern | Implementation |
|---|---|
| Monorepo / build | Gradle multi-project: [settings.gradle](settings.gradle), shared conventions in [build.gradle](build.gradle). No shared code module (only build conventions) to avoid compile-time coupling between services. |
| Container images | One multi-stage [Dockerfile](Dockerfile) parameterised by `SERVICE`; JDK+Gradle only inside the build stage, non-root JRE runtime, `TZ=UTC`. |
| Orchestration | [docker-compose.yml](docker-compose.yml): PostgreSQL, RabbitMQ, 4 services, gateway; health-gated startup (`depends_on: service_healthy`). |
| Database per service | [01-create-service-databases.sh](infra/postgres/init/01-create-service-databases.sh): one role + one owned database per service, `CONNECT` revoked from `PUBLIC`. |
| Schema ownership | Flyway baseline per service, e.g. [bidding V1__baseline.sql](services/bidding-service/src/main/resources/db/migration/V1__baseline.sql); Hibernate is `ddl-auto: validate` only. |
| Broker topology | [definitions.json](infra/rabbitmq/definitions.json) + [rabbitmq.conf](infra/rabbitmq/rabbitmq.conf): vhost `auction`, one user per service with prefix-scoped permissions, durable `auction.events` topic exchange, `auction.events.dlx` → `auction.events.dlq` (quorum). |
| Health | Spring Boot Actuator, e.g. [bidding application.yml](services/bidding-service/src/main/resources/application.yml): `/actuator/health` (db + rabbit), `/liveness`, `/readiness` (readiness includes db + rabbit). |
| Gateway | [api-gateway application.yml](services/api-gateway/src/main/resources/application.yml): routes `/health/{service}` → `{service}/actuator/health`. |
| UTC | JVM default zone forced in every `main` (e.g. [BiddingServiceApplication.java](services/bidding-service/src/main/java/com/artauction/bidding/BiddingServiceApplication.java)), `-Duser.timezone=UTC`, Hibernate `jdbc.time_zone=UTC`, `TIMESTAMPTZ` columns. |

### Tests & fitness functions (real containers)

* [InfrastructureContainers.java](services/bidding-service/src/test/java/com/artauction/bidding/InfrastructureContainers.java) — Testcontainers PostgreSQL + RabbitMQ provisioned with the **same** init script and broker definitions as Compose, so tests use the real per-service roles/users.
* [HealthIntegrationTest.java](services/bidding-service/src/test/java/com/artauction/bidding/HealthIntegrationTest.java) — boots the service and asserts health/readiness/liveness with `db` and `rabbit` `UP`.
* [DataIsolationIntegrationTest.java](services/bidding-service/src/test/java/com/artauction/bidding/DataIsolationIntegrationTest.java) — **fitness function for guardrail 1**: the service role connects to its own DB and is rejected (`SQLSTATE 42501`) by every other service's DB.
* [GatewayHealthRoutingTest.java](services/api-gateway/src/test/java/com/artauction/gateway/GatewayHealthRoutingTest.java) — gateway forwards each health route to a real HTTP backend; unknown routes return 404.
* End-to-end: [verify-m1.ps1](scripts/verify-m1.ps1) / [verify-m1.sh](scripts/verify-m1.sh) check container health, health via gateway, the full 4×4 DB-access matrix, broker topology, and that the gateway cannot resolve data-tier hosts.

(The same three test classes exist in every domain service package.)

### ADRs (Milestone 1)

**ADR-005: PostgreSQL, one instance with database-per-service and role-per-service**
* *Context:* guardrail 1 needs strict data isolation; later milestones need row locking (`SELECT … FOR UPDATE`, `SKIP LOCKED`) for bids/outbox and an append-only audit log.
* *Decision:* PostgreSQL 17. Locally, one container hosts four databases, each owned by a dedicated role; `CONNECT` is revoked from `PUBLIC`, so cross-service access is impossible rather than merely discouraged (verified by tests).
* *Trade-off:* a single local instance is a shared failure point and shared resource pool, accepted for a lean, laptop-friendly setup. Because each service only knows its own JDBC URL, moving a database to its own server (e.g. in K8s) is a configuration change, not a code change.

**ADR-006: Declarative RabbitMQ topology with per-service users**
* *Decision:* RabbitMQ 4.1 with topology imported from a versioned `definitions.json`; quorum queues as default type; DLX/DLQ exists from day one.
* *Trade-off:* definitions must be kept in sync with code (and contain hashed local dev passwords), in exchange for a reproducible broker that grader and tests see identically. Permissions are prefix-scoped (`<service>.*` queues, publish only to `auction.events`) — slightly more friction when adding queues, but services cannot consume each other's queues.

**ADR-007: Spring Cloud Gateway as API gateway**
* *Decision:* Spring Cloud Gateway (reactive) — same stack as the services, native WebSocket proxying and a Redis rate limiter for M8.
* *Trade-off:* heavier JVM footprint than Nginx/Traefik, accepted for testable Java routing/auth code and stack uniformity (simplicity for developers).

**ADR-008: Two Docker networks (edge / data)**
* *Decision:* the gateway sits only on `edge`; services sit on `edge` + `data`; PostgreSQL and RabbitMQ only on `data`. Only port 8080 (and the RabbitMQ admin UI) is published.
* *Trade-off:* one more concept in the Compose file, in exchange for the entry point being physically unable to reach data stores.

**ADR-009: Just-in-time infrastructure**
* *Decision:* Redis (pub/sub + cache) arrives in M4 and object storage in M7, when the first feature needs them, instead of being started idle in M1.
* *Trade-off:* the Compose file changes across milestones, but every component is introduced together with the feature and tests that justify it.

---

## Milestone 2 — Bidding Core (Synchronous Slice)

**Goal:** implement the core concurrency-safe bidding engine in `bidding-service` with clean hexagonal layering, server-side UTC enforcement, multi-threaded concurrency tests against real PostgreSQL, ArchUnit modularity gates, and JaCoCo `>= 95%` coverage enforcement.

### What was built

| Concern | Implementation |
|---|---|
| Clean layering | `api` → `application` → `domain` ← `infrastructure` inside `services/bidding-service`. The `domain` package ([Auction.java](services/bidding-service/src/main/java/com/artauction/bidding/domain/Auction.java), [Bid.java](services/bidding-service/src/main/java/com/artauction/bidding/domain/Bid.java), [BidPlacedResult.java](services/bidding-service/src/main/java/com/artauction/bidding/domain/BidPlacedResult.java)) is pure Java with zero Spring or JPA imports. |
| Schema & ordering | [V2__bidding_schema.sql](services/bidding-service/src/main/resources/db/migration/V2__bidding_schema.sql) creates `auctions` and `bids` with `UNIQUE (auction_id, sequence_number)` and `CHECK` constraints on prices and UTC windows. |
| Concurrency control | [SpringDataAuctionRepository.java](services/bidding-service/src/main/java/com/artauction/bidding/infrastructure/persistence/SpringDataAuctionRepository.java) uses `@Lock(LockModeType.PESSIMISTIC_WRITE)` (`SELECT ... FOR UPDATE`), orchestrated inside a single `@Transactional` boundary in [BiddingService.java](services/bidding-service/src/main/java/com/artauction/bidding/application/BiddingService.java). |
| Server-side UTC | [ClockConfig.java](services/bidding-service/src/main/java/com/artauction/bidding/infrastructure/config/ClockConfig.java) injects `Clock.systemUTC()`. `BiddingService.placeBid` captures `clock.instant()` *after* acquiring the row lock so timestamp order matches commit order. |
| REST API & error mapping | [BiddingController.java](services/bidding-service/src/main/java/com/artauction/bidding/api/BiddingController.java) exposes `POST /api/auctions/{auctionId}/bids`, `GET /api/auctions/{auctionId}`, and `GET /api/auctions/{auctionId}/bids`; [InternalAuctionController.java](services/bidding-service/src/main/java/com/artauction/bidding/api/InternalAuctionController.java) provides a temporary internal seeding endpoint (not routed via `api-gateway`, replaced by `auction.created` in M7); [ApiExceptionHandler.java](services/bidding-service/src/main/java/com/artauction/bidding/api/ApiExceptionHandler.java) maps domain violations to RFC 7807 `ProblemDetail`. |
| Gateway routing | [api-gateway application.yml](services/api-gateway/src/main/resources/application.yml) routes `/api/auctions/{auctionId}`, `/api/auctions/{auctionId}/bids`, and Swagger UI (`/swagger-ui/**`, `/v3/api-docs/**`) to `bidding-service` while keeping `/api/internal/**` unexposed. |
| Interactive API docs | [OpenApiConfig.java](services/bidding-service/src/main/java/com/artauction/bidding/infrastructure/config/OpenApiConfig.java) (`springdoc-openapi 3.3.0`) exposes Swagger UI at `http://localhost:8082/swagger-ui/index.html` (direct, including dev seeding) and `http://localhost:8080/swagger-ui/index.html` (via `api-gateway`). |

### Tests & fitness functions

* [ModularityArchitectureTest.java](services/bidding-service/src/test/java/com/artauction/bidding/ModularityArchitectureTest.java) — ArchUnit fitness function enforcing clean layering, zero cyclic dependencies across slices, and no static mutable collections/maps (guardrails 2 & 8).
* [AuctionDomainTest.java](services/bidding-service/src/test/java/com/artauction/bidding/domain/AuctionDomainTest.java) — unit tests covering all domain invariants, UTC window boundaries, money scale validation, and outbid tracking.
* [BiddingApiIntegrationTest.java](services/bidding-service/src/test/java/com/artauction/bidding/BiddingApiIntegrationTest.java) — HTTP + Testcontainers PostgreSQL integration tests covering the full bid lifecycle and all 400/404/409 error paths.
* [BiddingConcurrencyIntegrationTest.java](services/bidding-service/src/test/java/com/artauction/bidding/BiddingConcurrencyIntegrationTest.java) — multi-threaded concurrency tests against real PostgreSQL: (1) 20 simultaneous identical bids → exactly 1 accepted, 19 rejected; (2) 20 simultaneous escalating bids → strict contiguous sequence `1..N`, strictly increasing amounts, highest bid guaranteed to win, zero deadlocks; (3) 16 concurrent threads straddling a 350ms UTC deadline → zero bids accepted at or after `endTimeUtc`.
* **Coverage gate:** [bidding-service/build.gradle](services/bidding-service/build.gradle) enforces `>= 95%` line coverage via `jacocoTestCoverageVerification` (achieved: **100%** line & instruction coverage, **94.23%** branch coverage).
* **End-to-end:** [verify-m2.ps1](scripts/verify-m2.ps1) / [verify-m2.sh](scripts/verify-m2.sh) verify gateway isolation of `/api/internal/**`, seeding, placing bids via `:8080`, too-low rejection, and chronological history.

### ADRs (Milestone 2)

**ADR-010: Pessimistic Row Locking (`SELECT ... FOR UPDATE`) over Optimistic Locking (`@Version`) for Bid Placement**
* *Context:* during the final 60 seconds of an auction, hundreds of bids/sec target the *same* auction row (high contention).
* *Decision:* acquire an exclusive PostgreSQL row lock (`LockModeType.PESSIMISTIC_WRITE`) on the `auctions` row inside a short ACID transaction, then read server UTC time and persist the bid with a monotonic `sequence_number`.
* *Trade-off:* concurrent bids on the same auction queue briefly at the database row lock instead of failing fast with `OptimisticLockException`. Under high last-second contention, optimistic locking causes retry storms and unpredictable latency, whereas short row-locked transactions serialize cleanly with zero retries and preserve exact chronological ordering (`ADR-002`).

**ADR-011: Hexagonal Layering with Pure Java Domain & ArchUnit Enforcement**
* *Context:* `AGENTS.md` guardrail 8 requires automated modularity and zero-cycle checks, and guardrail 2 forbids in-memory state.
* *Decision:* separate `bidding-service` into `domain`, `application`, `infrastructure`, and `api` packages, keep `domain` free of Spring/JPA annotations, and enforce boundaries automatically in CI/test via ArchUnit.
* *Trade-off:* small mapping boilerplate between domain objects and JPA entities (`AuctionJpaEntity` / `BidJpaEntity`), in exchange for instant framework-free unit tests, clean domain invariants, and automated drift prevention.

---

## Milestone 3 — Reliable Events & Fault-Tolerant Closing

**Goal:** guarantee 0% event data loss for bids and auction closing even across broker outages or node crashes, and implement fault-tolerant, multi-replica-safe auction closing using server-side UTC time.

### What was built

| Concern | Implementation |
|---|---|
| Schema & distributed lock table | [V3__outbox_and_closing.sql](services/bidding-service/src/main/resources/db/migration/V3__outbox_and_closing.sql) adds `ending_soon_notified` and `closed_at_utc` to `auctions`, creates `outbox_events` (with a partial index on unpublished rows), and creates the `shedlock` table. |
| Event contracts & domain closing | [BiddingEvents.java](services/bidding-service/src/main/java/com/artauction/bidding/domain/BiddingEvents.java) defines `bid.placed`, `bid.outbid`, `auction.ending_soon`, and `auction.closed` matching [ARCHITECTURE_SPEC.md](docs/ARCHITECTURE_SPEC.md) §6; [Auction.java](services/bidding-service/src/main/java/com/artauction/bidding/domain/Auction.java) implements `close(Instant)`, `markEndingSoonNotified()`, and `isReserveMet()`. |
| Atomic outbox writes | [BiddingService.java](services/bidding-service/src/main/java/com/artauction/bidding/application/BiddingService.java) and [AuctionClosingService.java](services/bidding-service/src/main/java/com/artauction/bidding/application/AuctionClosingService.java) write `outbox_events` inside the **same** `@Transactional` boundary as the bid or auction-closing update. |
| Multi-replica outbox relay | [OutboxRelay.java](services/bidding-service/src/main/java/com/artauction/bidding/application/OutboxRelay.java) claims unpublished batches via `SELECT ... FOR UPDATE SKIP LOCKED` ([SpringDataOutboxRepository.java](services/bidding-service/src/main/java/com/artauction/bidding/infrastructure/persistence/SpringDataOutboxRepository.java)) and marks `published_at_utc` only after [RabbitEventPublisher.java](services/bidding-service/src/main/java/com/artauction/bidding/infrastructure/messaging/RabbitEventPublisher.java) receives a synchronous RabbitMQ publisher confirm (`correlated`, persistent delivery). |
| Fault-tolerant closing scheduler | [SchedulingConfig.java](services/bidding-service/src/main/java/com/artauction/bidding/infrastructure/config/SchedulingConfig.java) configures PostgreSQL-backed ShedLock (`usingDbTime()`); [BiddingScheduler.java](services/bidding-service/src/main/java/com/artauction/bidding/infrastructure/messaging/BiddingScheduler.java) guards `checkEndingSoon` and `closeExpired` with `@SchedulerLock`, while queries also use `FOR UPDATE SKIP LOCKED` to avoid deadlocks with live last-second bids. |
| Broker DLX permissions | [definitions.json](infra/rabbitmq/definitions.json) grants service users `write` on `auction.events.dlx` so consumer queues can declare dead-letter routing into `auction.events.dlq`. |

### Tests & fitness functions

* [ReliableEventsIntegrationTest.java](services/bidding-service/src/test/java/com/artauction/bidding/ReliableEventsIntegrationTest.java) — real PostgreSQL + RabbitMQ Testcontainers tests proving: (1) all 4 event contracts (`bid.placed`, `bid.outbid`, `auction.ending_soon`, `auction.closed`) are published with exact JSON fields and UTC timestamps; (2) simulated broker outage leaves outbox rows unpublished and recovers with 0% data loss; (3) rejected messages on a DLX-backed quorum queue route through `auction.events.dlx` into `auction.events.dlq`.
* [RabbitEventPublisherTest.java](services/bidding-service/src/test/java/com/artauction/bidding/infrastructure/messaging/RabbitEventPublisherTest.java) — verifies broker nack and confirmation timeout both raise exceptions so outbox rows are never prematurely marked published.
* **Coverage gate:** `jacocoTestCoverageVerification` (`>= 95%`) passed with **100%** line coverage (418/418), **100%** instruction coverage (1913/1913), and **94.44%** branch coverage.
* **End-to-end:** [verify-m3.ps1](scripts/verify-m3.ps1) / [verify-m3.sh](scripts/verify-m3.sh) seed a 4-second auction, place 2 bids via `api-gateway`, wait for automatic ShedLock closing, and verify all 4 event types are published in `outbox_events` with 0 unpublished rows remaining.

### ADRs (Milestone 3)

**ADR-012: Transactional Outbox with `FOR UPDATE SKIP LOCKED` + Publisher Confirms over Direct Broker Publish**
* *Context:* publishing to RabbitMQ directly inside a bid handler risks losing events if the service crashes after DB commit (or publishing phantom events if the DB rolls back).
* *Decision:* persist events in `outbox_events` inside the same PostgreSQL transaction as the state change; relay them asynchronously using `FOR UPDATE SKIP LOCKED` and synchronous RabbitMQ publisher confirms before setting `published_at_utc`.
* *Trade-off:* adds ~250ms polling latency and at-least-once delivery semantics (consumers must be idempotent, which we enforce in M6–M8), in exchange for guaranteed **0% data loss** and effortless horizontal scaling across N replicas.

**ADR-013: PostgreSQL ShedLock + `FOR UPDATE SKIP LOCKED` for Auction Closing**
* *Context:* `bidding-service` must remain 100% stateless and run multiple replicas without duplicate closing work or deadlocking against last-second bids.
* *Decision:* coordinate scheduled closing sweeps across replicas using ShedLock backed by PostgreSQL (`usingDbTime()`), and lock individual expired auction rows with `FOR UPDATE SKIP LOCKED`.
* *Trade-off:* closing occurs within ~1s of `endTimeUtc` rather than at the exact millisecond (note: late bids are *already* rejected at the exact millisecond by server-side UTC validation in `Auction.placeBid`), in exchange for zero in-memory timers and automatic failover if a replica dies.

---

## Milestone 4 — Stateless Real-Time Broadcast

**Goal:** deliver live auction price and closing updates to all connected viewers across **all** running `bidding-service` replicas while keeping every replica 100% stateless with respect to auction data.

### What was built

| Concern | Implementation |
|---|---|
| Redis Pub/Sub infrastructure | [docker-compose.yml](docker-compose.yml) introduces `redis:7.2-alpine` on the `data` network (unreachable from `api-gateway`); [bidding application.yml](services/bidding-service/src/main/resources/application.yml) includes `redis` in `/actuator/health/readiness`. |
| Domain broadcast contract | [AuctionRealtimeUpdate.java](services/bidding-service/src/main/java/com/artauction/bidding/domain/AuctionRealtimeUpdate.java) (`AUCTION_SNAPSHOT`, `BID_PLACED`, `AUCTION_CLOSED`) and [RealTimeBroadcaster.java](services/bidding-service/src/main/java/com/artauction/bidding/domain/RealTimeBroadcaster.java) keep Redis and WebSocket APIs out of `domain`. |
| After-commit publishing | [BiddingService.java](services/bidding-service/src/main/java/com/artauction/bidding/application/BiddingService.java) and [AuctionClosingService.java](services/bidding-service/src/main/java/com/artauction/bidding/application/AuctionClosingService.java) broadcast strictly via `TransactionSynchronization.afterCommit()` so rolled-back or rejected bids never notify viewers. |
| Redis fan-out & WebSocket | [RedisRealTimeBroadcaster.java](services/bidding-service/src/main/java/com/artauction/bidding/infrastructure/realtime/RedisRealTimeBroadcaster.java) publishes JSON to `bidding:auction:<id>`; [RealtimeWebSocketConfig.java](services/bidding-service/src/main/java/com/artauction/bidding/infrastructure/realtime/RealtimeWebSocketConfig.java) + [RedisPubSubListener.java](services/bidding-service/src/main/java/com/artauction/bidding/infrastructure/realtime/RedisPubSubListener.java) subscribe to `bidding:auction:*` on every replica and fan out to local `/ws/auctions/{auctionId}` sessions via [AuctionWebSocketHandler.java](services/bidding-service/src/main/java/com/artauction/bidding/infrastructure/realtime/AuctionWebSocketHandler.java) (which also sends an authoritative `AUCTION_SNAPSHOT` on connect). |
| Gateway WebSocket proxy | [api-gateway application.yml](services/api-gateway/src/main/resources/application.yml) proxies `ws://localhost:8080/ws/auctions/**` to `bidding-service`. |

### Tests & fitness functions

* [RealTimeBroadcastIntegrationTest.java](services/bidding-service/src/test/java/com/artauction/bidding/RealTimeBroadcastIntegrationTest.java) — boots **two independent** `bidding-service` replicas against real PostgreSQL + RabbitMQ + Redis Testcontainers, connects a WebSocket viewer to **Replica B**, places a bid and closes the auction on **Replica A**, and proves Replica B delivers `AUCTION_SNAPSHOT`, `BID_PLACED`, and `AUCTION_CLOSED` (and zero broadcasts on rejected `409` bids).
* [RealtimeComponentsUnitTest.java](services/bidding-service/src/test/java/com/artauction/bidding/infrastructure/realtime/RealtimeComponentsUnitTest.java) — tests Redis failure resilience, invalid WebSocket URIs, closed/broken sessions, and unrelated pub/sub channels.
* **Coverage gate:** `jacocoTestCoverageVerification` (`>= 95%`) passed with **100%** line coverage (540/540), **99.96%** instruction coverage (2377/2378), and **91.84%** branch coverage.
* **End-to-end:** [verify-m4.ps1](scripts/verify-m4.ps1) / [verify-m4.sh](scripts/verify-m4.sh) verify Redis health, `api-gateway` network isolation from Redis, and live WebSocket `AUCTION_SNAPSHOT` + `BID_PLACED` reception through `ws://localhost:8080/ws/auctions/{id}`.

### ADRs (Milestone 4)

**ADR-014: Raw JSON WebSockets + Redis Pub/Sub Fan-Out over STOMP Broker Relay**
* *Context:* viewers need sub-second live price updates across horizontally scaled `bidding-service` replicas, with minimal client complexity for the React UI (M5).
* *Decision:* expose a raw JSON WebSocket endpoint (`/ws/auctions/{auctionId}`) backed by Redis Pub/Sub (`bidding:auction:*`), sending an authoritative `AUCTION_SNAPSHOT` from PostgreSQL on every connect/reconnect.
* *Trade-off:* Redis Pub/Sub is fire-and-forget (messages during a brief disconnect are not replayed by Redis), accepted because every reconnect immediately receives `AUCTION_SNAPSHOT` from PostgreSQL and all durable cross-service workflows still flow through RabbitMQ outbox events (M3).

---

## Milestone 5 — Walking UI (MUNA Accessible React Live Auction Room)

**Goal:** deliver an early, youthful yet highly accessible React UI (**MUNA**) wired to the live backend and WebSocket stream so every feature from M5 onward can be tested interactively in the browser.

### What was built

| Concern | Implementation |
|---|---|
| MUNA branding & design system | [frontend/src/styles.css](frontend/src/styles.css) + [muna-logo.jpg](frontend/public/muna-logo.jpg): botanical forest green (`#0C3B2E`), sage (`#6D9773`), warm ochre (`#B46617`), marigold gold (`#FFBA00`), and soft mint (`#EBF9F0`), paired with offline-bundled `@fontsource/fraunces` (expressive display serif) and `@fontsource/plus-jakarta-sans` (zero external font CDN dependencies). |
| Live Auction Room | [frontend/src/App.tsx](frontend/src/App.tsx), [frontend/src/api.ts](frontend/src/api.ts), and [frontend/src/time.ts](frontend/src/time.ts): server-UTC-synced countdown timer, live WebSocket subscription (`AUCTION_SNAPSHOT`, `BID_PLACED`, `AUCTION_CLOSED`), quick-bid buttons (`+$10`, `+$25`, `+$50`), chronological bid history, bidder identity switcher, and shareable `?auction=<uuid>` links for two-tab live testing. |
| Container & reverse proxy | [frontend/Dockerfile](frontend/Dockerfile) (`node:22-alpine` → `nginx:1.27-alpine`), [frontend/nginx.conf](frontend/nginx.conf) (proxies `/api/**` and `/ws/**` with `$http_host` to `api-gateway:8080`, plus temporary `/dev-seed/auctions` to `bidding-service` until M8), and `frontend` service on port `3000` in [docker-compose.yml](docker-compose.yml). |
| Gateway CORS | [api-gateway application.yml](services/api-gateway/src/main/resources/application.yml) configures `globalcors` for `http://localhost:3000` so WebSocket upgrades and REST calls pass cleanly. |

### Tests & verification

* [frontend/src/time.test.ts](frontend/src/time.test.ts) & [frontend/src/App.test.tsx](frontend/src/App.test.tsx) — Vitest + React Testing Library tests verifying server-UTC offset math, countdown/money formatting, and accessible MUNA rendering (`3/3` passed).
* [verify-m5.ps1](scripts/verify-m5.ps1) / [verify-m5.sh](scripts/verify-m5.sh) — verify frontend health, MUNA HTML & logo serving, end-to-end Nginx proxy bidding, and network isolation (`frontend` cannot resolve `postgres`).
* **Manual Browser QA (`http://localhost:3000`):** verified `Live Connected` WebSocket status, live `$100 → $125 → $160` price/history/reserve updates with zero page reloads, `BID_TOO_LOW` error banner, and clean responsive card layout.

---

## Milestone 6 — Payment Service & MUNA Checkout Flow

**Goal:** consume `auction.closed` asynchronously in `payment-service`, enforce strict per-auction idempotency and an immutable append-only audit log in PostgreSQL, simulate payment authorization locally (zero external SaaS), and wire a winner checkout experience into MUNA.

### What was built

| Concern | Implementation |
|---|---|
| Schema & append-only enforcement | [V2__payment_schema.sql](services/payment-service/src/main/resources/db/migration/V2__payment_schema.sql) creates `payments` (`auction_id UUID NOT NULL UNIQUE`) and `payment_audit_log` protected by PostgreSQL `BEFORE UPDATE` and `BEFORE DELETE` triggers (`prevent_audit_log_mutation`) that reject any mutation at the database level. |
| Hexagonal layering | Pure Java `domain` ([Payment.java](services/payment-service/src/main/java/com/artauction/payment/domain/Payment.java), [PaymentAuditEntry.java](services/payment-service/src/main/java/com/artauction/payment/domain/PaymentAuditEntry.java)), transactional orchestration in [PaymentService.java](services/payment-service/src/main/java/com/artauction/payment/application/PaymentService.java), JPA adapters with `PESSIMISTIC_WRITE` row locking ([SpringDataPaymentRepository.java](services/payment-service/src/main/java/com/artauction/payment/infrastructure/persistence/SpringDataPaymentRepository.java)), and REST API ([PaymentController.java](services/payment-service/src/main/java/com/artauction/payment/api/PaymentController.java)). |
| Event-driven consumer | [PaymentRabbitConfig.java](services/payment-service/src/main/java/com/artauction/payment/infrastructure/messaging/PaymentRabbitConfig.java) declares the durable quorum queue `payment.auction.closed` bound to `auction.events` (`auction.closed`) with DLX routing to `auction.events.dlx`; [AuctionClosedListener.java](services/payment-service/src/main/java/com/artauction/payment/infrastructure/messaging/AuctionClosedListener.java) initiates checkout idempotently. |
| Local mock payment provider | [MockPaymentGateway.java](services/payment-service/src/main/java/com/artauction/payment/infrastructure/gateway/MockPaymentGateway.java) simulates realistic authorization latency (`1200ms` default) and deterministic decline testing (`0002` / `decline`) with zero external dependencies. |
| Gateway & MUNA Checkout UI | [api-gateway application.yml](services/api-gateway/src/main/resources/application.yml) routes `/api/payments/**` to `payment-service`; [AuctionRoomView.tsx](frontend/src/components/AuctionRoomView.tsx) surfaces `Complete Payment ↗` to the winning collector on auction close; [PaymentCheckoutView.tsx](frontend/src/components/PaymentCheckoutView.tsx) provides mock payment method selection, live processing spinner, decline retry, confirmed receipt, and live append-only audit trail. |

### Tests & fitness functions

* [ModularityArchitectureTest.java](services/payment-service/src/test/java/com/artauction/payment/ModularityArchitectureTest.java) — ArchUnit layering, zero cycles, and statelessness rules.
* [PaymentDomainAndGatewayTest.java](services/payment-service/src/test/java/com/artauction/payment/infrastructure/gateway/PaymentDomainAndGatewayTest.java) — unit tests for domain state transitions and mock gateway approval/decline simulation.
* [PaymentIntegrationTest.java](services/payment-service/src/test/java/com/artauction/payment/PaymentIntegrationTest.java) — real PostgreSQL + RabbitMQ Testcontainers proof of duplicate `auction.closed` idempotency, decline → retry → approval → repeat-confirm no-double-charge idempotency, reserve-not-met `NOT_REQUIRED`, and PostgreSQL trigger rejection of `UPDATE`/`DELETE` on `payment_audit_log`.
* **Coverage gate:** [payment-service/build.gradle](services/payment-service/build.gradle) enforces `>= 95%` line coverage (achieved: **99.2%** line coverage, **99.26%** instruction coverage, **90.62%** branch coverage).
* **End-to-end:** [verify-m6.ps1](scripts/verify-m6.ps1) / [verify-m6.sh](scripts/verify-m6.sh) verify the full live chain from `bidding-service` automatic closing → RabbitMQ `auction.closed` → `payment-service` checkout → decline → retry → idempotent confirm → PostgreSQL audit trigger enforcement.

### ADRs (Milestone 6)

**ADR-015: Database-Enforced Append-Only Audit Log + Unique `auction_id` Idempotency**
* *Context:* `AGENTS.md` guardrail 6 requires idempotent payments (no double-charge on duplicate events or retries) and an immutable append-only audit log.
* *Decision:* enforce uniqueness on `payments.auction_id` combined with `SELECT ... FOR UPDATE` inside `PaymentService`, and enforce audit immutability with PostgreSQL `BEFORE UPDATE` / `BEFORE DELETE` triggers on `payment_audit_log`.
* *Trade-off:* a failed payment attempt cannot be silently overwritten in the audit log—every retry appends a new row (`PENDING_CHECKOUT → FAILED → COMPLETED`), giving full financial traceability at negligible storage cost.


---

## Milestone 7 — Notification Service & Live MUNA Alerts

### End-to-End Event-Driven Alert Flow (`< 1s`)

```text
  bidding-service (outbox) ──► RabbitMQ (auction.events: bid.outbid, auction.ending_soon, auction.closed)
                                     │
                                     ▼ (durable quorum queue: notification.auction.events, DLX -> auction.events.dlq)
                         [ notification-service ]
                            ├── PostgreSQL notification_db (notifications, source_event_id UNIQUE)
                            └── afterCommit -> Redis Pub/Sub (notification:user:<id> | notification:broadcast)
                                                   │
                                                   ▼ (stateless fan-out across all replicas)
                                          WebSocket /ws/notifications/{userId}
                                                   │
                                                   ▼ (proxied via api-gateway -> nginx)
                                   MUNA UI (Live < 1s Toast + Bell Badge + History Drawer)
```

### Key Code References

* **Domain & Schema:**
  * [V2__notification_schema.sql](services/notification-service/src/main/resources/db/migration/V2__notification_schema.sql) — `notifications` table with `source_event_id UNIQUE` for idempotency and composite index `(recipient_id, created_at_utc DESC)` for bounded `< 10ms` user feed queries.
  * [Notification.java](services/notification-service/src/main/java/com/artauction/notification/domain/Notification.java) — pure domain model separating targeted personal alerts (`USER_OUTBID`, `AUCTION_CLOSED`) from single-row shared broadcasts (`AUCTION_ENDING_SOON`, `recipientId = "ALL"`).
  * [NotificationService.java](services/notification-service/src/main/java/com/artauction/notification/application/NotificationService.java) — stateless use cases with idempotent event ingestion, `afterCommit` Redis broadcast hook, read-state management, and retention pruning (`pruneOlderThan`).
* **Messaging & Stateless Real-Time Fan-Out:**
  * [NotificationRabbitConfig.java](services/notification-service/src/main/java/com/artauction/notification/infrastructure/messaging/NotificationRabbitConfig.java) & [AuctionEventsListener.java](services/notification-service/src/main/java/com/artauction/notification/infrastructure/messaging/AuctionEventsListener.java) — durable quorum queue bound to `bid.outbid`, `auction.ending_soon`, and `auction.closed` with DLQ rejection for malformed payloads.
  * [RedisNotificationBroadcaster.java](services/notification-service/src/main/java/com/artauction/notification/infrastructure/realtime/RedisNotificationBroadcaster.java), [NotificationRedisPubSubListener.java](services/notification-service/src/main/java/com/artauction/notification/infrastructure/realtime/NotificationRedisPubSubListener.java), & [NotificationWebSocketHandler.java](services/notification-service/src/main/java/com/artauction/notification/infrastructure/realtime/NotificationWebSocketHandler.java) — stateless Redis Pub/Sub → WebSocket push (`< 1s` end-to-end).
* **API, Gateway & MUNA UI:**
  * [NotificationController.java](services/notification-service/src/main/java/com/artauction/notification/api/NotificationController.java) — `GET /api/notifications`, `POST /api/notifications/{id}/read`, `POST /api/notifications/read-all`, routed via [api-gateway/application.yml](services/api-gateway/src/main/resources/application.yml).
  * [NotificationsOverlay.tsx](frontend/src/components/NotificationsOverlay.tsx) & [App.tsx](frontend/src/App.tsx) — global WebSocket subscription, `< 1s` live toast alerts, unread badge on the sidebar/room bell, and single-viewport Notifications Drawer.
* **Tests & Verification:**
  * [NotificationArchitectureTest.java](services/notification-service/src/test/java/com/artauction/notification/NotificationArchitectureTest.java) — ArchUnit hexagonal layering, pure domain, zero cycles, and statelessness rules.
  * [NotificationIntegrationTest.java](services/notification-service/src/test/java/com/artauction/notification/NotificationIntegrationTest.java) — real PostgreSQL + RabbitMQ + Redis Testcontainers proof of `< 1s` WebSocket delivery, duplicate-event idempotency, single-row `ending_soon` broadcast, DLQ routing, and retention pruning.
  * **Coverage gate:** [notification-service/build.gradle](services/notification-service/build.gradle) enforces `>= 85%` line coverage (achieved: **92.41%** line coverage, **94.98%** instruction coverage across 17/17 tests).
  * **End-to-end:** [verify-m7.ps1](scripts/verify-m7.ps1) verifies the full live chain from `bidding-service` outbid/ending-soon/close → RabbitMQ → `notification-service` → `api-gateway`.

### ADRs (Milestone 7)

**ADR-016: Single-Row Broadcast Storage for `auction.ending_soon` (Zero Write Amplification)**
* *Context:* Storing per-user rows for `bid.outbid` and `auction.closed` produces at most 1 row per event, but fanning out `auction.ending_soon` to thousands of concurrent viewers would create heavy write amplification.
* *Decision:* Persist `auction.ending_soon` as a single shared row (`recipient_id = 'ALL'`) in `notification_db` and push it live via a dedicated `notification:broadcast` Redis channel to all connected WebSocket sessions; combine with bounded feed queries (`limit <= 100`) and retention pruning (`pruneOlderThan`).
* *Trade-off:* Broadcast notifications do not track per-user read state in the database (only personal notifications do), eliminating N-row writes while keeping the schema simple and scalable.

**ADR-017: WebSocket-First Alerts Without Local SMTP/Email Container**
* *Context:* The Software Architect decided email notifications are unnecessary for MUNA's collector experience and add unnecessary operational weight.
* *Decision:* Deliver instant `< 1s` in-app WebSocket alerts + persisted notification history in `notification_db`, omitting an SMTP/Mailpit container to maximize architectural simplicity.
* *Trade-off:* Offline users see missed alerts the next time they open MUNA's bell drawer rather than receiving an external email, keeping the Docker topology lean (no extra container).


---

## Milestone 8 — Catalog Service, S3 Object Storage, Server-Side Search & Gateway Hardening

### End-to-End Catalog, Object Storage & Event Sync Flow

```text
  MUNA UI (Sell Art / Search / Watchlist)
         │  HTTP + Bearer muna:<userId>
         ▼
  [ api-gateway ] ── Token Auth Filter + Redis Rate Limiter (X-RateLimit-* / 429)
         │
         ├──► [ catalog-service ]
         │       ├── SeaweedFS S3 (object-storage:9000) ── high-res artwork binaries (never in DB)
         │       ├── PostgreSQL catalog_db ── artworks, catalog_auctions, watchlist_items, outbox_events
         │       ├── Redis Read Cache (catalog:search:v<epoch>:*) ── O(1) INCR invalidation (< 500ms)
         │       ├── Outbox Relay ──► RabbitMQ auction.created ──► [ bidding-service ]
         │       └── Consumer (catalog.auction.events) ◄── bid.placed, auction.closed ◄── [ bidding-service ]
         └──► [ bidding-service ] (live bids & WebSocket room)
```

### Key Code References

* **Domain, Schema & Server-Side Search:**
  * [V2__catalog_schema.sql](services/catalog-service/src/main/resources/db/migration/V2__catalog_schema.sql) — `artworks`, `catalog_auctions` (indexed on `(status, end_time_utc)` and `current_price`), `watchlist_items`, and `outbox_events`.
  * [CatalogService.java](services/catalog-service/src/main/java/com/artauction/catalog/application/CatalogService.java) & [JpaCatalogRepositories.java](services/catalog-service/src/main/java/com/artauction/catalog/infrastructure/persistence/JpaCatalogRepositories.java) — server-side active/OPEN-only filtering (`status = 'OPEN' AND end_time_utc > serverNowUtc`), full-dataset `q` search across title/artist/medium/style, style/price/closing-time/watchlist filters, and pagination.
* **Object Storage & Read Cache:**
  * [MinioObjectStorageAdapter.java](services/catalog-service/src/main/java/com/artauction/catalog/infrastructure/storage/MinioObjectStorageAdapter.java) — S3-compatible upload & streaming against containerized `chrislusf/seaweedfs:3.85`.
  * [RedisCatalogCacheAdapter.java](services/catalog-service/src/main/java/com/artauction/catalog/infrastructure/cache/RedisCatalogCacheAdapter.java) — versioned Redis cache (`catalog:cache:version`) evicted atomically in O(1) via `INCR` on `auction.created`, `bid.placed`, and `auction.closed`.
  * [CuratedGallerySeeder.java](services/catalog-service/src/main/java/com/artauction/catalog/infrastructure/seed/CuratedGallerySeeder.java) — idempotent first-boot seeding of 4 curated MUNA paintings into S3 + `catalog_db` (including a 60-day anchor lot).
* **Cross-Service Event Wiring:**
  * [CatalogOutboxRelay.java](services/catalog-service/src/main/java/com/artauction/catalog/application/CatalogOutboxRelay.java) & [CatalogEventsListener.java](services/catalog-service/src/main/java/com/artauction/catalog/infrastructure/messaging/CatalogEventsListener.java) — publishes `auction.created` with publisher confirms and consumes `bid.placed` / `auction.closed`.
  * [BiddingRabbitConfig.java](services/bidding-service/src/main/java/com/artauction/bidding/infrastructure/messaging/BiddingRabbitConfig.java) & [AuctionCreatedListener.java](services/bidding-service/src/main/java/com/artauction/bidding/infrastructure/messaging/AuctionCreatedListener.java) — consumes `auction.created` idempotently into `bidding_db`.
* **Gateway Auth, Rate Limiting & Full UI:**
  * [GatewayTokenAuthFilter.java](services/api-gateway/src/main/java/com/artauction/gateway/GatewayTokenAuthFilter.java) & [GatewayRedisRateLimitFilter.java](services/api-gateway/src/main/java/com/artauction/gateway/GatewayRedisRateLimitFilter.java) — Bearer token validation (`401` on malformed tokens) and Redis sliding-window rate limiting (`X-RateLimit-*`, `429`).
  * [CatalogView.tsx](frontend/src/components/CatalogView.tsx), [App.tsx](frontend/src/App.tsx), & [nginx.conf](frontend/nginx.conf) — full server-side catalog search/filtering, server-side watchlist, real image upload to S3, and removal of temporary `/dev-seed/auctions`.
* **Tests & Verification:**
  * [CatalogArchitectureTest.java](services/catalog-service/src/test/java/com/artauction/catalog/CatalogArchitectureTest.java) & [CatalogIntegrationTest.java](services/catalog-service/src/test/java/com/artauction/catalog/CatalogIntegrationTest.java) — real PostgreSQL + RabbitMQ + Redis + SeaweedFS S3 Testcontainers tests (**11/11 passed**, **89.42%** line coverage, gate `>= 85%`).
  * [verify-m8.ps1](scripts/verify-m8.ps1) — live end-to-end verification across S3 upload, `auction.created` → `bidding-service`, server-side search, `bid.placed` cache invalidation, watchlist CRUD, and gateway auth/rate limiting.

### ADRs (Milestone 8)

**ADR-018: SeaweedFS 3.85 (S3 Gateway) as Local Object Storage**
* *Context:* `AGENTS.md` guardrail 5 requires dedicated local containerized object storage for high-resolution images; MinIO's public Docker Hub image (`minio/minio`) was removed from Docker Hub.
* *Decision:* Deploy `chrislusf/seaweedfs:3.85` running its built-in S3 gateway (`-s3 -s3.port=9000`) on the internal `data` network, accessed via standard S3 API (`io.minio:minio:8.5.17`) and streamed through `catalog-service` + `api-gateway` with 24h HTTP `Cache-Control`.
* *Trade-off:* SeaweedFS is lighter than MinIO, 100% open-source and Docker-Hub hosted, and S3-compatible so swapping to any other S3 store requires zero application code changes.

**ADR-019: Server-Side Search & Active-Only Filtering with Versioned Redis Cache**
* *Context:* Client-side filtering breaks down when many open auctions exist (only a page is shown in the UI) and caused an initial-load flash of closed lots.
* *Decision:* Execute active-only filtering (`status = 'OPEN' AND end_time_utc > serverNowUtc`), keyword search (`q`), style/price/closing-time/watchlist filters, and pagination in PostgreSQL inside `catalog-service`, cached in Redis under a monotonic version key (`catalog:cache:version`) incremented in O(1) on every `auction.created`, `bid.placed`, or `auction.closed`.
* *Trade-off:* Any bid or close invalidates cached catalog pages globally (simple O(1) `INCR` with no stale prices), while browsing between updates stays `< 50ms` (far below the `< 500ms` SLO).


---

## Milestone 9 — Anti-Sniping / Soft-Close Countdown Extension (5-Second Rule)

### Atomic Server-UTC Soft-Close Behavior

* **Domain Rule ([Auction.java](services/bidding-service/src/main/java/com/artauction/bidding/domain/Auction.java)):** Inside `placeBid`, after acquiring `SELECT ... FOR UPDATE` on the auction row and capturing `serverNowUtc`, if a valid bid arrives with `endTimeUtc < serverNowUtc + 5s` (configurable via `bidding.anti-sniping.min-remaining-seconds`), `endTimeUtc` is atomically extended to `serverNowUtc + 5s` inside the same ACID transaction.
* **Cross-Replica & Cross-Service Propagation:**
  * [PlaceBidResponse.java](services/bidding-service/src/main/java/com/artauction/bidding/api/PlaceBidResponse.java) returns `endTimeUtc` and `extended`.
  * [BiddingService.java](services/bidding-service/src/main/java/com/artauction/bidding/application/BiddingService.java) broadcasts the updated `endTimeUtc` over Redis Pub/Sub → WebSocket (`BID_PLACED`) and includes `endTimeUtc` in the `bid.placed` outbox event so [CatalogAuction.java](services/catalog-service/src/main/java/com/artauction/catalog/domain/CatalogAuction.java) updates its countdown monotonically.
  * [AuctionRoomView.tsx](frontend/src/components/AuctionRoomView.tsx) updates all viewers' countdowns immediately to 5 seconds remaining and displays a live extension confirmation.
* **Tests & Verification:**
  * [AuctionDomainTest.java](services/bidding-service/src/test/java/com/artauction/bidding/domain/AuctionDomainTest.java), [BiddingConcurrencyIntegrationTest.java](services/bidding-service/src/test/java/com/artauction/bidding/BiddingConcurrencyIntegrationTest.java), & [AntiSnipingAndCreatedEventIntegrationTest.java](services/bidding-service/src/test/java/com/artauction/bidding/AntiSnipingAndCreatedEventIntegrationTest.java) — **34/34 tests passed**, maintaining `>= 95%` JaCoCo line coverage.
  * [verify-m9.ps1](scripts/verify-m9.ps1) proves live early bid (`extended=false`) → last-3-second bid (`extended=true`) → stays `OPEN` past original deadline → closes cleanly after extended deadline.

### ADR (Milestone 9)

**ADR-020: Atomic In-Transaction Soft-Close Extension Inside `SELECT ... FOR UPDATE`**
* *Context:* Last-second bids ("sniping") can leave rival collectors zero reaction time; extending the deadline in a separate transaction or background job would race with `AuctionClosingService`.
* *Decision:* Mutate `endTimeUtc = serverNowUtc + 5s` inside the same `SELECT ... FOR UPDATE` row-locked transaction as bid acceptance, while `AuctionClosingService` uses `FOR UPDATE SKIP LOCKED` on expired rows.
* *Trade-off:* Auctions with fierce last-second duels can stay open a few seconds past their original scheduled end time, in exchange for guaranteed fairness, strict UTC consistency, and zero race conditions or deadlocks with the closing scheduler.


---

## Milestone 10 — Collector Profiles & Profile Switcher

### Persisted Profiles Without Expanding Service Count

* **Schema & API (`catalog-service` / `catalog_db`):**
  * [V3__collector_profiles.sql](services/catalog-service/src/main/resources/db/migration/V3__collector_profiles.sql) adds `collector_profiles` (`id`, `display_name UNIQUE`, `created_at_utc`) seeded with 3 demo collectors (`Maya Rivera`, `Daniel Cohen`, `Elena Rostova`).
  * [CollectorProfile.java](services/catalog-service/src/main/java/com/artauction/catalog/domain/CollectorProfile.java), [CatalogService.java](services/catalog-service/src/main/java/com/artauction/catalog/application/CatalogService.java), & [CatalogController.java](services/catalog-service/src/main/java/com/artauction/catalog/api/CatalogController.java) expose `GET /api/profiles` and `POST /api/profiles`, routed via [api-gateway/application.yml](services/api-gateway/src/main/resources/application.yml).
* **MUNA Profile Switcher UI:**
  * [ProfileSwitcherModal.tsx](frontend/src/components/ProfileSwitcherModal.tsx), [CatalogView.tsx](frontend/src/components/CatalogView.tsx), [AuctionRoomView.tsx](frontend/src/components/AuctionRoomView.tsx), & [App.tsx](frontend/src/App.tsx) replace manual free-text username inputs with a clickable profile switcher modal, username-only profile creation persisted to PostgreSQL, `localStorage` reload continuity (`muna.activeProfile`), and instant auth-header / watchlist / WebSocket switching.
* **Tests & Verification:**
  * [CatalogIntegrationTest.java](services/catalog-service/src/test/java/com/artauction/catalog/CatalogIntegrationTest.java) (`12/12` passed, JaCoCo `>= 85%`), `frontend` Vitest (`3/3` passed), and [verify-m10.ps1](scripts/verify-m10.ps1).

### ADR (Milestone 10)

**ADR-021: Hosting `collector_profiles` Inside `catalog-service` to Preserve the 4-Service Topology**
* *Context:* Users need persisted collector profiles and a profile switcher without introducing microservice sprawl.
* *Decision:* Store lightweight `collector_profiles` inside `catalog_db` (which already owns user-scoped `watchlist_items`) and expose `GET/POST /api/profiles` via `api-gateway`, while storing only the last-selected profile name in browser `localStorage` for reload continuity.
* *Trade-off:* Keeps the architecture strictly within the 4-domain-service guardrail (`AGENTS.md` §1) with zero extra containers, while remaining trivial to extract into a dedicated Identity service if full password/OAuth auth is ever required.


---

## Milestone 11 — Kubernetes, Load Testing, Coverage Gates & Final Traceability Matrix

### Deliverables & Measured Results

* **Local Kubernetes Manifests ([k8s/](k8s/README.md)):**
  * [00-namespace-and-config.yaml](k8s/00-namespace-and-config.yaml) & [10-infrastructure.yaml](k8s/10-infrastructure.yaml) — `art-auction` namespace, local credentials, PostgreSQL isolated DB init ConfigMap, RabbitMQ declarative topology ConfigMap, PostgreSQL 17, RabbitMQ 4.1, Redis 7.2, and SeaweedFS 3.85 (S3).
  * [20-services.yaml](k8s/20-services.yaml) — all 6 deployables (`catalog-service`, `bidding-service`, `notification-service`, `payment-service`, `api-gateway`, `frontend`) configured with `replicas: 2`, graceful shutdown (`terminationGracePeriodSeconds: 15`), and tight `readinessProbe` (`periodSeconds: 3`, `failureThreshold: 2` → `< 6s` cutover for `< 10s` automated failover).
  * [30-hpa.yaml](k8s/30-hpa.yaml) — `HorizontalPodAutoscaler` (`autoscaling/v2`) scaling `bidding-service` independently (`2 → 10` replicas at 60% CPU, `stabilizationWindowSeconds: 0` on scale-up).
* **Live Multi-Replica Failover Proof ([docker-compose.ha.yml](docker-compose.ha.yml), [verify-m11.ps1](scripts/verify-m11.ps1)):**
  * Scaled `bidding-service` to 2 healthy replicas behind `api-gateway`, persisted bid #1, issued `docker kill` (hard `SIGKILL`) on replica #1, and measured uninterrupted bid #2 persistence on replica #2 in **`0.76s`** (`< 10s` SLO) with **`0%` data loss** (contiguous sequence `#1 → #2`).
* **Automated Last-60-Seconds Spike Load Test ([load-tests/last-60s-spike.js](load-tests/last-60s-spike.js), [scripts/run-load-test.ps1](scripts/run-load-test.ps1)):**
  * Supports both `PROFILE=spec` (2,000 active VUs browsing + 500 bids/sec constant-arrival-rate for 60s) and `PROFILE=local` (laptop Docker Compose verification).
  * **Measured local run (2,642 requests, 451 concurrent bids + 1,740 catalog searches):**
    * `bid_duration`: avg `33.16ms`, **p95 `78.89ms`** (SLO `< 200ms`), **max `244.03ms`** (SLO p99 `< 500ms`)
    * `browse_duration`: avg `25.53ms`, **p95 `74.01ms`** (SLO `< 500ms`)
    * `checks`: **100.00%** (`2,191 / 2,191`: 387 accepted `201`, 64 cleanly serialized `409 BID_TOO_LOW`)
    * `server_error_rate`: **0.00%** (`0` 5xx errors)
* **Aggregated Test Coverage Gate ([scripts/verify-coverage.ps1](scripts/verify-coverage.ps1)):**
  * `bidding-service`: **100.00%** (`580/580`, gate `>= 95%`)
  * `payment-service`: **99.20%** (`247/249`, gate `>= 95%`)
  * `notification-service`: **92.41%** (`292/316`, gate `>= 85%`)
  * `catalog-service`: **89.95%** (`546/607`, gate `>= 85%`)
  * **Aggregated Overall:** **95.03%** (`1,665/1,752`, gate `>= 85%`)

### ADRs (Milestone 11)

**ADR-022: Independent HPA on `bidding-service` with Aggressive Scale-Up Policy**
* *Context:* Auction traffic is strongly bimodal — quiet browsing for hours followed by a sudden 60-second surge (`2,000` users, `500` bids/sec).
* *Decision:* Target `HorizontalPodAutoscaler` (`minReplicas: 2`, `maxReplicas: 10`) exclusively at `bidding-service` with `scaleUp.stabilizationWindowSeconds: 0` and `+100% / +4 pods per 15s`, while keeping `scaleDown.stabilizationWindowSeconds: 120` to avoid thrashing.
* *Trade-off:* Higher peak pod allocation during bursts in exchange for meeting `< 200ms` p95 bid latency without over-provisioning `catalog-service`, `notification-service`, or `payment-service`.

**ADR-023: Containerized k6 Load Testing with Realistic Multi-IP Contention**
* *Context:* Grading requires 100% self-contained local verification with zero host tool installations.
* *Decision:* Run `grafana/k6:0.56.0` inside Docker against the `art-auction_edge` network using per-VU `X-Forwarded-For` headers and `Bearer muna:k6-collector-<vu>` tokens, treating both `201` (won race) and `409` (outraced) as valid serialized outcomes while failing the build on any `5xx` or threshold breach.
* *Trade-off:* Requires Docker Compose stack to be running beforehand, in exchange for repeatable, automated latency/error proof on any grader's machine.

---

## Final Requirement → Code & Verification Traceability Matrix

| Architecture Characteristic / Guardrail | Target Metric | Implementation Code | Automated Proof & Measured Result |
| :--- | :--- | :--- | :--- |
| **1. Simplicity** | 4 domain services + gateway + accessible MUNA UI | [docker-compose.yml](docker-compose.yml), [frontend/src/App.tsx](frontend/src/App.tsx), [ProfileSwitcherModal.tsx](frontend/src/components/ProfileSwitcherModal.tsx) | Single-command `docker compose up --build`; zero-scroll MUNA UI; Vitest `3/3` |
| **2. Responsiveness** | Bid `< 200ms` p95 / `< 500ms` p99; alerts `< 1s`; browse `< 500ms` | [BiddingService.java](services/bidding-service/src/main/java/com/artauction/bidding/application/BiddingService.java), [RedisRealTimeBroadcaster.java](services/bidding-service/src/main/java/com/artauction/bidding/infrastructure/realtime/RedisRealTimeBroadcaster.java), [RedisNotificationBroadcaster.java](services/notification-service/src/main/java/com/artauction/notification/infrastructure/realtime/RedisNotificationBroadcaster.java), [RedisCatalogCacheAdapter.java](services/catalog-service/src/main/java/com/artauction/catalog/infrastructure/cache/RedisCatalogCacheAdapter.java) | k6 bid p95 `78.89ms` / max `244ms`; browse p95 `74.01ms`; [NotificationIntegrationTest.java](services/notification-service/src/test/java/com/artauction/notification/NotificationIntegrationTest.java) `< 1s` WS push |
| **3. Elasticity** | Stateless horizontal scaling + independent HPA on bidding | [k8s/30-hpa.yaml](k8s/30-hpa.yaml), [RealTimeBroadcastIntegrationTest.java](services/bidding-service/src/test/java/com/artauction/bidding/RealTimeBroadcastIntegrationTest.java) | 2-replica cross-instance Redis→WS test passed; `bidding-service` HPA `2..10` |
| **4. Fault Tolerance** | `0%` data loss, `< 10s` failover, DLQ, distributed closing | [OutboxRelay.java](services/bidding-service/src/main/java/com/artauction/bidding/application/OutboxRelay.java), [AuctionClosingService.java](services/bidding-service/src/main/java/com/artauction/bidding/application/AuctionClosingService.java), [k8s/20-services.yaml](k8s/20-services.yaml) | Live `SIGKILL` failover measured at **`0.76s`** with `0%` data loss ([verify-m11.ps1](scripts/verify-m11.ps1)); [ReliableEventsIntegrationTest.java](services/bidding-service/src/test/java/com/artauction/bidding/ReliableEventsIntegrationTest.java) |
| **5. Testability** | `>= 85%` overall, `>= 95%` bidding/payment, ArchUnit modularity | [verify-coverage.ps1](scripts/verify-coverage.ps1), `ModularityArchitectureTest` / `*ArchitectureTest` in all 4 services | **95.03%** overall (**100%** bidding, **99.20%** payment, **92.41%** notification, **89.95%** catalog); all ArchUnit & Testcontainers green |
| **6. Scalability** | Offload high-res images to S3; server-side search; zero-fanout broadcasts | [MinioObjectStorageAdapter.java](services/catalog-service/src/main/java/com/artauction/catalog/infrastructure/storage/MinioObjectStorageAdapter.java), [JpaCatalogRepositories.java](services/catalog-service/src/main/java/com/artauction/catalog/infrastructure/persistence/JpaCatalogRepositories.java), [Notification.java](services/notification-service/src/main/java/com/artauction/notification/domain/Notification.java) | [CatalogIntegrationTest.java](services/catalog-service/src/test/java/com/artauction/catalog/CatalogIntegrationTest.java) & [verify-m8.ps1](scripts/verify-m8.ps1) (`14/14` passed) |
| **Guardrail 1: Data Isolation** | Isolated DB & role per service; zero cross-DB access | [01-create-service-databases.sh](infra/postgres/init/01-create-service-databases.sh) | `DataIsolationIntegrationTest` in all 4 services proves cross-DB login rejected |
| **Guardrail 3: Unified UTC Time** | Server-side UTC only + 5s anti-sniping soft-close | [Auction.java](services/bidding-service/src/main/java/com/artauction/bidding/domain/Auction.java), `Clock.systemUTC()` in all services | [BiddingConcurrencyIntegrationTest.java](services/bidding-service/src/test/java/com/artauction/bidding/BiddingConcurrencyIntegrationTest.java), [AntiSnipingAndCreatedEventIntegrationTest.java](services/bidding-service/src/test/java/com/artauction/bidding/AntiSnipingAndCreatedEventIntegrationTest.java), [verify-m9.ps1](scripts/verify-m9.ps1) |
| **Guardrail 6: Idempotent & Auditable Payments** | `auction_id UNIQUE` + DB-trigger immutable append-only audit | [V2__payment_schema.sql](services/payment-service/src/main/resources/db/migration/V2__payment_schema.sql), [PaymentService.java](services/payment-service/src/main/java/com/artauction/payment/application/PaymentService.java) | [PaymentIntegrationTest.java](services/payment-service/src/test/java/com/artauction/payment/PaymentIntegrationTest.java) & [verify-m6.ps1](scripts/verify-m6.ps1) (`8/8` passed) |

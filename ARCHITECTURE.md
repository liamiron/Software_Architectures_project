# ARCHITECTURE.md — Online Art Auction Platform

> Living design report. Each milestone adds a section with direct links to the code that
> realises it and short ADRs explaining the trade-offs. Requirements: [docs/ARCHITECTURE_SPEC.md](docs/ARCHITECTURE_SPEC.md).
> Delivery plan: [docs/IMPLEMENTATION_PLAN.md](docs/IMPLEMENTATION_PLAN.md).

## Architecture at a glance

Hybrid **service-based + event-driven** architecture, partitioned by domain: 4 backend services,
1 API gateway, 1 frontend (M8). Services never share a database; they integrate only via the
`auction.events` RabbitMQ topic exchange (async) or HTTP APIs (sync).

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

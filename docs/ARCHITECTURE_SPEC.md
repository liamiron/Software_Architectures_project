# Architecture Specification: Online Art Auction Platform

## 1. Business Overview & Architecture Characteristics

This platform enables independent painters to sell physical artworks directly to global collectors through time-limited online auctions. The architecture is driven by six measurable **Architecture Characteristics** (with explicit trade-offs):

| Characteristic | Target Metric / Business Requirement | Architectural Strategy |
| :--- | :--- | :--- |
| **1. Simplicity** | Easy to understand for developers; intuitive and accessible for non-technical and elderly users. | Domain-partitioned Service-Based style (only 4 services, avoiding microservice sprawl) + clean, high-contrast, easy-to-use web UI. |
| **2. Responsiveness** | Bid validation & broadcast `< 200ms` (p95), `< 500ms` (p99); Outbid alerts `< 1s`; Browsing `< 500ms`. | Short transactional bid processing, real-time push updates (WebSockets/SSE) with multi-instance fan-out, async event-driven notifications, and query caching for catalog browsing. |
| **3. Elasticity** | Handle sudden bursts of `2,000` active users & `500` bids/sec in the final 60s with `< 300ms` response time. | Stateless `bidding-service` designed to scale horizontally and independently (via Kubernetes HPA) without scaling unrelated services. |
| **4. Fault Tolerance** | `0%` data loss for bids and payments; `99.9%` availability; `< 10s` automated failover. | ACID persistence + reliable event delivery (durable queues & Dead Letter Queues); multi-replica deployment with health probes; distributed/fault-tolerant auction closing scheduler. |
| **5. Testability** | `>= 85%` overall test coverage; `>= 95%` for Bidding & Payment modules. | Automated coverage enforcement, real containerized integration tests, multi-threaded concurrency tests, and automated modularity/dependency checks. |
| **6. Scalability** | Support `100%` annual growth in users, high-resolution images, and concurrent auctions (`< 5%` latency degradation). | Offloading high-resolution images to dedicated object storage, isolated data stores per service, and stateless horizontal scaling. |

---

## 2. Deployment & Self-Containment Constraint

* **100% Local Execution:** The entire platform—including all 4 services, the gateway, the frontend, databases, message broker, caching/pub-sub, and local object storage—MUST run locally via **Docker Compose** (`docker compose up`) with **zero external cloud or third-party dependencies**.
* **Kubernetes Support:** Provide Kubernetes manifests (`k8s/`) demonstrating multi-replica deployments, health probes (failover `< 10s`), and Horizontal Pod Autoscaling (elasticity for `bidding-service`) runnable on a local cluster.

---

## 3. High-Level Logical Topology

```text
                       [ React Web App (Accessible UI) ]
                                       |
                           HTTP / REST & Real-Time Push
                                       |
                                [ API Gateway ]
          +--------------------+-------+-------+--------------------+
          |                    |               |                    |
          v                    v               v                    v
 [ catalog-service ]  [ bidding-service ] [ notification-svc ] [ payment-service ]
   |       |      |     |         |           ^      |           ^       |
   v       v      v     v         v           |      v           |       v
Catalog  Cache  Object Bidding  Pub/Sub   [ Message Broker ]   Notif   Payment DB
  DB    (Read) Storage   DB    (Real-time)  (RabbitMQ - Async)   DB   (+ Audit Log)
```

---

## 4. Repository Structure

```text
art-auction-platform/
├── AGENTS.md
├── ARCHITECTURE.md               # Final submission report with code references & ADRs
├── docker-compose.yml            # Single-command local startup for the entire system
├── docs/
│   └── ARCHITECTURE_SPEC.md      # This file
├── services/
│   ├── api-gateway/
│   ├── catalog-service/
│   ├── bidding-service/
│   ├── notification-service/
│   └── payment-service/
├── frontend/                     # React web application
├── k8s/                          # Kubernetes Deployments, Services, Probes, HPA
└── load-tests/                   # Automated spike-test script for last-60-seconds load
```

---

## 5. Service Responsibilities & Contracts

### 5.1 `catalog-service`

* **Responsibility:** Artist artwork uploads, high-resolution image storage, auction setup (starting price, reserve price, UTC time window), browsing/filtering active auctions (by style, price, closing time), and user watchlists.
* **Data Ownership:** Owns artwork metadata, catalog auction listings, and watchlists. Images are stored in a local containerized object storage service (never inside the relational DB).
* **Performance Requirement:** Browsing and filtering queries must return within `< 500ms` (use a read-cache layer invalidated on updates).
* **Core APIs:**
  * `POST /api/artworks` (upload high-res image + metadata)
  * `POST /api/auctions` (create auction -> publishes `auction.created`)
  * `GET /api/auctions?style=&minPrice=&maxPrice=&closingBefore=`
  * `POST /api/watchlist/{auctionId}` / `DELETE /api/watchlist/{auctionId}`

### 5.2 `bidding-service` *(High-Elasticity Architectural Quantum)*

* **Responsibility:** Real-time bid ingestion, strict chronological ordering, race-condition prevention, real-time price broadcasting to all active viewers, and reliable auction closing.
* **Data Ownership:** Owns active auction bidding state, full bid history, and reliable outbox events.
* **Critical Bid Flow:**
  1. Receive `POST /api/auctions/{auctionId}/bids` with `{ "bidderId", "amount" }`.
  2. Within an ACID transaction, lock the target auction record.
  3. Validate using **server-side UTC time** that the auction is `OPEN`, the deadline has not passed, and `amount > currentPrice`.
  4. Persist the bid, update the current highest bid, and record domain events (`bid.placed`, and `bid.outbid` if another user was previously leading) for guaranteed delivery.
  5. Broadcast the updated price in real time to all connected viewers across **all** running replicas of `bidding-service`.
* **Fault-Tolerant Closing:** A distributed, lock-protected background job checks for expired auctions using server-side UTC time, atomically marks them `CLOSED`, and emits `auction.closed`. Also emits `auction.ending_soon` shortly before expiration.

### 5.3 `notification-service`

* **Responsibility:** Consumes `bid.outbid`, `auction.ending_soon`, and `auction.closed` events from RabbitMQ, persists user notifications, and pushes instant alerts (`< 1s`) to connected users (plus local log/mock for email alerts).
* **Data Ownership:** Owns user notification history.

### 5.4 `payment-service`

* **Responsibility:** Consumes `auction.closed`. If the final price meets or exceeds the reserve price, processes payment via a local mock payment gateway (supporting configurable failure/retry simulation) and maintains an immutable, auditable financial record.
* **Data Ownership:** Owns payment records (enforcing idempotency per `auctionId`) and an append-only `payment_audit_log`.

---

## 6. Asynchronous Event Contracts (RabbitMQ)

* **Exchange:** Durable Topic Exchange (`auction.events`) with a configured Dead Letter Exchange/Queue for failed messages.

| Event / Routing Key | Producer | Consumers | Key Payload Fields (JSON, UTC ISO-8601) |
| :--- | :--- | :--- | :--- |
| `auction.created` | `catalog-service` | `bidding-service` | `auctionId`, `artistId`, `startingPrice`, `reservePrice`, `startTimeUtc`, `endTimeUtc` |
| `bid.placed` | `bidding-service` | `catalog-service` | `bidId`, `auctionId`, `bidderId`, `amount`, `serverTimestampUtc` |
| `bid.outbid` | `bidding-service` | `notification-service` | `auctionId`, `previousBidderId`, `newAmount`, `serverTimestampUtc` |
| `auction.ending_soon` | `bidding-service` | `notification-service` | `auctionId`, `endTimeUtc`, `currentPrice` |
| `auction.closed` | `bidding-service` | `payment-service`, `notification-service`, `catalog-service` | `auctionId`, `winnerId`, `finalPrice`, `reservePrice`, `reserveMet`, `closedAtUtc` |

---

## 7. Key Architecture Decision Records (ADRs)

* **ADR-001: Hybrid Service-Based + Event-Driven over Pure Microservices or Monolith**
  * *Trade-off:* Provides independent elasticity for `bidding-service` and fault isolation for `payment-service` while keeping overall complexity manageable (4 services).
* **ADR-002: Transactional Locking + Reliable Event Outbox over Pure In-Memory Processing**
  * *Trade-off:* Slightly higher write latency than pure in-memory grids, still well within the `200ms` p95 target, in exchange for guaranteed `0%` data loss and strict auditability.
* **ADR-003: Externalized Real-Time Pub/Sub for Stateless Broadcast**
  * *Trade-off:* Adds a lightweight pub/sub component so `bidding-service` replicas remain 100% stateless and can scale elastically.
* **ADR-004: Dedicated Local Object Storage for High-Resolution Artworks**
  * *Trade-off:* Decouples large binary images from relational queries so 100% annual growth in uploaded paintings does not degrade browsing performance.

---

## 8. Implementation Milestones (Architecture-First Order)

1. **Milestone 1 — Local Infrastructure & Service Skeletons:** `docker-compose.yml` running all local infrastructure + 4 Spring Boot (Gradle) service skeletons with health endpoints.
2. **Milestone 2 — Bidding Engine & Concurrency:** `bidding-service` with transactional locking, reliable event publishing, stateless real-time broadcast, fault-tolerant closing, modularity tests, coverage (`>= 95%`), and multi-threaded concurrency tests.
3. **Milestone 3 — Event-Driven Notification & Payment:** RabbitMQ wiring with DLQ, `notification-service`, `payment-service` with idempotency + append-only audit log + coverage (`>= 95%`).
4. **Milestone 4 — Catalog, Local Image Storage & Caching:** `catalog-service` with local object storage for high-res images, read-caching, watchlist, and `auction.created` event.
5. **Milestone 5 — Gateway & Accessible Frontend:** `api-gateway` + simple, accessible React UI (browsing, live auction room with synced UTC countdown, instant alerts).
6. **Milestone 6 — Kubernetes, Load Testing & Final Report:** `k8s/` manifests (Deployments, Probes, HPA), automated last-60-seconds spike test in `load-tests/`, and final `ARCHITECTURE.md` mapping every requirement to code.
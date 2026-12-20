# AGENTS.md — Architectural Constitution & Guardrails

You are acting as a senior software engineer implementing an **Online Art Auction Platform** for a graduate-level Software Architecture course. The human user is the **Software Architect**; your role is to strictly follow the business requirements, architectural characteristics, and constraints defined here and in `docs/ARCHITECTURE_SPEC.md`.

**CRITICAL:** Never silently take shortcuts that violate the architectural characteristics below. Whenever you choose a specific supporting technology (e.g., database engine, caching/pub-sub tool, local object storage, load-testing tool), pick a standard, lightweight, open-source, Docker-friendly option and document **why** you chose it in `ARCHITECTURE.md`.

---

## 1. Architectural Style & Topology

* **Style:** Hybrid **Service-Based + Event-Driven Architecture** (domain-partitioned).
* **Services (Exactly 4 backend services + 1 Gateway + 1 Frontend):**
  1. `catalog-service` — Artworks, high-resolution image upload/storage, browsing/filtering, watchlist, auction creation.
  2. `bidding-service` — Real-time bid ingestion, strict chronological ordering, concurrency control, real-time price broadcasting to all viewers, and fault-tolerant auction closing.
  3. `notification-service` — Consumes asynchronous events (`BidPlaced`, `UserOutbid`, `AuctionEndingSoon`, `AuctionClosed`) and delivers real-time alerts (< 1s) + stores notification history.
  4. `payment-service` — Consumes `AuctionClosed`, executes idempotent payment processing (via a local mock payment provider that supports failure simulation), and writes an immutable append-only audit log.
  5. `api-gateway` — Single entry point for HTTP and real-time connections, routing, and basic authentication/rate limiting.
  6. `frontend` — Clean, simple, accessible web application designed for non-technical and elderly users.

---

## 2. Self-Contained Local Execution (ZERO External Dependencies)

* **100% Local & Offline-Friendly:** The entire system MUST run locally inside **Docker / Docker Compose** with a single command (`docker compose up --build`), with **zero** dependencies on external cloud accounts, paid APIs, or external SaaS services (no real AWS accounts, no external Stripe keys, no external email servers).
* **Self-Contained Grading:** A professor/grader cloning the GitHub repository must be able to run the full system, run all automated tests, and verify all architectural characteristics locally.
* **External Integrations Must Be Simulated Locally:** Payment processing, email delivery, and high-resolution image storage must all run as local containerized services or clean local mocks.

---

## 3. Hard Architectural Guardrails (NON-NEGOTIABLE)

1. **Strict Data Isolation (No Cross-Service DB Queries):**
   * Each service owns its own isolated database/schema.
   * Services MUST NEVER query or join tables belonging to another service. Cross-service communication happens strictly via asynchronous events or defined HTTP APIs.
2. **100% Stateless Backend Instances:**
   * NEVER store active auction state, highest bids, timers, or connected-client broadcast state in local in-memory variables/maps.
   * Every service (especially `bidding-service`) must be horizontally scalable (multiple replicas in Docker/Kubernetes) without losing state or breaking real-time updates to viewers.
3. **Unified Global Time (UTC Only):**
   * All timestamps and auction windows MUST be generated, stored, and validated server-side in **UTC**.
   * Never trust client-side clocks for determining whether a bid arrived before an auction closed.
4. **Zero Data Loss & Strict Concurrency:**
   * Bid validation and persistence MUST prevent race conditions and preserve strict chronological order using proper transactional locking.
   * Event publishing for critical operations (bids, auction closing, payments) MUST guarantee **0% data loss** even if a server node crashes mid-operation (e.g., transactional outbox pattern + durable message queues with Dead Letter Queues).
5. **Scalable High-Resolution Image Storage:**
   * NEVER store high-resolution painting image binaries inside the relational database or on ephemeral container local disks.
   * Use a dedicated local containerized object/file storage service and store only metadata/URLs in the catalog database.
6. **Idempotent & Auditable Payments:**
   * `payment-service` MUST enforce idempotency (using `auctionId`) so duplicate `AuctionClosed` events never double-charge a buyer.
   * All payment state transitions MUST be recorded in an append-only audit log (no updates or deletes on audit records).
7. **Real, Meaningful Tests (No Fake Coverage):**
   * Integration and concurrency tests MUST run against real containerized infrastructure (not simplified in-memory fakes that hide locking/concurrency bugs).
   * `bidding-service` MUST include a multi-threaded concurrency test firing simultaneous last-second bids on the same auction to prove zero race conditions and zero lost bids.
8. **Automated Architecture Fitness Functions:**
   * **Test Coverage:** Enforce `>= 85%` coverage across the system and `>= 95%` for the bidding and payment modules.
   * **Modularity:** Include automated architecture tests verifying clean layering and zero cyclic dependencies between modules.

---

## 4. Preferred Course Technologies (Flexible)

* **Core Stack (from course):** Java + Spring Boot + Gradle, JPA (Hibernate), HTTP/REST, RabbitMQ, React (Frontend), Docker & Docker Compose, Kubernetes (for orchestration/autoscaling manifests).
* **Supporting Infrastructure (Agent's Choice):** You are free to choose the most suitable local, open-source, Docker-based database(s), caching/pub-sub mechanism, local object storage, and load-testing tool to satisfy the architectural characteristics. Keep the stack as simple as possible and justify every choice in `ARCHITECTURE.md`.

---

## 5. Mandatory Workflow for Every Task

1. **Plan First:** Before writing code for a milestone, briefly present your plan and any technology choices, confirming alignment with `docs/ARCHITECTURE_SPEC.md` and with the plan in `docs/IMPLEMENTATION_PLAN.md`.
2. **Small, Verifiable Steps:** Implement one service or vertical slice at a time.
3. **Run & Verify:** After every step, run automated tests and verify Docker Compose starts cleanly. Do not mark a milestone complete until tests pass.
4. **Update Documentation:** After each milestone, update `ARCHITECTURE.md` with direct relative links to the relevant code files and short ADRs explaining the trade-offs.
<<<<<<< HEAD
# MUNA — Architecture Diagrams

High-level architectural diagrams highlighting our **Domain-Partitioned, Event-Driven Microservices / Service-Based** architecture, showing each business domain, strict database isolation, and the distinction between **Synchronous (HTTP/REST)**, **Asynchronous (RabbitMQ Events)**, and **Real-Time Push (WebSocket)** communication.

---

## 1. Domain & Communication Overview

![MUNA Domain-Partitioned Event-Driven Architecture](architecture-diagram.svg)

---

## 2. Mermaid Diagram — Domains & Request Types (Sync vs. Async vs. Real-Time)

```mermaid
flowchart TB
    UI["MUNA Web App<br/>(Collectors & Artists)"]
    GW["API Gateway<br/>(Routing · Auth · Rate Limiting)"]

    UI -->|"Sync HTTP/REST"| GW
    GW -.->|"Real-Time Push (WebSockets)"| UI

    subgraph Domains["4 Domain-Partitioned Services (No Direct Service-to-Service Calls)"]
        CAT["Catalog Service<br/>Artworks · Search · Watchlist · Profiles"]
        BID["Bidding Service ★<br/>Live Bids · Concurrency · 5s Soft-Close · Closing"]
        NOTIF["Notification Service<br/>Instant Alerts & History"]
        PAY["Payment Service<br/>Idempotent Checkout & Audit Log"]
    end

    GW -->|"Sync: Search / Upload / Create Lot"| CAT
    GW -->|"Sync: Place Bid / Get State"| BID
    GW -->|"Sync: Read Notifications"| NOTIF
    GW -->|"Sync: Confirm Payment"| PAY

    BID -.->|"WS: Live Price & Countdown"| GW
    NOTIF -.->|"WS: Instant Outbid / Won Alerts"| GW

    BUS[["Asynchronous Event Bus (RabbitMQ)<br/>Durable Topic Exchange + Dead Letter Queue"]]

    CAT -.->|"Async: auction.created"| BUS
    BUS -.->|"Async: bid.placed, auction.closed"| CAT

    BUS -.->|"Async: auction.created"| BID
    BID -.->|"Async: bid.placed, bid.outbid,<br/>auction.ending_soon, auction.closed"| BUS

    BUS -.->|"Async: bid.outbid,<br/>auction.ending_soon, auction.closed"| NOTIF
    BUS -.->|"Async: auction.closed"| PAY

    CAT --- CATDB[("Catalog DB + S3")]
    BID --- BIDDB[("Bidding DB + Redis")]
    NOTIF --- NOTIFDB[("Notification DB + Redis")]
    PAY --- PAYDB[("Payment DB")]
=======
# MUNA — Detailed Architecture Diagrams

This document provides the complete visual and Mermaid architectural blueprints for the **MUNA Online Art Auction Platform**.

---

## 1. Full System Topology & Network Isolation (Vector Diagram)

![MUNA Full System Architecture](architecture-diagram.svg)

---

## 2. Container & Event-Driven Topology (Mermaid)

```mermaid
flowchart TB
    subgraph Client["Collector & Artist Browser"]
        UI["MUNA React 19 App<br/>Profile Switcher · Live Studio · Checkout · Alerts"]
    end

    subgraph EdgeNet["Docker edge Network (No access to Postgres / RabbitMQ / S3)"]
        FE["frontend (Nginx :3000)<br/>SPA + /api & /ws Reverse Proxy"]
        GW["api-gateway (WebFlux :8080)<br/>Bearer Auth · Redis Rate Limiter · WS Proxy"]
    end

    subgraph Services["Stateless Domain Services (Java 21 · Spring Boot 4.2 · Hexagonal)"]
        CAT["catalog-service<br/>Artworks · Active Search · Watchlist · Profiles"]
        BID["bidding-service ★ Core Quantum<br/>FOR UPDATE · 5s Soft-Close · ShedLock · Outbox"]
        NOTIF["notification-service<br/>< 1s WS Alerts · Single-Row Broadcasts"]
        PAY["payment-service<br/>Idempotent Checkout · Mock Gateway · Audit"]
    end

    subgraph DataNet["Docker data Network (Isolated Per-Service Stores & Brokers)"]
        S3[("SeaweedFS 3.85 (S3)<br/>Bucket: artworks")]
        subgraph PG["PostgreSQL 17 (UTC · Role-per-Service · REVOKE PUBLIC)"]
            CATDB[("catalog_db")]
            BIDDB[("bidding_db")]
            NOTIFDB[("notification_db")]
            PAYDB[("payment_db<br/>+ immutable audit triggers")]
        end
        RMQ[["RabbitMQ 4.1 (vhost: auction)<br/>auction.events → Quorum Queues<br/>DLX: auction.events.dlx → auction.events.dlq"]]
        REDIS[("Redis 7.2<br/>Pub/Sub · Catalog Cache · Rate Limit")]
    end

    UI -->|"HTTP / WebSocket"| FE
    FE -->|"/api/** & /ws/**"| GW

    GW -->|"/api/artworks, /auctions, /watchlist, /profiles"| CAT
    GW -->|"/api/auctions/{id}/bids, /ws/auctions/**"| BID
    GW -->|"/api/notifications/**, /ws/notifications/**"| NOTIF
    GW -->|"/api/payments/**"| PAY
    GW -.->|"INCR gateway:ratelimit:*"| REDIS

    CAT --> CATDB
    CAT -->|"S3 Put/Get"| S3
    CAT <-->|"v<epoch> Read Cache"| REDIS

    BID --> BIDDB
    BID <-->|"Pub/Sub bidding:auction:*"| REDIS

    NOTIF --> NOTIFDB
    NOTIF <-->|"Pub/Sub notification:*"| REDIS

    PAY --> PAYDB

    CAT -.->|"Outbox: auction.created"| RMQ
    RMQ -.->|"bidding.auction.created"| BID
    BID -.->|"Outbox: bid.placed, bid.outbid,<br/>auction.ending_soon, auction.closed"| RMQ
    RMQ -.->|"catalog.auction.events<br/>(bid.placed, auction.closed)"| CAT
    RMQ -.->|"notification.auction.events<br/>(bid.outbid, ending_soon, closed)"| NOTIF
    RMQ -.->|"payment.auction.closed<br/>(auction.closed)"| PAY
>>>>>>> dc43255d9afeb1380ae34bed31865bec5f8f9944
```

---

<<<<<<< HEAD
## 3. End-to-End Event-Driven Flow (Sequence)

```mermaid
sequenceDiagram
    actor User as Collector / Artist
    participant GW as API Gateway
    participant CAT as Catalog Service
    participant BID as Bidding Service
    participant BUS as RabbitMQ (Async)
    participant NOTIF as Notification Service
    participant PAY as Payment Service

    User->>GW: Sync HTTP: Upload Art & Create Auction
    GW->>CAT: Persist Artwork (S3) & Auction
    CAT--)BUS: Async: auction.created
    BUS--)BID: Register Live Auction

    User->>GW: Sync HTTP: Place Bid
    GW->>BID: Lock Row, Validate UTC, 5s Soft-Close
    BID--)User: Real-Time WS: Updated Price & Countdown
    BID--)BUS: Async: bid.placed + bid.outbid
    BUS--)CAT: Sync Price & Invalidate Cache
    BUS--)NOTIF: Push Instant Outbid Alert (WS)

    Note over BID: Auction Window Expires (UTC)
    BID--)BUS: Async: auction.closed
    BUS--)CAT: Hide Closed Auction from Active Search
    BUS--)NOTIF: Notify Winner (WS)
    BUS--)PAY: Initiate Idempotent Checkout

    User->>GW: Sync HTTP: Confirm Payment
    GW->>PAY: Authorize & Append Immutable Audit Record
=======
## 3. End-to-End Auction, Anti-Sniping, Alert & Checkout Flow (Sequence Diagram)

```mermaid
sequenceDiagram
    autonumber
    actor Artist
    actor BidderA as Collector A
    actor BidderB as Collector B
    participant GW as api-gateway
    participant CAT as catalog-service
    participant S3 as SeaweedFS (S3)
    participant BID as bidding-service (N replicas)
    participant RMQ as RabbitMQ (auction.events)
    participant REDIS as Redis Pub/Sub + Cache
    participant NOTIF as notification-service
    participant PAY as payment-service

    %% 1. Listing
    Artist->>GW: POST /api/artworks (multipart image)
    GW->>CAT: Forward (+ X-Authenticated-User)
    CAT->>S3: PutObject artworks/{id}/file.jpg
    CAT-->>Artist: 201 artworkId + /api/artworks/{id}/image

    Artist->>GW: POST /api/auctions (UTC window, prices)
    GW->>CAT: Save auction + Outbox(auction.created)
    CAT-->>REDIS: INCR catalog:cache:version (O(1) evict)
    CAT-->>RMQ: OutboxRelay -> auction.created (confirmed)
    RMQ-->>BID: Consume auction.created (idempotent)

    %% 2. Bidding + 5s Soft-Close + Live Fan-Out
    BidderA->>GW: POST /api/auctions/{id}/bids ($150)
    GW->>BID: SELECT ... FOR UPDATE (bidding_db)
    BID-->>REDIS: afterCommit -> bidding:auction:{id}
    REDIS-->>BidderB: WS BID_PLACED ($150)
    BID-->>RMQ: OutboxRelay -> bid.placed

    Note over BidderB,BID: Final 5 seconds (< 5s remaining)
    BidderB->>GW: POST /api/auctions/{id}/bids ($200)
    GW->>BID: SELECT ... FOR UPDATE -> extends endTimeUtc = now + 5s!
    BID-->>REDIS: afterCommit -> BID_PLACED ($200, extended endTimeUtc)
    REDIS-->>BidderA: WS live price $200 + countdown reset to 5s
    BID-->>RMQ: OutboxRelay -> bid.placed + bid.outbid (Collector A)

    RMQ-->>CAT: bid.placed -> update price & endTimeUtc + evict cache
    RMQ-->>NOTIF: bid.outbid -> persist & Redis push (< 1s)
    NOTIF-->>BidderA: WS NOTIFICATION_CREATED (top-center pill alert)

    %% 3. Closing & Idempotent Checkout
    Note over BID: Extended UTC deadline expires
    BID->>BID: ShedLock closeExpiredAuctions() -> CLOSED + Outbox(auction.closed)
    BID-->>REDIS: WS AUCTION_CLOSED (Winner: Collector B)
    BID-->>RMQ: OutboxRelay -> auction.closed

    RMQ-->>CAT: Mark CLOSED + evict active catalog cache
    RMQ-->>NOTIF: Notify Winner (Collector B)
    RMQ-->>PAY: Create PENDING_CHECKOUT (auction_id UNIQUE + audit row)

    BidderB->>GW: POST /api/payments/{id}/confirm (Visa 4242)
    GW->>PAY: MockPaymentGateway -> COMPLETED + append-only audit row
    PAY-->>BidderB: 200 Receipt (MUNA-TX-...)
```

---

## 4. Kubernetes High-Availability & Independent Elasticity (`k8s/`)

```mermaid
flowchart LR
    subgraph K8s["Kubernetes Namespace: art-auction"]
        FE_SVC["Service: frontend (NodePort :30000)"] --> FE_POD["Deployment: frontend<br/>replicas: 2 · probes"]
        GW_SVC["Service: api-gateway (NodePort :30080)"] --> GW_POD["Deployment: api-gateway<br/>replicas: 2 · probes"]

        GW_POD --> CAT_POD["catalog-service<br/>replicas: 2 · readiness 3s"]
        GW_POD --> BID_POD["bidding-service ★<br/>replicas: 2..10 · readiness 3s"]
        GW_POD --> NOTIF_POD["notification-service<br/>replicas: 2 · readiness 3s"]
        GW_POD --> PAY_POD["payment-service<br/>replicas: 2 · readiness 3s"]

        HPA["HorizontalPodAutoscaler<br/>bidding-service-hpa<br/>min: 2 · max: 10 · CPU 60%<br/>scaleUp stabilization: 0s"] -.->|"Scales independently<br/>during final-60s spikes"| BID_POD
    end
>>>>>>> dc43255d9afeb1380ae34bed31865bec5f8f9944
```

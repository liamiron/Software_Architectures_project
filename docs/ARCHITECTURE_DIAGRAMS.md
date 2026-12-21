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
```

---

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
```

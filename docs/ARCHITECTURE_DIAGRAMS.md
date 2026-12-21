# MUNA - Architecture Diagram

High-level view of MUNA's **Domain-Driven, Event-Driven Microservices (Broker Topology)** architecture:
* **4 independently deployable domain services** (bounded contexts with **database per service**, zero shared DBs, and zero shared domain libraries)
* **Monolithic Frontend (MUNA)** communicating through a stateless **API Layer (API Gateway proxy)** via **Synchronous REST**
* **Choreography via Event Broker (RabbitMQ)** using pub-sub topics (`auction.events` + DLQ) for all cross-service workflows
* **Real-Time Push (WebSockets + Redis Pub/Sub)** for live auction prices and `< 1s` alerts across stateless replicas

![MUNA Event-Driven Microservices Architecture](architecture-diagram.svg)

---

## Mermaid Overview

```mermaid
flowchart TB
    UI["MUNA Web App<br/>(Monolithic Frontend)"]
    GW["API Gateway<br/>(Proxy · Auth · Rate Limit)"]

    UI -->|"Sync REST (HTTP)"| GW
    GW -.->|"Real-Time Push (WS)"| UI

    CAT["Catalog Service<br/>(Artworks · Search · Profiles)"]
    BID["Bidding Service<br/>(Live Bids · Soft-Close · Closing)"]
    NOTIF["Notification Service<br/>(Instant Alerts & History)"]
    PAY["Payment Service<br/>(Winner Checkout & Audit)"]

    GW -->|"Sync REST: Browse / Upload / Create"| CAT
    GW -->|"Sync REST: Place Bid"| BID
    GW -->|"Sync REST: View Alerts"| NOTIF
    GW -->|"Sync REST: Confirm Payment"| PAY

    BID -.->|"WS: Live Prices"| GW
    NOTIF -.->|"WS: Live Alerts"| GW

    MQ[["RabbitMQ - Event Broker (Broker Topology · Pub/Sub + DLQ)"]]

    CAT -.->|"Async: auction.created"| MQ
    MQ -.->|"Async: bid.placed, auction.closed"| CAT
    MQ -.->|"Async: auction.created"| BID
    BID -.->|"Async: bid.placed, bid.outbid,<br/>ending_soon, auction.closed"| MQ
    MQ -.->|"Async: bid.outbid, ending_soon, closed"| NOTIF
    MQ -.->|"Async: auction.closed"| PAY

    CAT --- DB1[("Catalog DB + S3 + Cache")]
    BID --- DB2[("Bidding DB + Redis")]
    NOTIF --- DB3[("Notification DB + Redis")]
    PAY --- DB4[("Payment DB (Append-Only)")]
```

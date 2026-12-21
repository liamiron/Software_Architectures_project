# MUNA — Architecture Diagram

High-level overview of MUNA's **Domain-Partitioned, Event-Driven Microservices** architecture:
* **4 isolated domain services** (each owning its own database — zero shared DBs, zero direct service-to-service calls)
* **Synchronous (HTTP/REST)** requests from the user through the **API Gateway**
* **Asynchronous Domain Events** via **RabbitMQ** for all cross-service workflows
* **Real-Time Push (WebSockets)** for live auction prices and instant alerts

![MUNA Event-Driven Microservices Architecture](architecture-diagram.svg)

---

## Mermaid Overview

```mermaid
flowchart TB
    UI["MUNA Web App"]
    GW["API Gateway"]

    UI -->|"Sync HTTP"| GW
    GW -.->|"Real-Time WebSockets"| UI

    CAT["Catalog Service<br/>(Artworks & Search)"]
    BID["Bidding Service<br/>(Live Bids & Closing)"]
    NOTIF["Notification Service<br/>(Instant Alerts)"]
    PAY["Payment Service<br/>(Winner Checkout)"]

    GW -->|"Sync: Browse / Upload / Create"| CAT
    GW -->|"Sync: Place Bid"| BID
    GW -->|"Sync: View Alerts"| NOTIF
    GW -->|"Sync: Confirm Payment"| PAY

    BID -.->|"WS: Live Prices"| GW
    NOTIF -.->|"WS: Live Alerts"| GW

    MQ[["RabbitMQ — Async Event Bus"]]

    CAT -.->|"Async: auction.created"| MQ
    MQ -.->|"Async: bid.placed, auction.closed"| CAT
    MQ -.->|"Async: auction.created"| BID
    BID -.->|"Async: bid.placed, bid.outbid,<br/>ending_soon, auction.closed"| MQ
    MQ -.->|"Async: bid.outbid, ending_soon, closed"| NOTIF
    MQ -.->|"Async: auction.closed"| PAY

    CAT --- DB1[("Catalog DB + S3")]
    BID --- DB2[("Bidding DB + Redis")]
    NOTIF --- DB3[("Notification DB + Redis")]
    PAY --- DB4[("Payment DB")]
```

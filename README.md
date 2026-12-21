# MUNA - Online Art Auction Platform

Master's Software Architecture project implementing a 100% local, self-contained **Event-Driven Microservices (Broker Topology)** platform for live online art auctions, with zero external cloud or third-party dependencies.

* **Architecture Report (Structure, Code References, Trade-Offs & GenAI Usage):** [ARCHITECTURE.md](ARCHITECTURE.md)
* **Architecture Diagram (SVG + Mermaid):** [docs/ARCHITECTURE_DIAGRAMS.md](docs/ARCHITECTURE_DIAGRAMS.md) | [docs/architecture-diagram.svg](docs/architecture-diagram.svg)
* **Specification & Progress:** [docs/ARCHITECTURE_SPEC.md](docs/ARCHITECTURE_SPEC.md) | [docs/IMPLEMENTATION_PLAN.md](docs/IMPLEMENTATION_PLAN.md) | [PROGRESS.md](PROGRESS.md)

![MUNA Event-Driven Microservices Architecture](docs/architecture-diagram.svg)

---

## Quick Start (Only Docker Required)

```powershell
# 1. Build and start the entire 10-container platform
#    (PostgreSQL, RabbitMQ, Redis, SeaweedFS S3, 4 domain services, API Gateway, MUNA React UI)
docker compose up --build -d --wait

# 2. Run all automated backend tests, ArchUnit modularity rules, and JaCoCo coverage gates
.\scripts\test.ps1 check              # Linux/macOS: ./scripts/test.sh check
.\scripts\verify-coverage.ps1         # Enforces >= 95% bidding & payment, >= 85% overall (95.03% achieved)

# 3. Run live failover, k6 spike load test, K8s manifest validation, and coverage verification
.\scripts\verify-m11.ps1
```

To stop and clean up local volumes:
```powershell
docker compose down -v
```

---

## Local Endpoints

| URL | Purpose |
| :--- | :--- |
| http://localhost:3000 | **MUNA** Web App (Monolithic React frontend: live bidding, server-side search, S3 image upload, live alerts, winner checkout, profile switcher) |
| http://localhost:8080/actuator/health | API Gateway (proxy layer) health |
| http://localhost:8080/health/{catalog,bidding,notification,payment} | Per-service health (DB, RabbitMQ, Redis) via API Gateway |
| http://localhost:8082/swagger-ui/index.html | Bidding Service Swagger UI (direct access) |
| http://localhost:8080/swagger-ui/index.html | Bidding Service Swagger UI (via API Gateway, public routes only) |
| http://localhost:15672 | RabbitMQ Management UI (`admin` / `admin`, local inspection only) |

---

## Automated Verification, Load Testing & Local Kubernetes

| Command | What It Verifies |
| :--- | :--- |
| `.\scripts\verify-m1.ps1` to `verify-m10.ps1` | End-to-end checks for data isolation, bidding concurrency, outbox/DLQ reliability, cross-replica WebSockets, MUNA UI, idempotent payments + append-only audit log, `< 1s` notifications, SeaweedFS S3 + server-side search + gateway auth/rate-limiting, 5s anti-sniping soft-close, and persisted collector profiles |
| `.\scripts\run-load-test.ps1` | Runs containerized `grafana/k6:0.56.0` last-60-seconds spike test (`-Profile local` or `-Profile spec` for 2,000 VUs / 500 bids/s) |
| `.\scripts\verify-m11.ps1` | Validates `k8s/` manifests, scales `bidding-service` to 2 replicas and kills 1 (`0.76s` failover, `< 10s` target), runs k6, and verifies aggregated JaCoCo coverage |
| `kubectl apply -f k8s/` | Deploys the full multi-replica stack + `bidding-service` HPA (`2..10` replicas) to local Kubernetes ([k8s/README.md](k8s/README.md)) |

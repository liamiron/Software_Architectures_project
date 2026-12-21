# MUNA — Online Art Auction Platform

Graduate Software Architecture project implementing a 100% local, self-contained **hybrid Service-Based + Event-Driven** online art auction platform (zero external cloud or third-party dependencies).

* **Final Architecture Report & Traceability Matrix:** [ARCHITECTURE.md](ARCHITECTURE.md)
* **Detailed Architecture Diagrams (SVG + Mermaid):** [docs/ARCHITECTURE_DIAGRAMS.md](docs/ARCHITECTURE_DIAGRAMS.md) · [docs/architecture-diagram.svg](docs/architecture-diagram.svg)
* **Specification & Milestones:** [docs/ARCHITECTURE_SPEC.md](docs/ARCHITECTURE_SPEC.md) · [docs/IMPLEMENTATION_PLAN.md](docs/IMPLEMENTATION_PLAN.md) · [PROGRESS.md](PROGRESS.md)

![MUNA System Architecture](docs/architecture-diagram.svg)

---

## Quick Start (Only Docker Required)

```powershell
# 1. Build and start the entire 10-container platform (PostgreSQL, RabbitMQ, Redis, SeaweedFS S3, 4 services, Gateway, MUNA UI)
docker compose up --build -d --wait

# 2. Run all automated backend tests, ArchUnit rules, and JaCoCo coverage gates (inside a JDK 21 container)
.\scripts\test.ps1 check              # Linux/macOS: ./scripts/test.sh check
.\scripts\verify-coverage.ps1         # Enforces >= 95% bidding & payment, >= 85% overall (currently 95.03%)

# 3. Run live end-to-end milestone verifications (failover, k6 load test, events, payments, profiles)
.\scripts\verify-m11.ps1              # Validates k8s/, 2-replica < 10s failover, k6 spike test, and coverage gate
```

To stop and wipe local volumes:
```powershell
docker compose down -v
```

---

## Local Endpoints

| URL | Purpose |
| :--- | :--- |
| http://localhost:3000 | **MUNA** Web App (React UI — live bidding, server-side search, MinIO/S3 upload, live alerts, checkout, profile switcher) |
| http://localhost:8080/actuator/health | API Gateway health |
| http://localhost:8080/health/{catalog,bidding,notification,payment} | Per-service health (DB, RabbitMQ, Redis) via API Gateway |
| http://localhost:8082/swagger-ui/index.html | Bidding Service Swagger UI (direct — includes internal seeding) |
| http://localhost:8080/swagger-ui/index.html | Bidding Service Swagger UI (via API Gateway — public routes only) |
| http://localhost:15672 | RabbitMQ Management UI (`admin` / `admin`, local debugging only) |

---

## Verification, Load Testing & Local Kubernetes

| Command | What It Verifies |
| :--- | :--- |
| `.\scripts\verify-m1.ps1` – `verify-m10.ps1` | Incremental end-to-end proofs for infrastructure, bidding concurrency, outbox/DLQ, Redis WebSockets, MUNA UI, idempotent payments + immutable audit log, `< 1s` notifications, SeaweedFS S3 + server-side search + gateway auth/rate-limiting, 5s anti-sniping soft-close, and persisted collector profiles |
| `.\scripts\run-load-test.ps1` | Runs `grafana/k6:0.56.0` spike test (`-Profile local` or `-Profile spec` for 2,000 VUs / 500 bids/s) |
| `.\scripts\verify-m11.ps1` | Validates `k8s/` manifests, scales `bidding-service` to 2 replicas and kills 1 (`< 10s` failover proof), runs k6, and checks aggregated JaCoCo coverage |
| `kubectl apply -f k8s/` | Deploys the full HA stack + `bidding-service` HPA (`2..10` replicas) to local Kubernetes ([k8s/README.md](k8s/README.md)) |

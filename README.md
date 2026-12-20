# Online Art Auction Platform

Graduate Software Architecture project: a hybrid **service-based + event-driven** auction platform.
Specification: [docs/ARCHITECTURE_SPEC.md](docs/ARCHITECTURE_SPEC.md) · Plan: [docs/IMPLEMENTATION_PLAN.md](docs/IMPLEMENTATION_PLAN.md) ·
Design report: [ARCHITECTURE.md](ARCHITECTURE.md) · Status: [PROGRESS.md](PROGRESS.md)

## Quick start (only Docker required)

```bash
docker compose up --build -d --wait      # build + start everything, wait until healthy
./scripts/verify-m1.sh                   # or: .\scripts\verify-m1.ps1  (end-to-end checks)
./scripts/test.sh                        # or: .\scripts\test.ps1       (all tests, in a JDK 21 container)
docker compose down -v                   # stop and delete local data
```

| URL | What |
|---|---|
| http://localhost:3000 | **MUNA** Live Art Auction web app (React UI) |
| http://localhost:8080/actuator/health | API gateway health |
| http://localhost:8080/health/{catalog,bidding,notification,payment} | Service health (DB + broker) via gateway |
| http://localhost:8082/swagger-ui/index.html | Bidding Service Swagger UI (direct — includes dev auction seeding) |
| http://localhost:8080/swagger-ui/index.html | Bidding Service Swagger UI (via API gateway — public routes only) |
| http://localhost:15672 | RabbitMQ management UI (`admin` / `admin`, local only) |

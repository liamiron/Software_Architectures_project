# Last-60-Seconds Spike Load Test (k6)

Validates the **Responsiveness** and **Elasticity** architecture characteristics from
[docs/ARCHITECTURE_SPEC.md](../docs/ARCHITECTURE_SPEC.md) with zero host tooling required
(runs inside the official `grafana/k6` Docker container).

## Run Locally (Docker Compose)

```powershell
# Default laptop profile (40 concurrent browsers + 30 bids/sec for 15s)
.\scripts\run-load-test.ps1

# Full specification profile (2,000 active users + 500 bids/sec for 60s — run against multi-replica K8s/HPA)
.\scripts\run-load-test.ps1 -Profile spec
```

## Enforced Thresholds

| Metric | Threshold | Spec Alignment |
| :--- | :--- | :--- |
| `bid_duration` p95 | `< 200ms` | Bid validation & broadcast `< 200ms` (p95) |
| `bid_duration` p99 | `< 500ms` | Bid validation & broadcast `< 500ms` (p99) |
| `browse_duration` p95 | `< 500ms` | Catalog browsing & search `< 500ms` |
| `server_error_rate` | `0%` | Zero unexpected `5xx` failures under contention |

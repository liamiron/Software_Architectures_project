# Local Kubernetes Deployment Guide (MUNA Art Auction Platform)

These manifests run the full 4-service + API Gateway + React UI + local infrastructure stack
on any local Kubernetes cluster (**Docker Desktop Kubernetes**, **kind**, or **minikube**)
with **zero external cloud dependencies**.

## 1. Build Local Images

```bash
docker compose build
```

*(If using `kind`, load the images with `kind load docker-image art-auction-catalog-service:latest ...`.)*

## 2. Apply Manifests

```bash
kubectl apply -f k8s/00-namespace-and-config.yaml
kubectl apply -f k8s/10-infrastructure.yaml
kubectl -n art-auction rollout status deploy/postgres deploy/rabbitmq deploy/redis deploy/object-storage

kubectl apply -f k8s/20-services.yaml
kubectl apply -f k8s/30-hpa.yaml
kubectl -n art-auction get pods,svc,hpa
```

## 3. Access Locally

| Component | URL |
| :--- | :--- |
| **MUNA Web UI** | http://localhost:30000 |
| **API Gateway** | http://localhost:30080 |

## 4. Verify Elasticity & `< 10s` Automated Failover

* **Independent Elasticity:** `bidding-service-hpa` (`k8s/30-hpa.yaml`) scales `bidding-service` from **2 → 10 replicas** on CPU > 60% with `stabilizationWindowSeconds: 0` for fast last-60-second spike scale-up.
* **Automated Failover (`< 10s`):** Every service runs `replicas: 2` with `readinessProbe` (`periodSeconds: 3`, `failureThreshold: 2`), removing an unhealthy pod from Service endpoints in `<= 6s`:
  ```bash
  kubectl -n art-auction delete pod -l app=bidding-service --wait=false
  ```

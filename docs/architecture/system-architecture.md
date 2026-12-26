# BookFlow — System Architecture

## 1. Architectural Overview

BookFlow is a Physical Library Management and Book Reservation Platform built with a deliberately scoped, production-grade microservice architecture:

- **Two Business Microservices**:
  1. **Auth Service** (`auth-service`) — owns user identity, credentials, role assignments, RS256 JWT signing, refresh token rotation, and administrative user management.
  2. **Library Service** (`library-service`, deployed as **two load-balanced instances**: `library-service-1` and `library-service-2`) — owns the book catalog, authors, categories, physical copy inventory, FIFO reservation queues, borrowing/loan operations, cluster-safe expiration/overdue schedulers, and library statistics.
- **One Infrastructure Entry Point**:
  - **API Gateway** (`api-gateway`) — Spring Cloud Gateway + Spring Cloud LoadBalancer (`SimpleDiscoveryClient`), handling routing, CORS, security headers, request logging, and RS256 public-key JWT verification.
- **Data & Cache Stores**:
  - **PostgreSQL 16** — single database engine hosting two logically isolated databases (`auth_db` and `library_db`) with dedicated least-privilege database roles (`auth_user` and `library_user`) and zero cross-database foreign keys.
  - **Redis 7** — shared read-through/write-evict cache for stable catalog read models (books, catalog pages, authors, categories). Never used as a source of truth for inventory or reservation queues.
- **Presentation Layer**:
  - **React + TypeScript SPA** (`frontend`) — communicates exclusively with the API Gateway.

```mermaid
flowchart TD
    User["Browser User / Admin"] --> Frontend["React + TypeScript Frontend"]
    Frontend -->|"HTTP / JSON + Cookie (Refresh)"| Gateway["API Gateway (Spring Cloud Gateway :8080)"]

    subgraph LoadBalancing["Spring Cloud LoadBalancer (SimpleDiscoveryClient)"]
        Gateway -->|"lb://AUTH-SERVICE"| Auth["Auth Service (:8081)"]
        Gateway -->|"lb://LIBRARY-SERVICE (Round-Robin)"| Lib1["Library Service Instance 1 (:8082)"]
        Gateway -->|"lb://LIBRARY-SERVICE (Round-Robin)"| Lib2["Library Service Instance 2 (:8082)"]
    end

    Auth -->|"JDBC (auth_user)"| AuthDB[("PostgreSQL: auth_db")]
    Lib1 -->|"JDBC (library_user)"| LibDB[("PostgreSQL: library_db")]
    Lib2 -->|"JDBC (library_user)"| LibDB
    Lib1 -->|"Spring Cache"| Redis[("Redis 7 Cache")]
    Lib2 -->|"Spring Cache"| Redis
    Lib1 -.->|"Optional Sync Active-User Check"| Auth
    Lib2 -.->|"Optional Sync Active-User Check"| Auth
```

## 2. Docker Infrastructure Topology

All services run inside a dedicated internal Docker bridge network (`bookflow-network`). Only the **API Gateway** (`:8080`) and optional **Frontend** (`:3000`) publish ports to the host machine; PostgreSQL, Redis, Auth Service, and both Library Service instances communicate strictly over internal Docker DNS.

```mermaid
flowchart LR
    HostPort8080["Host :8080"] --> GW["Container: api-gateway"]
    HostPort3000["Host :3000 (Optional)"] --> FE["Container: frontend (Nginx)"]
    FE -.->|"Browser calls :8080"| HostPort8080

    subgraph DockerNetwork["Docker Bridge Network: bookflow-network"]
        GW --> AS["Container: auth-service (:8081)"]
        GW --> LS1["Container: library-service-1 (:8082)"]
        GW --> LS2["Container: library-service-2 (:8082)"]

        AS --> PG["Container: postgres (:5432)"]
        LS1 --> PG
        LS2 --> PG

        LS1 --> RD["Container: redis (:6379)"]
        LS2 --> RD
    end

    PG --- VolPG[("Volume: postgres_data")]
    RD --- VolRD[("Volume: redis_data")]
```

### Container Inventory

| # | Service Name | Image / Build | Internal Port | Host Port | Role |
|---|--------------|---------------|---------------|-----------|------|
| 1 | `postgres` | `postgres:16-alpine` | `5432` | None (internal) | Hosts `auth_db` and `library_db` |
| 2 | `redis` | `redis:7-alpine` | `6379` | None (internal) | Shared catalog cache for Library Service |
| 3 | `auth-service` | `backend/auth-service` | `8081` | None (internal) | Identity, RS256 JWT issuance, user management |
| 4 | `library-service-1` | `backend/library-service` | `8082` | None (internal) | Library domain instance #1 |
| 5 | `library-service-2` | `backend/library-service` | `8082` | None (internal) | Library domain instance #2 |
| 6 | `api-gateway` | `backend/api-gateway` | `8080` | `8080` | Central HTTP entry point & load balancer |
| 7 | `frontend` *(optional presentation container)* | `frontend` (Vite -> Nginx) | `80` | `3000` | Serves production React SPA |

## 3. Architectural Boundaries & Non-Goals

To preserve clarity, maintainability, and operational simplicity:
- **No message brokers** (no Kafka, RabbitMQ, CQRS, Event Sourcing, or distributed Sagas).
- **No external service registry** (no Eureka or Consul; uses static `SimpleDiscoveryClient` with Spring Cloud LoadBalancer).
- **No shared database tables** between Auth Service and Library Service; Library Service references users strictly by `UUID` (`user_id`).
- **PostgreSQL is the single source of truth** for inventory, FIFO reservation queues, concurrency locks, and loan records.

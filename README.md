# BookFlow — Physical Library Management & Book Reservation Platform

BookFlow is a full-stack physical library management, FIFO book reservation, and loan-tracking platform built with **Java 21**, **Spring Boot 3.4.5**, **Spring Cloud Gateway & LoadBalancer 2024.0.1**, **PostgreSQL 16**, **Redis 7**, **React 19 + TypeScript**, and **Docker Compose**.

## Architecture

```text
React Frontend (:3000)
        │
        ▼
  API Gateway (:8080, Spring Cloud Gateway + LoadBalancer)
        │
   ┌────┴──────────────────────┐
   ▼                           ▼
Auth Service (:8081)    Library Service x2 (:8082)
   │                    (library-service-1, library-service-2)
   ▼                      │                 │
auth_db (PostgreSQL)   library_db (PG)    Redis 7 Cache
```

- **Exactly 2 business microservices**: `backend/auth-service` (`com.bookflow.auth`) and `backend/library-service` (`com.bookflow.library`, running as two round-robin load-balanced instances).
- **1 API Gateway**: `backend/api-gateway` (`com.bookflow.gateway`) using `SimpleDiscoveryClient` + Spring Cloud LoadBalancer and independent public-key RS256 JWT validation.
- **Database Isolation**: Single PostgreSQL 16 container with logically separated `auth_db` (`auth_user`) and `library_db` (`library_user`), Flyway migrations (`V1`–`V3` and `V1`–`V8`), and Hibernate `ddl-auto: validate`.
- **Shared Caching**: Authenticated Redis 7 shared across both Library Service instances with transaction-aware after-commit invalidation and graceful PostgreSQL fallback.
- **Security**: RS256 asymmetric JWTs (`private.pem` mounted only in `auth-service`), BCrypt password hashing, `HttpOnly` refresh token cookie rotation + reuse detection + double-submit `XSRF-TOKEN`.

## Prerequisites

- Docker Desktop (with Docker Compose)
- Java 21 LTS & Maven 3.9+ (for running backend tests locally)
- Node.js 22+ & npm (for frontend development/tests)

## Quick Start (Docker Compose)

1. **Create `.env` from the template** (skip if `.env` already exists):
   ```bash
   cp .env.example .env
   ```
   Edit `.env` to set strong passwords and optional seeded demo credentials (`DEMO_ADMIN_EMAIL`/`DEMO_ADMIN_PASSWORD`, `DEMO_USER_EMAIL`/`DEMO_USER_PASSWORD`).

2. **Generate RSA-2048 JWT keys** (skip if `infrastructure/keys/private.pem` & `public.pem` already exist):
   ```powershell
   # Windows PowerShell
   .\infrastructure\scripts\generate-jwt-keys.ps1
   ```
   ```bash
   # Linux / macOS / Git Bash
   ./infrastructure/scripts/generate-jwt-keys.sh
   ```

3. **Start the full 7-container stack**:
   ```bash
   docker compose up -d --build --wait
   ```

4. **Open BookFlow**:
   - **Frontend Web App**: http://localhost:3000
   - **API Gateway**: http://localhost:8080 (`http://localhost:8080/api/gateway/health`)
   - **Unified Swagger UI**: http://localhost:8080/swagger-ui.html (Auth Service + Library Service OpenAPI docs)

5. **Stop safely (preserving PostgreSQL & Redis volumes)**:
   ```bash
   docker compose stop
   # or remove stopped containers while keeping all data volumes:
   docker compose down
   ```
   > **Warning**: Never run `docker compose down -v` unless you intentionally want to wipe all database and Redis volumes.

## Cloud Deployment (Render Blueprint + Neon PostgreSQL + Vercel)

BookFlow includes a 100% free-tier [render.yaml](render.yaml) Blueprint for **Render** (`bookflow-nika-auth`, `bookflow-nika-library-1`, `bookflow-nika-library-2`, `bookflow-nika-gateway`) paired with **Neon** PostgreSQL (`auth_db` + `library_db`) and **Vercel** for the React frontend (`frontend/vercel.json`, `frontend/.env.production`). It avoids provisioning a Render Key Value instance so it never collides with Render's 1-free-Key-Value-per-workspace quota (optional Redis can be attached anytime via `SPRING_DATA_REDIS_URL` + `LIBRARY_CACHE_ENABLED=true`).

- **No secrets in Git**: All Neon database credentials and Base64-encoded RSA keys use `sync: false` in `render.yaml` and are entered securely in Render during Blueprint creation.
- **Key isolation**: Only `bookflow-nika-auth` receives `JWT_PRIVATE_KEY_PEM`; `bookflow-nika-gateway` and both Library Service instances receive only `JWT_PUBLIC_KEY_PEM`.
- **Unified Swagger UI**: `https://bookflow-nika-gateway.onrender.com/swagger-ui.html` (select **Auth Service API** or **Library Service API**, click **Authorize**, and paste the Bearer JWT from `/api/auth/login`).
- **Frontend on Vercel**: Import the repository with **Root Directory** `frontend` (`VITE_API_BASE_URL` defaults via `frontend/.env.production` to `https://bookflow-nika-gateway.onrender.com`).

## Running Automated Tests

```powershell
# Backend (explicitly use JDK 21 if JAVA_HOME defaults to another JDK)
cd backend/auth-service && mvn clean test
cd backend/api-gateway && mvn clean test
cd backend/library-service && mvn clean test

# Frontend
cd frontend
npm run lint
npm test
npm run build
```

## Documentation

- Architecture & Diagrams: `docs/architecture/`, `docs/database/`
- Security & API Reference: `docs/security/`, `docs/api/endpoint-reference.md`, [Swagger API Testing Guide](docs/api/SWAGGER_API_TESTING_GUIDE.md)
- Decisions & Engineering Log: `docs/decisions/architecture-decisions.md`, `docs/DEVELOPMENT_PROGRESS.md`, `docs/DEVELOPMENT_LOG.md`

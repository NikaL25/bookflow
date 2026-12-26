# BookFlow Development Progress

## Phase 1 - Workspace Inspection and Architecture
- [x] Repository inspected and toolchain verified (Java 21, Maven 3.9, Node 22, Docker 29.2.1)
- [x] Architecture documented (`docs/architecture/`)
- [x] ER diagrams created (`docs/database/`)
- [x] Security & authorization architecture documented (`docs/security/`)
- [x] API contracts defined (`docs/api/endpoint-reference.md`)
- [x] Architecture decisions recorded (`docs/decisions/architecture-decisions.md`)

## Phase 2 - Infrastructure
- [x] PostgreSQL Docker & multi-DB initialization (`auth_db`, `library_db`, least-privilege users)
- [x] Redis Docker configuration with health check and persistence
- [x] RSA-2048 development key generation script (`infrastructure/scripts/`)
- [x] Docker Compose networking, volumes, health checks
- [x] `.env.example` and `.gitignore`
- [x] Infrastructure verification (`postgres` & `redis` live health check)

## Phase 3 - Auth Service
- [x] Maven configuration (Spring Boot 3.4.5, Java 21, Security, OAuth2 JOSE RS256, JPA, Flyway, MapStruct, Springdoc, Testcontainers) — *Verified*
- [x] Flyway migrations (`V1__create_users.sql`, `V2__create_roles.sql`, `V3__create_refresh_tokens.sql`) & Hibernate `ddl-auto: validate` — *Verified via PostgreSQL 16 Testcontainers*
- [x] Domain entities & repositories (`User`, `Role`, `RefreshToken`) — *Verified*
- [x] Registration, Login (`AuthenticationManager` + BCrypt), RS256 JWT issuance/verification, HttpOnly Refresh Token rotation & reuse detection, CSRF protection, Logout — *Verified (`AuthAndUserIntegrationTest` & `JwtTokenServiceTest`)*
- [x] User profile (`/api/users/me` GET/PUT/PATCH + password change) and Admin user management (`/api/users/**`) with last-admin protection — *Verified*
- [x] Global exception handling, Bean Validation, OpenAPI/Swagger — *Verified*
- [x] Full Auth Service unit & Testcontainers integration test suite passing — *Verified (13/13 tests passed)*
- [x] Optional config-driven development demo user seeder (`APP_SEED_DEMO_USERS`) — *Implemented & verified in Phase 10 (`DemoUserSeeder`)*

## Phase 4 - API Gateway
- [x] Maven configuration (Spring Boot 3.4.5, Java 21, Spring Cloud 2024.0.1 Gateway + LoadBalancer, OAuth2 Resource Server RS256, Actuator, Springdoc WebFlux) — *Verified*
- [x] Static discovery (`SimpleDiscoveryClient`) for `AUTH-SERVICE` (`auth-service:8081`) and two `LIBRARY-SERVICE` instances (`library-service-1:8082`, `library-service-2:8082`) — *Verified*
- [x] Route definitions (`/api/auth/**`, `/api/users/**` -> `lb://AUTH-SERVICE`; `/api/books/**`, `/api/authors/**`, `/api/categories/**`, `/api/copies/**`, `/api/reservations/**`, `/api/loans/**`, `/api/admin/**` -> `lb://LIBRARY-SERVICE`) — *Verified*
- [x] Public-key-only RS256 JWT validation (signature, issuer, expiration), explicit CORS with `allowCredentials=true`, security headers, correlation-ID logging, untrusted identity header stripping, `/actuator/health` & `/api/gateway/health` — *Verified*
- [x] Multi-stage non-root `Dockerfile` and `docker-compose.yml` integration — *Docker image build & `docker compose config` verified; live multi-container traffic verification deferred until Phase 10 (after Library Service exists)*
- [x] Gateway routing, JWT rejection, CORS, security headers, health, and round-robin load-balancing integration tests — *Verified (`ApiGatewayIntegrationTest`: 5/5 passed)*

## Phase 5 - Library Service Foundation
- [x] Maven configuration (Spring Boot 3.4.5, Java 21, Web, Security, OAuth2 Resource Server RS256, JPA, Validation, Redis, Cache, Flyway, PostgreSQL, Actuator, MapStruct, Lombok, Springdoc, Testcontainers) — *Verified*
- [x] Database isolation (`library_db`, `library_user`, Hibernate `ddl-auto: validate`, HikariCP, UTC timestamps) & baseline Flyway migration (`V1__init_library_schema.sql`) — *Verified via PostgreSQL 16 Testcontainers*
- [x] Redis CacheManager with safe JSON serialization (`GenericJackson2JsonRedisSerializer` + allow-listed `PolymorphicTypeValidator`), explicit per-cache TTLs, and transaction-aware eviction — *Verified via Redis 7 Testcontainers*
- [x] Independent public-key-only RS256 JWT validation (signature, issuer, expiration), `SecurityUtils`/`AuthenticatedUser`, stateless RBAC (`USER`/`ADMIN`), global exception handling, and `InstanceHeaderFilter` — *Verified*
- [x] Configuration-driven internal `AuthServiceClient` (`RestClient` with connect/read timeouts and fail-safe handling) — *Verified*
- [x] Multi-stage non-root `Dockerfile` and `docker-compose.yml` alignment (`library-service-1` & `library-service-2` on port `8082`) — *Docker image build & `docker compose config` verified*
- [x] Foundation unit & Testcontainers integration tests passing — *Verified (`AuthServiceClientTest`: 3/3, `LibraryFoundationIntegrationTest`: 4/4 — 7/7 passed)*

## Phase 6 - Library Catalog and Inventory
- [x] Incremental Flyway migrations (`V2__create_authors.sql`, `V3__create_categories.sql`, `V4__create_books.sql`, `V5__create_book_copies.sql`) with UUID PKs, FKs (`ON DELETE RESTRICT`), uniqueness constraints, and indexes — *Verified via PostgreSQL 16 Testcontainers & Hibernate `ddl-auto: validate`*
- [x] Author CRUD (`/api/authors/**`) + search, pagination, sorting, duplicate protection, reference-delete restriction, MapStruct DTOs — *Verified*
- [x] Category CRUD (`/api/categories/**`) + case-insensitive uniqueness, search, pagination, reference-delete restriction, MapStruct DTOs — *Verified*
- [x] Book CRUD (`/api/books/**`) + JPA Specification search/filtering (`query`, `title`, `isbn`, `authorId`, `categoryId`, `publicationYear`, `availableOnly`, `includeArchived`), pagination, sorting, batch N+1-free derived availability counts (`totalCopies`, `availableCopies`, `reservedCopies`, `loanedCopies`, `maintenanceCopies`, `lostCopies`), and soft-archive strategy — *Verified*
- [x] Physical BookCopy inventory management (`/api/books/{bookId}/copies`, `/api/copies/{id}`, `/api/copies/{id}/status`) with strict safe status transitions (`AVAILABLE`, `MAINTENANCE`, `LOST`; blocks manual `RESERVED`/`LOANED`) and deletion protection — *Verified*
- [x] USER/ADMIN RBAC, OpenAPI `/v3/api-docs`, and PostgreSQL/Redis Testcontainers integration tests — *Verified (`CatalogAndInventoryIntegrationTest`: 4/4, total 11/11 passed; Docker image built)*

## Phase 7 - Reservation Queue
- [x] Incremental Flyway migration (`V6__create_reservations.sql`) with check constraints, FIFO ordering index `(book_id, status, created_at ASC, id ASC)`, expiration index, and PostgreSQL partial unique indexes (`uk_reservations_active_user_book`, `uk_reservations_active_assigned_copy`) — *Verified via PostgreSQL 16 Testcontainers*
- [x] FIFO `Reservation` domain, dynamic queue position calculation (`countEarlierWaitingReservations`), immediate copy allocation vs `WAITING`, duplicate prevention (`409`), and global max-3 active reservation limit (`422`) — *Verified*
- [x] Deterministic concurrency locking (`pg_advisory_xact_lock(userId)` -> `Book` `PESSIMISTIC_WRITE`) preventing race conditions, double copy allocations, and deadlocks — *Verified under 12-thread and 5-thread concurrent PostgreSQL races*
- [x] User & Admin cancellation (`DELETE /api/reservations/{id}`, `PATCH /api/admin/reservations/{id}/cancel`) and new/restored physical copies automatically advancing the FIFO queue — *Verified*
- [x] Cluster-safe 48-hour expiration (`ReservationExpirationScheduler`, `ReservationExpirationService`, `ReservationBookExpirationProcessor`) coordinated via PostgreSQL `FOR UPDATE SKIP LOCKED` in per-book `REQUIRES_NEW` transactions — *Verified concurrently across two independent Spring Boot instances*
- [x] Reservation REST API (`POST /api/reservations`, `GET /api/reservations/my`, `GET /api/reservations/{id}`, `DELETE /api/reservations/{id}`, `GET /api/books/{bookId}/queue`, `GET /api/admin/reservations`, `GET /api/admin/reservations/queue/{bookId}`, `PATCH /api/admin/reservations/{id}/cancel`) & RBAC — *Verified (20/20 Library Service tests passing; Docker image built)*

## Phase 8 - Loan Management
- [x] Incremental Flyway migration (`V7__create_loans.sql`) with check constraints, user/overdue indexes, and PostgreSQL partial unique indexes (`uk_loans_active_copy`, `uk_loans_reservation_id`) — *Verified via PostgreSQL 16 Testcontainers*
- [x] Admin book issuance (`POST /api/admin/loans/issue`) supporting both `READY_FOR_PICKUP` reservation fulfillment (`FULFILLED` + `ACTIVE` loan + `LOANED` copy) and direct walk-in issuance when copy is `AVAILABLE` and queue is empty — *Verified*
- [x] Admin book return (`POST` & `PATCH /api/admin/loans/{id}/return`) updating loan to `RETURNED`, releasing copy to `AVAILABLE`, and transactionally advancing the FIFO reservation queue — *Verified*
- [x] Loan renewal (`POST /api/loans/{id}/renew`) enforcing configurable renewal limits (`LIBRARY_MAX_RENEWALS=2`, `+7` days), blocking returned/overdue loans, and rejecting renewals when users wait in the queue — *Verified*
- [x] Cluster-safe overdue loan scheduler (`LoanOverdueProcessor`, `LoanOverdueService`, `LoanOverdueScheduler`) coordinated via PostgreSQL `FOR UPDATE SKIP LOCKED` in `REQUIRES_NEW` batches — *Verified concurrently across two independent Spring Boot instances*
- [x] User & Admin loan history APIs (`/api/loans/my`, `/api/loans/{id}`, `/api/admin/loans`, `/api/admin/loans/overdue`, `/api/admin/loans/{id}`) and real-time library statistics (`/api/admin/loans/statistics`, `/api/admin/statistics`) — *Verified*
- [x] Loan lifecycle, renewal, PostgreSQL concurrency (10-thread issuance race, 6-thread return race), atomic rollback, and dual-instance overdue tests — *Verified (28/28 Library Service tests passing; Docker image built)*

## Phase 9 - Redis Caching & Performance Optimization
- [x] Non-deprecated, allow-listed JSON serialization (`GenericJackson2JsonRedisSerializer` + `BasicPolymorphicTypeValidator` allowing `com.bookflow.library.*`, `java.util.*`, `java.time.*`, `JavaTimeModule`, record-aware `DefaultTypeResolverBuilder`, `PageResponse` `ArrayList` normalization) — *Verified with zero javac deprecation warnings and live Redis 7 JSON checks*
- [x] Configurable per-cache TTLs via `application.yaml`, `.env.example`, and `docker-compose.yml`: `books` (300s), `bookCatalog` (120s), `bookAvailability` (45s), `authors`/`authorList` (900s), `categories`/`categoryList` (1800s), plus `LIBRARY_CACHE_ENABLED=false` (`NoOpCacheManager`) switch — *Verified via live Redis `TTL` checks and 2s expiration test*
- [x] `@Cacheable` on `BookService.getById`, `BookService.search` (non-archived catalog), `BookAvailabilityService.computeForBook`, `AuthorService.getById`/`list`, and `CategoryService.getById`/`list` with deterministic `CacheKeyBuilder` keys — *Verified (0 SQL statements on cache hit via Hibernate Statistics)*
- [x] Transaction-aware after-commit invalidation (`ResilientTransactionAwareCacheManager` + `CatalogCacheInvalidator`) wired across all Book, Author, Category, BookCopy, Reservation, and Loan mutations, preserving cached entries on rollback and swallowing post-commit Redis outage failures — *Verified*
- [x] Malformed cache entry self-healing & Redis outage graceful degradation (`ResilientCacheErrorHandler`) — *Verified against corrupt JSON and unreachable Redis port*
- [x] Query & index optimization: single-join `BookSpecifications`, `@EntityGraph(author, category)` + batch `GROUP BY` availability (bounded `<= 3` SQL statements for 10 books + 20 copies, zero N+1), and Flyway `V8__add_catalog_performance_indexes.sql` — *Verified*
- [x] Multi-instance shared Redis cache visibility & cross-instance invalidation verified across two independent Spring Boot `LibraryServiceApplication` contexts (`library-service-1` & `library-service-2`) sharing PostgreSQL 16 + Redis 7 Testcontainers — *Verified (`RedisCachingAndPerformanceIntegrationTest`: 9/9, total Library Service suite: 37/37 passed; `bookflow-library-service:phase9` Docker image built)*

## Phase 10 - Dockerized Backend & Full-System Verification
- [x] Multi-stage non-root Java 21 Dockerfiles (`auth-service`, `api-gateway`, `library-service`) with BuildKit Maven caching, JVM memory sizing, and container `HEALTHCHECK`s, plus HikariCP (`initialization-fail-timeout: 30000`) and Flyway (`connect-retries: 10`) startup retry tuning — *Verified*
- [x] Full 6-container backend stack running and healthy on `bookflow-network` (`bookflow-postgres`, `bookflow-redis`, `bookflow-auth-service`, `bookflow-library-service-1`, `bookflow-library-service-2`, `bookflow-api-gateway`) with health-gated startup ordering and only Gateway port `8080` published — *Verified*
- [x] Docker DNS resolution (`auth-service`, `library-service-1`, `library-service-2`), internal DB/Redis connectivity, Flyway migration consistency (`auth_db` V1–V3, `library_db` V1–V8), and RSA key isolation (`private.pem` mounted only in `auth-service`) — *Verified*
- [x] Live end-to-end authentication flow through Gateway (register `201`, login `200` + `HttpOnly` refresh cookie + `XSRF-TOKEN`, `/api/users/me` ignoring spoofed `X-User-Id`, missing/invalid/expired RS256 JWT -> `401`, refresh rotation, reuse detection -> `401`, disabled user -> `403`, logout -> `204` + cookie clear) — *Verified*
- [x] Live two-instance Spring Cloud LoadBalancer round-robin verification through Gateway (`X-Service-Instance`: **10/20 `library-service-1`, 10/20 `library-service-2`**; post-restart **3/6 + 3/6**) — *Verified*
- [x] Live shared Redis caching & cross-instance invalidation across `library-service-1` and `library-service-2` (`bookflow:library:books::*` TTL `300s`, `bookAvailability::*` TTL `45s`, `keyspace_hits` increment across instances, immediate post-commit eviction on `PATCH`) — *Verified*
- [x] Live dual-instance cluster scheduler verification (`FOR UPDATE SKIP LOCKED` expired reservation sweep + FIFO copy promotion + overdue loan transition), CORS/security headers/independent internal JWT enforcement, container log secret-leak scan, `library-service-2` restart recovery, and graceful PostgreSQL fallback during temporary Redis pause — *Verified*
- [x] All backend Maven test suites passing with JDK 21 (**55/55 tests**: `auth-service` 13/13, `api-gateway` 5/5, `library-service` 37/37) — *Verified*

## Phase 11 - React Frontend (Simple MVP)
- [x] React 19 + TypeScript + Vite 8 + React Router 7 + Axios + Lucide React + clean responsive CSS design system (light background, white cards, dark blue primary `#1e3a8a`) — *Verified*
- [x] Single Axios API client (`src/api/client.ts`) + modular API clients (`authApi`, `bookApi`, `authorApi`, `categoryApi`, `reservationApi`, `loanApi`, `userApi`) aligned with actual backend DTOs — *Verified*
- [x] In-memory access JWT + `HttpOnly` refresh-cookie session persistence (`XSRF-TOKEN` double-submit header) + single-flight `401` refresh interceptor + `AuthContext` + `ProtectedRoute` with friendly `403` handling — *Verified*
- [x] Complete USER interface: Home/Catalog (search, category filter, available-only filter, pagination, cover placeholders), Book Details & queue status + Reserve action, My Reservations (status filter, queue position, confirmable cancel), My Loans (status filter, renew action), Profile (edit profile, change password, logout) — *Verified*
- [x] Complete ADMIN interface: Admin Dashboard (real-time Library + Auth statistics), Books CRUD/Archive, Authors CRUD, Categories CRUD, Physical Copies inventory & status management, Reservations review/cancel/issue-shortcut, Loans issuance/return/overdue tracking, Users search/details/status/role management — *Verified*
- [x] Frontend automated tests (`npm test`: 9/9 Vitest + RTL tests passed), ESLint (`npm run lint`: 0 errors), and production build (`npm run build`: clean TypeScript + Vite bundle) — *Verified*

## Phase 12 - Full Integration
- [x] Multi-stage `frontend/Dockerfile` (`node:22-alpine` -> `nginx:1.27-alpine`), `frontend/nginx.conf` (SPA fallback + `/api/` gateway proxy), `frontend/.dockerignore`, and `frontend/.env.example` integrated into `docker-compose.yml` — *Verified*
- [x] Complete 7-container Docker Compose stack running and `healthy` (`postgres`, `redis`, `auth-service`, `library-service-1`, `library-service-2`, `api-gateway`, `frontend` on port `3000`) — *Verified*
- [x] End-to-end live verification from `http://localhost:3000` (static assets, all 8 SPA routes, `/api/gateway/health` proxy) and `Origin: http://localhost:3000` -> `http://localhost:8080` (catalog, register, login, refresh-cookie + `X-XSRF-TOKEN` persistence, reserve/cancel, USER `403` on admin, admin dashboard stats, logout) — *Verified*

## Phase 13 - Final Launch, End-to-End QA & Verification
- [x] Full backend & frontend builds and automated test suites verified (**64/64 tests**: `auth-service` 13/13, `api-gateway` 5/5, `library-service` 37/37, `frontend` 9/9 + ESLint 0 errors + Vite production build) — *Verified*
- [x] Real headless Chrome E2E verification (`http://localhost:3000` -> `http://localhost:8080`) passing 100% across public catalog, search, invalid login, USER registration/refresh-cookie persistence/reservation/cancellation/loans/profile/`403` admin denial/logout, and ADMIN dashboard/book create-edit-archive/all 8 admin sections (48 browser API calls hitting both `library-service-1` & `library-service-2`, 0 JS runtime errors, 0 HTTP 5xx, 0 unexpected console errors) — *Verified*
- [x] Fixed real UI race discovered during Chrome E2E in `AdminBooksPage.tsx` (defaulting `authorId`/`categoryId` once async options resolve) and verified visual rendering via screenshots (`catalog.png`, `admin-dashboard.png`) — *Verified*
- [x] Container log audit (zero real errors, zero leaked secrets), `docker compose config --quiet`, `docker compose ps`, `docker compose logs --tail=100`, and full normal restart persistence check (all 7 containers healthy, PostgreSQL data preserved, 5/5 post-restart round-robin load balancing) — *Verified*

## Cloud Deployment Readiness (Neon PostgreSQL + Render Blueprint + Vercel + Unified Swagger UI)
- [x] Provisioned Neon PostgreSQL 16 project `bookflow` (`shiny-surf-02436131`, org `org-frosty-credit-89562652`, Frankfurt `aws-eu-central-1`) with isolated `auth_db` and `library_db`, verified Flyway `V1`–`V3` & `V1`–`V8`, Hibernate `ddl-auto: validate`, seeded users (`admin@bookflow.local`, `reader@bookflow.local`), and migrated catalog (`Clean Code` + 2 copies, `Designing Data-Intensive Applications` + 1 copy) — *Verified live against Neon*
- [x] Added Base64/inline PEM RSA key loading (`JWT_PRIVATE_KEY_PEM` only for `auth-service`, `JWT_PUBLIC_KEY_PEM` for Gateway & Library Service) while preserving `file:` local mounts — *Verified*
- [x] Configured Unified Swagger UI on API Gateway (`/swagger-ui.html`, `/v3/api-docs/auth` 13 paths + `/v3/api-docs/library` 26 paths, Bearer JWT Authorize, relative `/` server URL) — *Verified live*
- [x] Configured cross-site Vercel (`https://*.vercel.app`) CORS patterns, `X-XSRF-TOKEN` response header rotation on `/login` & `/refresh`, `GET /api/auth/csrf`, `frontend/vercel.json`, and `frontend/.env.production` pointing to `https://bookflow-nika-gateway.onrender.com` — *Verified live*
- [x] Authored 100% free-tier `render.yaml` Blueprint (`bookflow-nika-auth`, `bookflow-nika-library-1`, `bookflow-nika-library-2`, `bookflow-nika-gateway`) with `sync: false` secret safety, Neon-friendly `HIKARI_*` pool sizing, optional Redis (`LIBRARY_CACHE_ENABLED=false` on Render Free to avoid the 1-free-Key-Value limit), and 512 MB-safe JVM flags — *Verified*

# Architecture Decisions Record (ADR)

## ADR-01: Spring Boot 3.4.5 + Spring Cloud 2024.0.1 on Java 21 LTS
- **Context**: The specification requires Java 21 LTS, Spring Boot 3.x, Spring Cloud Gateway, Spring Cloud LoadBalancer, MapStruct, Lombok, Flyway, and Testcontainers with mutually compatible stable releases. (Initial scaffold files had Spring Boot 4.0.11 placeholders and JPA/Flyway erroneously added to `api-gateway`).
- **Decision**: Standardize all three backend services on **Spring Boot `3.4.5`** and **Spring Cloud `2024.0.1`**, removing all database dependencies from `api-gateway` and organizing packages under `com.bookflow.auth`, `com.bookflow.library`, and `com.bookflow.gateway`.
- **Rationale**: Spring Cloud `2024.0.x` is officially verified for Spring Boot `3.4.x`, providing rock-solid compatibility with Java 21, Spring Security 6.4, Hibernate 6.6, Flyway 10, Springdoc OpenAPI 2.8, and Testcontainers 1.20.

## ADR-02: Database-per-Service via Logically Isolated PostgreSQL Databases
- **Context**: Auth Service and Library Service must enforce strict data ownership without cross-service SQL joins or foreign keys, while avoiding unnecessary infrastructure bloat.
- **Decision**: Run one PostgreSQL 16 container initialized with two isolated databases (`auth_db` and `library_db`) and two least-privilege users (`auth_user` and `library_user`). Cross-service references use `UUID` (`user_id`).
- **Rationale**: Enforces microservice encapsulation at the database permission boundary while keeping local and Docker Compose resource consumption lightweight.

## ADR-03: RS256 Asymmetric JWT Signing
- **Context**: API Gateway and two Library Service instances must validate every incoming JWT without sharing signing secrets or querying Auth Service on every HTTP request.
- **Decision**: Sign Access Tokens in Auth Service using an RSA-2048 private key (`RS256`) and distribute only the RSA public key to API Gateway and Library Service.
- **Rationale**: Compromising a downstream service or gateway never exposes token-minting capability, and signature validation is completely local and stateless.

## ADR-04: PostgreSQL Pessimistic Locking + Partial Unique Indexes for FIFO Queue Concurrency
- **Context**: Multiple users can simultaneously attempt to reserve the last available physical copy across two load-balanced `library-service` instances, or returns/expirations can race with new reservations.
- **Decision**:
  1. Acquire a transaction-scoped user advisory lock (`pg_advisory_xact_lock`) when creating a reservation to enforce the global 3-active-reservation limit atomically across different books.
  2. Acquire a `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`) lock on the target `Book` row before reading/mutating copies or reservations for that book.
  3. Enforce partial unique indexes in PostgreSQL (`uk_reservations_active_user_book`, `uk_reservations_active_assigned_copy`, `uk_loans_active_copy`, `uk_loans_reservation_id`).
  4. Coordinate scheduled pickup expiration and overdue detection across instances with `FOR UPDATE SKIP LOCKED`.
- **Rationale**: `@Transactional` at default `READ_COMMITTED` isolation does not prevent lost updates or phantom double-assignments. Synchronizing on the `Book` row in PostgreSQL provides deterministic serialization per book without global table contention or fragile distributed Redis locks.

## ADR-05: Redis Restricted to Stable Read Caching with After-Commit Eviction
- **Context**: Inventory counts and queue positions change dynamically and require ACID consistency, whereas book metadata, authors, and categories are read-heavy.
- **Decision**: Cache only `books` (15m TTL), `bookCatalog` pages (10m TTL), `authors` (30m TTL), and `categories` (30m TTL) in shared Redis using JSON serialization. Never cache `reservations`, `book_copies` mutations as authoritative state, or `loans`. Evict caches after transaction commit when catalog entities or copy availability states change.
- **Rationale**: Prevents stale cache poisoning from uncommitted or rolled-back transactions while accelerating read-heavy catalog browsing across both Library Service instances.

## ADR-06: Retaining Historical Reservations, Loans, and Soft-Archiving Books
- **Context**: Deleting cancelled/expired reservations, returned loans, or books that were previously borrowed would corrupt borrowing audit trails.
- **Decision**: Retain `FULFILLED`, `CANCELLED`, and `EXPIRED` reservations and `RETURNED` loans permanently. For `DELETE /api/books/{id}`, reject deletion if active reservations or loans exist (`409 Conflict`), soft-archive (`archived = true`) if historical reservations/loans exist, and physically delete only if the book has zero historical references.
- **Rationale**: Preserves complete operational auditability and referential integrity.

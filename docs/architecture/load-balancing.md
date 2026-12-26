# Load Balancing Architecture

## 1. Overview

BookFlow runs **Library Service** as two stateless application instances (`library-service-1` and `library-service-2`) behind the **API Gateway** using **Spring Cloud LoadBalancer** and **`SimpleDiscoveryClient`**.

In accordance with the architectural constraints, **no external service discovery server** (such as Netflix Eureka or HashiCorp Consul) is introduced.

## 2. Static Service Discovery Configuration

In `api-gateway`, `spring-cloud-starter-loadbalancer` resolves logical `lb://` URIs against explicitly configured `SimpleDiscoveryClient` instances:

```yaml
spring:
  cloud:
    gateway:
      routes:
        - id: auth-service-route
          uri: lb://AUTH-SERVICE
          predicates:
            - Path=/api/auth/**, /api/users/**
        - id: library-service-route
          uri: lb://LIBRARY-SERVICE
          predicates:
            - Path=/api/books/**, /api/authors/**, /api/categories/**, /api/copies/**, /api/reservations/**, /api/loans/**, /api/admin/**
    discovery:
      client:
        simple:
          instances:
            AUTH-SERVICE:
              - uri: ${AUTH_SERVICE_URI:http://auth-service:8081}
            LIBRARY-SERVICE:
              - uri: ${LIBRARY_SERVICE_1_URI:http://library-service-1:8082}
              - uri: ${LIBRARY_SERVICE_2_URI:http://library-service-2:8082}
```

Spring Cloud LoadBalancer applies **Round-Robin** selection across the configured `LIBRARY-SERVICE` instances.

## 3. Multi-Instance Consistency Guarantees

Running two concurrent instances of `library-service` requires eliminating every form of in-memory state divergence:

1. **Stateless Security**: Both instances verify RS256 JWT tokens using the mounted RSA public key; no HTTP sessions exist.
2. **Shared Authoritative PostgreSQL (`library_db`)**:
   - Queue mutations synchronize on the `books` row via `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`), ensuring concurrent requests routed to `library-service-1` and `library-service-2` serialize cleanly at the database level.
   - Partial unique indexes (`uk_reservations_active_user_book`, `uk_reservations_active_assigned_copy`, `uk_loans_active_copy`) guarantee data integrity across instances.
3. **Cluster-Safe Background Schedulers**:
   - Both instances run `@Scheduled` tasks for **reservation pickup expiration** and **overdue loan detection**.
   - Instead of assuming single-node execution, both tasks coordinate via PostgreSQL `FOR UPDATE SKIP LOCKED` inside short, idempotent per-book/per-batch transactions so instances never conflict or double-process records.
4. **Shared Redis Cache**:
   - Both instances connect to the same Redis container (`redis:6379`).
   - When `library-service-1` mutates a book, author, or category, cache eviction runs **after database transaction commit** against the shared Redis cache so `library-service-2` immediately observes fresh state.

## 4. Development Verification Mechanism

Each Library Service instance receives an environment variable `APP_INSTANCE_ID` (`library-service-1` / `library-service-2`):
- Logged in structured request logs on each instance.
- When `APP_DIAGNOSTICS_INSTANCE_HEADER_ENABLED=true` (enabled in development/Compose verification, disabled in hardened production), responses include `X-Service-Instance: library-service-1` or `library-service-2` so round-robin load distribution through the API Gateway can be deterministically verified via automated tests and `curl`.

# Microservice Communication & Sequence Diagrams

## 1. Communication Principles

1. **Client-to-Backend**: All browser requests target the **API Gateway** (`/api/**`). React never calls `auth-service` or `library-service` directly.
2. **Gateway-to-Microservice**: Synchronous HTTP forwarding over `bookflow-network` using `lb://AUTH-SERVICE` and `lb://LIBRARY-SERVICE`.
3. **Identity Propagation**: Stateless RS256 JWT `Authorization: Bearer <token>` header. Both the API Gateway and downstream microservices independently verify the JWT signature using the RSA public key. Downstream services extract `userId` (`sub`), `email`, and `roles` directly from their verified `SecurityContext` — never from untrusted client headers or request body `userId` fields.
4. **Cross-Service Account Status Check**:
   - During ordinary requests, active user identity comes from short-lived (15-minute) RS256 Access Tokens.
   - When `ReservationQueueService` assigns an available physical copy to a `WAITING` reservation asynchronously (e.g., upon book return or pickup expiration), Library Service performs a lightweight synchronous REST check (`GET /api/internal/users/{id}/status`) against Auth Service with a short timeout (1.5s).
   - **Fail-safe policy**: If Auth Service explicitly responds `enabled = false` (known blocked account), the blocked user's waiting reservation is cancelled and the copy is assigned to the next eligible waiting user in FIFO order. If Auth Service is temporarily unreachable (e.g., isolated unit test or transient network blip), Library Service logs a warning and proceeds with assignment so library return operations remain resilient without hard runtime coupling on every query.

## 2. Authentication & Token Refresh Sequence

```mermaid
sequenceDiagram
    actor User
    participant SPA as React Frontend
    participant GW as API Gateway
    participant Auth as Auth Service
    participant DB as PostgreSQL (auth_db)

    User->>SPA: Submit email + password
    SPA->>GW: POST /api/auth/login
    GW->>Auth: Forward POST /api/auth/login
    Auth->>DB: Load User + Roles, verify BCrypt hash & enabled=true
    Auth->>Auth: Sign RS256 Access Token (15m) with Private Key
    Auth->>Auth: Generate opaque Refresh Token + SHA-256 hash
    Auth->>DB: Insert RefreshToken (token_hash, family_id, expires_at)
    Auth-->>GW: 200 OK (Access Token JSON + Set-Cookie HttpOnly refresh + XSRF-TOKEN)
    GW-->>SPA: 200 OK
    Note over SPA: Store Access Token in memory only

    SPA->>GW: Protected API call with Expired Access Token
    GW-->>SPA: 401 Unauthorized
    SPA->>GW: POST /api/auth/refresh (Cookie + X-XSRF-TOKEN header)
    GW->>Auth: Forward POST /api/auth/refresh
    Auth->>DB: SELECT RefreshToken FOR UPDATE by token_hash
    Auth->>DB: Mark old token revoked=true, insert rotated token in family
    Auth-->>GW: 200 OK (New Access Token + Rotated HttpOnly Cookie)
    GW-->>SPA: 200 OK
    SPA->>GW: Retry original API call with new Access Token
```

## 3. Book Reservation Sequence (Immediate vs FIFO Waiting Queue)

```mermaid
sequenceDiagram
    actor User
    participant SPA as React Frontend
    participant GW as API Gateway
    participant Lib as Library Service
    participant DB as PostgreSQL (library_db)

    User->>SPA: Click "Reserve Book"
    SPA->>GW: POST /api/reservations { bookId } + Bearer JWT
    GW->>GW: Validate RS256 JWT (Public Key)
    GW->>Lib: Forward POST /api/reservations (Load-Balanced)
    Lib->>Lib: Validate RS256 JWT & extract userId from principal
    Lib->>DB: BEGIN TRANSACTION
    Lib->>DB: Acquire pg_advisory_xact_lock(userId)
    Lib->>DB: Verify active reservations < 3 & no active reservation for bookId
    Lib->>DB: SELECT Book WHERE id = :bookId FOR UPDATE (PESSIMISTIC_WRITE)
    Lib->>DB: Count WAITING reservations & find oldest AVAILABLE BookCopy
    alt Available copy exists AND no earlier WAITING reservations
        Lib->>DB: Update BookCopy status -> RESERVED
        Lib->>DB: Insert Reservation (READY_FOR_PICKUP, assignedCopyId, expiresAt=+48h)
    else No copy available OR earlier users waiting
        Lib->>DB: Insert Reservation (WAITING)
        Lib->>DB: Compute dynamic FIFO queuePosition
    end
    Lib->>DB: COMMIT TRANSACTION
    Lib-->>GW: 201 Created (ReservationResponse)
    GW-->>SPA: 201 Created
```

## 4. Book Return & Automatic FIFO Queue Reassignment Sequence

```mermaid
sequenceDiagram
    actor Admin
    participant SPA as React Admin UI
    participant GW as API Gateway
    participant Lib as Library Service
    participant Auth as Auth Service
    participant DB as PostgreSQL (library_db)

    Admin->>SPA: Click "Register Return" on Loan
    SPA->>GW: PATCH /api/admin/loans/{loanId}/return + Admin Bearer JWT
    GW->>Lib: Forward PATCH /api/admin/loans/{loanId}/return
    Lib->>Lib: Verify ROLE_ADMIN
    Lib->>DB: BEGIN TRANSACTION
    Lib->>DB: Load Loan & Book, lock Book row FOR UPDATE
    Lib->>DB: Update Loan (status=RETURNED, returnedAt=now)
    Lib->>DB: Update BookCopy (status=AVAILABLE)
    Lib->>DB: Query WAITING reservations ORDER BY created_at ASC, id ASC
    alt Eligible WAITING reservation exists
        Lib->>Auth: GET /api/internal/users/{userId}/status (timeout 1.5s)
        Auth-->>Lib: { enabled: true }
        Lib->>DB: Assign BookCopy (status=RESERVED)
        Lib->>DB: Update Reservation (status=READY_FOR_PICKUP, assignedAt=now, expiresAt=+48h)
    else Queue is empty
        Note over Lib,DB: BookCopy remains AVAILABLE for catalog
    end
    Lib->>DB: COMMIT TRANSACTION
    Lib-->>GW: 200 OK (LoanResponse)
    GW-->>SPA: 200 OK
```

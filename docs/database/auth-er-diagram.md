# Auth Service Database Schema (`auth_db`)

## 1. Entity-Relationship Diagram

`auth_db` is owned exclusively by `auth-service` (accessed via least-privilege database user `auth_user`). No foreign keys exist between `auth_db` and `library_db`.

```mermaid
erDiagram
    USERS ||--o{ USER_ROLES : "has"
    ROLES ||--o{ USER_ROLES : "assigned_to"
    USERS ||--o{ REFRESH_TOKENS : "owns"

    USERS {
        uuid id PK
        varchar first_name
        varchar last_name
        varchar email UK
        varchar password_hash
        varchar phone_number
        boolean enabled
        timestamp created_at
        timestamp updated_at
    }

    ROLES {
        bigint id PK
        varchar name UK
    }

    USER_ROLES {
        uuid user_id PK, FK
        bigint role_id PK, FK
    }

    REFRESH_TOKENS {
        uuid id PK
        uuid user_id FK
        uuid family_id
        varchar token_hash UK
        timestamp expires_at
        boolean revoked
        uuid replaced_by_token_id
        timestamp created_at
    }
```

## 2. Constraints & Indexes

| Table | Constraint / Index | Purpose |
|-------|-------------------|---------|
| `users` | `uk_users_email UNIQUE (email)` | Enforces case-normalized unique email addresses |
| `roles` | `uk_roles_name UNIQUE (name)` | Restricts seeded roles (`USER`, `ADMIN`) |
| `user_roles` | `pk_user_roles PRIMARY KEY (user_id, role_id)` | Prevents duplicate role assignments per user |
| `refresh_tokens` | `uk_refresh_tokens_hash UNIQUE (token_hash)` | Fast `O(1)` lookup by SHA-256 hash; raw token is never persisted |
| `refresh_tokens` | `idx_refresh_tokens_user_id (user_id)` | Fast revocation of all tokens when user logs out or is blocked |
| `refresh_tokens` | `idx_refresh_tokens_family_id (family_id)` | Fast token-family revocation upon refresh token reuse detection |

## 3. Flyway Migrations (`backend/auth-service/src/main/resources/db/migration`)

- `V1__create_users.sql` — creates `users` table and indexes.
- `V2__create_roles.sql` — creates `roles` and `user_roles` join table, seeds `USER` and `ADMIN`.
- `V3__create_refresh_tokens.sql` — creates `refresh_tokens` table with token hash uniqueness and family tracking.

# Library Service Database Schema (`library_db`)

## 1. Entity-Relationship Diagram

`library_db` is owned exclusively by `library-service` (accessed via `library_user`). User identity is referenced by `UUID` (`user_id`) without cross-database foreign keys.

```mermaid
erDiagram
    AUTHORS ||--o{ BOOKS : "writes"
    CATEGORIES ||--o{ BOOKS : "classifies"
    BOOKS ||--o{ BOOK_COPIES : "has_physical_copies"
    BOOKS ||--o{ RESERVATIONS : "has_queue"
    BOOK_COPIES ||--o{ RESERVATIONS : "assigned_to"
    BOOK_COPIES ||--o{ LOANS : "borrowed_in"
    RESERVATIONS |o--o| LOANS : "fulfilled_by"

    AUTHORS {
        uuid id PK
        varchar first_name
        varchar last_name
        text biography
        date birth_date
        timestamp created_at
        timestamp updated_at
    }

    CATEGORIES {
        uuid id PK
        varchar name UK
        text description
        timestamp created_at
        timestamp updated_at
    }

    BOOKS {
        uuid id PK
        varchar isbn UK
        varchar title
        text description
        varchar publisher
        integer publication_year
        uuid author_id FK
        uuid category_id FK
        boolean archived
        timestamp created_at
        timestamp updated_at
    }

    BOOK_COPIES {
        uuid id PK
        varchar inventory_code UK
        uuid book_id FK
        varchar status
        timestamp created_at
        timestamp updated_at
    }

    RESERVATIONS {
        uuid id PK
        uuid user_id
        uuid book_id FK
        uuid assigned_copy_id FK
        integer queue_number
        varchar status
        timestamp created_at
        timestamp assigned_at
        timestamp expires_at
        timestamp fulfilled_at
        timestamp cancelled_at
        timestamp updated_at
    }

    LOANS {
        uuid id PK
        uuid user_id
        uuid book_copy_id FK
        uuid reservation_id FK
        timestamp issued_at
        timestamp due_date
        timestamp returned_at
        varchar status
        timestamp created_at
        timestamp updated_at
    }
```

## 2. Business Invariants Enforced by PostgreSQL Constraints & Partial Indexes

PostgreSQL serves as the final authority for concurrency and consistency across both Library Service instances:

1. **One Active Reservation per User & Book** (Partial Unique Index):
   ```sql
   CREATE UNIQUE INDEX uk_reservations_active_user_book
       ON reservations (user_id, book_id)
       WHERE status IN ('WAITING', 'READY_FOR_PICKUP');
   ```
2. **One Active Pickup Assignment per Physical Copy** (Partial Unique Index):
   ```sql
   CREATE UNIQUE INDEX uk_reservations_active_assigned_copy
       ON reservations (assigned_copy_id)
       WHERE status = 'READY_FOR_PICKUP' AND assigned_copy_id IS NOT NULL;
   ```
3. **Reservation State Check Constraints**:
   - `WAITING` reservations must have `assigned_copy_id IS NULL`.
   - `READY_FOR_PICKUP` reservations must have `assigned_copy_id IS NOT NULL AND expires_at IS NOT NULL`.
4. **One Active Loan per Physical Copy** (Partial Unique Index):
   ```sql
   CREATE UNIQUE INDEX uk_loans_active_copy
       ON loans (book_copy_id)
       WHERE status IN ('ACTIVE', 'OVERDUE');
   ```
5. **No Double Issuance of a Reservation**:
   ```sql
   CREATE UNIQUE INDEX uk_loans_reservation_id
       ON loans (reservation_id)
       WHERE reservation_id IS NOT NULL;
   ```
6. **Loan Return Consistency Check**:
   - `status = 'RETURNED'` requires `returned_at IS NOT NULL`.
   - `status IN ('ACTIVE', 'OVERDUE')` requires `returned_at IS NULL`.

## 3. Performance Indexes

- `books`: `uk_books_isbn (isbn)`, `idx_books_author_id (author_id)`, `idx_books_category_id (category_id)`, `idx_books_title_lower (LOWER(title))`, `idx_books_publication_year (publication_year)`.
- `book_copies`: `uk_book_copies_inventory_code (inventory_code)`, `idx_book_copies_book_status (book_id, status)`.
- `reservations`: `idx_reservations_book_status_fifo (book_id, status, created_at ASC, id ASC)`, `idx_reservations_expires_at (status, expires_at)`, `idx_reservations_user_status (user_id, status)`.
- `loans`: `idx_loans_user_id (user_id, issued_at DESC)`, `idx_loans_status_due_date (status, due_date)`.

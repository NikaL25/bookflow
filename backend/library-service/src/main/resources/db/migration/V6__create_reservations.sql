CREATE TABLE reservations (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    book_id UUID NOT NULL,
    assigned_copy_id UUID,
    queue_number INTEGER,
    status VARCHAR(30) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    assigned_at TIMESTAMP,
    expires_at TIMESTAMP,
    fulfilled_at TIMESTAMP,
    cancelled_at TIMESTAMP,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT fk_reservations_book FOREIGN KEY (book_id) REFERENCES books (id) ON DELETE RESTRICT,
    CONSTRAINT fk_reservations_copy FOREIGN KEY (assigned_copy_id) REFERENCES book_copies (id) ON DELETE RESTRICT,
    CONSTRAINT chk_reservations_status CHECK (
        status IN ('WAITING', 'READY_FOR_PICKUP', 'FULFILLED', 'CANCELLED', 'EXPIRED')
    ),
    CONSTRAINT chk_reservations_waiting_no_copy CHECK (
        status <> 'WAITING' OR assigned_copy_id IS NULL
    ),
    CONSTRAINT chk_reservations_ready_copy_and_expiry CHECK (
        status <> 'READY_FOR_PICKUP' OR (assigned_copy_id IS NOT NULL AND assigned_at IS NOT NULL AND expires_at IS NOT NULL)
    ),
    CONSTRAINT chk_reservations_cancelled_timestamp CHECK (
        status <> 'CANCELLED' OR cancelled_at IS NOT NULL
    ),
    CONSTRAINT chk_reservations_fulfilled_fields CHECK (
        status <> 'FULFILLED' OR (fulfilled_at IS NOT NULL AND assigned_copy_id IS NOT NULL)
    )
);

-- Prevents a user from holding more than one active reservation for the same book
CREATE UNIQUE INDEX uk_reservations_active_user_book
    ON reservations (user_id, book_id)
    WHERE status IN ('WAITING', 'READY_FOR_PICKUP');

-- Prevents allocating one physical copy to multiple active READY_FOR_PICKUP reservations
CREATE UNIQUE INDEX uk_reservations_active_assigned_copy
    ON reservations (assigned_copy_id)
    WHERE status = 'READY_FOR_PICKUP' AND assigned_copy_id IS NOT NULL;

-- FIFO queue ordering index (oldest created_at first, UUID deterministic tie-breaker)
CREATE INDEX idx_reservations_book_status_fifo
    ON reservations (book_id, status, created_at ASC, id ASC);

-- Supports periodic expiration sweeps across multiple Library Service instances
CREATE INDEX idx_reservations_status_expires_at
    ON reservations (status, expires_at);

-- Supports per-user active count checks and reservation history queries
CREATE INDEX idx_reservations_user_status
    ON reservations (user_id, status);

CREATE INDEX idx_reservations_assigned_copy_id
    ON reservations (assigned_copy_id);

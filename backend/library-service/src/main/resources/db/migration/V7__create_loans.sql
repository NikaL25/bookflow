CREATE TABLE loans (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    book_copy_id UUID NOT NULL,
    reservation_id UUID,
    issued_at TIMESTAMP NOT NULL,
    due_date TIMESTAMP NOT NULL,
    returned_at TIMESTAMP,
    renewal_count INTEGER NOT NULL DEFAULT 0,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT fk_loans_book_copy FOREIGN KEY (book_copy_id) REFERENCES book_copies (id) ON DELETE RESTRICT,
    CONSTRAINT fk_loans_reservation FOREIGN KEY (reservation_id) REFERENCES reservations (id) ON DELETE RESTRICT,
    CONSTRAINT chk_loans_status CHECK (status IN ('ACTIVE', 'RETURNED', 'OVERDUE')),
    CONSTRAINT chk_loans_returned_consistency CHECK (
        (status = 'RETURNED' AND returned_at IS NOT NULL)
        OR (status IN ('ACTIVE', 'OVERDUE') AND returned_at IS NULL)
    ),
    CONSTRAINT chk_loans_due_after_issued CHECK (due_date > issued_at),
    CONSTRAINT chk_loans_renewal_count CHECK (renewal_count >= 0)
);

-- Prevents multiple concurrent active/overdue loans for the same physical copy
CREATE UNIQUE INDEX uk_loans_active_copy
    ON loans (book_copy_id)
    WHERE status IN ('ACTIVE', 'OVERDUE');

-- Prevents issuing two loans from the same reservation
CREATE UNIQUE INDEX uk_loans_reservation_id
    ON loans (reservation_id)
    WHERE reservation_id IS NOT NULL;

-- Supports user borrowing history and overdue detection sweeps
CREATE INDEX idx_loans_user_issued_at ON loans (user_id, issued_at DESC);
CREATE INDEX idx_loans_status_due_date ON loans (status, due_date);
CREATE INDEX idx_loans_book_copy_id ON loans (book_copy_id);

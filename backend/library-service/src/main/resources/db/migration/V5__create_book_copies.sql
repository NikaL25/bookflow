CREATE TABLE book_copies (
    id UUID PRIMARY KEY,
    inventory_code VARCHAR(64) NOT NULL,
    book_id UUID NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_book_copies_inventory_code UNIQUE (inventory_code),
    CONSTRAINT fk_book_copies_book FOREIGN KEY (book_id) REFERENCES books (id) ON DELETE RESTRICT,
    CONSTRAINT chk_book_copies_status CHECK (
        status IN ('AVAILABLE', 'RESERVED', 'LOANED', 'MAINTENANCE', 'LOST')
    )
);

CREATE INDEX idx_book_copies_book_status ON book_copies (book_id, status);

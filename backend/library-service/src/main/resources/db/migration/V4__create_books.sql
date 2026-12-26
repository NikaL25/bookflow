CREATE TABLE books (
    id UUID PRIMARY KEY,
    isbn VARCHAR(20) NOT NULL,
    title VARCHAR(255) NOT NULL,
    description TEXT,
    publisher VARCHAR(150),
    publication_year INTEGER,
    author_id UUID NOT NULL,
    category_id UUID NOT NULL,
    archived BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_books_isbn UNIQUE (isbn),
    CONSTRAINT fk_books_author FOREIGN KEY (author_id) REFERENCES authors (id) ON DELETE RESTRICT,
    CONSTRAINT fk_books_category FOREIGN KEY (category_id) REFERENCES categories (id) ON DELETE RESTRICT,
    CONSTRAINT chk_books_publication_year CHECK (
        publication_year IS NULL OR (publication_year >= 1450 AND publication_year <= 2100)
    )
);

CREATE INDEX idx_books_author_id ON books (author_id);
CREATE INDEX idx_books_category_id ON books (category_id);
CREATE INDEX idx_books_title_lower ON books (LOWER(title));
CREATE INDEX idx_books_publication_year ON books (publication_year);
CREATE INDEX idx_books_archived ON books (archived);

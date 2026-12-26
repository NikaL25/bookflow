CREATE TABLE authors (
    id UUID PRIMARY KEY,
    first_name VARCHAR(100) NOT NULL,
    last_name VARCHAR(100) NOT NULL,
    biography TEXT,
    birth_date DATE,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE INDEX idx_authors_name_lower ON authors (LOWER(last_name), LOWER(first_name));

CREATE UNIQUE INDEX uk_authors_name_birthdate
    ON authors (LOWER(first_name), LOWER(last_name), birth_date)
    WHERE birth_date IS NOT NULL;

CREATE UNIQUE INDEX uk_authors_name_no_birthdate
    ON authors (LOWER(first_name), LOWER(last_name))
    WHERE birth_date IS NULL;

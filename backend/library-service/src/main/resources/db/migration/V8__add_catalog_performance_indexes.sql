-- Targeted catalog lookup & pagination indexes verified against BookSpecifications and case-insensitive uniqueness checks
CREATE INDEX idx_books_isbn_lower ON books (LOWER(isbn));
CREATE INDEX idx_books_archived_created_at ON books (archived, created_at DESC);
CREATE INDEX idx_book_copies_inventory_code_lower ON book_copies (LOWER(inventory_code));

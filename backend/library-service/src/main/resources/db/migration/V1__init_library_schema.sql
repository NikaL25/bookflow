-- Baseline Flyway migration establishing schema history for BookFlow Library Service (library_db).
-- Domain tables (authors, categories, books, book_copies, reservations, loans) are added in Phases 6-8.
DO $$
BEGIN
    PERFORM 1;
END $$;

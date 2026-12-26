package com.bookflow.library.book.repository;

import com.bookflow.library.book.entity.Book;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface BookRepository extends JpaRepository<Book, UUID>, JpaSpecificationExecutor<Book> {

    @Override
    @EntityGraph(attributePaths = {"author", "category"})
    Page<Book> findAll(Specification<Book> spec, Pageable pageable);

    @EntityGraph(attributePaths = {"author", "category"})
    Optional<Book> findWithDetailsById(UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM Book b WHERE b.id = :bookId")
    Optional<Book> findByIdForUpdate(@Param("bookId") UUID bookId);

    @Query(value = "SELECT id FROM books WHERE id = :bookId FOR UPDATE SKIP LOCKED", nativeQuery = true)
    Optional<UUID> tryLockBookIdSkipLocked(@Param("bookId") UUID bookId);

    @Query(value = "SELECT 1 FROM (SELECT pg_advisory_xact_lock(:lockKey)) lock_acquired", nativeQuery = true)
    Integer acquireUserAdvisoryLock(@Param("lockKey") long lockKey);

    boolean existsByIsbnIgnoreCase(String isbn);

    boolean existsByIsbnIgnoreCaseAndIdNot(String isbn, UUID id);

    boolean existsByAuthorId(UUID authorId);

    boolean existsByCategoryId(UUID categoryId);

    long countByArchivedFalse();

    long countByArchivedTrue();
}

package com.bookflow.library.inventory.repository;

import com.bookflow.library.inventory.entity.BookCopy;
import com.bookflow.library.inventory.entity.BookCopyStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface BookCopyRepository extends JpaRepository<BookCopy, UUID> {

    interface BookCopyStatusCount {
        UUID getBookId();
        BookCopyStatus getStatus();
        long getCount();
    }

    boolean existsByInventoryCodeIgnoreCase(String inventoryCode);

    boolean existsByBookId(UUID bookId);

    boolean existsByBookIdAndStatusIn(UUID bookId, Collection<BookCopyStatus> statuses);

    long countByStatus(BookCopyStatus status);

    @EntityGraph(attributePaths = {"book"})
    List<BookCopy> findByBookIdOrderByCreatedAtAsc(UUID bookId);

    List<BookCopy> findByBookIdAndStatusOrderByCreatedAtAscIdAsc(UUID bookId, BookCopyStatus status);

    @EntityGraph(attributePaths = {"book"})
    Optional<BookCopy> findWithBookById(UUID id);

    @Query("SELECT c.book.id FROM BookCopy c WHERE c.id = :copyId")
    Optional<UUID> findBookIdById(@Param("copyId") UUID copyId);

    @Query("""
            SELECT c.book.id AS bookId, c.status AS status, COUNT(c) AS count
            FROM BookCopy c
            WHERE c.book.id IN :bookIds
            GROUP BY c.book.id, c.status
            """)
    List<BookCopyStatusCount> countByBookIdsGroupByStatus(@Param("bookIds") Collection<UUID> bookIds);
}

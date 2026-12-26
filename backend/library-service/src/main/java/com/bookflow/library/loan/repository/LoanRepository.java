package com.bookflow.library.loan.repository;

import com.bookflow.library.loan.entity.Loan;
import com.bookflow.library.loan.entity.LoanStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface LoanRepository extends JpaRepository<Loan, UUID>, JpaSpecificationExecutor<Loan> {

    @Override
    @EntityGraph(attributePaths = {"bookCopy", "bookCopy.book", "reservation"})
    Page<Loan> findAll(Specification<Loan> spec, Pageable pageable);

    @EntityGraph(attributePaths = {"bookCopy", "bookCopy.book", "reservation"})
    Optional<Loan> findWithDetailsById(UUID id);

    @Query("SELECT l.bookCopy.book.id FROM Loan l WHERE l.id = :loanId")
    Optional<UUID> findBookIdById(@Param("loanId") UUID loanId);

    @EntityGraph(attributePaths = {"bookCopy", "bookCopy.book", "reservation"})
    Page<Loan> findByUserId(UUID userId, Pageable pageable);

    @EntityGraph(attributePaths = {"bookCopy", "bookCopy.book", "reservation"})
    Page<Loan> findByUserIdAndStatus(UUID userId, LoanStatus status, Pageable pageable);

    @EntityGraph(attributePaths = {"bookCopy", "bookCopy.book", "reservation"})
    Page<Loan> findByStatus(LoanStatus status, Pageable pageable);

    boolean existsByBookCopyId(UUID bookCopyId);

    boolean existsByBookCopyIdAndStatusIn(UUID bookCopyId, Collection<LoanStatus> statuses);

    boolean existsByReservationId(UUID reservationId);

    @Query("""
            SELECT COUNT(l) > 0
            FROM Loan l
            WHERE l.bookCopy.book.id = :bookId
              AND l.status IN :statuses
            """)
    boolean existsByBookIdAndStatusIn(@Param("bookId") UUID bookId, @Param("statuses") Collection<LoanStatus> statuses);

    @Query("""
            SELECT COUNT(l) > 0
            FROM Loan l
            WHERE l.bookCopy.book.id = :bookId
            """)
    boolean existsByBookId(@Param("bookId") UUID bookId);

    long countByStatus(LoanStatus status);

    @Query(value = """
            SELECT id
            FROM loans
            WHERE status = 'ACTIVE' AND due_date < :now
            ORDER BY due_date ASC, id ASC
            FOR UPDATE SKIP LOCKED
            LIMIT :batchSize
            """, nativeQuery = true)
    List<UUID> findOverdueActiveLoanIdsForUpdateSkipLocked(
            @Param("now") LocalDateTime now,
            @Param("batchSize") int batchSize
    );
}

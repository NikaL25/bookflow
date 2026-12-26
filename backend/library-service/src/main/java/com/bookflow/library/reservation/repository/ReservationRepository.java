package com.bookflow.library.reservation.repository;

import com.bookflow.library.reservation.entity.Reservation;
import com.bookflow.library.reservation.entity.ReservationStatus;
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
public interface ReservationRepository extends JpaRepository<Reservation, UUID>, JpaSpecificationExecutor<Reservation> {

    @Override
    @EntityGraph(attributePaths = {"book", "assignedCopy"})
    Page<Reservation> findAll(Specification<Reservation> spec, Pageable pageable);

    @EntityGraph(attributePaths = {"book", "assignedCopy"})
    Optional<Reservation> findWithDetailsById(UUID id);

    @Query("SELECT r.book.id FROM Reservation r WHERE r.id = :reservationId")
    Optional<UUID> findBookIdById(@Param("reservationId") UUID reservationId);

    @EntityGraph(attributePaths = {"book", "assignedCopy"})
    Page<Reservation> findByUserId(UUID userId, Pageable pageable);

    @EntityGraph(attributePaths = {"book", "assignedCopy"})
    Page<Reservation> findByUserIdAndStatus(UUID userId, ReservationStatus status, Pageable pageable);

    long countByUserIdAndStatusIn(UUID userId, Collection<ReservationStatus> statuses);

    boolean existsByUserIdAndBookIdAndStatusIn(UUID userId, UUID bookId, Collection<ReservationStatus> statuses);

    Optional<Reservation> findByUserIdAndBookIdAndStatusIn(UUID userId, UUID bookId, Collection<ReservationStatus> statuses);

    long countByBookIdAndStatus(UUID bookId, ReservationStatus status);

    long countByStatus(ReservationStatus status);

    boolean existsByBookId(UUID bookId);

    boolean existsByBookIdAndStatusIn(UUID bookId, Collection<ReservationStatus> statuses);

    boolean existsByAssignedCopyId(UUID assignedCopyId);

    @EntityGraph(attributePaths = {"book", "assignedCopy"})
    List<Reservation> findByBookIdAndStatusOrderByCreatedAtAscIdAsc(UUID bookId, ReservationStatus status);

    @Query("""
            SELECT COUNT(r)
            FROM Reservation r
            WHERE r.book.id = :bookId
              AND r.status = com.bookflow.library.reservation.entity.ReservationStatus.WAITING
              AND (
                  r.createdAt < :createdAt
                  OR (r.createdAt = :createdAt AND r.id < :reservationId)
              )
            """)
    long countEarlierWaitingReservations(
            @Param("bookId") UUID bookId,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("reservationId") UUID reservationId
    );

    @Query("""
            SELECT DISTINCT r.book.id
            FROM Reservation r
            WHERE r.status = com.bookflow.library.reservation.entity.ReservationStatus.READY_FOR_PICKUP
              AND r.expiresAt <= :now
            """)
    List<UUID> findDistinctBookIdsWithExpiredReservations(@Param("now") LocalDateTime now);

    @EntityGraph(attributePaths = {"book", "assignedCopy"})
    List<Reservation> findByBookIdAndStatusAndExpiresAtLessThanEqualOrderByExpiresAtAscIdAsc(
            UUID bookId,
            ReservationStatus status,
            LocalDateTime now
    );
}

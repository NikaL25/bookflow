package com.bookflow.library.reservation.service;

import com.bookflow.library.book.repository.BookRepository;
import com.bookflow.library.common.CatalogCacheInvalidator;
import com.bookflow.library.inventory.entity.BookCopy;
import com.bookflow.library.inventory.entity.BookCopyStatus;
import com.bookflow.library.inventory.repository.BookCopyRepository;
import com.bookflow.library.reservation.entity.Reservation;
import com.bookflow.library.reservation.entity.ReservationStatus;
import com.bookflow.library.reservation.repository.ReservationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Processes expired READY_FOR_PICKUP reservations for a single Book inside a short, isolated
 * REQUIRES_NEW transaction coordinated across multiple Library Service instances via
 * PostgreSQL `FOR UPDATE SKIP LOCKED`.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReservationBookExpirationProcessor {

    private final BookRepository bookRepository;
    private final BookCopyRepository bookCopyRepository;
    private final ReservationRepository reservationRepository;
    private final ReservationQueueService reservationQueueService;
    private final CatalogCacheInvalidator cacheInvalidator;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int expireReservationsForBook(UUID bookId, LocalDateTime referenceTime) {
        Optional<UUID> lockedBookId = bookRepository.tryLockBookIdSkipLocked(bookId);
        if (lockedBookId.isEmpty()) {
            log.debug("Skipping expiration sweep for bookId={} because another instance holds the lock", bookId);
            return 0;
        }

        List<Reservation> expiredReservations = reservationRepository
                .findByBookIdAndStatusAndExpiresAtLessThanEqualOrderByExpiresAtAscIdAsc(
                        bookId,
                        ReservationStatus.READY_FOR_PICKUP,
                        referenceTime
                );

        if (expiredReservations.isEmpty()) {
            return 0;
        }

        int expiredCount = 0;
        for (Reservation reservation : expiredReservations) {
            if (reservation.getStatus() != ReservationStatus.READY_FOR_PICKUP) {
                continue;
            }

            reservation.setStatus(ReservationStatus.EXPIRED);
            reservationRepository.saveAndFlush(reservation);

            BookCopy assignedCopy = reservation.getAssignedCopy();
            if (assignedCopy != null && assignedCopy.getStatus() == BookCopyStatus.RESERVED) {
                assignedCopy.setStatus(BookCopyStatus.AVAILABLE);
                bookCopyRepository.saveAndFlush(assignedCopy);
            }

            expiredCount++;
            log.info("Expired reservationId={} userId={} bookId={} copyId={}",
                    reservation.getId(),
                    reservation.getUserId(),
                    bookId,
                    assignedCopy != null ? assignedCopy.getId() : null);
        }

        if (expiredCount > 0) {
            reservationQueueService.assignAvailableCopies(bookId);
            cacheInvalidator.evictBookAndAvailability(bookId);
        }

        return expiredCount;
    }
}

package com.bookflow.library.reservation.service;

import com.bookflow.library.book.entity.Book;
import com.bookflow.library.book.repository.BookRepository;
import com.bookflow.library.common.CatalogCacheInvalidator;
import com.bookflow.library.common.client.AuthServiceClient;
import com.bookflow.library.config.LibraryProperties;
import com.bookflow.library.exception.ResourceNotFoundException;
import com.bookflow.library.inventory.entity.BookCopy;
import com.bookflow.library.inventory.entity.BookCopyStatus;
import com.bookflow.library.inventory.repository.BookCopyRepository;
import com.bookflow.library.reservation.entity.Reservation;
import com.bookflow.library.reservation.entity.ReservationStatus;
import com.bookflow.library.reservation.repository.ReservationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/**
 * Dedicated FIFO queue allocation engine synchronized on the target Book row via PESSIMISTIC_WRITE.
 * PostgreSQL remains the sole authoritative store for queue order and copy allocation.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReservationQueueService {

    private final BookRepository bookRepository;
    private final BookCopyRepository bookCopyRepository;
    private final ReservationRepository reservationRepository;
    private final AuthServiceClient authServiceClient;
    private final LibraryProperties libraryProperties;
    private final CatalogCacheInvalidator cacheInvalidator;
    private final Clock clock;

    /**
     * Locks the target Book row and assigns all eligible AVAILABLE copies to the oldest WAITING
     * reservations in deterministic FIFO order (createdAt ASC, id ASC).
     *
     * @return number of physical copies allocated during this pass
     */
    @Transactional
    public int assignAvailableCopies(UUID bookId) {
        Book book = bookRepository.findByIdForUpdate(bookId)
                .orElseThrow(() -> new ResourceNotFoundException("Book not found with id: " + bookId));

        if (Boolean.TRUE.equals(book.getArchived())) {
            return 0;
        }

        List<BookCopy> availableCopies = bookCopyRepository
                .findByBookIdAndStatusOrderByCreatedAtAscIdAsc(bookId, BookCopyStatus.AVAILABLE);
        if (availableCopies.isEmpty()) {
            return 0;
        }

        List<Reservation> waitingQueue = reservationRepository
                .findByBookIdAndStatusOrderByCreatedAtAscIdAsc(bookId, ReservationStatus.WAITING);
        if (waitingQueue.isEmpty()) {
            return 0;
        }

        LocalDateTime now = LocalDateTime.now(clock);
        int pickupHours = libraryProperties.getLibrary().getPickupWindowHours();
        Iterator<BookCopy> copyIterator = availableCopies.iterator();
        int assignedCount = 0;

        for (Reservation candidate : waitingQueue) {
            if (!copyIterator.hasNext()) {
                break;
            }

            if (!authServiceClient.isUserActive(candidate.getUserId())) {
                candidate.setStatus(ReservationStatus.CANCELLED);
                candidate.setCancelledAt(now);
                reservationRepository.saveAndFlush(candidate);
                log.info("Skipped and cancelled waiting reservation id={} for blocked userId={}",
                        candidate.getId(), candidate.getUserId());
                continue;
            }

            BookCopy copy = copyIterator.next();
            copy.setStatus(BookCopyStatus.RESERVED);
            bookCopyRepository.saveAndFlush(copy);

            candidate.setAssignedCopy(copy);
            candidate.setStatus(ReservationStatus.READY_FOR_PICKUP);
            candidate.setAssignedAt(now);
            candidate.setExpiresAt(now.plusHours(pickupHours));
            reservationRepository.saveAndFlush(candidate);

            assignedCount++;
            log.info("Allocated copyId={} to reservationId={} userId={} bookId={} expiresAt={}",
                    copy.getId(), candidate.getId(), candidate.getUserId(), bookId, candidate.getExpiresAt());
        }

        if (assignedCount > 0) {
            cacheInvalidator.evictBookAndAvailability(bookId);
        }

        return assignedCount;
    }

    @Transactional(readOnly = true)
    public Integer calculateQueuePosition(Reservation reservation) {
        if (reservation.getStatus() != ReservationStatus.WAITING) {
            return null;
        }
        long earlierCount = reservationRepository.countEarlierWaitingReservations(
                reservation.getBook().getId(),
                reservation.getCreatedAt(),
                reservation.getId()
        );
        return Math.toIntExact(earlierCount + 1L);
    }
}

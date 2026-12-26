package com.bookflow.library.reservation.service;

import com.bookflow.library.book.entity.Book;
import com.bookflow.library.book.repository.BookRepository;
import com.bookflow.library.common.CatalogCacheInvalidator;
import com.bookflow.library.common.PageResponse;
import com.bookflow.library.config.LibraryProperties;
import com.bookflow.library.exception.BusinessRuleException;
import com.bookflow.library.exception.DuplicateResourceException;
import com.bookflow.library.exception.InvalidReservationStateException;
import com.bookflow.library.exception.ResourceNotFoundException;
import com.bookflow.library.inventory.entity.BookCopy;
import com.bookflow.library.inventory.entity.BookCopyStatus;
import com.bookflow.library.inventory.repository.BookCopyRepository;
import com.bookflow.library.reservation.dto.BookQueueResponse;
import com.bookflow.library.reservation.dto.ReservationMapper;
import com.bookflow.library.reservation.dto.ReservationRequest;
import com.bookflow.library.reservation.dto.ReservationResponse;
import com.bookflow.library.reservation.entity.Reservation;
import com.bookflow.library.reservation.entity.ReservationStatus;
import com.bookflow.library.reservation.repository.ReservationRepository;
import com.bookflow.library.reservation.repository.ReservationSpecifications;
import com.bookflow.library.security.AuthenticatedUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReservationService {

    public static final Set<ReservationStatus> ACTIVE_STATUSES = EnumSet.of(
            ReservationStatus.WAITING,
            ReservationStatus.READY_FOR_PICKUP
    );

    private final ReservationRepository reservationRepository;
    private final BookRepository bookRepository;
    private final BookCopyRepository bookCopyRepository;
    private final ReservationQueueService reservationQueueService;
    private final ReservationMapper reservationMapper;
    private final LibraryProperties libraryProperties;
    private final CatalogCacheInvalidator cacheInvalidator;
    private final Clock clock;

    /**
     * Creates a new reservation using deterministic lock ordering to prevent deadlocks and races:
     * 1) PostgreSQL transaction-scoped advisory lock on userId (enforces max 3 active reservations across books)
     * 2) PESSIMISTIC_WRITE lock on target Book row (serializes queue & physical copy allocation per book)
     */
    @Transactional
    public ReservationResponse createReservation(UUID currentUserId, ReservationRequest request) {
        UUID bookId = request.bookId();

        // Step 1: serialize concurrent requests by the same user across different books
        bookRepository.acquireUserAdvisoryLock(toAdvisoryLockKey(currentUserId));

        // Step 2: serialize queue & copy allocation on the target Book row
        Book book = bookRepository.findByIdForUpdate(bookId)
                .orElseThrow(() -> new ResourceNotFoundException("Book not found with id: " + bookId));

        if (Boolean.TRUE.equals(book.getArchived())) {
            throw new BusinessRuleException("Archived books cannot be reserved");
        }

        if (reservationRepository.existsByUserIdAndBookIdAndStatusIn(currentUserId, bookId, ACTIVE_STATUSES)) {
            throw new DuplicateResourceException("You already have an active reservation for this book");
        }

        long activeCount = reservationRepository.countByUserIdAndStatusIn(currentUserId, ACTIVE_STATUSES);
        int maxAllowed = libraryProperties.getLibrary().getMaxActiveReservations();
        if (activeCount >= maxAllowed) {
            throw new BusinessRuleException("Maximum active reservations limit (" + maxAllowed + ") reached");
        }

        LocalDateTime now = LocalDateTime.now(clock);
        long earlierWaiting = reservationRepository.countByBookIdAndStatus(bookId, ReservationStatus.WAITING);
        List<BookCopy> availableCopies = earlierWaiting == 0
                ? bookCopyRepository.findByBookIdAndStatusOrderByCreatedAtAscIdAsc(bookId, BookCopyStatus.AVAILABLE)
                : List.of();

        Reservation saved;
        if (earlierWaiting == 0 && !availableCopies.isEmpty()) {
            BookCopy copy = availableCopies.getFirst();
            copy.setStatus(BookCopyStatus.RESERVED);
            bookCopyRepository.saveAndFlush(copy);

            int pickupHours = libraryProperties.getLibrary().getPickupWindowHours();
            Reservation ready = Reservation.builder()
                    .id(UUID.randomUUID())
                    .userId(currentUserId)
                    .book(book)
                    .assignedCopy(copy)
                    .status(ReservationStatus.READY_FOR_PICKUP)
                    .createdAt(now)
                    .assignedAt(now)
                    .expiresAt(now.plusHours(pickupHours))
                    .build();

            saved = reservationRepository.saveAndFlush(ready);
            cacheInvalidator.evictBookAndAvailability(bookId);
            log.info("Created immediate READY_FOR_PICKUP reservationId={} userId={} bookId={} copyId={}",
                    saved.getId(), currentUserId, bookId, copy.getId());
            return reservationMapper.toResponse(saved, null);
        }

        Reservation waiting = Reservation.builder()
                .id(UUID.randomUUID())
                .userId(currentUserId)
                .book(book)
                .status(ReservationStatus.WAITING)
                .createdAt(now)
                .build();

        saved = reservationRepository.saveAndFlush(waiting);
        Integer queuePosition = reservationQueueService.calculateQueuePosition(saved);
        log.info("Created WAITING reservationId={} userId={} bookId={} queuePosition={}",
                saved.getId(), currentUserId, bookId, queuePosition);
        return reservationMapper.toResponse(saved, queuePosition);
    }

    @Transactional(readOnly = true)
    public PageResponse<ReservationResponse> getMyReservations(
            UUID currentUserId,
            ReservationStatus status,
            Pageable pageable
    ) {
        Page<Reservation> page = (status == null)
                ? reservationRepository.findByUserId(currentUserId, pageable)
                : reservationRepository.findByUserIdAndStatus(currentUserId, status, pageable);

        return PageResponse.from(page.map(this::toResponseWithDynamicPosition));
    }

    @Transactional(readOnly = true)
    public ReservationResponse getById(UUID reservationId, AuthenticatedUser actor) {
        Reservation reservation = reservationRepository.findWithDetailsById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation not found with id: " + reservationId));

        if (!actor.isAdmin() && !reservation.getUserId().equals(actor.userId())) {
            throw new AccessDeniedException("You do not have permission to view this reservation");
        }

        return toResponseWithDynamicPosition(reservation);
    }

    @Transactional
    public ReservationResponse cancelReservation(UUID reservationId, AuthenticatedUser actor) {
        UUID bookId = reservationRepository.findBookIdById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation not found with id: " + reservationId));

        // Acquire Book PESSIMISTIC_WRITE lock BEFORE loading Reservation so Hibernate reads fresh committed state
        bookRepository.findByIdForUpdate(bookId);

        Reservation reservation = reservationRepository.findWithDetailsById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation not found with id: " + reservationId));

        if (!actor.isAdmin() && !reservation.getUserId().equals(actor.userId())) {
            throw new AccessDeniedException("You do not have permission to cancel this reservation");
        }

        if (!reservation.getStatus().isActive()) {
            throw new InvalidReservationStateException(
                    "Reservation in state " + reservation.getStatus() + " cannot be cancelled"
            );
        }

        boolean hadAssignedCopy = reservation.getStatus() == ReservationStatus.READY_FOR_PICKUP
                && reservation.getAssignedCopy() != null;
        BookCopy releasedCopy = hadAssignedCopy ? reservation.getAssignedCopy() : null;

        LocalDateTime now = LocalDateTime.now(clock);
        reservation.setStatus(ReservationStatus.CANCELLED);
        reservation.setCancelledAt(now);
        reservationRepository.saveAndFlush(reservation);

        if (releasedCopy != null && releasedCopy.getStatus() == BookCopyStatus.RESERVED) {
            releasedCopy.setStatus(BookCopyStatus.AVAILABLE);
            bookCopyRepository.saveAndFlush(releasedCopy);
            reservationQueueService.assignAvailableCopies(bookId);
            cacheInvalidator.evictBookAndAvailability(bookId);
        }

        log.info("Cancelled reservationId={} bookId={} byAdmin={}", reservationId, bookId, actor.isAdmin());
        return reservationMapper.toResponse(reservation, null);
    }

    @Transactional(readOnly = true)
    public BookQueueResponse getBookQueue(UUID bookId, AuthenticatedUser actor) {
        Book book = bookRepository.findById(bookId)
                .orElseThrow(() -> new ResourceNotFoundException("Book not found with id: " + bookId));

        List<Reservation> waiting = reservationRepository
                .findByBookIdAndStatusOrderByCreatedAtAscIdAsc(bookId, ReservationStatus.WAITING);
        long readyCount = reservationRepository.countByBookIdAndStatus(bookId, ReservationStatus.READY_FOR_PICKUP);

        Integer myPosition = null;
        ReservationStatus myStatus = null;

        var myActive = reservationRepository.findByUserIdAndBookIdAndStatusIn(actor.userId(), bookId, ACTIVE_STATUSES);
        if (myActive.isPresent()) {
            myStatus = myActive.get().getStatus();
            if (myStatus == ReservationStatus.WAITING) {
                myPosition = reservationQueueService.calculateQueuePosition(myActive.get());
            }
        }

        List<BookQueueResponse.QueueEntry> entries = actor.isAdmin()
                ? buildAdminQueueEntries(waiting)
                : List.of();

        return new BookQueueResponse(
                book.getId(),
                book.getTitle(),
                waiting.size(),
                readyCount,
                myPosition,
                myStatus,
                entries
        );
    }

    @Transactional(readOnly = true)
    public PageResponse<ReservationResponse> listAdminReservations(
            ReservationStatus status,
            UUID bookId,
            UUID userId,
            Pageable pageable
    ) {
        Specification<Reservation> spec = ReservationSpecifications.withFilters(status, bookId, userId);
        Page<Reservation> page = reservationRepository.findAll(spec, pageable);
        return PageResponse.from(page.map(this::toResponseWithDynamicPosition));
    }

    @Transactional(readOnly = true)
    public BookQueueResponse getAdminBookQueue(UUID bookId) {
        Book book = bookRepository.findById(bookId)
                .orElseThrow(() -> new ResourceNotFoundException("Book not found with id: " + bookId));

        List<Reservation> waiting = reservationRepository
                .findByBookIdAndStatusOrderByCreatedAtAscIdAsc(bookId, ReservationStatus.WAITING);
        long readyCount = reservationRepository.countByBookIdAndStatus(bookId, ReservationStatus.READY_FOR_PICKUP);

        return new BookQueueResponse(
                book.getId(),
                book.getTitle(),
                waiting.size(),
                readyCount,
                null,
                null,
                buildAdminQueueEntries(waiting)
        );
    }

    private ReservationResponse toResponseWithDynamicPosition(Reservation reservation) {
        Integer position = reservationQueueService.calculateQueuePosition(reservation);
        return reservationMapper.toResponse(reservation, position);
    }

    private List<BookQueueResponse.QueueEntry> buildAdminQueueEntries(List<Reservation> waiting) {
        var result = new java.util.ArrayList<BookQueueResponse.QueueEntry>(waiting.size());
        for (int i = 0; i < waiting.size(); i++) {
            Reservation r = waiting.get(i);
            result.add(new BookQueueResponse.QueueEntry(
                    r.getId(),
                    r.getUserId(),
                    i + 1,
                    r.getStatus(),
                    r.getCreatedAt()
            ));
        }
        return result;
    }

    private static long toAdvisoryLockKey(UUID userId) {
        return userId.getMostSignificantBits() ^ userId.getLeastSignificantBits();
    }
}

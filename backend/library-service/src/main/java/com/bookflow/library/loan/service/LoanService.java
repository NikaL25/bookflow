package com.bookflow.library.loan.service;

import com.bookflow.library.book.entity.Book;
import com.bookflow.library.book.repository.BookRepository;
import com.bookflow.library.common.CatalogCacheInvalidator;
import com.bookflow.library.common.PageResponse;
import com.bookflow.library.config.LibraryProperties;
import com.bookflow.library.exception.BusinessRuleException;
import com.bookflow.library.exception.InsufficientAvailabilityException;
import com.bookflow.library.exception.InvalidReservationStateException;
import com.bookflow.library.exception.ResourceNotFoundException;
import com.bookflow.library.inventory.entity.BookCopy;
import com.bookflow.library.inventory.entity.BookCopyStatus;
import com.bookflow.library.inventory.repository.BookCopyRepository;
import com.bookflow.library.loan.dto.LibraryStatisticsResponse;
import com.bookflow.library.loan.dto.LoanMapper;
import com.bookflow.library.loan.dto.LoanRequest;
import com.bookflow.library.loan.dto.LoanResponse;
import com.bookflow.library.loan.entity.Loan;
import com.bookflow.library.loan.entity.LoanStatus;
import com.bookflow.library.loan.repository.LoanRepository;
import com.bookflow.library.loan.repository.LoanSpecifications;
import com.bookflow.library.reservation.entity.Reservation;
import com.bookflow.library.reservation.entity.ReservationStatus;
import com.bookflow.library.reservation.repository.ReservationRepository;
import com.bookflow.library.reservation.service.ReservationQueueService;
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
public class LoanService {

    public static final Set<LoanStatus> OPEN_LOAN_STATUSES = EnumSet.of(LoanStatus.ACTIVE, LoanStatus.OVERDUE);

    private final LoanRepository loanRepository;
    private final BookRepository bookRepository;
    private final BookCopyRepository bookCopyRepository;
    private final ReservationRepository reservationRepository;
    private final ReservationQueueService reservationQueueService;
    private final LoanMapper loanMapper;
    private final LibraryProperties libraryProperties;
    private final CatalogCacheInvalidator cacheInvalidator;
    private final Clock clock;

    /**
     * Issues a physical book copy to a user inside a Book-row PESSIMISTIC_WRITE locked transaction.
     * Supports fulfilling a READY_FOR_PICKUP reservation or directly issuing an AVAILABLE copy
     * when no users are waiting in the reservation queue.
     */
    @Transactional
    public LoanResponse issueLoan(LoanRequest request) {
        if (request.reservationId() != null) {
            return issueFromReservation(request);
        }
        if (request.bookCopyId() != null || request.bookId() != null) {
            return issueDirectly(request);
        }
        throw new BusinessRuleException("Provide reservationId, bookCopyId, or bookId to issue a loan");
    }

    private LoanResponse issueFromReservation(LoanRequest request) {
        UUID bookId = reservationRepository.findBookIdById(request.reservationId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Reservation not found with id: " + request.reservationId()));

        // Acquire PESSIMISTIC_WRITE on the Book row BEFORE loading entities into Hibernate's L1 cache
        bookRepository.findByIdForUpdate(bookId);

        Reservation reservation = reservationRepository.findWithDetailsById(request.reservationId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Reservation not found with id: " + request.reservationId()));

        if (reservation.getStatus() != ReservationStatus.READY_FOR_PICKUP) {
            throw new InvalidReservationStateException(
                    "Reservation must be READY_FOR_PICKUP to issue a loan (current status: " + reservation.getStatus() + ")"
            );
        }

        if (!reservation.getUserId().equals(request.userId())) {
            throw new InvalidReservationStateException(
                    "Reservation does not belong to the requested user"
            );
        }

        BookCopy assignedCopy = reservation.getAssignedCopy();
        if (assignedCopy == null) {
            throw new InvalidReservationStateException("Reservation has no assigned physical copy");
        }

        if (request.bookCopyId() != null && !assignedCopy.getId().equals(request.bookCopyId())) {
            throw new InvalidReservationStateException(
                    "Requested book copy does not match the copy assigned to this reservation"
            );
        }

        if (assignedCopy.getStatus() != BookCopyStatus.RESERVED) {
            throw new InvalidReservationStateException(
                    "Assigned physical copy must be RESERVED before issuance (current status: " + assignedCopy.getStatus() + ")"
            );
        }

        LocalDateTime now = LocalDateTime.now(clock);
        if (reservation.getExpiresAt() != null && !reservation.getExpiresAt().isAfter(now)) {
            throw new InvalidReservationStateException("Reservation pickup window has expired");
        }

        if (loanRepository.existsByReservationId(reservation.getId())
                || loanRepository.existsByBookCopyIdAndStatusIn(assignedCopy.getId(), OPEN_LOAN_STATUSES)) {
            throw new InvalidReservationStateException("An active loan already exists for this reservation or copy");
        }

        assignedCopy.setStatus(BookCopyStatus.LOANED);
        bookCopyRepository.saveAndFlush(assignedCopy);

        reservation.setStatus(ReservationStatus.FULFILLED);
        reservation.setFulfilledAt(now);
        reservationRepository.saveAndFlush(reservation);

        int loanDays = libraryProperties.getLibrary().getDefaultLoanDays();
        Loan loan = Loan.builder()
                .id(UUID.randomUUID())
                .userId(reservation.getUserId())
                .bookCopy(assignedCopy)
                .reservation(reservation)
                .issuedAt(now)
                .dueDate(now.plusDays(loanDays))
                .renewalCount(0)
                .status(LoanStatus.ACTIVE)
                .createdAt(now)
                .build();

        Loan saved = loanRepository.saveAndFlush(loan);
        cacheInvalidator.evictBookAndAvailability(bookId);
        log.info("Issued reservation-backed loanId={} reservationId={} copyId={} userId={} dueDate={}",
                saved.getId(), reservation.getId(), assignedCopy.getId(), saved.getUserId(), saved.getDueDate());
        return loanMapper.toResponse(saved);
    }

    private LoanResponse issueDirectly(LoanRequest request) {
        UUID resolvedBookId;
        if (request.bookCopyId() != null) {
            resolvedBookId = bookCopyRepository.findBookIdById(request.bookCopyId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Book copy not found with id: " + request.bookCopyId()));
            if (request.bookId() != null && !resolvedBookId.equals(request.bookId())) {
                throw new BusinessRuleException("Specified bookCopyId does not belong to the specified bookId");
            }
        } else {
            resolvedBookId = request.bookId();
        }

        Book book = bookRepository.findByIdForUpdate(resolvedBookId)
                .orElseThrow(() -> new ResourceNotFoundException("Book not found with id: " + resolvedBookId));

        if (Boolean.TRUE.equals(book.getArchived())) {
            throw new BusinessRuleException("Archived books cannot be issued");
        }

        long waitingCount = reservationRepository.countByBookIdAndStatus(resolvedBookId, ReservationStatus.WAITING);
        if (waitingCount > 0) {
            throw new InsufficientAvailabilityException(
                    "Cannot issue a copy directly while users are waiting in the reservation queue"
            );
        }

        BookCopy targetCopy;
        if (request.bookCopyId() != null) {
            targetCopy = bookCopyRepository.findWithBookById(request.bookCopyId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Book copy not found with id: " + request.bookCopyId()));
            if (targetCopy.getStatus() != BookCopyStatus.AVAILABLE) {
                throw new InsufficientAvailabilityException(
                        "Physical copy is not AVAILABLE for issuance (current status: " + targetCopy.getStatus() + ")"
                );
            }
        } else {
            List<BookCopy> available = bookCopyRepository
                    .findByBookIdAndStatusOrderByCreatedAtAscIdAsc(resolvedBookId, BookCopyStatus.AVAILABLE);
            if (available.isEmpty()) {
                throw new InsufficientAvailabilityException("No AVAILABLE physical copy exists for this book");
            }
            targetCopy = available.getFirst();
        }

        if (loanRepository.existsByBookCopyIdAndStatusIn(targetCopy.getId(), OPEN_LOAN_STATUSES)) {
            throw new InvalidReservationStateException("Physical copy already has an active loan");
        }

        LocalDateTime now = LocalDateTime.now(clock);
        targetCopy.setStatus(BookCopyStatus.LOANED);
        bookCopyRepository.saveAndFlush(targetCopy);

        int loanDays = libraryProperties.getLibrary().getDefaultLoanDays();
        Loan loan = Loan.builder()
                .id(UUID.randomUUID())
                .userId(request.userId())
                .bookCopy(targetCopy)
                .reservation(null)
                .issuedAt(now)
                .dueDate(now.plusDays(loanDays))
                .renewalCount(0)
                .status(LoanStatus.ACTIVE)
                .createdAt(now)
                .build();

        Loan saved = loanRepository.saveAndFlush(loan);
        cacheInvalidator.evictBookAndAvailability(resolvedBookId);
        log.info("Issued direct loanId={} copyId={} userId={} dueDate={}",
                saved.getId(), targetCopy.getId(), saved.getUserId(), saved.getDueDate());
        return loanMapper.toResponse(saved);
    }

    /**
     * Registers return of a loaned copy and triggers FIFO reservation allocation inside one transaction.
     */
    @Transactional
    public LoanResponse returnLoan(UUID loanId) {
        UUID bookId = loanRepository.findBookIdById(loanId)
                .orElseThrow(() -> new ResourceNotFoundException("Loan not found with id: " + loanId));

        // Acquire Book-row PESSIMISTIC_WRITE BEFORE loading Loan/BookCopy so Hibernate reads fresh committed state
        bookRepository.findByIdForUpdate(bookId);

        Loan loan = loanRepository.findWithDetailsById(loanId)
                .orElseThrow(() -> new ResourceNotFoundException("Loan not found with id: " + loanId));

        if (loan.getStatus() == LoanStatus.RETURNED || loan.getReturnedAt() != null) {
            throw new InvalidReservationStateException("Loan has already been returned");
        }

        BookCopy copy = loan.getBookCopy();
        if (copy.getStatus() != BookCopyStatus.LOANED) {
            throw new InvalidReservationStateException(
                    "Physical copy must be LOANED to register return (current status: " + copy.getStatus() + ")"
            );
        }

        LocalDateTime now = LocalDateTime.now(clock);
        loan.setReturnedAt(now);
        loan.setStatus(LoanStatus.RETURNED);
        loanRepository.saveAndFlush(loan);

        copy.setStatus(BookCopyStatus.AVAILABLE);
        bookCopyRepository.saveAndFlush(copy);

        // Immediately assign returned copy to the oldest eligible WAITING reservation in FIFO order
        reservationQueueService.assignAvailableCopies(bookId);
        cacheInvalidator.evictBookAndAvailability(bookId);

        log.info("Returned loanId={} copyId={} bookId={}", loanId, copy.getId(), bookId);
        return loanMapper.toResponse(loan);
    }

    /**
     * Renews an ACTIVE non-overdue loan if renewal limit is not exceeded and no users wait in the queue.
     */
    @Transactional
    public LoanResponse renewLoan(UUID loanId, AuthenticatedUser actor) {
        UUID bookId = loanRepository.findBookIdById(loanId)
                .orElseThrow(() -> new ResourceNotFoundException("Loan not found with id: " + loanId));

        bookRepository.findByIdForUpdate(bookId);

        Loan loan = loanRepository.findWithDetailsById(loanId)
                .orElseThrow(() -> new ResourceNotFoundException("Loan not found with id: " + loanId));

        if (!actor.isAdmin() && !loan.getUserId().equals(actor.userId())) {
            throw new AccessDeniedException("You do not have permission to renew this loan");
        }

        if (loan.getStatus() == LoanStatus.RETURNED) {
            throw new InvalidReservationStateException("Returned loans cannot be renewed");
        }

        LocalDateTime now = LocalDateTime.now(clock);
        if (loan.getStatus() == LoanStatus.OVERDUE || !loan.getDueDate().isAfter(now)) {
            throw new InvalidReservationStateException("Overdue loans cannot be renewed");
        }

        int maxRenewals = libraryProperties.getLoan().getMaxRenewals();
        int currentRenewals = loan.getRenewalCount() != null ? loan.getRenewalCount() : 0;
        if (currentRenewals >= maxRenewals) {
            throw new BusinessRuleException("Maximum loan renewal limit (" + maxRenewals + ") reached");
        }

        long waitingCount = reservationRepository.countByBookIdAndStatus(bookId, ReservationStatus.WAITING);
        if (waitingCount > 0) {
            throw new InvalidReservationStateException(
                    "Cannot renew loan while other users are waiting in the reservation queue"
            );
        }

        int extensionDays = libraryProperties.getLoan().getRenewalExtensionDays();
        loan.setDueDate(loan.getDueDate().plusDays(extensionDays));
        loan.setRenewalCount(currentRenewals + 1);
        Loan saved = loanRepository.saveAndFlush(loan);

        log.info("Renewed loanId={} renewalCount={} newDueDate={}", loanId, saved.getRenewalCount(), saved.getDueDate());
        return loanMapper.toResponse(saved);
    }

    @Transactional(readOnly = true)
    public PageResponse<LoanResponse> getMyLoans(UUID currentUserId, LoanStatus status, Pageable pageable) {
        Page<Loan> page = (status == null)
                ? loanRepository.findByUserId(currentUserId, pageable)
                : loanRepository.findByUserIdAndStatus(currentUserId, status, pageable);
        return PageResponse.from(page.map(loanMapper::toResponse));
    }

    @Transactional(readOnly = true)
    public LoanResponse getById(UUID loanId, AuthenticatedUser actor) {
        Loan loan = loanRepository.findWithDetailsById(loanId)
                .orElseThrow(() -> new ResourceNotFoundException("Loan not found with id: " + loanId));

        if (!actor.isAdmin() && !loan.getUserId().equals(actor.userId())) {
            throw new AccessDeniedException("You do not have permission to view this loan");
        }
        return loanMapper.toResponse(loan);
    }

    @Transactional(readOnly = true)
    public PageResponse<LoanResponse> listAdminLoans(LoanStatus status, UUID userId, UUID bookId, Pageable pageable) {
        Specification<Loan> spec = LoanSpecifications.withFilters(status, userId, bookId);
        return PageResponse.from(loanRepository.findAll(spec, pageable).map(loanMapper::toResponse));
    }

    @Transactional(readOnly = true)
    public PageResponse<LoanResponse> listOverdueLoans(Pageable pageable) {
        return PageResponse.from(loanRepository.findByStatus(LoanStatus.OVERDUE, pageable).map(loanMapper::toResponse));
    }

    @Transactional(readOnly = true)
    public LibraryStatisticsResponse getStatistics() {
        long activeBooks = bookRepository.countByArchivedFalse();
        long archivedBooks = bookRepository.countByArchivedTrue();

        long availableCopies = bookCopyRepository.countByStatus(BookCopyStatus.AVAILABLE);
        long reservedCopies = bookCopyRepository.countByStatus(BookCopyStatus.RESERVED);
        long loanedCopies = bookCopyRepository.countByStatus(BookCopyStatus.LOANED);
        long maintenanceCopies = bookCopyRepository.countByStatus(BookCopyStatus.MAINTENANCE);
        long lostCopies = bookCopyRepository.countByStatus(BookCopyStatus.LOST);
        long totalCopies = availableCopies + reservedCopies + loanedCopies + maintenanceCopies + lostCopies;

        long waitingReservations = reservationRepository.countByStatus(ReservationStatus.WAITING);
        long readyReservations = reservationRepository.countByStatus(ReservationStatus.READY_FOR_PICKUP);
        long activeReservations = waitingReservations + readyReservations;

        long activeLoans = loanRepository.countByStatus(LoanStatus.ACTIVE);
        long overdueLoans = loanRepository.countByStatus(LoanStatus.OVERDUE);
        long returnedLoans = loanRepository.countByStatus(LoanStatus.RETURNED);
        long totalLoans = activeLoans + overdueLoans + returnedLoans;

        return new LibraryStatisticsResponse(
                activeBooks,
                archivedBooks,
                totalCopies,
                availableCopies,
                reservedCopies,
                loanedCopies,
                maintenanceCopies,
                lostCopies,
                activeReservations,
                waitingReservations,
                readyReservations,
                totalLoans,
                activeLoans,
                overdueLoans,
                returnedLoans
        );
    }
}

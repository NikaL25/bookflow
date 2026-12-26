package com.bookflow.library.inventory.service;

import com.bookflow.library.book.entity.Book;
import com.bookflow.library.book.repository.BookRepository;
import com.bookflow.library.common.CatalogCacheInvalidator;
import com.bookflow.library.exception.BusinessRuleException;
import com.bookflow.library.exception.DuplicateResourceException;
import com.bookflow.library.exception.InvalidReservationStateException;
import com.bookflow.library.exception.ResourceNotFoundException;
import com.bookflow.library.inventory.dto.BookCopyCreateRequest;
import com.bookflow.library.inventory.dto.BookCopyMapper;
import com.bookflow.library.inventory.dto.BookCopyResponse;
import com.bookflow.library.inventory.dto.BookCopyStatusUpdateRequest;
import com.bookflow.library.inventory.entity.BookCopy;
import com.bookflow.library.inventory.entity.BookCopyStatus;
import com.bookflow.library.inventory.repository.BookCopyRepository;
import com.bookflow.library.loan.repository.LoanRepository;
import com.bookflow.library.reservation.repository.ReservationRepository;
import com.bookflow.library.reservation.service.ReservationQueueService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class BookCopyService {

    private static final Set<BookCopyStatus> ADMIN_MANAGED_TARGET_STATUSES = EnumSet.of(
            BookCopyStatus.AVAILABLE,
            BookCopyStatus.MAINTENANCE,
            BookCopyStatus.LOST
    );

    private static final Set<BookCopyStatus> LOCKED_WORKFLOW_STATUSES = EnumSet.of(
            BookCopyStatus.RESERVED,
            BookCopyStatus.LOANED
    );

    private final BookCopyRepository bookCopyRepository;
    private final BookRepository bookRepository;
    private final BookCopyMapper bookCopyMapper;
    private final ReservationRepository reservationRepository;
    private final ReservationQueueService reservationQueueService;
    private final LoanRepository loanRepository;
    private final CatalogCacheInvalidator cacheInvalidator;

    @Transactional
    public BookCopyResponse addCopy(UUID bookId, BookCopyCreateRequest request) {
        Book book = bookRepository.findByIdForUpdate(bookId)
                .orElseThrow(() -> new ResourceNotFoundException("Book not found with id: " + bookId));

        if (Boolean.TRUE.equals(book.getArchived())) {
            throw new BusinessRuleException("Cannot add physical copies to an archived book");
        }

        if (bookCopyRepository.existsByInventoryCodeIgnoreCase(request.inventoryCode())) {
            throw new DuplicateResourceException("Inventory code already exists: " + request.inventoryCode());
        }

        BookCopy copy = BookCopy.builder()
                .inventoryCode(request.inventoryCode())
                .book(book)
                .status(BookCopyStatus.AVAILABLE)
                .build();

        BookCopy saved = bookCopyRepository.saveAndFlush(copy);
        // If earlier users are waiting in the FIFO queue, allocate this newly available copy immediately
        reservationQueueService.assignAvailableCopies(bookId);

        BookCopy refreshed = bookCopyRepository.findWithBookById(saved.getId()).orElse(saved);
        cacheInvalidator.evictBookAndAvailability(bookId);
        log.info("Added physical copy id={} code={} bookId={} status={}",
                refreshed.getId(), refreshed.getInventoryCode(), bookId, refreshed.getStatus());
        return bookCopyMapper.toResponse(refreshed);
    }

    @Transactional(readOnly = true)
    public List<BookCopyResponse> listByBook(UUID bookId) {
        if (!bookRepository.existsById(bookId)) {
            throw new ResourceNotFoundException("Book not found with id: " + bookId);
        }
        return bookCopyRepository.findByBookIdOrderByCreatedAtAsc(bookId).stream()
                .map(bookCopyMapper::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public BookCopyResponse getById(UUID copyId) {
        BookCopy copy = bookCopyRepository.findWithBookById(copyId)
                .orElseThrow(() -> new ResourceNotFoundException("Book copy not found with id: " + copyId));
        return bookCopyMapper.toResponse(copy);
    }

    @Transactional
    public BookCopyResponse updateStatus(UUID copyId, BookCopyStatusUpdateRequest request) {
        BookCopyStatus targetStatus = request.status();
        if (!ADMIN_MANAGED_TARGET_STATUSES.contains(targetStatus)) {
            throw new BusinessRuleException(
                    "Status " + targetStatus + " cannot be assigned manually; use reservation and loan workflows"
            );
        }

        UUID bookId = bookCopyRepository.findBookIdById(copyId)
                .orElseThrow(() -> new ResourceNotFoundException("Book copy not found with id: " + copyId));

        // Lock parent book row BEFORE loading BookCopy into persistence context
        bookRepository.findByIdForUpdate(bookId);

        BookCopy copy = bookCopyRepository.findWithBookById(copyId)
                .orElseThrow(() -> new ResourceNotFoundException("Book copy not found with id: " + copyId));

        if (LOCKED_WORKFLOW_STATUSES.contains(copy.getStatus())) {
            throw new InvalidReservationStateException(
                    "Cannot manually change status of copy in " + copy.getStatus() + " state"
            );
        }

        copy.setStatus(targetStatus);
        BookCopy saved = bookCopyRepository.saveAndFlush(copy);
        if (targetStatus == BookCopyStatus.AVAILABLE) {
            reservationQueueService.assignAvailableCopies(bookId);
        }

        BookCopy refreshed = bookCopyRepository.findWithBookById(saved.getId()).orElse(saved);
        cacheInvalidator.evictBookAndAvailability(bookId);
        log.info("Updated physical copy id={} status={}", copyId, refreshed.getStatus());
        return bookCopyMapper.toResponse(refreshed);
    }

    @Transactional
    public void deleteCopy(UUID copyId) {
        UUID bookId = bookCopyRepository.findBookIdById(copyId)
                .orElseThrow(() -> new ResourceNotFoundException("Book copy not found with id: " + copyId));

        bookRepository.findByIdForUpdate(bookId);

        BookCopy copy = bookCopyRepository.findWithBookById(copyId)
                .orElseThrow(() -> new ResourceNotFoundException("Book copy not found with id: " + copyId));

        if (LOCKED_WORKFLOW_STATUSES.contains(copy.getStatus())) {
            throw new InvalidReservationStateException(
                    "Cannot delete physical copy while its status is " + copy.getStatus()
            );
        }

        if (reservationRepository.existsByAssignedCopyId(copyId) || loanRepository.existsByBookCopyId(copyId)) {
            throw new InvalidReservationStateException(
                    "Cannot delete physical copy that is referenced by reservation or loan history"
            );
        }

        bookCopyRepository.delete(copy);
        cacheInvalidator.evictBookAndAvailability(bookId);
        log.info("Deleted physical copy id={}", copyId);
    }
}

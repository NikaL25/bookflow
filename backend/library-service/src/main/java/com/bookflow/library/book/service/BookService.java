package com.bookflow.library.book.service;

import com.bookflow.library.author.entity.Author;
import com.bookflow.library.author.service.AuthorService;
import com.bookflow.library.book.entity.Book;
import com.bookflow.library.book.mapper.BookMapper;
import com.bookflow.library.book.repository.BookRepository;
import com.bookflow.library.book.repository.BookSpecifications;
import com.bookflow.library.book.request.BookRequest;
import com.bookflow.library.book.request.BookUpdateRequest;
import com.bookflow.library.book.response.BookAvailabilityCounts;
import com.bookflow.library.book.response.BookResponse;
import com.bookflow.library.category.entity.Category;
import com.bookflow.library.category.service.CategoryService;
import com.bookflow.library.common.CatalogCacheInvalidator;
import com.bookflow.library.common.PageResponse;
import com.bookflow.library.config.RedisCacheConfig;
import com.bookflow.library.exception.BusinessRuleException;
import com.bookflow.library.exception.DuplicateResourceException;
import com.bookflow.library.exception.InvalidReservationStateException;
import com.bookflow.library.exception.ResourceNotFoundException;
import com.bookflow.library.inventory.entity.BookCopyStatus;
import com.bookflow.library.inventory.repository.BookCopyRepository;
import com.bookflow.library.loan.entity.LoanStatus;
import com.bookflow.library.loan.repository.LoanRepository;
import com.bookflow.library.reservation.entity.ReservationStatus;
import com.bookflow.library.reservation.repository.ReservationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class BookService {

    private static final Set<BookCopyStatus> ACTIVE_COPY_STATUSES = Set.of(
            BookCopyStatus.RESERVED,
            BookCopyStatus.LOANED
    );

    private static final Set<ReservationStatus> ACTIVE_RESERVATION_STATUSES = Set.of(
            ReservationStatus.WAITING,
            ReservationStatus.READY_FOR_PICKUP
    );

    private static final Set<LoanStatus> OPEN_LOAN_STATUSES = Set.of(
            LoanStatus.ACTIVE,
            LoanStatus.OVERDUE
    );

    private final BookRepository bookRepository;
    private final BookCopyRepository bookCopyRepository;
    private final ReservationRepository reservationRepository;
    private final LoanRepository loanRepository;
    private final AuthorService authorService;
    private final CategoryService categoryService;
    private final BookAvailabilityService availabilityService;
    private final BookMapper bookMapper;
    private final CatalogCacheInvalidator cacheInvalidator;

    @Transactional
    public BookResponse create(BookRequest request) {
        if (bookRepository.existsByIsbnIgnoreCase(request.isbn())) {
            throw new DuplicateResourceException("A book already exists with ISBN: " + request.isbn());
        }

        Author author = authorService.findEntityOrThrow(request.authorId());
        Category category = categoryService.findEntityOrThrow(request.categoryId());

        Book book = Book.builder()
                .isbn(request.isbn())
                .title(request.title())
                .description(normalizeOptional(request.description()))
                .publisher(normalizeOptional(request.publisher()))
                .publicationYear(request.publicationYear())
                .author(author)
                .category(category)
                .archived(false)
                .build();

        Book saved = bookRepository.save(book);
        cacheInvalidator.evictBookAndAvailability(saved.getId());
        log.info("Created book id={} isbn={}", saved.getId(), saved.getIsbn());
        return bookMapper.toResponse(saved, BookAvailabilityCounts.EMPTY);
    }

    @Transactional(readOnly = true)
    @Cacheable(
            cacheNames = RedisCacheConfig.CACHE_BOOK_CATALOG,
            condition = "!#includeArchived",
            key = "T(com.bookflow.library.common.CacheKeyBuilder).bookSearchKey(#query, #title, #isbn, #authorId, #categoryId, #publicationYear, #availableOnly, #pageable)"
    )
    public PageResponse<BookResponse> search(
            String query,
            String title,
            String isbn,
            UUID authorId,
            UUID categoryId,
            Integer publicationYear,
            Boolean availableOnly,
            boolean includeArchived,
            Pageable pageable
    ) {
        Specification<Book> spec = BookSpecifications.withFilters(
                query, title, isbn, authorId, categoryId, publicationYear, availableOnly, includeArchived
        );

        Page<Book> page = bookRepository.findAll(spec, pageable);
        List<UUID> bookIds = page.getContent().stream().map(Book::getId).toList();
        Map<UUID, BookAvailabilityCounts> countsByBook = availabilityService.computeForBooks(bookIds);

        Page<BookResponse> mapped = page.map(book -> bookMapper.toResponse(
                book,
                countsByBook.getOrDefault(book.getId(), BookAvailabilityCounts.EMPTY)
        ));
        return PageResponse.from(mapped);
    }

    @Transactional(readOnly = true)
    @Cacheable(cacheNames = RedisCacheConfig.CACHE_BOOK_DETAILS, key = "#id.toString()")
    public BookResponse getById(UUID id) {
        Book book = bookRepository.findWithDetailsById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Book not found with id: " + id));
        BookAvailabilityCounts counts = availabilityService.computeForBook(id);
        return bookMapper.toResponse(book, counts);
    }

    @Transactional
    public BookResponse replace(UUID id, BookRequest request) {
        Book book = bookRepository.findWithDetailsById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Book not found with id: " + id));

        if (bookRepository.existsByIsbnIgnoreCaseAndIdNot(request.isbn(), id)) {
            throw new DuplicateResourceException("A book already exists with ISBN: " + request.isbn());
        }

        Author author = authorService.findEntityOrThrow(request.authorId());
        Category category = categoryService.findEntityOrThrow(request.categoryId());

        book.setIsbn(request.isbn());
        book.setTitle(request.title());
        book.setDescription(normalizeOptional(request.description()));
        book.setPublisher(normalizeOptional(request.publisher()));
        book.setPublicationYear(request.publicationYear());
        book.setAuthor(author);
        book.setCategory(category);

        Book saved = bookRepository.save(book);
        BookAvailabilityCounts counts = availabilityService.computeForBook(id);
        cacheInvalidator.evictBookAndAvailability(id);
        return bookMapper.toResponse(saved, counts);
    }

    @Transactional
    public BookResponse patch(UUID id, BookUpdateRequest request) {
        Book book = bookRepository.findWithDetailsById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Book not found with id: " + id));

        if (request.isbn() != null) {
            if (request.isbn().isBlank()) {
                throw new BusinessRuleException("ISBN must not be blank");
            }
            if (bookRepository.existsByIsbnIgnoreCaseAndIdNot(request.isbn(), id)) {
                throw new DuplicateResourceException("A book already exists with ISBN: " + request.isbn());
            }
            book.setIsbn(request.isbn());
        }
        if (request.title() != null) {
            if (request.title().isBlank()) {
                throw new BusinessRuleException("Title must not be blank");
            }
            book.setTitle(request.title());
        }
        if (request.description() != null) {
            book.setDescription(normalizeOptional(request.description()));
        }
        if (request.publisher() != null) {
            book.setPublisher(normalizeOptional(request.publisher()));
        }
        if (request.publicationYear() != null) {
            book.setPublicationYear(request.publicationYear());
        }
        if (request.authorId() != null) {
            book.setAuthor(authorService.findEntityOrThrow(request.authorId()));
        }
        if (request.categoryId() != null) {
            book.setCategory(categoryService.findEntityOrThrow(request.categoryId()));
        }

        Book saved = bookRepository.save(book);
        BookAvailabilityCounts counts = availabilityService.computeForBook(id);
        cacheInvalidator.evictBookAndAvailability(id);
        return bookMapper.toResponse(saved, counts);
    }

    /**
     * Deletes or soft-archives a book:
     * - Rejects when active copies (RESERVED or LOANED), active reservations, or active loans exist.
     * - Archives (soft-deletes) when physical copies/history exist so audit trails stay intact.
     * - Physically removes only when no copies or dependent records exist.
     */
    @Transactional
    public void deleteOrArchive(UUID id) {
        Book book = bookRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Book not found with id: " + id));

        if (bookCopyRepository.existsByBookIdAndStatusIn(id, ACTIVE_COPY_STATUSES)
                || reservationRepository.existsByBookIdAndStatusIn(id, ACTIVE_RESERVATION_STATUSES)
                || loanRepository.existsByBookIdAndStatusIn(id, OPEN_LOAN_STATUSES)) {
            throw new InvalidReservationStateException(
                    "Cannot delete or archive book while active reservations or loans exist"
            );
        }

        if (bookCopyRepository.existsByBookId(id)
                || reservationRepository.existsByBookId(id)
                || loanRepository.existsByBookId(id)) {
            book.setArchived(true);
            bookRepository.save(book);
            cacheInvalidator.evictBookAndAvailability(id);
            log.info("Archived book id={} because physical inventory, reservation, or loan history exists", id);
            return;
        }

        bookRepository.delete(book);
        cacheInvalidator.evictBookAndAvailability(id);
        log.info("Physically deleted book id={}", id);
    }

    private static String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}

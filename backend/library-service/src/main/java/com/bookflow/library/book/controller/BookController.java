package com.bookflow.library.book.controller;

import com.bookflow.library.book.request.BookRequest;
import com.bookflow.library.book.request.BookUpdateRequest;
import com.bookflow.library.book.response.BookResponse;
import com.bookflow.library.book.service.BookService;
import com.bookflow.library.common.PageResponse;
import com.bookflow.library.common.PaginationUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/books")
@RequiredArgsConstructor
@Tag(name = "Books", description = "Book catalog CRUD, search, filtering, and availability")
public class BookController {

    private static final Set<String> ALLOWED_SORTS = Set.of(
            "title", "isbn", "publicationYear", "publisher", "createdAt", "updatedAt"
    );

    private final BookService bookService;

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Create a book (ADMIN)")
    public ResponseEntity<BookResponse> create(@Valid @RequestBody BookRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(bookService.create(request));
    }

    @GetMapping
    @Operation(summary = "Search, filter, sort, and paginate books with derived copy availability")
    public ResponseEntity<PageResponse<BookResponse>> search(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String title,
            @RequestParam(required = false) String isbn,
            @RequestParam(required = false) UUID authorId,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) Integer publicationYear,
            @RequestParam(required = false) Boolean availableOnly,
            @RequestParam(defaultValue = "false") boolean includeArchived,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
            Authentication authentication
    ) {
        boolean isAdmin = authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        boolean effectiveIncludeArchived = includeArchived && isAdmin;

        Pageable safePageable = PaginationUtils.sanitize(pageable, ALLOWED_SORTS, Sort.by(Sort.Direction.DESC, "createdAt"));
        return ResponseEntity.ok(bookService.search(
                query, title, isbn, authorId, categoryId, publicationYear, availableOnly, effectiveIncludeArchived, safePageable
        ));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get book details and derived copy availability by ID")
    public ResponseEntity<BookResponse> getById(@PathVariable UUID id) {
        return ResponseEntity.ok(bookService.getById(id));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Replace all editable fields of a book (ADMIN)")
    public ResponseEntity<BookResponse> replace(@PathVariable UUID id, @Valid @RequestBody BookRequest request) {
        return ResponseEntity.ok(bookService.replace(id, request));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Partially update a book (ADMIN)")
    public ResponseEntity<BookResponse> patch(@PathVariable UUID id, @Valid @RequestBody BookUpdateRequest request) {
        return ResponseEntity.ok(bookService.patch(id, request));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Delete or archive a book if no active reservations or loans exist (ADMIN)")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        bookService.deleteOrArchive(id);
        return ResponseEntity.noContent().build();
    }
}

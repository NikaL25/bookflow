package com.bookflow.library.inventory.controller;

import com.bookflow.library.inventory.dto.BookCopyCreateRequest;
import com.bookflow.library.inventory.dto.BookCopyResponse;
import com.bookflow.library.inventory.dto.BookCopyStatusUpdateRequest;
import com.bookflow.library.inventory.service.BookCopyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
@Tag(name = "Physical Inventory", description = "Physical BookCopy management")
public class BookCopyController {

    private final BookCopyService bookCopyService;

    @PostMapping("/api/books/{bookId}/copies")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Add a physical copy for a book (ADMIN)")
    public ResponseEntity<BookCopyResponse> addCopy(
            @PathVariable UUID bookId,
            @Valid @RequestBody BookCopyCreateRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(bookCopyService.addCopy(bookId, request));
    }

    @GetMapping("/api/books/{bookId}/copies")
    @Operation(summary = "List physical copies for a book (USER / ADMIN)")
    public ResponseEntity<List<BookCopyResponse>> listByBook(@PathVariable UUID bookId) {
        return ResponseEntity.ok(bookCopyService.listByBook(bookId));
    }

    @GetMapping("/api/copies/{id}")
    @Operation(summary = "Get a physical copy by ID (USER / ADMIN)")
    public ResponseEntity<BookCopyResponse> getById(@PathVariable UUID id) {
        return ResponseEntity.ok(bookCopyService.getById(id));
    }

    @PatchMapping("/api/copies/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Update copy status between AVAILABLE, MAINTENANCE, and LOST (ADMIN)")
    public ResponseEntity<BookCopyResponse> updateStatus(
            @PathVariable UUID id,
            @Valid @RequestBody BookCopyStatusUpdateRequest request
    ) {
        return ResponseEntity.ok(bookCopyService.updateStatus(id, request));
    }

    @DeleteMapping("/api/copies/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Remove a physical copy if not RESERVED or LOANED (ADMIN)")
    public ResponseEntity<Void> deleteCopy(@PathVariable UUID id) {
        bookCopyService.deleteCopy(id);
        return ResponseEntity.noContent().build();
    }
}

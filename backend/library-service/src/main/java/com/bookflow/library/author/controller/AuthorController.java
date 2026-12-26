package com.bookflow.library.author.controller;

import com.bookflow.library.author.dto.AuthorPatchRequest;
import com.bookflow.library.author.dto.AuthorRequest;
import com.bookflow.library.author.dto.AuthorResponse;
import com.bookflow.library.author.service.AuthorService;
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
@RequestMapping("/api/authors")
@RequiredArgsConstructor
@Tag(name = "Authors", description = "Author catalog management")
public class AuthorController {

    private static final Set<String> ALLOWED_SORTS = Set.of("firstName", "lastName", "birthDate", "createdAt", "updatedAt");

    private final AuthorService authorService;

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Create an author (ADMIN)")
    public ResponseEntity<AuthorResponse> create(@Valid @RequestBody AuthorRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(authorService.create(request));
    }

    @GetMapping
    @Operation(summary = "List and search authors with pagination")
    public ResponseEntity<PageResponse<AuthorResponse>> list(
            @RequestParam(required = false) String search,
            @PageableDefault(size = 20, sort = "lastName", direction = Sort.Direction.ASC) Pageable pageable
    ) {
        Pageable safePageable = PaginationUtils.sanitize(pageable, ALLOWED_SORTS, Sort.by(Sort.Direction.ASC, "lastName"));
        return ResponseEntity.ok(authorService.list(search, safePageable));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get author details by ID")
    public ResponseEntity<AuthorResponse> getById(@PathVariable UUID id) {
        return ResponseEntity.ok(authorService.getById(id));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Replace an author (ADMIN)")
    public ResponseEntity<AuthorResponse> replace(@PathVariable UUID id, @Valid @RequestBody AuthorRequest request) {
        return ResponseEntity.ok(authorService.replace(id, request));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Partially update an author (ADMIN)")
    public ResponseEntity<AuthorResponse> patch(@PathVariable UUID id, @Valid @RequestBody AuthorPatchRequest request) {
        return ResponseEntity.ok(authorService.patch(id, request));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Delete an author if no books reference them (ADMIN)")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        authorService.delete(id);
        return ResponseEntity.noContent().build();
    }
}

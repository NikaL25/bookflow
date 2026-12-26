package com.bookflow.library.book.response;

import com.bookflow.library.author.dto.AuthorResponse;
import com.bookflow.library.category.dto.CategoryResponse;

import java.time.LocalDateTime;
import java.util.UUID;

public record BookResponse(
        UUID id,
        String isbn,
        String title,
        String description,
        String publisher,
        Integer publicationYear,
        UUID authorId,
        AuthorResponse author,
        UUID categoryId,
        CategoryResponse category,
        boolean archived,
        long totalCopies,
        long availableCopies,
        long reservedCopies,
        long loanedCopies,
        long maintenanceCopies,
        long lostCopies,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}

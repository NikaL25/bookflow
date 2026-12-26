package com.bookflow.library.inventory.dto;

import com.bookflow.library.inventory.entity.BookCopyStatus;

import java.time.LocalDateTime;
import java.util.UUID;

public record BookCopyResponse(
        UUID id,
        String inventoryCode,
        UUID bookId,
        String bookTitle,
        BookCopyStatus status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}

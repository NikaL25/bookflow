package com.bookflow.library.loan.dto;

import com.bookflow.library.loan.entity.LoanStatus;

import java.time.LocalDateTime;
import java.util.UUID;

public record LoanResponse(
        UUID id,
        UUID userId,
        UUID bookCopyId,
        String inventoryCode,
        UUID bookId,
        String bookTitle,
        String bookIsbn,
        UUID reservationId,
        LocalDateTime issuedAt,
        LocalDateTime dueDate,
        LocalDateTime returnedAt,
        int renewalCount,
        LoanStatus status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}

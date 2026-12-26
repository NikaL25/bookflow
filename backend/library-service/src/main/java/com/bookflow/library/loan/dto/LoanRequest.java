package com.bookflow.library.loan.dto;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/**
 * Request payload for ADMIN loan issuance.
 * Supports:
 * - Reservation fulfillment: provide userId + reservationId (optional bookCopyId validated against assigned copy).
 * - Direct walk-in checkout: provide userId + bookCopyId or bookId (when copy is AVAILABLE and no queue waits).
 */
public record LoanRequest(
        @NotNull(message = "User ID is required")
        UUID userId,
        UUID reservationId,
        UUID bookCopyId,
        UUID bookId
) {
}

package com.bookflow.library.reservation.dto;

import com.bookflow.library.reservation.entity.ReservationStatus;

import java.time.LocalDateTime;
import java.util.UUID;

public record ReservationResponse(
        UUID id,
        UUID reservationId,
        UUID userId,
        UUID bookId,
        String bookTitle,
        String bookIsbn,
        UUID assignedCopyId,
        String assignedInventoryCode,
        ReservationStatus status,
        Integer queuePosition,
        LocalDateTime createdAt,
        LocalDateTime assignedAt,
        LocalDateTime expiresAt,
        LocalDateTime fulfilledAt,
        LocalDateTime cancelledAt,
        LocalDateTime updatedAt
) {
}

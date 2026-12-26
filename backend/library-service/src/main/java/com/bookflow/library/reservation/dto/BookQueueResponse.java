package com.bookflow.library.reservation.dto;

import com.bookflow.library.reservation.entity.ReservationStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record BookQueueResponse(
        UUID bookId,
        String bookTitle,
        long waitingCount,
        long readyForPickupCount,
        Integer currentUserQueuePosition,
        ReservationStatus currentUserReservationStatus,
        List<QueueEntry> entries
) {
    public record QueueEntry(
            UUID reservationId,
            UUID userId,
            int queuePosition,
            ReservationStatus status,
            LocalDateTime createdAt
    ) {
    }
}

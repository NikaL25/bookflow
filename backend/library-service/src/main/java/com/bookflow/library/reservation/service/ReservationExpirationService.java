package com.bookflow.library.reservation.service;

import com.bookflow.library.reservation.repository.ReservationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReservationExpirationService {

    private final ReservationRepository reservationRepository;
    private final ReservationBookExpirationProcessor bookExpirationProcessor;
    private final Clock clock;

    public int processExpiredReservations() {
        return processExpiredReservations(LocalDateTime.now(clock));
    }

    public int processExpiredReservations(LocalDateTime referenceTime) {
        List<UUID> bookIds = reservationRepository.findDistinctBookIdsWithExpiredReservations(referenceTime);
        int totalExpired = 0;
        for (UUID bookId : bookIds) {
            totalExpired += bookExpirationProcessor.expireReservationsForBook(bookId, referenceTime);
        }
        if (totalExpired > 0) {
            log.info("Expired {} reservations across {} books", totalExpired, bookIds.size());
        }
        return totalExpired;
    }
}

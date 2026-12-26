package com.bookflow.library.reservation.scheduler;

import com.bookflow.library.reservation.service.ReservationExpirationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically sweeps expired READY_FOR_PICKUP reservations.
 * Multi-instance safety is enforced in PostgreSQL via FOR UPDATE SKIP LOCKED per book.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        name = "app.reservation.scheduler-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class ReservationExpirationScheduler {

    private final ReservationExpirationService expirationService;

    @Scheduled(fixedDelayString = "${app.reservation.expiration-check-interval-ms:60000}")
    public void runExpirationSweep() {
        try {
            expirationService.processExpiredReservations();
        } catch (Exception ex) {
            log.error("Reservation expiration sweep encountered an error", ex);
        }
    }
}

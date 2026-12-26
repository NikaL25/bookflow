package com.bookflow.library.loan.scheduler;

import com.bookflow.library.loan.service.LoanOverdueService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically detects ACTIVE loans whose due date has elapsed and marks them OVERDUE.
 * Multi-instance coordination is enforced in PostgreSQL via FOR UPDATE SKIP LOCKED batches.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        name = "app.loan.scheduler-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class LoanOverdueScheduler {

    private final LoanOverdueService loanOverdueService;

    @Scheduled(fixedDelayString = "${app.loan.overdue-check-interval-ms:60000}")
    public void runOverdueSweep() {
        try {
            loanOverdueService.processOverdueLoans();
        } catch (Exception ex) {
            log.error("Overdue loan sweep encountered an error", ex);
        }
    }
}

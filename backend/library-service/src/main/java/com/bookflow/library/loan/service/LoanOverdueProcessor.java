package com.bookflow.library.loan.service;

import com.bookflow.library.loan.entity.Loan;
import com.bookflow.library.loan.entity.LoanStatus;
import com.bookflow.library.loan.repository.LoanRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Claims and transitions overdue ACTIVE loans in short, isolated REQUIRES_NEW batches using
 * PostgreSQL `FOR UPDATE SKIP LOCKED` so multiple Library Service instances never double-process
 * the same overdue loan.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoanOverdueProcessor {

    private final LoanRepository loanRepository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int markOverdueBatch(LocalDateTime referenceTime, int batchSize) {
        List<UUID> overdueIds = loanRepository.findOverdueActiveLoanIdsForUpdateSkipLocked(referenceTime, batchSize);
        if (overdueIds.isEmpty()) {
            return 0;
        }

        List<Loan> loans = loanRepository.findAllById(overdueIds);
        int updated = 0;
        for (Loan loan : loans) {
            if (loan.getStatus() == LoanStatus.ACTIVE && loan.getDueDate().isBefore(referenceTime)) {
                loan.setStatus(LoanStatus.OVERDUE);
                updated++;
            }
        }

        if (updated > 0) {
            loanRepository.saveAllAndFlush(loans);
            log.info("Marked {} active loans as OVERDUE", updated);
        }
        return updated;
    }
}

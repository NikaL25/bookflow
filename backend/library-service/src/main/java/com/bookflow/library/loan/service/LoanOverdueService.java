package com.bookflow.library.loan.service;

import com.bookflow.library.config.LibraryProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class LoanOverdueService {

    private final LoanOverdueProcessor overdueProcessor;
    private final LibraryProperties libraryProperties;
    private final Clock clock;

    public int processOverdueLoans() {
        return processOverdueLoans(LocalDateTime.now(clock));
    }

    public int processOverdueLoans(LocalDateTime referenceTime) {
        int batchSize = Math.max(1, libraryProperties.getLoan().getOverdueBatchSize());
        int totalUpdated = 0;
        int batchUpdated;
        do {
            batchUpdated = overdueProcessor.markOverdueBatch(referenceTime, batchSize);
            totalUpdated += batchUpdated;
        } while (batchUpdated == batchSize);
        return totalUpdated;
    }
}

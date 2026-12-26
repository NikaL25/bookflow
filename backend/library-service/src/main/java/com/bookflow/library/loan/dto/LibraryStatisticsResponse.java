package com.bookflow.library.loan.dto;

public record LibraryStatisticsResponse(
        long totalBooks,
        long archivedBooks,
        long totalCopies,
        long availableCopies,
        long reservedCopies,
        long loanedCopies,
        long maintenanceCopies,
        long lostCopies,
        long activeReservations,
        long waitingReservations,
        long readyForPickupReservations,
        long totalLoans,
        long activeLoans,
        long overdueLoans,
        long returnedLoans
) {
}

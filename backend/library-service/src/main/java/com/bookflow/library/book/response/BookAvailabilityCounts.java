package com.bookflow.library.book.response;

public record BookAvailabilityCounts(
        long totalCopies,
        long availableCopies,
        long reservedCopies,
        long loanedCopies,
        long maintenanceCopies,
        long lostCopies
) {
    public static final BookAvailabilityCounts EMPTY = new BookAvailabilityCounts(0, 0, 0, 0, 0, 0);
}

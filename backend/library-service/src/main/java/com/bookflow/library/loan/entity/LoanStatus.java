package com.bookflow.library.loan.entity;

public enum LoanStatus {
    ACTIVE,
    RETURNED,
    OVERDUE;

    public boolean isOpen() {
        return this == ACTIVE || this == OVERDUE;
    }
}

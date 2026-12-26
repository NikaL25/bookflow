package com.bookflow.library.reservation.entity;

public enum ReservationStatus {
    WAITING,
    READY_FOR_PICKUP,
    FULFILLED,
    CANCELLED,
    EXPIRED;

    public boolean isActive() {
        return this == WAITING || this == READY_FOR_PICKUP;
    }
}

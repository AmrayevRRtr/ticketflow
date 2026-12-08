package com.ticketflow.booking.domain;

/** Why a booking was cancelled (the same names as BookingCancelled.Reason in common.event). */
public enum CancelReason {
    USER_REQUEST,
    PAYMENT_FAILED
}

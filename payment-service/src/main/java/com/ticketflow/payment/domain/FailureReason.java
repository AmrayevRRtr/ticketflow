package com.ticketflow.payment.domain;

/** Why a charge attempt failed. Only a provider error is worth trying again. */
public enum FailureReason {
    CARD_DECLINED, UNKNOWN_TOKEN, INSUFFICIENT_FUNDS, PROVIDER_ERROR;

    public boolean isRetryable() {
        return this == PROVIDER_ERROR;
    }
}

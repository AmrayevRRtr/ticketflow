package com.ticketflow.payment.domain;

/** Port to the outside payment provider. The implementation is chosen by payments.provider. */
public interface PaymentProvider {

    ChargeResult charge(ChargeRequest request);
}

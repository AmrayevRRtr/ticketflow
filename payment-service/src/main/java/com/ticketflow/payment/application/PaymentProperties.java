package com.ticketflow.payment.application;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** provider is stub (default) or sandbox, set by PAYMENTS_PROVIDER. */
@ConfigurationProperties("payments")
public record PaymentProperties(@DefaultValue("stub") String provider, @DefaultValue Sandbox sandbox) {

    public record Sandbox(@DefaultValue("1000000") long limitMinor) {
    }
}

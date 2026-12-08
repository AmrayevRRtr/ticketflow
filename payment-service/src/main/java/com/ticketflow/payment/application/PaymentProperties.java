package com.ticketflow.payment.application;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings under "payments". provider is stub (default) or sandbox, from PAYMENTS_PROVIDER.
 * sandbox.limit-minor is the largest amount the sandbox approves.
 */
@ConfigurationProperties("payments")
public record PaymentProperties(@DefaultValue("stub") String provider, @DefaultValue Sandbox sandbox) {

    public record Sandbox(@DefaultValue("1000000") long limitMinor) {
    }
}

package com.ticketflow.payment.messaging;

import com.ticketflow.common.event.PaymentFailed;
import com.ticketflow.common.event.PaymentSucceeded;
import com.ticketflow.common.event.SeatsHeld;
import com.ticketflow.payment.application.ChargeCommand;
import com.ticketflow.payment.domain.Money;
import com.ticketflow.payment.domain.Payment;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;

/** MapStruct mapper between Kafka events (common.event) and the payment application and domain. */
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, imports = Money.class)
interface PaymentEventMapper {

    @Mapping(target = "amount", expression = "java(new Money(event.totalMinor(), event.currency()))")
    ChargeCommand toCommand(SeatsHeld event);

    @Mapping(target = "messageId", expression = "java(resultMessageId(payment))")
    @Mapping(target = "occurredAt", source = "updatedAt")
    @Mapping(target = "paymentId", source = "id")
    @Mapping(target = "totalMinor", source = "amount.amountMinor")
    @Mapping(target = "currency", source = "amount.currency")
    PaymentSucceeded toSucceeded(Payment payment);

    @Mapping(target = "messageId", expression = "java(resultMessageId(payment))")
    @Mapping(target = "occurredAt", source = "updatedAt")
    @Mapping(target = "paymentId", source = "id")
    @Mapping(target = "reason", source = "failureReason")
    PaymentFailed toFailed(Payment payment);

    /**
     * A payment has exactly one result event. Deriving its messageId from the payment id keeps it
     * the same when the event is published again after a retry, so consumers can drop the duplicate.
     */
    default UUID resultMessageId(Payment payment) {
        return UUID.nameUUIDFromBytes(("payment-result:" + payment.getId()).getBytes(StandardCharsets.UTF_8));
    }
}

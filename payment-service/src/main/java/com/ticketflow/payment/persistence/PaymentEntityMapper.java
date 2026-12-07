package com.ticketflow.payment.persistence;

import com.ticketflow.payment.domain.Money;
import com.ticketflow.payment.domain.Payment;
import com.ticketflow.payment.domain.PaymentAttempt;
import org.mapstruct.AfterMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.MappingTarget;

/** MapStruct mapper between the Payment aggregate and its JPA entities. */
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, imports = Money.class)
interface PaymentEntityMapper {

    @Mapping(target = "amountMinor", source = "amount.amountMinor")
    @Mapping(target = "currency", source = "amount.currency")
    @Mapping(target = "version", ignore = true)
    PaymentEntity toEntity(Payment payment);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "payment", ignore = true)
    PaymentAttemptEntity toEntity(PaymentAttempt attempt);

    /** Sets the back reference that the attempts table needs (payment_id). */
    @AfterMapping
    default void linkAttempts(@MappingTarget PaymentEntity entity) {
        entity.getAttempts().forEach(attempt -> attempt.setPayment(entity));
    }

    @Mapping(target = "amount", expression = "java(new Money(entity.getAmountMinor(), entity.getCurrency()))")
    Payment toDomain(PaymentEntity entity);

    PaymentAttempt toDomain(PaymentAttemptEntity entity);

    /** Copies the fields that can change after creation (status, reasons, updatedAt) to a loaded entity. */
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "bookingId", ignore = true)
    @Mapping(target = "userId", ignore = true)
    @Mapping(target = "amountMinor", ignore = true)
    @Mapping(target = "currency", ignore = true)
    @Mapping(target = "createdAt", ignore = true)
    @Mapping(target = "version", ignore = true)
    @Mapping(target = "attempts", ignore = true)
    void updateEntity(Payment payment, @MappingTarget PaymentEntity entity);
}

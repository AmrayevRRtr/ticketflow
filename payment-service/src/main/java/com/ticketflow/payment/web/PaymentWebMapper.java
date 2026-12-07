package com.ticketflow.payment.web;

import com.ticketflow.payment.domain.Payment;
import com.ticketflow.payment.domain.PaymentAttempt;
import com.ticketflow.payment.domain.StatusTotal;
import com.ticketflow.payment.web.PaymentDtos.AttemptResponse;
import com.ticketflow.payment.web.PaymentDtos.PaymentResponse;
import com.ticketflow.payment.web.PaymentDtos.StatusTotalResponse;
import java.util.List;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;

/** MapStruct mapper from domain objects to API responses. */
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING)
interface PaymentWebMapper {

    @Mapping(target = "amountMinor", source = "amount.amountMinor")
    @Mapping(target = "currency", source = "amount.currency")
    @Mapping(target = "attemptCount", expression = "java(payment.getAttempts().size())")
    PaymentResponse toResponse(Payment payment);

    AttemptResponse toResponse(PaymentAttempt attempt);

    List<AttemptResponse> toAttemptResponses(List<PaymentAttempt> attempts);

    StatusTotalResponse toResponse(StatusTotal total);

    List<StatusTotalResponse> toTotalResponses(List<StatusTotal> totals);
}

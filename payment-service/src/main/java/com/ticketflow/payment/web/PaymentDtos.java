package com.ticketflow.payment.web;

import com.ticketflow.payment.domain.FailureReason;
import com.ticketflow.payment.domain.PaymentStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;

/** Request and response bodies of the payment API. */
public final class PaymentDtos {

    private PaymentDtos() {
    }

    public record PaymentResponse(UUID id, UUID bookingId, UUID userId, long amountMinor, String currency,
                                  PaymentStatus status, int attemptCount, FailureReason failureReason,
                                  String refundReason, Instant createdAt, Instant updatedAt) {
    }

    public record AttemptResponse(int number, boolean approved, FailureReason failureReason, Instant attemptedAt) {
    }

    public record StatusTotalResponse(PaymentStatus status, String currency, long count, long totalMinor) {
    }

    public record RefundRequest(@NotBlank @Size(max = 255) String reason) {
    }

    public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {
        static <T> PageResponse<T> from(Page<T> source) {
            return new PageResponse<>(source.getContent(), source.getNumber(), source.getSize(),
                    source.getTotalElements(), source.getTotalPages());
        }
    }
}

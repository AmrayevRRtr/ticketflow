package com.ticketflow.booking.web;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.ticketflow.booking.domain.BookingStatus;
import com.ticketflow.booking.domain.CancelReason;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;

/** Request and response bodies of the booking API. */
public final class BookingDtos {

    private BookingDtos() {
    }

    public record CreateBookingRequest(
            @NotNull UUID showId,
            @NotNull @Size(min = 1, max = 6) List<@NotNull UUID> seatIds,
            @NotBlank @Size(max = 64) @Schema(example = "tok_ok") String paymentToken) {

        /** Bean Validation calls this "property"; a seat listed twice gives 400 with field seatIdsUnique. */
        @JsonIgnore
        @AssertTrue(message = "seatIds must not contain the same seat twice")
        public boolean isSeatIdsUnique() {
            return seatIds == null || new HashSet<>(seatIds).size() == seatIds.size();
        }
    }

    /** refundEligible is true only after a user cancellation early enough for a refund (contract v1.5). */
    public record BookingResponse(UUID id, UUID userId, UUID showId, BookingStatus status, CancelReason cancelReason,
                                  boolean refundEligible, long totalMinor, String currency, int seatCount, Instant showStartsAt,
                                  Instant createdAt, Instant updatedAt) {
    }

    public record BookingSummaryResponse(UUID id, UUID userId, UUID showId, BookingStatus status, long totalMinor,
                                         String currency, Instant showStartsAt, Instant createdAt) {
    }

    public record BookingItemResponse(UUID seatId, String label, long priceMinor, String currency) {
    }

    public record StatusCountResponse(BookingStatus status, long count) {
    }

    public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {
        static <T> PageResponse<T> from(Page<T> source) {
            return new PageResponse<>(source.getContent(), source.getNumber(), source.getSize(),
                    source.getTotalElements(), source.getTotalPages());
        }
    }
}

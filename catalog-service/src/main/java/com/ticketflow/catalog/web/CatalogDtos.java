package com.ticketflow.catalog.web;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.ticketflow.catalog.domain.SeatStatus;
import com.ticketflow.catalog.domain.ShowStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.data.domain.Page;

/** Request and response bodies of the catalog API. */
public final class CatalogDtos {

    private CatalogDtos() {
    }

    public record WriteShowRequest(
            @NotBlank @Size(max = 200) @Schema(example = "Almaty Jazz Night") String title,
            @NotBlank @Size(max = 100) @Schema(example = "Almaty") String city,
            @NotNull @Schema(example = "2027-02-13T14:00:00Z") Instant startsAt) {
    }

    public record GenerateSeatsRequest(
            @NotNull @Min(1) @Max(50) @Schema(example = "3") Integer rows,
            @NotNull @Min(1) @Max(50) @Schema(example = "4") Integer seatsPerRow,
            @NotNull @Positive @Schema(example = "40000") Long priceMinor,
            @Schema(example = "KZT", defaultValue = "KZT") String currency) {

        @AssertTrue(message = "currency must be an ISO 4217 currency code")
        @JsonIgnore
        public boolean isCurrencySupported() {
            if (currency == null) {
                return true;
            }
            try {
                Currency.getInstance(currency.toUpperCase(Locale.ROOT));
                return true;
            } catch (IllegalArgumentException exception) {
                return false;
            }
        }
    }

    public record ShowResponse(UUID id, UUID ownerId, String title, String city, Instant startsAt, ShowStatus status) {
    }

    public record SeatResponse(UUID id, UUID showId, int rowNumber, int seatNumber, String label,
                               long priceMinor, String currency, SeatStatus status) {
    }

    public record QuotedSeatResponse(UUID seatId, String label, long priceMinor, SeatStatus status) {
    }

    public record QuoteResponse(UUID showId, ShowStatus status, Instant startsAt, String currency, long totalMinor,
                                List<QuotedSeatResponse> seats) {
    }

    public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {
        static <T> PageResponse<T> from(Page<T> source) {
            return new PageResponse<>(source.getContent(), source.getNumber(), source.getSize(),
                    source.getTotalElements(), source.getTotalPages());
        }
    }
}

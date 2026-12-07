package com.ticketflow.payment.web;

import com.ticketflow.common.security.CurrentUser;
import com.ticketflow.payment.application.PaymentService;
import com.ticketflow.payment.domain.PaymentStatus;
import com.ticketflow.payment.web.PaymentDtos.AttemptResponse;
import com.ticketflow.payment.web.PaymentDtos.PageResponse;
import com.ticketflow.payment.web.PaymentDtos.PaymentResponse;
import com.ticketflow.payment.web.PaymentDtos.RefundRequest;
import com.ticketflow.payment.web.PaymentDtos.StatusTotalResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** The six payment endpoints of contract section 4. Payments are created only from Kafka events. */
@RestController
@RequestMapping("/api/v1/payments")
@Tag(name = "Payments")
@SecurityRequirement(name = "bearerAuth")
@ApiResponse(responseCode = "401", description = "Missing or invalid token")
public class PaymentController {

    private static final String ANY_ROLE = "hasAnyRole('ATTENDEE', 'ORGANISER', 'ADMIN')";

    private final PaymentService payments;
    private final PaymentWebMapper mapper;

    public PaymentController(PaymentService payments, PaymentWebMapper mapper) {
        this.payments = payments;
        this.mapper = mapper;
    }

    @GetMapping("/{id}")
    @PreAuthorize(ANY_ROLE)
    @Operation(summary = "Get a payment (owner or ADMIN)")
    @ApiResponse(responseCode = "200", description = "The payment")
    @ApiResponse(responseCode = "403", description = "Payment of another user")
    @ApiResponse(responseCode = "404", description = "Unknown payment")
    public PaymentResponse get(@PathVariable UUID id, Authentication actor) {
        return mapper.toResponse(payments.get(id, CurrentUser.from(actor)));
    }

    @GetMapping("/by-booking/{bookingId}")
    @PreAuthorize(ANY_ROLE)
    @Operation(summary = "Get the payment of a booking (owner or ADMIN)")
    @ApiResponse(responseCode = "200", description = "The payment")
    @ApiResponse(responseCode = "403", description = "Payment of another user")
    @ApiResponse(responseCode = "404", description = "The booking has no payment")
    public PaymentResponse getByBooking(@PathVariable UUID bookingId, Authentication actor) {
        return mapper.toResponse(payments.getByBooking(bookingId, CurrentUser.from(actor)));
    }

    @GetMapping
    @PreAuthorize(ANY_ROLE)
    @Operation(summary = "Search payments by status and creation time, newest first (own payments; ADMIN sees all)")
    @ApiResponse(responseCode = "200", description = "One page of payments")
    @ApiResponse(responseCode = "400", description = "Invalid filter or paging")
    public PageResponse<PaymentResponse> search(
            Authentication actor,
            @RequestParam(required = false) PaymentStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        if (from != null && to != null && !from.isBefore(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from must be before to");
        }
        Sort newestFirst = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"));
        var result = payments.search(CurrentUser.from(actor), status, from, to, PageRequest.of(page, size, newestFirst));
        return PageResponse.from(result.map(mapper::toResponse));
    }

    @GetMapping("/{id}/attempts")
    @PreAuthorize(ANY_ROLE)
    @Operation(summary = "List the provider attempts of a payment (owner or ADMIN)")
    @ApiResponse(responseCode = "200", description = "Attempts in order")
    @ApiResponse(responseCode = "403", description = "Payment of another user")
    @ApiResponse(responseCode = "404", description = "Unknown payment")
    public List<AttemptResponse> attempts(@PathVariable UUID id, Authentication actor) {
        return mapper.toAttemptResponses(payments.attempts(id, CurrentUser.from(actor)));
    }

    @PostMapping("/{id}/refund")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Refund a succeeded payment (ADMIN)")
    @ApiResponse(responseCode = "200", description = "The refunded payment")
    @ApiResponse(responseCode = "400", description = "Missing reason")
    @ApiResponse(responseCode = "403", description = "Not an ADMIN")
    @ApiResponse(responseCode = "404", description = "Unknown payment")
    @ApiResponse(responseCode = "409", description = "Payment is not SUCCEEDED or already refunded")
    public PaymentResponse refund(@PathVariable UUID id, @Valid @RequestBody RefundRequest request) {
        return mapper.toResponse(payments.refund(id, request.reason()));
    }

    @GetMapping("/stats")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Count and sum payments per status and currency (ADMIN)")
    @ApiResponse(responseCode = "200", description = "Totals per status")
    @ApiResponse(responseCode = "403", description = "Not an ADMIN")
    public List<StatusTotalResponse> stats() {
        return mapper.toTotalResponses(payments.stats());
    }
}

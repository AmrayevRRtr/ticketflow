package com.ticketflow.booking.web;

import com.ticketflow.booking.application.BookingService;
import com.ticketflow.booking.domain.Booking;
import com.ticketflow.booking.domain.BookingStatus;
import com.ticketflow.booking.web.BookingDtos.BookingItemResponse;
import com.ticketflow.booking.web.BookingDtos.BookingResponse;
import com.ticketflow.booking.web.BookingDtos.BookingSummaryResponse;
import com.ticketflow.booking.web.BookingDtos.CreateBookingRequest;
import com.ticketflow.booking.web.BookingDtos.PageResponse;
import com.ticketflow.booking.web.BookingDtos.StatusCountResponse;
import com.ticketflow.common.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

/** The six booking endpoints of contract section 4. Ownership is checked in BookingService. */
@RestController
@RequestMapping("/api/v1/bookings")
@Tag(name = "Bookings")
@SecurityRequirement(name = "bearerAuth")
@ApiResponse(responseCode = "401", description = "Missing or invalid token")
public class BookingController {

    private static final String ANY_ROLE = "hasAnyRole('ATTENDEE', 'ORGANISER', 'ADMIN')";

    private final BookingService bookings;
    private final BookingWebMapper mapper;

    public BookingController(BookingService bookings, BookingWebMapper mapper) {
        this.bookings = bookings;
        this.mapper = mapper;
    }

    @PostMapping
    @PreAuthorize("hasRole('ATTENDEE')")
    @Operation(summary = "Book 1 to 6 seats of a show (ATTENDEE); the booking starts PENDING")
    @ApiResponse(responseCode = "201", description = "Created; Location points to the booking")
    @ApiResponse(responseCode = "400", description = "Invalid request (seat count, duplicate seat, blank token)")
    @ApiResponse(responseCode = "403", description = "Not an ATTENDEE")
    @ApiResponse(responseCode = "409", description = "Show not PUBLISHED, already started or a seat not AVAILABLE")
    @ApiResponse(responseCode = "503", description = "Catalog unavailable; see Retry-After")
    public ResponseEntity<BookingResponse> create(@Valid @RequestBody CreateBookingRequest request,
                                                  Authentication actor) {
        Booking booking = bookings.create(mapper.toCommand(request), CurrentUser.from(actor));
        return ResponseEntity.created(URI.create("/api/v1/bookings/" + booking.getId()))
                .body(mapper.toResponse(booking));
    }

    @GetMapping("/{id}")
    @PreAuthorize(ANY_ROLE)
    @Operation(summary = "Get a booking (owner or ADMIN)")
    @ApiResponse(responseCode = "200", description = "The booking")
    @ApiResponse(responseCode = "403", description = "Booking of another user")
    @ApiResponse(responseCode = "404", description = "Unknown booking")
    public BookingResponse get(@PathVariable UUID id, Authentication actor) {
        return mapper.toResponse(bookings.get(id, CurrentUser.from(actor)));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ATTENDEE', 'ADMIN')")
    @Operation(summary = "Search bookings by status, show and creation time, newest first "
            + "(ATTENDEE sees own, ADMIN all); items are not included")
    @ApiResponse(responseCode = "200", description = "One page of booking summaries")
    @ApiResponse(responseCode = "400", description = "Invalid filter or paging")
    @ApiResponse(responseCode = "403", description = "Neither ATTENDEE nor ADMIN")
    public PageResponse<BookingSummaryResponse> search(
            Authentication actor,
            @RequestParam(required = false) BookingStatus status,
            @RequestParam(required = false) UUID showId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        if (from != null && to != null && !from.isBefore(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from must be before to");
        }
        Sort newestFirst = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"));
        var result = bookings.search(CurrentUser.from(actor), status, showId, from, to,
                PageRequest.of(page, size, newestFirst));
        return PageResponse.from(result.map(mapper::toResponse));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize(ANY_ROLE)
    @Operation(summary = "Cancel a CONFIRMED booking before the show starts (owner or ADMIN). The seats are "
            + "released; refundEligible is true when the show starts in at least booking.refund-window-hours")
    @ApiResponse(responseCode = "200", description = "The cancelled booking with refundEligible")
    @ApiResponse(responseCode = "403", description = "Booking of another user")
    @ApiResponse(responseCode = "404", description = "Unknown booking")
    @ApiResponse(responseCode = "409", description = "Not CONFIRMED or the show has started")
    public BookingResponse cancel(@PathVariable UUID id, Authentication actor) {
        return mapper.toResponse(bookings.cancel(id, CurrentUser.from(actor)));
    }

    @GetMapping("/{id}/items")
    @PreAuthorize(ANY_ROLE)
    @Operation(summary = "List the seats of a booking (owner or ADMIN)")
    @ApiResponse(responseCode = "200", description = "The booked seats with prices")
    @ApiResponse(responseCode = "403", description = "Booking of another user")
    @ApiResponse(responseCode = "404", description = "Unknown booking")
    public List<BookingItemResponse> items(@PathVariable UUID id, Authentication actor) {
        return mapper.toItemResponses(bookings.items(id, CurrentUser.from(actor)));
    }

    @GetMapping("/stats")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Count bookings per status (ADMIN)")
    @ApiResponse(responseCode = "200", description = "One count per status")
    @ApiResponse(responseCode = "403", description = "Not an ADMIN")
    public List<StatusCountResponse> stats() {
        return mapper.toCountResponses(bookings.stats());
    }
}

package com.ticketflow.catalog.web;

import com.ticketflow.catalog.application.CatalogService;
import com.ticketflow.catalog.domain.SeatStatus;
import com.ticketflow.catalog.domain.ShowStatus;
import com.ticketflow.catalog.web.CatalogDtos.GenerateSeatsRequest;
import com.ticketflow.catalog.web.CatalogDtos.PageResponse;
import com.ticketflow.catalog.web.CatalogDtos.QuoteResponse;
import com.ticketflow.catalog.web.CatalogDtos.SeatResponse;
import com.ticketflow.catalog.web.CatalogDtos.ShowResponse;
import com.ticketflow.catalog.web.CatalogDtos.WriteShowRequest;
import com.ticketflow.common.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Show, seat and quote endpoints. CatalogService checks ownership for writes. */
@RestController
@RequestMapping(CatalogController.SHOWS)
@Tag(name = "Catalog")
@SecurityRequirement(name = "bearerAuth")
@ApiResponse(responseCode = "401", description = "Missing or invalid token")
public class CatalogController {

    static final String SHOWS = "/api/v1/shows";

    private static final String ANY_ROLE = "hasAnyRole('ATTENDEE', 'ORGANISER', 'ADMIN')";
    private static final String ORGANISER_OR_ADMIN = "hasAnyRole('ORGANISER', 'ADMIN')";
    private static final Sort SHOW_ORDER = Sort.by("startsAt", "id");

    private final CatalogService catalog;
    private final CatalogWebMapper mapper;

    public CatalogController(CatalogService catalog, CatalogWebMapper mapper) {
        this.catalog = catalog;
        this.mapper = mapper;
    }

    @GetMapping
    @PreAuthorize(ANY_ROLE)
    @Operation(summary = "Search shows by title, city, status and start time")
    @ApiResponse(responseCode = "200", description = "A page of show summaries ordered by start time")
    @ApiResponse(responseCode = "400", description = "Invalid filter or page")
    public PageResponse<ShowResponse> search(
            @RequestParam(required = false) @Size(max = 200) String title,
            @RequestParam(required = false) @Size(max = 100) String city,
            @RequestParam(required = false) ShowStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        var shows = catalog.search(title, city, status, from, to, PageRequest.of(page, size, SHOW_ORDER));
        return PageResponse.from(shows.map(mapper::toResponse));
    }

    @GetMapping("/{id}")
    @PreAuthorize(ANY_ROLE)
    @Operation(summary = "Get show details")
    @ApiResponse(responseCode = "200", description = "The show")
    @ApiResponse(responseCode = "404", description = "Unknown show")
    public ShowResponse get(@PathVariable UUID id) {
        return mapper.toResponse(catalog.get(id));
    }

    @PostMapping
    @PreAuthorize(ORGANISER_OR_ADMIN)
    @Operation(summary = "Create a draft show owned by the authenticated user")
    @ApiResponse(responseCode = "201", description = "Draft show created with a Location header")
    @ApiResponse(responseCode = "400", description = "Invalid show details")
    @ApiResponse(responseCode = "403", description = "Not an ORGANISER or ADMIN")
    public ResponseEntity<ShowResponse> create(@Valid @RequestBody WriteShowRequest request, Authentication actor) {
        var show = catalog.create(request.title(), request.city(), request.startsAt(), CurrentUser.from(actor));
        return ResponseEntity.created(URI.create(SHOWS + "/" + show.id())).body(mapper.toResponse(show));
    }

    @PutMapping("/{id}")
    @PreAuthorize(ORGANISER_OR_ADMIN)
    @Operation(summary = "Update show details as the owner or an admin")
    @ApiResponse(responseCode = "200", description = "The updated show")
    @ApiResponse(responseCode = "400", description = "Invalid show details")
    @ApiResponse(responseCode = "403", description = "Not the owner or an ADMIN")
    @ApiResponse(responseCode = "404", description = "Unknown show")
    public ShowResponse update(@PathVariable UUID id, @Valid @RequestBody WriteShowRequest request,
                               Authentication actor) {
        return mapper.toResponse(catalog.update(id, request.title(), request.city(), request.startsAt(),
                CurrentUser.from(actor)));
    }

    @PostMapping("/{id}/seats")
    @PreAuthorize(ORGANISER_OR_ADMIN)
    @Operation(summary = "Generate a priced seat map with up to 50 rows and 50 seats per row")
    @ApiResponse(responseCode = "201", description = "Seat map created with a Location header")
    @ApiResponse(responseCode = "400", description = "Invalid dimensions, price or currency")
    @ApiResponse(responseCode = "403", description = "Not the owner or an ADMIN")
    @ApiResponse(responseCode = "404", description = "Unknown show")
    @ApiResponse(responseCode = "409", description = "A seat map already exists")
    public ResponseEntity<List<SeatResponse>> generateSeats(@PathVariable UUID id,
            @Valid @RequestBody GenerateSeatsRequest request, Authentication actor) {
        var seats = catalog.generateSeats(id, request.rows(), request.seatsPerRow(),
                mapper.toPrice(request), CurrentUser.from(actor));
        return ResponseEntity.created(URI.create(SHOWS + "/" + id + "/seats")).body(mapper.toResponses(seats));
    }

    @GetMapping("/{id}/seats")
    @PreAuthorize(ANY_ROLE)
    @Operation(summary = "List a show's seats, optionally filtered by availability status")
    @ApiResponse(responseCode = "200", description = "The selected seats with their prices")
    @ApiResponse(responseCode = "404", description = "Unknown show")
    public List<SeatResponse> seats(@PathVariable UUID id, @RequestParam(required = false) SeatStatus status) {
        return mapper.toResponses(catalog.seats(id, status));
    }

    @PostMapping("/{id}/publish")
    @PreAuthorize(ORGANISER_OR_ADMIN)
    @Operation(summary = "Publish a draft show as the owner or an admin")
    @ApiResponse(responseCode = "200", description = "The published show")
    @ApiResponse(responseCode = "403", description = "Not the owner or an ADMIN")
    @ApiResponse(responseCode = "404", description = "Unknown show")
    @ApiResponse(responseCode = "409", description = "Show is not a draft, has no seats or has already started")
    public ShowResponse publish(@PathVariable UUID id, Authentication actor) {
        return mapper.toResponse(catalog.publish(id, CurrentUser.from(actor)));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(ORGANISER_OR_ADMIN)
    @Operation(summary = "Delete a show as the owner or an admin")
    @ApiResponse(responseCode = "204", description = "The show was deleted")
    @ApiResponse(responseCode = "403", description = "Not the owner or an ADMIN")
    @ApiResponse(responseCode = "404", description = "Unknown show")
    @ApiResponse(responseCode = "409", description = "At least one seat has been sold")
    public void delete(@PathVariable UUID id, Authentication actor) {
        catalog.delete(id, CurrentUser.from(actor));
    }

    @GetMapping("/{id}/quote")
    @PreAuthorize(ANY_ROLE)
    @Operation(summary = "Quote the prices and statuses of the requested seats")
    @ApiResponse(responseCode = "200", description = "The seat quote")
    @ApiResponse(responseCode = "400", description = "Missing, invalid or duplicate seat IDs")
    @ApiResponse(responseCode = "404", description = "Unknown show or requested seat")
    public QuoteResponse quote(@PathVariable UUID id, @RequestParam @NotEmpty List<@NotNull UUID> seatIds) {
        return mapper.toResponse(catalog.quote(id, seatIds));
    }
}

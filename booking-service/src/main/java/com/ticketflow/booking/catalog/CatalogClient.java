package com.ticketflow.booking.catalog;

import com.ticketflow.booking.application.ShowQuote;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

/** Spring generates the implementation on a RestClient; the quote JSON maps field by field to ShowQuote. */
@HttpExchange("/api/v1/shows")
public interface CatalogClient {

    @GetExchange("/{showId}/quote")
    ShowQuote quote(@PathVariable UUID showId, @RequestParam List<UUID> seatIds);
}

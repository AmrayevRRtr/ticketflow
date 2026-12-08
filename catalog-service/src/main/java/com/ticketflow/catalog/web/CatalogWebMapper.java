package com.ticketflow.catalog.web;

import com.ticketflow.catalog.application.CatalogQuote;
import com.ticketflow.catalog.domain.Money;
import com.ticketflow.catalog.domain.Seat;
import com.ticketflow.catalog.domain.Show;
import com.ticketflow.catalog.web.CatalogDtos.GenerateSeatsRequest;
import com.ticketflow.catalog.web.CatalogDtos.QuotedSeatResponse;
import com.ticketflow.catalog.web.CatalogDtos.QuoteResponse;
import com.ticketflow.catalog.web.CatalogDtos.SeatResponse;
import com.ticketflow.catalog.web.CatalogDtos.ShowResponse;
import java.util.List;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;

/** Maps API bodies to domain values and domain values back to public API bodies. */
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING)
interface CatalogWebMapper {

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "amountMinor", source = "priceMinor")
    @Mapping(target = "currency", source = "currency")
    Money toPrice(GenerateSeatsRequest request);

    ShowResponse toResponse(Show show);

    @Mapping(target = "label", expression = "java(seat.label())")
    @Mapping(target = "priceMinor", source = "price.amountMinor")
    @Mapping(target = "currency", source = "price.currency")
    SeatResponse toResponse(Seat seat);

    List<SeatResponse> toResponses(List<Seat> seats);

    @Mapping(target = "seatId", source = "id")
    @Mapping(target = "label", expression = "java(seat.label())")
    @Mapping(target = "priceMinor", source = "price.amountMinor")
    QuotedSeatResponse toQuotedSeat(Seat seat);

    QuoteResponse toResponse(CatalogQuote quote);
}

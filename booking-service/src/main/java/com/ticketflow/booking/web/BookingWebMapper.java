package com.ticketflow.booking.web;

import com.ticketflow.booking.application.CreateBookingCommand;
import com.ticketflow.booking.domain.Booking;
import com.ticketflow.booking.domain.BookingItem;
import com.ticketflow.booking.domain.BookingSummary;
import com.ticketflow.booking.domain.StatusCount;
import com.ticketflow.booking.web.BookingDtos.BookingItemResponse;
import com.ticketflow.booking.web.BookingDtos.BookingResponse;
import com.ticketflow.booking.web.BookingDtos.BookingSummaryResponse;
import com.ticketflow.booking.web.BookingDtos.CreateBookingRequest;
import com.ticketflow.booking.web.BookingDtos.StatusCountResponse;
import java.util.List;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;

/** MapStruct mapper between API bodies and application/domain objects. */
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING)
interface BookingWebMapper {

    CreateBookingCommand toCommand(CreateBookingRequest request);

    @Mapping(target = "totalMinor", source = "total.amountMinor")
    @Mapping(target = "currency", source = "total.currency")
    @Mapping(target = "seatCount", expression = "java(booking.getItems().size())")
    BookingResponse toResponse(Booking booking);

    BookingSummaryResponse toResponse(BookingSummary summary);

    @Mapping(target = "priceMinor", source = "price.amountMinor")
    @Mapping(target = "currency", source = "price.currency")
    BookingItemResponse toResponse(BookingItem item);

    List<BookingItemResponse> toItemResponses(List<BookingItem> items);

    List<StatusCountResponse> toCountResponses(List<StatusCount> counts);
}

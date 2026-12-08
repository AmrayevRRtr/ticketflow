package com.ticketflow.booking.persistence;

import com.ticketflow.booking.domain.Booking;
import com.ticketflow.booking.domain.BookingItem;
import com.ticketflow.booking.domain.Money;
import org.mapstruct.AfterMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.MappingTarget;

/** MapStruct mapper between the Booking aggregate and its JPA entities. */
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, imports = Money.class)
interface BookingEntityMapper {

    @Mapping(target = "totalMinor", source = "total.amountMinor")
    @Mapping(target = "currency", source = "total.currency")
    @Mapping(target = "version", ignore = true)
    BookingEntity toEntity(Booking booking);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "booking", ignore = true)
    @Mapping(target = "priceMinor", source = "price.amountMinor")
    @Mapping(target = "currency", source = "price.currency")
    BookingItemEntity toEntity(BookingItem item);

    /** Sets the back reference that booking_items.booking_id needs. */
    @AfterMapping
    default void linkItems(@MappingTarget BookingEntity entity) {
        entity.getItems().forEach(item -> item.setBooking(entity));
    }

    @Mapping(target = "total", expression = "java(new Money(entity.getTotalMinor(), entity.getCurrency()))")
    Booking toDomain(BookingEntity entity);

    @Mapping(target = "price", expression = "java(new Money(entity.getPriceMinor(), entity.getCurrency()))")
    BookingItem toDomain(BookingItemEntity entity);

    /** Copies the fields that can change after creation (status, reason, refundEligible, updatedAt) to a loaded entity. */
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "userId", ignore = true)
    @Mapping(target = "showId", ignore = true)
    @Mapping(target = "showStartsAt", ignore = true)
    @Mapping(target = "totalMinor", ignore = true)
    @Mapping(target = "currency", ignore = true)
    @Mapping(target = "createdAt", ignore = true)
    @Mapping(target = "version", ignore = true)
    @Mapping(target = "items", ignore = true)
    void updateEntity(Booking booking, @MappingTarget BookingEntity entity);
}

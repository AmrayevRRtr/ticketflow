package com.ticketflow.catalog.persistence;

import com.ticketflow.catalog.domain.Money;
import com.ticketflow.catalog.domain.Seat;
import com.ticketflow.catalog.domain.Show;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.MappingTarget;

@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, imports = Money.class)
interface CatalogEntityMapper {

    ShowEntity toEntity(Show show);

    Show toDomain(ShowEntity entity);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "title", source = "title")
    @Mapping(target = "city", source = "city")
    @Mapping(target = "startsAt", source = "startsAt")
    @Mapping(target = "status", source = "status")
    void updateShow(Show show, @MappingTarget ShowEntity entity);

    @Mapping(target = "id", source = "seat.id")
    @Mapping(target = "show", source = "show")
    @Mapping(target = "priceMinor", source = "seat.price.amountMinor")
    @Mapping(target = "currency", source = "seat.price.currency")
    @Mapping(target = "status", source = "seat.status")
    SeatEntity toEntity(Seat seat, ShowEntity show);

    // MapStruct identifies these fluent domain methods as writable properties.
    @Mapping(target = "hold", ignore = true)
    @Mapping(target = "sell", ignore = true)
    @Mapping(target = "release", ignore = true)
    @Mapping(target = "releaseSold", ignore = true)
    @Mapping(target = "price", expression = "java(new Money(entity.getPriceMinor(), entity.getCurrency()))")
    Seat toDomain(SeatEntity entity);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "status", source = "status")
    @Mapping(target = "bookingId", source = "bookingId")
    void updateSeat(Seat seat, @MappingTarget SeatEntity entity);
}

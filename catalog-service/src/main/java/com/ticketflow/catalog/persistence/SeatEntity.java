package com.ticketflow.catalog.persistence;

import com.ticketflow.catalog.domain.SeatStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.util.UUID;

@Entity
@Table(name = "seats")
class SeatEntity {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "show_id", nullable = false, updatable = false)
    private ShowEntity show;

    // Read the foreign key without initializing the Show association.
    @Column(name = "show_id", insertable = false, updatable = false)
    private UUID showId;

    @Column(name = "row_number", nullable = false, updatable = false)
    private int rowNumber;

    @Column(name = "seat_number", nullable = false, updatable = false)
    private int seatNumber;

    @Column(name = "price_minor", nullable = false, updatable = false)
    private long priceMinor;

    @Column(nullable = false, length = 3, updatable = false)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private SeatStatus status;

    @Column(name = "booking_id")
    private UUID bookingId;

    @Version
    @Column(nullable = false)
    private long version;

    protected SeatEntity() {
    }

    public SeatEntity(UUID id, ShowEntity show, UUID showId, int rowNumber, int seatNumber, long priceMinor,
                      String currency, SeatStatus status, UUID bookingId) {
        this.id = id;
        this.show = show;
        this.showId = showId;
        this.rowNumber = rowNumber;
        this.seatNumber = seatNumber;
        this.priceMinor = priceMinor;
        this.currency = currency;
        this.status = status;
        this.bookingId = bookingId;
    }

    public UUID getId() {
        return id;
    }

    public UUID getShowId() {
        return showId;
    }

    public int getRowNumber() {
        return rowNumber;
    }

    public int getSeatNumber() {
        return seatNumber;
    }

    public long getPriceMinor() {
        return priceMinor;
    }

    public String getCurrency() {
        return currency;
    }

    public SeatStatus getStatus() {
        return status;
    }

    public void setStatus(SeatStatus status) {
        this.status = status;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    public void setBookingId(UUID bookingId) {
        this.bookingId = bookingId;
    }
}

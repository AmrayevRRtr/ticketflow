package com.ticketflow.booking.persistence;

import com.ticketflow.booking.domain.BookingStatus;
import com.ticketflow.booking.domain.CancelReason;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Table bookings. Used only inside the persistence package; BookingStore returns domain objects. */
@Entity
@Table(name = "bookings")
public class BookingEntity {

    @Id
    private UUID id;
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;
    @Column(name = "show_id", nullable = false, updatable = false)
    private UUID showId;
    @Column(name = "show_starts_at", nullable = false, updatable = false)
    private Instant showStartsAt;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BookingStatus status;
    @Enumerated(EnumType.STRING)
    @Column(name = "cancel_reason")
    private CancelReason cancelReason;
    @Column(name = "refund_eligible", nullable = false)
    private boolean refundEligible;
    @Column(name = "total_minor", nullable = false, updatable = false)
    private long totalMinor;
    @Column(nullable = false, updatable = false)
    private String currency;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    /** Optimistic locking: an update with a stale version fails instead of overwriting. */
    @Version
    private Long version;
    @OneToMany(mappedBy = "booking", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<BookingItemEntity> items = new ArrayList<>();

    protected BookingEntity() {
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getUserId() {
        return userId;
    }

    public void setUserId(UUID userId) {
        this.userId = userId;
    }

    public UUID getShowId() {
        return showId;
    }

    public void setShowId(UUID showId) {
        this.showId = showId;
    }

    public Instant getShowStartsAt() {
        return showStartsAt;
    }

    public void setShowStartsAt(Instant showStartsAt) {
        this.showStartsAt = showStartsAt;
    }

    public BookingStatus getStatus() {
        return status;
    }

    public void setStatus(BookingStatus status) {
        this.status = status;
    }

    public CancelReason getCancelReason() {
        return cancelReason;
    }

    public void setCancelReason(CancelReason cancelReason) {
        this.cancelReason = cancelReason;
    }

    public boolean isRefundEligible() {
        return refundEligible;
    }

    public void setRefundEligible(boolean refundEligible) {
        this.refundEligible = refundEligible;
    }

    public long getTotalMinor() {
        return totalMinor;
    }

    public void setTotalMinor(long totalMinor) {
        this.totalMinor = totalMinor;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Long getVersion() {
        return version;
    }

    public List<BookingItemEntity> getItems() {
        return items;
    }

    public void setItems(List<BookingItemEntity> items) {
        this.items = items;
    }
}

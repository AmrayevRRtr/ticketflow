package com.ticketflow.payment.persistence;

import com.ticketflow.payment.domain.Payment;
import com.ticketflow.payment.domain.PaymentStatus;
import com.ticketflow.payment.domain.StatusTotal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

/** The only public class of the persistence package: it takes and returns domain objects, never entities. */
@Repository
public class PaymentStore {

    private final PaymentRepository payments;
    private final PaymentEntityMapper mapper;

    PaymentStore(PaymentRepository payments, PaymentEntityMapper mapper) {
        this.payments = payments;
        this.mapper = mapper;
    }

    public void insert(Payment payment) {
        payments.saveAndFlush(mapper.toEntity(payment));
    }

    /** Saves a changed status. The @Version column rejects concurrent updates. */
    public void update(Payment payment) {
        PaymentEntity entity = payments.findById(payment.getId()).orElseThrow();
        mapper.updateEntity(payment, entity);
    }

    public Optional<Payment> findById(UUID id) {
        return payments.findWithAttemptsById(id).map(mapper::toDomain);
    }

    public Optional<Payment> findByBookingId(UUID bookingId) {
        return payments.findWithAttemptsByBookingId(bookingId).map(mapper::toDomain);
    }

    /** Paged search in two queries (ids, then payments with attempts) plus the count query. */
    public Page<Payment> search(UUID userId, PaymentStatus status, Instant from, Instant to, Pageable pageable) {
        Page<UUID> ids = payments.findIds(userId, status, from, to, pageable);
        if (ids.isEmpty()) {
            return new PageImpl<>(List.of(), pageable, ids.getTotalElements());
        }
        Map<UUID, Payment> loaded = payments.findWithAttempts(ids.getContent()).stream()
                .map(mapper::toDomain)
                .collect(Collectors.toMap(Payment::getId, Function.identity()));
        return ids.map(loaded::get);
    }

    public List<StatusTotal> totals() {
        return payments.totals();
    }
}

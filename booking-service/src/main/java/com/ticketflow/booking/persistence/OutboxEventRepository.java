package com.ticketflow.booking.persistence;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface OutboxEventRepository extends JpaRepository<OutboxEventEntity, UUID> {

    /**
     * Locks the oldest unpublished rows until the end of the transaction. SKIP LOCKED makes a second
     * relay (another instance) take other rows instead of waiting or sending the same ones.
     */
    @Query(value = """
            select * from outbox_events
            where published_at is null
            order by created_at
            limit :limit
            for update skip locked""", nativeQuery = true)
    List<OutboxEventEntity> lockUnpublished(@Param("limit") int limit);

    @Modifying
    @Query("update OutboxEventEntity e set e.publishedAt = :publishedAt where e.id in :ids")
    void markPublished(@Param("ids") List<UUID> ids, @Param("publishedAt") Instant publishedAt);
}

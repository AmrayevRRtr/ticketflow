package com.ticketflow.catalog.persistence;

import com.ticketflow.catalog.domain.SeatStatus;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface SeatRepository extends JpaRepository<SeatEntity, UUID> {

    List<SeatEntity> findByShowIdOrderByRowNumberAscSeatNumberAsc(UUID showId);

    List<SeatEntity> findByShowIdAndStatusOrderByRowNumberAscSeatNumberAsc(UUID showId, SeatStatus status);

    List<SeatEntity> findByShowIdAndIdIn(UUID showId, Collection<UUID> ids);

    boolean existsByShowId(UUID showId);

    boolean existsByShowIdAndStatus(UUID showId, SeatStatus status);
}

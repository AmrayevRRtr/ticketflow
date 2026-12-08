package com.ticketflow.catalog.persistence;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface ShowRepository extends JpaRepository<ShowEntity, UUID>, JpaSpecificationExecutor<ShowEntity> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ShowEntity s where s.id = :id")
    Optional<ShowEntity> lockById(UUID id);
}

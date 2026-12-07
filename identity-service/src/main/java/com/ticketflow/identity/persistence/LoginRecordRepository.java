package com.ticketflow.identity.persistence;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

interface LoginRecordRepository extends JpaRepository<LoginRecordEntity, UUID> {
    Page<LoginRecordEntity> findByUserId(UUID userId, Pageable pageable);
}

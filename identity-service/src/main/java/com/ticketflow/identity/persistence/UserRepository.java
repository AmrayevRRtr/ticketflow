package com.ticketflow.identity.persistence;

import com.ticketflow.identity.domain.Role;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface UserRepository extends JpaRepository<UserEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<UserEntity> findByEmail(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from UserEntity u where u.id = :id")
    Optional<UserEntity> findForUpdate(UUID id);

    @Query("select u.id from UserEntity u where locate(:email, u.email) > 0"
            + " and (:role is null or :role member of u.roles)")
    Page<UUID> findMatchingIds(String email, Role role, Pageable pageable);

    @Query("select distinct u from UserEntity u left join fetch u.roles where u.id in :ids")
    List<UserEntity> findProfiles(Collection<UUID> ids);

    @Query("select count(u) from UserEntity u where :role member of u.roles")
    long countWithRole(Role role);

    @Query(value = "select id from identity_role_guard where id = 1 for update", nativeQuery = true)
    int lockRoleChanges();
}

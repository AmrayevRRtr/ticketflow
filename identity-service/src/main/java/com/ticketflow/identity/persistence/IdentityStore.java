package com.ticketflow.identity.persistence;

import com.ticketflow.identity.domain.LoginRecord;
import com.ticketflow.identity.domain.RefreshToken;
import com.ticketflow.identity.domain.Role;
import com.ticketflow.identity.domain.User;
import jakarta.persistence.EntityManager;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

@Repository
public class IdentityStore {
    private final UserRepository users;
    private final LoginRecordRepository logins;
    private final RefreshTokenRepository refreshTokens;
    private final EntityManager entities;

    IdentityStore(UserRepository users, LoginRecordRepository logins, RefreshTokenRepository refreshTokens,
                  EntityManager entities) {
        this.users = users;
        this.logins = logins;
        this.refreshTokens = refreshTokens;
        this.entities = entities;
    }

    public void insert(User user) {
        entities.persist(new UserEntity(user));
        entities.flush();
    }

    public Optional<User> findUser(UUID id) {
        return users.findById(id).map(UserEntity::toDomain);
    }

    public Optional<User> findUserForUpdate(UUID id) {
        return users.findForUpdate(id).map(UserEntity::toDomain);
    }

    public Optional<User> findUserByEmailForUpdate(String email) {
        return users.findByEmail(email).map(UserEntity::toDomain);
    }

    public void update(User user) {
        users.getReferenceById(user.id()).apply(user);
    }

    public void recordLogin(UUID userId, LoginRecord record) {
        entities.persist(new LoginRecordEntity(users.getReferenceById(userId), record));
    }

    public Page<LoginRecord> findLogins(UUID userId, Pageable pageable) {
        return logins.findByUserId(userId, pageable).map(LoginRecordEntity::toDomain);
    }

    public Page<User> search(String email, Role role, Pageable pageable) {
        Page<UUID> page = users.findMatchingIds(email, role, pageable);
        if (page.isEmpty()) {
            return new PageImpl<>(List.of(), pageable, page.getTotalElements());
        }
        Map<UUID, User> profiles = users.findProfiles(page.getContent()).stream().map(UserEntity::toDomain)
                .collect(Collectors.toMap(User::id, Function.identity()));
        return page.map(profiles::get);
    }

    public long lockRoleChangesAndCountAdmins() {
        users.lockRoleChanges();
        return users.countWithRole(Role.ADMIN);
    }

    public void addRefreshToken(RefreshToken token) {
        entities.persist(new RefreshTokenEntity(users.getReferenceById(token.userId()), token));
    }

    public Optional<RefreshToken> findRefreshForUpdate(String hash) {
        return refreshTokens.findById(hash).map(RefreshTokenEntity::toDomain);
    }

    public void revokeRefreshToken(RefreshToken token) {
        refreshTokens.getReferenceById(token.hash()).apply(token);
    }
}

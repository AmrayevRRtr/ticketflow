package com.ticketflow.identity.application;

import com.ticketflow.common.security.Audited;
import com.ticketflow.identity.domain.LoginRecord;
import com.ticketflow.identity.domain.Role;
import com.ticketflow.identity.domain.User;
import com.ticketflow.identity.persistence.IdentityStore;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {
    private final IdentityStore store;
    private final UserProfileMapper profiles;

    public UserService(IdentityStore store, UserProfileMapper profiles) {
        this.store = store;
        this.profiles = profiles;
    }

    @Transactional(readOnly = true)
    public UserProfile profile(UUID id) {
        return store.findUser(id).map(profiles::toProfile).orElseThrow(UserService::missingUser);
    }

    @Transactional
    public UserProfile rename(UUID id, String name) {
        User user = store.findUserForUpdate(id).orElseThrow(UserService::missingUser).rename(name.strip());
        store.update(user);
        return profiles.toProfile(user);
    }

    @Transactional(readOnly = true)
    public Page<LoginRecord> logins(UUID id, Pageable pageable) {
        return store.findLogins(id, pageable);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<UserProfile> search(String email, Role role, Pageable pageable) {
        return store.search(email.strip().toLowerCase(Locale.ROOT), role, pageable).map(profiles::toProfile);
    }

    @Audited("USER_ROLES_CHANGED")
    @Transactional
    public UserProfile changeRoles(UUID id, Set<Role> roles) {
        long adminCount = store.lockRoleChangesAndCountAdmins();
        User user = store.findUserForUpdate(id).orElseThrow(UserService::missingUser);
        try {
            user = user.changeRoles(roles, adminCount);
        } catch (User.LastAdminException exception) {
            throw new IdentityFailure(HttpStatus.CONFLICT, "LAST_ADMIN", exception.getMessage());
        }
        store.update(user);
        return profiles.toProfile(user);
    }

    private static IdentityFailure missingUser() {
        return new IdentityFailure(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "User was not found");
    }
}

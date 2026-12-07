package com.ticketflow.identity.application;

import com.ticketflow.identity.domain.Role;
import java.util.Set;
import java.util.UUID;

public record UserProfile(UUID id, String email, String displayName, Set<Role> roles) {
}

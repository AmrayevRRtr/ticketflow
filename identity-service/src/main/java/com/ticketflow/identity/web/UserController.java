package com.ticketflow.identity.web;

import com.ticketflow.common.security.CurrentUser;
import com.ticketflow.identity.application.UserProfile;
import com.ticketflow.identity.application.UserService;
import com.ticketflow.identity.domain.LoginRecord;
import com.ticketflow.identity.domain.Role;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/users")
@SecurityRequirement(name = "bearerAuth")
public class UserController {

    private static final String ANY_ROLE = "hasAnyRole('ATTENDEE', 'ORGANISER', 'ADMIN')";
    private static final Set<String> SORTABLE_USER_FIELDS = Set.of("email", "displayName", "id");
    private final UserService users;

    public UserController(UserService users) {
        this.users = users;
    }

    @GetMapping("/me")
    @PreAuthorize(ANY_ROLE)
    @Operation(summary = "Get the current profile")
    public UserProfile profile(Authentication actor) {
        return users.profile(CurrentUser.from(actor).userId());
    }

    @PutMapping("/me")
    @PreAuthorize(ANY_ROLE)
    @Operation(summary = "Update the current display name")
    public UserProfile rename(Authentication actor, @Valid @RequestBody RenameRequest request) {
        return users.rename(CurrentUser.from(actor).userId(), request.displayName());
    }

    @GetMapping("/me/logins")
    @PreAuthorize(ANY_ROLE)
    @Operation(summary = "Page through the current user's login history, newest first")
    public PageResponse<LoginRecord> history(Authentication actor,
                                             @RequestParam(defaultValue = "0") @Min(0) int page,
                                             @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        Sort sort = Sort.by(Sort.Order.desc("occurredAt"), Sort.Order.asc("id"));
        return PageResponse.from(users.logins(CurrentUser.from(actor).userId(), PageRequest.of(page, size, sort)));
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Search users by email substring and role")
    public PageResponse<UserProfile> search(@RequestParam(defaultValue = "") @Size(max = 254) String email,
                                            @RequestParam(required = false) Role role,
                                            @RequestParam(defaultValue = "0") @Min(0) int page,
                                            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
                                            @RequestParam(defaultValue = "email,asc") String sort) {
        return PageResponse.from(users.search(email, role, PageRequest.of(page, size, userSort(sort))));
    }

    @PutMapping("/{id}/roles")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Replace a user's roles")
    public UserProfile changeRoles(@PathVariable UUID id, @Valid @RequestBody RolesRequest request) {
        return users.changeRoles(id, request.roles());
    }

    private static Sort userSort(String value) {
        String[] parts = value.split(",", -1);
        String property = parts[0];
        String direction = parts.length == 1 ? "ASC" : parts[1].toUpperCase(Locale.ROOT);
        if (parts.length > 2 || !SORTABLE_USER_FIELDS.contains(property)
                || (!direction.equals("ASC") && !direction.equals("DESC"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sort by email, displayName, or id");
        }
        Sort sort = Sort.by(Sort.Direction.valueOf(direction), property);
        return property.equals("id") ? sort : sort.and(Sort.by("id"));
    }

    public record RenameRequest(@NotBlank @Size(max = 100) String displayName) {
    }

    public record RolesRequest(@NotEmpty Set<@NotNull Role> roles) {
    }

    public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {
        static <T> PageResponse<T> from(Page<T> source) {
            return new PageResponse<>(source.getContent(), source.getNumber(), source.getSize(),
                    source.getTotalElements(), source.getTotalPages());
        }
    }
}

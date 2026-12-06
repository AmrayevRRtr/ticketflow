package com.ticketflow.identity.web;

import com.ticketflow.common.security.CurrentUser;
import com.ticketflow.identity.application.AuthService;
import com.ticketflow.identity.application.IdentityFailure;
import com.ticketflow.identity.application.UserProfile;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/register")
    @Operation(summary = "Register an attendee")
    public ResponseEntity<UserProfile> register(@Valid @RequestBody RegisterRequest request) {
        UserProfile user = auth.register(request.email(), request.password(), request.displayName());
        return ResponseEntity.created(URI.create("/api/v1/users/me")).body(user);
    }

    @PostMapping("/login")
    @Operation(summary = "Sign in and receive access and refresh tokens")
    public AuthService.Tokens login(@Valid @RequestBody LoginRequest request) {
        AuthService.LoginResult result = auth.login(request.email(), request.password());
        // Map the outcome after the service transaction commits the login record.
        return switch (result.outcome()) {
            case SUCCESS -> result.tokens();
            case BAD_CREDENTIALS -> throw IdentityFailure.invalidLogin();
            case ACCOUNT_LOCKED -> throw IdentityFailure.locked();
        };
    }

    @PostMapping("/refresh")
    @Operation(summary = "Rotate a refresh token and issue a new access token")
    public AuthService.Tokens rotate(@Valid @RequestBody RefreshRequest request) {
        return auth.refresh(request.refreshToken());
    }

    @PostMapping("/logout")
    @PreAuthorize("hasAnyRole('ATTENDEE', 'ORGANISER', 'ADMIN')")
    @Operation(summary = "Revoke the current user's refresh token", security = @SecurityRequirement(name = "bearerAuth"))
    public ResponseEntity<Void> logout(Authentication authentication, @Valid @RequestBody RefreshRequest request) {
        auth.logout(CurrentUser.from(authentication).userId(), request.refreshToken());
        return ResponseEntity.noContent().build();
    }

    public record RegisterRequest(
            @NotBlank @Email @Size(max = 254) @Schema(example = "new-attendee@example.test") String email,
            @NotBlank @Size(min = 8, max = 72) @Schema(format = "password") String password,
            @NotBlank @Size(max = 100) @Schema(example = "New attendee") String displayName) {
    }

    public record LoginRequest(@NotBlank @Email @Size(max = 254) String email,
                               @NotBlank @Size(max = 72) @Schema(format = "password") String password) {
    }

    public record RefreshRequest(@NotBlank @Size(max = 256) @Schema(format = "password") String refreshToken) {
    }
}

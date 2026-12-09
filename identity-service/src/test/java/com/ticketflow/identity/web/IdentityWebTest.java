package com.ticketflow.identity.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ticketflow.common.error.ProblemDetailAdvice;
import com.ticketflow.common.security.ServletSecurityAutoConfiguration;
import com.ticketflow.identity.application.AuthService;
import com.ticketflow.identity.application.UserService;
import com.ticketflow.identity.domain.LoginRecord;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(value = {AuthController.class, UserController.class}, properties = {
        "ticketflow.security.jwt.secret=mock-mvc-identity-secret-placeholder",
        "ticketflow.security.jwt.issuer=identity-web-test",
        "ticketflow.security.jwt.ttl-minutes=15"
})
@Import({ServletSecurityAutoConfiguration.class, ProblemDetailAdvice.class})
class IdentityWebTest {

    @MockitoBean
    private AuthService auth;
    @MockitoBean
    private UserService users;
    private final MockMvc mvc;

    @Autowired
    IdentityWebTest(MockMvc mvc) {
        this.mvc = mvc;
    }

    @Test
    void authenticationAndMethodAuthorizationReturnProblemDetails() throws Exception {
        mvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(get("/api/v1/users").with(jwt().jwt(token -> token.subject(UUID.randomUUID().toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(post("/api/v1/auth/logout").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"example\"}"))
                .andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ATTENDEE", "ORGANISER"})
    void onlyAdminsCanChangeRoles(String role) throws Exception {
        mvc.perform(put("/api/v1/users/{id}/roles", UUID.randomUUID())
                        .with(jwt().jwt(token -> token.subject(UUID.randomUUID().toString()))
                                .authorities(new SimpleGrantedAuthority("ROLE_" + role)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[\"ATTENDEE\"]}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void publicLoginMapsFailedCredentialsTo401() throws Exception {
        when(auth.login(any(), any())).thenReturn(new AuthService.LoginResult(LoginRecord.Outcome.BAD_CREDENTIALS, null));
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.test\",\"password\":\"wrong-password\"}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void publicRegistrationValidatesFields() throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"invalid\",\"password\":\"a\",\"displayName\":\"\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }
}

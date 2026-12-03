package com.ticketflow.common.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

class ProblemDetailAdviceTest {

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new ErrorController())
                .setControllerAdvice(new ProblemDetailAdvice())
                .build();
    }

    @ParameterizedTest
    @CsvSource({
            "missing, 404, NOT_FOUND",
            "conflict, 409, CONFLICT",
            "forbidden, 403, FORBIDDEN",
            "unauthorized, 401, UNAUTHORIZED",
            "locked, 423, LOCKED"
    })
    void mapsContractErrors(String scenario, int statusCode, String code) throws Exception {
        mvc.perform(get("/errors/{scenario}", scenario).header("X-Correlation-Id", "request-123"))
                .andExpect(status().is(statusCode))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("X-Correlation-Id", "request-123"))
                .andExpect(jsonPath("$.status").value(statusCode))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.correlationId").value("request-123"));
    }

    @Test
    void includesRetryDelayAndGeneratesMissingCorrelationId() throws Exception {
        var result = mvc.perform(get("/errors/dependency"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "10"))
                .andExpect(jsonPath("$.code").value("DEPENDENCY_UNAVAILABLE"))
                .andExpect(jsonPath("$.detail").value("Catalog is unavailable"));

        String correlationId = result.andReturn().getResponse().getHeader("X-Correlation-Id");
        assertThat(correlationId).isNotBlank();
        result.andExpect(jsonPath("$.correlationId").value(correlationId));
    }

    @Test
    void includesBodyValidationErrors() throws Exception {
        mvc.perform(post("/errors/validate").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("name"))
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty());
    }

    @Test
    void includesMethodParameterValidationErrors() throws Exception {
        mvc.perform(get("/errors/validate").param("limit", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("limit"));
    }

    @Test
    void formatsMalformedJsonWithoutExposingTheParserMessage() throws Exception {
        mvc.perform(post("/errors/validate").contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.detail").value("Failed to read request"));
    }

    @Test
    void registersAdviceOnlyInServletContext() {
        AutoConfigurations configuration = AutoConfigurations.of(ProblemDetailAutoConfiguration.class);
        new WebApplicationContextRunner().withConfiguration(configuration)
                .run(context -> assertThat(context).hasSingleBean(ProblemDetailAdvice.class));
        new ApplicationContextRunner().withConfiguration(configuration)
                .run(context -> assertThat(context).doesNotHaveBean(ProblemDetailAdvice.class));
    }

    @RestController
    static class ErrorController {

        @GetMapping("/errors/{scenario}")
        void fail(@PathVariable("scenario") String scenario) {
            throw switch (scenario) {
                case "missing" -> new NotFoundException("Show not found");
                case "conflict" -> new ConflictException("Seat already held");
                case "forbidden" -> new ForbiddenException("Show belongs to another user");
                case "dependency" -> new DependencyUnavailableException("Catalog is unavailable", 10);
                case "unauthorized" -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
                case "locked" -> new ResponseStatusException(HttpStatus.LOCKED, "Account is locked");
                default -> new IllegalArgumentException("Unknown test scenario");
            };
        }

        @PostMapping("/errors/validate")
        void validateBody(@Valid @RequestBody Input input) {
        }

        @GetMapping("/errors/validate")
        void validateParameter(@RequestParam("limit") @Min(1) int limit) {
        }
    }

    record Input(@NotBlank String name) {
    }
}

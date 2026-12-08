package com.ticketflow.common.logging;

import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.Profiles;

/**
 * Turns on Spring Boot structured JSON (ECS) console logging when the docker profile is active.
 * It runs before logging starts and is added last, so a service can still override the format.
 */
public class StructuredLoggingEnvironmentPostProcessor implements EnvironmentPostProcessor {

    static final String FORMAT_PROPERTY = "logging.structured.format.console";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (environment.acceptsProfiles(Profiles.of("docker"))) {
            environment.getPropertySources().addLast(
                    new MapPropertySource("ticketflowStructuredLogging", Map.of(FORMAT_PROPERTY, "ecs")));
        }
    }
}

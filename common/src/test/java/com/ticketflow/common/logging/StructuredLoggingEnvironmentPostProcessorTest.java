package com.ticketflow.common.logging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class StructuredLoggingEnvironmentPostProcessorTest {

    private final StructuredLoggingEnvironmentPostProcessor processor = new StructuredLoggingEnvironmentPostProcessor();

    @Test
    void enablesJsonLogsForTheDockerProfile() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("docker");

        processor.postProcessEnvironment(environment, null);

        assertThat(environment.getProperty(StructuredLoggingEnvironmentPostProcessor.FORMAT_PROPERTY)).isEqualTo("ecs");
    }

    @Test
    void keepsPlainLogsForOtherProfiles() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("dev");

        processor.postProcessEnvironment(environment, null);

        assertThat(environment.getProperty(StructuredLoggingEnvironmentPostProcessor.FORMAT_PROPERTY)).isNull();
    }

    @Test
    void aServiceSettingWins() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(StructuredLoggingEnvironmentPostProcessor.FORMAT_PROPERTY, "logstash");
        environment.setActiveProfiles("docker");

        processor.postProcessEnvironment(environment, null);

        assertThat(environment.getProperty(StructuredLoggingEnvironmentPostProcessor.FORMAT_PROPERTY)).isEqualTo("logstash");
    }
}

package com.ticketflow.common.logging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.ReactiveWebApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.web.client.RestClientCustomizer;
import org.springframework.boot.web.servlet.FilterRegistrationBean;

class LoggingAutoConfigurationTest {

    private static final AutoConfigurations CONFIG = AutoConfigurations.of(LoggingAutoConfiguration.class);

    @Test
    void servletAppsGetTheFilterAndTheRestClientCustomizer() {
        new WebApplicationContextRunner().withConfiguration(CONFIG).run(context -> {
            assertThat(context).hasSingleBean(FilterRegistrationBean.class);
            assertThat(context).hasSingleBean(RestClientCustomizer.class);
        });
    }

    @Test
    void reactiveAndPlainAppsAreLeftAlone() {
        new ReactiveWebApplicationContextRunner().withConfiguration(CONFIG)
                .run(context -> assertThat(context).doesNotHaveBean(FilterRegistrationBean.class));
        new ApplicationContextRunner().withConfiguration(CONFIG)
                .run(context -> assertThat(context).doesNotHaveBean(FilterRegistrationBean.class));
    }
}

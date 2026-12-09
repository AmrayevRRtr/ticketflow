package com.ticketflow.booking.catalog;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

/** Builds the catalog HTTP client and its circuit breaker from CatalogProperties. Not used with the stub profile. */
@Configuration(proxyBeanMethods = false)
@Profile("!" + StubProfile.NAME)
@EnableConfigurationProperties(CatalogProperties.class)
class CatalogClientConfiguration {

    /**
     * The injected builder already carries the correlation id interceptor from common.logging;
     * we add the timeouts, the base URL and the bearer token forwarding.
     */
    @Bean
    CatalogClient catalogClient(RestClient.Builder builder, CatalogProperties properties) {
        var requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.connectTimeout());
        requestFactory.setReadTimeout(properties.readTimeout());
        RestClient restClient = builder.clone()
                .baseUrl(properties.baseUrl().toString())
                .requestFactory(requestFactory)
                .requestInterceptor(new BearerTokenForwardingInterceptor())
                .build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient)).build()
                .createClient(CatalogClient.class);
    }

    @Bean
    CircuitBreaker catalogCircuitBreaker(CatalogProperties properties) {
        return circuitBreaker(properties.breaker());
    }

    /**
     * Count-based window of the last N calls. 4xx answers (unknown show or seat) are the caller's
     * problem, not a sick catalog, so they do not count as failures.
     */
    static CircuitBreaker circuitBreaker(CatalogProperties.Breaker breaker) {
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(breaker.slidingWindowSize())
                .minimumNumberOfCalls(breaker.minimumCalls())
                .failureRateThreshold(breaker.failureRatePercent())
                .waitDurationInOpenState(breaker.openDuration())
                .ignoreExceptions(HttpClientErrorException.class)
                .build();
        return CircuitBreaker.of("catalog", config);
    }
}

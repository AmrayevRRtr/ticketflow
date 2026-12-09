package com.ticketflow.gateway;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class CorrelationIdWebFilter implements WebFilter {

    static final String HEADER_NAME = "X-Correlation-Id";

    private static final Logger LOGGER = LoggerFactory.getLogger(CorrelationIdWebFilter.class);

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String incomingId = exchange.getRequest().getHeaders().getFirst(HEADER_NAME);
        String correlationId = StringUtils.hasText(incomingId) ? incomingId : UUID.randomUUID().toString();

        ServerWebExchange correlatedExchange = exchange.mutate()
                .request(request -> request.headers(headers -> headers.set(HEADER_NAME, correlationId)))
                .build();

        // A proxied response can also supply this header. Send the gateway's value once.
        exchange.getResponse().beforeCommit(() -> {
            exchange.getResponse().getHeaders().set(HEADER_NAME, correlationId);
            String path = exchange.getRequest().getPath().pathWithinApplication().value();
            if (!path.startsWith("/actuator")) {
                var status = exchange.getResponse().getStatusCode();
                LOGGER.atInfo().addKeyValue("correlationId", correlationId)
                        .log("{} {} -> {}", exchange.getRequest().getMethod(), path, status == null ? 200 : status.value());
            }
            return Mono.empty();
        });

        return chain.filter(correlatedExchange);
    }
}

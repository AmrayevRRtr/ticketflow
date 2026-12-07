package com.ticketflow.common.logging;

import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.util.StringUtils;

/** Names shared by every correlation id helper: the HTTP/Kafka header and the MDC key. */
public final class CorrelationId {

    public static final String HEADER = "X-Correlation-Id";
    public static final String MDC_KEY = "correlationId";

    private CorrelationId() {
    }

    /** The id of the current thread, or null when there is none. */
    public static String current() {
        return MDC.get(MDC_KEY);
    }

    /** Returns the given id, or a new random one when it is blank. */
    public static String orNew(String candidate) {
        return StringUtils.hasText(candidate) ? candidate : UUID.randomUUID().toString();
    }
}

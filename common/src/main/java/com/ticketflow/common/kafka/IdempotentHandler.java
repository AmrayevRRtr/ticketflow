package com.ticketflow.common.kafka;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Idempotent consumer: runs a handler at most once per (messageId, consumer).
 *
 * <p>It inserts the pair into the service's own processed_messages table in the caller's
 * transaction. If the row already exists, the message was handled before and the handler is
 * skipped. If the handler throws, the transaction rolls back together with the row, so a retry
 * runs the handler again. Two parallel copies of one message are safe too: the second insert
 * waits on the primary key until the first transaction commits and then inserts nothing.
 */
public class IdempotentHandler {

    static final String INSERT = "insert into processed_messages (message_id, consumer, processed_at) "
            + "values (?, ?, now()) on conflict do nothing";

    private static final Logger LOGGER = LoggerFactory.getLogger(IdempotentHandler.class);

    private final JdbcTemplate jdbc;

    public IdempotentHandler(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Returns true if the handler ran, false if this message was already processed by this consumer. */
    public boolean runOnce(UUID messageId, String consumer, Runnable handler) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("runOnce must be called inside a transaction (use @Transactional)");
        }
        if (jdbc.update(INSERT, messageId, consumer) == 0) {
            LOGGER.info("Skipping duplicate message {} for consumer {}", messageId, consumer);
            return false;
        }
        handler.run();
        return true;
    }
}

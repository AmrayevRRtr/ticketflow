package com.ticketflow.common.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class IdempotentHandlerTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final IdempotentHandler handler = new IdempotentHandler(jdbc);
    private final UUID messageId = UUID.randomUUID();
    private final AtomicInteger runs = new AtomicInteger();

    @AfterEach
    void endTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void runsTheHandlerForANewMessage() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(jdbc.update(IdempotentHandler.INSERT, messageId, "booking-service")).thenReturn(1);

        assertThat(handler.runOnce(messageId, "booking-service", runs::incrementAndGet)).isTrue();
        assertThat(runs).hasValue(1);
    }

    @Test
    void skipsTheHandlerForADuplicate() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(jdbc.update(IdempotentHandler.INSERT, messageId, "booking-service")).thenReturn(0);

        assertThat(handler.runOnce(messageId, "booking-service", runs::incrementAndGet)).isFalse();
        assertThat(runs).hasValue(0);
    }

    @Test
    void refusesToRunWithoutATransaction() {
        assertThatThrownBy(() -> handler.runOnce(messageId, "booking-service", runs::incrementAndGet))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(jdbc);
    }

    @Test
    void isRegisteredOnlyWhenThereIsAJdbcTemplate() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(IdempotencyAutoConfiguration.class));

        runner.run(context -> assertThat(context).doesNotHaveBean(IdempotentHandler.class));
        runner.withBean(JdbcTemplate.class, () -> jdbc)
                .run(context -> assertThat(context).hasSingleBean(IdempotentHandler.class));
    }
}

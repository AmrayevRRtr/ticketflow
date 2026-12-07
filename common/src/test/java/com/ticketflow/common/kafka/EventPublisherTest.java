package com.ticketflow.common.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ticketflow.common.event.PaymentFailed;
import com.ticketflow.common.logging.CorrelationId;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.MDC;
import org.springframework.kafka.core.KafkaTemplate;

class EventPublisherTest {

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<Object, Object> kafkaTemplate = mock(KafkaTemplate.class);
    private final EventPublisher publisher = new EventPublisher(kafkaTemplate);
    private final PaymentFailed event = new PaymentFailed(UUID.randomUUID(), Instant.now(), UUID.randomUUID(),
            UUID.randomUUID(), PaymentFailed.Reason.CARD_DECLINED);

    @BeforeEach
    void stubSend() {
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());
    }

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void sendsToTheTopicOfTheEventWithBookingIdAsKey() {
        publisher.publish(event);

        ProducerRecord<Object, Object> sent = captureSent();
        assertThat(sent.topic()).isEqualTo("payment.events");
        assertThat(sent.key()).isEqualTo(event.bookingId().toString());
        assertThat(sent.value()).isSameAs(event);
    }

    @Test
    void copiesTheCorrelationIdIntoAHeader() {
        MDC.put(CorrelationId.MDC_KEY, "corr-42");

        publisher.publish(event);

        var header = captureSent().headers().lastHeader(CorrelationId.HEADER);
        assertThat(new String(header.value(), StandardCharsets.UTF_8)).isEqualTo("corr-42");
    }

    @Test
    void sendsNoCorrelationHeaderWhenThereIsNone() {
        publisher.publish("custom.topic", event);

        ProducerRecord<Object, Object> sent = captureSent();
        assertThat(sent.topic()).isEqualTo("custom.topic");
        assertThat(sent.headers().lastHeader(CorrelationId.HEADER)).isNull();
    }

    @SuppressWarnings("unchecked")
    private ProducerRecord<Object, Object> captureSent() {
        ArgumentCaptor<ProducerRecord<Object, Object>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(captor.capture());
        return captor.getValue();
    }
}

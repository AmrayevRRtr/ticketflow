package com.ticketflow.common.logging;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class CorrelationIdKafkaInterceptorsTest {

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void producerCopiesTheMdcIdIntoTheHeader() {
        MDC.put(CorrelationId.MDC_KEY, "kafka-id");
        ProducerRecord<String, String> sent = new CorrelationIdProducerInterceptor<String, String>()
                .onSend(new ProducerRecord<>("booking.events", "key", "value"));

        assertThat(new String(sent.headers().lastHeader(CorrelationId.HEADER).value(), StandardCharsets.UTF_8))
                .isEqualTo("kafka-id");
    }

    @Test
    void consumerPutsTheHeaderIntoMdcAndRemovesItAfterwards() {
        ConsumerRecord<String, String> record = new ConsumerRecord<>("payment.events", 0, 0, "key", "value");
        record.headers().add(CorrelationId.HEADER, "kafka-id".getBytes(StandardCharsets.UTF_8));
        var interceptor = new CorrelationIdRecordInterceptor<String, String>();

        interceptor.intercept(record, null);
        assertThat(MDC.get(CorrelationId.MDC_KEY)).isEqualTo("kafka-id");

        interceptor.afterRecord(record, null);
        assertThat(MDC.get(CorrelationId.MDC_KEY)).isNull();
    }

    @Test
    void consumerCreatesAnIdForRecordsWithoutHeader() {
        new CorrelationIdRecordInterceptor<String, String>()
                .intercept(new ConsumerRecord<>("payment.events", 0, 0, "key", "value"), null);

        assertThat(MDC.get(CorrelationId.MDC_KEY)).isNotBlank();
    }
}

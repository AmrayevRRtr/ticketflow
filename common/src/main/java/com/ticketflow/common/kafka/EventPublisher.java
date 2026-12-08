package com.ticketflow.common.kafka;

import com.ticketflow.common.event.TicketFlowEvent;
import com.ticketflow.common.event.Topics;
import com.ticketflow.common.logging.CorrelationId;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

/**
 * The only way services send events. The key is the bookingId, so all events of one booking land
 * in the same partition and are consumed in order. The correlation id of the current request is
 * copied into the X-Correlation-Id header so the consumer logs the same id.
 */
public class EventPublisher {

    private final KafkaTemplate<Object, Object> kafkaTemplate;

    public EventPublisher(KafkaTemplate<Object, Object> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    /** Sends the event to the topic of its family (see {@link Topics#of}). */
    public CompletableFuture<SendResult<Object, Object>> publish(TicketFlowEvent event) {
        return publish(Topics.of(event), event);
    }

    /** Sends the event to the given topic. Call get() on the result to wait for the broker. */
    public CompletableFuture<SendResult<Object, Object>> publish(String topic, TicketFlowEvent event) {
        ProducerRecord<Object, Object> record = new ProducerRecord<>(topic, event.bookingId().toString(), event);
        String correlationId = CorrelationId.current();
        if (correlationId != null) {
            record.headers().add(CorrelationId.HEADER, correlationId.getBytes(StandardCharsets.UTF_8));
        }
        return kafkaTemplate.send(record);
    }
}

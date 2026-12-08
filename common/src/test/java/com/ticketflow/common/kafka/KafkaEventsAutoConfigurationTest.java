package com.ticketflow.common.kafka;

import static org.assertj.core.api.Assertions.assertThat;

import com.ticketflow.common.event.BookingConfirmed;
import com.ticketflow.common.event.TicketFlowEvent;
import com.ticketflow.common.event.Topics;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.serialization.Deserializer;
import org.apache.kafka.common.serialization.Serializer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.SerializationUtils;

class KafkaEventsAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(KafkaAutoConfiguration.class, KafkaEventsAutoConfiguration.class))
            // No broker in a unit test: do not try to create topics at startup.
            .withPropertyValues("spring.kafka.admin.auto-create=false");

    private final TicketFlowEvent event = new BookingConfirmed(UUID.randomUUID(), Instant.parse("2026-12-07T10:00:00Z"),
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), List.of(UUID.randomUUID()));

    @Test
    void registersPublisherErrorHandlerAndSixTopics() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(EventPublisher.class);
            assertThat(context.getBean(CommonErrorHandler.class)).isInstanceOf(DefaultErrorHandler.class);

            assertThat(context).hasSingleBean(KafkaAdmin.NewTopics.class);

            List<NewTopic> topics = KafkaEventsAutoConfiguration.topics(
                    context.getBean(TicketFlowKafkaProperties.class));
            assertThat(topics).extracting(NewTopic::name).containsExactlyInAnyOrderElementsOf(Topics.ALL);
            assertThat(topics).allSatisfy(topic -> {
                assertThat(topic.numPartitions()).isEqualTo(3);
                assertThat(topic.replicationFactor()).isEqualTo((short) 1);
            });
        });
    }

    @Test
    void producerWritesEventsAsJsonAndKeepsRawBytesForTheDlt() {
        runner.run(context -> {
            @SuppressWarnings("unchecked")
            Serializer<Object> serializer = (Serializer<Object>) context.getBean(DefaultKafkaProducerFactory.class)
                    .getValueSerializerSupplier().get();

            String json = new String(serializer.serialize("booking.events", event), StandardCharsets.UTF_8);
            assertThat(json).contains("\"eventType\":\"BookingConfirmed\"").contains("2026-12-07T10:00:00Z");

            byte[] raw = "not json".getBytes(StandardCharsets.UTF_8);
            assertThat(serializer.serialize("payment.events.DLT", raw)).isEqualTo(raw);
        });
    }

    @Test
    void consumerReadsEventsAndTurnsMalformedJsonIntoAnErrorHeader() {
        runner.run(context -> {
            @SuppressWarnings("unchecked")
            Deserializer<Object> deserializer = (Deserializer<Object>) context.getBean(DefaultKafkaConsumerFactory.class)
                    .getValueDeserializer();
            Serializer<Object> serializer = KafkaEventsAutoConfiguration.valueSerializer();

            byte[] json = serializer.serialize("booking.events", event);
            assertThat(deserializer.deserialize("booking.events", new RecordHeaders(), json)).isEqualTo(event);

            var headers = new RecordHeaders();
            Object broken = deserializer.deserialize("payment.events", headers, "{oops".getBytes(StandardCharsets.UTF_8));
            assertThat(broken).isNull();
            assertThat(headers.lastHeader(SerializationUtils.VALUE_DESERIALIZER_EXCEPTION_HEADER)).isNotNull();
        });
    }

    @Test
    void newConsumerGroupsStartFromTheEarliestOffsetUnlessConfigured() {
        runner.run(context -> assertThat(context.getBean(DefaultKafkaConsumerFactory.class)
                .getConfigurationProperties()).containsEntry("auto.offset.reset", "earliest"));

        runner.withPropertyValues("spring.kafka.consumer.auto-offset-reset=latest")
                .run(context -> assertThat(context.getBean(DefaultKafkaConsumerFactory.class)
                        .getConfigurationProperties()).containsEntry("auto.offset.reset", "latest"));
    }
}

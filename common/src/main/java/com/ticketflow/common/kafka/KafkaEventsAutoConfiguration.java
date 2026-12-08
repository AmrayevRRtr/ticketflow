package com.ticketflow.common.kafka;

import com.ticketflow.common.event.EventJson;
import com.ticketflow.common.event.TicketFlowEvent;
import com.ticketflow.common.event.Topics;
import com.ticketflow.common.logging.CorrelationIdRecordInterceptor;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.Deserializer;
import org.apache.kafka.common.serialization.Serializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.kafka.DefaultKafkaConsumerFactoryCustomizer;
import org.springframework.boot.autoconfigure.kafka.DefaultKafkaProducerFactoryCustomizer;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.RecordInterceptor;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Kafka setup of contract section 6 for every service that has spring-kafka on the classpath.
 * It only customizes the beans Spring Boot already creates (producer and consumer factory, listener
 * container factory), so the normal spring.kafka.* properties keep working.
 */
@AutoConfiguration(before = KafkaAutoConfiguration.class)
@ConditionalOnClass(KafkaTemplate.class)
@EnableConfigurationProperties(TicketFlowKafkaProperties.class)
public class KafkaEventsAutoConfiguration {

    /** Producer: events as JSON without type headers; raw bytes and strings unchanged (needed for the DLT). */
    @Bean
    @SuppressWarnings("unchecked")
    DefaultKafkaProducerFactoryCustomizer ticketflowEventSerializer() {
        return factory -> ((DefaultKafkaProducerFactory<Object, Object>) factory)
                .setValueSerializerSupplier(KafkaEventsAutoConfiguration::valueSerializer);
    }

    /** Consumer: JSON into TicketFlowEvent; a record that cannot be read becomes an error, not a crash loop. */
    @Bean
    @SuppressWarnings("unchecked")
    DefaultKafkaConsumerFactoryCustomizer ticketflowEventDeserializer() {
        return factory -> {
            if (!factory.getConfigurationProperties().containsKey(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG)) {
                // A new consumer group must not skip events that were published before it started.
                factory.updateConfigs(Map.of(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"));
            }
            ((DefaultKafkaConsumerFactory<Object, Object>) factory)
                    .setValueDeserializerSupplier(KafkaEventsAutoConfiguration::valueDeserializer);
        };
    }

    /**
     * Fixed back-off (1 s, 3 retries), then the record goes to topic.DLT on the same partition.
     * DeserializationException is not retryable in DefaultErrorHandler, so malformed JSON goes straight to the DLT.
     */
    @Bean
    @ConditionalOnMissingBean(CommonErrorHandler.class)
    CommonErrorHandler ticketflowKafkaErrorHandler(KafkaTemplate<Object, Object> kafkaTemplate,
                                                   TicketFlowKafkaProperties properties) {
        var recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate,
                (record, exception) -> new TopicPartition(Topics.deadLetterOf(record.topic()), record.partition()));
        var backOff = new FixedBackOff(properties.retryInterval().toMillis(), properties.retries());
        return new DefaultErrorHandler(recoverer, backOff);
    }

    /** Puts the X-Correlation-Id header of a consumed record into the MDC (class owned by common.logging). */
    @Bean
    @ConditionalOnMissingBean(RecordInterceptor.class)
    RecordInterceptor<Object, Object> ticketflowCorrelationIdRecordInterceptor() {
        return new CorrelationIdRecordInterceptor<>();
    }

    /** The 3 topics and their 3 DLTs; KafkaAdmin creates the missing ones at startup. */
    @Bean
    KafkaAdmin.NewTopics ticketflowTopics(TicketFlowKafkaProperties properties) {
        return new KafkaAdmin.NewTopics(topics(properties).toArray(NewTopic[]::new));
    }

    @Bean
    @ConditionalOnMissingBean
    EventPublisher eventPublisher(KafkaTemplate<Object, Object> kafkaTemplate) {
        return new EventPublisher(kafkaTemplate);
    }

    static List<NewTopic> topics(TicketFlowKafkaProperties properties) {
        return Topics.ALL.stream()
                .map(name -> TopicBuilder.name(name)
                        .partitions(properties.partitions())
                        .replicas(properties.replicas())
                        .build())
                .toList();
    }

    static Serializer<Object> valueSerializer() {
        Map<Class<?>, Serializer<?>> byType = new LinkedHashMap<>();
        byType.put(byte[].class, new ByteArraySerializer());
        byType.put(String.class, new StringSerializer());
        byType.put(Object.class, new JsonSerializer<>(EventJson.mapper()).noTypeInfo());
        return new DelegatingByTypeSerializer(byType, true);
    }

    static Deserializer<Object> valueDeserializer() {
        var json = new JsonDeserializer<Object>(
                EventJson.mapper().constructType(TicketFlowEvent.class), EventJson.mapper(), false);
        json.addTrustedPackages(TicketFlowEvent.class.getPackageName());
        return new ErrorHandlingDeserializer<>(json);
    }
}

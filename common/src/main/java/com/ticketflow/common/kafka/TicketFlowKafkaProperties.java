package com.ticketflow.common.kafka;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Kafka settings shared by all services (prefix ticketflow.kafka). The defaults are the values of
 * contract section 6, so services normally configure nothing here.
 *
 * @param partitions    partitions of every topic and DLT
 * @param replicas      replication factor (1 for the single local broker)
 * @param retryInterval pause between two attempts of a failed listener call
 * @param retries       retries after the first failed attempt, then the record goes to the DLT
 */
@ConfigurationProperties("ticketflow.kafka")
public record TicketFlowKafkaProperties(
        @DefaultValue("3") int partitions,
        @DefaultValue("1") int replicas,
        @DefaultValue("1s") Duration retryInterval,
        @DefaultValue("3") long retries) {
}

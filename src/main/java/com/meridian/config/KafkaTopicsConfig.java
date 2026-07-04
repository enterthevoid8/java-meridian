package com.meridian.config;

import com.meridian.adapters.out.messaging.KafkaEventPublisher;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.config.TopicBuilder;

/**
 * Declarative topic provisioning (production only). Three partitions is a
 * teaching choice: per-account ordering survives (aggregateId keying), while
 * consumers can scale to three instances. Replication factor 1 because the
 * compose file runs a single broker — a real cluster wants 3.
 */
@Configuration
@Profile("production")
public class KafkaTopicsConfig {

    @Bean
    public NewTopic accountEventsTopic() {
        return TopicBuilder.name(KafkaEventPublisher.TOPIC)
                .partitions(3)
                .replicas(1)
                .build();
    }
}

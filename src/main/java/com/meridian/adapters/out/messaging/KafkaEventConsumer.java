package com.meridian.adapters.out.messaging;

import com.meridian.adapters.out.persistence.EventSerializer;
import com.meridian.application.ProjectionDispatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Production adapter: consume envelopes from Kafka and feed the projections.
 *
 * <p>In a scaled deployment this consumer group can run on separate read-model
 * instances — the whole reason the write side publishes through Kafka instead
 * of calling projections directly. Redelivery after a rebalance is expected
 * and harmless: the ProjectionDispatcher is idempotent.</p>
 */
@Component
@Profile("production")
public class KafkaEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(KafkaEventConsumer.class);

    private final ProjectionDispatcher dispatcher;
    private final EventSerializer serializer;

    public KafkaEventConsumer(ProjectionDispatcher dispatcher, EventSerializer serializer) {
        this.dispatcher = dispatcher;
        this.serializer = serializer;
    }

    @KafkaListener(topics = KafkaEventPublisher.TOPIC)
    public void onMessage(String payload) {
        try {
            dispatcher.dispatch(serializer.envelopeFromJson(payload));
        } catch (RuntimeException e) {
            // Real systems park these on a DLQ; here we log loudly and move on
            // so one poison message can't wedge the partition.
            log.error("Projection failed for payload (poison message?): {}", e.getMessage());
        }
    }
}

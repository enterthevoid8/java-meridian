package com.meridian.adapters.out.messaging;

import com.meridian.adapters.out.persistence.EventSerializer;
import com.meridian.domain.ports.EventEnvelope;
import com.meridian.domain.ports.EventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Production adapter: publish envelopes to Kafka.
 *
 * <p>Key = aggregateId → all events of one account land in one partition, so
 * Kafka preserves per-account ordering end-to-end (partition ordering is the
 * only ordering Kafka gives you, so we spend our key on the thing that
 * matters).</p>
 *
 * <p>The send is awaited synchronously (bounded): the OutboxRelay must know
 * the publish truly succeeded before stamping the row — fire-and-forget here
 * would quietly weaken at-least-once to at-most-once.</p>
 */
@Component
@Profile("production")
public class KafkaEventPublisher implements EventPublisher {

    public static final String TOPIC = "meridian.account-events";

    private final KafkaTemplate<String, String> kafka;
    private final EventSerializer serializer;

    public KafkaEventPublisher(KafkaTemplate<String, String> kafka, EventSerializer serializer) {
        this.kafka = kafka;
        this.serializer = serializer;
    }

    @Override
    public void publish(EventEnvelope envelope) {
        try {
            kafka.send(TOPIC, envelope.aggregateId().toString(), serializer.envelopeToJson(envelope))
                 .get(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PublishFailedException(envelope, e);
        } catch (ExecutionException | TimeoutException e) {
            throw new PublishFailedException(envelope, e);
        }
    }

    static final class PublishFailedException extends RuntimeException {
        PublishFailedException(EventEnvelope envelope, Throwable cause) {
            super("Kafka publish failed for %s seq %d"
                    .formatted(envelope.aggregateId(), envelope.sequence()), cause);
        }
    }
}

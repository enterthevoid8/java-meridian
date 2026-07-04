package com.meridian.domain.ports;

/**
 * Port: publish an event envelope to the outside world.
 *
 * Two adapters, swapped by Spring profile:
 *   production → KafkaEventPublisher   (topic: meridian.account-events)
 *   standalone → InProcessEventPublisher (Spring ApplicationEvent bus)
 *
 * The OutboxRelay is the ONLY caller — business code never publishes directly,
 * which is precisely what makes the outbox pattern work (no dual writes).
 */
public interface EventPublisher {

    void publish(EventEnvelope envelope);
}

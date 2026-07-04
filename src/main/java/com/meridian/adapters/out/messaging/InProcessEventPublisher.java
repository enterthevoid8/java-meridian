package com.meridian.adapters.out.messaging;

import com.meridian.domain.ports.EventEnvelope;
import com.meridian.domain.ports.EventPublisher;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Standalone adapter: the "Kafka" of a single JVM — Spring's application
 * event bus. Same port, same OutboxRelay, same projections; only the wire
 * changes. This substitutability is the payoff of hexagonal architecture,
 * and it's what lets the full end-to-end test suite run with zero infra.
 */
@Component
@Profile("!production")
public class InProcessEventPublisher implements EventPublisher {

    private final ApplicationEventPublisher springBus;

    public InProcessEventPublisher(ApplicationEventPublisher springBus) {
        this.springBus = springBus;
    }

    @Override
    public void publish(EventEnvelope envelope) {
        springBus.publishEvent(envelope);
    }
}

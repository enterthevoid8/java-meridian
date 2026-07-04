package com.meridian.adapters.out.messaging;

import com.meridian.application.ProjectionDispatcher;
import com.meridian.domain.ports.EventEnvelope;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * Standalone counterpart of KafkaEventConsumer. @Async keeps the projection
 * OFF the publisher's thread — preserving the asynchronous read-model
 * semantics of production, so standalone mode doesn't lie to you about
 * eventual consistency. (The E2E tests must await projections in both modes.)
 */
@Component
@Profile("!production")
public class InProcessEventListener {

    private final ProjectionDispatcher dispatcher;

    public InProcessEventListener(ProjectionDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    @Async
    @EventListener
    public void onEnvelope(EventEnvelope envelope) {
        dispatcher.dispatch(envelope);
    }
}

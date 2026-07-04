package com.meridian.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.meridian.domain.ports.EventEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Live transaction firehose over Server-Sent Events.
 *
 * <p>Every projected event is pushed to all connected SSE clients — open
 * {@code GET /api/v1/feed} in one terminal, make a deposit in another, and
 * watch the event arrive in real time. Demonstrates that CQRS read models
 * aren't limited to tables: a push stream is just another projection.</p>
 *
 * <p>CopyOnWriteArrayList fits perfectly: reads (broadcast fan-out) vastly
 * outnumber writes (connect/disconnect), and iteration is snapshot-safe
 * while emitters are being removed.</p>
 */
@Component
public class TransactionFeed {

    private static final Logger log = LoggerFactory.getLogger(TransactionFeed.class);

    private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();
    private final ObjectMapper objectMapper;

    public TransactionFeed(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public SseEmitter subscribe() {
        SseEmitter emitter = new SseEmitter(0L); // no server-side timeout
        emitter.onCompletion(() -> emitters.remove(emitter));
        emitter.onTimeout(() -> emitters.remove(emitter));
        emitter.onError(e -> emitters.remove(emitter));
        emitters.add(emitter);
        return emitter;
    }

    public void push(EventEnvelope envelope) {
        if (emitters.isEmpty()) {
            return;
        }
        String json;
        try {
            json = objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize envelope for SSE", e);
            return;
        }
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().name("account-event").data(json));
            } catch (IOException | IllegalStateException gone) {
                emitters.remove(emitter);
            }
        }
    }

    public int connectedClients() {
        return emitters.size();
    }
}

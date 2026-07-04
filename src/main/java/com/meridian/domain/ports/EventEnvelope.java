package com.meridian.domain.ports;

import com.meridian.domain.account.AccountEvent;

import java.time.Instant;
import java.util.UUID;

/**
 * An event plus its storage/transport metadata. This is what crosses the
 * outbox, the Kafka topic, and the projection boundary.
 *
 * @param sequence      1-based position within the aggregate's stream — the
 *                      projection idempotency watermark.
 * @param correlationId request-scoped ID threaded from the HTTP edge (MDC)
 *                      through the event store to every downstream consumer.
 */
public record EventEnvelope(
        UUID aggregateId,
        long sequence,
        AccountEvent event,
        Instant occurredAt,
        String correlationId) {
}

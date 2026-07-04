package com.meridian.adapters.out.messaging;

import com.meridian.adapters.out.persistence.EventSerializer;
import com.meridian.adapters.out.persistence.OutboxEntity;
import com.meridian.adapters.out.persistence.OutboxRepository;
import com.meridian.domain.ports.EventPublisher;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * The second half of the Transactional Outbox pattern: a polling relay that
 * drains pending rows to the {@link EventPublisher} port.
 *
 * <p>Delivery guarantee is <strong>at-least-once</strong>: publish happens
 * before the row is stamped, so a crash in between re-publishes on restart.
 * That's exactly why every projection downstream is idempotent (watermark
 * check in ProjectionDispatcher) — the two halves of the design contract.</p>
 *
 * <p>Ordering: rows are drained in outbox-id order, which preserves each
 * aggregate's sequence order. A failed publish stops the batch (rather than
 * skipping ahead) so an aggregate's stream is never published out of order.</p>
 */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxRepository outbox;
    private final EventPublisher publisher;
    private final EventSerializer serializer;
    private final Clock clock;
    private final MeterRegistry metrics;
    private final int batchSize;

    public OutboxRelay(OutboxRepository outbox,
                       EventPublisher publisher,
                       EventSerializer serializer,
                       Clock clock,
                       MeterRegistry metrics,
                       @Value("${meridian.outbox.batch-size:100}") int batchSize) {
        this.outbox = outbox;
        this.publisher = publisher;
        this.serializer = serializer;
        this.clock = clock;
        this.metrics = metrics;
        this.batchSize = batchSize;
        metrics.gauge("meridian.outbox.pending", outbox, OutboxRepository::countByPublishedAtIsNull);
    }

    @Scheduled(fixedDelayString = "${meridian.outbox.poll-interval-ms:500}")
    @Transactional
    public void drain() {
        List<OutboxEntity> pending = outbox.findPending(PageRequest.of(0, batchSize));
        for (OutboxEntity row : pending) {
            try {
                publisher.publish(serializer.envelopeFromJson(row.getPayload()));
                row.markPublished(Instant.now(clock));
                outbox.save(row);
                metrics.counter("meridian.outbox.published").increment();
            } catch (RuntimeException e) {
                // Stop the batch: preserves per-aggregate ordering; this row
                // (and everything after it) retries on the next tick.
                log.error("Outbox publish failed at row {}, halting batch: {}", row.getId(), e.getMessage());
                metrics.counter("meridian.outbox.failures").increment();
                break;
            }
        }
    }
}

package com.meridian.observability;

import com.meridian.adapters.out.persistence.OutboxRepository;
import com.meridian.application.TransactionFeed;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Custom health: an outbox that keeps growing means events are being written
 * but not delivered — Kafka is down or the relay is failing. That's exactly
 * the failure mode the outbox pattern converts from "silent data loss" into
 * "visible backlog", so we surface it where operators already look.
 */
@Component
public class OutboxHealthIndicator implements HealthIndicator {

    private static final long BACKLOG_ALARM_THRESHOLD = 10_000;

    private final OutboxRepository outbox;
    private final TransactionFeed feed;

    public OutboxHealthIndicator(OutboxRepository outbox, TransactionFeed feed) {
        this.outbox = outbox;
        this.feed = feed;
    }

    @Override
    public Health health() {
        long pending = outbox.countByPublishedAtIsNull();
        Health.Builder builder = pending > BACKLOG_ALARM_THRESHOLD ? Health.down() : Health.up();
        return builder
                .withDetail("outboxPending", pending)
                .withDetail("sseClients", feed.connectedClients())
                .build();
    }
}

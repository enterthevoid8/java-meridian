package com.meridian.adapters.out.inmemory;

import com.meridian.domain.ports.RateLimiterPort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Standalone token bucket — the same algorithm as the Redis Lua script,
 * expressed in Java. Buckets are synchronized individually (contention is
 * per-client, not global), refill is proportional to elapsed nanos.
 */
@Component
@Profile("!production")
public class InMemoryRateLimiter implements RateLimiterPort {

    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final int capacity;
    private final int refillPerSecond;

    public InMemoryRateLimiter(@Value("${meridian.rate-limit.capacity:50}") int capacity,
                               @Value("${meridian.rate-limit.refill-per-second:25}") int refillPerSecond) {
        this.capacity = capacity;
        this.refillPerSecond = refillPerSecond;
    }

    @Override
    public boolean tryAcquire(String clientKey) {
        return buckets.computeIfAbsent(clientKey, k -> new Bucket(capacity)).tryTake(capacity, refillPerSecond);
    }

    private static final class Bucket {
        private double tokens;
        private long lastRefillNanos = System.nanoTime();

        Bucket(int capacity) { this.tokens = capacity; }

        synchronized boolean tryTake(int capacity, int refillPerSecond) {
            long now = System.nanoTime();
            double elapsedSeconds = (now - lastRefillNanos) / 1_000_000_000.0;
            tokens = Math.min(capacity, tokens + elapsedSeconds * refillPerSecond);
            lastRefillNanos = now;
            if (tokens >= 1) {
                tokens -= 1;
                return true;
            }
            return false;
        }
    }
}

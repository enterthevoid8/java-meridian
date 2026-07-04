package com.meridian.adapters.out.inmemory;

import com.meridian.domain.ports.IdempotencyStore;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Standalone idempotency guard. putIfAbsent on ConcurrentHashMap mirrors
 * Redis SETNX semantics within one JVM. Per-instance only — which is exactly
 * why the production profile swaps in Redis.
 */
@Component
@Profile("!production")
public class InMemoryIdempotencyStore implements IdempotencyStore {

    private record Entry(String value, Instant expiresAt) {
        boolean expired() { return Instant.now().isAfter(expiresAt); }
    }

    private final Map<String, Entry> claims = new ConcurrentHashMap<>();
    private final Map<String, Entry> responses = new ConcurrentHashMap<>();

    @Override
    public boolean claim(String key, Duration ttl) {
        purge(claims);
        Entry fresh = new Entry("1", Instant.now().plus(ttl));
        return claims.putIfAbsent(key, fresh) == null;
    }

    @Override
    public void storeResponse(String key, String responseJson, Duration ttl) {
        responses.put(key, new Entry(responseJson, Instant.now().plus(ttl)));
    }

    @Override
    public String findResponse(String key) {
        Entry entry = responses.get(key);
        return (entry == null || entry.expired()) ? null : entry.value();
    }

    private static void purge(Map<String, Entry> map) {
        map.entrySet().removeIf(e -> e.getValue().expired());
    }
}

package com.meridian.adapters.out.redis;

import com.meridian.domain.ports.IdempotencyStore;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Production idempotency guard on Redis.
 *
 * <p>{@code SET key NX EX ttl} is the whole trick: the first request to
 * present an Idempotency-Key atomically claims it cluster-wide; every retry
 * (client timeout, double-click, network replay) sees the claim and receives
 * the stored response instead of re-executing a money movement.</p>
 */
@Component
@Profile("production")
public class RedisIdempotencyStore implements IdempotencyStore {

    private static final String CLAIM_PREFIX = "meridian:idem:claim:";
    private static final String RESPONSE_PREFIX = "meridian:idem:resp:";

    private final StringRedisTemplate redis;

    public RedisIdempotencyStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public boolean claim(String key, Duration ttl) {
        Boolean claimed = redis.opsForValue().setIfAbsent(CLAIM_PREFIX + key, "1", ttl);
        return Boolean.TRUE.equals(claimed);
    }

    @Override
    public void storeResponse(String key, String responseJson, Duration ttl) {
        redis.opsForValue().set(RESPONSE_PREFIX + key, responseJson, ttl);
    }

    @Override
    public String findResponse(String key) {
        return redis.opsForValue().get(RESPONSE_PREFIX + key);
    }
}

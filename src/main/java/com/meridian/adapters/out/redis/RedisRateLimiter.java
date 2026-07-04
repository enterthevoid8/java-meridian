package com.meridian.adapters.out.redis;

import com.meridian.domain.ports.RateLimiterPort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scripting.support.ResourceScriptSource;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Production rate limiter: token bucket implemented as a Redis Lua script.
 *
 * <p>Why Lua? The read-refill-decrement-write cycle must be atomic or two
 * concurrent requests can both spend the last token. Redis executes scripts
 * atomically, giving a correct, <em>cluster-wide</em> limiter with one round
 * trip — no locks, no race, shared by every Meridian instance.</p>
 */
@Component
@Profile("production")
public class RedisRateLimiter implements RateLimiterPort {

    private final StringRedisTemplate redis;
    private final DefaultRedisScript<Long> script;
    private final int capacity;
    private final int refillPerSecond;

    public RedisRateLimiter(StringRedisTemplate redis,
                            @Value("${meridian.rate-limit.capacity:50}") int capacity,
                            @Value("${meridian.rate-limit.refill-per-second:25}") int refillPerSecond) {
        this.redis = redis;
        this.capacity = capacity;
        this.refillPerSecond = refillPerSecond;
        this.script = new DefaultRedisScript<>();
        this.script.setScriptSource(new ResourceScriptSource(new ClassPathResource("lua/rate_limiter.lua")));
        this.script.setResultType(Long.class);
    }

    @Override
    public boolean tryAcquire(String clientKey) {
        Long allowed = redis.execute(
                script,
                List.of("meridian:rl:" + clientKey),
                String.valueOf(refillPerSecond),
                String.valueOf(capacity),
                String.valueOf(System.currentTimeMillis()));
        return allowed != null && allowed == 1L;
    }
}

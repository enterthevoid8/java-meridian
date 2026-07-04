package com.meridian.domain.ports;

/**
 * Port: token-bucket rate limiting keyed by client identity.
 *
 * production → Redis + Lua script (atomic, cluster-wide, survives restarts)
 * standalone → in-memory buckets  (per-instance)
 */
public interface RateLimiterPort {

    /** @return true if the request may proceed, false if throttled (→ 429). */
    boolean tryAcquire(String clientKey);
}

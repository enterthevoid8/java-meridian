package com.meridian.domain.ports;

import java.time.Duration;

/**
 * Port: at-most-once guard for client retries.
 *
 * A client sends `Idempotency-Key: <uuid>` with a mutating request. The first
 * request claims the key (SETNX in Redis / CAS map in standalone) and stores
 * its response; retries with the same key get the stored response back instead
 * of re-executing — the standard defence against double-submitted payments.
 */
public interface IdempotencyStore {

    /** @return true if this key was claimed NOW (first time seen). */
    boolean claim(String key, Duration ttl);

    /** Attach the response body produced by the first execution. */
    void storeResponse(String key, String responseJson, Duration ttl);

    /** @return the stored response, or null if (not yet) present. */
    String findResponse(String key);
}

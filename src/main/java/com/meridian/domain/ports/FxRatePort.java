package com.meridian.domain.ports;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Port: foreign-exchange rates from an external provider.
 *
 * The adapter wraps the remote call in Resilience4j (retry + circuit breaker)
 * and degrades to a static fallback table — the domain only ever sees a quote
 * and whether it is {@code live} or degraded.
 */
public interface FxRatePort {

    FxQuote quote(String base, String target);

    record FxQuote(String base, String target, BigDecimal rate, Instant asOf, boolean live) {}
}

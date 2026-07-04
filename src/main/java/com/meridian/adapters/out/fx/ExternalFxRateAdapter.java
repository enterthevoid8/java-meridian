package com.meridian.adapters.out.fx;

import com.fasterxml.jackson.databind.JsonNode;
import com.meridian.domain.ports.FxRatePort;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;

/**
 * FX rates from a real external provider (frankfurter.app — ECB data, free,
 * no API key) — wrapped in <strong>two nested layers of resilience</strong>:
 *
 * <ol>
 *   <li>{@code @Retry}: up to 3 attempts with a short pause — absorbs
 *       transient network blips.</li>
 *   <li>{@code @CircuitBreaker}: after 50% of a sliding window fails, the
 *       breaker OPENS and calls fail immediately for 10s — protecting our
 *       latency budget AND the struggling provider (no retry storms).
 *       Annotation order matters: CircuitBreaker(Retry(call)) — retries count
 *       as one breaker sample, and an open breaker skips retries entirely.</li>
 * </ol>
 *
 * <p>Both layers exhausted → {@link #fallbackQuote} serves a static rate
 * table marked {@code live=false}. A degraded quote beats a 500: callers
 * (StatementService) surface the staleness rather than hide the failure.</p>
 *
 * <p>Watch it live: {@code /actuator/health} exposes breaker state;
 * {@code /actuator/metrics/resilience4j.circuitbreaker.state} has the gauge.</p>
 */
@Component
public class ExternalFxRateAdapter implements FxRatePort {

    private static final Logger log = LoggerFactory.getLogger(ExternalFxRateAdapter.class);

    /** Deliberately conservative offline table (approx. rates, clearly non-live). */
    private static final Map<String, BigDecimal> USD_FALLBACK = Map.of(
            "INR", new BigDecimal("83.50"),
            "EUR", new BigDecimal("0.92"),
            "GBP", new BigDecimal("0.79"),
            "JPY", new BigDecimal("155.00"),
            "USD", BigDecimal.ONE);

    private final RestClient restClient;
    private final Clock clock;

    public ExternalFxRateAdapter(RestClient.Builder builder,
                                 Clock clock,
                                 @Value("${meridian.fx.base-url}") String baseUrl) {
        this.restClient = builder.baseUrl(baseUrl).build();
        this.clock = clock;
    }

    @Override
    @CircuitBreaker(name = "fx", fallbackMethod = "fallbackQuote")
    @Retry(name = "fx")
    public FxQuote quote(String base, String target) {
        JsonNode body = restClient.get()
                .uri("/latest?from={from}&to={to}", base, target)
                .retrieve()
                .body(JsonNode.class);

        if (body == null || body.path("rates").path(target).isMissingNode()) {
            throw new IllegalStateException("FX provider returned no rate for %s->%s".formatted(base, target));
        }
        BigDecimal rate = body.path("rates").path(target).decimalValue();
        return new FxQuote(base, target, rate, Instant.now(clock), true);
    }

    /**
     * Resilience4j fallback — same signature plus Throwable. Cross rates are
     * derived through USD (rate(b→t) = usd(t) / usd(b)).
     */
    @SuppressWarnings("unused")
    FxQuote fallbackQuote(String base, String target, Throwable cause) {
        log.warn("FX degraded ({}), serving static rate for {}->{}", cause.getClass().getSimpleName(), base, target);
        BigDecimal usdToBase = USD_FALLBACK.get(base.toUpperCase());
        BigDecimal usdToTarget = USD_FALLBACK.get(target.toUpperCase());
        if (usdToBase == null || usdToTarget == null) {
            throw new UnsupportedCurrencyPair(base, target);
        }
        BigDecimal cross = usdToTarget.divide(usdToBase, MathContext.DECIMAL64);
        return new FxQuote(base.toUpperCase(), target.toUpperCase(), cross, Instant.now(clock), false);
    }

    public static final class UnsupportedCurrencyPair extends RuntimeException {
        UnsupportedCurrencyPair(String base, String target) {
            super("No live or fallback rate for %s->%s".formatted(base, target));
        }
    }
}

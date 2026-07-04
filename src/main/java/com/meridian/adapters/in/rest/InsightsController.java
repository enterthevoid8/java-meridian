package com.meridian.adapters.in.rest;

import com.meridian.application.TransactionFeed;
import com.meridian.domain.ports.FxRatePort;
import com.meridian.domain.ports.FxRatePort.FxQuote;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * FX quotes (Resilience4j-protected external call) and the live SSE event
 * feed. Try the feed with:
 *   curl -N http://localhost:8080/api/v1/feed
 * then make a deposit in another terminal and watch it arrive.
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Insights", description = "FX rates and the live transaction event stream")
public class InsightsController {

    private final FxRatePort fxRates;
    private final TransactionFeed feed;

    public InsightsController(FxRatePort fxRates, TransactionFeed feed) {
        this.fxRates = fxRates;
        this.feed = feed;
    }

    @Operation(summary = "FX quote — live from the provider, or a static fallback when the circuit is open",
               description = "The `live` flag tells you which one you got.")
    @GetMapping("/fx/quote")
    public FxQuote quote(@RequestParam String base, @RequestParam String target) {
        return fxRates.quote(base.toUpperCase(), target.toUpperCase());
    }

    @Operation(summary = "Live transaction firehose (Server-Sent Events)")
    @GetMapping(value = "/feed", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter feed() {
        return feed.subscribe();
    }
}

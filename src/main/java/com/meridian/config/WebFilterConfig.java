package com.meridian.config;

import com.meridian.domain.ports.RateLimiterPort;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * The servlet filter chain, in explicit order:
 *
 *   (1) CorrelationIdFilter  — every request gets an ID, threaded through MDC
 *                              into logs, the event store, Kafka and SSE. This
 *                              is what makes "grep one request across the whole
 *                              system" possible.
 *   (2) ApiKeyFilter         — optional shared-secret gate (off by default;
 *                              set meridian.security.api-key to enable).
 *   (3) RateLimitFilter      — token bucket per client, behind the
 *                              RateLimiterPort (Redis Lua in production,
 *                              in-memory in standalone).
 *
 * All three are plain OncePerRequestFilters — no framework magic to unpack.
 */
@Configuration
public class WebFilterConfig {

    public static final String CORRELATION_HEADER = "X-Correlation-Id";

    // ── (1) correlation ─────────────────────────────────────────────────

    @Bean
    public FilterRegistrationBean<OncePerRequestFilter> correlationIdFilter() {
        OncePerRequestFilter filter = new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                            FilterChain chain) throws ServletException, IOException {
                String incoming = request.getHeader(CORRELATION_HEADER);
                String correlationId = (incoming == null || incoming.isBlank())
                        ? UUID.randomUUID().toString().substring(0, 8)
                        : incoming;
                MDC.put("correlationId", correlationId);
                response.setHeader(CORRELATION_HEADER, correlationId);
                try {
                    chain.doFilter(request, response);
                } finally {
                    MDC.remove("correlationId");
                }
            }
        };
        FilterRegistrationBean<OncePerRequestFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(1);
        return registration;
    }

    // ── (2) API key (opt-in) ────────────────────────────────────────────

    @Bean
    public FilterRegistrationBean<OncePerRequestFilter> apiKeyFilter(
            @Value("${meridian.security.api-key:}") String configuredKey) {

        OncePerRequestFilter filter = new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                            FilterChain chain) throws ServletException, IOException {
                String presented = request.getHeader("X-API-Key");
                if (!configuredKey.equals(presented)) {
                    reject(response, 401, "Missing or invalid X-API-Key header");
                    return;
                }
                chain.doFilter(request, response);
            }
        };
        FilterRegistrationBean<OncePerRequestFilter> registration = new FilterRegistrationBean<>(filter);
        registration.addUrlPatterns("/api/*");
        registration.setOrder(2);
        registration.setEnabled(configuredKey != null && !configuredKey.isBlank());
        return registration;
    }

    // ── (3) rate limiting ───────────────────────────────────────────────

    @Bean
    public FilterRegistrationBean<OncePerRequestFilter> rateLimitFilter(RateLimiterPort rateLimiter) {
        OncePerRequestFilter filter = new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                            FilterChain chain) throws ServletException, IOException {
                String apiKey = request.getHeader("X-API-Key");
                String clientKey = (apiKey != null && !apiKey.isBlank()) ? apiKey : request.getRemoteAddr();
                if (!rateLimiter.tryAcquire(clientKey)) {
                    response.setHeader("Retry-After", "1");
                    reject(response, 429, "Rate limit exceeded — slow down");
                    return;
                }
                chain.doFilter(request, response);
            }
        };
        FilterRegistrationBean<OncePerRequestFilter> registration = new FilterRegistrationBean<>(filter);
        registration.addUrlPatterns("/api/*");
        registration.setOrder(3);
        return registration;
    }

    private static void reject(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.getWriter().write("{\"status\":%d,\"message\":\"%s\"}".formatted(status, message));
    }
}

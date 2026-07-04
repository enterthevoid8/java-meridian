package com.meridian.adapters.in.rest;

import com.meridian.domain.model.DomainExceptions.AccountNotFound;
import com.meridian.domain.model.DomainExceptions.BusinessRuleViolation;
import com.meridian.domain.model.DomainExceptions.ConcurrencyConflict;
import com.meridian.domain.model.Money.CurrencyMismatchException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.List;

/**
 * One translation table from domain language to HTTP language:
 *
 * <pre>
 *   AccountNotFound         → 404   (the resource doesn't exist)
 *   BusinessRuleViolation   → 422   (well-formed request, domain said no —
 *                                    insufficient funds, closed account, ...)
 *   ConcurrencyConflict     → 409   (lost an optimistic race after retries;
 *                                    client may safely retry)
 *   validation failures     → 400   (malformed request)
 * </pre>
 *
 * <p>422 vs 400 is a distinction worth defending: a rejected withdrawal is not
 * a malformed request, and clients automate very different responses to the
 * two (fix the payload vs. surface a business error to the user).</p>
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    public record ApiError(Instant timestamp, int status, String error,
                           String message, String correlationId, List<String> details) {

        static ApiError of(HttpStatus status, String message, List<String> details) {
            return new ApiError(Instant.now(), status.value(), status.getReasonPhrase(),
                    message, MDC.get("correlationId"), details);
        }
    }

    @ExceptionHandler({AccountNotFound.class, java.util.NoSuchElementException.class})
    public ResponseEntity<ApiError> notFound(RuntimeException e) {
        return respond(HttpStatus.NOT_FOUND, e.getMessage(), null);
    }

    @ExceptionHandler({BusinessRuleViolation.class, CurrencyMismatchException.class})
    public ResponseEntity<ApiError> businessRule(RuntimeException e) {
        return respond(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage(), null);
    }

    @ExceptionHandler(ConcurrencyConflict.class)
    public ResponseEntity<ApiError> conflict(ConcurrencyConflict e) {
        return respond(HttpStatus.CONFLICT,
                e.getMessage() + " — safe to retry the request", null);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> validation(MethodArgumentNotValidException e) {
        List<String> details = e.getBindingResult().getFieldErrors().stream()
                .map(fe -> fe.getField() + ": " + fe.getDefaultMessage())
                .toList();
        return respond(HttpStatus.BAD_REQUEST, "Validation failed", details);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, IllegalArgumentException.class})
    public ResponseEntity<ApiError> badRequest(Exception e) {
        return respond(HttpStatus.BAD_REQUEST, e.getMessage(), null);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> unexpected(Exception e) {
        log.error("Unhandled exception", e);
        return respond(HttpStatus.INTERNAL_SERVER_ERROR,
                "Unexpected error — check server logs with the correlation id", null);
    }

    private static ResponseEntity<ApiError> respond(HttpStatus status, String message, List<String> details) {
        return ResponseEntity.status(status).body(ApiError.of(status, message, details));
    }
}

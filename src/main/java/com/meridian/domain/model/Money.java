package com.meridian.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;

/**
 * Immutable Money value object.
 *
 * <p>Amounts are stored as {@code long} minor units (paise, cents) — the only
 * safe representation for financial arithmetic. {@code double} is forbidden in
 * this codebase for money, and {@link BigDecimal} appears only at the API edge
 * when converting to/from human-readable decimals.</p>
 *
 * <p>All arithmetic is currency-checked: adding USD to INR throws instead of
 * silently producing garbage. This is DDD's "make illegal states
 * unrepresentable" applied to the most dangerous primitive in banking.</p>
 */
public record Money(long minorUnits, String currency) {

    public Money {
        if (currency == null || currency.length() != 3) {
            throw new IllegalArgumentException("Currency must be a 3-letter ISO code, got: " + currency);
        }
        currency = currency.toUpperCase();
    }

    public static Money zero(String currency) {
        return new Money(0, currency);
    }

    /** API-edge factory: converts a decimal amount using the currency's real fraction digits. */
    public static Money of(BigDecimal amount, String currency) {
        int digits = Currency.getInstance(currency.toUpperCase()).getDefaultFractionDigits();
        long minor = amount.movePointRight(digits).setScale(0, RoundingMode.UNNECESSARY).longValueExact();
        return new Money(minor, currency);
    }

    public Money plus(Money other) {
        requireSameCurrency(other);
        return new Money(Math.addExact(minorUnits, other.minorUnits), currency);
    }

    public Money minus(Money other) {
        requireSameCurrency(other);
        return new Money(Math.subtractExact(minorUnits, other.minorUnits), currency);
    }

    public boolean isNegative()          { return minorUnits < 0; }
    public boolean isPositive()          { return minorUnits > 0; }
    public boolean covers(Money other)   { requireSameCurrency(other); return minorUnits >= other.minorUnits; }

    /** Human-readable decimal, e.g. minor=12345 USD → 123.45 */
    public BigDecimal toDecimal() {
        int digits = Currency.getInstance(currency).getDefaultFractionDigits();
        return BigDecimal.valueOf(minorUnits).movePointLeft(digits);
    }

    private void requireSameCurrency(Money other) {
        if (!currency.equals(other.currency)) {
            throw new CurrencyMismatchException(currency, other.currency);
        }
    }

    /** Thrown when arithmetic mixes currencies — a bug, never a user error. */
    public static final class CurrencyMismatchException extends RuntimeException {
        public CurrencyMismatchException(String a, String b) {
            super("Currency mismatch: %s vs %s".formatted(a, b));
        }
    }

    @Override
    public String toString() {
        return toDecimal() + " " + currency;
    }
}

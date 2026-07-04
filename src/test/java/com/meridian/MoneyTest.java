package com.meridian;

import com.meridian.domain.model.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class MoneyTest {

    @Test
    void convertsDecimalToMinorUnitsUsingCurrencyFractionDigits() {
        assertEquals(12345, Money.of(new BigDecimal("123.45"), "USD").minorUnits());
        assertEquals(500,   Money.of(new BigDecimal("5.00"), "INR").minorUnits());
        // JPY has zero fraction digits
        assertEquals(150,   Money.of(new BigDecimal("150"), "JPY").minorUnits());
    }

    @Test
    void arithmeticIsExactAndRoundTrips() {
        Money a = Money.of(new BigDecimal("10.50"), "USD");
        Money b = Money.of(new BigDecimal("2.25"), "USD");
        assertEquals(new BigDecimal("12.75"), a.plus(b).toDecimal());
        assertEquals(new BigDecimal("8.25"),  a.minus(b).toDecimal());
    }

    @Test
    void refusesCrossCurrencyArithmetic() {
        Money usd = Money.of(BigDecimal.TEN, "USD");
        Money inr = Money.of(BigDecimal.TEN, "INR");
        assertThrows(Money.CurrencyMismatchException.class, () -> usd.plus(inr));
    }

    @Test
    void coversChecksSufficiency() {
        Money balance = new Money(1000, "USD");
        assertTrue(balance.covers(new Money(1000, "USD")));
        assertFalse(balance.covers(new Money(1001, "USD")));
    }

    @Test
    void rejectsBadCurrencyCodes() {
        assertThrows(IllegalArgumentException.class, () -> new Money(1, "US"));
        assertThrows(IllegalArgumentException.class, () -> new Money(1, null));
    }
}

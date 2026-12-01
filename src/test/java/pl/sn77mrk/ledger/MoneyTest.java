package pl.sn77mrk.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class MoneyTest {

    @ParameterizedTest
    @CsvSource({"10,10.00", "10.5,10.50", "0.1,0.10", "1234.56,1234.56", "-3,-3.00"})
    void normalisesToTwoDecimals(String in, String expected) {
        assertEquals(expected, Money.of(in, "PLN").amount().toPlainString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.001", "0.005", "abc", "", "1e-3x"})
    void rejectsBadAmounts(String in) {
        assertThrows(IllegalArgumentException.class, () -> Money.of(in, "PLN"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"pln", "PL", "PLNN", "", "P1N"})
    void rejectsBadCurrency(String cur) {
        assertThrows(IllegalArgumentException.class, () -> Money.of("1", cur));
    }

    @Test
    void arithmeticIsExactWhereDoublesAreNot() {
        Money sum = Money.of("0.10", "EUR").plus(Money.of("0.20", "EUR"));
        assertEquals(Money.of("0.30", "EUR"), sum);
        assertEquals(Money.of("-0.10", "EUR"), Money.of("0.10", "EUR").minus(Money.of("0.20", "EUR")));
    }

    @Test
    void mixingCurrenciesFails() {
        assertThrows(IllegalArgumentException.class, () -> Money.of("1", "EUR").plus(Money.of("1", "PLN")));
        assertThrows(IllegalArgumentException.class, () -> Money.of("1", "EUR").compareTo(Money.of("1", "PLN")));
    }

    @Test
    void equalityIgnoresInputScale() {
        assertEquals(Money.of("5", "PLN"), Money.of("5.00", "PLN"));
        assertEquals(Money.of("5", "PLN").hashCode(), Money.of("5.00", "PLN").hashCode());
    }

    @Test
    void signPredicates() {
        assertTrue(Money.of("0.01", "PLN").isPositive());
        assertFalse(Money.zero("PLN").isPositive());
        assertTrue(Money.of("-0.01", "PLN").isNegative());
    }
}

package pl.sn77mrk.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import pl.sn77mrk.ledger.TransferResult.Reason;
import pl.sn77mrk.ledger.TransferRule.TransferContext;

class RulesTest {
    private static final Instant T0 = Instant.parse("2026-12-01T10:00:00Z");

    private static TransferContext ctx(String amount, String cur, String fromBal, String toBal) {
        var req = new TransferRequest("k", "A", "B", Money.of(amount, cur));
        return new TransferContext(req, new Account("A", Money.of(fromBal, "PLN")), new Account("B", Money.of(toBal, "PLN")), T0);
    }

    private static Optional<Reason> reason(TransferRule r, TransferContext c) {
        return r.check(c).map(TransferResult.Rejected::reason);
    }

    @Test
    void positiveAmount() {
        assertEquals(Optional.of(Reason.INVALID_AMOUNT), reason(Rules.positiveAmount(), ctx("0", "PLN", "10", "0")));
        assertEquals(Optional.of(Reason.INVALID_AMOUNT), reason(Rules.positiveAmount(), ctx("-1", "PLN", "10", "0")));
        assertEquals(Optional.empty(), reason(Rules.positiveAmount(), ctx("0.01", "PLN", "10", "0")));
    }

    @Test
    void sameAccount() {
        var req = new TransferRequest("k", "A", "A", Money.of("1", "PLN"));
        var c = new TransferContext(req, new Account("A", Money.of("5", "PLN")), new Account("A", Money.of("5", "PLN")), T0);
        assertEquals(Optional.of(Reason.SAME_ACCOUNT), reason(Rules.differentAccounts(), c));
        assertEquals(Optional.empty(), reason(Rules.differentAccounts(), ctx("1", "PLN", "5", "5")));
    }

    @Test
    void currencyMismatch() {
        assertEquals(Optional.of(Reason.CURRENCY_MISMATCH), reason(Rules.sameCurrency(), ctx("1", "EUR", "5", "5")));
        assertEquals(Optional.empty(), reason(Rules.sameCurrency(), ctx("1", "PLN", "5", "5")));
    }

    @Test
    void sufficientFundsAllowsSpendingTheWholeBalance() {
        assertEquals(Optional.empty(), reason(Rules.sufficientFunds(), ctx("10", "PLN", "10", "0")));
        assertEquals(Optional.of(Reason.INSUFFICIENT_FUNDS), reason(Rules.sufficientFunds(), ctx("10.01", "PLN", "10", "0")));
    }

    @Test
    void maxAmountBoundary() {
        var rule = Rules.maxAmount(Money.of("100", "PLN"));
        assertEquals(Optional.empty(), reason(rule, ctx("100", "PLN", "500", "0")));
        assertEquals(Optional.of(Reason.LIMIT_EXCEEDED), reason(rule, ctx("100.01", "PLN", "500", "0")));
    }

    @Test
    void velocityWindowSlides() {
        var rule = Rules.velocity(2, Duration.ofMinutes(1));
        var base = ctx("1", "PLN", "50", "0");
        assertTrue(rule.check(base).isEmpty());
        rule.record("A", T0);
        rule.record("A", T0.plusSeconds(10));
        var third = new TransferContext(base.request(), base.from(), base.to(), T0.plusSeconds(20));
        assertEquals(Optional.of(Reason.VELOCITY_EXCEEDED), reason(rule, third));
        // 61 s after the first one it has left the window, the second is still inside: one slot is free again
        var later = new TransferContext(base.request(), base.from(), base.to(), T0.plusSeconds(61));
        assertTrue(rule.check(later).isEmpty());
    }

    @Test
    void velocityIsPerSourceAccount() {
        var rule = Rules.velocity(1, Duration.ofMinutes(1));
        rule.record("A", T0);
        var other = new TransferContext(new TransferRequest("k", "Z", "B", Money.of("1", "PLN")),
                new Account("Z", Money.of("5", "PLN")), new Account("B", Money.of("0", "PLN")), T0);
        assertTrue(rule.check(other).isEmpty());
    }

    @Test
    void velocityNeedsPositiveLimit() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> Rules.velocity(0, Duration.ofMinutes(1)));
    }
}

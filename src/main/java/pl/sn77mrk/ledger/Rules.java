package pl.sn77mrk.ledger;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import pl.sn77mrk.ledger.TransferResult.Reason;
import pl.sn77mrk.ledger.TransferResult.Rejected;

/** The built-in rules. */
public final class Rules {
    private Rules() {}

    public static TransferRule positiveAmount() {
        return c -> c.request().amount().isPositive()
                ? Optional.empty()
                : Optional.of(new Rejected(Reason.INVALID_AMOUNT, "amount must be positive"));
    }

    public static TransferRule differentAccounts() {
        return c -> c.request().from().equals(c.request().to())
                ? Optional.of(new Rejected(Reason.SAME_ACCOUNT, "source and target are the same account"))
                : Optional.empty();
    }

    public static TransferRule sameCurrency() {
        return c -> c.request().amount().sameCurrency(c.from().balance()) && c.request().amount().sameCurrency(c.to().balance())
                ? Optional.empty()
                : Optional.of(new Rejected(Reason.CURRENCY_MISMATCH, "transfer, source and target must share one currency"));
    }

    public static TransferRule sufficientFunds() {
        return c -> c.from().balance().compareTo(c.request().amount()) >= 0
                ? Optional.empty()
                : Optional.of(new Rejected(Reason.INSUFFICIENT_FUNDS, "balance " + c.from().balance() + " is below " + c.request().amount()));
    }

    public static TransferRule maxAmount(Money limit) {
        return c -> !c.request().amount().sameCurrency(limit) || c.request().amount().compareTo(limit) <= 0
                ? Optional.empty()
                : Optional.of(new Rejected(Reason.LIMIT_EXCEEDED, "single transfer limit is " + limit));
    }

    /**
     * Velocity check: at most {@code maxTransfers} accepted transfers per source account inside a sliding window.
     * Stateful, so the ledger must call {@link TransferRule#check} and {@link VelocityRule#record} under its own lock.
     */
    public static VelocityRule velocity(int maxTransfers, Duration window) {
        return new VelocityRule(maxTransfers, window);
    }

    public static final class VelocityRule implements TransferRule {
        private final int max;
        private final Duration window;
        private final Map<String, Deque<Instant>> seen = new HashMap<>();

        VelocityRule(int max, Duration window) {
            if (max < 1) {
                throw new IllegalArgumentException("max must be >= 1");
            }
            this.max = max;
            this.window = window;
        }

        @Override
        public Optional<Rejected> check(TransferContext c) {
            Deque<Instant> q = seen.computeIfAbsent(c.request().from(), k -> new ArrayDeque<>());
            Instant cutoff = c.now().minus(window);
            while (!q.isEmpty() && !q.peekFirst().isAfter(cutoff)) {
                q.pollFirst();
            }
            return q.size() >= max
                    ? Optional.of(new Rejected(Reason.VELOCITY_EXCEEDED, "more than " + max + " transfers in " + window))
                    : Optional.empty();
        }

        /** Called by the ledger after a transfer was committed. */
        void record(String from, Instant at) {
            seen.computeIfAbsent(from, k -> new ArrayDeque<>()).addLast(at);
        }
    }

    public static List<TransferRule> defaults(Money limit) {
        return List.of(positiveAmount(), differentAccounts(), sameCurrency(), maxAmount(limit), sufficientFunds());
    }
}

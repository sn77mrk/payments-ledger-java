package pl.sn77mrk.ledger;

import java.util.Objects;

/** Account snapshot. Instances are immutable; the repository stores the latest snapshot. */
public record Account(String id, Money balance) {

    public Account {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(balance, "balance");
        if (id.isBlank()) {
            throw new IllegalArgumentException("account id must not be blank");
        }
    }

    public Account debit(Money m) {
        return new Account(id, balance.minus(m));
    }

    public Account credit(Money m) {
        return new Account(id, balance.plus(m));
    }
}

package pl.sn77mrk.ledger;

import java.util.Optional;

/** Persistence port. The in-memory implementation is enough for the tests; a JDBC one would implement the same interface. */
public interface AccountRepository {
    Optional<Account> find(String id);

    void save(Account account);
}

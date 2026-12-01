package pl.sn77mrk.ledger;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public class InMemoryAccountRepository implements AccountRepository {
    private final Map<String, Account> accounts = new ConcurrentHashMap<>();

    @Override
    public Optional<Account> find(String id) {
        return Optional.ofNullable(accounts.get(id));
    }

    @Override
    public void save(Account account) {
        accounts.put(account.id(), account);
    }

    /** Sum of all balances in one currency, used by the conservation-of-money tests. */
    public Money total(String currency) {
        return accounts.values().stream()
                .map(Account::balance)
                .filter(b -> b.currency().equals(currency))
                .reduce(Money.zero(currency), Money::plus);
    }
}

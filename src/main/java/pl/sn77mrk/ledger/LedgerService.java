package pl.sn77mrk.ledger;

import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import pl.sn77mrk.ledger.TransferResult.Completed;
import pl.sn77mrk.ledger.TransferResult.Reason;
import pl.sn77mrk.ledger.TransferResult.Rejected;

/**
 * Moves money between accounts.
 *
 * <ul>
 *   <li>Validation is a chain of {@link TransferRule}s; the first rejection wins and nothing is written.</li>
 *   <li>Both balances change inside one critical section, so concurrent transfers cannot lose or create money.</li>
 *   <li>The idempotency key makes retries safe: the same key and payload returns the first result without
 *       applying it twice; the same key with a different payload is rejected.</li>
 *   <li>The event is published after the state change; a failing publisher does not undo the committed transfer.</li>
 * </ul>
 */
public class LedgerService {
    private record Stored(TransferRequest request, TransferResult result) {}

    private final AccountRepository accounts;
    private final EventPublisher events;
    private final List<TransferRule> rules;
    private final Clock clock;
    private final Supplier<String> ids;
    private final Map<String, Stored> byKey = new HashMap<>();
    private final Object lock = new Object();

    public LedgerService(AccountRepository accounts, EventPublisher events, List<TransferRule> rules,
                         Clock clock, Supplier<String> ids) {
        this.accounts = accounts;
        this.events = events;
        this.rules = List.copyOf(rules);
        this.clock = clock;
        this.ids = ids;
    }

    public TransferResult transfer(TransferRequest req) {
        TransferEvent toPublish;
        TransferResult result;
        synchronized (lock) {
            Stored previous = byKey.get(req.idempotencyKey());
            if (previous != null) {
                return previous.request().equals(req)
                        ? previous.result()
                        : new Rejected(Reason.IDEMPOTENCY_CONFLICT, "key already used with a different request");
            }
            Optional<Account> from = accounts.find(req.from());
            Optional<Account> to = accounts.find(req.to());
            if (from.isEmpty() || to.isEmpty()) {
                // A missing account is not remembered: the client may retry after the account exists.
                return new Rejected(Reason.UNKNOWN_ACCOUNT, "unknown account: " + (from.isEmpty() ? req.from() : req.to()));
            }
            var ctx = new TransferRule.TransferContext(req, from.get(), to.get(), clock.instant());
            Optional<Rejected> rejection = Optional.empty();
            for (TransferRule rule : rules) {
                rejection = rule.check(ctx);
                if (rejection.isPresent()) {
                    break;
                }
            }
            if (rejection.isPresent()) {
                result = rejection.get();
                toPublish = null;
            } else {
                accounts.save(from.get().debit(req.amount()));
                accounts.save(to.get().credit(req.amount()));
                for (TransferRule rule : rules) {
                    if (rule instanceof Rules.VelocityRule v) {
                        v.record(req.from(), ctx.now());
                    }
                }
                String id = ids.get();
                result = new Completed(id, req.amount());
                toPublish = new TransferEvent(id, req.from(), req.to(), req.amount(), ctx.now());
            }
            byKey.put(req.idempotencyKey(), new Stored(req, result));
        }
        if (toPublish != null) {
            try {
                events.publish(toPublish);
            } catch (RuntimeException ignored) {
                // The transfer is already committed; a real system would retry through an outbox table.
            }
        }
        return result;
    }

    public Optional<Money> balance(String accountId) {
        return accounts.find(accountId).map(Account::balance);
    }
}

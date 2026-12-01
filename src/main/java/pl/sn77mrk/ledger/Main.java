package pl.sn77mrk.ledger;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Demo entry point: two seeded accounts, a 10 000 PLN single-transfer limit and 5 transfers per minute. */
public final class Main {
    private Main() {}

    public static void main(String[] args) throws Exception {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8080;
        var repo = new InMemoryAccountRepository();
        repo.save(new Account("PL-001", Money.of("5000.00", "PLN")));
        repo.save(new Account("PL-002", Money.of("250.00", "PLN")));
        var bus = new InMemoryEventBus();
        bus.subscribe(e -> System.out.println("event " + e));
        List<TransferRule> rules = new ArrayList<>(Rules.defaults(Money.of("10000.00", "PLN")));
        rules.add(Rules.velocity(5, Duration.ofMinutes(1)));
        var ledger = new LedgerService(repo, bus, rules, Clock.systemUTC(), () -> UUID.randomUUID().toString());
        var api = new HttpApi(ledger, port).start();
        System.out.println("listening on http://127.0.0.1:" + api.port());
    }
}

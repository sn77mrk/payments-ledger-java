package pl.sn77mrk.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

class ConcurrencyTest {

    @Test
    void moneyIsConservedAndNoBalanceGoesNegativeUnderContention() throws Exception {
        var repo = new InMemoryAccountRepository();
        String[] ids = {"A", "B", "C", "D"};
        for (String id : ids) {
            repo.save(new Account(id, Money.of("100.00", "PLN")));
        }
        var counter = new AtomicInteger();
        var ledger = new LedgerService(repo, e -> { }, Rules.defaults(Money.of("1000", "PLN")), Clock.systemUTC(),
                () -> "T" + counter.incrementAndGet());

        int threads = 16;
        int perThread = 400;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> done = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            final int seed = t;
            done.add(pool.submit(() -> {
                start.await();
                var rnd = new java.util.Random(seed);
                int ok = 0;
                for (int i = 0; i < perThread; i++) {
                    String from = ids[rnd.nextInt(ids.length)];
                    String to = ids[rnd.nextInt(ids.length)];
                    String amount = (rnd.nextInt(60) + 1) + ".00";
                    var r = ledger.transfer(new TransferRequest("k-" + seed + "-" + i, from, to, Money.of(amount, "PLN")));
                    if (r.isCompleted()) {
                        ok++;
                    }
                }
                return ok;
            }));
        }
        start.countDown();
        int completed = 0;
        for (Future<Integer> f : done) {
            completed += f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertEquals(Money.of("400.00", "PLN"), repo.total("PLN"), "total money must not change");
        for (String id : ids) {
            assertFalse(ledger.balance(id).orElseThrow().isNegative(), id + " went negative");
        }
        assertTrue(completed > 0 && completed < threads * perThread, "some, but not all, transfers should be rejected: " + completed);
        assertEquals(completed, counter.get(), "one transfer id per completed transfer");
    }

    @Test
    void sameKeyFromManyThreadsAppliesExactlyOnce() throws Exception {
        var repo = new InMemoryAccountRepository();
        repo.save(new Account("A", Money.of("100.00", "PLN")));
        repo.save(new Account("B", Money.zero("PLN")));
        var published = new AtomicInteger();
        var ledger = new LedgerService(repo, e -> published.incrementAndGet(), Rules.defaults(Money.of("1000", "PLN")),
                Clock.systemUTC(), () -> "T");
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<TransferResult>> fs = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            fs.add(pool.submit(() -> {
                start.await();
                return ledger.transfer(new TransferRequest("same", "A", "B", Money.of("10", "PLN")));
            }));
        }
        start.countDown();
        for (Future<TransferResult> f : fs) {
            assertTrue(f.get(10, TimeUnit.SECONDS).isCompleted());
        }
        pool.shutdown();
        assertEquals(Money.of("90.00", "PLN"), ledger.balance("A").orElseThrow());
        assertEquals(1, published.get());
    }
}

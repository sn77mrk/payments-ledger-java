package pl.sn77mrk.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

class EventBusTest {
    private static final TransferEvent EVENT =
            new TransferEvent("T1", "A", "B", Money.of("1", "PLN"), Instant.parse("2026-12-01T10:00:00Z"));

    @Test
    void deliversToAllSubscribersInOrder() {
        var bus = new InMemoryEventBus();
        List<String> log = new ArrayList<>();
        bus.subscribe(e -> log.add("first:" + e.transferId()));
        bus.subscribe(e -> log.add("second:" + e.transferId()));
        bus.publish(EVENT);
        assertEquals(List.of("first:T1", "second:T1"), log);
    }

    @Test
    @SuppressWarnings("unchecked")
    void aFailingSubscriberDoesNotStopTheOthersAndIsRecorded() {
        var bus = new InMemoryEventBus();
        Consumer<TransferEvent> good = mock(Consumer.class);
        bus.subscribe(e -> {
            throw new IllegalStateException("boom");
        });
        bus.subscribe(good);

        bus.publish(EVENT);

        verify(good).accept(any());
        assertEquals(1, bus.deliveryFailures().size());
        assertEquals("boom", bus.deliveryFailures().get(0).getMessage());
    }

    @Test
    void ledgerAndBusWorkTogether() {
        var repo = new InMemoryAccountRepository();
        repo.save(new Account("A", Money.of("10", "PLN")));
        repo.save(new Account("B", Money.zero("PLN")));
        var bus = new InMemoryEventBus();
        List<TransferEvent> audit = new ArrayList<>();
        bus.subscribe(audit::add);
        var ledger = new LedgerService(repo, bus, Rules.defaults(Money.of("100", "PLN")),
                java.time.Clock.fixed(EVENT.at(), java.time.ZoneOffset.UTC), () -> "T1");

        ledger.transfer(new TransferRequest("k", "A", "B", Money.of("1", "PLN")));

        assertEquals(List.of(EVENT), audit);
    }
}

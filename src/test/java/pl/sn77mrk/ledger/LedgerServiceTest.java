package pl.sn77mrk.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import pl.sn77mrk.ledger.TransferResult.Completed;
import pl.sn77mrk.ledger.TransferResult.Reason;
import pl.sn77mrk.ledger.TransferResult.Rejected;

class LedgerServiceTest {
    private static final Instant T0 = Instant.parse("2026-12-01T10:00:00Z");

    private InMemoryAccountRepository repo;
    private EventPublisher publisher;
    private LedgerService ledger;
    private final AtomicInteger seq = new AtomicInteger();

    @BeforeEach
    void setUp() {
        repo = new InMemoryAccountRepository();
        repo.save(new Account("A", Money.of("100.00", "PLN")));
        repo.save(new Account("B", Money.of("20.00", "PLN")));
        repo.save(new Account("E", Money.of("100.00", "EUR")));
        publisher = mock(EventPublisher.class);
        ledger = new LedgerService(repo, publisher, Rules.defaults(Money.of("1000", "PLN")),
                Clock.fixed(T0, ZoneOffset.UTC), () -> "T" + seq.incrementAndGet());
    }

    private static TransferRequest req(String key, String from, String to, String amount, String cur) {
        return new TransferRequest(key, from, to, Money.of(amount, cur));
    }

    @Test
    void successfulTransferMovesMoneyAndPublishesOneEvent() {
        TransferResult r = ledger.transfer(req("k1", "A", "B", "30.50", "PLN"));

        Completed done = assertInstanceOf(Completed.class, r);
        assertEquals("T1", done.transferId());
        assertEquals(Money.of("69.50", "PLN"), ledger.balance("A").orElseThrow());
        assertEquals(Money.of("50.50", "PLN"), ledger.balance("B").orElseThrow());

        ArgumentCaptor<TransferEvent> captor = ArgumentCaptor.forClass(TransferEvent.class);
        verify(publisher, times(1)).publish(captor.capture());
        TransferEvent e = captor.getValue();
        assertEquals("T1", e.transferId());
        assertEquals("A", e.from());
        assertEquals("B", e.to());
        assertEquals(Money.of("30.50", "PLN"), e.amount());
        assertEquals(T0, e.at());
    }

    @Test
    void rejectedTransferChangesNothingAndPublishesNothing() {
        TransferResult r = ledger.transfer(req("k1", "A", "B", "100.01", "PLN"));

        assertEquals(Reason.INSUFFICIENT_FUNDS, assertInstanceOf(Rejected.class, r).reason());
        assertEquals(Money.of("100.00", "PLN"), ledger.balance("A").orElseThrow());
        assertEquals(Money.of("20.00", "PLN"), ledger.balance("B").orElseThrow());
        verify(publisher, never()).publish(any());
    }

    @Test
    void rejectionDoesNotWriteToTheRepository() {
        AccountRepository spyRepo = mock(AccountRepository.class);
        when(spyRepo.find("A")).thenReturn(Optional.of(new Account("A", Money.of("1", "PLN"))));
        when(spyRepo.find("B")).thenReturn(Optional.of(new Account("B", Money.of("1", "PLN"))));
        var l = new LedgerService(spyRepo, publisher, Rules.defaults(Money.of("1000", "PLN")), Clock.fixed(T0, ZoneOffset.UTC), () -> "x");

        l.transfer(req("k", "A", "B", "5", "PLN"));

        verify(spyRepo, never()).save(any());
    }

    @Test
    void unknownAccountIsReportedAndNotRemembered() {
        TransferResult r = ledger.transfer(req("k1", "A", "NOPE", "1", "PLN"));
        assertEquals(Reason.UNKNOWN_ACCOUNT, assertInstanceOf(Rejected.class, r).reason());

        repo.save(new Account("NOPE", Money.of("0", "PLN")));
        assertTrue(ledger.transfer(req("k1", "A", "NOPE", "1", "PLN")).isCompleted(), "same key may be retried once the account exists");
    }

    @Test
    void currencyMismatchIsRejected() {
        TransferResult r = ledger.transfer(req("k1", "A", "E", "1", "PLN"));
        assertEquals(Reason.CURRENCY_MISMATCH, assertInstanceOf(Rejected.class, r).reason());
    }

    @Test
    void retryWithSameKeyAndPayloadReturnsFirstResultWithoutApplyingTwice() {
        TransferResult first = ledger.transfer(req("k1", "A", "B", "10", "PLN"));
        TransferResult second = ledger.transfer(req("k1", "A", "B", "10", "PLN"));

        assertEquals(first, second);
        assertEquals(Money.of("90.00", "PLN"), ledger.balance("A").orElseThrow());
        verify(publisher, times(1)).publish(any());
    }

    @Test
    void sameKeyWithDifferentPayloadIsAConflict() {
        ledger.transfer(req("k1", "A", "B", "10", "PLN"));
        TransferResult r = ledger.transfer(req("k1", "A", "B", "11", "PLN"));

        assertEquals(Reason.IDEMPOTENCY_CONFLICT, assertInstanceOf(Rejected.class, r).reason());
        assertEquals(Money.of("90.00", "PLN"), ledger.balance("A").orElseThrow());
    }

    @Test
    void rejectedResultsAreAlsoIdempotent() {
        TransferResult first = ledger.transfer(req("k1", "A", "B", "5000", "PLN"));
        repo.save(new Account("A", Money.of("9999", "PLN")));
        TransferResult second = ledger.transfer(req("k1", "A", "B", "5000", "PLN"));
        assertEquals(first, second);
    }

    @Test
    void failingPublisherDoesNotUndoTheCommittedTransfer() {
        doThrow(new IllegalStateException("broker down")).when(publisher).publish(any());

        TransferResult r = ledger.transfer(req("k1", "A", "B", "10", "PLN"));

        assertTrue(r.isCompleted());
        assertEquals(Money.of("90.00", "PLN"), ledger.balance("A").orElseThrow());
    }

    @Test
    void velocityRuleBlocksTheThirdTransferInsideTheWindowAndFreesUpLater() {
        List<TransferRule> rules = new ArrayList<>(Rules.defaults(Money.of("1000", "PLN")));
        rules.add(Rules.velocity(2, Duration.ofMinutes(1)));
        var mutableClock = new MutableClock(T0);
        var l = new LedgerService(repo, publisher, rules, mutableClock, () -> "id" + seq.incrementAndGet());

        assertTrue(l.transfer(req("a", "A", "B", "1", "PLN")).isCompleted());
        assertTrue(l.transfer(req("b", "A", "B", "1", "PLN")).isCompleted());
        TransferResult third = l.transfer(req("c", "A", "B", "1", "PLN"));
        assertEquals(Reason.VELOCITY_EXCEEDED, assertInstanceOf(Rejected.class, third).reason());

        mutableClock.advance(Duration.ofSeconds(61));
        assertTrue(l.transfer(req("d", "A", "B", "1", "PLN")).isCompleted());
        assertEquals(Money.of("97.00", "PLN"), l.balance("A").orElseThrow());
    }

    @Test
    void firstFailingRuleWinsAndLaterRulesAreNotConsulted() {
        TransferRule first = ctx -> Optional.of(new Rejected(Reason.LIMIT_EXCEEDED, "first"));
        TransferRule second = mock(TransferRule.class);
        var l = new LedgerService(repo, publisher, List.of(first, second), Clock.fixed(T0, ZoneOffset.UTC), () -> "x");

        TransferResult r = l.transfer(req("k", "A", "B", "1", "PLN"));

        assertEquals("first", assertInstanceOf(Rejected.class, r).detail());
        verify(second, never()).check(any());
    }

    /** Clock whose time the test moves forward by hand. */
    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant start) {
            this.now = start;
        }

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}

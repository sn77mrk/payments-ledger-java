package pl.sn77mrk.ledger;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Tiny publish/subscribe bus. A failing subscriber must never break the publisher or the other subscribers,
 * so each delivery is isolated and failures are collected for inspection.
 */
public class InMemoryEventBus implements EventPublisher {
    private final List<Consumer<TransferEvent>> subscribers = new CopyOnWriteArrayList<>();
    private final List<Throwable> deliveryFailures = new CopyOnWriteArrayList<>();

    public void subscribe(Consumer<TransferEvent> subscriber) {
        subscribers.add(subscriber);
    }

    @Override
    public void publish(TransferEvent event) {
        for (Consumer<TransferEvent> s : subscribers) {
            try {
                s.accept(event);
            } catch (RuntimeException e) {
                deliveryFailures.add(e);
            }
        }
    }

    public List<Throwable> deliveryFailures() {
        return List.copyOf(deliveryFailures);
    }
}

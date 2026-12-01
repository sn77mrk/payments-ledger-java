package pl.sn77mrk.ledger;

/** Messaging port (publisher side). */
public interface EventPublisher {
    void publish(TransferEvent event);
}

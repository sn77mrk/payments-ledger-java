package pl.sn77mrk.ledger;

import java.time.Instant;

/** Domain event emitted after a transfer has been committed. */
public record TransferEvent(String transferId, String from, String to, Money amount, Instant at) {}

package pl.sn77mrk.ledger;

import java.util.Objects;

/** A request to move money. The idempotency key makes client retries safe. */
public record TransferRequest(String idempotencyKey, String from, String to, Money amount) {

    public TransferRequest {
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(amount, "amount");
        if (idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("idempotencyKey must not be blank");
        }
    }
}

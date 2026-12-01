package pl.sn77mrk.ledger;

/** Outcome of a transfer: a sealed hierarchy of two records (Java 17 sealed types + records). */
public sealed interface TransferResult {

    enum Reason {
        INVALID_AMOUNT, SAME_ACCOUNT, UNKNOWN_ACCOUNT, CURRENCY_MISMATCH,
        INSUFFICIENT_FUNDS, LIMIT_EXCEEDED, VELOCITY_EXCEEDED, IDEMPOTENCY_CONFLICT
    }

    record Completed(String transferId, Money amount) implements TransferResult {}

    record Rejected(Reason reason, String detail) implements TransferResult {}

    default boolean isCompleted() {
        return this instanceof Completed;
    }
}

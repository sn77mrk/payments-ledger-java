package pl.sn77mrk.ledger;

import java.util.Optional;

/** One validation step. The ledger runs a chain of rules and stops at the first rejection (chain of responsibility / strategy). */
@FunctionalInterface
public interface TransferRule {
    Optional<TransferResult.Rejected> check(TransferContext ctx);

    /** Everything a rule may look at. */
    record TransferContext(TransferRequest request, Account from, Account to, java.time.Instant now) {}
}

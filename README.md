# payments-ledger-java

A small **Java 17** service that moves money between accounts: domain model, validation rules, idempotent transfers,
event publishing and an HTTP/JSON API, with a unit, mock-based and integration test suite and CI.
I wrote it to practise the core skills of a junior Java backend developer in banking: modern Java, JUnit 5, Mockito,
design patterns, messaging, HTTP and CI. **No framework** is used on purpose, so every piece is visible.

> Everything is in-memory demo code. There is no database, no real message broker and no authentication.
> Accounts and amounts are made up.

## What is inside

| Part | What it shows |
|---|---|
| `Money`, `Account`, `TransferRequest`, `TransferEvent` | Java 17 **records** with validation in compact constructors; `BigDecimal` with exactly two decimals (`0.10 + 0.20 = 0.30`), currency checks |
| `TransferResult` | **sealed interface** with two record cases (`Completed`, `Rejected`) |
| `TransferRule`, `Rules` | **Chain of responsibility / strategy**: positive amount, different accounts, one currency, single-transfer limit, sufficient funds, and a stateful sliding-window **velocity** rule |
| `LedgerService` | One critical section for validation + both balance updates; **idempotency keys** (same key + same payload returns the first result, same key + different payload is a conflict); events are published after commit and a failing publisher does not undo the transfer |
| `AccountRepository`, `EventPublisher` | **Ports** (interfaces) with in-memory implementations, so the service is tested with mocks and could get a JDBC adapter |
| `InMemoryEventBus` | Publish/subscribe; one failing subscriber cannot stop the others |
| `HttpApi`, `Json` | JDK `HttpServer` plus a small JSON reader/writer; status codes 201 / 400 / 404 / 405 / 409 / 422 |

## API

```
GET  /health                 -> 200 {"status":"UP"}
GET  /accounts/{id}          -> 200 {"id","amount","currency"} | 404
POST /transfers              -> 201 | 400 bad input | 404 unknown account | 409 key reused with another payload | 422 rule rejected
     {"idempotencyKey":"k1","from":"PL-001","to":"PL-002","amount":"125.50","currency":"PLN"}
```

## Run and test

```bash
mvn verify                                   # 64 tests, compiler warnings are errors
java -jar target/payments-ledger-java-1.0.0.jar 8080
curl -XPOST localhost:8080/transfers -d '{"idempotencyKey":"k1","from":"PL-001","to":"PL-002","amount":"125.50","currency":"PLN"}'
bash scripts/run_local.sh                    # same tests without Maven, using OS-packaged JUnit/Mockito jars
```

## Tests (64)

* **JUnit 5**: parameterised tests for money parsing/rounding/currency and for malformed JSON; boundary tests for every rule
  (spend the whole balance, exactly at the limit, window edge for the velocity rule).
* **Mockito**: `EventPublisher` is verified to be called exactly once with the right event (`ArgumentCaptor`), never on a rejection,
  never twice on a retry; a mocked `AccountRepository` proves a rejected transfer writes nothing; a throwing publisher is stubbed with
  `doThrow`; a mocked rule proves the chain stops at the first failure.
* **Concurrency**: 16 threads x 400 random transfers between 4 accounts: total money is unchanged, no balance goes negative; 8 threads
  sending the same idempotency key apply the transfer once and publish once.
* **Integration**: a real server on a free port, called with `java.net.http.HttpClient`.
* **Mutation check by hand**: I changed 8 lines of production code (`>=` to `>` in the funds rule, `<=` to `<` in the limit rule, removed the lock,
  removed the payload comparison for idempotency, dropped the credit, off-by-one in the velocity rule, dropped failure recording, removed the 409 mapping);
  the suite failed every time.

CI (`.github/workflows/ci.yml`) runs `mvn verify` on Java 17 and 21 and smoke-tests the packaged jar.

## Limits (honest list)

* In-memory state only; a restart loses everything. A real version needs a database transaction (or optimistic locking) instead of a JVM lock,
  and an outbox table for events instead of "publish after commit, ignore failure".
* One lock for the whole ledger: correct, but not scalable. Per-account ordered locking would be the next step.
* Idempotency results are kept forever in memory; real systems expire them.
* No Spring/Quarkus/Hibernate here; I know the concepts they build on (ports, DI by constructor, repositories) but this repo does not use them.
* No authentication, no money rounding rules beyond "exactly two decimals", no multi-currency conversion.

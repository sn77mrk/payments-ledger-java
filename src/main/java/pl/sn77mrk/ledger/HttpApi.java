package pl.sn77mrk.ledger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import pl.sn77mrk.ledger.TransferResult.Completed;
import pl.sn77mrk.ledger.TransferResult.Rejected;

/**
 * HTTP/JSON facade over {@link LedgerService} using only the JDK's built-in server.
 *
 * <pre>
 * GET  /health                -> 200 {"status":"UP"}
 * GET  /accounts/{id}         -> 200 {"id","amount","currency"} | 404
 * POST /transfers             -> 201 completed | 422 rejected | 404 unknown account | 400 bad input | 409 key reuse
 * </pre>
 */
public class HttpApi implements AutoCloseable {
    private final HttpServer server;
    private final LedgerService ledger;

    public HttpApi(LedgerService ledger, int port) throws IOException {
        this.ledger = ledger;
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/health", ex -> respond(ex, 200, Map.of("status", "UP")));
        server.createContext("/accounts/", this::account);
        server.createContext("/transfers", this::transfer);
    }

    public HttpApi start() {
        server.start();
        return this;
    }

    public int port() {
        return server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void account(HttpExchange ex) throws IOException {
        if (!ex.getRequestMethod().equals("GET")) {
            respond(ex, 405, error("method not allowed"));
            return;
        }
        String id = ex.getRequestURI().getPath().substring("/accounts/".length());
        Optional<Money> balance = ledger.balance(id);
        if (balance.isEmpty()) {
            respond(ex, 404, error("unknown account"));
            return;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", id);
        body.put("amount", balance.get().amount().toPlainString());
        body.put("currency", balance.get().currency());
        respond(ex, 200, body);
    }

    private void transfer(HttpExchange ex) throws IOException {
        if (!ex.getRequestMethod().equals("POST")) {
            respond(ex, 405, error("method not allowed"));
            return;
        }
        TransferRequest req;
        try {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            Map<String, String> f = Json.parseFlatObject(body);
            req = new TransferRequest(required(f, "idempotencyKey"), required(f, "from"), required(f, "to"),
                    Money.of(required(f, "amount"), required(f, "currency")));
        } catch (Json.JsonException | IllegalArgumentException | NullPointerException e) {
            respond(ex, 400, error(String.valueOf(e.getMessage())));
            return;
        }
        TransferResult result = ledger.transfer(req);
        if (result instanceof Completed c) {
            respond(ex, 201, Map.of("transferId", c.transferId(), "amount", c.amount().amount().toPlainString(),
                    "currency", c.amount().currency()));
        } else if (result instanceof Rejected r) {
            int status = switch (r.reason()) {
                case UNKNOWN_ACCOUNT -> 404;
                case IDEMPOTENCY_CONFLICT -> 409;
                default -> 422;
            };
            respond(ex, status, Map.of("reason", r.reason().name(), "detail", r.detail()));
        }
    }

    private static String required(Map<String, String> f, String key) {
        String v = f.get(key);
        if (v == null) {
            throw new IllegalArgumentException("missing field: " + key);
        }
        return v;
    }

    private static Map<String, Object> error(String message) {
        return Map.of("error", message);
    }

    private static void respond(HttpExchange ex, int status, Map<String, ?> body) throws IOException {
        byte[] bytes = Json.write(body).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (var out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }
}

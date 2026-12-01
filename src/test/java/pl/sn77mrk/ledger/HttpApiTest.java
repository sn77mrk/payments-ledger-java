package pl.sn77mrk.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class HttpApiTest {
    private HttpApi api;
    private HttpClient http;
    private String base;

    @BeforeEach
    void start() throws Exception {
        var repo = new InMemoryAccountRepository();
        repo.save(new Account("A", Money.of("100.00", "PLN")));
        repo.save(new Account("B", Money.of("5.00", "PLN")));
        var n = new AtomicInteger();
        var ledger = new LedgerService(repo, e -> { }, Rules.defaults(Money.of("1000", "PLN")), Clock.systemUTC(),
                () -> "T" + n.incrementAndGet());
        api = new HttpApi(ledger, 0).start();
        base = "http://127.0.0.1:" + api.port();
        http = HttpClient.newHttpClient();
    }

    @AfterEach
    void stop() {
        api.close();
    }

    private HttpResponse<String> get(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + path)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String json) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + path))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static String body(String key, String from, String to, String amount) {
        return "{\"idempotencyKey\":\"" + key + "\",\"from\":\"" + from + "\",\"to\":\"" + to
                + "\",\"amount\":\"" + amount + "\",\"currency\":\"PLN\"}";
    }

    @Test
    void health() throws Exception {
        var r = get("/health");
        assertEquals(200, r.statusCode());
        assertEquals(Map.of("status", "UP"), Json.parseFlatObject(r.body()));
    }

    @Test
    void transferThenReadBalances() throws Exception {
        var r = post("/transfers", body("k1", "A", "B", "40.25"));
        assertEquals(201, r.statusCode());
        assertEquals("T1", Json.parseFlatObject(r.body()).get("transferId"));

        assertEquals("59.75", Json.parseFlatObject(get("/accounts/A").body()).get("amount"));
        assertEquals("45.25", Json.parseFlatObject(get("/accounts/B").body()).get("amount"));
    }

    @Test
    void retryReturnsTheSameTransferId() throws Exception {
        var a = post("/transfers", body("k1", "A", "B", "1"));
        var b = post("/transfers", body("k1", "A", "B", "1"));
        assertEquals(201, b.statusCode());
        assertEquals(Json.parseFlatObject(a.body()).get("transferId"), Json.parseFlatObject(b.body()).get("transferId"));
        assertEquals("99.00", Json.parseFlatObject(get("/accounts/A").body()).get("amount"));
    }

    @Test
    void statusCodes() throws Exception {
        assertEquals(422, post("/transfers", body("k1", "A", "B", "999")).statusCode());
        assertEquals("INSUFFICIENT_FUNDS", Json.parseFlatObject(post("/transfers", body("k2", "A", "B", "500")).body()).get("reason"));
        assertEquals(404, post("/transfers", body("k3", "A", "ZZ", "1")).statusCode());
        assertEquals(404, get("/accounts/ZZ").statusCode());
        post("/transfers", body("k4", "A", "B", "1"));
        assertEquals(409, post("/transfers", body("k4", "A", "B", "2")).statusCode());
    }

    @Test
    void badInputIs400() throws Exception {
        assertEquals(400, post("/transfers", "not json").statusCode());
        assertEquals(400, post("/transfers", "{\"from\":\"A\"}").statusCode());
        assertEquals(400, post("/transfers", body("k", "A", "B", "1.234")).statusCode());
        assertEquals(400, post("/transfers", body("k", "A", "B", "abc")).statusCode());
        assertEquals(400, post("/transfers", body(" ", "A", "B", "1")).statusCode());
    }

    @Test
    void wrongMethod() throws Exception {
        assertEquals(405, get("/transfers").statusCode());
        var r = http.send(HttpRequest.newBuilder(URI.create(base + "/accounts/A")).DELETE().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(405, r.statusCode());
    }

    @Test
    void responsesAreJson() throws Exception {
        assertTrue(get("/health").headers().firstValue("Content-Type").orElse("").startsWith("application/json"));
    }
}

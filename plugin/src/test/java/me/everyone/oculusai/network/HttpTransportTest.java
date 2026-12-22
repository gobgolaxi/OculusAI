package me.everyone.oculusai.network;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HttpTransportTest {
    @Test
    void hardDeadlineCancelsUnderlyingExchange() throws Exception {
        var exchange = new java.util.concurrent.CompletableFuture<String>();
        var result = HttpTransport.bounded(exchange, 20);
        var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> result.get(2, TimeUnit.SECONDS));
        assertInstanceOf(java.util.concurrent.TimeoutException.class, failure.getCause());
        // Completion callbacks can finish just after the waiting caller is released.
        assertTimeoutPreemptively(Duration.ofSeconds(1), () -> {
            while (!exchange.isCancelled()) Thread.yield();
        });
        assertFalse(exchange.complete("late response"));
    }

    @Test
    void cancellationReachesExchangeAndSuccessIsPreserved() {
        var exchange = new java.util.concurrent.CompletableFuture<String>();
        HttpTransport.bounded(exchange, 1000).cancel(true);
        assertTrue(exchange.isCancelled());
        var completed = java.util.concurrent.CompletableFuture.completedFuture("ok");
        assertEquals("ok", HttpTransport.bounded(completed, 1000).join());
        assertFalse(completed.isCancelled());
    }

    @Test
    void stalledResponseTimesOutAndNextRequestSucceeds() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var executor = Executors.newCachedThreadPool();
        CountDownLatch release = new CountDownLatch(1);
        server.setExecutor(executor);
        server.createContext("/slow", exchange -> {
            try { release.await(5, TimeUnit.SECONDS); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            finally { exchange.close(); }
        });
        server.createContext("/ready", exchange -> {
            byte[] body = "{\"ready\":true}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (var out = exchange.getResponseBody()) { out.write(body); }
        });
        server.start();
        try {
            HttpClient client = HttpClient.newHttpClient();
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            HttpRequest slow = HttpRequest.newBuilder(URI.create(base + "/slow"))
                    .timeout(Duration.ofMillis(150)).build();
            CompletionException failure = assertThrows(CompletionException.class,
                    () -> HttpTransport.send(client, slow).join());
            assertInstanceOf(HttpTimeoutException.class, failure.getCause());
            HttpRequest ready = HttpRequest.newBuilder(URI.create(base + "/ready"))
                    .timeout(Duration.ofSeconds(2)).build();
            assertEquals(200, HttpTransport.send(client, ready).get(3, TimeUnit.SECONDS).statusCode());
        } finally {
            release.countDown();
            server.stop(0);
            executor.shutdownNow();
        }
    }

    @Test
    void synchronousStartFailureBecomesAnExceptionalFuture() {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost/ready"))
                .timeout(Duration.ofMillis(100)).build();
        var result = assertDoesNotThrow(() -> HttpTransport.send(null, request));
        assertTrue(result.isCompletedExceptionally());
    }
}

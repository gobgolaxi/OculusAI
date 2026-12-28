package me.everyone.oculusai.network;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

final class HttpTransport {
    private HttpTransport() {}

    static CompletableFuture<HttpResponse<String>> send(HttpClient client, HttpRequest request) {
        try {
            CompletableFuture<HttpResponse<String>> transport =
                    client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
            return bounded(transport, request.timeout().orElseThrow().toMillis() + 1000L);
        } catch (RuntimeException failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    static <T> CompletableFuture<T> bounded(CompletableFuture<T> transport, long timeoutMs) {
        // Time out a separate stage so cancellation still reaches the HTTP exchange.
        CompletableFuture<T> result = transport.thenApply(response -> response)
                .orTimeout(timeoutMs, TimeUnit.MILLISECONDS);
        result.whenComplete((response, failure) -> {
            if (failure != null) transport.cancel(true);
        });
        return result;
    }
}

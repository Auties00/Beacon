package com.github.auties00.beacon.http;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * An {@link HttpClient} backed by a {@link java.net.http.HttpClient}.
 *
 * <p>The response body is the streaming body of the JDK client, so it is never buffered in memory by this client.
 * The headers of a request are passed to the JDK client as they are, so a request carrying a header the JDK client
 * restricts, such as {@code Content-Length} or {@code Host}, fails with the {@link IllegalArgumentException} the JDK
 * request builder throws.
 *
 * @implNote
 * An array-backed request body is handed to the JDK client as the array region itself, which the JDK wraps without
 * copying; only other bodies are opened through {@link HttpRequest#body()}. The response headers drop the HTTP/2
 * pseudo-headers (those whose name starts with {@code :}) and any name or value {@link HttpHeaders} rejects, so a
 * malformed header from the server never fails the response.
 */
final class JdkHttpClient implements HttpClient {
    /**
     * The JDK client requests are sent through, owned by this client.
     */
    private final java.net.http.HttpClient delegate;

    /**
     * Creates a client backed by the given JDK client, which it takes ownership of and closes when it is closed.
     *
     * @param delegate the JDK client
     */
    JdkHttpClient(java.net.http.HttpClient delegate) {
        this.delegate = delegate;
    }

    @Override
    public HttpResponse send(HttpRequest request) throws IOException {
        Objects.requireNonNull(request, "request cannot be null");
        var length = request.contentLength();
        var array = request.bodyArray();
        var publisher = length == 0
                ? BodyPublishers.noBody()
                : array != null
                ? BodyPublishers.ofByteArray(array, request.bodyOffset(), (int) length)
                : length > 0
                ? BodyPublishers.fromPublisher(BodyPublishers.ofInputStream(request::body), length)
                : BodyPublishers.ofInputStream(request::body);
        var builder = java.net.http.HttpRequest.newBuilder(request.uri())
                .method(request.method(), publisher);
        request.headers().map().forEach((name, values) -> {
            for (var value : values) {
                builder.header(name, value);
            }
        });
        request.timeout().ifPresent(builder::timeout);
        try {
            var response = delegate.send(builder.build(), BodyHandlers.ofInputStream());
            try {
                return new HttpResponse(response.statusCode(), toHeaders(response.headers().map()), response.body());
            } catch (RuntimeException exception) {
                response.body().close();
                throw exception;
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            var interrupted = new InterruptedIOException("Interrupted while sending " + request);
            interrupted.initCause(exception);
            throw interrupted;
        }
    }

    /**
     * Converts the headers of a JDK response, leaving out its HTTP/2 pseudo-headers, every name or value
     * {@link HttpHeaders} does not accept, and any name left without values.
     *
     * @param headers the header map of the JDK response
     * @return the headers
     */
    private static HttpHeaders toHeaders(Map<String, List<String>> headers) {
        var copy = new TreeMap<String, List<String>>(String.CASE_INSENSITIVE_ORDER);
        headers.forEach((name, values) -> {
            if (name.startsWith(":") || !isValid(() -> HttpHeaders.checkName(name))) {
                return;
            }
            var accepted = values.stream()
                    .filter(value -> isValid(() -> HttpHeaders.checkValue(name, value)))
                    .toList();
            if (!accepted.isEmpty()) {
                copy.merge(name, accepted, (first, second) -> {
                    var merged = new ArrayList<>(first);
                    merged.addAll(second);
                    return merged;
                });
            }
        });
        return HttpHeaders.ofTrusted(copy);
    }

    /**
     * Returns whether a header check passes.
     *
     * @param check the check, which throws an {@link IllegalArgumentException} if it fails
     * @return {@code true} if {@code check} returned normally
     */
    private static boolean isValid(Runnable check) {
        try {
            check.run();
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    @Override
    public void close() {
        delegate.close();
    }
}

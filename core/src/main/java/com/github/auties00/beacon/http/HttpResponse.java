package com.github.auties00.beacon.http;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * An HTTP response.
 *
 * <p>An {@code HttpResponse} is returned by {@link HttpClient#send(HttpRequest)} once the status line and headers of
 * the response have been received. Its body is not buffered: it is a stream read from the connection as the caller
 * consumes it, which can be done once.
 *
 * <p>A response holds the connection it is read from until its body has been consumed or the response has been
 * closed. Every response must therefore be either consumed through {@link #bodyAsBytes()} or
 * {@link #bodyAsString()}, or closed, typically with a {@code try}-with-resources statement. Reading the stream
 * returned by {@link #body()} to its end is not enough: that stream, or the response, must then be closed.
 *
 * {@snippet :
 *   try (var response = client.send(request)) {
 *       if (response.isSuccessful()) {
 *           byte[] body = response.bodyAsBytes();
 *       }
 *   }
 * }
 */
public final class HttpResponse implements AutoCloseable {
    /**
     * The status code, in the range {@code 100} to {@code 599}.
     */
    private final int statusCode;

    /**
     * The headers of this response.
     */
    private final HttpHeaders headers;

    /**
     * The body stream, owned by this response.
     */
    private final InputStream body;

    /**
     * Creates a response.
     *
     * @apiNote
     * This constructor is meant for {@link HttpClient} implementations, which return the response from
     * {@link HttpClient#send(HttpRequest)}.
     *
     * @param statusCode the status code
     * @param headers    the headers of the response
     * @param body       the body stream, which the response takes ownership of and closes when it is closed or
     *                   consumed; an empty stream for a response without a body
     * @throws NullPointerException     if {@code headers} or {@code body} is {@code null}
     * @throws IllegalArgumentException if {@code statusCode} is less than {@code 100} or greater than {@code 599}
     */
    public HttpResponse(int statusCode, HttpHeaders headers, InputStream body) {
        if (statusCode < 100 || statusCode > 599) {
            throw new IllegalArgumentException("Invalid status code: " + statusCode);
        }
        this.statusCode = statusCode;
        this.headers = Objects.requireNonNull(headers, "headers cannot be null");
        this.body = Objects.requireNonNull(body, "body cannot be null");
    }

    /**
     * {@return the status code of this response, in the range {@code 100} to {@code 599}}
     */
    public int statusCode() {
        return statusCode;
    }

    /**
     * {@return {@code true} if the status code of this response is in the {@code 2xx} (successful) class}
     */
    public boolean isSuccessful() {
        return statusCode / 100 == 2;
    }

    /**
     * {@return the headers of this response}
     */
    public HttpHeaders headers() {
        return headers;
    }

    /**
     * Returns the body of this response as a stream.
     *
     * <p>Every call returns the same stream, which reads the body from the connection and can be read only once.
     * Closing the stream is equivalent to closing this response.
     *
     * @return the body stream
     */
    public InputStream body() {
        return body;
    }

    /**
     * Reads the remaining bytes of the body of this response, blocking until the whole body has been received, and
     * closes this response.
     *
     * <p>The response is closed whether or not the body could be read.
     *
     * @return the remaining bytes of the body
     * @throws IOException if the body cannot be read, or the body stream cannot be closed
     */
    public byte[] bodyAsBytes() throws IOException {
        try (body) {
            return body.readAllBytes();
        }
    }

    /**
     * Reads the remaining bytes of the body of this response as {@linkplain StandardCharsets#UTF_8 UTF-8} text,
     * blocking until the whole body has been received, and closes this response.
     *
     * <p>The response is closed whether or not the body could be read. Malformed input is replaced with the
     * replacement character.
     *
     * @return the remaining body, decoded as UTF-8
     * @throws IOException if the body cannot be read, or the body stream cannot be closed
     */
    public String bodyAsString() throws IOException {
        return new String(bodyAsBytes(), StandardCharsets.UTF_8);
    }

    /**
     * Closes this response and its body stream, releasing or discarding the connection the body is read from.
     *
     * <p>Closing discards any part of the body not read yet. Closing a response that is already closed, or whose body
     * has been consumed, has no further effect.
     *
     * @throws UncheckedIOException if closing the body stream fails
     */
    @Override
    public void close() {
        try {
            body.close();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    @Override
    public String toString() {
        return "HttpResponse[" + statusCode + "]";
    }
}

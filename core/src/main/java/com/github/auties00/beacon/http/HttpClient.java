package com.github.auties00.beacon.http;

import java.io.IOException;

/**
 * A blocking HTTP client.
 *
 * <p>An {@code HttpClient} is created by an {@link HttpClientFactory} and is owned by the push client that created
 * it, which sends its registration requests through {@link #send(HttpRequest)} and closes it when the push client is
 * closed.
 *
 * {@snippet :
 *   try (HttpClient client = HttpClientFactory.jdk().newClient();
 *        HttpResponse response = client.send(request)) {
 *       String text = response.bodyAsString();
 *   }
 * }
 *
 * @implSpec
 * Implementations must be safe for use by multiple concurrent threads and must honour the contract stated on
 * {@link HttpClientFactory}. For each attempt to send a request, including a resend after a redirect,
 * {@link #send(HttpRequest)} must obtain a new body from {@link HttpRequest#body()} and close it once it has been
 * written. When the {@link HttpRequestBody#contentLength() content length} of the body is zero or positive it must
 * be sent as the {@code Content-Length} header; when it is negative the body must be sent with chunked transfer
 * coding.
 */
public interface HttpClient extends AutoCloseable {
    /**
     * Sends the given request, blocking until the status line and headers of the response have been received.
     *
     * <p>A response is returned whatever its status code: only a failure to complete the exchange throws. The
     * returned response streams its body from the connection, so the caller must consume its body or close it.
     *
     * @param request the request to send
     * @return the response
     * @throws NullPointerException           if {@code request} is {@code null}
     * @throws java.io.InterruptedIOException if the calling thread is interrupted while waiting
     * @throws IOException                    if the request {@linkplain HttpRequest#timeout() times out}, cannot be
     *                                        sent, or its response cannot be received
     */
    HttpResponse send(HttpRequest request) throws IOException;

    /**
     * Closes this client, releasing the connections it holds.
     *
     * <p>Closing a client that is already closed has no effect. The effect of sending a request after the client
     * has been closed is implementation-specific.
     */
    @Override
    void close();
}

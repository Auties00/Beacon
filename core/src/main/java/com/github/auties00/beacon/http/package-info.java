/**
 * Provides the HTTP transport that push clients send their registration requests through, and a default
 * implementation of it backed by {@link java.net.http.HttpClient}.
 *
 * <p>The interfaces and classes of this package are a small, blocking counterpart of the {@code java.net.http} API.
 * The main types defined are:
 *
 * <ul>
 *    <li>{@link com.github.auties00.beacon.http.HttpClientFactory}, the factory of clients a push client is
 *        configured with; {@link com.github.auties00.beacon.http.HttpClientFactory#jdk()} returns the default</li>
 *    <li>{@link com.github.auties00.beacon.http.HttpClient}, which sends requests and returns responses</li>
 *    <li>{@link com.github.auties00.beacon.http.HttpRequest} and its
 *        {@link com.github.auties00.beacon.http.HttpRequest.Builder Builder}</li>
 *    <li>{@link com.github.auties00.beacon.http.HttpRequestBody}, the body of a request</li>
 *    <li>{@link com.github.auties00.beacon.http.HttpResponse}</li>
 *    <li>{@link com.github.auties00.beacon.http.HttpHeaders}, the headers of a request or response</li>
 * </ul>
 *
 * <p>An application that needs its own proxy, connection pool, TLS configuration or HTTP library implements
 * {@code HttpClientFactory} and {@code HttpClient}, and builds its push client with that factory. A push client
 * calls {@link com.github.auties00.beacon.http.HttpClientFactory#newClient() newClient} once, when it is built,
 * owns the client it obtains, and {@linkplain com.github.auties00.beacon.http.HttpClient#close() closes} it when the
 * push client itself is closed.
 *
 * <p>Responses are streamed: {@link com.github.auties00.beacon.http.HttpClient#send(HttpRequest) send} returns once
 * the response headers have arrived, and the body is read from the connection afterwards. Every response must be
 * consumed or closed, or the connection it holds is not released.
 *
 * <p>Request bodies are replayable and length-limited: an {@code HttpRequest} opens a new
 * {@code HttpRequestBody} on every call to {@link com.github.auties00.beacon.http.HttpRequest#body() body}, so a
 * client can resend it after a redirect, and a body whose length is declared yields exactly that many bytes, so
 * it always agrees with the {@code Content-Length} header sent for it.
 *
 * <p>Unless otherwise stated, passing a {@code null} argument to a method of a class or interface in this package
 * causes a {@link java.lang.NullPointerException} to be thrown.
 */
package com.github.auties00.beacon.http;

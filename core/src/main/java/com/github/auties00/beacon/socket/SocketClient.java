package com.github.auties00.beacon.socket;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.Duration;

/**
 * A bidirectional byte stream between a push client and its push gateway.
 *
 * <p>A {@link SocketClientFactory} returns a client unconnected and already configured for either a plaintext
 * connection or one secured with a {@link SocketTlsConfig}. The push client connects it once with
 * {@link #connect(SocketEndpoint, Duration)}, reads from {@link #inputStream()} on one thread, writes to
 * {@link #outputStream()} from other threads under a lock of its own, and closes it when the connection ends.
 * {@link #close()} may be called from any thread, including while a connect, a TLS handshake or a read is in
 * progress.
 *
 * @implSpec
 * A client connects at most once. A client created with a {@link SocketTlsConfig} must negotiate TLS with exactly
 * that context and those parameters, using the endpoint host as the server name, and complete the handshake before
 * {@code connect} returns. {@link #close()} must be idempotent and must make a pending connect, handshake or read
 * return or throw promptly.
 */
public interface SocketClient extends AutoCloseable {
    /**
     * Connects to {@code endpoint} without a time limit.
     *
     * @implSpec
     * The default implementation calls {@link #connect(SocketEndpoint, Duration)} with {@link Duration#ZERO}.
     *
     * @param endpoint the endpoint to connect to
     * @throws NullPointerException  if {@code endpoint} is {@code null}
     * @throws IllegalStateException if a connect was already started or the client is closed
     * @throws IOException           if the connection or the TLS handshake fails
     */
    default void connect(SocketEndpoint endpoint) throws IOException {
        connect(endpoint, Duration.ZERO);
    }

    /**
     * Connects to {@code endpoint} and, if this client was created with a {@link SocketTlsConfig}, completes the
     * TLS handshake.
     *
     * <p>This method blocks until the connection is established, fails, or this client is closed.
     *
     * @param endpoint the endpoint to connect to
     * @param timeout  the maximum time establishing the connection may take, the TLS handshake excluded; zero means
     *                 no limit
     * @throws NullPointerException     if {@code endpoint} or {@code timeout} is {@code null}
     * @throws IllegalArgumentException if {@code timeout} is negative
     * @throws IllegalStateException    if a connect was already started or the client is closed
     * @throws IOException              if the connection or the TLS handshake fails, connecting times out, or the
     *                                  client is closed while connecting
     */
    void connect(SocketEndpoint endpoint, Duration timeout) throws IOException;

    /**
     * {@return {@code true} if a connect has completed successfully and this client is not closed}
     */
    boolean isConnected();

    /**
     * {@return the stream the bytes sent by the gateway are read from}
     *
     * @throws IOException if this client is not connected or is closed
     */
    InputStream inputStream() throws IOException;

    /**
     * {@return the stream the bytes sent to the gateway are written to}
     *
     * @throws IOException if this client is not connected or is closed
     */
    OutputStream outputStream() throws IOException;

    /**
     * Closes the connection.
     *
     * <p>A connect, TLS handshake or read in progress on another thread is aborted. Closing an already closed
     * client has no effect.
     *
     * @throws IOException if an I/O error occurs while closing
     */
    @Override
    void close() throws IOException;
}

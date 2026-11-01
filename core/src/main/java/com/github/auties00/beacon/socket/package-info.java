/**
 * Provides the socket transport push clients receive their notifications on.
 *
 * <p>A push client obtains every connection to its push gateway from a
 * {@link com.github.auties00.beacon.socket.SocketClientFactory}, which returns an unconnected
 * {@link com.github.auties00.beacon.socket.SocketClient} configured for plaintext or for a
 * {@link com.github.auties00.beacon.socket.SocketTlsConfig}. The client connects it to a
 * {@link com.github.auties00.beacon.socket.SocketEndpoint}, owns it for the lifetime of the connection and closes
 * it. The push client always chooses the TLS; an application that supplies its own factory only decides how the
 * underlying connection is reached, for example through a proxy of its own.
 *
 * <p>{@link com.github.auties00.beacon.socket.SocketClientFactory#jdk()} and
 * {@link com.github.auties00.beacon.socket.SocketClientFactory#jdk(java.net.Proxy)} return the default factories,
 * built on {@link java.net.Socket}.
 *
 * <p>Unless otherwise stated, passing {@code null} to a method of a type in this package causes a
 * {@link java.lang.NullPointerException} to be thrown.
 */
package com.github.auties00.beacon.socket;

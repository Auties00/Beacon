package com.github.auties00.beacon.socket;

import java.net.Proxy;
import java.util.Objects;

/**
 * A factory of the {@link SocketClient}s a push client receives its notifications on.
 *
 * <p>A push client creates a new socket every time it connects or reconnects to its push gateway: with
 * {@link #newSocket()} for a plaintext connection, or with {@link #newSocket(SocketTlsConfig)} for one secured with
 * the TLS its protocol requires. It then connects the socket to the gateway's {@link SocketEndpoint} and closes it
 * when the connection ends.
 *
 * <p>Supplying a factory is how an application routes that connection through its own proxy, resolver or socket
 * options. Its clients may reach the endpoint however they like, then layer the TLS they were created with on top,
 * for example by wrapping the connected {@link java.net.Socket} with
 * {@link javax.net.ssl.SSLSocketFactory#createSocket(java.net.Socket, String, int, boolean)}.
 *
 * @implSpec
 * Every call to {@code newSocket} must return a new, unconnected client that honours the contract of
 * {@link SocketClient}.
 */
public interface SocketClientFactory {
    /**
     * Returns a factory whose sockets connect directly.
     *
     * @return a factory of directly connected {@link java.net.Socket}s
     */
    static SocketClientFactory jdk() {
        return new JdkSocketClientFactory(Proxy.NO_PROXY);
    }

    /**
     * Returns a factory whose sockets connect through {@code proxy}.
     *
     * <p>The endpoint host is passed to the proxy unresolved, so the proxy resolves it. A {@link Proxy.Type#SOCKS}
     * proxy is reached with the SOCKS protocol, a {@link Proxy.Type#HTTP} proxy with a {@code CONNECT} request, and
     * {@link Proxy#NO_PROXY} connects directly.
     *
     * @apiNote
     * Proxy credentials are obtained from the default {@link java.net.Authenticator}, as for any JDK socket. To use
     * per-client credentials or TLS to the proxy, supply a factory of your own.
     *
     * @param proxy the proxy every socket connects through
     * @return a factory of {@link java.net.Socket}s connected through {@code proxy}
     * @throws NullPointerException if {@code proxy} is {@code null}
     */
    static SocketClientFactory jdk(Proxy proxy) {
        return new JdkSocketClientFactory(Objects.requireNonNull(proxy, "proxy cannot be null"));
    }

    /**
     * Creates a new unconnected client for a plaintext connection.
     *
     * @return a new client, which the caller connects and closes
     */
    SocketClient newSocket();

    /**
     * Creates a new unconnected client whose connection is secured with {@code tls}.
     *
     * @param tls the TLS the connection is secured with; the endpoint host is used as the server name
     * @return a new client, which the caller connects and closes
     * @throws NullPointerException if {@code tls} is {@code null}
     */
    SocketClient newSocket(SocketTlsConfig tls);
}

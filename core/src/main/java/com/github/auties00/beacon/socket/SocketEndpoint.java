package com.github.auties00.beacon.socket;

import java.util.Objects;

/**
 * The host and port a {@link SocketClient} connects to.
 *
 * <p>The host is kept as given, a name or a literal address, and is resolved by whatever reaches it: the local
 * resolver for a direct connection, the proxy for a proxied one. A TLS connection also uses it as the server name.
 *
 * @param host the host name or literal address, not blank
 * @param port the port, in the range {@code 1} to {@code 65535}
 */
public record SocketEndpoint(String host, int port) {
    /**
     * Creates an endpoint.
     *
     * @throws NullPointerException     if {@code host} is {@code null}
     * @throws IllegalArgumentException if {@code host} is blank or {@code port} is outside {@code 1..65535}
     */
    public SocketEndpoint {
        Objects.requireNonNull(host, "host cannot be null");
        if (host.isBlank()) {
            throw new IllegalArgumentException("host cannot be blank");
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Invalid port: " + port);
        }
    }

    /**
     * {@return this endpoint in the form {@code host:port}}
     */
    @Override
    public String toString() {
        return host + ":" + port;
    }
}

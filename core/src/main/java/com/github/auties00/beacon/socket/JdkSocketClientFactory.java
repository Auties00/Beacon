package com.github.auties00.beacon.socket;

import java.net.Proxy;
import java.util.Objects;

/**
 * The {@link SocketClientFactory} returned by {@link SocketClientFactory#jdk()} and
 * {@link SocketClientFactory#jdk(Proxy)}, whose clients are {@link JdkSocketClient}s.
 *
 * @param proxy the proxy every socket connects through, {@link Proxy#NO_PROXY} to connect directly
 */
record JdkSocketClientFactory(Proxy proxy) implements SocketClientFactory {
    @Override
    public SocketClient newSocket() {
        return new JdkSocketClient(proxy, null);
    }

    @Override
    public SocketClient newSocket(SocketTlsConfig tls) {
        return new JdkSocketClient(proxy, Objects.requireNonNull(tls, "tls cannot be null"));
    }
}

package com.github.auties00.beacon.http;

import java.net.ProxySelector;
import java.util.Objects;

/**
 * A factory of {@link HttpClient}s.
 *
 * <p>A push client calls {@link #newClient()} once, when it is built, and closes the client it obtained when the
 * push client itself is closed. Supplying a factory of one's own is how an application routes the registration
 * traffic of a push client through its own proxy, connection pool, TLS configuration or HTTP library. The factories
 * returned by {@link #jdk()} and {@link #jdk(ProxySelector)} create clients backed by
 * {@link java.net.http.HttpClient}.
 *
 * {@snippet :
 *   var client = FcmClient.builder()
 *           .newSession(config)
 *           .httpClientFactory(HttpClientFactory.jdk(ProxySelector.of(new InetSocketAddress("proxy.local", 3128))))
 *           .build();
 * }
 *
 * @implSpec
 * The clients a factory returns must follow redirects as {@link java.net.http.HttpClient.Redirect#NORMAL} does
 * (always, except from an {@code https} URI to an {@code http} URI), must apply the
 * {@linkplain HttpRequest#timeout() timeout} of each request, and must send the headers of a request without
 * dropping or rewriting them: push services key a registration on headers such as {@code User-Agent} and
 * {@code Content-Encoding}.
 */
@FunctionalInterface
public interface HttpClientFactory {
    /**
     * Returns a factory of clients backed by {@link java.net.http.HttpClient} that connect directly, without a
     * proxy.
     *
     * @return a factory of direct JDK clients
     */
    static HttpClientFactory jdk() {
        return new JdkHttpClientFactory(null);
    }

    /**
     * Returns a factory of clients backed by {@link java.net.http.HttpClient} that choose the proxy of each
     * connection through the given proxy selector.
     *
     * @apiNote
     * The JDK client tunnels only through HTTP proxies, with {@code CONNECT} for {@code https} targets, and
     * authenticates to a proxy only through an {@link java.net.Authenticator}, which these clients do not set. To
     * route through a SOCKS proxy, a proxy reached over TLS, or a proxy that requires credentials, supply a factory
     * of your own.
     *
     * @param proxySelector the proxy selector
     * @return a factory of JDK clients routed through {@code proxySelector}
     * @throws NullPointerException if {@code proxySelector} is {@code null}
     */
    static HttpClientFactory jdk(ProxySelector proxySelector) {
        return new JdkHttpClientFactory(Objects.requireNonNull(proxySelector, "proxySelector cannot be null"));
    }

    /**
     * Creates a new client.
     *
     * <p>Every call returns a client distinct from those returned before; the caller owns it and is responsible for
     * {@linkplain HttpClient#close() closing} it.
     *
     * @return a new client
     */
    HttpClient newClient();
}

package com.github.auties00.beacon.socket;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;

/**
 * The TLS configuration a {@link SocketClient} secures its connection with.
 *
 * <p>Push protocols pin their TLS: Apple's courier, for example, requires TLS 1.3 with the
 * {@code apns-security-v3} ALPN protocol. The push client therefore chooses the context and the parameters, while
 * the {@code SocketClient} only decides how the TCP connection underneath is reached.
 *
 * <p>{@link SSLParameters} is mutable; a config must not be modified once it has been passed to a
 * {@link SocketClientFactory}.
 *
 * @param context    the context the TLS session is created from
 * @param parameters the parameters applied to the connection before the handshake, such as the protocols, the
 *                   cipher suites and the ALPN protocols
 */
public record SocketTlsConfig(SSLContext context, SSLParameters parameters) {
    /**
     * Creates a TLS configuration.
     *
     * @throws NullPointerException if {@code context} or {@code parameters} is {@code null}
     */
    public SocketTlsConfig {
        Objects.requireNonNull(context, "context cannot be null");
        Objects.requireNonNull(parameters, "parameters cannot be null");
    }

    /**
     * Returns the JDK's default TLS configuration: {@link SSLContext#getDefault()} with its default parameters.
     *
     * <p>The default context trusts the JDK's CA certificates and negotiates the protocols and cipher suites the JDK
     * enables by default. The parameters are those of {@link #of(SSLContext)}, so the server certificate must name the
     * endpoint host.
     *
     * @return the default configuration
     * @throws IllegalStateException if the JDK has no default TLS context
     */
    public static SocketTlsConfig defaults() {
        try {
            return of(SSLContext.getDefault());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("The JDK has no default TLS context", exception);
        }
    }

    /**
     * Returns a configuration that uses {@code context} with its {@linkplain SSLContext#getDefaultSSLParameters()
     * default parameters} and the {@code HTTPS} endpoint identification algorithm.
     *
     * <p>The endpoint identification algorithm makes the handshake fail unless the server certificate names the host
     * of the {@link SocketEndpoint} being connected to, as RFC 2818 specifies for HTTPS.
     *
     * @param context the context the TLS session is created from
     * @return a configuration over {@code context}
     * @throws NullPointerException if {@code context} is {@code null}
     */
    public static SocketTlsConfig of(SSLContext context) {
        var parameters = Objects.requireNonNull(context, "context cannot be null").getDefaultSSLParameters();
        parameters.setEndpointIdentificationAlgorithm("HTTPS");
        return new SocketTlsConfig(context, parameters);
    }
}

package com.github.auties00.beacon.socket;

import javax.net.ssl.SSLSocket;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.SocketException;
import java.time.Duration;
import java.util.Objects;

/**
 * A {@link SocketClient} backed by a {@link Socket}, connected directly or through a {@link Proxy} and optionally
 * secured with TLS.
 *
 * <p>Instances are created by {@link JdkSocketClientFactory}. The underlying socket is created when
 * {@link #connect(SocketEndpoint, Duration)} starts, so that {@link #close()} can close it while the connect or the
 * TLS handshake is still running and make either fail at once.
 *
 * <p>When connecting through a proxy the endpoint host is left unresolved, so the proxy resolves it.
 */
final class JdkSocketClient implements SocketClient {
    /**
     * The proxy the socket connects through, {@link Proxy#NO_PROXY} to connect directly.
     */
    private final Proxy proxy;

    /**
     * The TLS the connection is secured with, or {@code null} for a plaintext connection.
     */
    private final SocketTlsConfig tls;

    /**
     * The monitor guarding the transitions of {@link #socket}, {@link #connected}, {@link #started} and
     * {@link #closed}.
     */
    private final Object lock;

    /**
     * The current socket: {@code null} before a connect starts, the plain socket while connecting, and the
     * {@link SSLSocket} layered over it once TLS is set up.
     */
    private volatile Socket socket;

    /**
     * Whether a connect completed successfully.
     */
    private volatile boolean connected;

    /**
     * Whether a connect has been started; a client connects at most once.
     */
    private boolean started;

    /**
     * Whether {@link #close()} has been called.
     */
    private volatile boolean closed;

    /**
     * Creates an unconnected client.
     *
     * @param proxy the proxy the socket connects through, {@link Proxy#NO_PROXY} to connect directly
     * @param tls   the TLS the connection is secured with, or {@code null} for a plaintext connection
     */
    JdkSocketClient(Proxy proxy, SocketTlsConfig tls) {
        this.proxy = proxy;
        this.tls = tls;
        this.lock = new Object();
    }

    @Override
    public void connect(SocketEndpoint endpoint, Duration timeout) throws IOException {
        Objects.requireNonNull(endpoint, "endpoint cannot be null");
        Objects.requireNonNull(timeout, "timeout cannot be null");
        if (timeout.isNegative()) {
            throw new IllegalArgumentException("timeout cannot be negative");
        }
        var direct = proxy.type() == Proxy.Type.DIRECT;
        var raw = direct ? new Socket() : new Socket(proxy);
        synchronized (lock) {
            if (closed) {
                raw.close();
                throw new IllegalStateException("The socket client is closed");
            }
            if (started) {
                raw.close();
                throw new IllegalStateException("The socket client was already connected");
            }
            started = true;
            socket = raw;
        }
        try {
            var target = direct
                    ? new InetSocketAddress(endpoint.host(), endpoint.port())
                    : InetSocketAddress.createUnresolved(endpoint.host(), endpoint.port());
            raw.connect(target, (int) Math.min(Integer.MAX_VALUE, timeout.toMillis()));
            if (tls != null) {
                var secured = (SSLSocket) tls.context().getSocketFactory()
                        .createSocket(raw, endpoint.host(), endpoint.port(), true);
                synchronized (lock) {
                    socket = secured;
                }
                secured.setSSLParameters(tls.parameters());
                // The connect timeout also bounds the handshake; reads afterwards block without a timeout
                secured.setSoTimeout((int) Math.min(Integer.MAX_VALUE, timeout.toMillis()));
                secured.startHandshake();
                secured.setSoTimeout(0);
            }
            synchronized (lock) {
                if (closed) {
                    throw new SocketException("The socket client was closed while connecting");
                }
                connected = true;
            }
        } catch (IOException | RuntimeException exception) {
            try {
                socket.close();
            } catch (IOException suppressed) {
                exception.addSuppressed(suppressed);
            }
            throw exception;
        }
    }

    @Override
    public boolean isConnected() {
        return connected && !closed;
    }

    @Override
    public InputStream inputStream() throws IOException {
        return requireConnected().getInputStream();
    }

    @Override
    public OutputStream outputStream() throws IOException {
        return requireConnected().getOutputStream();
    }

    /**
     * Returns the connected socket.
     *
     * @return the socket, secured with TLS if this client was created with a {@link SocketTlsConfig}
     * @throws SocketException if this client is not connected or is closed
     */
    private Socket requireConnected() throws SocketException {
        if (closed) {
            throw new SocketException("The socket client is closed");
        }
        if (!connected) {
            throw new SocketException("The socket client is not connected");
        }
        return socket;
    }

    @Override
    public void close() throws IOException {
        Socket current;
        synchronized (lock) {
            if (closed) {
                return;
            }
            closed = true;
            current = socket;
        }
        if (current != null) {
            current.close();
        }
    }

    @Override
    public String toString() {
        return "JdkSocketClient[" + socket + "]";
    }
}

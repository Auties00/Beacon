package com.github.auties00.beacon.apns.client;

import com.github.auties00.beacon.PushListener;
import com.github.auties00.beacon.apns.ApnsClient;
import com.github.auties00.beacon.apns.ApnsConfig;
import com.github.auties00.beacon.apns.ApnsNotification;
import com.github.auties00.beacon.apns.ApnsSession;
import com.github.auties00.beacon.apns.ApnsSessionBuilder;
import com.github.auties00.beacon.dispatch.PushNotificationHub;
import com.github.auties00.beacon.http.HttpClient;
import com.github.auties00.beacon.http.HttpClientFactory;
import com.github.auties00.beacon.socket.SocketClientFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.System.Logger.Level;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

/**
 * The {@link ApnsClient} implementation, which activates a device with Apple and receives its notifications over a
 * courier connection.
 *
 * <p>A client is created unauthenticated. {@link #authenticate()} obtains an activated {@link ApnsSession} from
 * {@link ApnsActivation}, which contacts Apple only when the session holds no device certificate yet, and then opens
 * an {@link ApnsCourierConnection} subscribed to the session's topics. Every received notification is published to
 * a {@link PushNotificationHub}, which feeds the registered listeners and {@link #awaitNotification(Predicate)}.
 *
 * <p>The client owns one {@link HttpClient}, created from the {@link HttpClientFactory} at construction and closed by
 * {@link #close()}; it carries both the activation request and the courier bag fetch. The courier socket is opened
 * through the {@link SocketClientFactory}, and the connection's threads are created by the {@link ThreadFactory}
 * given at construction.
 *
 * <p>This class is safe for use by multiple concurrent threads. Its lifecycle state is advanced by compare-and-set,
 * so at most one {@code authenticate} call runs at a time.
 */
public final class CourierApnsClient implements ApnsClient {
    /**
     * The logger of this class.
     */
    private static final System.Logger LOGGER = System.getLogger(CourierApnsClient.class.getName());

    /**
     * The lifecycle states of a {@link CourierApnsClient}.
     *
     * <p>A client starts {@link #UNAUTHENTICATED}. {@link CourierApnsClient#authenticate()} moves it to
     * {@link #AUTHENTICATING}, then to {@link #AUTHENTICATED} on success or back to {@code UNAUTHENTICATED} on
     * failure. {@link CourierApnsClient#close()} moves it from any state to {@link #CLOSED}, which is final.
     */
    private enum State {
        /**
         * No session is bound and no connection is open; the initial state, and the state a failed
         * authentication returns to.
         */
        UNAUTHENTICATED,
        /**
         * An {@code authenticate} call is in progress; a concurrent {@code authenticate} call fails with
         * {@link IllegalStateException}.
         */
        AUTHENTICATING,
        /**
         * The session is activated and the courier connection is open; the only state in which the session, the
         * push tokens and the notification waits are available.
         */
        AUTHENTICATED,
        /**
         * The client is closed; no other state can follow.
         */
        CLOSED
    }

    /**
     * The configuration of the device to activate, or {@code null} if the client resumes {@link #savedSession}.
     */
    private final ApnsConfig config;

    /**
     * The session to resume, or {@code null} if the client activates a new device from {@link #config}.
     */
    private final ApnsSession savedSession;

    /**
     * The HTTP client that carries the activation request and the courier bag fetch; owned by this client and
     * closed by {@link #close()}.
     */
    private final HttpClient httpClient;

    /**
     * The factory the courier socket is opened through.
     */
    private final SocketClientFactory sockets;

    /**
     * The activation helper, sending through {@link #httpClient}.
     */
    private final ApnsActivation activation;

    /**
     * The hub every received notification is published to; closed by {@link #close()}, which releases the threads
     * waiting on it.
     */
    private final PushNotificationHub<ApnsNotification> notifications;

    /**
     * The lifecycle state.
     *
     * <p>Every transition is a compare-and-set, so concurrent {@link #authenticate()} and {@link #close()} calls
     * agree on a single outcome.
     */
    private final AtomicReference<State> state;

    /**
     * The factory the courier connection's read pump and keep-alive threads are created by.
     */
    private final ThreadFactory threads;

    /**
     * The activated session, or {@code null} before the first activation succeeds.
     *
     * <p>Set by {@link #authenticate()} once the device is activated, before the courier connection is started, and
     * kept when the connection fails or is lost, so that authenticating again reuses the device rather than activating
     * a new one.
     */
    private volatile ApnsSession session;

    /**
     * The courier connection, or {@code null} if no authentication has succeeded.
     *
     * <p>Set by {@link #authenticate()} before the connection is started, so that {@link #close()} and a failed
     * authentication can close a connection that is still starting, and cleared again if the authentication fails.
     */
    private volatile ApnsCourierConnection connection;

    /**
     * Creates an unauthenticated client.
     *
     * <p>Exactly one of {@code config} and {@code savedSession} is expected to be non-{@code null}; this is not
     * checked. The HTTP client is created from {@code http} immediately, the courier connection only by
     * {@link #authenticate()}.
     *
     * @param config       the configuration of the device to activate, or {@code null} to resume
     *                     {@code savedSession}
     * @param savedSession the session to resume, or {@code null} to activate a new device from {@code config}
     * @param http         the factory the HTTP client is created by
     * @param sockets      the factory the courier socket is opened through
     * @param threads      the factory the courier connection's threads are created by
     * @throws NullPointerException if {@code http}, {@code sockets} or {@code threads} is {@code null}
     */
    public CourierApnsClient(ApnsConfig config, ApnsSession savedSession, HttpClientFactory http,
                             SocketClientFactory sockets, ThreadFactory threads) {
        this.config = config;
        this.savedSession = savedSession;
        this.sockets = Objects.requireNonNull(sockets, "sockets cannot be null");
        this.threads = Objects.requireNonNull(threads, "threads cannot be null");
        this.httpClient = Objects.requireNonNull(http, "http cannot be null").newClient();
        this.activation = new ApnsActivation(httpClient);
        this.notifications = new PushNotificationHub<>();
        this.state = new AtomicReference<>(State.UNAUTHENTICATED);
    }

    /**
     * {@inheritDoc}
     *
     * <p>A client created from an {@link ApnsConfig} activates a new device with Apple; one created from a saved
     * {@link ApnsSession} that holds a device certificate reuses it, so only the courier bag is fetched; so does a
     * client authenticating again after its connection was lost. A device certificate that has expired is replaced by
     * a new activation. The call returns once the courier has accepted the connection and the topic filter has been
     * sent. If it fails, the partially opened connection is closed before the exception is thrown.
     *
     * <p>The courier connection is not re-established automatically: when it is lost the client becomes
     * unauthenticated, and this method connects it again.
     *
     * @throws IllegalStateException if another authentication is in progress, or the client is closed before or
     *                               during the call
     * @throws UncheckedIOException  if the activation request, the bag fetch, the TLS connection or the courier
     *                               handshake fails
     */
    @Override
    public void authenticate() {
        if (!state.compareAndSet(State.UNAUTHENTICATED, State.AUTHENTICATING)) {
            var current = state.get();
            if (current == State.AUTHENTICATED) {
                if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "apns client already authenticated, skipping authenticate");
                return;
            }
            throw new IllegalStateException("ApnsClient already " + current);
        }
        if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "apns client authenticating, resume={0}", savedSession != null);
        try {
            var initial = session != null ? session
                    : savedSession != null ? savedSession
                    : new ApnsSessionBuilder().config(config).build();
            var activated = activation.activate(initial);
            this.session = activated;
            this.connection = new ApnsCourierConnection(activated, notifications, httpClient, threads, sockets,
                    this::onConnectionLost);
            this.connection.start();
            if (!state.compareAndSet(State.AUTHENTICATING, State.AUTHENTICATED)) {
                connection.close();
                throw new IllegalStateException("ApnsClient closed during authentication");
            }
            if (LOGGER.isLoggable(Level.INFO)) LOGGER.log(Level.INFO, "apns client authenticated");
        } catch (IOException e) {
            if (LOGGER.isLoggable(Level.WARNING)) LOGGER.log(Level.WARNING, "apns client authenticate failed", e);
            rollbackAuthentication();
            throw new UncheckedIOException(e);
        } catch (RuntimeException | Error e) {
            if (LOGGER.isLoggable(Level.WARNING)) LOGGER.log(Level.WARNING, "apns client authenticate failed", e);
            rollbackAuthentication();
            throw e;
        }
    }

    /**
     * Releases the connection a failed {@link #authenticate()} opened and returns the client to
     * {@link State#UNAUTHENTICATED}, unless the client was closed meanwhile. The activated {@link #session} is kept.
     */
    private void rollbackAuthentication() {
        var c = connection;
        if (c != null) {
            c.close();
        }
        this.connection = null;
        state.compareAndSet(State.AUTHENTICATING, State.UNAUTHENTICATED);
    }

    /**
     * Returns the client to {@link State#UNAUTHENTICATED} after its courier connection was lost.
     *
     * <p>Called on the read pump thread of {@code lost}. A connection that is no longer the current one, or a client
     * that is not authenticated, is left as it is.
     *
     * @param lost the connection whose stream failed
     */
    private void onConnectionLost(ApnsCourierConnection lost) {
        if (connection != lost || !state.compareAndSet(State.AUTHENTICATED, State.UNAUTHENTICATED)) {
            return;
        }
        if (LOGGER.isLoggable(Level.WARNING)) LOGGER.log(Level.WARNING, "apns courier connection lost, client is unauthenticated");
        this.connection = null;
        lost.close();
    }

    @Override
    public boolean isAuthenticated() {
        return state.get() == State.AUTHENTICATED;
    }

    @Override
    public ApnsSession getSession() {
        requireAuthenticated();
        return session;
    }

    @Override
    public String getPushToken() {
        requireAuthenticated();
        var topics = session.config().topics();
        if (topics.isEmpty()) {
            throw new IllegalStateException("The session's configuration lists no topic");
        }
        return requestToken(topics.getFirst());
    }

    @Override
    public String getPushToken(String topic) {
        Objects.requireNonNull(topic, "topic cannot be null");
        requireAuthenticated();
        if (!session.config().topics().contains(topic)) {
            throw new IllegalArgumentException("Not one of the client's topics: " + topic);
        }
        return requestToken(topic);
    }

    /**
     * Requests the push token of {@code topic} from the courier, blocking until the courier answers.
     *
     * @param topic one of the session's topics
     * @return the push token, as lowercase hex
     * @throws UncheckedIOException if the request cannot be sent, times out, or the connection is lost or closed
     *                              before the courier answers
     */
    private String requestToken(String topic) {
        try {
            return connection.requestToken(topic);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void addListener(PushListener<? super ApnsNotification> listener) {
        notifications.addListener(listener);
    }

    @Override
    public boolean removeListener(PushListener<? super ApnsNotification> listener) {
        return notifications.removeListener(listener);
    }

    @Override
    public ApnsNotification awaitNotification(Predicate<? super ApnsNotification> filter) throws InterruptedException {
        Objects.requireNonNull(filter, "filter cannot be null");
        requireAuthenticated();
        return notifications.await(filter, null).orElseThrow();
    }

    @Override
    public Optional<ApnsNotification> awaitNotification(Predicate<? super ApnsNotification> filter, Duration timeout) throws InterruptedException {
        Objects.requireNonNull(filter, "filter cannot be null");
        Objects.requireNonNull(timeout, "timeout cannot be null");
        requireAuthenticated();
        return notifications.await(filter, timeout);
    }

    /**
     * Checks that the client is in the {@link State#AUTHENTICATED} state.
     *
     * @throws IllegalStateException if the client is not authenticated
     */
    private void requireAuthenticated() {
        var current = state.get();
        if (current != State.AUTHENTICATED) {
            throw new IllegalStateException(
                    "ApnsClient must be authenticated first; current state=" + current);
        }
    }

    /**
     * {@inheritDoc}
     *
     * <p>Pending push token requests fail with an {@link UncheckedIOException}, an {@link #authenticate()} call in
     * progress fails, and the HTTP client is closed.
     */
    @Override
    public void close() {
        var prev = state.getAndSet(State.CLOSED);
        if (prev == State.CLOSED) {
            return;
        }
        if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "apns client closing, previous state={0}", prev);
        var c = connection;
        if (c != null) {
            c.close();
        }
        notifications.close();
        httpClient.close();
    }
}

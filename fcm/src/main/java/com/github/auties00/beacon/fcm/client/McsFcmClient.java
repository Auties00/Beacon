package com.github.auties00.beacon.fcm.client;

import com.github.auties00.beacon.PushListener;
import com.github.auties00.beacon.dispatch.PushNotificationHub;
import com.github.auties00.beacon.fcm.FcmClient;
import com.github.auties00.beacon.fcm.FcmConfig;
import com.github.auties00.beacon.fcm.FcmNotification;
import com.github.auties00.beacon.fcm.FcmSession;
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
 * The implementation of {@link FcmClient}.
 *
 * <p>A client is created unauthenticated by the public builder and opens no connection until {@link #authenticate()}.
 * Authentication runs the registration handshake through an {@link FcmRegistration}, which fills in the credentials
 * the {@link FcmSession} lacks, and then starts an {@link FcmMcsConnection}, which keeps the MCS stream open and
 * reconnects on its own until the client is closed. Every data message the connection receives is published to a
 * {@link PushNotificationHub}, which delivers it to the listeners and to the callers blocked in
 * {@link #awaitNotification(Predicate)}.
 *
 * <p>The client owns the {@link HttpClient} it creates from its {@link HttpClientFactory} and closes it in
 * {@link #close()}. Every MCS socket is opened through the {@link SocketClientFactory}, and every thread the
 * connection starts is created by the {@link ThreadFactory}, both supplied at construction.
 *
 * <p>All methods are safe to call from any thread. The lifecycle is the {@link State} machine held in
 * {@link #state}; at most one {@link #authenticate()} runs at a time.
 */
public final class McsFcmClient implements FcmClient {
    /**
     * The logger of this class.
     */
    private static final System.Logger LOGGER = System.getLogger(McsFcmClient.class.getName());

    /**
     * The lifecycle states of a client.
     *
     * <p>A client starts in {@link #UNAUTHENTICATED}. {@link McsFcmClient#authenticate()} moves it to
     * {@link #AUTHENTICATING}, then to {@link #AUTHENTICATED} on success or back to {@link #UNAUTHENTICATED} on
     * failure. {@link McsFcmClient#close()} moves it to {@link #CLOSED} from any state; {@code CLOSED} is terminal.
     */
    private enum State {
        /**
         * No session is bound; the accessors that need one throw {@link IllegalStateException}.
         */
        UNAUTHENTICATED,
        /**
         * An {@link McsFcmClient#authenticate()} call is running; a concurrent call throws.
         */
        AUTHENTICATING,
        /**
         * The session is registered and the MCS connection has been started.
         */
        AUTHENTICATED,
        /**
         * The client has been closed; it cannot be authenticated again.
         */
        CLOSED
    }

    /**
     * The configuration of a new registration, or {@code null} if the client resumes {@link #savedSession}.
     */
    private final FcmConfig config;

    /**
     * The session to resume, or {@code null} if the client registers a new one from {@link #config}.
     */
    private final FcmSession savedSession;

    /**
     * The HTTP client the registration handshake is sent through; owned by this client and closed by
     * {@link #close()}.
     */
    private final HttpClient httpClient;

    /**
     * The factory every MCS socket is opened through.
     */
    private final SocketClientFactory sockets;

    /**
     * The registration handshake, sending through {@link #httpClient}.
     *
     * <p>It keeps no state between calls, so a retried {@link #authenticate()} reuses it.
     */
    private final FcmRegistration registration;

    /**
     * The hub every received data message is published to; shared with {@link #connection}.
     */
    private final PushNotificationHub<FcmNotification> notifications;

    /**
     * The current lifecycle state; every transition is a compare-and-set.
     */
    private final AtomicReference<State> state;

    /**
     * The factory the MCS connection's reader and heartbeat threads are created by.
     */
    private final ThreadFactory threads;

    /**
     * The session bound by {@link #authenticate()}, or {@code null} while the client is not authenticated.
     */
    private volatile FcmSession session;

    /**
     * The MCS connection started by {@link #authenticate()}, or {@code null} before it; closed by {@link #close()}.
     */
    private volatile FcmMcsConnection connection;

    /**
     * Creates an unauthenticated client.
     *
     * <p>Exactly one of {@code config} and {@code savedSession} is expected to be non-{@code null}. The HTTP client
     * is created here, but no network traffic happens before {@link #authenticate()}.
     *
     * @param config       the configuration of a new registration, or {@code null}
     * @param savedSession the session to resume, or {@code null}
     * @param http         the factory the HTTP client is created by
     * @param sockets      the factory every MCS socket is opened through
     * @param threads      the factory the connection's threads are created by
     * @throws NullPointerException if {@code http}, {@code sockets} or {@code threads} is {@code null}
     */
    public McsFcmClient(FcmConfig config, FcmSession savedSession, HttpClientFactory http, SocketClientFactory sockets,
                        ThreadFactory threads) {
        this.config = config;
        this.savedSession = savedSession;
        this.sockets = Objects.requireNonNull(sockets, "sockets cannot be null");
        this.threads = Objects.requireNonNull(threads, "threads cannot be null");
        this.httpClient = Objects.requireNonNull(http, "http cannot be null").newClient();
        this.registration = new FcmRegistration(httpClient);
        this.notifications = new PushNotificationHub<>();
        this.state = new AtomicReference<>(State.UNAUTHENTICATED);
    }

    /**
     * {@inheritDoc}
     *
     * <p>A client built from an {@link FcmConfig} registers a new session; one built from a saved
     * {@link FcmSession} runs only the registration steps whose results the session lacks. The call returns once the
     * MCS connection has been started, not once it has logged in: connection failures from then on are retried in
     * the background and are not reported to the caller.
     *
     * @throws IllegalStateException if another authentication is in progress, or the client is or becomes closed
     * @throws UncheckedIOException  if a registration request fails or is rejected
     */
    @Override
    public void authenticate() {
        if (!state.compareAndSet(State.UNAUTHENTICATED, State.AUTHENTICATING)) {
            var current = state.get();
            if (current == State.AUTHENTICATED) {
                if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "fcm client already authenticated, skipping authenticate");
                return;
            }
            throw new IllegalStateException("FcmClient already " + current);
        }
        if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "authenticating fcm client (resume={0})", savedSession != null);
        try {
            this.session = savedSession != null ? savedSession : FcmSession.newSession(config);
            registration.ensureCredentials(session);
            this.connection = new FcmMcsConnection(session, notifications, threads, sockets);
            this.connection.start();
            if (!state.compareAndSet(State.AUTHENTICATING, State.AUTHENTICATED)) {
                connection.close();
                throw new IllegalStateException("FcmClient closed during authentication");
            }
            if (LOGGER.isLoggable(Level.INFO)) LOGGER.log(Level.INFO, "fcm client authenticated");
        } catch (IOException e) {
            if (LOGGER.isLoggable(Level.WARNING)) LOGGER.log(Level.WARNING, "fcm authentication failed", e);
            rollbackAuthentication();
            throw new UncheckedIOException(e);
        } catch (RuntimeException | Error e) {
            if (LOGGER.isLoggable(Level.ERROR)) LOGGER.log(Level.ERROR, "fcm authentication failed unexpectedly", e);
            rollbackAuthentication();
            throw e;
        }
    }

    /**
     * Discards the session and connection of a failed {@link #authenticate()} and returns the client to
     * {@link State#UNAUTHENTICATED}, unless it has been closed meanwhile.
     */
    private void rollbackAuthentication() {
        this.session = null;
        this.connection = null;
        state.compareAndSet(State.AUTHENTICATING, State.UNAUTHENTICATED);
    }

    @Override
    public boolean isAuthenticated() {
        return state.get() == State.AUTHENTICATED;
    }

    @Override
    public FcmSession getSession() {
        requireAuthenticated();
        return session;
    }

    /**
     * {@inheritDoc}
     *
     * <p>The token is {@link FcmSession#fcmToken()}, obtained by the register3 step of the handshake; this method
     * makes no request.
     */
    @Override
    public String getPushToken() {
        requireAuthenticated();
        return session.fcmToken();
    }

    @Override
    public void addListener(PushListener<? super FcmNotification> listener) {
        notifications.addListener(listener);
    }

    @Override
    public boolean removeListener(PushListener<? super FcmNotification> listener) {
        return notifications.removeListener(listener);
    }

    @Override
    public FcmNotification awaitNotification(Predicate<? super FcmNotification> filter) throws InterruptedException {
        Objects.requireNonNull(filter, "filter cannot be null");
        requireAuthenticated();
        return notifications.await(filter, null).orElseThrow();
    }

    @Override
    public Optional<FcmNotification> awaitNotification(Predicate<? super FcmNotification> filter, Duration timeout) throws InterruptedException {
        Objects.requireNonNull(filter, "filter cannot be null");
        Objects.requireNonNull(timeout, "timeout cannot be null");
        requireAuthenticated();
        return notifications.await(filter, timeout);
    }

    /**
     * Checks that the client is in {@link State#AUTHENTICATED}.
     *
     * @throws IllegalStateException if the client is in any other state
     */
    private void requireAuthenticated() {
        var current = state.get();
        if (current != State.AUTHENTICATED) {
            throw new IllegalStateException(
                    "FcmClient must be authenticated first; current state=" + current);
        }
    }

    /**
     * {@inheritDoc}
     *
     * <p>Closing stops the MCS connection and its threads, releases every caller blocked in
     * {@link #awaitNotification(Predicate)} and closes the HTTP client. The client cannot be authenticated again.
     * Calling this method on a closed client has no effect.
     */
    @Override
    public void close() {
        var prev = state.getAndSet(State.CLOSED);
        if (prev == State.CLOSED) {
            return;
        }
        if (LOGGER.isLoggable(Level.INFO)) LOGGER.log(Level.INFO, "closing fcm client");
        var c = connection;
        if (c != null) {
            c.close();
        }
        notifications.close();
        httpClient.close();
    }
}

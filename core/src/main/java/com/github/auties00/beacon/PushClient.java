package com.github.auties00.beacon;

import java.time.Duration;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * A client that registers a device with a push-notification service and receives the notifications delivered to it.
 *
 * <p>A client starts unauthenticated. {@link #authenticate()} registers it with the push service, or resumes the
 * session it was built from, and opens the connection on which notifications arrive. From then on
 * {@link #getPushToken()} returns the token an application server addresses notifications to, every notification
 * that arrives is passed to the registered {@link PushListener}s, and {@link #awaitNotification(Predicate)} blocks
 * until one matching a filter has arrived. {@link #close()} ends the connection.
 *
 * <p>The client remembers the most recent notifications it received, so a waiter that starts after the
 * notification it wants arrived still finds it. For example, to read a value from a notification an application
 * server sends in response to a request:
 * {@snippet :
 * client.authenticate();
 * sendTokenToServer(client.getPushToken());
 * Optional<String> code = client.awaitNotification(n -> n.firstValue("code").isPresent(), Duration.ofMinutes(2))
 *         .flatMap(n -> n.firstValue("code"));
 * }
 *
 * <p>Instances are created by the vendor modules; this interface defines what every vendor client has in common.
 *
 * @implSpec
 * Implementations must be safe for use by multiple concurrent threads. {@link #authenticate()} must return at once
 * on an already authenticated client, and every received notification must be offered both to the listeners and to
 * the waiters.
 *
 * @param <N> the type of notification this client receives
 */
public interface PushClient<N extends PushNotification> extends AutoCloseable {
    /**
     * Registers this client with its push service and starts receiving notifications.
     *
     * <p>This method blocks until the registration completes and the connection is open. It returns immediately if
     * the client is already authenticated. If it fails, the client is left unauthenticated and the call can be
     * retried.
     *
     * @throws IllegalStateException        if the client is closed or another authentication is in progress
     * @throws java.io.UncheckedIOException if the push service cannot be reached or rejects the registration
     */
    void authenticate();

    /**
     * {@return {@code true} if this client holds an authenticated session with its push service}
     *
     * <p>A client is authenticated from the moment {@link #authenticate()} completes successfully until it is
     * closed, or until it loses a connection it does not re-establish by itself; such a client can be authenticated
     * again.
     */
    boolean isAuthenticated();

    /**
     * Returns the push token an application server addresses notifications for this device to.
     *
     * <p>The token may have to be requested from the push service, in which case this method blocks until it is.
     *
     * @return the push token
     * @throws IllegalStateException        if the client is not authenticated
     * @throws java.io.UncheckedIOException if the token has to be requested from the push service and the request
     *                                      fails
     */
    String getPushToken();

    /**
     * Registers a listener invoked for every notification this client receives after this call.
     *
     * <p>Listeners run on the client's connection thread, one notification at a time and in arrival order, so a
     * listener that blocks delays every later notification. A listener that throws a {@link RuntimeException} is
     * skipped for that notification and the other listeners still run. Registering the same listener twice invokes
     * it twice.
     *
     * @param listener the listener to add
     * @throws NullPointerException if {@code listener} is {@code null}
     */
    void addListener(PushListener<? super N> listener);

    /**
     * Removes one registration of a listener added with {@link #addListener(PushListener)}.
     *
     * @param listener the listener to remove
     * @return {@code true} if the listener was registered
     * @throws NullPointerException if {@code listener} is {@code null}
     */
    boolean removeListener(PushListener<? super N> listener);

    /**
     * Returns the first notification matching {@code filter}, blocking until one arrives.
     *
     * <p>The notifications this client remembers are searched first, oldest first, so a matching notification that
     * arrived before the call is returned at once. Every caller waiting for the same notification receives it.
     *
     * @param filter the predicate a notification must satisfy
     * @return the first matching notification
     * @throws NullPointerException  if {@code filter} is {@code null}
     * @throws IllegalStateException if the client is not authenticated, or is closed while waiting
     * @throws InterruptedException  if the calling thread is interrupted while waiting
     */
    N awaitNotification(Predicate<? super N> filter) throws InterruptedException;

    /**
     * Returns the first notification matching {@code filter}, blocking until one arrives or {@code timeout}
     * elapses.
     *
     * <p>This method behaves as {@link #awaitNotification(Predicate)}, except that it gives up once
     * {@code timeout} has elapsed.
     *
     * @param filter  the predicate a notification must satisfy
     * @param timeout the maximum time to wait; zero or negative only searches the notifications already received
     * @return the first matching notification, or an empty {@link Optional} if none arrived in time
     * @throws NullPointerException  if {@code filter} or {@code timeout} is {@code null}
     * @throws IllegalStateException if the client is not authenticated, or is closed while waiting
     * @throws InterruptedException  if the calling thread is interrupted while waiting
     */
    Optional<N> awaitNotification(Predicate<? super N> filter, Duration timeout) throws InterruptedException;

    /**
     * Closes the connection to the push service and releases every resource held by this client.
     *
     * <p>Callers blocked in {@link #awaitNotification(Predicate)} or {@link #awaitNotification(Predicate, Duration)}
     * are released with an {@link IllegalStateException}. Closing an already closed client has no effect.
     */
    @Override
    void close();
}

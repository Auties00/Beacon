package com.github.auties00.beacon.dispatch;

import com.github.auties00.beacon.PushListener;
import com.github.auties00.beacon.PushNotification;

import java.lang.System.Logger.Level;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/**
 * The notification history and listener fan-out behind a push client.
 *
 * <p>A hub has one producer, the client's connection thread, which calls {@link #publish(PushNotification)} once
 * per received notification. Listeners run synchronously inside that call, in registration order. Threads blocked
 * in {@link #await(Predicate, Duration)} search the last {@value #HISTORY_CAPACITY} published notifications, so a
 * waiter that starts after the notification it wants was published still finds it.
 *
 * <p>Listener registration and {@code await} are safe for use by multiple concurrent threads.
 *
 * @implNote
 * This implementation blocks waiters on a monitor with {@code wait}/{@code notifyAll}: since JDK 24 (JEP 491) a
 * virtual thread waiting inside {@code synchronized} no longer pins its carrier thread.
 *
 * @param <N> the type of notification held
 */
public final class PushNotificationHub<N extends PushNotification> {
    /**
     * The logger that reports failing listeners.
     */
    private static final System.Logger LOGGER = System.getLogger(PushNotificationHub.class.getName());

    /**
     * The maximum number of notifications retained for late waiters.
     */
    public static final int HISTORY_CAPACITY = 64;

    /**
     * The monitor guarding {@link #history} and {@link #closed}, and on which waiters block.
     */
    private final Object lock;

    /**
     * The retained notifications, oldest first, at most {@link #HISTORY_CAPACITY} of them.
     */
    private final ArrayDeque<N> history;

    /**
     * The registered listeners, in registration order.
     */
    private final CopyOnWriteArrayList<PushListener<? super N>> listeners;

    /**
     * Whether {@link #close()} has been called.
     */
    private boolean closed;

    /**
     * Creates an open hub with no listeners and an empty history.
     */
    public PushNotificationHub() {
        this.lock = new Object();
        this.history = new ArrayDeque<>(HISTORY_CAPACITY);
        this.listeners = new CopyOnWriteArrayList<>();
    }

    /**
     * Registers a listener invoked for every notification published after this call.
     *
     * <p>Registering the same listener twice invokes it twice.
     *
     * @param listener the listener to add
     * @throws NullPointerException if {@code listener} is {@code null}
     */
    public void addListener(PushListener<? super N> listener) {
        listeners.add(Objects.requireNonNull(listener, "listener cannot be null"));
    }

    /**
     * Removes one registration of a listener.
     *
     * @param listener the listener to remove
     * @return {@code true} if the listener was registered
     * @throws NullPointerException if {@code listener} is {@code null}
     */
    public boolean removeListener(PushListener<? super N> listener) {
        return listeners.remove(Objects.requireNonNull(listener, "listener cannot be null"));
    }

    /**
     * Publishes a received notification to the waiters and the listeners.
     *
     * <p>The notification is added to the history, evicting the oldest one when the history is full, and every
     * waiter is woken. Every listener is then invoked on the calling thread; a listener that throws a
     * {@link RuntimeException} is logged and the remaining listeners still run. Once the hub is closed this method
     * does nothing.
     *
     * @param notification the received notification
     * @throws NullPointerException if {@code notification} is {@code null}
     */
    public void publish(N notification) {
        Objects.requireNonNull(notification, "notification cannot be null");
        synchronized (lock) {
            if (closed) {
                return;
            }
            if (history.size() == HISTORY_CAPACITY) {
                history.removeFirst();
            }
            history.addLast(notification);
            lock.notifyAll();
        }
        for (var listener : listeners) {
            try {
                listener.onNotification(notification);
            } catch (RuntimeException exception) {
                if (LOGGER.isLoggable(Level.WARNING)) LOGGER.log(Level.WARNING, "push listener failed", exception);
            }
        }
    }

    /**
     * Returns the oldest retained notification matching {@code filter}, waiting for one to be published if none is
     * retained.
     *
     * <p>A retained match is returned even if the hub is closed.
     *
     * @param filter  the predicate a notification must satisfy
     * @param timeout the maximum time to wait, or {@code null} to wait without a limit; zero or negative only
     *                searches the history
     * @return the matching notification, or an empty {@link Optional} if {@code timeout} elapsed first
     * @throws NullPointerException  if {@code filter} is {@code null}
     * @throws IllegalStateException if the hub is closed before a match is published
     * @throws InterruptedException  if the calling thread is interrupted while waiting
     */
    public Optional<N> await(Predicate<? super N> filter, Duration timeout) throws InterruptedException {
        Objects.requireNonNull(filter, "filter cannot be null");
        var deadline = timeout == null ? 0L : System.nanoTime() + Math.max(0L, saturatedNanos(timeout));
        synchronized (lock) {
            while (true) {
                for (var notification : history) {
                    if (filter.test(notification)) {
                        return Optional.of(notification);
                    }
                }
                if (closed) {
                    throw new IllegalStateException("The push client was closed");
                }
                if (timeout == null) {
                    lock.wait();
                } else {
                    var remaining = deadline - System.nanoTime();
                    if (remaining <= 0L) {
                        return Optional.empty();
                    }
                    lock.wait(Math.max(1L, remaining / 1_000_000L));
                }
            }
        }
    }

    /**
     * Converts a duration to nanoseconds, saturating instead of overflowing.
     *
     * <p>A positive duration too long to represent yields {@code Long.MAX_VALUE / 2}, so that a deadline computed by
     * adding it to {@link System#nanoTime()} can still be compared by subtraction.
     *
     * @param duration the duration to convert
     * @return the length of {@code duration} in nanoseconds, saturated on overflow
     */
    private static long saturatedNanos(Duration duration) {
        try {
            return duration.toNanos();
        } catch (ArithmeticException _) {
            return duration.isNegative() ? Long.MIN_VALUE : Long.MAX_VALUE / 2;
        }
    }

    /**
     * Closes this hub.
     *
     * <p>Every thread blocked in {@link #await(Predicate, Duration)} without a retained match is released with an
     * {@link IllegalStateException}, and later calls to {@link #publish(PushNotification)} are ignored. Closing an
     * already closed hub has no effect.
     */
    public void close() {
        synchronized (lock) {
            closed = true;
            lock.notifyAll();
        }
    }
}

package com.github.auties00.beacon;

/**
 * A listener invoked for each notification a {@link PushClient} receives.
 *
 * <p>A listener is registered with {@link PushClient#addListener(PushListener)}, which specifies the thread it runs
 * on and what happens when it throws.
 *
 * @param <N> the type of notification observed
 */
@FunctionalInterface
public interface PushListener<N extends PushNotification> {
    /**
     * Invoked when the client receives a notification.
     *
     * @param notification the received notification, never {@code null}
     */
    void onNotification(N notification);
}

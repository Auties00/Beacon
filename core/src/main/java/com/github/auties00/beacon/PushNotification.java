package com.github.auties00.beacon;

import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * A notification a {@link PushClient} received from its push service.
 *
 * <p>Every vendor delivers a set of named values next to the raw payload: a Firebase data message carries its
 * {@code data} map, an Apple notification the top-level fields of its JSON payload. {@link #values()} exposes them
 * uniformly, so code that only looks up a key does not depend on the vendor. Vendor-specific subtypes expose the
 * rest of what their protocol delivers.
 *
 * @implSpec
 * Implementations must be immutable.
 */
public interface PushNotification {
    /**
     * {@return the instant the client received this notification}
     */
    Instant receivedAt();

    /**
     * {@return an unmodifiable map of the named values this notification carries, in the order the push service
     * sent them} The map is empty if the notification carries no values.
     */
    Map<String, String> values();

    /**
     * Returns the value this notification carries under {@code key}.
     *
     * @implSpec
     * The default implementation looks {@code key} up in {@link #values()}.
     *
     * @param key the name of the value
     * @return the value, or an empty {@link Optional} if the notification carries none under {@code key}
     * @throws NullPointerException if {@code key} is {@code null}
     */
    default Optional<String> firstValue(String key) {
        return Optional.ofNullable(values().get(Objects.requireNonNull(key, "key cannot be null")));
    }

    /**
     * Returns the raw payload of this notification as the push service delivered it.
     *
     * <p>The buffer is a read-only view of the received bytes, not a copy. Every call returns a new view positioned
     * at the start of the payload, so the caller may consume it freely.
     *
     * @return a read-only buffer over the payload, empty if the notification carries no payload
     */
    ByteBuffer payload();
}

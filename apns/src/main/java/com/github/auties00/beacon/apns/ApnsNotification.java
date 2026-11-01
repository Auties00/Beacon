package com.github.auties00.beacon.apns;

import com.github.auties00.beacon.PushNotification;

import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * An Apple Push Notification service notification received by an {@link ApnsClient}.
 *
 * <p>The {@link #payload() payload} is the notification payload as the courier delivered it, normally a JSON object
 * such as:
 *
 * {@snippet lang=json :
 *   {"aps":{"alert":"Hi"},"code":"123456"}
 * }
 *
 * <p>The {@link #values() values} are the top-level fields of that object, each rendered as a string: a string field
 * as its text, a number or boolean as its literal, a nested object or array as its JSON. A payload that is not a
 * JSON object yields no values.
 *
 * @param receivedAt the instant the client received the notification
 * @param topic      the bundle identifier the notification is addressed to, or {@code null} if it is none of the
 *                   client's topics
 * @param values     the top-level payload fields, in payload order
 * @param payload    the payload, or {@code null} for none; the buffer is not copied, so its content must not change
 *                   afterwards
 */
public record ApnsNotification(Instant receivedAt, String topic, Map<String, String> values,
                               ByteBuffer payload) implements PushNotification {
    /**
     * The payload of a notification that carries none.
     */
    private static final ByteBuffer EMPTY = ByteBuffer.allocate(0).asReadOnlyBuffer();

    /**
     * Creates a notification.
     *
     * <p>The {@code values} are copied into an unmodifiable map that keeps their order; the {@code payload} is kept as
     * a read-only view, and a {@code null} payload is replaced by an empty one.
     *
     * @throws NullPointerException if {@code receivedAt} or {@code values} is {@code null}
     */
    public ApnsNotification {
        Objects.requireNonNull(receivedAt, "receivedAt cannot be null");
        values = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(values, "values cannot be null")));
        payload = payload == null ? EMPTY : payload.asReadOnlyBuffer();
    }

    /**
     * Returns the bundle identifier this notification is addressed to.
     *
     * @return the topic, or an empty {@link Optional} if it is none of the client's topics
     */
    public Optional<String> resolvedTopic() {
        return Optional.ofNullable(topic);
    }

    @Override
    public ByteBuffer payload() {
        return payload.duplicate();
    }
}

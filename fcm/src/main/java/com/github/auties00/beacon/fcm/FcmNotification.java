package com.github.auties00.beacon.fcm;

import com.github.auties00.beacon.PushNotification;

import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * A Firebase Cloud Messaging data message received by an {@link FcmClient}.
 *
 * <p>{@link #values()} is the message's {@code data} map, the key and value pairs the sender put in the FCM
 * {@code data} object, in the order they arrived. {@link #payload()} is the binary {@code raw_data} a sender may attach
 * instead of, or in addition to, the map.
 *
 * @param receivedAt   the instant the client received the message
 * @param from         the sender of the message, usually the Firebase sender id or a topic path, or {@code null}
 * @param category     the package name the message was addressed to, or {@code null}
 * @param persistentId the id the server assigned to the message, which the client acknowledges on its next login so
 *                     the message is not delivered again, or {@code null}
 * @param values       the {@code data} map; it is copied
 * @param payload      the {@code raw_data} bytes, or {@code null} for none; the buffer is not copied, so its content
 *                     must not change afterwards
 */
public record FcmNotification(Instant receivedAt, String from, String category, String persistentId,
                              Map<String, String> values, ByteBuffer payload) implements PushNotification {
    /**
     * The payload of a message without {@code raw_data}.
     */
    private static final ByteBuffer EMPTY = ByteBuffer.allocate(0).asReadOnlyBuffer();

    /**
     * Creates a notification, copying {@code values} into an unmodifiable map that keeps their order.
     *
     * @throws NullPointerException if {@code receivedAt} or {@code values} is {@code null}
     */
    public FcmNotification {
        Objects.requireNonNull(receivedAt, "receivedAt cannot be null");
        values = Collections.unmodifiableMap(new LinkedHashMap<>(
                Objects.requireNonNull(values, "values cannot be null")));
        payload = payload == null ? EMPTY : payload.asReadOnlyBuffer();
    }

    /**
     * Returns the sender of the message.
     *
     * @return the sender, usually the Firebase sender id or a topic path, or an empty {@link Optional} if the message
     *         did not carry one
     */
    public Optional<String> sender() {
        return Optional.ofNullable(from);
    }

    @Override
    public ByteBuffer payload() {
        return payload.duplicate();
    }
}

package com.github.auties00.beacon.apns;

import it.auties.protobuf.annotation.ProtobufMessage;
import it.auties.protobuf.annotation.ProtobufProperty;
import it.auties.protobuf.model.ProtobufType;

import java.util.List;

/**
 * The set of topics an {@link ApnsClient} subscribes to.
 *
 * <p>A topic is the bundle identifier of an iOS app, matched exactly and case-sensitively against the app's
 * {@code CFBundleIdentifier}. The courier delivers only the notifications addressed to a subscribed topic, so every
 * topic must be known before the client connects. {@link #of(String...)} creates a config:
 *
 * {@snippet :
 *   var config = ApnsConfig.of("com.example.app", "com.example.app.voip");
 * }
 *
 * <p>A config is part of the {@link ApnsSession} of a client, so a saved session restores its topics together with
 * the device credentials. Instances are immutable.
 *
 * @apiNote An app's VoIP notifications are addressed to the {@code .voip} variant of its bundle identifier, which
 * must be listed as a topic of its own.
 */
@ProtobufMessage(name = "ApnsConfig")
public final class ApnsConfig {
    /**
     * The subscribed bundle identifiers, in order; the first is the one {@link ApnsClient#getPushToken()} returns
     * the token of.
     */
    @ProtobufProperty(index = 1, type = ProtobufType.STRING)
    List<String> topics;

    /**
     * Creates a config from a list of topics, which is copied.
     *
     * <p>This constructor is also the one the generated {@code ApnsConfigBuilder} and the protobuf decoder use, so it
     * performs none of the checks of {@link #of(String...)}.
     *
     * @param topics the bundle identifiers to subscribe to, or {@code null} for none
     */
    ApnsConfig(List<String> topics) {
        this.topics = topics == null ? List.of() : List.copyOf(topics);
    }

    /**
     * Returns a config subscribed to the given topics.
     *
     * @param topics the bundle identifiers to subscribe to, in order; the first is the one
     *               {@link ApnsClient#getPushToken()} returns the token of
     * @return a config subscribed to {@code topics}
     * @throws NullPointerException     if {@code topics} or any of its elements is {@code null}
     * @throws IllegalArgumentException if {@code topics} is empty or any of its elements is blank
     */
    public static ApnsConfig of(String... topics) {
        var list = List.of(topics);
        if (list.isEmpty()) {
            throw new IllegalArgumentException("At least one topic is required");
        }
        for (var topic : list) {
            if (topic.isBlank()) {
                throw new IllegalArgumentException("A topic cannot be blank");
            }
        }
        return new ApnsConfig(list);
    }

    /**
     * {@return an unmodifiable list of the subscribed bundle identifiers, in order}
     */
    public List<String> topics() {
        return topics;
    }
}

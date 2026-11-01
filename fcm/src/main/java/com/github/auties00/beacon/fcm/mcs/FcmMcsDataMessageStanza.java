package com.github.auties00.beacon.fcm.mcs;

import it.auties.protobuf.annotation.ProtobufMessage;
import it.auties.protobuf.annotation.ProtobufProperty;
import it.auties.protobuf.model.ProtobufType;

import java.nio.ByteBuffer;
import java.util.List;

/**
 * A data message the MCS server delivers to the device.
 *
 * <p>A data message carries what an application server sent to the device's registration token: the key and value
 * pairs of its {@code data} object as {@link #appData()}, and an optional binary {@link #rawData()}. Its
 * {@link #persistentId()} is reported back to the server on the next {@link FcmMcsLoginRequest}, so the server does
 * not deliver the message again.
 *
 * @implNote The field numbers are those of the {@code DataMessageStanza} message of Chromium's {@code mcs.proto}.
 * The message travels in an MCS frame of tag {@code 8}.
 */
@ProtobufMessage(name = "FcmMcsDataMessageStanza")
public final class FcmMcsDataMessageStanza {
    /**
     * The id of the message, opaque to the device.
     */
    @ProtobufProperty(index = 2, type = ProtobufType.STRING)
    String id;

    /**
     * The sender of the message, usually the sender id of the Firebase project or a topic path.
     */
    @ProtobufProperty(index = 3, type = ProtobufType.STRING)
    String from;

    /**
     * The category of the message, usually the package name of the app it is addressed to.
     */
    @ProtobufProperty(index = 5, type = ProtobufType.STRING)
    String category;

    /**
     * The collapse key the sender attached to the message, or {@code null} if it attached none.
     */
    @ProtobufProperty(index = 6, type = ProtobufType.STRING)
    String token;

    /**
     * The key and value pairs of the message's {@code data} object, in the order the server sent them.
     */
    @ProtobufProperty(index = 7, type = ProtobufType.MESSAGE)
    List<AppData> appData;

    /**
     * The id the server assigned to the message for acknowledgement, which the device reports on its next login.
     */
    @ProtobufProperty(index = 9, type = ProtobufType.STRING)
    String persistentId;

    /**
     * The time to live the sender attached to the message, in seconds.
     */
    @ProtobufProperty(index = 17, type = ProtobufType.INT64)
    long ttl;

    /**
     * The time the server sent the message.
     */
    @ProtobufProperty(index = 18, type = ProtobufType.INT64)
    long sent;

    /**
     * The binary payload of the message, or {@code null} if it carries none.
     */
    @ProtobufProperty(index = 21, type = ProtobufType.BYTES)
    ByteBuffer rawData;

    /**
     * Creates a data message with the given field values.
     *
     * @param id           the id of the message
     * @param from         the sender of the message
     * @param category     the category of the message
     * @param token        the collapse key
     * @param appData      the key and value pairs of the {@code data} object
     * @param persistentId the id to acknowledge the message with
     * @param ttl          the time to live, in seconds
     * @param sent         the time the server sent the message
     * @param rawData      the binary payload
     */
    FcmMcsDataMessageStanza(String id, String from, String category, String token,
                            List<AppData> appData, String persistentId, long ttl,
                            long sent, ByteBuffer rawData) {
        this.id = id;
        this.from = from;
        this.category = category;
        this.token = token;
        this.appData = appData;
        this.persistentId = persistentId;
        this.ttl = ttl;
        this.sent = sent;
        this.rawData = rawData;
    }

    /**
     * {@return the id of the message, or {@code null} if it carries none}
     */
    public String id() {
        return id;
    }

    /**
     * {@return the sender of the message, or {@code null} if it carries none}
     */
    public String from() {
        return from;
    }

    /**
     * {@return the category of the message, or {@code null} if it carries none}
     */
    public String category() {
        return category;
    }

    /**
     * {@return the collapse key of the message, or {@code null} if it carries none}
     */
    public String token() {
        return token;
    }

    /**
     * {@return the key and value pairs of the message's {@code data} object, or {@code null} if it carries none}
     */
    public List<AppData> appData() {
        return appData;
    }

    /**
     * {@return the id to acknowledge the message with, or {@code null} if it carries none}
     */
    public String persistentId() {
        return persistentId;
    }

    /**
     * {@return the time to live of the message, in seconds}
     */
    public long ttl() {
        return ttl;
    }

    /**
     * {@return the time the server sent the message}
     */
    public long sent() {
        return sent;
    }

    /**
     * Returns the binary payload of the message.
     *
     * <p>The buffer is a slice of the received frame, not a copy.
     *
     * @return the binary payload, or {@code null} if the message carries none
     */
    public ByteBuffer rawData() {
        return rawData;
    }

    /**
     * One key and value pair of the {@code data} object of an {@link FcmMcsDataMessageStanza}.
     */
    @ProtobufMessage(name = "FcmMcsDataMessageStanza.AppData")
    public static final class AppData {
        /**
         * The key of the pair.
         */
        @ProtobufProperty(index = 1, type = ProtobufType.STRING)
        String key;

        /**
         * The value of the pair.
         */
        @ProtobufProperty(index = 2, type = ProtobufType.STRING)
        String value;

        /**
         * Creates a pair with the given key and value.
         *
         * @param key   the key of the pair
         * @param value the value of the pair
         */
        AppData(String key, String value) {
            this.key = key;
            this.value = value;
        }

        /**
         * {@return the key of the pair}
         */
        public String key() {
            return key;
        }

        /**
         * {@return the value of the pair}
         */
        public String value() {
            return value;
        }
    }
}

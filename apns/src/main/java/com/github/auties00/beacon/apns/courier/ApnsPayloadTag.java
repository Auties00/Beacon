package com.github.auties00.beacon.apns.courier;

/**
 * The type of an APNs courier packet, encoded as the first byte of the packet.
 *
 * <p>The constants are the packet types of the {@code apns-security-v3} courier protocol; their names follow the ones
 * Apple's push daemon {@code apsd} uses. Each constant documents the direction of the packet relative to the device.
 */
public enum ApnsPayloadTag {
    /**
     * A login, sent by the device right after the TLS handshake.
     *
     * <p>It carries the device certificate, a nonce and the signature of the nonce by the device private key. The
     * courier answers with {@link #READY}.
     */
    CONNECT(0x07),
    /**
     * The answer to a {@link #CONNECT}, sent by the courier.
     *
     * <p>It carries a status, zero on success, and the authentication token the device presents in its later
     * requests.
     */
    READY(0x08),
    /**
     * A topic subscription, sent by the device.
     *
     * <p>It carries the SHA-1 hashes of the bundle identifiers the device subscribes to; the courier delivers only
     * notifications addressed to one of them.
     */
    FILTER(0x09),
    /**
     * A notification, sent by the courier.
     *
     * <p>It carries the notification id, the topic hash and the payload. The device acknowledges it with
     * {@link #ACK}.
     */
    NOTIFICATION(0x0A),
    /**
     * The acknowledgement of a {@link #NOTIFICATION}, sent by the device.
     *
     * <p>It carries the id of the notification and a status. The courier delivers an unacknowledged notification
     * again.
     */
    ACK(0x0B),
    /**
     * A keep-alive, sent by the device.
     */
    KEEP_ALIVE_SEND(0x0C),
    /**
     * The answer to a {@link #KEEP_ALIVE_SEND}, sent by the courier.
     */
    KEEP_ALIVE_ACK(0x0D),
    /**
     * A notice that the courier has no storage left for the device, sent by the courier.
     */
    NO_STORAGE(0x0E),
    /**
     * A request for the push token of a topic, sent by the device.
     *
     * <p>It carries the authentication token from {@link #READY} and the topic hash. The courier answers with
     * {@link #TOKEN_RESPONSE}.
     */
    GET_TOKEN(0x11),
    /**
     * The answer to a {@link #GET_TOKEN}, sent by the courier.
     *
     * <p>It carries the 32-byte push token and the topic hash of the request.
     */
    TOKEN_RESPONSE(0x12),
    /**
     * A device state announcement, sent by the device after {@link #READY}.
     */
    STATE(0x14),
    /**
     * A publish-subscribe request, sent by the device.
     */
    PUB_SUB(0x1D),
    /**
     * The answer to a {@link #PUB_SUB}, sent by the courier.
     */
    PUB_SUB_RESPONSE(0x20);

    /**
     * The tags indexed by their wire byte; an index that is not the byte of any tag holds {@code null}.
     */
    private static final ApnsPayloadTag[] BY_VALUE = buildLookup();

    /**
     * The wire byte of this tag.
     */
    private final int value;

    /**
     * Creates a tag.
     *
     * @param value the wire byte of the tag
     */
    ApnsPayloadTag(int value) {
        this.value = value;
    }

    /**
     * {@return the wire byte of this tag, an unsigned value}
     */
    public int value() {
        return value;
    }

    /**
     * Returns the tag with a wire byte.
     *
     * @param value the wire byte, as an unsigned value
     * @return the tag, or {@code null} if {@code value} is the byte of no tag
     */
    public static ApnsPayloadTag of(int value) {
        if (value < 0 || value >= BY_VALUE.length) {
            return null;
        }
        return BY_VALUE[value];
    }

    /**
     * Returns a new table of the tags indexed by their wire byte, as long as the largest wire byte plus one.
     *
     * @return the table
     */
    private static ApnsPayloadTag[] buildLookup() {
        var max = 0;
        for (var tag : values()) {
            if (tag.value > max) {
                max = tag.value;
            }
        }
        var table = new ApnsPayloadTag[max + 1];
        for (var tag : values()) {
            table[tag.value] = tag;
        }
        return table;
    }
}

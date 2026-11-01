package com.github.auties00.beacon.apns.courier;

import java.nio.ByteBuffer;
import java.util.Map;

/**
 * A packet received from the APNs courier.
 *
 * <p>On the wire a packet is a one-byte {@link ApnsPayloadTag tag}, a four-byte big-endian payload length and the
 * payload, a sequence of fields each made of a one-byte field id, a two-byte big-endian value length and the value.
 * Field ids are scoped to the tag: the same id carries different values in packets of different types.
 *
 * @param tag    the type of the packet, or {@code null} if its tag byte is not one of {@link ApnsPayloadTag}
 * @param fields the field values by field id, in the order they appear in the packet
 */
public record ApnsPacket(ApnsPayloadTag tag, Map<Integer, ByteBuffer> fields) {
}

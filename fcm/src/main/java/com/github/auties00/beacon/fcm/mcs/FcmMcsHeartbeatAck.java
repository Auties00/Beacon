package com.github.auties00.beacon.fcm.mcs;

import it.auties.protobuf.annotation.ProtobufMessage;
import it.auties.protobuf.annotation.ProtobufProperty;
import it.auties.protobuf.model.ProtobufType;

/**
 * The answer to an {@link FcmMcsHeartbeatPing}, sent by either side of an MCS connection.
 *
 * <p>The device answers every ping the server sends with an ack, which tells the server the connection is alive and
 * how far the device has read the stream.
 *
 * @implNote The field numbers are those of the {@code HeartbeatAck} message of Chromium's {@code mcs.proto}. The
 * message travels in an MCS frame of tag {@code 1}.
 */
@ProtobufMessage(name = "FcmMcsHeartbeatAck")
public final class FcmMcsHeartbeatAck {
    /**
     * The stream id of the last frame the sender of the ack received on the connection.
     */
    @ProtobufProperty(index = 2, type = ProtobufType.INT64)
    long lastStreamIdReceived;

    /**
     * The status of the sender of the ack, {@code 0} when it reports none.
     */
    @ProtobufProperty(index = 3, type = ProtobufType.INT64)
    long status;

    /**
     * Creates an ack with the given field values.
     *
     * @param lastStreamIdReceived the stream id of the last frame received
     * @param status               the status of the sender
     */
    FcmMcsHeartbeatAck(long lastStreamIdReceived, long status) {
        this.lastStreamIdReceived = lastStreamIdReceived;
        this.status = status;
    }
}

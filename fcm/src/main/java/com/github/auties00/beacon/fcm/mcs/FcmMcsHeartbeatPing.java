package com.github.auties00.beacon.fcm.mcs;

import it.auties.protobuf.annotation.ProtobufMessage;
import it.auties.protobuf.annotation.ProtobufProperty;
import it.auties.protobuf.model.ProtobufType;

/**
 * A liveness probe sent by either side of an MCS connection.
 *
 * <p>The device sends a ping periodically to keep an idle connection open, and the server may send one to check that
 * the device is still there. The receiver of a ping answers it with an {@link FcmMcsHeartbeatAck}.
 *
 * @implNote The field numbers are those of the {@code HeartbeatPing} message of Chromium's {@code mcs.proto}. The
 * message travels in an MCS frame of tag {@code 0}.
 */
@ProtobufMessage(name = "FcmMcsHeartbeatPing")
public final class FcmMcsHeartbeatPing {
    /**
     * The stream id of the last frame the sender of the ping received on the connection.
     */
    @ProtobufProperty(index = 2, type = ProtobufType.INT64)
    long lastStreamIdReceived;

    /**
     * Creates a ping with the given field value.
     *
     * @param lastStreamIdReceived the stream id of the last frame received
     */
    FcmMcsHeartbeatPing(long lastStreamIdReceived) {
        this.lastStreamIdReceived = lastStreamIdReceived;
    }

    /**
     * {@return the stream id of the last frame the sender of the ping received on the connection}
     */
    public long lastStreamIdReceived() {
        return lastStreamIdReceived;
    }
}

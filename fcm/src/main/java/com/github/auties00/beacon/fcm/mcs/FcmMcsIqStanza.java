package com.github.auties00.beacon.fcm.mcs;

import it.auties.protobuf.annotation.ProtobufMessage;
import it.auties.protobuf.annotation.ProtobufProperty;
import it.auties.protobuf.model.ProtobufType;

/**
 * An info/query request or reply on an MCS connection.
 *
 * <p>The device uses it to acknowledge the frames it has read: a stream ack is an iq of type set whose
 * {@link Extension} has id {@code 13} and no data, and whose {@link #lastStreamIdReceived} tells the server which
 * frames it may stop retrying.
 *
 * @implNote The field numbers are those of the {@code IqStanza} message of Chromium's {@code mcs.proto}. The message
 * travels in an MCS frame of tag {@code 7}.
 */
@ProtobufMessage(name = "FcmMcsIqStanza")
public final class FcmMcsIqStanza {
    /**
     * The type of the iq: {@code 0} get, {@code 1} set, {@code 2} result, {@code 3} error.
     */
    @ProtobufProperty(index = 2, type = ProtobufType.INT64)
    long type;

    /**
     * The id that pairs a request with its reply, empty for a stream ack.
     */
    @ProtobufProperty(index = 3, type = ProtobufType.STRING)
    String id;

    /**
     * The extension that carries the payload of the iq.
     */
    @ProtobufProperty(index = 7, type = ProtobufType.MESSAGE)
    Extension extension;

    /**
     * The stream id of the last frame the sender of the iq received on the connection.
     */
    @ProtobufProperty(index = 10, type = ProtobufType.INT64)
    long lastStreamIdReceived;

    /**
     * The status of the sender of the iq, {@code 0} when it reports none.
     */
    @ProtobufProperty(index = 12, type = ProtobufType.INT64)
    long status;

    /**
     * Creates an iq with the given field values.
     *
     * @param type                 the type of the iq
     * @param id                   the id pairing a request with its reply
     * @param extension            the extension carrying the payload
     * @param lastStreamIdReceived the stream id of the last frame received
     * @param status               the status of the sender
     */
    FcmMcsIqStanza(long type, String id, Extension extension,
                   long lastStreamIdReceived, long status) {
        this.type = type;
        this.id = id;
        this.extension = extension;
        this.lastStreamIdReceived = lastStreamIdReceived;
        this.status = status;
    }

    /**
     * The payload of an {@link FcmMcsIqStanza}, identified by an extension id.
     *
     * @implNote Extension id {@code 13} is the stream ack and {@code 12} the selective ack.
     */
    @ProtobufMessage(name = "FcmMcsIqStanza.Extension")
    public static final class Extension {
        /**
         * The id naming the kind of extension, such as {@code 13} for a stream ack.
         */
        @ProtobufProperty(index = 1, type = ProtobufType.INT64)
        long id;

        /**
         * The encoded payload of the extension, empty for a stream ack.
         */
        @ProtobufProperty(index = 2, type = ProtobufType.BYTES)
        byte[] data;

        /**
         * Creates an extension with the given id and payload.
         *
         * @param id   the id naming the kind of extension
         * @param data the encoded payload
         */
        Extension(long id, byte[] data) {
            this.id = id;
            this.data = data;
        }
    }
}

package com.github.auties00.beacon.fcm.checkin;

import it.auties.protobuf.annotation.ProtobufMessage;
import it.auties.protobuf.annotation.ProtobufProperty;
import it.auties.protobuf.model.ProtobufType;

/**
 * The response of {@code android.clients.google.com/checkin} to an {@link FcmCheckinRequest}.
 *
 * <p>The response carries the credentials the server assigned to the device: its Android id and the security token
 * paired with it, which the device logs in to MCS and authorizes GCM registrations with.
 *
 * @implNote The field numbers are those of the {@code AndroidCheckinResponse} message of Android's
 * {@code checkin.proto}. Only the two credential fields are modeled; the decoder skips every other field.
 */
@ProtobufMessage(name = "FcmCheckinResponse")
public final class FcmCheckinResponse {
    /**
     * The 64-bit Android id the server assigned to the device, or {@code 0} if the response carries none.
     */
    @ProtobufProperty(index = 7, type = ProtobufType.FIXED64)
    long androidId;

    /**
     * The 64-bit security token paired with {@link #androidId}, or {@code 0} if the response carries none.
     */
    @ProtobufProperty(index = 8, type = ProtobufType.FIXED64)
    long securityToken;

    /**
     * Creates a response with the given field values.
     *
     * @param androidId     the Android id assigned to the device
     * @param securityToken the security token paired with the Android id
     */
    FcmCheckinResponse(long androidId, long securityToken) {
        this.androidId = androidId;
        this.securityToken = securityToken;
    }

    /**
     * {@return the Android id the server assigned to the device, or {@code 0} if the response carries none}
     */
    public long androidId() {
        return androidId;
    }

    /**
     * {@return the security token paired with the Android id, or {@code 0} if the response carries none}
     */
    public long securityToken() {
        return securityToken;
    }
}

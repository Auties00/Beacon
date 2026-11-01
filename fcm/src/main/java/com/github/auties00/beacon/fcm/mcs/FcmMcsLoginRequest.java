package com.github.auties00.beacon.fcm.mcs;

import com.github.auties00.beacon.fcm.checkin.FcmCheckinResponse;
import it.auties.protobuf.annotation.ProtobufMessage;
import it.auties.protobuf.annotation.ProtobufProperty;
import it.auties.protobuf.model.ProtobufType;

import java.util.List;

/**
 * The login request a device sends to open an MCS connection.
 *
 * <p>The request is the first frame of the connection, sent right after the one-byte protocol version. It
 * authenticates the device with the Android id and security token of its {@link FcmCheckinResponse}, and lists the
 * persistent ids of the messages the device already received, so the server does not deliver them again. The server
 * answers with an {@link FcmMcsLoginResponse}.
 *
 * @implNote The field numbers are those of the {@code LoginRequest} message of Chromium's {@code mcs.proto}. The
 * message travels in an MCS frame of tag {@code 2}.
 */
@ProtobufMessage(name = "FcmMcsLoginRequest")
public final class FcmMcsLoginRequest {
    /**
     * The id of the client software, such as {@code "android-30"}.
     */
    @ProtobufProperty(index = 1, type = ProtobufType.STRING)
    String id;

    /**
     * The domain the device logs in to, {@code "mcs.android.com"}.
     */
    @ProtobufProperty(index = 2, type = ProtobufType.STRING)
    String domain;

    /**
     * The user name, the decimal Android id of the device.
     */
    @ProtobufProperty(index = 3, type = ProtobufType.STRING)
    String user;

    /**
     * The resource, the decimal Android id of the device.
     */
    @ProtobufProperty(index = 4, type = ProtobufType.STRING)
    String resource;

    /**
     * The password, the decimal security token of the device.
     */
    @ProtobufProperty(index = 5, type = ProtobufType.STRING)
    String authToken;

    /**
     * The device id, {@code "android-"} followed by the Android id of the device in lowercase hexadecimal.
     */
    @ProtobufProperty(index = 6, type = ProtobufType.STRING)
    String deviceId;

    /**
     * The settings the device sends with its login, such as {@code new_vc=1}.
     */
    @ProtobufProperty(index = 8, type = ProtobufType.MESSAGE)
    List<Setting> settings;

    /**
     * The persistent ids of the messages the device already received.
     */
    @ProtobufProperty(index = 10, type = ProtobufType.STRING)
    List<String> persistentIds;

    /**
     * Whether the device asks the server to adapt the heartbeat interval to the network.
     */
    @ProtobufProperty(index = 12, type = ProtobufType.BOOL)
    boolean adaptiveHeartbeat;

    /**
     * Whether the device acknowledges messages with the RMQ2 scheme, by persistent id and stream id.
     */
    @ProtobufProperty(index = 14, type = ProtobufType.BOOL)
    boolean useRmq2;

    /**
     * The authentication scheme of {@link #user} and {@link #authToken}, {@code 2} for an Android id.
     */
    @ProtobufProperty(index = 16, type = ProtobufType.INT64)
    long authService;

    /**
     * The type of network the device reports being on.
     */
    @ProtobufProperty(index = 17, type = ProtobufType.INT64)
    long networkType;

    /**
     * Creates a login request with the given field values.
     *
     * @param id                the id of the client software
     * @param domain            the domain to log in to
     * @param user              the user name
     * @param resource          the resource
     * @param authToken         the password
     * @param deviceId          the device id
     * @param settings          the settings sent with the login
     * @param persistentIds     the persistent ids of the messages already received
     * @param adaptiveHeartbeat whether to ask for an adaptive heartbeat interval
     * @param useRmq2           whether to use the RMQ2 acknowledgement scheme
     * @param authService       the authentication scheme
     * @param networkType       the type of network
     */
    FcmMcsLoginRequest(String id, String domain, String user, String resource,
                       String authToken, String deviceId, List<Setting> settings,
                       List<String> persistentIds, boolean adaptiveHeartbeat,
                       boolean useRmq2, long authService, long networkType) {
        this.id = id;
        this.domain = domain;
        this.user = user;
        this.resource = resource;
        this.authToken = authToken;
        this.deviceId = deviceId;
        this.settings = settings;
        this.persistentIds = persistentIds;
        this.adaptiveHeartbeat = adaptiveHeartbeat;
        this.useRmq2 = useRmq2;
        this.authService = authService;
        this.networkType = networkType;
    }

    /**
     * A named setting sent with an {@link FcmMcsLoginRequest}.
     *
     * @implNote The field numbers are those of the {@code Setting} message of Chromium's {@code mcs.proto}.
     */
    @ProtobufMessage(name = "FcmMcsLoginRequest.Setting")
    public static final class Setting {
        /**
         * The name of the setting.
         */
        @ProtobufProperty(index = 1, type = ProtobufType.STRING)
        String name;

        /**
         * The value of the setting.
         */
        @ProtobufProperty(index = 2, type = ProtobufType.STRING)
        String value;

        /**
         * Creates a setting with the given name and value.
         *
         * @param name  the name of the setting
         * @param value the value of the setting
         */
        Setting(String name, String value) {
            this.name = name;
            this.value = value;
        }
    }
}

package com.github.auties00.beacon.fcm.mcs;

import it.auties.protobuf.annotation.ProtobufMessage;
import it.auties.protobuf.annotation.ProtobufProperty;
import it.auties.protobuf.model.ProtobufType;

/**
 * The response of the MCS server to an {@link FcmMcsLoginRequest}.
 *
 * <p>The login succeeded if and only if {@link #error()} is {@code null}.
 *
 * @implNote The field numbers are those of the {@code LoginResponse} message of Chromium's {@code mcs.proto}. The
 * message travels in an MCS frame of tag {@code 3}. Only the fields this implementation reads are modeled.
 */
@ProtobufMessage(name = "FcmMcsLoginResponse")
public final class FcmMcsLoginResponse {
    /**
     * The reason the server refused the login, or {@code null} if the login succeeded.
     */
    @ProtobufProperty(index = 3, type = ProtobufType.MESSAGE)
    ErrorInfo error;

    /**
     * The time of the server when it answered the login, in milliseconds since the epoch.
     */
    @ProtobufProperty(index = 8, type = ProtobufType.INT64)
    long serverTimestamp;

    /**
     * Creates a login response with the given field values.
     *
     * @param error           the reason the login was refused, or {@code null}
     * @param serverTimestamp the time of the server, in milliseconds since the epoch
     */
    FcmMcsLoginResponse(ErrorInfo error, long serverTimestamp) {
        this.error = error;
        this.serverTimestamp = serverTimestamp;
    }

    /**
     * {@return the reason the server refused the login, or {@code null} if the login succeeded}
     */
    public ErrorInfo error() {
        return error;
    }

    /**
     * {@return the time of the server when it answered the login, in milliseconds since the epoch}
     */
    public long serverTimestamp() {
        return serverTimestamp;
    }

    /**
     * The reason the MCS server refused a login.
     *
     * @implNote The field numbers are those of the {@code ErrorInfo} message of Chromium's {@code mcs.proto}.
     */
    @ProtobufMessage(name = "FcmMcsLoginResponse.ErrorInfo")
    public static final class ErrorInfo {
        /**
         * The code of the error.
         */
        @ProtobufProperty(index = 1, type = ProtobufType.INT64)
        long code;

        /**
         * The human-readable description of the error.
         */
        @ProtobufProperty(index = 2, type = ProtobufType.STRING)
        String message;

        /**
         * Creates an error with the given code and description.
         *
         * @param code    the code of the error
         * @param message the human-readable description of the error
         */
        ErrorInfo(long code, String message) {
            this.code = code;
            this.message = message;
        }

        /**
         * {@return the code of the error}
         */
        public long code() {
            return code;
        }

        /**
         * {@return the human-readable description of the error}
         */
        public String message() {
            return message;
        }
    }
}

package com.github.auties00.beacon.fcm.checkin;

import it.auties.protobuf.annotation.ProtobufMessage;
import it.auties.protobuf.annotation.ProtobufProperty;
import it.auties.protobuf.model.ProtobufType;

/**
 * The check-in request an Android device sends to {@code android.clients.google.com/checkin}, the first step of its
 * registration.
 *
 * <p>The request describes the device and carries at least one event; the server answers with an
 * {@link FcmCheckinResponse} holding the Android id and security token it assigned to the device. The request body
 * is sent gzip-compressed.
 *
 * @implNote The field numbers are those of the {@code AndroidCheckinRequest} message of Android's
 * {@code checkin.proto}. Only the fields this implementation sends are modeled.
 */
@ProtobufMessage(name = "FcmCheckinRequest")
public final class FcmCheckinRequest {
    /**
     * The Android id the device was assigned by an earlier check-in, or {@code 0} for a device checking in for the
     * first time.
     */
    @ProtobufProperty(index = 2, type = ProtobufType.INT64)
    long id;

    /**
     * The description of the device and of its activity since the last check-in.
     */
    @ProtobufProperty(index = 4, type = ProtobufType.MESSAGE)
    Checkin checkin;

    /**
     * The locale of the device, such as {@code "en_US"}.
     */
    @ProtobufProperty(index = 6, type = ProtobufType.STRING)
    String locale;

    /**
     * A random non-negative id the server uses to correlate the logs of this check-in.
     */
    @ProtobufProperty(index = 7, type = ProtobufType.INT64)
    long loggingId;

    /**
     * The time zone id of the device, such as {@code "UTC"}.
     */
    @ProtobufProperty(index = 12, type = ProtobufType.STRING)
    String timeZone;

    /**
     * The version of the check-in protocol the device speaks.
     *
     * @implNote Android devices send {@code 3}.
     */
    @ProtobufProperty(index = 14, type = ProtobufType.INT32)
    int version;

    /**
     * The index of this request when a check-in is split across several requests, {@code 0} for a single request.
     */
    @ProtobufProperty(index = 20, type = ProtobufType.INT64)
    long fragment;

    /**
     * The serial number of the Android user checking in, {@code 0} for the device owner.
     */
    @ProtobufProperty(index = 22, type = ProtobufType.INT64)
    long userSerialNumber;

    /**
     * Creates a request with the given field values.
     *
     * @param id               the Android id from an earlier check-in, or {@code 0}
     * @param checkin          the description of the device and its activity
     * @param locale           the locale of the device
     * @param loggingId        the random logging id
     * @param timeZone         the time zone id of the device
     * @param version          the version of the check-in protocol
     * @param fragment         the index of this request within the check-in
     * @param userSerialNumber the serial number of the Android user
     */
    FcmCheckinRequest(long id, Checkin checkin, String locale, long loggingId,
                      String timeZone, int version, long fragment, long userSerialNumber) {
        this.id = id;
        this.checkin = checkin;
        this.locale = locale;
        this.loggingId = loggingId;
        this.timeZone = timeZone;
        this.version = version;
        this.fragment = fragment;
        this.userSerialNumber = userSerialNumber;
    }

    /**
     * The description of a device and of its activity since its last check-in, carried by an
     * {@link FcmCheckinRequest}.
     *
     * @implNote The field numbers are those of the {@code AndroidCheckinProto} message of Android's
     * {@code checkin.proto}.
     */
    @ProtobufMessage(name = "FcmCheckinRequest.Checkin")
    public static final class Checkin {
        /**
         * The build of the device.
         */
        @ProtobufProperty(index = 1, type = ProtobufType.MESSAGE)
        Build build;

        /**
         * The time of the device's last successful check-in, in milliseconds since the epoch, or {@code 0} if it
         * never checked in.
         */
        @ProtobufProperty(index = 2, type = ProtobufType.INT64)
        long lastCheckinMs;

        /**
         * An event the device logged since its last check-in.
         *
         * <p>The server requires at least one event in every check-in.
         */
        @ProtobufProperty(index = 3, type = ProtobufType.MESSAGE)
        Event event;

        /**
         * The number of the Android user checking in, {@code 0} for the device owner.
         */
        @ProtobufProperty(index = 9, type = ProtobufType.INT64)
        long userNumber;

        /**
         * Creates a check-in description with the given field values.
         *
         * @param build         the build of the device
         * @param lastCheckinMs the time of the last check-in, in milliseconds since the epoch, or {@code 0}
         * @param event         the event the device logged
         * @param userNumber    the number of the Android user
         */
        Checkin(Build build, long lastCheckinMs, Event event, long userNumber) {
            this.build = build;
            this.lastCheckinMs = lastCheckinMs;
            this.event = event;
            this.userNumber = userNumber;
        }
    }

    /**
     * The build of a checking-in device, as its system properties report it.
     *
     * @implNote The field numbers are those of the {@code AndroidBuildProto} message of Android's
     * {@code checkin.proto}.
     */
    @ProtobufMessage(name = "FcmCheckinRequest.Build")
    public static final class Build {
        /**
         * The build fingerprint ({@code ro.build.fingerprint}), such as
         * {@code "google/razor/flo:5.0.1/LRX22C/1602158:user/release-keys"}.
         */
        @ProtobufProperty(index = 1, type = ProtobufType.STRING)
        String fingerprint;

        /**
         * The hardware name ({@code ro.hardware}), such as {@code "flo"}.
         */
        @ProtobufProperty(index = 2, type = ProtobufType.STRING)
        String hardware;

        /**
         * The brand ({@code ro.product.brand}), such as {@code "google"}.
         */
        @ProtobufProperty(index = 3, type = ProtobufType.STRING)
        String brand;

        /**
         * The Google client id of the device, such as {@code "android-google"}.
         */
        @ProtobufProperty(index = 6, type = ProtobufType.STRING)
        String clientId;

        /**
         * The time the build was made, in seconds since the epoch.
         */
        @ProtobufProperty(index = 7, type = ProtobufType.INT64)
        long timeMs;

        /**
         * The Android API level of the build.
         */
        @ProtobufProperty(index = 10, type = ProtobufType.INT32)
        int sdkVersion;

        /**
         * The model name ({@code ro.product.model}), such as {@code "Nexus 7"}.
         */
        @ProtobufProperty(index = 11, type = ProtobufType.STRING)
        String model;

        /**
         * The manufacturer ({@code ro.product.manufacturer}), such as {@code "asus"}.
         */
        @ProtobufProperty(index = 12, type = ProtobufType.STRING)
        String manufacturer;

        /**
         * The product name ({@code ro.product.name}), such as {@code "razor"}.
         */
        @ProtobufProperty(index = 13, type = ProtobufType.STRING)
        String product;

        /**
         * Whether the device has installed an over-the-air update.
         */
        @ProtobufProperty(index = 14, type = ProtobufType.BOOL)
        boolean otaInstalled;

        /**
         * Creates a build description with the given field values.
         *
         * @param fingerprint  the build fingerprint
         * @param hardware     the hardware name
         * @param brand        the brand
         * @param clientId     the Google client id
         * @param timeMs       the time the build was made, in seconds since the epoch
         * @param sdkVersion   the Android API level
         * @param model        the model name
         * @param manufacturer the manufacturer
         * @param product      the product name
         * @param otaInstalled whether an over-the-air update is installed
         */
        Build(String fingerprint, String hardware, String brand, String clientId,
              long timeMs, int sdkVersion, String model, String manufacturer,
              String product, boolean otaInstalled) {
            this.fingerprint = fingerprint;
            this.hardware = hardware;
            this.brand = brand;
            this.clientId = clientId;
            this.timeMs = timeMs;
            this.sdkVersion = sdkVersion;
            this.model = model;
            this.manufacturer = manufacturer;
            this.product = product;
            this.otaInstalled = otaInstalled;
        }
    }

    /**
     * An event a checking-in device logged since its last check-in.
     *
     * @implNote The field numbers are those of the {@code AndroidEventProto} message of Android's
     * {@code checkin.proto}.
     */
    @ProtobufMessage(name = "FcmCheckinRequest.Event")
    public static final class Event {
        /**
         * The tag naming the kind of event, such as {@code "event_log_start"}, which marks the start of the event
         * log.
         */
        @ProtobufProperty(index = 1, type = ProtobufType.STRING)
        String tag;

        /**
         * The time of the event, in milliseconds since the epoch.
         */
        @ProtobufProperty(index = 3, type = ProtobufType.INT64)
        long timeMs;

        /**
         * Creates an event with the given field values.
         *
         * @param tag    the tag naming the kind of event
         * @param timeMs the time of the event, in milliseconds since the epoch
         */
        Event(String tag, long timeMs) {
            this.tag = tag;
            this.timeMs = timeMs;
        }
    }
}

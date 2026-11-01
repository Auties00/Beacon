/**
 * Defines a Firebase Cloud Messaging push client that registers as an Android app and receives the data messages
 * sent to that app.
 *
 * <p>The module exports the package {@code com.github.auties00.beacon.fcm}, which holds the
 * {@link com.github.auties00.beacon.fcm.FcmClient} contract and its
 * {@link com.github.auties00.beacon.fcm.FcmClientBuilder}, the {@link com.github.auties00.beacon.fcm.FcmNotification}
 * a client receives, the {@link com.github.auties00.beacon.fcm.FcmConfig} describing the app to register as, and the
 * {@link com.github.auties00.beacon.fcm.FcmSession} an application persists to resume a registration.
 *
 * <p>The packages {@code com.github.auties00.beacon.fcm.client}, {@code com.github.auties00.beacon.fcm.checkin} and
 * {@code com.github.auties00.beacon.fcm.mcs} are not exported: they hold the client implementation and the wire
 * models of the Android check-in and MCS protocols.
 *
 * <p>The module reads {@code com.github.auties00.beacon} transitively, since {@code FcmClient} extends its
 * {@code PushClient} and the builder takes its HTTP and socket factories. It also reads the protobuf runtime
 * {@code it.auties.protobuf.base} transitively, for the generated {@code FcmSessionSpec} codec.
 */
module com.github.auties00.beacon.fcm {
    requires transitive com.github.auties00.beacon;

    // FcmSessionSpec, the codec applications persist sessions with, exposes protobuf stream types
    requires transitive it.auties.protobuf.base;

    // Firebase Installations JSON request and response
    requires com.alibaba.fastjson2;

    exports com.github.auties00.beacon.fcm;
}

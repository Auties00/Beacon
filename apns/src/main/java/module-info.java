/**
 * Defines the Apple Push Notification service (APNs) client of Beacon, which registers with Apple as a device and
 * receives the notifications addressed to the bundle identifiers it subscribes to.
 *
 * <p>The module exports the package {@code com.github.auties00.beacon.apns}, which holds the
 * {@link com.github.auties00.beacon.apns.ApnsClient} contract and its
 * {@link com.github.auties00.beacon.apns.ApnsClientBuilder}, the
 * {@link com.github.auties00.beacon.apns.ApnsNotification} a client receives, the
 * {@link com.github.auties00.beacon.apns.ApnsConfig} that names the subscribed topics, and the persistable
 * {@link com.github.auties00.beacon.apns.ApnsSession} that lets a later run resume the same device. The device
 * activation, the courier wire model and the client implementation live in packages that are not exported.
 *
 * <p>The module reads {@code com.github.auties00.beacon} transitively, since {@code ApnsClient} extends its
 * {@code PushClient} and the builder accepts its HTTP and socket factories, and {@code it.auties.protobuf.base}
 * transitively, since a session is persisted through its generated protobuf codec. It parses the JSON payloads of
 * notifications with fastjson2 and the property lists of the activation and courier bag responses with dd-plist.
 */
module com.github.auties00.beacon.apns {
    requires transitive com.github.auties00.beacon;
    requires transitive it.auties.protobuf.base;
    requires com.alibaba.fastjson2;
    requires com.dd.plist;

    exports com.github.auties00.beacon.apns;
}

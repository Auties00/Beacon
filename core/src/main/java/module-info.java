/**
 * Defines the vendor-neutral push-notification API of Beacon and the transport interfaces its push clients connect
 * through.
 *
 * <p>The module exports the following packages:
 * <ul>
 *   <li>{@code com.github.auties00.beacon}: the {@link com.github.auties00.beacon.PushClient} contract, the
 *       {@link com.github.auties00.beacon.PushNotification} a client receives and the
 *       {@link com.github.auties00.beacon.PushListener} that observes it.</li>
 *   <li>{@code com.github.auties00.beacon.http}: the HTTP transport a client sends its registration requests
 *       through, created by an {@link com.github.auties00.beacon.http.HttpClientFactory}, with a default built on
 *       the {@code java.net.http} client.</li>
 *   <li>{@code com.github.auties00.beacon.socket}: the socket transport a client receives notifications on,
 *       created by a {@link com.github.auties00.beacon.socket.SocketClientFactory}, with a default built on
 *       {@link java.net.Socket}.</li>
 * </ul>
 *
 * <p>The package {@code com.github.auties00.beacon.dispatch} is exported only to the vendor modules
 * {@code com.github.auties00.beacon.fcm} and {@code com.github.auties00.beacon.apns}: it is internal plumbing that
 * holds the notification history and the listener fan-out their clients share, and is not part of the public API.
 *
 * <p>Each push vendor (Firebase Cloud Messaging, Apple Push Notification service) is implemented by its own module,
 * which provides a {@code PushClient} for that vendor.
 */
module com.github.auties00.beacon {
    // The default HttpClientFactory
    requires java.net.http;

    exports com.github.auties00.beacon;
    exports com.github.auties00.beacon.http;
    exports com.github.auties00.beacon.socket;

    exports com.github.auties00.beacon.dispatch to
            com.github.auties00.beacon.fcm,
            com.github.auties00.beacon.apns;
}

/**
 * Provides the implementation of the Apple Push Notification service client behind the public
 * {@link com.github.auties00.beacon.apns.ApnsClient} interface.
 *
 * <p>{@link com.github.auties00.beacon.apns.client.CourierApnsClient} is the client and the only public type. It
 * obtains an Apple-signed device certificate through {@code ApnsActivation}, which posts a FairPlay-signed activation
 * request to Apple, and receives notifications through {@code ApnsCourierConnection}, a long-lived TLS 1.3 stream to
 * an APNs courier replica negotiated with ALPN {@code apns-security-v3}. The courier protocol is a sequence of
 * tagged frames of id-length-value fields: the connection logs in with the device certificate and a signed nonce,
 * subscribes to its topics by their SHA-1 hashes, requests push tokens, acknowledges every delivered notification,
 * and sends periodic keep-alives.
 *
 * <p>Each open courier connection runs two threads, a read pump that decodes inbound frames and publishes
 * notifications, and a keep-alive sender. Both are created by the {@link java.util.concurrent.ThreadFactory} the
 * client was built with, so notification listeners run on the read pump thread. All other work runs on the threads
 * that call the client.
 *
 * <p>This package is not exported by the {@code com.github.auties00.beacon.apns} module.
 */
package com.github.auties00.beacon.apns.client;

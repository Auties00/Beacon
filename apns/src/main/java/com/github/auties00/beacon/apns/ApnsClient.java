package com.github.auties00.beacon.apns;

import com.github.auties00.beacon.PushClient;
import com.github.auties00.beacon.apns.client.CourierApnsClient;

/**
 * A {@link PushClient} that receives Apple Push Notification service notifications as an Apple device.
 *
 * <p>{@link #authenticate()} obtains a device certificate from Apple, unless the client resumes an
 * {@link ApnsSession} that already holds one, and then opens the courier connection subscribed to the topics of the
 * client's {@link ApnsConfig}. Every HTTP request goes through the client's
 * {@link com.github.auties00.beacon.http.HttpClientFactory HttpClientFactory} and the courier connection through
 * its {@link com.github.auties00.beacon.socket.SocketClientFactory SocketClientFactory}.
 *
 * <p>The whole persistent state of a client is the {@code ApnsSession} returned by {@link #getSession()}; the client
 * never touches the file system. A first run activates a new device and saves its session:
 *
 * {@snippet :
 *   try (var apns = ApnsClient.builder().newSession(ApnsConfig.of("com.example.app")).build()) {
 *       apns.authenticate();
 *       String token = apns.getPushToken();                            // 64 hex characters
 *       byte[] saved = ApnsSessionSpec.encode(apns.getSession());      // persist this somewhere
 *       ApnsNotification notification = apns.awaitNotification(n -> n.firstValue("code").isPresent());
 *   }
 * }
 *
 * <p>A later run resumes the saved session and skips the activation:
 *
 * {@snippet :
 *   try (var apns = ApnsClient.builder().loadSession(ApnsSessionSpec.decode(saved)).build()) {
 *       apns.authenticate();
 *   }
 * }
 *
 * <p>Instances are created by {@link #builder()} and are safe for use by multiple concurrent threads.
 */
public sealed interface ApnsClient extends PushClient<ApnsNotification> permits CourierApnsClient {
    /**
     * {@return a new builder of clients}
     */
    static ApnsClientBuilder builder() {
        return new ApnsClientBuilder();
    }

    /**
     * {@inheritDoc}
     *
     * <p>The token is the one the courier issues for the first topic of the client's {@link ApnsConfig}, rendered as
     * lowercase hex. It is equivalent to {@link #getPushToken(String)} for that topic.
     */
    @Override
    String getPushToken();

    /**
     * Returns the push token the courier issues for a topic, rendered as lowercase hex.
     *
     * <p>Each call requests the token from the courier and blocks until the courier answers.
     *
     * @param topic one of the bundle identifiers of the client's {@link ApnsConfig}
     * @return the push token
     * @throws NullPointerException         if {@code topic} is {@code null}
     * @throws IllegalArgumentException     if {@code topic} is not one of the client's topics
     * @throws IllegalStateException        if the client is not authenticated
     * @throws java.io.UncheckedIOException if the token request fails or times out
     */
    String getPushToken(String topic);

    /**
     * Returns the session backing this client.
     *
     * <p>The session holds the device credentials obtained by {@link #authenticate()}. Passing it to
     * {@link ApnsClientBuilder#loadSession(ApnsSession)} on a later run resumes the same device; the generated
     * {@link ApnsSessionSpec} encodes it to bytes for storage.
     *
     * @return the session
     * @throws IllegalStateException if the client is not authenticated
     */
    ApnsSession getSession();
}

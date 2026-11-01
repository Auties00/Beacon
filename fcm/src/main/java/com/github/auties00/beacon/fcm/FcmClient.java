package com.github.auties00.beacon.fcm;

import com.github.auties00.beacon.PushClient;
import com.github.auties00.beacon.fcm.client.McsFcmClient;

/**
 * A {@link PushClient} that receives Firebase Cloud Messaging data messages as an Android app.
 *
 * <p>{@link #authenticate()} registers a device for the app described by the client's {@link FcmConfig}, in three
 * steps (Android check-in, Firebase Installations, GCM register3), then opens the long-lived MCS connection to
 * {@code mtalk.google.com} on which messages arrive. A client built from a saved {@link FcmSession} runs only the
 * steps whose results the session lacks. Every HTTP request goes through the client's
 * {@link com.github.auties00.beacon.http.HttpClientFactory} and every MCS connection through its
 * {@link com.github.auties00.beacon.socket.SocketClientFactory}.
 *
 * <p>All persistent state is held by the {@code FcmSession} returned by {@link #getSession()}; the client never
 * touches the file system. A first run registers and saves the session:
 *
 * {@snippet :
 *   try (var fcm = FcmClient.builder().newSession(config).build()) {
 *       fcm.authenticate();
 *       String token = fcm.getPushToken();                         // hand to the application server
 *       byte[] saved = FcmSessionSpec.encode(fcm.getSession());    // persist this somewhere
 *       FcmNotification message = fcm.awaitNotification(n -> n.firstValue("code").isPresent());
 *   }
 * }
 *
 * <p>A later run resumes the session, keeping the same token:
 *
 * {@snippet :
 *   var fcm = FcmClient.builder().loadSession(FcmSessionSpec.decode(saved)).build();
 *   fcm.addListener(message -> System.out.println(message.values()));
 *   fcm.authenticate();
 * }
 */
public sealed interface FcmClient extends PushClient<FcmNotification> permits McsFcmClient {
    /**
     * {@return a new builder of an {@code FcmClient}}
     */
    static FcmClientBuilder builder() {
        return new FcmClientBuilder();
    }

    /**
     * Returns the session backing this client.
     *
     * <p>The returned object is the live session, not a copy: while the client is connected its MCS reader thread
     * updates {@link FcmSession#persistentIds()} as messages arrive. It can be encoded at any time, and stays usable
     * after {@link #close()}, when it holds the final state. It can be encoded with {@code FcmSessionSpec} and passed to
     * {@link FcmClientBuilder#loadSession(FcmSession)} on a later run.
     *
     * @return the session backing this client
     * @throws IllegalStateException if the client is not authenticated
     */
    FcmSession getSession();
}

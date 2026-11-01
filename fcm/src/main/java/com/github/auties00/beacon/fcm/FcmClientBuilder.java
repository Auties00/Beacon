package com.github.auties00.beacon.fcm;

import com.github.auties00.beacon.fcm.client.McsFcmClient;
import com.github.auties00.beacon.http.HttpClientFactory;
import com.github.auties00.beacon.socket.SocketClientFactory;

import java.util.Objects;
import java.util.concurrent.ThreadFactory;

/**
 * A builder of {@link FcmClient} instances, in two stages.
 *
 * <p>The first stage chooses where the client's state comes from: {@link #newSession(FcmConfig)} registers a new
 * device for an app, and {@link #loadSession(FcmSession)} resumes a saved registration. Both return the
 * {@link Options} stage, which configures the transport and threads and builds the client. Unless set, the client
 * uses {@link HttpClientFactory#jdk()}, {@link SocketClientFactory#jdk()} and virtual threads named
 * {@code beacon-fcm-N}.
 *
 * {@snippet :
 *   var client = FcmClient.builder()
 *           .newSession(config)
 *           .socketClientFactory(SocketClientFactory.jdk(proxy))
 *           .build();
 * }
 *
 * <p>A builder is obtained from {@link FcmClient#builder()}. Builders are not thread-safe.
 */
public final class FcmClientBuilder {
    /**
     * Creates the first stage of a builder.
     */
    FcmClientBuilder() {
    }

    /**
     * Selects a client that registers a new device for the app described by {@code config}.
     *
     * @param config the configuration of the app to register as
     * @return the options stage
     * @throws NullPointerException if {@code config} is {@code null}
     */
    public Options newSession(FcmConfig config) {
        return new Options(Objects.requireNonNull(config, "config cannot be null"), null);
    }

    /**
     * Selects a client that resumes a saved registration.
     *
     * <p>{@link FcmClient#authenticate()} then runs only the registration steps whose results {@code session} lacks,
     * so a fully registered session connects without any registration request.
     *
     * @param session a session previously returned by {@link FcmClient#getSession()}
     * @return the options stage
     * @throws NullPointerException if {@code session} is {@code null}
     */
    public Options loadSession(FcmSession session) {
        return new Options(null, Objects.requireNonNull(session, "session cannot be null"));
    }

    /**
     * The second stage of an {@link FcmClientBuilder}, which configures the transport and threads of the client and
     * builds it.
     */
    public static final class Options {
        /**
         * The configuration of a new registration, or {@code null} if {@link #session} is set.
         */
        private final FcmConfig config;

        /**
         * The session to resume, or {@code null} if {@link #config} is set.
         */
        private final FcmSession session;

        /**
         * The factory of the client's HTTP client.
         */
        private HttpClientFactory httpClientFactory;

        /**
         * The factory of the client's MCS connections.
         */
        private SocketClientFactory socketClientFactory;

        /**
         * The factory of the client's threads.
         */
        private ThreadFactory threadFactory;

        /**
         * Creates the options stage with the default transport and threads.
         *
         * @param config  the configuration of a new registration, or {@code null} if {@code session} is set
         * @param session the session to resume, or {@code null} if {@code config} is set
         */
        private Options(FcmConfig config, FcmSession session) {
            this.config = config;
            this.session = session;
            this.httpClientFactory = HttpClientFactory.jdk();
            this.socketClientFactory = SocketClientFactory.jdk();
            this.threadFactory = Thread.ofVirtual().name("beacon-fcm-", 0).factory();
        }

        /**
         * Sets the factory that creates the HTTP client the registration requests are sent through.
         *
         * @param httpClientFactory the HTTP client factory
         * @return this stage
         * @throws NullPointerException if {@code httpClientFactory} is {@code null}
         */
        public Options httpClientFactory(HttpClientFactory httpClientFactory) {
            this.httpClientFactory = Objects.requireNonNull(httpClientFactory, "httpClientFactory cannot be null");
            return this;
        }

        /**
         * Sets the factory that creates the socket of every MCS connection.
         *
         * @param socketClientFactory the socket client factory
         * @return this stage
         * @throws NullPointerException if {@code socketClientFactory} is {@code null}
         */
        public Options socketClientFactory(SocketClientFactory socketClientFactory) {
            this.socketClientFactory = Objects.requireNonNull(socketClientFactory, "socketClientFactory cannot be null");
            return this;
        }

        /**
         * Sets the factory that creates the client's threads.
         *
         * <p>The client creates every thread it starts through this factory: the MCS reader, which lives until the
         * client is closed, and one heartbeat thread for each MCS connection it opens.
         *
         * @param threadFactory the thread factory
         * @return this stage
         * @throws NullPointerException if {@code threadFactory} is {@code null}
         */
        public Options threadFactory(ThreadFactory threadFactory) {
            this.threadFactory = Objects.requireNonNull(threadFactory, "threadFactory cannot be null");
            return this;
        }

        /**
         * Returns a new client built from the state and options of this builder.
         *
         * <p>The client is not authenticated; it opens no connection until {@link FcmClient#authenticate()} is
         * called.
         *
         * @return a new client
         */
        public FcmClient build() {
            return new McsFcmClient(config, session, httpClientFactory, socketClientFactory, threadFactory);
        }
    }
}

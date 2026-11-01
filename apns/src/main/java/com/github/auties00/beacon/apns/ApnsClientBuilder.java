package com.github.auties00.beacon.apns;

import com.github.auties00.beacon.apns.client.CourierApnsClient;
import com.github.auties00.beacon.http.HttpClientFactory;
import com.github.auties00.beacon.socket.SocketClientFactory;

import java.util.Objects;
import java.util.concurrent.ThreadFactory;

/**
 * A builder of {@link ApnsClient}s, in two stages.
 *
 * <p>The first stage chooses where the device comes from: {@link #newSession(ApnsConfig)} activates a new device
 * subscribed to the topics of a config, {@link #loadSession(ApnsSession)} resumes a saved one. Both return the
 * {@link Options} stage, which configures the transport and threads and builds the client.
 *
 * {@snippet :
 *   var client = ApnsClient.builder()
 *           .newSession(ApnsConfig.of("com.example.app", "com.example.app.voip"))
 *           .httpClientFactory(myHttpClientFactory)
 *           .build();
 * }
 *
 * <p>Instances are obtained from {@link ApnsClient#builder()}.
 */
public final class ApnsClientBuilder {
    /**
     * Creates the first stage of a builder.
     */
    ApnsClientBuilder() {
    }

    /**
     * Selects a new device subscribed to the topics of a config.
     *
     * <p>{@link ApnsClient#authenticate()} then activates the device with Apple before connecting.
     *
     * @param config the topics the device subscribes to
     * @return the options stage
     * @throws NullPointerException if {@code config} is {@code null}
     */
    public Options newSession(ApnsConfig config) {
        return new Options(Objects.requireNonNull(config, "config cannot be null"), null);
    }

    /**
     * Selects a saved device.
     *
     * <p>{@link ApnsClient#authenticate()} then reuses the device certificate of the session instead of activating a
     * new device. The client subscribes to the topics of the session's {@link ApnsSession#config() config}.
     *
     * @param session a session previously returned by {@link ApnsClient#getSession()}
     * @return the options stage
     * @throws NullPointerException if {@code session} is {@code null}
     */
    public Options loadSession(ApnsSession session) {
        return new Options(null, Objects.requireNonNull(session, "session cannot be null"));
    }

    /**
     * The second stage of an {@link ApnsClientBuilder}, which configures the transport and threads of the client.
     *
     * <p>Unless set otherwise, the client uses {@link HttpClientFactory#jdk()}, {@link SocketClientFactory#jdk()} and
     * virtual threads named {@code beacon-apns-N}. Every setter returns this stage, so calls can be chained; each
     * call replaces the previous value.
     */
    public static final class Options {
        /**
         * The configuration of a new device, or {@code null} when {@link #session} is set.
         */
        private final ApnsConfig config;

        /**
         * The session to resume, or {@code null} when {@link #config} is set.
         */
        private final ApnsSession session;

        /**
         * The factory of the client's HTTP client.
         */
        private HttpClientFactory httpClientFactory;

        /**
         * The factory of the courier socket.
         */
        private SocketClientFactory socketClientFactory;

        /**
         * The factory of the client's threads.
         */
        private ThreadFactory threadFactory;

        /**
         * Creates the options stage with the default transport and threads.
         *
         * <p>Exactly one of {@code config} and {@code session} is non-{@code null}.
         *
         * @param config  the configuration of a new device, or {@code null}
         * @param session the session to resume, or {@code null}
         */
        private Options(ApnsConfig config, ApnsSession session) {
            this.config = config;
            this.session = session;
            this.httpClientFactory = HttpClientFactory.jdk();
            this.socketClientFactory = SocketClientFactory.jdk();
            this.threadFactory = Thread.ofVirtual().name("beacon-apns-", 0).factory();
        }

        /**
         * Sets the factory the client creates its HTTP client with.
         *
         * <p>The HTTP client carries the device activation and the courier bag request.
         *
         * @param httpClientFactory the factory
         * @return this stage
         * @throws NullPointerException if {@code httpClientFactory} is {@code null}
         */
        public Options httpClientFactory(HttpClientFactory httpClientFactory) {
            this.httpClientFactory = Objects.requireNonNull(httpClientFactory, "httpClientFactory cannot be null");
            return this;
        }

        /**
         * Sets the factory the client opens the courier connection with.
         *
         * @param socketClientFactory the factory
         * @return this stage
         * @throws NullPointerException if {@code socketClientFactory} is {@code null}
         */
        public Options socketClientFactory(SocketClientFactory socketClientFactory) {
            this.socketClientFactory = Objects.requireNonNull(socketClientFactory, "socketClientFactory cannot be null");
            return this;
        }

        /**
         * Sets the factory the client creates its threads with.
         *
         * <p>The client starts two threads per courier connection, one that reads the courier socket and one that
         * sends its keep-alives.
         *
         * @param threadFactory the factory
         * @return this stage
         * @throws NullPointerException if {@code threadFactory} is {@code null}
         */
        public Options threadFactory(ThreadFactory threadFactory) {
            this.threadFactory = Objects.requireNonNull(threadFactory, "threadFactory cannot be null");
            return this;
        }

        /**
         * Builds an unauthenticated client.
         *
         * <p>No request is sent and no connection is opened until {@link ApnsClient#authenticate()} is called.
         *
         * @return a new client
         */
        public ApnsClient build() {
            return new CourierApnsClient(config, session, httpClientFactory, socketClientFactory, threadFactory);
        }
    }
}

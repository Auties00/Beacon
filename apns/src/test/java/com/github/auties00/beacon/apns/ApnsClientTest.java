package com.github.auties00.beacon.apns;

import com.github.auties00.beacon.http.HttpClient;
import com.github.auties00.beacon.http.HttpClientFactory;
import com.github.auties00.beacon.http.HttpRequest;
import com.github.auties00.beacon.http.HttpResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Covers the {@link ApnsClient} lifecycle offline, with transport doubles that fail every call, and, in the
 * {@code live}-tagged nested suite, real activation and courier sessions against Apple.
 */
@DisplayName("ApnsClient")
class ApnsClientTest {
    // Activation is not tied to an app, so any bundle identifier yields a token
    private static final ApnsConfig CONFIG = ApnsConfig.of("com.github.auties00.beacon.test",
            "com.github.auties00.beacon.test.voip");

    @Nested
    @DisplayName("offline")
    class Offline {
        @Test
        @DisplayName("close is idempotent before authenticate")
        void closeIdempotent() {
            var client = ApnsClient.builder().newSession(CONFIG).build();
            client.close();
            assertDoesNotThrow(client::close);
        }

        @Test
        @DisplayName("accessors reject an unauthenticated client")
        void accessorsRejectUnauthenticated() {
            try (var client = ApnsClient.builder().newSession(CONFIG).build()) {
                assertFalse(client.isAuthenticated());
                assertThrows(IllegalStateException.class, client::getSession);
                assertThrows(IllegalStateException.class, client::getPushToken);
                assertThrows(IllegalStateException.class, () -> client.getPushToken(CONFIG.topics().getFirst()));
                assertThrows(IllegalStateException.class, () -> client.awaitNotification(_ -> true));
            }
        }

        @Test
        @DisplayName("authenticate rejects a closed client")
        void rejectsClosed() {
            var client = ApnsClient.builder().newSession(CONFIG).build();
            client.close();
            assertThrows(IllegalStateException.class, client::authenticate);
        }

        @Test
        @DisplayName("the builder rejects a null config or session")
        void builderNulls() {
            assertThrows(NullPointerException.class, () -> ApnsClient.builder().newSession(null));
            assertThrows(NullPointerException.class, () -> ApnsClient.builder().loadSession(null));
        }

        @Test
        @DisplayName("ApnsConfig.of rejects an empty or blank topic list")
        void invalidTopics() {
            assertThrows(IllegalArgumentException.class, ApnsConfig::of);
            assertThrows(IllegalArgumentException.class, () -> ApnsConfig.of(" "));
        }

        @Test
        @DisplayName("a new device activates through the HTTP client factory")
        void activationUsesFactory() {
            var http = new FailingHttp();
            try (var client = ApnsClient.builder().newSession(CONFIG).httpClientFactory(http)
                    .socketClientFactory(new FailingSockets("no socket may open before the activation succeeds")).build()) {
                assertThrows(UncheckedIOException.class, client::authenticate);
            }
            assertEquals(1, http.sent.get());
            assertEquals(1, http.closed.get());
        }

        @Test
        @DisplayName("a resumed session fetches the courier bag through the HTTP client factory")
        void resumeUsesFactory() {
            var session = new ApnsSessionBuilder()
                    .config(CONFIG)
                    .privateKeyDer(new byte[]{1})
                    .publicKeyDer(new byte[]{2})
                    .deviceCertificate(new byte[]{3})
                    .build();
            var http = new FailingHttp();
            try (var client = ApnsClient.builder().loadSession(session).httpClientFactory(http).build()) {
                assertThrows(UncheckedIOException.class, client::authenticate);
            }
            assertEquals(1, http.sent.get());
        }

        @Test
        @DisplayName("a session round-trips through its protobuf encoding")
        void sessionSpecRoundTrip() {
            var session = new ApnsSessionBuilder()
                    .config(CONFIG)
                    .privateKeyDer(new byte[]{1, 2, 3})
                    .publicKeyDer(new byte[]{4, 5})
                    .deviceCertificate(new byte[]{6})
                    .build();
            var decoded = ApnsSessionSpec.decode(ApnsSessionSpec.encode(session));
            assertEquals(CONFIG.topics(), decoded.config().topics());
            assertArrayEquals(session.privateKeyDer(), decoded.privateKeyDer());
            assertArrayEquals(session.publicKeyDer(), decoded.publicKeyDer());
            assertArrayEquals(session.deviceCertificate(), decoded.deviceCertificate());
        }
    }

    @Nested
    @Tag("live")
    @Timeout(value = 10, unit = TimeUnit.MINUTES)
    @DisplayName("live")
    class Live {
        @Test
        @DisplayName("activates and produces a 64-char hex push token for every topic")
        void token() {
            try (var client = ApnsClient.builder().newSession(CONFIG).build()) {
                client.authenticate();
                assertTrue(client.isAuthenticated());
                // APNs device tokens are 32 raw bytes returned hex-encoded, hence 64 characters
                assertEquals(64, client.getPushToken().length());
                assertEquals(64, client.getPushToken(CONFIG.topics().getLast()).length());
                assertThrows(IllegalArgumentException.class, () -> client.getPushToken("com.example.other"));
            }
        }

        @Test
        @DisplayName("a second authenticate on an authenticated client is a no-op")
        void doubleAuthenticate() {
            try (var client = ApnsClient.builder().newSession(CONFIG).build()) {
                client.authenticate();
                var session = client.getSession();
                assertDoesNotThrow(client::authenticate);
                assertSame(session, client.getSession());
            }
        }

        @Test
        @DisplayName("a captured session resumes without a new activation")
        void sessionRoundTrip() {
            ApnsSession saved;
            try (var client = ApnsClient.builder().newSession(CONFIG).build()) {
                client.authenticate();
                saved = client.getSession();
                assertTrue(saved.deviceCertificate().length > 0);
            }

            try (var loaded = ApnsClient.builder().loadSession(ApnsSessionSpec.decode(ApnsSessionSpec.encode(saved))).build()) {
                loaded.authenticate();
                assertArrayEquals(saved.deviceCertificate(), loaded.getSession().deviceCertificate());
                // Apple rotates the device token across courier sessions: only the activation certificate is durable
                assertEquals(64, loaded.getPushToken().length());
            }
        }
    }

    private static final class FailingHttp implements HttpClientFactory {
        private final AtomicInteger sent = new AtomicInteger();
        private final AtomicInteger closed = new AtomicInteger();

        @Override
        public HttpClient newClient() {
            return new HttpClient() {
                @Override
                public HttpResponse send(HttpRequest request) throws IOException {
                    sent.incrementAndGet();
                    throw new IOException("offline");
                }

                @Override
                public void close() {
                    closed.incrementAndGet();
                }
            };
        }
    }

    private record FailingSockets(String message) implements com.github.auties00.beacon.socket.SocketClientFactory {
        @Override
        public com.github.auties00.beacon.socket.SocketClient newSocket() {
            return fail(message);
        }

        @Override
        public com.github.auties00.beacon.socket.SocketClient newSocket(com.github.auties00.beacon.socket.SocketTlsConfig tls) {
            return fail(message);
        }
    }
}

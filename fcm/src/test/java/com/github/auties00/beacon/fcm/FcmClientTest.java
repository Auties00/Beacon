package com.github.auties00.beacon.fcm;

import com.github.auties00.beacon.http.HttpClient;
import com.github.auties00.beacon.http.HttpClientFactory;
import com.github.auties00.beacon.http.HttpRequest;
import com.github.auties00.beacon.http.HttpResponse;
import com.github.auties00.beacon.socket.SocketClientFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Covers the {@link FcmClient} lifecycle offline, with transport doubles that fail every call, and, in the
 * {@code live}-tagged nested suite, real registration against Google for the Firebase app named by the
 * {@code BEACON_FCM_*} environment variables.
 */
@DisplayName("FcmClient")
class FcmClientTest {
    private static final FcmConfig CONFIG = FcmConfig.of("beacon-test", "1:1234567890:android:0123456789abcdef",
            "AIzaSyDummyDummyDummyDummyDummyDummyDum", "1234567890", "com.example.beacon",
            "01:23:45:67:89:ab:cd:ef:01:23:45:67:89:ab:cd:ef:01:23:45:67");

    @Nested
    @DisplayName("builder")
    class Builder {
        @Test
        @DisplayName("rejects null arguments")
        void nulls() {
            assertThrows(NullPointerException.class, () -> FcmClient.builder().newSession(null));
            assertThrows(NullPointerException.class, () -> FcmClient.builder().loadSession(null));
            var options = FcmClient.builder().newSession(CONFIG);
            assertThrows(NullPointerException.class, () -> options.httpClientFactory(null));
            assertThrows(NullPointerException.class, () -> options.socketClientFactory(null));
            assertThrows(NullPointerException.class, () -> options.threadFactory(null));
        }

        @Test
        @DisplayName("FcmConfig.of rejects blank values")
        void blankConfig() {
            assertThrows(IllegalArgumentException.class, () -> FcmConfig.of(" ", "a", "b", "c", "d", "e"));
        }
    }

    @Nested
    @DisplayName("lifecycle")
    class Lifecycle {
        @Test
        @DisplayName("close is idempotent before authenticate")
        void closeTwice() {
            var client = FcmClient.builder().newSession(CONFIG).build();
            client.close();
            assertDoesNotThrow(client::close);
        }

        @Test
        @DisplayName("accessors reject an unauthenticated client")
        void unauthenticatedAccessors() {
            try (var client = FcmClient.builder().newSession(CONFIG).build()) {
                assertFalse(client.isAuthenticated());
                assertThrows(IllegalStateException.class, client::getSession);
                assertThrows(IllegalStateException.class, client::getPushToken);
                assertThrows(IllegalStateException.class, () -> client.awaitNotification(_ -> true));
            }
        }

        @Test
        @DisplayName("authenticate on a closed client throws")
        void authenticateAfterClose() {
            var client = FcmClient.builder().newSession(CONFIG).build();
            client.close();
            assertThrows(IllegalStateException.class, client::authenticate);
        }

        @Test
        @DisplayName("closes the HTTP client it created")
        void closesHttpClient() {
            var http = new FailingHttp();
            FcmClient.builder().newSession(CONFIG).httpClientFactory(http).build().close();
            assertEquals(1, http.created.get());
            assertEquals(1, http.closed.get());
        }
    }

    @Nested
    @DisplayName("transport")
    class Transport {
        @Test
        @DisplayName("a new registration sends its requests through the HTTP client factory")
        void registrationUsesFactory() {
            var http = new FailingHttp();
            var sockets = new FailingSockets("no socket may open before the registration succeeds");
            try (var client = FcmClient.builder().newSession(CONFIG).httpClientFactory(http).socketClientFactory(sockets).build()) {
                assertThrows(UncheckedIOException.class, client::authenticate);
                assertFalse(client.isAuthenticated());
            }
            assertTrue(http.sent.get() > 0, "the factory's client saw no request");
        }

        @Test
        @DisplayName("a failed authenticate can be retried")
        void retry() {
            var http = new FailingHttp();
            try (var client = FcmClient.builder().newSession(CONFIG).httpClientFactory(http).build()) {
                assertThrows(UncheckedIOException.class, client::authenticate);
                assertThrows(UncheckedIOException.class, client::authenticate);
            }
            assertEquals(2, http.sent.get());
        }
    }

    @Test
    @DisplayName("a session round-trips through the generated protobuf codec")
    void sessionCodec() {
        var session = FcmSession.newSession(CONFIG);
        session.setAndroidId(1234567890123L);
        session.setSecurityToken(987654321L);
        session.setFid("fid");
        session.setFisAuthToken("auth");
        session.setFisRefreshToken("refresh");
        session.setFisExpiresAt(1_700_000_000L);
        session.setFcmToken("token");
        session.persistentIds().add("0:1");

        var decoded = FcmSessionSpec.decode(FcmSessionSpec.encode(session));
        assertEquals("com.example.beacon", decoded.config().packageName());
        assertEquals(CONFIG.appId(), decoded.config().appId());
        assertTrue(decoded.config().useFis());
        assertEquals(1234567890123L, decoded.androidId());
        assertEquals(987654321L, decoded.securityToken());
        assertEquals("fid", decoded.fid());
        assertEquals("auth", decoded.fisAuthToken());
        assertEquals("refresh", decoded.fisRefreshToken());
        assertEquals(1_700_000_000L, decoded.fisExpiresAt());
        assertEquals("token", decoded.fcmToken());
        assertEquals(List.of("0:1"), decoded.persistentIds());
    }

    @Nested
    @Tag("live")
    @Timeout(value = 15, unit = TimeUnit.MINUTES)
    @DisplayName("against Google FCM")
    class Live {
        private static FcmConfig liveConfig() {
            var projectId = System.getenv("BEACON_FCM_PROJECT_ID");
            assumeTrue(projectId != null, "BEACON_FCM_* is not set");
            return FcmConfig.of(projectId, System.getenv("BEACON_FCM_APP_ID"), System.getenv("BEACON_FCM_API_KEY"),
                    System.getenv("BEACON_FCM_SENDER_ID"), System.getenv("BEACON_FCM_PACKAGE_NAME"),
                    System.getenv("BEACON_FCM_CERT_SHA1"));
        }

        @Test
        @DisplayName("registers and produces a push token")
        void register() {
            var config = liveConfig();
            try (var client = FcmClient.builder().newSession(config).build()) {
                client.authenticate();
                assertTrue(client.isAuthenticated());
                assertFalse(client.getPushToken().isBlank());
                assertEquals(config.packageName(), client.getSession().config().packageName());
                assertDoesNotThrow(client::authenticate);
            }
        }

        @Test
        @DisplayName("a saved session resumes with the same push token")
        void resume() {
            byte[] saved;
            String firstToken;
            try (var client = FcmClient.builder().newSession(liveConfig()).build()) {
                client.authenticate();
                firstToken = client.getPushToken();
                saved = FcmSessionSpec.encode(client.getSession());
            }

            try (var loaded = FcmClient.builder().loadSession(FcmSessionSpec.decode(saved)).build()) {
                loaded.authenticate();
                // Exact equality: the token is server-issued and cached in the session, so a differing token
                // would mean the round-trip dropped the cached value.
                assertEquals(firstToken, loaded.getPushToken());
            }
        }
    }

    private static final class FailingHttp implements HttpClientFactory {
        private final AtomicInteger created = new AtomicInteger();
        private final AtomicInteger sent = new AtomicInteger();
        private final AtomicInteger closed = new AtomicInteger();

        @Override
        public HttpClient newClient() {
            created.incrementAndGet();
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

package com.github.auties00.beacon.dispatch;

import com.github.auties00.beacon.PushNotification;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.ByteBuffer;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("PushNotificationHub")
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class PushNotificationHubTest {
    private record Note(String key, String value) implements PushNotification {
        @Override
        public Instant receivedAt() {
            return Instant.EPOCH;
        }

        @Override
        public Map<String, String> values() {
            return Map.of(key, value);
        }

        @Override
        public ByteBuffer payload() {
            return ByteBuffer.allocate(0);
        }
    }

    @Test
    @DisplayName("firstValue rejects a null key even when the values map accepts one")
    void firstValueNullKey() {
        var values = new HashMap<String, String>();
        values.put("code", "42");
        var note = new PushNotification() {
            @Override
            public Instant receivedAt() {
                return Instant.EPOCH;
            }

            @Override
            public Map<String, String> values() {
                return values;
            }

            @Override
            public ByteBuffer payload() {
                return ByteBuffer.allocate(0);
            }
        };
        assertEquals("42", note.firstValue("code").orElseThrow());
        assertThrows(NullPointerException.class, () -> note.firstValue(null));
    }

    @Test
    @DisplayName("returns a notification that arrived before the wait started")
    void replay() throws InterruptedException {
        var hub = new PushNotificationHub<Note>();
        hub.publish(new Note("other", "1"));
        hub.publish(new Note("code", "42"));
        var found = hub.await(n -> n.firstValue("code").isPresent(), Duration.ZERO);
        assertEquals("42", found.orElseThrow().value());
    }

    @Test
    @DisplayName("wakes a waiter when a matching notification arrives")
    void wakes() throws Exception {
        var hub = new PushNotificationHub<Note>();
        var waiting = new CountDownLatch(1);
        var result = CompletableFuture.supplyAsync(() -> {
            waiting.countDown();
            try {
                return hub.await(n -> n.key().equals("code"), null).orElseThrow();
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        });
        waiting.await();
        hub.publish(new Note("other", "1"));
        hub.publish(new Note("code", "7"));
        assertEquals("7", result.get(10, TimeUnit.SECONDS).value());
    }

    @Test
    @DisplayName("gives up after the timeout")
    void timeout() throws InterruptedException {
        var hub = new PushNotificationHub<Note>();
        assertTrue(hub.await(_ -> true, Duration.ofMillis(50)).isEmpty());
    }

    @Test
    @DisplayName("releases waiters with an exception on close")
    void close() throws Exception {
        var hub = new PushNotificationHub<Note>();
        var result = CompletableFuture.runAsync(() -> {
            try {
                hub.await(_ -> true, null);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        });
        Thread.sleep(50);
        hub.close();
        var failure = assertThrows(Exception.class, () -> result.get(10, TimeUnit.SECONDS));
        assertInstanceOf(IllegalStateException.class, failure.getCause());
        hub.publish(new Note("late", "x"));
    }

    @Test
    @DisplayName("keeps only the most recent notifications")
    void bounded() throws InterruptedException {
        var hub = new PushNotificationHub<Note>();
        for (var i = 0; i <= PushNotificationHub.HISTORY_CAPACITY; i++) {
            hub.publish(new Note("n", Integer.toString(i)));
        }
        assertTrue(hub.await(n -> n.value().equals("0"), Duration.ZERO).isEmpty());
        assertTrue(hub.await(n -> n.value().equals("1"), Duration.ZERO).isPresent());
    }

    @Test
    @DisplayName("runs every listener in order and survives a throwing one")
    void listeners() {
        var hub = new PushNotificationHub<Note>();
        var seen = new ArrayList<String>();
        hub.addListener(_ -> {
            throw new IllegalStateException("boom");
        });
        hub.addListener(n -> seen.add(n.value()));
        hub.publish(new Note("a", "1"));
        hub.publish(new Note("a", "2"));
        assertEquals(java.util.List.of("1", "2"), seen);
    }
}

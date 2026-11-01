package com.github.auties00.beacon;

import com.github.auties00.beacon.http.HttpHeaders;
import com.github.auties00.beacon.http.HttpRequest;
import com.github.auties00.beacon.http.HttpResponse;
import com.github.auties00.beacon.socket.SocketClientFactory;
import com.github.auties00.beacon.socket.SocketEndpoint;
import com.github.auties00.beacon.socket.SocketTlsConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import javax.net.ssl.SSLContext;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("transport types")
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class TransportTest {
    @Nested
    @DisplayName("HTTP types")
    class Http {
        @Test
        @DisplayName("a request keeps repeated headers, ignores header case and reopens its body on every call")
        void request() throws IOException {
            var body = new byte[]{1, 2};
            var request = HttpRequest.newBuilder(URI.create("https://example.com/a"))
                    .header("B", "1")
                    .header("a", "2")
                    .header("b", "3")
                    .POST(body)
                    .timeout(Duration.ofSeconds(5))
                    .build();
            assertEquals("POST", request.method());
            assertEquals(List.of("1", "3"), request.headers().allValues("B"));
            assertEquals("2", request.headers().firstValue("A").orElseThrow());
            assertEquals(2, request.contentLength());
            try (var first = request.body(); var second = request.body()) {
                assertArrayEquals(body, first.readAllBytes());
                assertArrayEquals(body, second.readAllBytes());
            }
            assertEquals(Duration.ofSeconds(5), request.timeout().orElseThrow());
        }

        @Test
        @DisplayName("an array region body is written in one call straight from the array")
        void arrayRegion() throws IOException {
            var array = new byte[]{9, 1, 2, 3, 9};
            var request = HttpRequest.newBuilder(URI.create("https://example.com"))
                    .POST(array, 1, 3)
                    .build();
            assertEquals(3, request.contentLength());
            var writes = new int[1];
            var sink = new java.io.ByteArrayOutputStream() {
                @Override
                public void write(byte[] bytes, int offset, int length) {
                    writes[0]++;
                    assertSame(array, bytes);
                    super.write(bytes, offset, length);
                }
            };
            try (var body = request.body()) {
                assertEquals(1, body.read());
                assertEquals(2, body.transferTo(sink));
                assertEquals(-1, body.read());
            }
            assertEquals(1, writes[0]);
            assertArrayEquals(new byte[]{2, 3}, sink.toByteArray());
            try (var body = request.body()) {
                assertArrayEquals(new byte[]{1, 2, 3}, body.readAllBytes());
            }
            assertThrows(IndexOutOfBoundsException.class, () -> HttpRequest.newBuilder(URI.create("https://example.com"))
                    .POST(array, 3, 3));
        }

        @Test
        @DisplayName("a body stops at its declared length and fails when its source ends early")
        void bodyLength() throws IOException {
            var longer = HttpRequest.newBuilder(URI.create("https://example.com"))
                    .POST(() -> new ByteArrayInputStream(new byte[]{1, 2, 3, 4}), 2)
                    .build();
            try (var body = longer.body()) {
                assertEquals(2, body.contentLength());
                assertArrayEquals(new byte[]{1, 2}, body.readAllBytes());
            }
            var shorter = HttpRequest.newBuilder(URI.create("https://example.com"))
                    .POST(() -> new ByteArrayInputStream(new byte[]{1}), 3)
                    .build();
            try (var body = shorter.body()) {
                assertThrows(java.io.EOFException.class, body::readAllBytes);
            }
            var unknown = HttpRequest.newBuilder(URI.create("https://example.com"))
                    .POST(() -> new ByteArrayInputStream(new byte[]{1, 2, 3}), -1)
                    .build();
            try (var body = unknown.body()) {
                assertArrayEquals(new byte[]{1, 2, 3}, body.readAllBytes());
            }
        }

        @Test
        @DisplayName("a request rejects a non-http URI, an invalid header and CONNECT")
        void validation() {
            assertThrows(IllegalArgumentException.class, () -> HttpRequest.newBuilder(URI.create("ftp://example.com")));
            assertThrows(IllegalArgumentException.class, () -> HttpRequest.newBuilder(URI.create("/relative")));
            var builder = HttpRequest.newBuilder(URI.create("https://example.com"));
            assertThrows(IllegalArgumentException.class, () -> builder.header("X", "a\r\nInjected: 1"));
            assertThrows(IllegalArgumentException.class, () -> builder.header("Bad Name", "1"));
            assertThrows(IllegalArgumentException.class, () -> builder.timeout(Duration.ZERO));
            assertThrows(IllegalArgumentException.class, () -> builder.method("CONNECT", InputStream::nullInputStream, 0));
        }

        @Test
        @DisplayName("headers merge names that differ in case and apply the filter")
        void headers() {
            var headers = HttpHeaders.of(Map.of("Content-Type", List.of("text/plain"), "X-Drop", List.of("1")),
                    (name, _) -> !name.equalsIgnoreCase("x-drop"));
            assertEquals("text/plain", headers.firstValue("content-type").orElseThrow());
            assertTrue(headers.firstValue("X-Drop").isEmpty());
            assertEquals(HttpHeaders.of(Map.of("content-type", List.of("text/plain")), (_, _) -> true), headers);
        }

        @Test
        @DisplayName("a response streams its body and closes it after reading")
        void response() throws IOException {
            var closed = new boolean[1];
            var stream = new ByteArrayInputStream("hi".getBytes(StandardCharsets.UTF_8)) {
                @Override
                public void close() {
                    closed[0] = true;
                }
            };
            var response = new HttpResponse(201, HttpHeaders.empty(), stream);
            assertTrue(response.isSuccessful());
            assertEquals("hi", response.bodyAsString());
            assertTrue(closed[0]);
            assertThrows(IllegalArgumentException.class, () -> new HttpResponse(42, HttpHeaders.empty(), InputStream.nullInputStream()));
        }
    }

    @Nested
    @DisplayName("sockets")
    class Sockets {
        @Test
        @DisplayName("the default TLS configuration checks the server certificate against the endpoint host")
        void defaultTlsChecksHost() {
            assertEquals("HTTPS", SocketTlsConfig.defaults().parameters().getEndpointIdentificationAlgorithm());
        }

        @Test
        @DisplayName("the connect timeout also bounds a TLS handshake the server never answers")
        void handshakeTimeout() throws Exception {
            try (var server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
                Thread.ofVirtual().start(() -> {
                    try (var accepted = server.accept()) {
                        accepted.getInputStream().readAllBytes();
                    } catch (IOException _) {
                    }
                });
                try (var client = SocketClientFactory.jdk().newSocket(SocketTlsConfig.defaults())) {
                    var started = System.nanoTime();
                    assertThrows(IOException.class, () -> client.connect(
                            new SocketEndpoint(server.getInetAddress().getHostAddress(), server.getLocalPort()),
                            Duration.ofMillis(500)));
                    assertTrue(System.nanoTime() - started < TimeUnit.SECONDS.toNanos(10));
                }
            }
        }

        @Test
        @DisplayName("the JDK factory connects a plaintext socket that carries bytes both ways")
        void echo() throws Exception {
            try (var server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
                Thread.ofVirtual().start(() -> {
                    try (var accepted = server.accept()) {
                        accepted.getOutputStream().write(accepted.getInputStream().read() + 1);
                    } catch (IOException _) {
                    }
                });
                try (var client = SocketClientFactory.jdk().newSocket()) {
                    assertFalse(client.isConnected());
                    assertThrows(IOException.class, client::inputStream);
                    client.connect(new SocketEndpoint(server.getInetAddress().getHostAddress(), server.getLocalPort()),
                            Duration.ofSeconds(5));
                    assertTrue(client.isConnected());
                    client.outputStream().write(41);
                    client.outputStream().flush();
                    assertEquals(42, client.inputStream().read());
                    var endpoint = new SocketEndpoint("localhost", server.getLocalPort());
                    assertThrows(IllegalStateException.class, () -> client.connect(endpoint));
                }
            }
        }

        @Test
        @DisplayName("a TLS client fails and stays unconnected when the handshake fails")
        void tlsFailure() throws Exception {
            try (var server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
                Thread.ofVirtual().start(() -> {
                    try (var accepted = server.accept()) {
                        accepted.getOutputStream().write("not tls".getBytes(StandardCharsets.UTF_8));
                    } catch (IOException _) {
                    }
                });
                try (var client = SocketClientFactory.jdk().newSocket(SocketTlsConfig.of(SSLContext.getDefault()))) {
                    var endpoint = new SocketEndpoint(server.getInetAddress().getHostAddress(), server.getLocalPort());
                    assertThrows(IOException.class, () -> client.connect(endpoint, Duration.ofSeconds(5)));
                    assertFalse(client.isConnected());
                    assertThrows(IOException.class, client::inputStream);
                }
            }
        }

        @Test
        @DisplayName("closing a client makes connect fail")
        void closed() throws IOException {
            var client = SocketClientFactory.jdk().newSocket();
            client.close();
            assertDoesNotThrow(client::close);
            assertThrows(IllegalStateException.class, () -> client.connect(new SocketEndpoint("localhost", 1)));
        }

        @Test
        @DisplayName("the endpoint and TLS records validate their components")
        void records() throws Exception {
            assertThrows(IllegalArgumentException.class, () -> new SocketEndpoint("host", 0));
            assertThrows(IllegalArgumentException.class, () -> new SocketEndpoint(" ", 1));
            assertThrows(NullPointerException.class, () -> new SocketTlsConfig(SSLContext.getDefault(), null));
            assertNotNull(SocketTlsConfig.of(SSLContext.getDefault()).parameters());
        }
    }
}

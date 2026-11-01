package com.github.auties00.beacon.apns.client;

import com.alibaba.fastjson2.JSON;
import com.github.auties00.beacon.apns.ApnsNotification;
import com.github.auties00.beacon.apns.ApnsSession;
import com.github.auties00.beacon.dispatch.PushNotificationHub;
import com.github.auties00.beacon.http.HttpClient;
import com.github.auties00.beacon.http.HttpRequest;
import com.github.auties00.beacon.socket.SocketClient;
import com.github.auties00.beacon.socket.SocketClientFactory;
import com.github.auties00.beacon.socket.SocketEndpoint;
import com.github.auties00.beacon.socket.SocketTlsConfig;
import com.github.auties00.beacon.apns.courier.ApnsBag;
import com.github.auties00.beacon.apns.courier.ApnsCourierCrypto;
import com.github.auties00.beacon.apns.courier.ApnsPacket;
import com.github.auties00.beacon.apns.courier.ApnsPayloadTag;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.System.Logger.Level;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.io.ByteArrayInputStream;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * The courier connection of an activated device: a long-lived TLS stream to an APNs courier replica on which the
 * device receives its notifications.
 *
 * <p>{@link #start()} fetches the courier bag, connects to a random courier replica on port {@value #APNS_PORT} over
 * TLS 1.3 with ALPN {@code apns-security-v3}, logs in with a {@link ApnsPayloadTag#CONNECT} packet carrying the
 * device certificate and a signed nonce, announces the client state, and subscribes to the session's topics. From
 * then on the connection acknowledges and publishes every delivered notification, answers
 * {@link #requestToken(String)}, and sends a keep-alive packet every {@link #KEEP_ALIVE_INTERVAL_SECONDS} seconds.
 *
 * <p>Every packet travels as a frame made of a one-byte tag, a four-byte big-endian payload length and the payload.
 * The payload is a sequence of fields, each a one-byte field id, a two-byte big-endian value length and the value.
 * Field ids are scoped to the packet tag: the same id means different things in different packets.
 *
 * <p>The connection runs two threads, both created by the {@link ThreadFactory} given at construction. The read pump
 * starts once the TLS handshake completes; it decodes every inbound frame, acknowledges and publishes notifications,
 * and completes pending requests, so the listeners of the {@link PushNotificationHub} run on it. The keep-alive
 * thread starts at the end of {@code start}. Outbound frames are written under {@link #writeLock}, so frames written
 * by different threads never interleave.
 *
 * <p>{@code start} is called once per instance. A lost stream fails the pending requests and is reported to the
 * callback given at construction; the connection is not reconnected.
 */
final class ApnsCourierConnection {
    /**
     * The logger of this class.
     */
    private static final System.Logger LOGGER = System.getLogger(ApnsCourierConnection.class.getName());

    /**
     * The URL of the courier bag, the property list in which Apple advertises the courier host name and replica count.
     *
     * <p>The bag carries no secret and is fetched over plain HTTP.
     */
    private static final URI BAG_URI = URI.create("http://init-p01st.push.apple.com/bag");

    /**
     * The port the courier replicas listen on.
     */
    private static final int APNS_PORT = 443;

    /**
     * The interval between keep-alive packets, in seconds.
     */
    private static final long KEEP_ALIVE_INTERVAL_SECONDS = 5L;

    /**
     * The maximum time a request sent by {@link #exchange} waits for its response, in milliseconds.
     */
    private static final long REQUEST_TIMEOUT_MS = 30_000L;

    /**
     * The timeout of the bag request, also used as the connect timeout of the courier socket.
     */
    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(30);

    /**
     * The largest frame payload the connection accepts, in bytes.
     *
     * @implNote Notification payloads are limited to a few kilobytes, so 4 MiB is far above any legitimate frame and
     * only bounds the allocation a corrupted or hostile length prefix can cause.
     */
    private static final int MAX_FRAME_LENGTH = 4 * 1024 * 1024;

    /**
     * The DER encoding of Apple Root CA, the only trust anchor of the courier TLS handshake.
     *
     * @implNote The courier certificate chains to this root, which the JDK's default trust store does not hold. Its
     * SHA-256 fingerprint, as published at {@code https://www.apple.com/certificateauthority/}, is
     * {@code B0:B1:73:0E:CB:C7:FF:45:05:14:2C:49:F1:29:5E:6E:DA:6B:CA:ED:7E:2C:68:C5:BE:91:B5:A1:10:01:F0:24}.
     */
    private static final byte[] APPLE_ROOT_CA = Base64.getDecoder().decode(
            "MIIEuzCCA6OgAwIBAgIBAjANBgkqhkiG9w0BAQUFADBiMQswCQYDVQQGEwJVUzETMBEGA1UEChMKQXBwbGUgSW5jLjEmMCQGA1UE" +
            "CxMdQXBwbGUgQ2VydGlmaWNhdGlvbiBBdXRob3JpdHkxFjAUBgNVBAMTDUFwcGxlIFJvb3QgQ0EwHhcNMDYwNDI1MjE0MDM2WhcN" +
            "MzUwMjA5MjE0MDM2WjBiMQswCQYDVQQGEwJVUzETMBEGA1UEChMKQXBwbGUgSW5jLjEmMCQGA1UECxMdQXBwbGUgQ2VydGlmaWNh" +
            "dGlvbiBBdXRob3JpdHkxFjAUBgNVBAMTDUFwcGxlIFJvb3QgQ0EwggEiMA0GCSqGSIb3DQEBAQUAA4IBDwAwggEKAoIBAQDkkakJ" +
            "H5HbHkdQ6wXtXnmELes2oldMVeyLGYne+Uts9QerIjAC6Bg++FAJ039BqJj50cpmnCRrEdCju+QbKsMflZ56DKRHi1vUFjczy8QP" +
            "Tc4UadHJGXL1XQ7Vf1+b8iUDulWPTV0N8WQ1IxVLFVkds5T39pyez1C6wVhQZ48ItCD3y6wsIG9wtj8BMIy3Q88PnT3zK0koGsj+" +
            "zrW5DtleHNbLPbU6rfQPDgCSC7EhFi501TwN22IWq6NxkkdTVcGvL0Gz+PvjcM3mo0xFfh9Ma1CWQYnEdGILEINBhzOKgbEwWOxa" +
            "BDKMaLOPHd5lc/9nXmW8Sdh2nzMUZaF3lMktAgMBAAGjggF6MIIBdjAOBgNVHQ8BAf8EBAMCAQYwDwYDVR0TAQH/BAUwAwEB/zAd" +
            "BgNVHQ4EFgQUK9BpR5R2Cf70a40uQKb3R01/CF4wHwYDVR0jBBgwFoAUK9BpR5R2Cf70a40uQKb3R01/CF4wggERBgNVHSAEggEI" +
            "MIIBBDCCAQAGCSqGSIb3Y2QFATCB8jAqBggrBgEFBQcCARYeaHR0cHM6Ly93d3cuYXBwbGUuY29tL2FwcGxlY2EvMIHDBggrBgEF" +
            "BQcCAjCBthqBs1JlbGlhbmNlIG9uIHRoaXMgY2VydGlmaWNhdGUgYnkgYW55IHBhcnR5IGFzc3VtZXMgYWNjZXB0YW5jZSBvZiB0" +
            "aGUgdGhlbiBhcHBsaWNhYmxlIHN0YW5kYXJkIHRlcm1zIGFuZCBjb25kaXRpb25zIG9mIHVzZSwgY2VydGlmaWNhdGUgcG9saWN5" +
            "IGFuZCBjZXJ0aWZpY2F0aW9uIHByYWN0aWNlIHN0YXRlbWVudHMuMA0GCSqGSIb3DQEBBQUAA4IBAQBcNplMLXi37Yyb3PN3m/J2" +
            "0ncwT8EfhYOFG5k9RzfyqZtAjizUsZAS2L70c5vu0mQPy3lPNNiiPvl4/2vIB+x9OYOLUyDTOMSxv5pPCmv/K/xZpwUJfBdAVhEe" +
            "dNO3iyM7R6PVbyTi69G3cN8PReEnyvFteO3ntRcXqNx+IjXKJdXZD9Zr1KIkIxH3oayPc4FgxhtbCS+SsvhESPBgOJ4V9T0mZyCK" +
            "M2r3DYLP3uujL/lTaltkwGMzd/c6ByxW69oPIQ7aunMZT7XZNn/Bh1XZp5m5MkL72NVxnn6hUrcbvZNCJBIqxw8dtk2cXmPIS4AX" +
            "UKqK1drk/NAJBzewdXUh");

    /**
     * The {@link ApnsPayloadTag#READY} field id of the token the courier assigns to the connection, which later
     * packets echo back.
     */
    private static final int FIELD_AUTH_TOKEN_READY = 0x03;

    /**
     * The {@link ApnsPayloadTag#READY} field id of the one-byte login status, {@code 0} on success.
     */
    private static final int FIELD_STATUS = 0x01;

    /**
     * The {@link ApnsPayloadTag#NOTIFICATION} field id of the notification id, which is also the field id under which
     * the matching {@link ApnsPayloadTag#ACK} echoes it.
     */
    private static final int FIELD_NOTIFICATION_ID = 0x04;

    /**
     * The {@link ApnsPayloadTag#NOTIFICATION} field id of the application payload, usually a JSON object.
     */
    private static final int FIELD_PAYLOAD = 0x03;

    /**
     * The {@link ApnsPayloadTag#NOTIFICATION} field id of the SHA-1 hash of the notification's topic.
     */
    private static final int FIELD_NOTIFICATION_TOPIC = 0x02;


    /**
     * The {@link ApnsPayloadTag#TOKEN_RESPONSE} field id of the push token.
     */
    private static final int FIELD_TOKEN = 0x02;

    /**
     * The {@link ApnsPayloadTag#ACK} field id of the one-byte acknowledgement status; this connection always sends
     * {@code 0}.
     */
    private static final int FIELD_ACK_STATUS = 0x08;

    /**
     * The {@link ApnsPayloadTag#GET_TOKEN} field id of the connection token received under
     * {@link #FIELD_AUTH_TOKEN_READY}.
     */
    private static final int FIELD_GET_TOKEN_AUTH = 0x01;

    /**
     * The {@link ApnsPayloadTag#GET_TOKEN} field id of the SHA-1 hash of the topic whose token is requested.
     */
    private static final int FIELD_GET_TOKEN_TOPIC = 0x02;

    /**
     * The {@link ApnsPayloadTag#GET_TOKEN} field id of a two-byte value the courier expects; this connection always
     * sends two zero bytes.
     */
    private static final int FIELD_GET_TOKEN_PADDING = 0x03;

    /**
     * The {@link ApnsPayloadTag#TOKEN_RESPONSE} field id of the SHA-1 hash of the topic the token belongs to, by which
     * a response is matched to its request.
     */
    private static final int FIELD_TOKEN_RESPONSE_TOPIC = 0x03;

    /**
     * The activated session whose key pair and device certificate the connection logs in with, and to whose topics it
     * subscribes.
     */
    private final ApnsSession session;

    /**
     * The hub every delivered notification is published to, on the read pump thread.
     */
    private final PushNotificationHub<ApnsNotification> notifications;

    /**
     * The HTTP client the bag is fetched through; owned by the caller, which closes it.
     */
    private final HttpClient http;

    /**
     * The strong random source of the replica choice, the TLS handshake and the login nonce.
     */
    private final SecureRandom random;

    /**
     * The requests awaiting a response, by registration id.
     *
     * <p>Entries are added by the threads calling {@link #exchange}, removed by the read pump when it delivers a
     * response or by the requester when it gives up, and cleared by {@link #close()}.
     */
    private final Map<Long, Pending> pending;

    /**
     * The source of the registration ids of {@link #pending}.
     */
    private final AtomicLong nextPendingId;

    /**
     * The lock held while a frame is written to {@link #socketOut}, so that frames written by the read pump, the
     * keep-alive thread and requesting threads never interleave.
     */
    private final Object writeLock;

    /**
     * The courier socket, or {@code null} before {@link #start()} has created it.
     */
    private volatile SocketClient socket;

    /**
     * The output stream of {@link #socket}, or {@code null} before the socket is connected; written to only while
     * {@link #writeLock} is held.
     */
    private volatile OutputStream socketOut;

    /**
     * The read pump thread, or {@code null} before it is started.
     */
    private volatile Thread readPumpThread;

    /**
     * The keep-alive thread, or {@code null} before it is started.
     */
    private volatile Thread keepAliveThread;

    /**
     * The token the courier assigned to the connection in its {@link ApnsPayloadTag#READY} packet, or {@code null}
     * before that packet arrives.
     *
     * <p>Every {@link ApnsPayloadTag#FILTER}, {@link ApnsPayloadTag#GET_TOKEN} and {@link ApnsPayloadTag#ACK} packet
     * echoes it. The buffer is a slice of the received frame and is only ever read through duplicates.
     */
    private volatile ByteBuffer authToken;

    /**
     * Whether {@link #close()} has been called; the read pump and keep-alive loops exit once it is set.
     */
    private volatile boolean stopped;

    /**
     * The factory the read pump and keep-alive threads are created by.
     */
    private final ThreadFactory threads;

    /**
     * The factory the courier socket is opened through.
     */
    private final SocketClientFactory sockets;

    /**
     * The callback told, on the read pump thread, that the stream failed while the connection was open.
     */
    private final Consumer<ApnsCourierConnection> onConnectionLost;

    /**
     * Creates a thread through {@link #threads} and starts it.
     *
     * @param task the task the thread runs
     * @return the started thread
     */
    private Thread startThread(Runnable task) {
        var thread = threads.newThread(task);
        thread.start();
        return thread;
    }

    /**
     * Creates an unstarted connection for an activated session.
     *
     * <p>No I/O happens until {@link #start()}.
     *
     * @param session       the activated session to log in and subscribe with
     * @param notifications the hub delivered notifications are published to
     * @param http          the HTTP client the bag is fetched through; not closed by this connection
     * @param threads       the factory the read pump and keep-alive threads are created by
     * @param sockets       the factory the courier socket is opened through
     * @param onConnectionLost the callback told, on the read pump thread, that the stream failed while the connection
     *                         was open
     * @throws NullPointerException  if {@code http}, {@code threads}, {@code sockets} or {@code onConnectionLost} is
     *                               {@code null}
     * @throws IllegalStateException if the platform provides no strong {@link SecureRandom}, as listed by the
     *                               {@code securerandom.strongAlgorithms} security property
     */
    ApnsCourierConnection(ApnsSession session, PushNotificationHub<ApnsNotification> notifications, HttpClient http,
                          ThreadFactory threads, SocketClientFactory sockets,
                          Consumer<ApnsCourierConnection> onConnectionLost) {
        this.threads = Objects.requireNonNull(threads, "threads cannot be null");
        this.onConnectionLost = Objects.requireNonNull(onConnectionLost, "onConnectionLost cannot be null");
        this.sockets = Objects.requireNonNull(sockets, "sockets cannot be null");
        this.session = session;
        this.notifications = notifications;
        this.http = Objects.requireNonNull(http, "http cannot be null");
        try {
            this.random = SecureRandom.getInstanceStrong();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("No strong SecureRandom is configured", exception);
        }
        this.pending = new ConcurrentHashMap<>();
        this.nextPendingId = new AtomicLong();
        this.writeLock = new Object();
    }

    /**
     * Opens the connection, logs in, and subscribes to the session's topics, blocking until the courier has accepted
     * the login.
     *
     * <p>On return the read pump and keep-alive threads are running and {@link #requestToken(String)} may be called. On
     * failure the socket and the read pump may remain open, so the caller must {@link #close()} the connection.
     *
     * @throws IOException if the bag cannot be fetched, the TLS connection cannot be established, the session's key
     *                     pair or device certificate is invalid, the courier rejects the login, omits the connection
     *                     token or does not answer in time, or the connection is closed meanwhile
     */
    void start() throws IOException {
        if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "apns bag fetch starting");
        var bag = fetchBag();
        if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "apns courier handshake -> {0}, hosts={1}", bag.hostname(), bag.hostCount());

        var courierIndex = 1 + random.nextInt(Math.max(1, bag.hostCount()));
        var host = courierIndex + "-" + bag.hostname();
        try {
            var sslContext = SSLContext.getInstance("TLSv1.3");
            sslContext.init(null, new TrustManager[]{new CourierTrustManager(bag.hostname())}, random);
            var params = sslContext.getDefaultSSLParameters();
            params.setApplicationProtocols(new String[]{"apns-security-v3"});
            var sock = sockets.newSocket(new SocketTlsConfig(sslContext, params));
            this.socket = sock;
            if (stopped) {
                sock.close();
                throw new IOException("APNS client closed");
            }
            sock.connect(new SocketEndpoint(host, APNS_PORT), HTTP_TIMEOUT);
            this.socketOut = sock.outputStream();
        } catch (GeneralSecurityException e) {
            throw new IOException("APNS TLS setup failed", e);
        }

        startReadPump(socket.inputStream());

        var keyPair = ApnsCourierCrypto.restoreKeyPair(session.publicKeyDer(), session.privateKeyDer());
        var nonce = ApnsCourierCrypto.createNonce(random);
        var signature = ApnsCourierCrypto.signNonce(keyPair, nonce);
        byte[] certDer;
        try {
            certDer = ApnsCourierCrypto.reencodeDeviceCertificate(session.deviceCertificate());
        } catch (Exception e) {
            throw new IOException("device certificate is invalid", e);
        }
        // CONNECT fields 0x0C, 0x0D and 0x0E carry the device certificate, the nonce and the nonce signature
        var ready = exchange(
                ApnsPayloadTag.CONNECT,
                Map.of(
                        0x02, new byte[]{0x01},
                        0x05, new byte[]{0x00, 0x00, 0x00, 0x41},
                        0x0C, certDer,
                        0x0D, nonce,
                        0x0E, signature),
                p -> p.tag() == ApnsPayloadTag.READY);

        var statusField = ready.fields().get(FIELD_STATUS);
        var status = statusField == null || !statusField.hasRemaining()
                ? -1
                : Byte.toUnsignedInt(statusField.get(statusField.position()));
        if (status != 0) {
            if (LOGGER.isLoggable(Level.WARNING)) LOGGER.log(Level.WARNING, "apns courier rejected connect, status={0}", status);
            throw new IOException("APNS courier rejected CONNECT: status=" + (status == -1 ? "missing" : status));
        }
        var token = ready.fields().get(FIELD_AUTH_TOKEN_READY);
        if (token == null) {
            if (LOGGER.isLoggable(Level.WARNING)) LOGGER.log(Level.WARNING, "apns ready missing auth token");
            throw new IOException("APNS READY missing auth token");
        }
        this.authToken = token;
        if (LOGGER.isLoggable(Level.INFO)) LOGGER.log(Level.INFO, "apns courier authenticated");

        send(ApnsPayloadTag.STATE, Map.of(
                0x01, new byte[]{0x01},
                0x02, new byte[]{0x7F, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF}));
        sendFilter();
        startKeepAlive();
    }

    /**
     * Requests the push token of a topic, blocking until the courier answers or the request times out.
     *
     * <p>Concurrent requests are each matched to their own response by the topic hash the response echoes. The call
     * must not be made on the read pump thread, for example from a notification listener: only the read pump can
     * complete it, so it would always time out.
     *
     * @param topic one of the session's topics
     * @return the push token, as lowercase hex
     * @throws IOException if the request cannot be written, times out or is interrupted, the connection is lost or
     *                     closed before the courier answers, or the response carries no token
     */
    String requestToken(String topic) throws IOException {
        if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "apns push token requested for topic {0}", topic);
        var topicHash = ApnsCourierCrypto.sha1(topic);
        var packet = exchange(
                ApnsPayloadTag.GET_TOKEN,
                Map.of(
                        FIELD_GET_TOKEN_AUTH, authToken,
                        FIELD_GET_TOKEN_TOPIC, topicHash,
                        FIELD_GET_TOKEN_PADDING, new byte[]{0x00, 0x00}),
                p -> p.tag() == ApnsPayloadTag.TOKEN_RESPONSE
                        && ByteBuffer.wrap(topicHash).equals(p.fields().get(FIELD_TOKEN_RESPONSE_TOPIC)));
        var bytes = packet.fields().get(FIELD_TOKEN);
        if (bytes == null) {
            if (LOGGER.isLoggable(Level.WARNING)) LOGGER.log(Level.WARNING, "apns token response missing token field for topic {0}", topic);
            throw new IOException("TOKEN_RESPONSE missing token field");
        }
        if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "apns push token received, len={0}", bytes.remaining());
        var start = bytes.arrayOffset() + bytes.position();
        return HexFormat.of().formatHex(bytes.array(), start, start + bytes.remaining());
    }

    /**
     * Closes the socket and stops the read pump and keep-alive threads, without waiting for them to terminate.
     *
     * <p>Every pending request fails with an {@link IOException}. Closing an already closed connection has no effect.
     */
    void close() {
        if (stopped) {
            return;
        }
        if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "apns courier closing");
        stopped = true;
        var s = socket;
        if (s != null) {
            try {
                s.close();
            } catch (IOException _) {
            }
        }
        var pump = readPumpThread;
        if (pump != null) {
            pump.interrupt();
        }
        var hb = keepAliveThread;
        if (hb != null) {
            hb.interrupt();
        }
        var disconnect = new IOException("APNS client closed");
        for (var p : pending.values()) {
            p.fail(disconnect);
        }
        pending.clear();
    }

    /**
     * Fetches and decodes the courier bag.
     *
     * @return the courier bag
     * @throws IOException if the request fails, the server answers with a status other than 2xx, or the bag is
     *                     malformed
     */
    private ApnsBag fetchBag() throws IOException {
        var request = HttpRequest.newBuilder(BAG_URI)
                .timeout(HTTP_TIMEOUT)
                .build();
        try (var response = http.send(request)) {
            if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "apns bag fetch -> status {0}", response.statusCode());
            if (!response.isSuccessful()) {
                if (LOGGER.isLoggable(Level.WARNING)) LOGGER.log(Level.WARNING, "apns bag http failed, status={0}", response.statusCode());
                throw new IOException("APNS bag HTTP " + response.statusCode() + ": " + response.bodyAsString());
            }
            return ApnsBag.ofPlist(response.body());
        }
    }

    /**
     * Sends the {@link ApnsPayloadTag#FILTER} packet that subscribes the connection to the session's topics.
     *
     * <p>The packet carries the connection token and, under a repeated field id, the SHA-1 hash of every topic; the
     * courier delivers only the notifications of these topics.
     *
     * @throws IOException if the packet cannot be written
     */
    private void sendFilter() throws IOException {
        var topics = session.config().topics();
        var hashes = new byte[topics.size()][];
        for (var i = 0; i < topics.size(); i++) {
            hashes[i] = ApnsCourierCrypto.sha1(topics.get(i));
        }
        send(ApnsPayloadTag.FILTER, Map.of(
                0x01, authToken,
                0x02, hashes));
    }

    /**
     * Starts the read pump thread.
     *
     * @param in the input stream of the courier socket
     */
    private void startReadPump(InputStream in) {
        readPumpThread = startThread(() -> runReadPump(in));
    }

    /**
     * Reads and dispatches inbound frames until the connection is closed or the stream fails.
     *
     * <p>A failure while the connection is open, of the stream or of the handling of a packet, closes the socket,
     * fails every pending request with an {@link IOException} and tells {@link #onConnectionLost}; one caused by
     * {@link #close()} is ignored.
     *
     * @param in the input stream of the courier socket
     */
    private void runReadPump(InputStream in) {
        try {
            while (!stopped) {
                var packet = readPacket(in);
                dispatchPacket(packet);
            }
        } catch (IOException | RuntimeException e) {
            if (!stopped) {
                if (LOGGER.isLoggable(Level.WARNING)) LOGGER.log(Level.WARNING, "apns read pump terminated", e);
                closeSocketQuietly();
                var disconnect = new IOException("APNS connection lost", e);
                for (var p : pending.values()) {
                    p.fail(disconnect);
                }
                onConnectionLost.accept(this);
            }
        }
    }

    /**
     * Closes the courier socket, if any, ignoring a failure to do so.
     */
    private void closeSocketQuietly() {
        var s = socket;
        if (s != null) {
            try {
                s.close();
            } catch (IOException _) {
            }
        }
    }

    /**
     * Handles one inbound packet on the read pump thread.
     *
     * <p>A {@link ApnsPayloadTag#NOTIFICATION} is acknowledged and then published to {@link #notifications}, so the
     * listeners run before the next frame is read, and a notification is acknowledged even if a listener fails. Any
     * packet is then delivered to the first pending request whose filter accepts it, which is removed from
     * {@link #pending}; a packet no request accepts is dropped.
     *
     * @param packet the inbound packet
     */
    private void dispatchPacket(ApnsPacket packet) {
        if (LOGGER.isLoggable(Level.TRACE)) LOGGER.log(Level.TRACE, "apns packet received, tag={0}", packet.tag());
        if (packet.tag() == ApnsPayloadTag.NOTIFICATION) {
            sendAckSafe(packet.fields().get(FIELD_NOTIFICATION_ID));
            publishNotification(packet);
        }
        for (var entry : pending.entrySet()) {
            var p = entry.getValue();
            if (p.filter.test(packet)) {
                pending.remove(entry.getKey());
                p.deliver(packet);
                return;
            }
        }
    }

    /**
     * Publishes a {@link ApnsPayloadTag#NOTIFICATION} packet to {@link #notifications} as an {@link ApnsNotification}.
     *
     * <p>If the payload is a JSON object, each of its top-level members with a non-{@code null} value becomes a
     * notification value, rendered with {@link String#valueOf(Object)}; any other payload, or none, yields no values.
     * The raw payload is kept either way. The topic is the session topic whose hash the packet carries, or
     * {@code null} if none matches.
     *
     * @param packet the notification packet
     */
    private void publishNotification(ApnsPacket packet) {
        var payload = packet.fields().get(FIELD_PAYLOAD);
        var values = new LinkedHashMap<String, String>();
        if (payload != null) {
            try {
                var json = JSON.parseObject(payload.array(), payload.arrayOffset() + payload.position(), payload.remaining(),
                        StandardCharsets.UTF_8);
                if (json != null) {
                    for (var entry : json.entrySet()) {
                        if (entry.getValue() != null) {
                            values.put(entry.getKey(), String.valueOf(entry.getValue()));
                        }
                    }
                }
            } catch (RuntimeException e) {
                if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "apns notification payload is not a json object", e);
            }
        }
        notifications.publish(new ApnsNotification(Instant.now(), resolveTopic(packet.fields().get(FIELD_NOTIFICATION_TOPIC)),
                values, payload));
    }

    /**
     * Returns the session topic whose SHA-1 hash is {@code hash}.
     *
     * @param hash the topic hash a notification carried, or {@code null}
     * @return the topic, or {@code null} if {@code hash} is {@code null} or matches no session topic
     */
    private String resolveTopic(ByteBuffer hash) {
        if (hash == null) {
            return null;
        }
        for (var topic : session.config().topics()) {
            if (ByteBuffer.wrap(ApnsCourierCrypto.sha1(topic)).equals(hash)) {
                return topic;
            }
        }
        return null;
    }

    /**
     * Acknowledges a delivered notification with an {@link ApnsPayloadTag#ACK} packet.
     *
     * <p>Nothing is sent for a {@code null} id, from a notification that carried none, or before the
     * {@link ApnsPayloadTag#READY} packet has assigned the connection token. A write failure is logged and otherwise
     * ignored, so that the read pump keeps running.
     *
     * @param notificationId the notification id, from the {@link #FIELD_NOTIFICATION_ID} field, or {@code null}
     */
    private void sendAckSafe(ByteBuffer notificationId) {
        var token = authToken;
        if (notificationId == null || token == null) {
            return;
        }
        try {
            send(ApnsPayloadTag.ACK, Map.of(
                    0x01, token,
                    FIELD_NOTIFICATION_ID, notificationId,
                    FIELD_ACK_STATUS, new byte[]{0x00}));
        } catch (IOException e) {
            if (LOGGER.isLoggable(Level.WARNING)) LOGGER.log(Level.WARNING, "apns ack failed", e);
        }
    }

    /**
     * Sends a packet and waits for the first inbound packet {@code filter} accepts.
     *
     * <p>The request is registered in {@link #pending} before the packet is written, so a response that arrives
     * before the caller starts waiting is not lost. The wait lasts at most {@link #REQUEST_TIMEOUT_MS} milliseconds.
     * Only the read pump completes requests, so it must be running and must not be the calling thread.
     *
     * @param tag    the tag of the packet to send
     * @param fields the fields of the packet to send, by field id, as accepted by {@link #encodeFrame}
     * @param filter the predicate that recognizes the response
     * @return the response
     * @throws IOException if the packet cannot be written, the wait times out or is interrupted, or the connection is
     *                     lost or closed before the response arrives
     */
    private ApnsPacket exchange(ApnsPayloadTag tag, Map<Integer, ?> fields,
                                Predicate<ApnsPacket> filter) throws IOException {
        var pendingId = nextPendingId.getAndIncrement();
        var entry = new Pending(filter);
        this.pending.put(pendingId, entry);
        try {
            send(tag, fields);
            return entry.await(REQUEST_TIMEOUT_MS);
        } catch (IOException | RuntimeException e) {
            this.pending.remove(pendingId);
            throw e;
        }
    }

    /**
     * Starts the keep-alive thread, which sends an empty {@link ApnsPayloadTag#KEEP_ALIVE_SEND} packet every
     * {@link #KEEP_ALIVE_INTERVAL_SECONDS} seconds.
     *
     * <p>The thread exits when the connection is closed, when it is interrupted, or on the first write failure. A
     * write failure closes the socket, so that the read pump, which a half-open stream might otherwise block forever,
     * reports the loss.
     */
    private void startKeepAlive() {
        keepAliveThread = startThread(() -> {
            while (!stopped) {
                try {
                    Thread.sleep(Duration.ofSeconds(KEEP_ALIVE_INTERVAL_SECONDS));
                    send(ApnsPayloadTag.KEEP_ALIVE_SEND, Map.of());
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (IOException e) {
                    if (!stopped) {
                        if (LOGGER.isLoggable(Level.WARNING)) LOGGER.log(Level.WARNING, "apns keep-alive failed", e);
                        closeSocketQuietly();
                    }
                    return;
                }
            }
        });
    }

    /**
     * Encodes a packet and writes it to the courier socket, flushing the stream.
     *
     * @param tag    the tag of the packet
     * @param fields the fields of the packet, by field id, as accepted by {@link #encodeFrame}
     * @throws IOException              if the socket is not connected or the write fails
     * @throws IllegalArgumentException if a field value has an unsupported type or is too long
     */
    private void send(ApnsPayloadTag tag, Map<Integer, ?> fields) throws IOException {
        var out = socketOut;
        if (out == null) {
            throw new IOException("APNS socket not connected");
        }
        var frame = encodeFrame(tag, fields);
        synchronized (writeLock) {
            out.write(frame);
            out.flush();
        }
    }

    /**
     * Encodes a packet as a frame.
     *
     * <p>A field value is a {@code byte[]}; a {@link ByteBuffer}, whose remaining bytes are written without changing
     * its position; or a {@code byte[][]}, each of whose arrays is written as a field of its own under the same id, in
     * order. A {@code null} value is skipped. Fields are written in ascending order of their id, so that a packet
     * encodes the same way whatever the iteration order of {@code fields}.
     *
     * @implNote Every value is copied once, from its source straight into an array of exactly the frame's size.
     *
     * @param tag    the tag of the packet
     * @param fields the field values, by field id
     * @return the frame
     * @throws IllegalArgumentException if a value has an unsupported type or is longer than 65535 bytes
     */
    private static byte[] encodeFrame(ApnsPayloadTag tag, Map<Integer, ?> fields) {
        var ordered = new TreeMap<Integer, Object>(fields);
        var payloadLength = 0;
        for (var value : ordered.values()) {
            payloadLength += switch (value) {
                case null -> 0;
                case byte[] bytes -> 3 + checkFieldLength(bytes.length);
                case ByteBuffer buffer -> 3 + checkFieldLength(buffer.remaining());
                case byte[][] groups -> {
                    var groupLength = 0;
                    for (var group : groups) {
                        groupLength += 3 + checkFieldLength(group.length);
                    }
                    yield groupLength;
                }
                default -> throw new IllegalArgumentException("unsupported APNS field type: " + value.getClass());
            };
        }
        var frame = ByteBuffer.allocate(5 + payloadLength);
        frame.put((byte) tag.value());
        frame.putInt(payloadLength);
        for (var entry : ordered.entrySet()) {
            switch (entry.getValue()) {
                case null -> {
                }
                case byte[] bytes -> {
                    frame.put(entry.getKey().byteValue());
                    frame.putShort((short) bytes.length);
                    frame.put(bytes);
                }
                case ByteBuffer buffer -> {
                    frame.put(entry.getKey().byteValue());
                    frame.putShort((short) buffer.remaining());
                    frame.put(buffer.duplicate());
                }
                case byte[][] groups -> {
                    for (var group : groups) {
                        frame.put(entry.getKey().byteValue());
                        frame.putShort((short) group.length);
                        frame.put(group);
                    }
                }
                default -> throw new IllegalStateException("unreachable");
            }
        }
        return frame.array();
    }

    /**
     * Checks that a field value length fits the two-byte length prefix of a field.
     *
     * @param length the length of the value, in bytes
     * @return {@code length}
     * @throws IllegalArgumentException if {@code length} is greater than 65535
     */
    private static int checkFieldLength(int length) {
        if (length > 0xFFFF) {
            throw new IllegalArgumentException("APNS field longer than 65535 bytes: " + length);
        }
        return length;
    }

    /**
     * Reads one frame from a stream and decodes it, blocking until the whole frame has arrived.
     *
     * <p>The field values of the packet are slices of a buffer private to it, so they stay valid after later frames are
     * read. If a field id occurs more than once, the last occurrence wins; trailing payload bytes too few to hold a
     * field header are ignored. A frame whose tag is not an {@link ApnsPayloadTag} yields a packet with a {@code null}
     * tag.
     *
     * @param in the input stream of the courier socket
     * @return the packet
     * @throws IOException if the stream ends before the frame is complete, the frame length is negative or greater
     *                     than {@link #MAX_FRAME_LENGTH}, or a field extends past the end of the payload
     */
    private static ApnsPacket readPacket(InputStream in) throws IOException {
        var rawTag = readUnsignedByte(in);
        var length = readBigEndianInt(in);
        if (length < 0 || length > MAX_FRAME_LENGTH) {
            throw new IOException("APNS frame size out of range: " + length);
        }
        var payload = new byte[length];
        var read = 0;
        while (read < length) {
            var n = in.read(payload, read, length - read);
            if (n < 0) {
                throw new IOException("APNS stream truncated");
            }
            read += n;
        }
        var fields = new LinkedHashMap<Integer, ByteBuffer>();
        var bb = ByteBuffer.wrap(payload);
        while (bb.remaining() >= 3) {
            var fieldId = Byte.toUnsignedInt(bb.get());
            var fieldLen = Short.toUnsignedInt(bb.getShort());
            if (fieldLen > bb.remaining()) {
                throw new IOException("APNS field length exceeds frame");
            }
            fields.put(fieldId, bb.slice(bb.position(), fieldLen));
            bb.position(bb.position() + fieldLen);
        }
        var tag = ApnsPayloadTag.of(rawTag);
        if (tag == null && LOGGER.isLoggable(Level.DEBUG)) {
            LOGGER.log(Level.DEBUG, "apns unknown tag {0} ({1} b)", rawTag, length);
        }
        return new ApnsPacket(tag, fields);
    }

    /**
     * Reads one byte from a stream.
     *
     * @param in the stream to read from
     * @return the byte, between {@code 0} and {@code 255}
     * @throws IOException if the stream has ended or the read fails
     */
    private static int readUnsignedByte(InputStream in) throws IOException {
        var b = in.read();
        if (b < 0) {
            throw new IOException("APNS stream closed");
        }
        return b;
    }

    /**
     * Reads a four-byte big-endian {@code int} from a stream.
     *
     * @param in the stream to read from
     * @return the {@code int}
     * @throws IOException if the stream ends before four bytes are read, or the read fails
     */
    private static int readBigEndianInt(InputStream in) throws IOException {
        var b1 = readUnsignedByte(in);
        var b2 = readUnsignedByte(in);
        var b3 = readUnsignedByte(in);
        var b4 = readUnsignedByte(in);
        return (b1 << 24) | (b2 << 16) | (b3 << 8) | b4;
    }

    /**
     * The trust manager of the courier TLS handshake: it accepts a chain only if it leads to {@link #APPLE_ROOT_CA} and
     * its leaf certificate names the courier host of the bag.
     *
     * <p>The connection dials a numbered replica, such as {@code 1-courier.push.apple.com}, while the certificate names
     * the unnumbered host, so the host name is checked against the bag's host rather than the one dialed.
     */
    private static final class CourierTrustManager implements X509TrustManager {
        /**
         * The PKIX trust manager over a key store holding only {@link #APPLE_ROOT_CA}.
         */
        private final X509TrustManager pkix;

        /**
         * The courier host name the leaf certificate must name, as advertised by the bag.
         */
        private final String expectedHost;

        /**
         * Creates a trust manager for the courier host of a bag.
         *
         * @param expectedHost the courier host name the leaf certificate must name
         * @throws GeneralSecurityException if the PKIX trust manager cannot be created
         */
        CourierTrustManager(String expectedHost) throws GeneralSecurityException {
            this.expectedHost = Objects.requireNonNull(expectedHost, "expectedHost cannot be null");
            var root = CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(APPLE_ROOT_CA));
            var store = KeyStore.getInstance(KeyStore.getDefaultType());
            try {
                store.load(null, null);
            } catch (IOException exception) {
                throw new GeneralSecurityException("Cannot create an empty key store", exception);
            }
            store.setCertificateEntry("apple-root-ca", root);
            var factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            factory.init(store);
            this.pkix = Arrays.stream(factory.getTrustManagers())
                    .filter(X509TrustManager.class::isInstance)
                    .map(X509TrustManager.class::cast)
                    .findFirst()
                    .orElseThrow(() -> new GeneralSecurityException("No X509TrustManager available"));
        }

        /**
         * Rejects every client chain: the courier connection never authenticates a client through this manager.
         *
         * @param chain    the client chain
         * @param authType the key exchange algorithm
         * @throws CertificateException always
         */
        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            throw new CertificateException("The courier trust manager does not authenticate clients");
        }

        /**
         * Accepts {@code chain} if it is valid under {@link #APPLE_ROOT_CA} and its leaf certificate lists
         * {@link #expectedHost} among its DNS subject alternative names.
         *
         * @param chain    the server chain, leaf first
         * @param authType the key exchange algorithm
         * @throws CertificateException if the chain does not lead to Apple Root CA or the leaf does not name the host
         */
        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            pkix.checkServerTrusted(chain, authType);
            var names = chain[0].getSubjectAlternativeNames();
            if (names != null) {
                for (List<?> name : names) {
                    // 2 is the dNSName choice of GeneralName (RFC 5280 section 4.2.1.6)
                    if (name.size() == 2 && Integer.valueOf(2).equals(name.get(0))
                            && expectedHost.equalsIgnoreCase(String.valueOf(name.get(1)))) {
                        return;
                    }
                }
            }
            throw new CertificateException("The courier certificate does not name " + expectedHost);
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return pkix.getAcceptedIssuers();
        }
    }

    /**
     * A request awaiting its response.
     *
     * <p>A request is completed once, either by the read pump with the response or with an error when the connection is
     * lost or closed; later completions are dropped.
     *
     * @implNote The outcome travels through a single-slot {@link ArrayBlockingQueue}, so completing never blocks and an
     * outcome produced before the requester starts waiting is kept.
     */
    private static final class Pending {
        /**
         * The predicate that recognizes the response.
         */
        final Predicate<ApnsPacket> filter;

        /**
         * The outcome: an {@link ApnsPacket} on success or a {@link Throwable} on failure; empty until the request
         * completes.
         */
        final ArrayBlockingQueue<Object> slot = new ArrayBlockingQueue<>(1);

        /**
         * Creates a request awaiting a packet that {@code filter} accepts.
         *
         * @param filter the predicate that recognizes the response
         */
        Pending(Predicate<ApnsPacket> filter) {
            this.filter = filter;
        }

        /**
         * Completes the request with its response; has no effect if the request is already completed.
         *
         * @param packet the response
         */
        void deliver(ApnsPacket packet) {
            slot.offer(packet);
        }

        /**
         * Completes the request with an error; has no effect if the request is already completed.
         *
         * @param error the error, rethrown by {@link #await(long)} as is if it is an {@link IOException} and
         *              wrapped in one otherwise
         */
        void fail(Throwable error) {
            slot.offer(error);
        }

        /**
         * Waits for the request to complete.
         *
         * @param timeoutMs the maximum time to wait, in milliseconds
         * @return the response
         * @throws IOException if the request failed, the wait timed out, in which case the cause is a
         *                     {@link TimeoutException}, or the calling thread was interrupted, in which case its
         *                     interrupt status is set again
         */
        ApnsPacket await(long timeoutMs) throws IOException {
            try {
                var taken = slot.poll(timeoutMs, TimeUnit.MILLISECONDS);
                if (taken == null) {
                    throw new IOException(new TimeoutException("APNS request timed out"));
                }
                if (taken instanceof Throwable t) {
                    if (t instanceof IOException io) throw io;
                    throw new IOException(t);
                }
                return (ApnsPacket) taken;
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new IOException("APNS request interrupted", ie);
            }
        }
    }
}

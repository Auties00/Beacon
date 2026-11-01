package com.github.auties00.beacon.fcm.client;

import com.github.auties00.beacon.dispatch.PushNotificationHub;
import com.github.auties00.beacon.fcm.FcmNotification;
import com.github.auties00.beacon.fcm.FcmSession;
import com.github.auties00.beacon.fcm.mcs.*;
import com.github.auties00.beacon.socket.SocketClient;
import com.github.auties00.beacon.socket.SocketClientFactory;
import com.github.auties00.beacon.socket.SocketEndpoint;
import com.github.auties00.beacon.socket.SocketTlsConfig;
import it.auties.protobuf.stream.ProtobufOutputStream;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.System.Logger.Level;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ThreadFactory;
import java.util.function.BiConsumer;
import java.util.function.ToIntFunction;

/**
 * A connection to the MCS (Mobile Connection Server) gateway at {@code mtalk.google.com:5228}, the long-lived TLS
 * stream on which a registered FCM client receives its data messages.
 *
 * <p>The stream is a sequence of frames, each a one-byte tag, a varint payload length and a protobuf payload; the
 * client's first frame is preceded by the version byte {@link #MCS_VERSION}, and the server answers with its own
 * version byte before its first frame. A connection cycle logs in with the {@link FcmSession}'s check-in credentials,
 * then reads frames until the stream fails, answering server heartbeat pings, acknowledging received frames with a
 * stream-ack IQ every {@link #STREAM_ACK_EVERY} frames, and publishing every data message to the
 * {@link PushNotificationHub} as an {@link FcmNotification}. After a failure the connection waits
 * {@link #RECONNECT_BACKOFF_MS} milliseconds and starts a new cycle; it never gives up on its own.
 *
 * <p>A connection uses two threads, both created by the {@link ThreadFactory} given at construction:
 * <ul>
 *   <li>the <em>reader thread</em>, started by {@link #start()}, which runs every connection cycle and through which
 *       every notification is published, so listeners run on it;</li>
 *   <li>a <em>heartbeat thread</em>, started for each cycle after login, which sends a {@link FcmMcsHeartbeatPing}
 *       every {@link #HEARTBEAT_INTERVAL_SECONDS} seconds.</li>
 * </ul>
 *
 * <p>The persistent id of every received data message is appended to {@link FcmSession#persistentIds()}, which the
 * next login sends back to the server so it does not redeliver those messages.
 *
 * <p>A connection is started once and closed once; it cannot be restarted after {@link #close()}.
 */
final class FcmMcsConnection {
    /**
     * The logger of this class.
     */
    private static final System.Logger LOGGER = System.getLogger(FcmMcsConnection.class.getName());

    /**
     * The host name of the MCS gateway.
     */
    private static final String MCS_HOST = "mtalk.google.com";

    /**
     * The TCP port of the MCS gateway.
     */
    private static final int MCS_PORT = 5228;

    /**
     * The timeout of the TCP connect, including any proxy handshake.
     */
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(30);

    /**
     * The MCS protocol version byte the client sends before its first frame.
     */
    private static final byte MCS_VERSION = 41;

    /**
     * The {@code prefix} of {@link #encodeFrame} meaning that no byte precedes the frame.
     */
    private static final int NO_PREFIX = -1;

    /**
     * The frame tag of an {@link FcmMcsHeartbeatPing}, sent by either side.
     */
    private static final byte TAG_HEARTBEAT_PING = 0;

    /**
     * The frame tag of an {@link FcmMcsHeartbeatAck}, the answer to a heartbeat ping.
     */
    private static final byte TAG_HEARTBEAT_ACK = 1;

    /**
     * The frame tag of an {@link FcmMcsLoginRequest}.
     */
    private static final byte TAG_LOGIN_REQUEST = 2;

    /**
     * The frame tag of an {@link FcmMcsLoginResponse}.
     */
    private static final byte TAG_LOGIN_RESPONSE = 3;

    /**
     * The frame tag of a close request, sent by the server when it ends the stream.
     */
    private static final byte TAG_CLOSE = 4;

    /**
     * The frame tag of an {@link FcmMcsIqStanza}.
     *
     * <p>The client sends IQ stanzas only as stream acks; the ones it receives are ignored.
     */
    private static final byte TAG_IQ_STANZA = 7;

    /**
     * The frame tag of an {@link FcmMcsDataMessageStanza}, which carries one push message.
     */
    private static final byte TAG_DATA_MESSAGE_STANZA = 8;

    /**
     * The interval between two heartbeat pings sent by the client, in seconds.
     *
     * @implNote
     * Ten minutes is the cadence the native client keeps to stop middleboxes from timing out the idle TCP flow.
     */
    private static final long HEARTBEAT_INTERVAL_SECONDS = 10 * 60L;

    /**
     * The number of frames received since the last stream ack after which the client sends another one.
     */
    private static final int STREAM_ACK_EVERY = 10;

    /**
     * The maximum number of persistent ids kept in {@link FcmSession#persistentIds()}; older ids are discarded first,
     * so the session stays bounded.
     */
    private static final int PERSISTENT_ID_BUFFER = 50;

    /**
     * The largest frame payload the connection accepts, in bytes.
     *
     * @implNote A data message carries at most 4 KB of application data, so 4 MiB is far above any legitimate frame
     * and only bounds the allocation a corrupted or hostile length prefix can cause.
     */
    private static final int MAX_FRAME_LENGTH = 4 * 1024 * 1024;

    /**
     * The delay between a failed connection cycle and the next, in milliseconds.
     *
     * @implNote
     * Ten seconds is the delay the native Play Services client settles on after its first burst of fast retries.
     */
    private static final long RECONNECT_BACKOFF_MS = 10_000L;

    /**
     * The session whose credentials log in, and whose {@link FcmSession#persistentIds()} this connection updates
     * under {@link #sessionLock}.
     */
    private final FcmSession session;

    /**
     * The hub every received data message is published to.
     */
    private final PushNotificationHub<FcmNotification> notifications;

    /**
     * The lock held while a frame is written, so that frames written by the reader and heartbeat threads never
     * interleave on the stream.
     */
    private final Object writeLock;

    /**
     * The lock guarding {@link FcmSession#persistentIds()} of {@link #session}.
     */
    private final Object sessionLock;

    /**
     * The socket of the current connection cycle, or {@code null} before the first.
     */
    private volatile SocketClient socket;

    /**
     * The reader thread, or {@code null} before {@link #start()}.
     */
    private volatile Thread listenerThread;

    /**
     * The heartbeat thread of the most recent connection cycle that logged in, or {@code null} before the first.
     */
    private volatile Thread heartbeatThread;

    /**
     * Whether {@link #close()} has been called; once {@code true}, both threads exit at their next check.
     */
    private volatile boolean stopped;

    /**
     * The stream id of the last frame received in the current cycle, which the client acknowledges.
     *
     * <p>The login response has stream id {@code 1}, and every later frame increments it. Written only by the reader
     * thread; read by the heartbeat thread too.
     */
    private volatile long streamId;

    /**
     * The stream id the last stream ack of the current cycle acknowledged, or {@code -1} if none has been sent.
     *
     * <p>Accessed only by the reader thread.
     */
    private long lastStreamIdReported;

    /**
     * The factory the reader and heartbeat threads are created by.
     */
    private final ThreadFactory threads;

    /**
     * The factory the socket of every connection cycle is opened through.
     */
    private final SocketClientFactory sockets;

    /**
     * Creates a connection that is not started yet.
     *
     * @param session       the session that supplies the login credentials and receives the persistent ids
     * @param notifications the hub every received data message is published to
     * @param threads       the factory the reader and heartbeat threads are created by
     * @param sockets       the factory every socket is opened through
     * @throws NullPointerException if {@code threads} or {@code sockets} is {@code null}
     */
    FcmMcsConnection(FcmSession session, PushNotificationHub<FcmNotification> notifications, ThreadFactory threads,
                     SocketClientFactory sockets) {
        this.threads = Objects.requireNonNull(threads, "threads cannot be null");
        this.sockets = Objects.requireNonNull(sockets, "sockets cannot be null");
        this.session = session;
        this.notifications = notifications;
        this.writeLock = new Object();
        this.sessionLock = new Object();
        this.lastStreamIdReported = -1L;
    }

    /**
     * Starts the reader thread, which connects and keeps reconnecting until {@link #close()}.
     *
     * <p>The method returns without waiting for the connection or the login; their failures are only logged.
     * It must be called at most once.
     */
    void start() {
        if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "starting mcs listener thread");
        this.listenerThread = startThread(this::listenLoop);
    }

    /**
     * Creates a thread running {@code task} through {@link #threads} and starts it.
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
     * Closes this connection.
     *
     * <p>Closes the current socket and interrupts both threads, which then exit; the method does not wait for them.
     * Calling it again has no further effect.
     */
    void close() {
        if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "closing mcs connection");
        stopped = true;
        var s = socket;
        if (s != null) {
            try {
                s.close();
            } catch (IOException _) {
            }
        }
        var hb = heartbeatThread;
        if (hb != null) {
            hb.interrupt();
        }
        var lt = listenerThread;
        if (lt != null) {
            lt.interrupt();
        }
    }

    /**
     * Runs connection cycles on the reader thread until the connection is closed or the thread is interrupted,
     * waiting {@link #RECONNECT_BACKOFF_MS} milliseconds after every failed cycle.
     */
    private void listenLoop() {
        while (!stopped) {
            try {
                connectAndListen();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception ex) {
                if (stopped) {
                    return;
                }
                if (LOGGER.isLoggable(Level.WARNING)) {
                    LOGGER.log(Level.WARNING, String.format("mcs connection lost; reconnecting in %d ms", RECONNECT_BACKOFF_MS), ex);
                }
                try {
                    Thread.sleep(RECONNECT_BACKOFF_MS);
                } catch (InterruptedException sleepInterrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    /**
     * Runs one connection cycle: connects, logs in, starts the heartbeat thread and reads frames until the
     * connection is closed or the stream fails.
     *
     * <p>The method returns normally only when the connection has been closed; every other end of the cycle is an
     * exception. However the cycle ends, its socket is closed and its heartbeat thread stopped. Once the server
     * accepts the login, the persistent ids the login carried are removed from {@link FcmSession#persistentIds()}:
     * the login acknowledged them.
     *
     * @throws IOException if the connect fails, the server refuses the login, sends a close request or the stream
     *                     fails
     * @throws Exception   if any other failure occurs, which {@link #listenLoop()} treats as a lost connection
     */
    private void connectAndListen() throws Exception {
        streamId = 0;
        lastStreamIdReported = -1;
        if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "connecting to mcs host={0} port={1}", MCS_HOST, MCS_PORT);
        var sock = sockets.newSocket(SocketTlsConfig.defaults());
        socket = sock;
        // Re-checked after publishing the socket: a close() that ran before the assignment could not close it.
        if (stopped) {
            sock.close();
            return;
        }
        try {
            sock.connect(new SocketEndpoint(MCS_HOST, MCS_PORT), CONNECT_TIMEOUT);
            listen(sock);
        } finally {
            var heartbeat = heartbeatThread;
            if (heartbeat != null) {
                heartbeat.interrupt();
            }
            try {
                sock.close();
            } catch (IOException _) {
            }
        }
    }

    /**
     * Logs in on a connected socket, starts the heartbeat thread and reads frames until the connection is closed or
     * the stream fails.
     *
     * <p>The heartbeat thread is published in {@link #heartbeatThread} as soon as it starts, so that {@link #close()}
     * and the caller, once this method ends, can stop it.
     *
     * @param sock the connected socket of the cycle
     * @throws IOException if the server refuses the login, sends a close request or the stream fails
     */
    private void listen(SocketClient sock) throws IOException {
        var in = sock.inputStream();
        var out = sock.outputStream();
        List<String> sentPersistentIds;
        synchronized (sessionLock) {
            sentPersistentIds = List.copyOf(session.persistentIds());
        }
        var loginFrame = encodeFrame(MCS_VERSION, TAG_LOGIN_REQUEST, buildLoginRequest(sentPersistentIds),
                FcmMcsLoginRequestSpec::sizeOf, FcmMcsLoginRequestSpec::encode);
        synchronized (writeLock) {
            out.write(loginFrame);
            out.flush();
        }

        var serverVersion = in.read();
        if (serverVersion < 0) {
            throw new IOException("MCS server closed before sending version");
        }
        if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "mcs server version={0}", serverVersion);

        var loginPacket = readFrame(in);
        if (loginPacket.tag != TAG_LOGIN_RESPONSE) {
            throw new IOException("expected LoginResponse, got tag=" + loginPacket.tag);
        }
        var login = FcmMcsLoginResponseSpec.decode(loginPacket.payload);
        if (login.error() != null) {
            if (LOGGER.isLoggable(Level.WARNING)) LOGGER.log(Level.WARNING, "mcs login refused (code={0})", login.error().code());
            throw new IOException("MCS login refused: code="
                    + login.error().code() + " message=" + login.error().message());
        }
        if (LOGGER.isLoggable(Level.INFO)) LOGGER.log(Level.INFO, "mcs logged in (server_ts={0})", login.serverTimestamp());
        if (!sentPersistentIds.isEmpty()) {
            synchronized (sessionLock) {
                session.persistentIds().removeAll(sentPersistentIds);
            }
        }

        streamId = 1;
        startHeartbeatLoop(out);
        while (!stopped) {
            var pkt = readFrame(in);
            streamId++;
            handleFrame(pkt, out);
            ackIfNeeded(out);
        }
    }

    /**
     * Handles one frame received after login.
     *
     * <p>A data message is published, a heartbeat ping is answered with a heartbeat ack, heartbeat acks and IQ
     * stanzas are ignored, and frames with an unknown tag are logged and ignored.
     *
     * @param frame the frame
     * @param out   the output stream of the current socket
     * @throws IOException if the frame is a close request, or writing the heartbeat ack fails
     */
    private void handleFrame(Frame frame, OutputStream out) throws IOException {
        switch (frame.tag) {
            case TAG_DATA_MESSAGE_STANZA -> dispatchDataMessage(frame.payload);
            case TAG_HEARTBEAT_PING -> {
                var ack = new FcmMcsHeartbeatAckBuilder()
                        .lastStreamIdReceived(streamId)
                        .status(0L)
                        .build();
                writeFrame(out, TAG_HEARTBEAT_ACK, ack, FcmMcsHeartbeatAckSpec::sizeOf, FcmMcsHeartbeatAckSpec::encode);
            }
            case TAG_HEARTBEAT_ACK, TAG_IQ_STANZA -> {
                if (LOGGER.isLoggable(Level.TRACE)) LOGGER.log(Level.TRACE, "mcs ack/iq tag={0}", frame.tag);
            }
            case TAG_CLOSE -> throw new IOException("MCS server requested close");
            default -> {
                if (LOGGER.isLoggable(Level.WARNING)) {
                    LOGGER.log(Level.WARNING, "mcs unknown tag {0} ({1} b)", frame.tag, frame.payload.length);
                }
            }
        }
    }

    /**
     * Decodes a data message stanza, records its persistent id and publishes it to {@link #notifications}.
     *
     * <p>A non-empty persistent id is appended to {@link FcmSession#persistentIds()}, which is then trimmed to the
     * newest {@link #PERSISTENT_ID_BUFFER} ids. App data entries with a {@code null} key or value are dropped, and a
     * repeated key keeps its first value. The notification is published on the calling thread, so this method
     * returns only after every listener has run.
     *
     * @param payload the encoded {@link FcmMcsDataMessageStanza}
     */
    private void dispatchDataMessage(byte[] payload) {
        var stanza = FcmMcsDataMessageStanzaSpec.decode(payload);
        if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "mcs data message received ({0} bytes)", payload.length);
        var pid = stanza.persistentId();
        if (pid != null && !pid.isEmpty()) {
            synchronized (sessionLock) {
                var ids = session.persistentIds();
                ids.add(pid);
                if (ids.size() > PERSISTENT_ID_BUFFER) {
                    ids.subList(0, ids.size() - PERSISTENT_ID_BUFFER).clear();
                }
            }
        }
        var values = new LinkedHashMap<String, String>();
        if (stanza.appData() != null) {
            for (var entry : stanza.appData()) {
                if (entry.key() != null && entry.value() != null) {
                    values.putIfAbsent(entry.key(), entry.value());
                }
            }
        }
        notifications.publish(new FcmNotification(Instant.now(), stanza.from(), stanza.category(), pid, values,
                stanza.rawData()));
    }

    /**
     * Sends a stream ack acknowledging {@link #streamId} if at least {@link #STREAM_ACK_EVERY} frames have been
     * received since the last one.
     *
     * <p>A stream ack is an {@link FcmMcsIqStanza} of type {@code SET} (1) carrying the stream-ack extension (id
     * {@code 13}) and the last received stream id. Called only on the reader thread.
     *
     * @param out the output stream of the current socket
     * @throws IOException if the write fails
     */
    private void ackIfNeeded(OutputStream out) throws IOException {
        if (streamId == lastStreamIdReported) return;
        var delta = streamId - Math.max(lastStreamIdReported, 0);
        if (delta >= STREAM_ACK_EVERY) {
            var extension = new FcmMcsIqStanzaExtensionBuilder()
                    .id(13L)
                    .data(new byte[0])
                    .build();
            var iq = new FcmMcsIqStanzaBuilder()
                    .type(1L)
                    .id("")
                    .extension(extension)
                    .lastStreamIdReceived(streamId)
                    .status(0L)
                    .build();
            writeFrame(out, TAG_IQ_STANZA, iq, FcmMcsIqStanzaSpec::sizeOf, FcmMcsIqStanzaSpec::encode);
            if (LOGGER.isLoggable(Level.TRACE)) LOGGER.log(Level.TRACE, "mcs stream-ack sent (stream_id={0})", streamId);
            lastStreamIdReported = streamId;
        }
    }

    /**
     * Builds the login request of a connection cycle from the session's credentials.
     *
     * <p>The request logs in as the session's {@code androidId} with its {@code securityToken} (auth service
     * {@code 2}, Android id authentication), negotiates the RMQ2 ack scheme without adaptive heartbeats, and carries
     * the given persistent ids, which acknowledges those messages so the server does not deliver them again.
     *
     * @param persistentIds the persistent ids to acknowledge
     * @return the login request
     */
    private FcmMcsLoginRequest buildLoginRequest(List<String> persistentIds) {
        var androidId = session.androidId();
        var newVcSetting = new FcmMcsLoginRequestSettingBuilder()
                .name("new_vc")
                .value("1")
                .build();
        return new FcmMcsLoginRequestBuilder()
                .id("android-30")
                .domain("mcs.android.com")
                .user(Long.toString(androidId))
                .resource(Long.toString(androidId))
                .authToken(Long.toString(session.securityToken()))
                .deviceId("android-" + Long.toHexString(androidId))
                .settings(List.of(newVcSetting))
                .persistentIds(persistentIds)
                .adaptiveHeartbeat(false)
                .useRmq2(true)
                .authService(2L)
                .networkType(1L)
                .build();
    }

    /**
     * Starts the heartbeat thread of the current connection cycle and stores it in {@link #heartbeatThread}.
     *
     * <p>The thread sends a heartbeat ping every {@link #HEARTBEAT_INTERVAL_SECONDS} seconds, the first one a full
     * interval after the call. It exits without reporting anything when the connection is closed, when it is
     * interrupted, or when a write fails; a failed write means the socket is broken, which the reader thread detects
     * on its own.
     *
     * @param out the output stream of the current socket
     */
    private void startHeartbeatLoop(OutputStream out) {
        heartbeatThread = startThread(() -> {
            while (!stopped) {
                try {
                    Thread.sleep(Duration.ofSeconds(HEARTBEAT_INTERVAL_SECONDS));
                    var ping = new FcmMcsHeartbeatPingBuilder()
                            .lastStreamIdReceived(streamId)
                            .build();
                    writeFrame(out, TAG_HEARTBEAT_PING, ping, FcmMcsHeartbeatPingSpec::sizeOf, FcmMcsHeartbeatPingSpec::encode);
                    if (LOGGER.isLoggable(Level.TRACE)) LOGGER.log(Level.TRACE, "mcs heartbeat ping sent (stream_id={0})", streamId);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (IOException _) {
                    return;
                }
            }
        });
    }

    /**
     * A frame read from the MCS stream.
     *
     * @param tag     the frame tag, one of the {@code TAG_} constants or an unknown value
     * @param payload the encoded protobuf payload
     */
    private record Frame(byte tag, byte[] payload) {
    }

    /**
     * Encodes {@code message} as a frame with the given tag and writes it to {@code out}, holding
     * {@link #writeLock}.
     *
     * @param out     the output stream of the current socket
     * @param tag     the frame tag
     * @param message the message
     * @param sizer   the function returning the encoded size of {@code message}
     * @param encoder the function encoding {@code message}
     * @param <M>     the type of the message
     * @throws IOException if the write fails
     */
    private <M> void writeFrame(OutputStream out, byte tag, M message, ToIntFunction<M> sizer,
                                BiConsumer<M, ProtobufOutputStream<?>> encoder) throws IOException {
        var frame = encodeFrame(NO_PREFIX, tag, message, sizer, encoder);
        synchronized (writeLock) {
            out.write(frame);
            out.flush();
        }
    }

    /**
     * Encodes {@code message} as a frame with the given tag, optionally preceded by one prefix byte.
     *
     * <p>The returned array has exactly the size of the frame, and the payload is encoded directly into it, so the
     * frame needs no further copy and is sent with a single write.
     *
     * @param prefix  the byte written before the tag, which is {@link #MCS_VERSION} for the first frame of a
     *                connection, or {@link #NO_PREFIX}
     * @param tag     the frame tag
     * @param message the message
     * @param sizer   the function returning the encoded size of {@code message}
     * @param encoder the function encoding {@code message}
     * @param <M>     the type of the message
     * @return the encoded frame
     */
    private static <M> byte[] encodeFrame(int prefix, byte tag, M message, ToIntFunction<M> sizer,
                                          BiConsumer<M, ProtobufOutputStream<?>> encoder) {
        var size = sizer.applyAsInt(message);
        var header = (prefix == NO_PREFIX ? 0 : 1) + 1 + ProtobufOutputStream.getVarIntSize(size);
        var frame = new byte[header + size];
        var position = 0;
        if (prefix != NO_PREFIX) {
            frame[position++] = (byte) prefix;
        }
        frame[position++] = tag;
        var length = size;
        while ((length & ~0x7F) != 0) {
            frame[position++] = (byte) ((length & 0x7F) | 0x80);
            length >>>= 7;
        }
        frame[position++] = (byte) length;
        encoder.accept(message, ProtobufOutputStream.toBytes(frame, position));
        return frame;
    }

    /**
     * Reads one frame from {@code in}, blocking until it has been read whole.
     *
     * @param in the input stream of the current socket
     * @return the frame
     * @throws IOException if the stream ends or fails before the frame is complete, or the length is greater than
     *                     {@link #MAX_FRAME_LENGTH}
     */
    private static Frame readFrame(InputStream in) throws IOException {
        var tag = in.read();
        if (tag < 0) {
            throw new IOException("MCS stream closed");
        }
        var size = readVarintInt(in);
        if (size > MAX_FRAME_LENGTH) {
            throw new IOException("MCS frame size out of range: " + size);
        }
        var payload = new byte[size];
        var read = 0;
        while (read < size) {
            var n = in.read(payload, read, size - read);
            if (n < 0) {
                throw new IOException("MCS stream truncated");
            }
            read += n;
        }
        return new Frame((byte) tag, payload);
    }

    /**
     * Reads a frame's varint payload length from {@code in}.
     *
     * <p>A length above {@link Integer#MAX_VALUE}, or a varint longer than ten bytes, is rejected; the caller bounds
     * the length further.
     *
     * @param in the input stream of the current socket
     * @return the length, between {@code 0} and {@link Integer#MAX_VALUE}
     * @throws IOException if the stream ends or fails within the varint, or the length is out of range
     */
    private static int readVarintInt(InputStream in) throws IOException {
        var result = 0L;
        var shift = 0;
        while (true) {
            var b = in.read();
            if (b < 0) {
                throw new IOException("MCS stream closed mid-varint");
            }
            result |= ((long) (b & 0x7F)) << shift;
            if ((b & 0x80) == 0) {
                if (result < 0L || result > Integer.MAX_VALUE) {
                    throw new IOException("MCS frame size out of range: " + result);
                }
                return (int) result;
            }
            shift += 7;
            if (shift >= 64) {
                throw new IOException("varint too long");
            }
        }
    }
}

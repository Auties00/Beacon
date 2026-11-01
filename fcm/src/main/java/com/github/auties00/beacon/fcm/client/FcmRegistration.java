package com.github.auties00.beacon.fcm.client;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.github.auties00.beacon.fcm.FcmClientBuilder;
import com.github.auties00.beacon.fcm.FcmConfig;
import com.github.auties00.beacon.fcm.FcmSession;
import com.github.auties00.beacon.fcm.checkin.*;
import com.github.auties00.beacon.http.HttpClient;
import com.github.auties00.beacon.http.HttpRequest;
import com.github.auties00.beacon.http.HttpResponse;
import it.auties.protobuf.stream.ProtobufInputStream;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.PushbackInputStream;
import java.io.UncheckedIOException;
import java.lang.System.Logger.Level;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * The registration handshake that turns an {@link FcmConfig} into the credentials of an Android FCM client.
 *
 * <p>The handshake has three steps, each an HTTPS request whose results are stored on the {@link FcmSession}:
 * <ol>
 *   <li><em>check-in</em> at {@code android.clients.google.com/checkin}, which registers a device and returns its
 *       {@code androidId} and {@code securityToken}, the credentials of the MCS login and of register3;</li>
 *   <li><em>Firebase Installations</em> (FIS) at {@code firebaseinstallations.googleapis.com}, which returns an
 *       installation id and an auth token, and runs only when {@link FcmConfig#useFis()} is {@code true};</li>
 *   <li><em>register3</em> at {@code android.clients.google.com/c2dm/register3}, which returns the FCM registration
 *       token an application server sends messages to.</li>
 * </ol>
 *
 * <p>{@link #ensureCredentials(FcmSession)} skips every step whose results the session already holds, so on a session
 * resumed through {@link FcmClientBuilder#loadSession(FcmSession)} it sends nothing, or only a FIS request when the
 * stored FIS token is about to expire.
 *
 * <p>An instance holds no per-session state and may be reused, but it is not meant to be called concurrently; its
 * owner, {@link McsFcmClient}, runs at most one handshake at a time.
 */
final class FcmRegistration {
    /**
     * The logger of this class.
     */
    private static final System.Logger LOGGER = System.getLogger(FcmRegistration.class.getName());

    /**
     * The check-in endpoint.
     */
    private static final URI CHECKIN_URI = URI.create("https://android.clients.google.com/checkin");

    /**
     * The register3 endpoint.
     */
    private static final URI REGISTER_URI = URI.create("https://android.clients.google.com/c2dm/register3");

    /**
     * The Firebase Installations endpoint, as a format string whose single {@code %s} is the Firebase project id.
     */
    private static final String FIS_URL_TEMPLATE = "https://firebaseinstallations.googleapis.com/v1/projects/%s/installations";

    /**
     * The timeout of every handshake request.
     */
    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(30);

    /**
     * The {@code Error} value register3 answers with while a newly checked-in {@code androidId} is not yet known to
     * the registration backend.
     */
    private static final String PHONE_REGISTRATION_ERROR = "PHONE_REGISTRATION_ERROR";

    /**
     * The maximum number of register3 requests sent for one registration while the backend answers
     * {@link #PHONE_REGISTRATION_ERROR}.
     *
     * @implNote
     * Fifteen attempts at {@link #REGISTER_RETRY_INTERVAL} bound the wait at about fifteen seconds. Measured against
     * the live endpoint, a new {@code androidId} becomes registrable two to three and a half seconds after the
     * check-in returns. Nothing observable marks that moment: the error response has no {@code Retry-After}, and
     * neither an MCS login nor a second check-in shortens the delay. A check-in sent five seconds before register3
     * makes the first request succeed, so the delay is the check-in propagating through the backend, not throttling.
     */
    private static final int REGISTER_MAX_ATTEMPTS = 15;

    /**
     * The delay between two register3 requests while the backend answers {@link #PHONE_REGISTRATION_ERROR}.
     *
     * @implNote
     * The interval is fixed rather than exponential because the delay being waited out is short and bounded; a
     * doubling schedule overshoots the moment the device becomes registrable by several seconds.
     */
    private static final Duration REGISTER_RETRY_INTERVAL = Duration.ofSeconds(1);

    /**
     * The number of random bytes a Firebase installation id is generated from.
     *
     * <p>A FID is 17 bytes whose first four bits are the fixed prefix {@code 0111}; its URL-safe base64 encoding,
     * truncated to {@link #FID_TRUNCATED_LENGTH} characters, is the id sent to the server.
     */
    private static final int FID_BYTES = 17;

    /**
     * The length in characters of an encoded Firebase installation id.
     */
    private static final int FID_TRUNCATED_LENGTH = 22;

    /**
     * The HTTP client every handshake request is sent through; owned and closed by {@link McsFcmClient}.
     */
    private final HttpClient http;

    /**
     * The source of the check-in {@code logging_id} and of new Firebase installation ids; a strong
     * {@link SecureRandom}.
     */
    private final SecureRandom random;

    /**
     * Creates a handshake that sends through the given client.
     *
     * @param http the HTTP client every request is sent through; not closed by this object
     * @throws NullPointerException  if {@code http} is {@code null}
     * @throws IllegalStateException if the JVM has no strong {@link SecureRandom} algorithm, as listed by the
     *                               {@code securerandom.strongAlgorithms} security property
     */
    FcmRegistration(HttpClient http) {
        this.http = Objects.requireNonNull(http, "http");
        try {
            this.random = SecureRandom.getInstanceStrong();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("No strong SecureRandom is configured", exception);
        }
    }

    /**
     * Runs the handshake steps whose results {@code session} does not hold yet, storing the results on it.
     *
     * <p>Check-in runs when the session has no {@code androidId} or {@code securityToken}. register3 runs when the
     * session has no FCM token, preceded by the FIS step when {@link FcmConfig#useFis()} is {@code true} and the session
     * has no FIS auth token or one that expires within a minute. The FIS token is used only by register3, so a session
     * that already has an FCM token never contacts Firebase Installations. On a fully registered session the method normally
     * sends nothing. A step that fails leaves the results of the earlier steps on the session.
     *
     * @param session the session to complete
     * @throws InterruptedIOException if the thread is interrupted while register3 waits to retry
     * @throws IOException            if a request fails, is rejected, or its response lacks the expected values
     */
    void ensureCredentials(FcmSession session) throws IOException {
        if (session.androidId() == 0L || session.securityToken() == 0L) {
            if (LOGGER.isLoggable(Level.INFO)) LOGGER.log(Level.INFO, "fcm registration step 1/3: checkin -> {0}", CHECKIN_URI);
            performCheckin(session);
        }
        if (!session.fcmToken().isEmpty()) {
            return;
        }
        if (session.config().useFis()) {
            var nowSeconds = System.currentTimeMillis() / 1000L;
            if (session.fisAuthToken().isEmpty() || session.fisExpiresAt() < nowSeconds + 60L) {
                if (LOGGER.isLoggable(Level.INFO)) LOGGER.log(Level.INFO, "fcm registration step 2/3: fis install -> {0}", fisUrl(session));
                firebaseInstall(session);
            }
        } else {
            if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "fcm registration step 2/3: fis install skipped (legacy project)");
        }
        if (LOGGER.isLoggable(Level.INFO)) LOGGER.log(Level.INFO, "fcm registration step 3/3: register3 -> {0}", REGISTER_URI);
        gcmRegister(session);
    }

    /**
     * Checks in a new device and stores its {@code androidId} and {@code securityToken} on {@code session}.
     *
     * <p>The request is a gzipped {@link FcmCheckinRequest} protobuf describing a fixed device profile, so every
     * device registered by this class looks the same to the server.
     *
     * @param session the session to update
     * @throws IOException if the request fails or the response carries no {@code androidId} or
     *                     {@code securityToken}
     */
    private void performCheckin(FcmSession session) throws IOException {
        var build = new FcmCheckinRequestBuildBuilder()
                .fingerprint("google/razor/flo:5.0.1/LRX22C/1602158:user/release-keys")
                .hardware("flo")
                .brand("google")
                .clientId("android-google")
                .timeMs(System.currentTimeMillis() / 1000L)
                .sdkVersion(30)
                .model("Nexus 7")
                .manufacturer("asus")
                .product("razor")
                .otaInstalled(false)
                .build();
        var event = new FcmCheckinRequestEventBuilder()
                .tag("event_log_start")
                .timeMs(System.currentTimeMillis())
                .build();
        var checkin = new FcmCheckinRequestCheckinBuilder()
                .build(build)
                .lastCheckinMs(0L)
                .event(event)
                .userNumber(0L)
                .build();
        var request = new FcmCheckinRequestBuilder()
                .id(0L)
                .checkin(checkin)
                .locale("en_US")
                .loggingId(random.nextLong() & 0x7FFFFFFFFFFFFFFFL)
                .timeZone("UTC")
                .version(3)
                .fragment(0L)
                .userSerialNumber(0L)
                .build();
        var body = gzip(FcmCheckinRequestSpec.encode(request));

        var http = HttpRequest.newBuilder(CHECKIN_URI)
                .timeout(HTTP_TIMEOUT)
                .header("Content-Type", "application/x-protobuffer")
                .header("Content-Encoding", "gzip")
                .header("Accept-Encoding", "gzip")
                .header("User-Agent", "Android-Checkin/2.0 (generic JLS36G); gzip")
                .POST(body.buffer(), 0, body.size())
                .build();
        var parsed = send(http, "checkin", FcmRegistration::decodeCheckinResponse);
        if (parsed.androidId() == 0L || parsed.securityToken() == 0L) {
            if (LOGGER.isLoggable(Level.WARNING)) LOGGER.log(Level.WARNING, "checkin failed, no android id in response");
            throw new IOException("checkin returned no android id");
        }
        session.setAndroidId(parsed.androidId());
        session.setSecurityToken(parsed.securityToken());
        if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "checkin succeeded, android id and security token acquired");
    }

    /**
     * Creates a Firebase installation and stores its id, refresh token, auth token and the token's expiry on
     * {@code session}.
     *
     * <p>The request proposes the session's installation id, or a new one from {@link #generateFid()} if the session
     * has none; the server may assign a different id, and the id it returns is the one stored. A response without an
     * auth token stores an empty token that expires immediately, so the next {@link #ensureCredentials(FcmSession)}
     * repeats this step.
     *
     * @param session the session to update
     * @throws IOException if the request fails or is rejected, or the response body is empty
     */
    private void firebaseInstall(FcmSession session) throws IOException {
        var fid = session.fid().isEmpty() ? generateFid() : session.fid();
        var payload = new JSONObject()
                .fluentPut("fid", fid)
                .fluentPut("appId", session.config().appId())
                .fluentPut("authVersion", "FIS_v2")
                .fluentPut("sdkVersion", "a:17.0.0");
        var bodyBytes = JSON.toJSONBytes(payload);
        var clientHeader = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"heartbeats\":[],\"version\":2}".getBytes(StandardCharsets.UTF_8));
        var cert = session.config().certSha1().replace(":", "").toUpperCase(Locale.ROOT);

        var http = HttpRequest.newBuilder(URI.create(fisUrl(session)))
                .timeout(HTTP_TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("Cache-Control", "no-cache")
                .header("User-Agent", "Dalvik/2.1.0 (Linux; U; Android 11; Pixel 2 Build/RP1A.201005.004) FirebaseInstallations/17.0.0")
                .header("X-Firebase-Client", clientHeader)
                .header("x-goog-api-key", session.config().apiKey())
                .header("X-Android-Package", session.config().packageName())
                .header("X-Android-Cert", cert)
                .POST(bodyBytes)
                .build();
        var parsed = send(http, "FIS install", response -> JSON.parseObject(response.body(), StandardCharsets.UTF_8));
        if (parsed == null) {
            throw new IOException("FIS install returned an empty body");
        }
        var authToken = parsed.getJSONObject("authToken");
        var token = authToken == null ? "" : authToken.getString("token");
        var expiresIn = authToken == null ? "0s" : authToken.getString("expiresIn");
        var seconds = parseDurationSeconds(expiresIn);

        session.setFid(parsed.getString("fid") != null ? parsed.getString("fid") : fid);
        session.setFisRefreshToken(parsed.getString("refreshToken") != null
                ? parsed.getString("refreshToken") : "");
        session.setFisAuthToken(token == null ? "" : token);
        session.setFisExpiresAt(System.currentTimeMillis() / 1000L + seconds);
        if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "fis install succeeded, token expires in {0}s", seconds);
    }

    /**
     * Registers the app with register3 and stores the returned FCM token on {@code session}.
     *
     * <p>The request authenticates with the {@code AidLogin} scheme and the check-in credentials, so check-in must
     * have run first; when FIS is in use it also carries the installation id and auth token. A
     * {@link #PHONE_REGISTRATION_ERROR} answer is retried every {@link #REGISTER_RETRY_INTERVAL}, up to
     * {@link #REGISTER_MAX_ATTEMPTS} requests in total; any other error fails at once.
     *
     * @param session the session to update
     * @throws InterruptedIOException if the thread is interrupted while waiting to retry; the interrupt status is
     *                                restored
     * @throws IOException            if the request fails or is rejected, or the response has no {@code token}
     */
    private void gcmRegister(FcmSession session) throws IOException {
        var cfg = session.config();
        var cert = cfg.certSha1().replace(":", "").toLowerCase(Locale.ROOT);
        var form = new LinkedHashMap<String, String>();
        form.put("app", cfg.packageName());
        form.put("sender", cfg.senderId());
        form.put("device", Long.toString(session.androidId()));
        form.put("cert", cert);
        form.put("app_ver", "1");
        form.put("target_ver", "30");
        form.put("info", "");
        form.put("X-subtype", cfg.senderId());
        form.put("X-subscription", cfg.senderId());
        form.put("X-app_ver", "1");
        form.put("X-osv", "30");
        form.put("X-cliv", "fiid-21.1.0");
        form.put("X-gmsv", "240913000");
        if (cfg.useFis()) {
            form.put("X-scope", "*");
            form.put("X-appid", session.fid());
            form.put("X-gmp_app_id", cfg.appId());
            form.put("X-Goog-Firebase-Installations-Auth", session.fisAuthToken());
            form.put("X-firebase-app-name-hash", "");
        } else {
            form.put("X-scope", "GCM");
        }
        var body = encodeForm(form).getBytes(StandardCharsets.UTF_8);
        var auth = "AidLogin " + session.androidId() + ":" + session.securityToken();

        var http = HttpRequest.newBuilder(REGISTER_URI)
                .timeout(HTTP_TIMEOUT)
                .header("Authorization", auth)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("User-Agent", "Android-GCM/1.5 (generic LRX22C)")
                .header("app", cfg.packageName())
                .POST(body)
                .build();
        for (var attempt = 1; ; attempt++) {
            var raw = send(http, "register3", HttpResponse::bodyAsString);
            var response = parseRegisterResponse(raw);
            var token = response.get("token");
            if (token != null && !token.isEmpty()) {
                session.setFcmToken(token);
                if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "register3 succeeded, token acquired, length={0}, attempt={1}", token.length(), attempt);
                return;
            }
            if (!PHONE_REGISTRATION_ERROR.equals(response.get("Error")) || attempt >= REGISTER_MAX_ATTEMPTS) {
                if (LOGGER.isLoggable(Level.WARNING)) LOGGER.log(Level.WARNING, "register3 failed, no token in response, size={0} bytes, attempt={1}", raw.length(), attempt);
                throw new IOException("register3 returned no token: " + raw);
            }
            if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "register3 device not yet registered, retrying in {0} ms, attempt={1}", REGISTER_RETRY_INTERVAL.toMillis(), attempt);
            try {
                Thread.sleep(REGISTER_RETRY_INTERVAL);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                var interrupted = new InterruptedIOException("register3 retry interrupted");
                interrupted.initCause(e);
                throw interrupted;
            }
        }
    }

    /**
     * Parses a register3 response body into its entries, in the order they appear.
     *
     * <p>The body is one {@code key=value} entry per line; a successful response has a {@code token} entry and a
     * failed one an {@code Error} entry:
     * {@snippet :
     * token=cK3Fz...:APA91b...
     * Error=PHONE_REGISTRATION_ERROR
     * }
     * Lines with no {@code =}, or one only at the start, are ignored. Values are stripped of surrounding whitespace;
     * a repeated key keeps its first value.
     *
     * @param raw the response body
     * @return the entries, in the order they appear
     */
    private static Map<String, String> parseRegisterResponse(String raw) {
        var entries = new LinkedHashMap<String, String>();
        for (var line : raw.strip().split("\n")) {
            var idx = line.indexOf('=');
            if (idx > 0) {
                entries.putIfAbsent(line.substring(0, idx), line.substring(idx + 1).strip());
            }
        }
        return entries;
    }

    /**
     * A function that reads the body of a successful response into a value.
     *
     * @param <T> the type of the value
     */
    @FunctionalInterface
    private interface BodyReader<T> {
        /**
         * Reads the body of {@code response}.
         *
         * <p>The caller closes the response after this method returns.
         *
         * @param response the response
         * @return the value read
         * @throws IOException if the body cannot be read or parsed
         */
        T read(HttpResponse response) throws IOException;
    }

    /**
     * Sends {@code request} and reads the body of the response with {@code reader}.
     *
     * <p>The response is always closed before this method returns. An {@link UncheckedIOException} thrown by
     * {@code reader} is unwrapped and its cause rethrown.
     *
     * @param request  the request
     * @param stepName the name of the handshake step, used in log and exception messages
     * @param reader   the reader of a successful response's body
     * @param <T>      the type of the value read
     * @return the value read
     * @throws IOException if the request fails, the status is not {@code 2xx} (the message then includes the
     *                     response body), or the body cannot be read
     */
    private <T> T send(HttpRequest request, String stepName, BodyReader<T> reader) throws IOException {
        try (var response = http.send(request)) {
            var status = response.statusCode();
            if (!response.isSuccessful()) {
                if (LOGGER.isLoggable(Level.WARNING)) LOGGER.log(Level.WARNING, "{0} http request failed, status={1}", stepName, status);
                throw new IOException(stepName + " HTTP " + status + ": " + response.bodyAsString());
            }
            if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "{0} http request succeeded, status={1}", stepName, status);
            try {
                return reader.read(response);
            } catch (UncheckedIOException exception) {
                throw exception.getCause();
            } catch (RuntimeException exception) {
                throw new IOException(stepName + " returned a malformed response", exception);
            }
        }
    }

    /**
     * Decodes a check-in response from its body stream.
     *
     * <p>The body is gunzipped first if it starts with the gzip magic number {@code 1f 8b}, since the server may
     * answer either compressed or plain. The body is decoded as it is read, without being buffered whole.
     *
     * @param response the check-in response
     * @return the decoded response
     * @throws IOException if the body cannot be read or decoded
     */
    private static FcmCheckinResponse decodeCheckinResponse(HttpResponse response) throws IOException {
        var peekable = new PushbackInputStream(response.body(), 2);
        var magic = new byte[2];
        var read = peekable.readNBytes(magic, 0, 2);
        peekable.unread(magic, 0, read);
        InputStream body = read == 2 && (magic[0] & 0xFF) == 0x1F && (magic[1] & 0xFF) == 0x8B
                ? new GZIPInputStream(peekable)
                : peekable;
        return FcmCheckinResponseSpec.decode(ProtobufInputStream.fromStream(new BufferedInputStream(body)));
    }

    /**
     * {@return the Firebase Installations URL of the project in the configuration of {@code session}}
     *
     * @param session the session
     */
    private String fisUrl(FcmSession session) {
        return FIS_URL_TEMPLATE.formatted(session.config().projectId());
    }

    /**
     * Generates a new random Firebase installation id.
     *
     * <p>The id is the URL-safe base64 encoding, truncated to {@link #FID_TRUNCATED_LENGTH} characters, of
     * {@link #FID_BYTES} random bytes whose first four bits are set to the FID prefix {@code 0111}. It is a candidate
     * only: the FIS server may assign a different id.
     *
     * @return the new id
     */
    private String generateFid() {
        var raw = new byte[FID_BYTES];
        random.nextBytes(raw);
        raw[0] = (byte) (0b01110000 | (raw[0] & 0b00001111));
        return Base64.getUrlEncoder().encodeToString(raw).substring(0, FID_TRUNCATED_LENGTH);
    }

    /**
     * Parses a protobuf JSON duration such as {@code "604800s"} into whole seconds.
     *
     * <p>The trailing {@code s} is optional. A {@code null}, empty or malformed string, including one with a
     * fractional part, yields {@code 0}, which the caller stores as an already expired token.
     *
     * @param raw the duration string, or {@code null}
     * @return the number of seconds, or {@code 0} if {@code raw} cannot be parsed
     */
    private static long parseDurationSeconds(String raw) {
        if (raw == null || raw.isEmpty()) return 0L;
        var trimmed = raw.endsWith("s") ? raw.substring(0, raw.length() - 1) : raw;
        try {
            return Long.parseLong(trimmed);
        } catch (NumberFormatException _) {
            return 0L;
        }
    }

    /**
     * Encodes {@code form} as an {@code application/x-www-form-urlencoded} body, keeping its iteration order.
     *
     * <p>Keys and values are encoded as UTF-8. The register3 request relies on the order: it sends the fields in the
     * sequence the Android client does.
     *
     * @param form the entries to encode
     * @return the encoded body
     */
    private static String encodeForm(Map<String, String> form) {
        var out = new StringBuilder();
        for (var e : form.entrySet()) {
            if (!out.isEmpty()) out.append('&');
            out.append(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8));
            out.append('=');
            out.append(URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8));
        }
        return out.toString();
    }

    /**
     * Compresses {@code data} with gzip.
     *
     * <p>The compressed bytes are the first {@link ByteArrayOutputStream#size()} bytes of the returned stream's
     * buffer, which the caller sends in place instead of copying it with
     * {@link ByteArrayOutputStream#toByteArray()}.
     *
     * @param data the bytes to compress
     * @return the stream holding the compressed bytes
     * @throws IOException if compression fails, which an in-memory stream does not cause in practice
     */
    private static ExposedByteArrayOutputStream gzip(byte[] data) throws IOException {
        var out = new ExposedByteArrayOutputStream(data.length);
        try (var gz = new GZIPOutputStream(out)) {
            gz.write(data);
        }
        return out;
    }

    /**
     * A {@link ByteArrayOutputStream} whose buffer can be read without a copy.
     */
    private static final class ExposedByteArrayOutputStream extends ByteArrayOutputStream {
        /**
         * Creates a stream with the given initial capacity.
         *
         * @param size the initial capacity, in bytes
         */
        private ExposedByteArrayOutputStream(int size) {
            super(size);
        }

        /**
         * {@return the internal buffer, of which the first {@link #size()} bytes are the data written}
         *
         * <p>The array is shared, not copied; a later write may replace or overwrite it.
         */
        private byte[] buffer() {
            return buf;
        }
    }
}

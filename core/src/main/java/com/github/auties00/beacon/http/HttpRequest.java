package com.github.auties00.beacon.http;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Supplier;

/**
 * An HTTP request.
 *
 * <p>An {@code HttpRequest} is built through a {@link Builder} obtained from {@link #newBuilder(URI)}: the builder
 * sets the method, the headers, the body and the timeout, and {@link Builder#build()} returns the request. Once
 * built, a request is immutable and can be sent any number of times through an {@link HttpClient}.
 *
 * <p>Because a client may send the same request more than once, as when it follows a redirect, the request does not
 * hold a body stream but the means to open one: every call to {@link #body()} returns a new {@link HttpRequestBody}
 * positioned at the start of the body, which yields exactly {@link #contentLength()} bytes when that length is known.
 *
 * <p>The following is an example of a {@code POST} request with a form body and a timeout:
 *
 * {@snippet :
 *   var request = HttpRequest.newBuilder(URI.create("https://example.com/register"))
 *           .header("Content-Type", "application/x-www-form-urlencoded")
 *           .timeout(Duration.ofSeconds(30))
 *           .POST("app=com.example")
 *           .build();
 * }
 */
public final class HttpRequest {
    /**
     * The source of the body of a request without one.
     */
    private static final Supplier<InputStream> NO_BODY = InputStream::nullInputStream;

    /**
     * The request method, a valid HTTP token other than {@code CONNECT}.
     */
    private final String method;

    /**
     * The request URI, absolute, with an {@code http} or {@code https} scheme and a host.
     */
    private final URI uri;

    /**
     * The headers of this request.
     */
    private final HttpHeaders headers;

    /**
     * The supplier of the source stream each body returned by {@link #body()} reads from; unused when
     * {@link #bodyArray} is not {@code null}.
     */
    private final Supplier<? extends InputStream> body;

    /**
     * The length of the body in bytes: zero for no body, negative if unknown.
     */
    private final long contentLength;

    /**
     * The array of which the body is a region, or {@code null} if the body is read from {@link #body}.
     */
    private final byte[] bodyArray;

    /**
     * The offset of the body within {@link #bodyArray}.
     */
    private final int bodyOffset;

    /**
     * The timeout of this request, or {@code null} if none was set.
     */
    private final Duration timeout;

    /**
     * Creates a request from the current state of the given builder, copying its headers so that later changes to
     * the builder do not affect the request.
     *
     * @param builder the builder
     */
    private HttpRequest(Builder builder) {
        this.method = builder.method;
        this.uri = builder.uri;
        var snapshot = new TreeMap<String, List<String>>(String.CASE_INSENSITIVE_ORDER);
        builder.headers.forEach((name, values) -> snapshot.put(name, new ArrayList<>(values)));
        this.headers = HttpHeaders.ofTrusted(snapshot);
        this.body = builder.body;
        this.contentLength = builder.contentLength;
        this.bodyArray = builder.bodyArray;
        this.bodyOffset = builder.bodyOffset;
        this.timeout = builder.timeout;
    }

    /**
     * Creates an {@code HttpRequest} builder with the given URI.
     *
     * <p>The builder initially describes a {@code GET} request without headers, body or timeout.
     *
     * @param uri the request URI, which must be absolute, with an {@code http} or {@code https} scheme (in any
     *            case) and a host
     * @return a new request builder
     * @throws NullPointerException     if {@code uri} is {@code null}
     * @throws IllegalArgumentException if {@code uri} has no scheme, a scheme other than {@code http} or
     *                                  {@code https}, or no host
     */
    public static Builder newBuilder(URI uri) {
        return new Builder(uri);
    }

    /**
     * {@return the request method of this request, such as {@code GET} or {@code POST}}
     */
    public String method() {
        return method;
    }

    /**
     * {@return the URI of this request}
     */
    public URI uri() {
        return uri;
    }

    /**
     * {@return the headers of this request}
     */
    public HttpHeaders headers() {
        return headers;
    }

    /**
     * Returns a new body of this request.
     *
     * <p>Every call returns a new {@link HttpRequestBody} positioned at the start of the body, with
     * {@link #contentLength()} as its declared length. The caller owns the returned body and must close it; closing
     * it closes the stream it was opened over. A request without a body returns an empty body.
     *
     * <p>For a request whose body was set with {@link Builder#POST(Supplier, long)} or
     * {@link Builder#method(String, Supplier, long)}, every call invokes the body supplier of the request once, and
     * any exception the supplier throws is propagated.
     *
     * @return a new body of this request
     * @throws NullPointerException if the body supplier of this request returns {@code null}
     */
    public HttpRequestBody body() {
        if (bodyArray != null) {
            return new HttpRequestBody(bodyArray, bodyOffset, (int) contentLength);
        }
        return new HttpRequestBody(Objects.requireNonNull(body.get(), "the body supplier returned null"), contentLength);
    }

    /**
     * Returns the array of which the body of this request is a region, so that a client in this package can send it
     * without copying it.
     *
     * <p>The array is shared with whoever supplied it to the builder and must not be modified.
     *
     * @return the array, or {@code null} if the body is not array-backed
     * @see #bodyOffset()
     * @see #contentLength()
     */
    byte[] bodyArray() {
        return bodyArray;
    }

    /**
     * {@return the offset of the body within {@link #bodyArray()}, or zero if the body is not array-backed}
     */
    int bodyOffset() {
        return bodyOffset;
    }

    /**
     * Returns the length in bytes of the body of this request, without opening it.
     *
     * <p>Zero means the request has no body. A negative value means the length is not known in advance, in which
     * case the body is sent with chunked transfer coding.
     *
     * @return the length of the body, zero if there is none, or a negative value if it is unknown
     */
    public long contentLength() {
        return contentLength;
    }

    /**
     * Returns an {@link Optional} containing the timeout of this request. If no timeout was set, the returned
     * {@code Optional} is empty and the client's own default applies.
     *
     * @return an {@code Optional} containing the timeout of this request, if set
     * @see Builder#timeout(Duration)
     */
    public Optional<Duration> timeout() {
        return Optional.ofNullable(timeout);
    }

    @Override
    public String toString() {
        return method + " " + uri;
    }

    /**
     * A builder of {@linkplain HttpRequest HTTP requests}.
     *
     * <p>A builder is created by {@link HttpRequest#newBuilder(URI)} and describes a {@code GET} request until a
     * method is set. Each setter modifies the state of the builder and returns the same instance. The methods are not
     * synchronized and must not be called from multiple threads without external synchronization. The
     * {@link #build()} method returns a new {@code HttpRequest} each time it is invoked.
     */
    public static final class Builder {
        /**
         * The request URI, already validated.
         */
        private final URI uri;

        /**
         * The headers added so far, keyed by the spelling under which each name was first added and compared without
         * regard to case.
         */
        private final TreeMap<String, List<String>> headers;

        /**
         * The request method.
         */
        private String method;

        /**
         * The supplier of the body source stream; unused when {@link #bodyArray} is not {@code null}.
         */
        private Supplier<? extends InputStream> body;

        /**
         * The length of the body in bytes: zero for no body, negative if unknown.
         */
        private long contentLength;

        /**
         * The array of which the body is a region, or {@code null} if the body is read from {@link #body}.
         */
        private byte[] bodyArray;

        /**
         * The offset of the body within {@link #bodyArray}.
         */
        private int bodyOffset;

        /**
         * The timeout, or {@code null} if none was set.
         */
        private Duration timeout;

        /**
         * Creates a builder of a {@code GET} request to the given URI.
         *
         * @param uri the request URI
         * @throws NullPointerException     if {@code uri} is {@code null}
         * @throws IllegalArgumentException if {@code uri} has no scheme, a scheme other than {@code http} or
         *                                  {@code https}, or no host
         */
        private Builder(URI uri) {
            Objects.requireNonNull(uri, "uri cannot be null");
            var scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https")) || uri.getHost() == null) {
                throw new IllegalArgumentException("Not an absolute http or https URI with a host: " + uri);
            }
            this.uri = uri;
            this.headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            this.method = "GET";
            this.body = NO_BODY;
        }

        /**
         * Adds the given name value pair to the headers of this request. The value is appended to the values already
         * added under the same name, compared without regard to case.
         *
         * @param name  the header name
         * @param value the header value
         * @return this builder
         * @throws NullPointerException     if {@code name} or {@code value} is {@code null}
         * @throws IllegalArgumentException if {@code name} is empty or contains a character that is not allowed in
         *                                  an HTTP token, or if {@code value} contains a control character other than
         *                                  horizontal tab
         */
        public Builder header(String name, String value) {
            HttpHeaders.checkValue(HttpHeaders.checkName(name), value);
            headers.computeIfAbsent(name, _ -> new ArrayList<>(1)).add(value);
            return this;
        }

        /**
         * Sets the given name value pair in the headers of this request. This replaces every value previously added
         * under the same name, compared without regard to case.
         *
         * @param name  the header name
         * @param value the header value
         * @return this builder
         * @throws NullPointerException     if {@code name} or {@code value} is {@code null}
         * @throws IllegalArgumentException if {@code name} is empty or contains a character that is not allowed in
         *                                  an HTTP token, or if {@code value} contains a control character other than
         *                                  horizontal tab
         */
        public Builder setHeader(String name, String value) {
            HttpHeaders.checkValue(HttpHeaders.checkName(name), value);
            var values = new ArrayList<String>(1);
            values.add(value);
            headers.put(name, values);
            return this;
        }

        /**
         * Sets the timeout of this request, replacing any timeout set before.
         *
         * <p>The timeout is measured from the instant the request is sent to, at least, the instant its response
         * headers have been received; if it elapses first, {@link HttpClient#send(HttpRequest)} throws an
         * {@link java.io.IOException}. A request without a timeout waits as long as the client allows.
         *
         * @param timeout the timeout
         * @return this builder
         * @throws NullPointerException     if {@code timeout} is {@code null}
         * @throws IllegalArgumentException if {@code timeout} is zero or negative
         */
        public Builder timeout(Duration timeout) {
            Objects.requireNonNull(timeout, "timeout cannot be null");
            if (timeout.isZero() || timeout.isNegative()) {
                throw new IllegalArgumentException("timeout must be positive: " + timeout);
            }
            this.timeout = timeout;
            return this;
        }

        /**
         * Sets the request method of this builder to {@code GET} and removes any body. This is the default.
         *
         * @return this builder
         */
        public Builder GET() {
            return method("GET", NO_BODY, 0);
        }

        /**
         * Sets the request method of this builder to {@code POST} and its body to the contents of the given array.
         *
         * @apiNote
         * The array is not copied: every request built from this builder, and every body opened from such a
         * request, reads it in place, and an {@link HttpClient} in this package writes it to the connection without
         * an intermediate copy. The array must therefore not be modified until every such request has been sent.
         *
         * @param body the array holding the body
         * @return this builder
         * @throws NullPointerException if {@code body} is {@code null}
         */
        public Builder POST(byte[] body) {
            return POST(body, 0, Objects.requireNonNull(body, "body cannot be null").length);
        }

        /**
         * Sets the request method of this builder to {@code POST} and its body to the given region of the given
         * array.
         *
         * @apiNote
         * The region is not copied, as with {@link #POST(byte[])}, so it must not be modified until every request
         * built from this builder has been sent.
         *
         * @param body   the array holding the body
         * @param offset the offset of the first byte of the body within {@code body}
         * @param length the length of the body in bytes
         * @return this builder
         * @throws NullPointerException      if {@code body} is {@code null}
         * @throws IndexOutOfBoundsException if {@code offset} or {@code length} is negative, or if
         *                                   {@code offset + length} is greater than {@code body.length}
         */
        public Builder POST(byte[] body, int offset, int length) {
            Objects.checkFromIndexSize(offset, length, Objects.requireNonNull(body, "body cannot be null").length);
            method("POST", () -> new ByteArrayInputStream(body, offset, length), length);
            this.bodyArray = body;
            this.bodyOffset = offset;
            return this;
        }

        /**
         * Sets the request method of this builder to {@code POST} and its body to the given string, encoded as
         * {@linkplain StandardCharsets#UTF_8 UTF-8}.
         *
         * @param body the body text
         * @return this builder
         * @throws NullPointerException if {@code body} is {@code null}
         */
        public Builder POST(String body) {
            return POST(body.getBytes(StandardCharsets.UTF_8));
        }

        /**
         * Sets the request method of this builder to {@code POST} and its body to the streams the given supplier
         * returns.
         *
         * @param body          the supplier of the body source, invoked once each time a body is opened through
         *                      {@link HttpRequest#body()}; each stream it returns must yield the same bytes
         * @param contentLength the number of bytes each stream yields, zero for no body, or a negative value if it is
         *                      not known in advance
         * @return this builder
         * @throws NullPointerException if {@code body} is {@code null}
         */
        public Builder POST(Supplier<? extends InputStream> body, long contentLength) {
            return method("POST", body, contentLength);
        }

        /**
         * Sets the request method and body of this builder to the given values.
         *
         * @param method        the request method, a valid HTTP token other than {@code CONNECT}; it is case
         *                      sensitive and sent as given
         * @param body          the supplier of the body source, invoked once each time a body is opened through
         *                      {@link HttpRequest#body()}; each stream it returns must yield the same bytes
         * @param contentLength the number of bytes each stream yields, zero for no body, or a negative value if it is
         *                      not known in advance
         * @return this builder
         * @throws NullPointerException     if {@code method} or {@code body} is {@code null}
         * @throws IllegalArgumentException if {@code method} is empty, contains a character that is not allowed in an
         *                                  HTTP token, or is {@code CONNECT} in any case
         */
        public Builder method(String method, Supplier<? extends InputStream> body, long contentLength) {
            HttpHeaders.checkName(Objects.requireNonNull(method, "method cannot be null"));
            if (method.toUpperCase(Locale.ROOT).equals("CONNECT")) {
                throw new IllegalArgumentException("CONNECT is not a request method a client can send");
            }
            this.method = method;
            this.body = Objects.requireNonNull(body, "body cannot be null");
            this.contentLength = contentLength;
            this.bodyArray = null;
            this.bodyOffset = 0;
            return this;
        }

        /**
         * Builds and returns an {@link HttpRequest}.
         *
         * <p>This method returns a new {@code HttpRequest} each time it is invoked. The request copies the headers of
         * this builder, so later changes to the builder do not affect it.
         *
         * @return a new {@code HttpRequest}
         */
        public HttpRequest build() {
            return new HttpRequest(this);
        }
    }
}

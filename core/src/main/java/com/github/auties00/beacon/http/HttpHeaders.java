package com.github.auties00.beacon.http;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.TreeMap;
import java.util.function.BiPredicate;

/**
 * A read-only view of a set of HTTP headers.
 *
 * <p>An {@code HttpHeaders} is not typically created directly, but rather returned from
 * {@link HttpRequest#headers()} or {@link HttpResponse#headers()}. Headers are set on a request through
 * {@link HttpRequest.Builder#header(String, String)} and {@link HttpRequest.Builder#setHeader(String, String)}.
 *
 * <p>Header names are case-insensitive: the methods of this class that take a header name, and the {@code Map}
 * returned by {@link #map()}, operate without regard to case. A header that occurs more than once is represented as
 * one name mapped to a list of values, each added verbatim in the order it was added or received; values are never
 * split at, or joined with, commas. A name is present only if it has at least one value.
 *
 * <p>{@code HttpHeaders} instances are immutable and safe for use by multiple concurrent threads.
 */
public final class HttpHeaders {
    /**
     * The headers that hold no entry, shared by every empty instance.
     */
    private static final HttpHeaders EMPTY = new HttpHeaders(Collections.unmodifiableMap(new TreeMap<>(String.CASE_INSENSITIVE_ORDER)));

    /**
     * The unmodifiable map of header names to their non-empty, unmodifiable value lists, ordered and compared by
     * {@link String#CASE_INSENSITIVE_ORDER}.
     */
    private final Map<String, List<String>> headers;

    /**
     * Creates headers over the given map, which must already satisfy the invariants of {@link #headers}.
     *
     * @param headers the map, not copied
     */
    private HttpHeaders(Map<String, List<String>> headers) {
        this.headers = headers;
    }

    /**
     * Returns an {@code HttpHeaders} holding the name and value pairs of the given map that the given filter
     * accepts.
     *
     * <p>Each key of {@code headerMap} is a header name and its value the list of values of that header. Names and
     * values are taken as they are, without trimming. Names that differ only in case are merged into one, keeping
     * their values in the iteration order of {@code headerMap}. A name none of whose values is accepted by
     * {@code filter} is not present in the result.
     *
     * @apiNote
     * This method is meant for {@link HttpClient} implementations building a response, and for tests. Request
     * headers are set through {@link HttpRequest.Builder#header(String, String)}.
     *
     * @param headerMap the map from each header name to its values
     * @param filter    the predicate a name and value pair must satisfy to be kept
     * @return the headers
     * @throws NullPointerException     if {@code headerMap} or {@code filter} is {@code null}, or if any name, value
     *                                  list or value in {@code headerMap} is {@code null}
     * @throws IllegalArgumentException if a name is empty or contains a character that is not allowed in an HTTP
     *                                  token, or if a value contains a control character other than horizontal tab
     */
    public static HttpHeaders of(Map<String, List<String>> headerMap, BiPredicate<String, String> filter) {
        Objects.requireNonNull(headerMap, "headerMap cannot be null");
        Objects.requireNonNull(filter, "filter cannot be null");
        if (headerMap.isEmpty()) {
            return EMPTY;
        }
        var merged = new TreeMap<String, List<String>>(String.CASE_INSENSITIVE_ORDER);
        for (var entry : headerMap.entrySet()) {
            var name = checkName(entry.getKey());
            var values = Objects.requireNonNull(entry.getValue(), "header values cannot be null");
            for (var value : values) {
                checkValue(name, value);
                if (filter.test(name, value)) {
                    merged.computeIfAbsent(name, _ -> new ArrayList<>(values.size())).add(value);
                }
            }
        }
        return ofTrusted(merged);
    }

    /**
     * Returns an {@code HttpHeaders} over the given map without validating or copying it.
     *
     * <p>The caller must have validated every name with {@link #checkName(String)} and every value with
     * {@link #checkValue(String, String)}, must not map any name to an empty list, and must not use the map after
     * this call: the result takes ownership of it and replaces each value list with an unmodifiable copy.
     *
     * @param validated a map ordered by {@link String#CASE_INSENSITIVE_ORDER}
     * @return the headers
     */
    static HttpHeaders ofTrusted(TreeMap<String, List<String>> validated) {
        if (validated.isEmpty()) {
            return EMPTY;
        }
        validated.replaceAll((_, values) -> List.copyOf(values));
        return new HttpHeaders(Collections.unmodifiableMap(validated));
    }

    /**
     * {@return an {@code HttpHeaders} that holds no header}
     */
    public static HttpHeaders empty() {
        return EMPTY;
    }

    /**
     * Checks that the given string is a valid header name, an HTTP token as defined by RFC 9110.
     *
     * @param name the name to check
     * @return {@code name}
     * @throws NullPointerException     if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty or contains a character that is not allowed in an
     *                                  HTTP token
     */
    static String checkName(String name) {
        Objects.requireNonNull(name, "header name cannot be null");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("header name cannot be empty");
        }
        for (var i = 0; i < name.length(); i++) {
            var c = name.charAt(i);
            if (c <= ' ' || c >= 0x7F || "\"(),/:;<=>?@[\\]{}".indexOf(c) >= 0) {
                throw new IllegalArgumentException("Invalid header name: " + name);
            }
        }
        return name;
    }

    /**
     * Checks that the given string is a valid value for the given header.
     *
     * <p>A valid value contains no control character other than horizontal tab, so in particular no line break.
     *
     * @param name  the name of the header, used only in the exception message
     * @param value the value to check
     * @return {@code value}
     * @throws NullPointerException     if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} contains a control character other than horizontal tab
     */
    static String checkValue(String name, String value) {
        Objects.requireNonNull(value, "header value cannot be null");
        for (var i = 0; i < value.length(); i++) {
            var c = value.charAt(i);
            if ((c < ' ' && c != '\t') || c == 0x7F) {
                throw new IllegalArgumentException("Invalid value for header " + name);
            }
        }
        return value;
    }

    /**
     * Returns an {@link Optional} containing the first value of the given header. If the header is not present, the
     * returned {@code Optional} is empty.
     *
     * @param name the header name
     * @return an {@code Optional} containing the first value of the header, if present
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public Optional<String> firstValue(String name) {
        var values = headers.get(Objects.requireNonNull(name, "name cannot be null"));
        return values == null ? Optional.empty() : Optional.of(values.getFirst());
    }

    /**
     * Returns an {@link OptionalLong} containing the first value of the given header, parsed as a decimal
     * {@code long}. If the header is not present, the returned {@code OptionalLong} is empty.
     *
     * @param name the header name
     * @return an {@code OptionalLong} containing the parsed first value of the header, if present
     * @throws NullPointerException  if {@code name} is {@code null}
     * @throws NumberFormatException if the header is present but its first value does not parse as a {@code long}
     */
    public OptionalLong firstValueAsLong(String name) {
        var values = headers.get(Objects.requireNonNull(name, "name cannot be null"));
        return values == null ? OptionalLong.empty() : OptionalLong.of(Long.parseLong(values.getFirst()));
    }

    /**
     * Returns an unmodifiable list of every value of the given header, in order. The list is empty if the header is
     * not present.
     *
     * @param name the header name
     * @return the values of the header
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public List<String> allValues(String name) {
        var values = headers.get(Objects.requireNonNull(name, "name cannot be null"));
        return values == null ? List.of() : values;
    }

    /**
     * Returns an unmodifiable map view of these headers, from each header name to its values.
     *
     * <p>The map orders and compares its keys with {@link String#CASE_INSENSITIVE_ORDER}, and maps every key to a
     * non-empty, unmodifiable list.
     *
     * @return the map of these headers
     */
    public Map<String, List<String>> map() {
        return headers;
    }

    /**
     * Tests these headers for equality with the given object.
     *
     * <p>Two {@code HttpHeaders} are equal if they hold the same names, compared without regard to case, and each
     * name maps to equal value lists. This method satisfies the general contract of {@link Object#equals(Object)}.
     *
     * @param other the object to compare with
     * @return {@code true} if {@code other} is an {@code HttpHeaders} equal to these headers
     */
    @Override
    public boolean equals(Object other) {
        return other instanceof HttpHeaders that && headers.equals(that.headers);
    }

    /**
     * Returns a hash code for these headers.
     *
     * <p>The hash code depends only on the names, without regard to case, and on the value lists, so equal headers
     * have equal hash codes as {@link Object#hashCode()} requires.
     *
     * @return the hash code of these headers
     */
    @Override
    public int hashCode() {
        var hash = 0;
        for (var entry : headers.entrySet()) {
            hash += entry.getKey().toLowerCase(Locale.ROOT).hashCode() ^ entry.getValue().hashCode();
        }
        return hash;
    }

    @Override
    public String toString() {
        return super.toString() + " { " + headers + " }";
    }
}

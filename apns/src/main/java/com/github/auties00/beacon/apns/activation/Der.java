package com.github.auties00.beacon.apns.activation;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * An encoder of ASN.1 values in the Distinguished Encoding Rules (ITU-T X.690).
 *
 * <p>A value is described as a tree of {@link Node}s, created by the static factories of this class and by
 * {@link #sequence()}, and encoded with {@link Node#encode()} into an array of exactly its length. Values that a JDK
 * type already encodes, such as a {@code Name} from {@link javax.security.auth.x500.X500Principal#getEncoded()} or a
 * {@code SubjectPublicKeyInfo} from {@link java.security.PublicKey#getEncoded()}, are included with
 * {@link #raw(byte[])}.
 *
 * <p>Only the types a PKCS#10 certificate request needs are supported. Lengths are always encoded in the definite
 * form (X.690 8.1.3) with the minimum number of octets, as DER requires (X.690 10.1), and identifiers are encoded in
 * a single octet, so tag numbers must be below 31.
 */
final class Der {
    /**
     * The identifier octet of {@code INTEGER} (universal 2).
     */
    private static final int TAG_INTEGER = 0x02;

    /**
     * The identifier octet of {@code BIT STRING} (universal 3).
     */
    private static final int TAG_BIT_STRING = 0x03;

    /**
     * The identifier octet of {@code NULL} (universal 5).
     */
    private static final int TAG_NULL = 0x05;

    /**
     * The identifier octet of {@code OBJECT IDENTIFIER} (universal 6).
     */
    private static final int TAG_OBJECT_IDENTIFIER = 0x06;

    /**
     * The identifier octet of {@code SEQUENCE} and {@code SEQUENCE OF} (universal 16, constructed).
     */
    private static final int TAG_SEQUENCE = 0x30;

    /**
     * The class and constructed bits of the identifier octet of a constructed context-specific value, to be
     * combined with the tag number.
     */
    private static final int TAG_CONTEXT_CONSTRUCTED = 0xA0;

    /**
     * The contents octets of a {@code NULL} value, which has none.
     */
    private static final byte[] EMPTY = new byte[0];

    /**
     * Prevents instantiation.
     *
     * @throws AssertionError always
     */
    private Der() {
        throw new AssertionError("Der is a utility holder and cannot be instantiated");
    }

    /**
     * Returns an {@code INTEGER} node.
     *
     * @param value the value
     * @return the node
     */
    static Node integer(BigInteger value) {
        return new Primitive(TAG_INTEGER, value.toByteArray());
    }

    /**
     * Returns an {@code OBJECT IDENTIFIER} node.
     *
     * @param dotted the object identifier in dotted decimal form, such as {@code "1.2.840.113549.1.1.11"}
     * @return the node
     * @throws IllegalArgumentException if {@code dotted} has fewer than two arcs or an arc that is not a decimal
     *                                 number
     */
    static Node oid(String dotted) {
        return new Primitive(TAG_OBJECT_IDENTIFIER, encodeOid(dotted));
    }

    /**
     * Returns a {@code BIT STRING} node whose bits are all the bits of some octets.
     *
     * <p>The array is not copied.
     *
     * @param bytes the octets
     * @return the node
     */
    static Node bitString(byte[] bytes) {
        return new BitString(bytes);
    }

    /**
     * {@return the {@code NULL} node}
     */
    static Node nullValue() {
        return new Primitive(TAG_NULL, EMPTY);
    }

    /**
     * Returns a node that encodes to the given bytes.
     *
     * <p>The array is not copied.
     *
     * @param der the DER encoding of a complete value, identifier and length octets included
     * @return the node
     */
    static Node raw(byte[] der) {
        return new Raw(der);
    }

    /**
     * Returns a constructed context-specific node.
     *
     * <p>With one child the node is an {@code EXPLICIT} tag of that child. With no or several children it is the
     * {@code IMPLICIT} tag of a {@code SEQUENCE} or {@code SET} of them, such as the empty {@code [0]} attributes of a
     * PKCS#10 certificate request. The children of an implicit {@code SET OF} must already be in DER order.
     *
     * @param tagNumber the tag number, from {@code 0} to {@code 30}
     * @param children  the children, in order
     * @return the node
     * @throws NullPointerException if {@code children} or any of its elements is {@code null}
     */
    static Node contextSpecific(int tagNumber, Node... children) {
        return new Constructed(TAG_CONTEXT_CONSTRUCTED | tagNumber, List.of(children));
    }

    /**
     * {@return a new builder of a {@code SEQUENCE} node}
     */
    static SequenceBuilder sequence() {
        return new SequenceBuilder();
    }

    /**
     * An ASN.1 value that can be DER encoded.
     *
     * <p>A node reports the length of its encoding before writing it, so that a whole tree can be encoded into one array
     * allocated to its exact length.
     */
    sealed interface Node permits Primitive, BitString, Constructed, Raw {
        /**
         * {@return the length in bytes of the encoding of this node}
         */
        int encodedLength();

        /**
         * Writes the encoding of this node into an array.
         *
         * @param out    the array; it must have at least {@link #encodedLength()} bytes from {@code offset}
         * @param offset the index of the first byte to write
         * @return the index after the last byte written
         */
        int writeTo(byte[] out, int offset);

        /**
         * {@return a new array holding the encoding of this node}
         *
         * @implSpec The default implementation allocates an array of {@link #encodedLength()} bytes and fills it
         * with {@link #writeTo(byte[], int)}.
         */
        default byte[] encode() {
            var out = new byte[encodedLength()];
            writeTo(out, 0);
            return out;
        }
    }

    /**
     * A primitive node.
     *
     * @param tag   the identifier octet
     * @param value the contents octets
     */
    record Primitive(int tag, byte[] value) implements Node {
        @Override
        public int encodedLength() {
            return 1 + lengthOfLength(value.length) + value.length;
        }

        @Override
        public int writeTo(byte[] out, int offset) {
            out[offset++] = (byte) tag;
            offset = writeLength(out, offset, value.length);
            return append(out, offset, value);
        }
    }

    /**
     * A node with a precomputed encoding.
     *
     * @param der the encoding, identifier and length octets included
     */
    record Raw(byte[] der) implements Node {
        @Override
        public int encodedLength() {
            return der.length;
        }

        @Override
        public int writeTo(byte[] out, int offset) {
            return append(out, offset, der);
        }
    }

    /**
     * A {@code BIT STRING} node whose bits are all the bits of some octets.
     *
     * <p>Its contents octets are the initial octet {@code 0x00}, which states that no bits of the last octet are unused
     * (X.690 8.6.2), followed by the octets.
     *
     * @param bytes the octets
     */
    record BitString(byte[] bytes) implements Node {
        @Override
        public int encodedLength() {
            var content = bytes.length + 1;
            return 1 + lengthOfLength(content) + content;
        }

        @Override
        public int writeTo(byte[] out, int offset) {
            out[offset++] = (byte) TAG_BIT_STRING;
            offset = writeLength(out, offset, bytes.length + 1);
            out[offset++] = 0x00;
            return append(out, offset, bytes);
        }
    }

    /**
     * A constructed node.
     */
    static final class Constructed implements Node {
        /**
         * The identifier octet.
         */
        private final int tag;

        /**
         * The children, in order.
         */
        private final List<Node> children;

        /**
         * Creates a constructed node.
         *
         * @param tag      the identifier octet
         * @param children the children, in order; the list is not copied
         */
        Constructed(int tag, List<Node> children) {
            this.tag = tag;
            this.children = children;
        }

        /**
         * {@return the length of the contents octets, the sum of the encoded lengths of the children}
         */
        private int contentLength() {
            var total = 0;
            for (var child : children) {
                total += child.encodedLength();
            }
            return total;
        }

        @Override
        public int encodedLength() {
            var content = contentLength();
            return 1 + lengthOfLength(content) + content;
        }

        @Override
        public int writeTo(byte[] out, int offset) {
            out[offset++] = (byte) tag;
            offset = writeLength(out, offset, contentLength());
            for (var child : children) {
                offset = child.writeTo(out, offset);
            }
            return offset;
        }
    }

    /**
     * A builder of a {@code SEQUENCE} node.
     */
    static final class SequenceBuilder {
        /**
         * The children added so far, in order.
         */
        private final List<Node> children = new ArrayList<>();

        /**
         * Creates an empty builder.
         */
        private SequenceBuilder() {
        }

        /**
         * Appends a child to the sequence.
         *
         * @param node the child
         * @return this builder
         * @throws NullPointerException if {@code node} is {@code null}
         */
        SequenceBuilder add(Node node) {
            children.add(Objects.requireNonNull(node, "node cannot be null"));
            return this;
        }

        /**
         * {@return a {@code SEQUENCE} node of the children added so far}
         */
        Node build() {
            return new Constructed(TAG_SEQUENCE, List.copyOf(children));
        }

        /**
         * {@return a new array holding the encoding of a {@code SEQUENCE} node of the children added so far}
         */
        byte[] encode() {
            return build().encode();
        }
    }

    /**
     * Copies an array into another.
     *
     * @param destination the array written to
     * @param offset      the index of the first byte to write
     * @param source      the array to copy
     * @return the index after the last byte written
     */
    private static int append(byte[] destination, int offset, byte[] source) {
        System.arraycopy(source, 0, destination, offset, source.length);
        return offset + source.length;
    }

    /**
     * Returns the number of length octets of a value.
     *
     * @param length the length of the contents octets, not negative
     * @return the number of length octets, from 1 to 5
     */
    private static int lengthOfLength(int length) {
        if (length < 0x80) {
            return 1;
        }
        return 1 + (Integer.SIZE - Integer.numberOfLeadingZeros(length) + 7) / 8;
    }

    /**
     * Writes the length octets of a value.
     *
     * <p>A length below 128 is a single octet (X.690 8.1.3.4); a longer one is an octet {@code 0x80 | n} followed by
     * the {@code n} big-endian octets of the length (X.690 8.1.3.5).
     *
     * @param out    the array written to
     * @param offset the index of the first byte to write
     * @param length the length of the contents octets, not negative
     * @return the index after the last byte written
     */
    private static int writeLength(byte[] out, int offset, int length) {
        if (length < 0x80) {
            out[offset++] = (byte) length;
            return offset;
        }
        var sizeBytes = (Integer.SIZE - Integer.numberOfLeadingZeros(length) + 7) / 8;
        out[offset++] = (byte) (0x80 | sizeBytes);
        for (var i = sizeBytes - 1; i >= 0; i--) {
            out[offset++] = (byte) (length >>> (8 * i));
        }
        return offset;
    }

    /**
     * Returns the contents octets of an {@code OBJECT IDENTIFIER}.
     *
     * <p>The first two arcs {@code x.y} are encoded as the single subidentifier {@code 40 * x + y}; every subidentifier
     * is encoded in base 128, most significant group first, with bit 8 set on every octet but the last (X.690 8.19).
     *
     * @param dotted the object identifier in dotted decimal form
     * @return the contents octets
     * @throws IllegalArgumentException if {@code dotted} has fewer than two arcs or an arc that is not a decimal
     *                                 number
     */
    private static byte[] encodeOid(String dotted) {
        var firstDot = dotted.indexOf('.');
        if (firstDot < 0) {
            throw new IllegalArgumentException("OID must have at least two arcs: " + dotted);
        }
        var secondDot = dotted.indexOf('.', firstDot + 1);
        var firstArcEnd = secondDot < 0 ? dotted.length() : secondDot;
        var combined = 40L * Long.parseLong(dotted, 0, firstDot, 10)
                + Long.parseLong(dotted, firstDot + 1, firstArcEnd, 10);

        var length = base128Length(combined);
        for (var start = firstArcEnd; start < dotted.length(); ) {
            var end = dotted.indexOf('.', start + 1);
            if (end < 0) {
                end = dotted.length();
            }
            length += base128Length(Long.parseLong(dotted, start + 1, end, 10));
            start = end;
        }

        var body = new byte[length];
        var offset = writeBase128(body, 0, combined);
        for (var start = firstArcEnd; start < dotted.length(); ) {
            var end = dotted.indexOf('.', start + 1);
            if (end < 0) {
                end = dotted.length();
            }
            offset = writeBase128(body, offset, Long.parseLong(dotted, start + 1, end, 10));
            start = end;
        }
        return body;
    }

    /**
     * Returns the number of octets of a subidentifier in base 128.
     *
     * @param value the subidentifier, not negative
     * @return the number of octets, at least 1
     */
    private static int base128Length(long value) {
        var length = 1;
        for (var remaining = value >>> 7; remaining > 0; remaining >>>= 7) {
            length++;
        }
        return length;
    }

    /**
     * Writes a subidentifier in base 128, with bit 8 set on every octet but the last.
     *
     * @param out    the array written to
     * @param offset the index of the first byte to write
     * @param value  the subidentifier, not negative
     * @return the index after the last byte written
     */
    private static int writeBase128(byte[] out, int offset, long value) {
        for (var i = base128Length(value) - 1; i >= 0; i--) {
            var octet = (int) ((value >>> (7 * i)) & 0x7F);
            out[offset++] = (byte) (i == 0 ? octet : octet | 0x80);
        }
        return offset;
    }
}

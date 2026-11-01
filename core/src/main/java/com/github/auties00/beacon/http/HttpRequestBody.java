package com.github.auties00.beacon.http;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Objects;

/**
 * The body of an {@link HttpRequest}, an input stream that yields exactly its declared length.
 *
 * <p>An {@code HttpRequestBody} is obtained from {@link HttpRequest#body()} and reads its bytes from an underlying
 * source stream. When its {@linkplain #contentLength() content length} is zero or positive, the body ends after that
 * many bytes even if the source holds more, and a read that finds the source exhausted before then throws an
 * {@link EOFException}; so a client that sends the declared length as the {@code Content-Length} header never writes
 * a body that disagrees with it. When the content length is negative, the length is unknown and the body yields the
 * source as it is.
 *
 * <p>Closing the body closes its source. A body does not support {@link #mark(int)} and {@link #reset()}, and is not
 * safe for use by multiple concurrent threads.
 */
public final class HttpRequestBody extends FilterInputStream {
    /**
     * The declared length in bytes, or a negative value if unknown.
     */
    private final long contentLength;

    /**
     * The number of bytes still to be read; meaningful only when {@link #contentLength} is not negative.
     */
    private long remaining;

    /**
     * The array of which this body is a region, or {@code null} if this body is read from an arbitrary stream.
     */
    private final byte[] array;

    /**
     * The offset of this body within {@link #array}.
     */
    private final int offset;

    /**
     * Creates a body that reads from the given source stream.
     *
     * @param source        the source stream, which the body takes ownership of and closes when it is closed
     * @param contentLength the number of bytes the body yields, zero for an empty body, or a negative value if it is
     *                      unknown
     * @throws NullPointerException if {@code source} is {@code null}
     */
    public HttpRequestBody(InputStream source, long contentLength) {
        super(Objects.requireNonNull(source, "source cannot be null"));
        this.contentLength = contentLength;
        this.remaining = contentLength;
        this.array = null;
        this.offset = 0;
    }

    /**
     * Creates a body over the given region of the given array, which the caller has already bounds-checked.
     *
     * @param array  the array, which is not copied
     * @param offset the offset of the first byte of the body within {@code array}
     * @param length the length of the body in bytes
     */
    HttpRequestBody(byte[] array, int offset, int length) {
        super(new ByteArrayInputStream(array, offset, length));
        this.contentLength = length;
        this.remaining = length;
        this.array = array;
        this.offset = offset;
    }

    /**
     * Reads the remaining bytes of this body and writes them to the given output stream, in the order they are read.
     *
     * <p>When the content length is known, at most the remaining declared bytes are transferred, and an
     * {@link EOFException} is thrown if the source ends before them. On return this body is at its end. This method
     * does not close either stream; if an I/O error occurs, either stream may be left in an inconsistent state.
     *
     * @implNote
     * A body over an array, as obtained from a request built with {@link HttpRequest.Builder#POST(byte[])}, writes
     * its remaining region with a single {@link OutputStream#write(byte[], int, int)} call on the array itself,
     * without an intermediate buffer.
     *
     * @param out the output stream to write to
     * @return the number of bytes transferred
     * @throws NullPointerException if {@code out} is {@code null}
     * @throws EOFException         if the content length is known and the source ends before it
     * @throws IOException          if an I/O error occurs when reading or writing
     */
    @Override
    public long transferTo(OutputStream out) throws IOException {
        Objects.requireNonNull(out, "out cannot be null");
        if (array == null) {
            return contentLength < 0 ? in.transferTo(out) : super.transferTo(out);
        }
        var count = (int) remaining;
        out.write(array, offset + (int) (contentLength - remaining), count);
        remaining = 0;
        return count;
    }

    /**
     * Reads all remaining bytes of this body.
     *
     * <p>When the content length is known, at most the remaining declared bytes are returned, and an
     * {@link EOFException} is thrown if the source ends before them. On return this body is at its end.
     *
     * @implNote
     * A body over an array copies its remaining region with a single array copy.
     *
     * @return a byte array containing the remaining bytes of this body
     * @throws EOFException     if the content length is known and the source ends before it
     * @throws IOException      if an I/O error occurs
     * @throws OutOfMemoryError if the remaining bytes do not fit in an array
     */
    @Override
    public byte[] readAllBytes() throws IOException {
        if (array == null) {
            return super.readAllBytes();
        }
        var start = offset + (int) (contentLength - remaining);
        remaining = 0;
        return Arrays.copyOfRange(array, start, offset + (int) contentLength);
    }

    /**
     * Returns the number of bytes this body yields in total, as declared when it was created.
     *
     * @return the length of this body, zero if it is empty, or a negative value if it is unknown
     */
    public long contentLength() {
        return contentLength;
    }

    /**
     * Reads the next byte of this body.
     *
     * @return the next byte, as an {@code int} in the range {@code 0} to {@code 255}, or {@code -1} if the end of the
     *         body has been reached, which is after the declared number of bytes when the content length is known
     * @throws EOFException if the content length is known and the source ends before it
     * @throws IOException  if an I/O error occurs
     */
    @Override
    public int read() throws IOException {
        if (contentLength < 0) {
            return in.read();
        }
        if (remaining == 0) {
            return -1;
        }
        var value = in.read();
        if (value < 0) {
            throw truncated();
        }
        remaining--;
        return value;
    }

    /**
     * Reads up to {@code length} bytes of this body into the given array, blocking until at least one byte is
     * available.
     *
     * <p>When the content length is known, at most the remaining declared bytes are read. If {@code length} is zero,
     * no bytes are read and {@code 0} is returned.
     *
     * @param buffer the array into which the bytes are read
     * @param offset the offset within {@code buffer} at which the first byte is written
     * @param length the maximum number of bytes to read
     * @return the number of bytes read, or {@code -1} if the end of the body has been reached
     * @throws NullPointerException      if {@code buffer} is {@code null}
     * @throws IndexOutOfBoundsException if {@code offset} or {@code length} is negative, or if
     *                                   {@code offset + length} is greater than {@code buffer.length}
     * @throws EOFException              if the content length is known and the source ends before it
     * @throws IOException               if an I/O error occurs
     */
    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        Objects.checkFromIndexSize(offset, length, buffer.length);
        if (contentLength < 0) {
            return in.read(buffer, offset, length);
        }
        if (length == 0) {
            return 0;
        }
        if (remaining == 0) {
            return -1;
        }
        var read = in.read(buffer, offset, (int) Math.min(length, remaining));
        if (read < 0) {
            throw truncated();
        }
        remaining -= read;
        return read;
    }

    /**
     * Skips over and discards up to {@code n} bytes of this body.
     *
     * <p>When the content length is known, at most the remaining declared bytes are skipped and a negative
     * {@code n} skips none. The source ending early is not detected by this method, but by the next read.
     *
     * @param n the number of bytes to skip
     * @return the number of bytes actually skipped
     * @throws IOException if the source cannot skip or an I/O error occurs
     */
    @Override
    public long skip(long n) throws IOException {
        if (contentLength < 0) {
            return in.skip(n);
        }
        var skipped = in.skip(Math.min(Math.max(n, 0), remaining));
        remaining -= skipped;
        return skipped;
    }

    /**
     * Returns an estimate of the number of bytes that can be read from this body without blocking, which never
     * exceeds the remaining declared bytes when the content length is known.
     *
     * @return an estimate of the number of bytes that can be read without blocking
     * @throws IOException if an I/O error occurs
     */
    @Override
    public int available() throws IOException {
        var available = in.available();
        return contentLength < 0 ? available : (int) Math.min(available, remaining);
    }

    /**
     * {@return {@code false}, since a body does not support {@link #mark(int)} and {@link #reset()}}
     */
    @Override
    public boolean markSupported() {
        return false;
    }

    /**
     * Does nothing, since a body does not support marking.
     *
     * @param readLimit ignored
     */
    @Override
    public void mark(int readLimit) {
    }

    /**
     * Throws an {@link IOException}, since a body does not support marking.
     *
     * @throws IOException always
     */
    @Override
    public void reset() throws IOException {
        throw new IOException("mark and reset are not supported");
    }

    /**
     * Creates the exception thrown when the source ends before the declared length has been read.
     *
     * @return the exception, whose message gives the number of bytes read and the declared length
     */
    private EOFException truncated() {
        return new EOFException("The request body ended after " + (contentLength - remaining) + " of "
                + contentLength + " bytes");
    }
}

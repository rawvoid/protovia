/*
 * Copyright 2026 Rawvoid(https://github.com/rawvoid)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.rawvoid.protovia.json.io;

import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.ProtoLimits;
import io.github.rawvoid.protovia.json.JsonOptions;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;

/**
 * Low-level UTF-8 Proto3 JSON writer. Not thread-safe.
 *
 * <p>Enforces configured {@link ProtoLimits} ({@code maxMessageSize} and {@code maxDepth}) while
 * emitting RFC 8259 JSON with optional pretty-printing (2 spaces per nesting level, {@code ": "}
 * after colons, {@code '\n'} line endings, and compact {@code {}} / {@code []} for empty
 * containers).
 *
 * @author Rawvoid
 */
public final class JsonWriter {

    private static final int INITIAL_BUF_CAPACITY = 256;
    private static final int INITIAL_STACK_CAPACITY = 16;
    private static final int MAX_ARRAY_SIZE = Integer.MAX_VALUE - 8;

    private static final byte STATE_OBJECT_EMPTY = 1;
    private static final byte STATE_OBJECT_VALUE = 2;
    private static final byte STATE_OBJECT_NONEMPTY = 3;
    private static final byte STATE_ARRAY_EMPTY = 4;
    private static final byte STATE_ARRAY_NONEMPTY = 5;

    private static final byte[] TRUE_BYTES = "true".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] FALSE_BYTES = "false".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] NULL_BYTES = "null".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] QUOTED_NAN = "\"NaN\"".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] QUOTED_INFINITY = "\"Infinity\"".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] QUOTED_NEG_INFINITY = "\"-Infinity\"".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] KEY_TRUE_COLON = "\"true\":".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] KEY_FALSE_COLON = "\"false\":".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] KEY_AT_TYPE_COLON = "\"@type\":".getBytes(StandardCharsets.US_ASCII);

    private static final byte[] INDENT_SPACES = new byte[64];

    static {
        Arrays.fill(INDENT_SPACES, (byte) ' ');
    }

    private final JsonOptions options;
    private final int maxMessageSize;
    private final int maxDepth;
    private final boolean prettyPrint;

    private byte[] buf;
    private int pos;
    private byte[] stack;
    private int depth;
    private boolean rootWritten;
    private String pendingAnyTypeUrl;

    private JsonWriter(JsonOptions options) {
        this.options = options;
        ProtoLimits limits = options.limits();
        this.maxMessageSize = limits.maxMessageSize();
        this.maxDepth = limits.maxDepth();
        this.prettyPrint = options.prettyPrint();
        this.buf = new byte[Math.min(INITIAL_BUF_CAPACITY, maxMessageSize)];
        this.stack = new byte[Math.min(INITIAL_STACK_CAPACITY, maxDepth)];
    }

    /**
     * Creates a writer with {@link JsonOptions#DEFAULT}.
     *
     * @return new writer
     */
    public static JsonWriter of() {
        return new JsonWriter(JsonOptions.DEFAULT);
    }

    /**
     * Creates a writer with explicit {@code options}.
     *
     * @param options non-null JSON options
     * @return new writer
     */
    public static JsonWriter of(JsonOptions options) {
        Objects.requireNonNull(options, "options");
        return new JsonWriter(options);
    }

    /**
     * @return non-null options configured on this writer
     */
    public JsonOptions options() {
        return options;
    }

    /**
     * @return current container nesting depth ({@code 0} at root)
     */
    public int depth() {
        return depth;
    }

    /**
     * @return number of UTF-8 bytes written so far
     */
    public int size() {
        return pos;
    }

    // ---- Structure ----

    /**
     * Begins a JSON object (<code>'{'</code>).
     */
    public void beginObject() {
        checkValuePosition();
        if (depth >= maxDepth) {
            throw ProtoException.limitExceeded(
                "JSON nesting depth exceeds max depth " + maxDepth + " at byte " + pos);
        }
        String anyTypeUrl = this.pendingAnyTypeUrl;
        this.pendingAnyTypeUrl = null;

        writeArrayPrefixIfNeeded();
        finishValue();
        ensureCapacity(1);
        buf[pos++] = '{';
        pushContainer(STATE_OBJECT_EMPTY);

        if (anyTypeUrl != null) {
            writeRawFieldName(KEY_AT_TYPE_COLON);
            writeString(anyTypeUrl);
        }
    }

    /**
     * Ends the current JSON object (<code>'}'</code>). Empty objects always emit {@code {}}.
     */
    public void endObject() {
        if (pendingAnyTypeUrl != null) {
            throw new IllegalStateException("pending Any object was not started before endObject");
        }
        if (depth == 0) {
            throw new IllegalStateException("not inside a JSON object");
        }
        byte state = stack[depth - 1];
        if (state == STATE_OBJECT_EMPTY) {
            ensureCapacity(1);
            buf[pos++] = '}';
            depth--;
        } else if (state == STATE_OBJECT_NONEMPTY) {
            if (prettyPrint) {
                writeNewlineAndIndent(depth - 1);
            }
            ensureCapacity(1);
            buf[pos++] = '}';
            depth--;
        } else {
            throw new IllegalStateException("cannot call endObject in current state");
        }
    }

    /**
     * Begins a JSON array ({@code '['}).
     */
    public void beginArray() {
        checkNoPendingAnyForNonObject();
        checkValuePosition();
        if (depth >= maxDepth) {
            throw ProtoException.limitExceeded(
                "JSON nesting depth exceeds max depth " + maxDepth + " at byte " + pos);
        }
        writeArrayPrefixIfNeeded();
        finishValue();
        ensureCapacity(1);
        buf[pos++] = '[';
        pushContainer(STATE_ARRAY_EMPTY);
    }

    /**
     * Ends the current JSON array ({@code ']'}). Empty arrays always emit {@code []}.
     */
    public void endArray() {
        if (pendingAnyTypeUrl != null) {
            throw new IllegalStateException("pending Any object was not started before endArray");
        }
        if (depth == 0) {
            throw new IllegalStateException("not inside a JSON array");
        }
        byte state = stack[depth - 1];
        if (state == STATE_ARRAY_EMPTY) {
            ensureCapacity(1);
            buf[pos++] = ']';
            depth--;
        } else if (state == STATE_ARRAY_NONEMPTY) {
            if (prettyPrint) {
                writeNewlineAndIndent(depth - 1);
            }
            ensureCapacity(1);
            buf[pos++] = ']';
            depth--;
        } else {
            throw new IllegalStateException("cannot call endArray in current state");
        }
    }

    // ---- Field names ----

    /**
     * Writes an escaped object field name followed by {@code ':'} (and a space when pretty-printing).
     *
     * @param name non-null field name
     */
    public void writeFieldName(String name) {
        Objects.requireNonNull(name, "name");
        beforeFieldName();
        writeQuotedString(name);
        writeColon();
        stack[depth - 1] = STATE_OBJECT_VALUE;
    }

    /**
     * Writes a pre-encoded UTF-8 field name and colon ({@code "\"name\":"}) without trailing space,
     * appending a space when pretty-printing.
     *
     * @param encodedKeyColon pre-encoded {@code "\"name\":"} UTF-8 bytes
     * @implNote Generated-code SPI; callers must supply valid pre-encoded {@code "\"name\":"}
     *     UTF-8 bytes with no trailing whitespace.
     */
    public void writeRawFieldName(byte[] encodedKeyColon) {
        Objects.requireNonNull(encodedKeyColon, "encodedKeyColon");
        beforeFieldName();
        long needed = (long) encodedKeyColon.length + (prettyPrint ? 1L : 0L);
        ensureCapacityLong(needed);
        System.arraycopy(encodedKeyColon, 0, buf, pos, encodedKeyColon.length);
        pos += encodedKeyColon.length;
        if (prettyPrint) {
            buf[pos++] = ' ';
        }
        stack[depth - 1] = STATE_OBJECT_VALUE;
    }

    /**
     * Writes a signed 32-bit integer map key formatted as a quoted decimal string followed by
     * {@code ':'}.
     *
     * @param key signed 32-bit map key
     */
    public void writeFieldNameInt32(int key) {
        beforeFieldName();
        int len = JsonNumbers.int32Length(key);
        ensureCapacity(len + (prettyPrint ? 4 : 3));
        buf[pos++] = '"';
        pos = JsonNumbers.writeInt32(key, buf, pos);
        buf[pos++] = '"';
        buf[pos++] = ':';
        if (prettyPrint) {
            buf[pos++] = ' ';
        }
        stack[depth - 1] = STATE_OBJECT_VALUE;
    }

    /**
     * Writes an unsigned 32-bit integer map key formatted as a quoted decimal string followed by
     * {@code ':'}.
     *
     * @param key unsigned 32-bit map key
     */
    public void writeFieldNameUInt32(int key) {
        beforeFieldName();
        int len = JsonNumbers.uint32Length(key);
        ensureCapacity(len + (prettyPrint ? 4 : 3));
        buf[pos++] = '"';
        pos = JsonNumbers.writeUInt32(key, buf, pos);
        buf[pos++] = '"';
        buf[pos++] = ':';
        if (prettyPrint) {
            buf[pos++] = ' ';
        }
        stack[depth - 1] = STATE_OBJECT_VALUE;
    }

    /**
     * Writes a signed 64-bit integer map key formatted as a quoted decimal string followed by
     * {@code ':'}.
     *
     * @param key signed 64-bit map key
     */
    public void writeFieldNameInt64(long key) {
        beforeFieldName();
        int len = JsonNumbers.int64Length(key);
        ensureCapacity(len + (prettyPrint ? 4 : 3));
        buf[pos++] = '"';
        pos = JsonNumbers.writeInt64(key, buf, pos);
        buf[pos++] = '"';
        buf[pos++] = ':';
        if (prettyPrint) {
            buf[pos++] = ' ';
        }
        stack[depth - 1] = STATE_OBJECT_VALUE;
    }

    /**
     * Writes an unsigned 64-bit integer map key formatted as a quoted decimal string followed by
     * {@code ':'}.
     *
     * @param key unsigned 64-bit map key
     */
    public void writeFieldNameUInt64(long key) {
        beforeFieldName();
        int len = JsonNumbers.uint64Length(key);
        ensureCapacity(len + (prettyPrint ? 4 : 3));
        buf[pos++] = '"';
        pos = JsonNumbers.writeUInt64(key, buf, pos);
        buf[pos++] = '"';
        buf[pos++] = ':';
        if (prettyPrint) {
            buf[pos++] = ' ';
        }
        stack[depth - 1] = STATE_OBJECT_VALUE;
    }

    /**
     * Writes a boolean map key ({@code "true":} or {@code "false":}).
     *
     * @param key boolean map key
     */
    public void writeFieldNameBool(boolean key) {
        writeRawFieldName(key ? KEY_TRUE_COLON : KEY_FALSE_COLON);
    }

    // ---- Scalar values ----

    /**
     * Writes a signed 32-bit integer as an unquoted JSON number.
     *
     * @param value integer value
     */
    public void writeInt32(int value) {
        beforeScalarValue();
        int len = JsonNumbers.int32Length(value);
        ensureCapacity(len);
        pos = JsonNumbers.writeInt32(value, buf, pos);
        finishValue();
    }

    /**
     * Writes an unsigned 32-bit integer as an unquoted JSON number.
     *
     * @param value unsigned 32-bit integer value
     */
    public void writeUInt32(int value) {
        beforeScalarValue();
        int len = JsonNumbers.uint32Length(value);
        ensureCapacity(len);
        pos = JsonNumbers.writeUInt32(value, buf, pos);
        finishValue();
    }

    /**
     * Writes a signed 64-bit integer as a quoted decimal JSON string per Proto3 JSON mapping.
     *
     * @param value signed 64-bit integer value
     */
    public void writeInt64(long value) {
        beforeScalarValue();
        int len = JsonNumbers.int64Length(value);
        ensureCapacity(len + 2);
        buf[pos++] = '"';
        pos = JsonNumbers.writeInt64(value, buf, pos);
        buf[pos++] = '"';
        finishValue();
    }

    /**
     * Writes an unsigned 64-bit integer as a quoted decimal JSON string per Proto3 JSON mapping.
     *
     * @param value unsigned 64-bit integer value
     */
    public void writeUInt64(long value) {
        beforeScalarValue();
        int len = JsonNumbers.uint64Length(value);
        ensureCapacity(len + 2);
        buf[pos++] = '"';
        pos = JsonNumbers.writeUInt64(value, buf, pos);
        buf[pos++] = '"';
        finishValue();
    }

    /**
     * Writes a 32-bit floating-point value as a JSON number, or as {@code "NaN"},
     * {@code "Infinity"}, or {@code "-Infinity"} when non-finite. Preserves {@code -0.0f}.
     *
     * @param value float value
     */
    public void writeFloat(float value) {
        beforeScalarValue();
        if (Float.isNaN(value)) {
            writeAsciiLiteral(QUOTED_NAN);
        } else if (value == Float.POSITIVE_INFINITY) {
            writeAsciiLiteral(QUOTED_INFINITY);
        } else if (value == Float.NEGATIVE_INFINITY) {
            writeAsciiLiteral(QUOTED_NEG_INFINITY);
        } else {
            writeAsciiString(Float.toString(value));
        }
        finishValue();
    }

    /**
     * Writes a 64-bit floating-point value as a JSON number, or as {@code "NaN"},
     * {@code "Infinity"}, or {@code "-Infinity"} when non-finite. Preserves {@code -0.0d}.
     *
     * @param value double value
     */
    public void writeDouble(double value) {
        beforeScalarValue();
        if (Double.isNaN(value)) {
            writeAsciiLiteral(QUOTED_NAN);
        } else if (value == Double.POSITIVE_INFINITY) {
            writeAsciiLiteral(QUOTED_INFINITY);
        } else if (value == Double.NEGATIVE_INFINITY) {
            writeAsciiLiteral(QUOTED_NEG_INFINITY);
        } else {
            writeAsciiString(Double.toString(value));
        }
        finishValue();
    }

    /**
     * Writes a JSON boolean literal ({@code true} or {@code false}).
     *
     * @param value boolean value
     */
    public void writeBool(boolean value) {
        beforeScalarValue();
        writeAsciiLiteral(value ? TRUE_BYTES : FALSE_BYTES);
        finishValue();
    }

    /**
     * Writes a quoted, RFC 8259-escaped UTF-8 JSON string, rejecting unpaired UTF-16 surrogates
     * with {@link ProtoException.Kind#ENCODE_ERROR}.
     *
     * @param value non-null string value
     */
    public void writeString(String value) {
        Objects.requireNonNull(value, "value");
        beforeScalarValue();
        writeQuotedString(value);
        finishValue();
    }

    /**
     * Writes {@code value} encoded as a quoted standard Base64 string with {@code '='} padding.
     *
     * @param value non-null byte array
     */
    public void writeBytes(byte[] value) {
        Objects.requireNonNull(value, "value");
        writeBytes(value, 0, value.length);
    }

    /**
     * Writes {@code value[offset..offset+length)} encoded as a quoted standard Base64 string with
     * {@code '='} padding.
     *
     * @param value  non-null byte array
     * @param offset start offset
     * @param length byte count
     */
    public void writeBytes(byte[] value, int offset, int length) {
        Objects.requireNonNull(value, "value");
        Objects.checkFromIndexSize(offset, length, value.length);
        beforeScalarValue();
        long encodedLen = JsonBase64.encodedLength(length) + 2L;
        ensureCapacityLong(encodedLen);
        buf[pos++] = '"';
        pos = JsonBase64.encode(value, offset, length, buf, pos);
        buf[pos++] = '"';
        finishValue();
    }

    /**
     * Writes the remaining bytes {@code [value.position(), value.limit())} encoded as a quoted
     * standard Base64 string with {@code '='} padding, without mutating {@code value}'s position
     * or limit.
     *
     * @param value non-null byte buffer
     */
    public void writeBytes(ByteBuffer value) {
        Objects.requireNonNull(value, "value");
        beforeScalarValue();
        long encodedLen = JsonBase64.encodedLength(value.remaining()) + 2L;
        ensureCapacityLong(encodedLen);
        buf[pos++] = '"';
        pos = JsonBase64.encode(value, buf, pos);
        buf[pos++] = '"';
        finishValue();
    }

    /**
     * Writes the JSON {@code null} literal.
     */
    public void writeNull() {
        beforeScalarValue();
        writeAsciiLiteral(NULL_BYTES);
        finishValue();
    }

    /**
     * Writes a pre-encoded quoted ASCII JSON string token verbatim (for example pre-encoded enum
     * names, RFC 3339 timestamps, or Proto3 durations).
     *
     * @param quotedBytes non-null pre-encoded quoted ASCII bytes
     * @implNote Generated-code and well-known-type SPI; callers must supply already-quoted,
     *     escape-free ASCII bytes.
     */
    public void writeRawQuotedAscii(byte[] quotedBytes) {
        Objects.requireNonNull(quotedBytes, "quotedBytes");
        beforeScalarValue();
        ensureCapacity(quotedBytes.length);
        System.arraycopy(quotedBytes, 0, buf, pos, quotedBytes.length);
        pos += quotedBytes.length;
        finishValue();
    }

    // ---- Any inline SPI ----

    /**
     * Arms one-shot injection of {@code "@type":"<typeUrl>"} as the first field of the immediate
     * next {@link #beginObject()} call.
     *
     * @param typeUrl non-null {@code google.protobuf.Any} type URL
     * @implNote SPI for {@code AnyJsonCodec} inline encoding of regular messages.
     */
    public void beginAnyObject(String typeUrl) {
        Objects.requireNonNull(typeUrl, "typeUrl");
        if (pendingAnyTypeUrl != null) {
            throw new IllegalStateException("previous beginAnyObject was not consumed");
        }
        checkValuePosition();
        this.pendingAnyTypeUrl = typeUrl;
    }

    /**
     * Verifies that the preceding {@link #beginAnyObject(String)} was consumed by a delegate
     * codec's {@link #beginObject()} call.
     *
     * @implNote SPI for {@code AnyJsonCodec} inline encoding of regular messages.
     */
    public void endAnyObject() {
        if (pendingAnyTypeUrl != null) {
            pendingAnyTypeUrl = null;
            throw ProtoException.encodeError("Any delegate codec did not write a JSON object");
        }
    }

    // ---- Output ----

    /**
     * Returns an exact copy of the encoded UTF-8 JSON bytes.
     *
     * @return encoded UTF-8 bytes
     */
    public byte[] toUtf8Bytes() {
        ensureFinished();
        return pos == 0 ? JsonStrings.EMPTY_BYTES : Arrays.copyOf(buf, pos);
    }

    /**
     * Returns the encoded JSON text as a {@link String}.
     *
     * @return JSON string
     */
    public String toJsonString() {
        ensureFinished();
        return pos == 0 ? "" : new String(buf, 0, pos, StandardCharsets.UTF_8);
    }

    /**
     * Writes the encoded UTF-8 JSON bytes directly to {@code out}.
     *
     * @param out non-null output stream
     * @throws IOException if writing to {@code out} fails
     */
    public void writeTo(OutputStream out) throws IOException {
        Objects.requireNonNull(out, "out");
        ensureFinished();
        if (pos > 0) {
            out.write(buf, 0, pos);
        }
    }

    // ---- Internal state & buffer management ----

    private void ensureFinished() {
        if (depth != 0) {
            throw new IllegalStateException("unclosed JSON container(s), depth=" + depth);
        }
        if (pendingAnyTypeUrl != null) {
            throw new IllegalStateException("pending Any object was not written");
        }
    }

    private void checkNoPendingAnyForNonObject() {
        if (pendingAnyTypeUrl != null) {
            pendingAnyTypeUrl = null;
            throw ProtoException.encodeError("Any delegate codec did not write a JSON object");
        }
    }

    private void checkValuePosition() {
        if (depth == 0) {
            if (rootWritten) {
                throw new IllegalStateException("root JSON value already written");
            }
            return;
        }
        byte state = stack[depth - 1];
        if (state == STATE_OBJECT_EMPTY || state == STATE_OBJECT_NONEMPTY) {
            throw new IllegalStateException("expected field name before value in JSON object");
        }
    }

    private void beforeScalarValue() {
        checkNoPendingAnyForNonObject();
        checkValuePosition();
        writeArrayPrefixIfNeeded();
    }

    private void writeArrayPrefixIfNeeded() {
        if (depth == 0) {
            return;
        }
        byte state = stack[depth - 1];
        if (state == STATE_ARRAY_EMPTY) {
            if (prettyPrint) {
                writeNewlineAndIndent(depth);
            }
        } else if (state == STATE_ARRAY_NONEMPTY) {
            ensureCapacity(1);
            buf[pos++] = ',';
            if (prettyPrint) {
                writeNewlineAndIndent(depth);
            }
        }
    }

    private void finishValue() {
        if (depth == 0) {
            rootWritten = true;
            return;
        }
        byte state = stack[depth - 1];
        if (state == STATE_OBJECT_VALUE) {
            stack[depth - 1] = STATE_OBJECT_NONEMPTY;
        } else if (state == STATE_ARRAY_EMPTY) {
            stack[depth - 1] = STATE_ARRAY_NONEMPTY;
        }
    }

    private void beforeFieldName() {
        if (pendingAnyTypeUrl != null) {
            throw new IllegalStateException("pending Any object was not started before writeFieldName");
        }
        if (depth == 0) {
            throw new IllegalStateException("cannot write field name outside a JSON object");
        }
        byte state = stack[depth - 1];
        if (state == STATE_OBJECT_EMPTY) {
            if (prettyPrint) {
                writeNewlineAndIndent(depth);
            }
        } else if (state == STATE_OBJECT_NONEMPTY) {
            ensureCapacity(1);
            buf[pos++] = ',';
            if (prettyPrint) {
                writeNewlineAndIndent(depth);
            }
        } else {
            throw new IllegalStateException("cannot write field name in current state");
        }
    }

    private void pushContainer(byte state) {
        if (depth == stack.length) {
            int cap = Math.min(maxDepth, MAX_ARRAY_SIZE);
            if (depth >= cap) {
                throw ProtoException.limitExceeded(
                    "JSON nesting depth exceeds max stack capacity " + cap + " at byte " + pos);
            }
            int newLen = stack.length << 1;
            if (newLen < 0 || newLen > cap) {
                newLen = cap;
            }
            stack = Arrays.copyOf(stack, newLen);
        }
        stack[depth++] = state;
    }

    private void writeColon() {
        if (prettyPrint) {
            ensureCapacity(2);
            buf[pos++] = ':';
            buf[pos++] = ' ';
        } else {
            ensureCapacity(1);
            buf[pos++] = ':';
        }
    }

    private void writeNewlineAndIndent(int level) {
        long spaces = (long) level * 2L;
        ensureCapacityLong(1L + spaces);
        buf[pos++] = '\n';
        int remaining = (int) spaces;
        while (remaining > 0) {
            int chunk = Math.min(remaining, INDENT_SPACES.length);
            System.arraycopy(INDENT_SPACES, 0, buf, pos, chunk);
            pos += chunk;
            remaining -= chunk;
        }
    }

    private void writeAsciiLiteral(byte[] bytes) {
        ensureCapacity(bytes.length);
        System.arraycopy(bytes, 0, buf, pos, bytes.length);
        pos += bytes.length;
    }

    private void writeAsciiString(String s) {
        int len = s.length();
        ensureCapacity(len);
        byte[] dst = this.buf;
        int p = this.pos;
        for (int i = 0; i < len; i++) {
            dst[p++] = (byte) s.charAt(i);
        }
        this.pos = p;
    }

    private void writeQuotedString(String s) {
        int len = s.length();
        if (maxMessageSize - pos < 2 || len > maxMessageSize - pos - 2) {
            throw ProtoException.limitExceeded(
                "JSON output exceeds max size " + maxMessageSize + " at byte " + pos);
        }
        ensureCapacity(len + 2);
        byte[] b = this.buf;
        int p = this.pos;
        b[p++] = '"';

        int i = 0;
        while (i < len) {
            char c = s.charAt(i);
            if (c < 128 && JsonStrings.ESCAPE_TABLE[c] == 0) {
                b[p++] = (byte) c;
                i++;
            } else {
                break;
            }
        }
        if (i == len) {
            b[p++] = '"';
            this.pos = p;
            return;
        }

        this.pos = p;
        while (i < len) {
            int spanStart = i;
            while (i < len) {
                char c = s.charAt(i);
                if (c < 128 && JsonStrings.ESCAPE_TABLE[c] == 0) {
                    i++;
                } else {
                    break;
                }
            }
            int spanLen = i - spanStart;
            if (spanLen > 0) {
                ensureCapacity(spanLen);
                byte[] dst = this.buf;
                int dp = this.pos;
                for (int k = spanStart; k < i; k++) {
                    dst[dp++] = (byte) s.charAt(k);
                }
                this.pos = dp;
            }
            if (i >= len) {
                break;
            }

            char c = s.charAt(i++);
            if (c < 128) {
                byte esc = JsonStrings.ESCAPE_TABLE[c];
                if (esc == 'u') {
                    ensureCapacity(6);
                    byte[] dst = this.buf;
                    int dp = this.pos;
                    dst[dp++] = '\\';
                    dst[dp++] = 'u';
                    dst[dp++] = '0';
                    dst[dp++] = '0';
                    dst[dp++] = JsonStrings.HEX_DIGITS[(c >>> 4) & 0x0F];
                    dst[dp++] = JsonStrings.HEX_DIGITS[c & 0x0F];
                    this.pos = dp;
                } else {
                    ensureCapacity(2);
                    byte[] dst = this.buf;
                    int dp = this.pos;
                    dst[dp++] = '\\';
                    dst[dp++] = esc;
                    this.pos = dp;
                }
            } else if (c < 0x800) {
                ensureCapacity(2);
                byte[] dst = this.buf;
                int dp = this.pos;
                dst[dp++] = (byte) (0xC0 | (c >>> 6));
                dst[dp++] = (byte) (0x80 | (c & 0x3F));
                this.pos = dp;
            } else if (Character.isSurrogate(c)) {
                if (Character.isHighSurrogate(c)
                    && i < len
                    && Character.isLowSurrogate(s.charAt(i))) {
                    int cp = Character.toCodePoint(c, s.charAt(i++));
                    ensureCapacity(4);
                    byte[] dst = this.buf;
                    int dp = this.pos;
                    dst[dp++] = (byte) (0xF0 | (cp >>> 18));
                    dst[dp++] = (byte) (0x80 | ((cp >>> 12) & 0x3F));
                    dst[dp++] = (byte) (0x80 | ((cp >>> 6) & 0x3F));
                    dst[dp++] = (byte) (0x80 | (cp & 0x3F));
                    this.pos = dp;
                } else {
                    throw ProtoException.encodeError(
                        "unpaired UTF-16 surrogate in string at char " + (i - 1));
                }
            } else {
                ensureCapacity(3);
                byte[] dst = this.buf;
                int dp = this.pos;
                dst[dp++] = (byte) (0xE0 | (c >>> 12));
                dst[dp++] = (byte) (0x80 | ((c >>> 6) & 0x3F));
                dst[dp++] = (byte) (0x80 | (c & 0x3F));
                this.pos = dp;
            }
        }
        ensureCapacity(1);
        this.buf[this.pos++] = '"';
    }

    private void ensureCapacityLong(long needed) {
        if (needed > (long) (maxMessageSize - pos)) {
            throw ProtoException.limitExceeded(
                "JSON output exceeds max size " + maxMessageSize + " at byte " + pos);
        }
        ensureCapacity((int) needed);
    }

    private void ensureCapacity(int needed) {
        if (needed > maxMessageSize - pos) {
            throw ProtoException.limitExceeded(
                "JSON output exceeds max size " + maxMessageSize + " at byte " + pos);
        }
        if (needed <= buf.length - pos) {
            return;
        }
        int minCapacity = pos + needed;
        int cap = Math.min(maxMessageSize, MAX_ARRAY_SIZE);
        if (minCapacity > cap) {
            throw ProtoException.limitExceeded(
                "JSON output exceeds max array capacity " + cap + " at byte " + pos);
        }
        int curLen = buf.length;
        int newCap = curLen == 0 ? Math.min(INITIAL_BUF_CAPACITY, cap) : curLen + (curLen >>> 1);
        if (newCap < 0 || newCap > cap) {
            newCap = cap;
        }
        if (newCap < minCapacity) {
            newCap = minCapacity;
        }
        buf = Arrays.copyOf(buf, newCap);
    }
}

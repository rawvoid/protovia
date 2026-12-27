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
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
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
    private static final int MAX_ARRAY_SIZE = Integer.MAX_VALUE - 8;
    private static final VarHandle LONG_LE =
        MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);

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
    private long stateBits;
    private byte[] overflowStack;
    private int depth;
    private boolean rootWritten;
    private String pendingAnyTypeUrl;
    private int nonAsciiExtraBytes;
    private boolean exactCharCountValid = true;

    private JsonWriter(JsonOptions options, int initialCapacity) {
        this.options = options;
        ProtoLimits limits = options.limits();
        this.maxMessageSize = limits.maxMessageSize();
        this.maxDepth = limits.maxDepth();
        this.prettyPrint = options.prettyPrint();
        this.buf = new byte[Math.min(initialCapacity, Math.min(maxMessageSize, MAX_ARRAY_SIZE))];
    }

    /**
     * Creates a writer with {@link JsonOptions#DEFAULT}.
     *
     * @return new writer
     */
    public static JsonWriter of() {
        return new JsonWriter(JsonOptions.DEFAULT, INITIAL_BUF_CAPACITY);
    }

    /**
     * Creates a writer with explicit {@code options}.
     *
     * @param options non-null JSON options
     * @return new writer
     */
    public static JsonWriter of(JsonOptions options) {
        Objects.requireNonNull(options, "options");
        return new JsonWriter(options, INITIAL_BUF_CAPACITY);
    }

    /**
     * Creates a writer with explicit {@code options} and an initial byte buffer capacity hint.
     *
     * @param options         non-null JSON options
     * @param initialCapacity non-negative initial buffer capacity hint (clamped to
     *                        {@code options.limits().maxMessageSize()})
     * @return new writer
     * @throws IllegalArgumentException if {@code initialCapacity < 0}
     */
    public static JsonWriter of(JsonOptions options, int initialCapacity) {
        Objects.requireNonNull(options, "options");
        if (initialCapacity < 0) {
            throw new IllegalArgumentException(
                "initialCapacity must be non-negative: " + initialCapacity);
        }
        return new JsonWriter(options, initialCapacity);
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
            writeRawAsciiFieldName(KEY_AT_TYPE_COLON);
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
        byte state = topState();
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
        byte state = topState();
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
        writeQuotedString(name, prettyPrint ? 3 : 2);
        setTopState(STATE_OBJECT_VALUE);
    }

    /**
     * Writes a pre-encoded ASCII field name and colon ({@code "\"name\":"}) without trailing space,
     * appending a space when pretty-printing.
     *
     * @param encodedKeyColon pre-encoded ASCII-only ({@code 0x00..0x7F}) {@code "\"name\":"} bytes
     * @implNote Generated-code and well-known-type SPI; callers must supply valid pre-encoded
     *     ASCII-only ({@code 0x00..0x7F}) {@code "\"name\":"} bytes (including valid RFC 8259
     *     ASCII escapes if any) with no trailing whitespace. Non-ASCII bytes violate this contract
     *     and may corrupt {@link #toJsonString()} fast-path decoding; use
     *     {@link #writeRawFieldName(byte[])} for non-ASCII UTF-8 field names.
     */
    public void writeRawAsciiFieldName(byte[] encodedKeyColon) {
        Objects.requireNonNull(encodedKeyColon, "encodedKeyColon");
        writeRawFieldNameCore(encodedKeyColon);
    }

    /**
     * Writes a pre-encoded UTF-8 field name and colon ({@code "\"name\":"}) without trailing space,
     * appending a space when pretty-printing.
     *
     * @param encodedKeyColon pre-encoded {@code "\"name\":"} UTF-8 bytes
     * @implNote Generated-code SPI; callers must supply valid pre-encoded {@code "\"name\":"}
     *     UTF-8 bytes with no trailing whitespace. For ASCII-only field names, prefer
     *     {@link #writeRawAsciiFieldName(byte[])} to preserve the fast {@link #toJsonString()} path.
     */
    public void writeRawFieldName(byte[] encodedKeyColon) {
        Objects.requireNonNull(encodedKeyColon, "encodedKeyColon");
        exactCharCountValid = false;
        writeRawFieldNameCore(encodedKeyColon);
    }

    private void writeRawFieldNameCore(byte[] encodedKeyColon) {
        if (!prettyPrint && pendingAnyTypeUrl == null && depth > 0) {
            byte state = topState();
            if (state == STATE_OBJECT_NONEMPTY || state == STATE_OBJECT_EMPTY) {
                int comma = state == STATE_OBJECT_NONEMPTY ? 1 : 0;
                int keyLen = encodedKeyColon.length;
                int p = this.pos;
                if (keyLen <= buf.length - p - comma && keyLen <= maxMessageSize - p - comma) {
                    byte[] dst = this.buf;
                    if (comma != 0) {
                        dst[p++] = ',';
                    }
                    System.arraycopy(encodedKeyColon, 0, dst, p, keyLen);
                    this.pos = p + keyLen;
                    setTopState(STATE_OBJECT_VALUE);
                    return;
                }
            }
        }
        writeRawFieldNameSlow(encodedKeyColon);
    }

    private void writeRawFieldNameSlow(byte[] encodedKeyColon) {
        beforeFieldName();
        long needed = (long) encodedKeyColon.length + (prettyPrint ? 1L : 0L);
        ensureCapacityLong(needed);
        System.arraycopy(encodedKeyColon, 0, buf, pos, encodedKeyColon.length);
        pos += encodedKeyColon.length;
        if (prettyPrint) {
            buf[pos++] = ' ';
        }
        setTopState(STATE_OBJECT_VALUE);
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
        pos = JsonNumbers.writeInt32WithLength(key, len, buf, pos);
        buf[pos++] = '"';
        buf[pos++] = ':';
        if (prettyPrint) {
            buf[pos++] = ' ';
        }
        setTopState(STATE_OBJECT_VALUE);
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
        pos = JsonNumbers.writeUInt32WithLength(key, len, buf, pos);
        buf[pos++] = '"';
        buf[pos++] = ':';
        if (prettyPrint) {
            buf[pos++] = ' ';
        }
        setTopState(STATE_OBJECT_VALUE);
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
        pos = JsonNumbers.writeInt64WithLength(key, len, buf, pos);
        buf[pos++] = '"';
        buf[pos++] = ':';
        if (prettyPrint) {
            buf[pos++] = ' ';
        }
        setTopState(STATE_OBJECT_VALUE);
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
        pos = JsonNumbers.writeUInt64WithLength(key, len, buf, pos);
        buf[pos++] = '"';
        buf[pos++] = ':';
        if (prettyPrint) {
            buf[pos++] = ' ';
        }
        setTopState(STATE_OBJECT_VALUE);
    }

    /**
     * Writes a boolean map key ({@code "true":} or {@code "false":}).
     *
     * @param key boolean map key
     */
    public void writeFieldNameBool(boolean key) {
        writeRawAsciiFieldName(key ? KEY_TRUE_COLON : KEY_FALSE_COLON);
    }

    // ---- Scalar values ----

    /**
     * Writes a signed 32-bit integer as an unquoted JSON number.
     *
     * @param value integer value
     */
    public void writeInt32(int value) {
        int p = this.pos;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && buf.length - p >= 12
            && maxMessageSize - p >= 12) {
            byte state = topState();
            if (state == STATE_OBJECT_VALUE
                || state == STATE_ARRAY_NONEMPTY
                || state == STATE_ARRAY_EMPTY) {
                byte[] dst = this.buf;
                if (state == STATE_ARRAY_NONEMPTY) {
                    dst[p++] = ',';
                } else {
                    setTopState(state == STATE_OBJECT_VALUE
                        ? STATE_OBJECT_NONEMPTY
                        : STATE_ARRAY_NONEMPTY);
                }
                this.pos = JsonNumbers.writeInt32(value, dst, p);
                return;
            }
        }
        writeInt32Slow(value);
    }

    private void writeInt32Slow(int value) {
        int len = JsonNumbers.int32Length(value);
        beforeScalarValueWithCapacity(len);
        pos = JsonNumbers.writeInt32WithLength(value, len, buf, pos);
        finishValue();
    }

    /**
     * Writes an unsigned 32-bit integer as an unquoted JSON number.
     *
     * @param value unsigned 32-bit integer value
     */
    public void writeUInt32(int value) {
        int p = this.pos;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && buf.length - p >= 12
            && maxMessageSize - p >= 12) {
            byte state = topState();
            if (state == STATE_OBJECT_VALUE
                || state == STATE_ARRAY_NONEMPTY
                || state == STATE_ARRAY_EMPTY) {
                byte[] dst = this.buf;
                if (state == STATE_ARRAY_NONEMPTY) {
                    dst[p++] = ',';
                } else {
                    setTopState(state == STATE_OBJECT_VALUE
                        ? STATE_OBJECT_NONEMPTY
                        : STATE_ARRAY_NONEMPTY);
                }
                this.pos = JsonNumbers.writeUInt32(value, dst, p);
                return;
            }
        }
        writeUInt32Slow(value);
    }

    private void writeUInt32Slow(int value) {
        int len = JsonNumbers.uint32Length(value);
        beforeScalarValueWithCapacity(len);
        pos = JsonNumbers.writeUInt32WithLength(value, len, buf, pos);
        finishValue();
    }

    /**
     * Writes a signed 64-bit integer as a quoted decimal JSON string per Proto3 JSON mapping.
     *
     * @param value signed 64-bit integer value
     */
    public void writeInt64(long value) {
        int p = this.pos;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && buf.length - p >= 23
            && maxMessageSize - p >= 23) {
            byte state = topState();
            if (state == STATE_OBJECT_VALUE
                || state == STATE_ARRAY_NONEMPTY
                || state == STATE_ARRAY_EMPTY) {
                byte[] dst = this.buf;
                if (state == STATE_ARRAY_NONEMPTY) {
                    dst[p++] = ',';
                } else {
                    setTopState(state == STATE_OBJECT_VALUE
                        ? STATE_OBJECT_NONEMPTY
                        : STATE_ARRAY_NONEMPTY);
                }
                dst[p++] = '"';
                p = JsonNumbers.writeInt64(value, dst, p);
                dst[p++] = '"';
                this.pos = p;
                return;
            }
        }
        writeInt64Slow(value);
    }

    private void writeInt64Slow(long value) {
        int len = JsonNumbers.int64Length(value);
        beforeScalarValueWithCapacity(len + 2);
        byte[] dst = this.buf;
        int p = this.pos;
        dst[p++] = '"';
        p = JsonNumbers.writeInt64WithLength(value, len, dst, p);
        dst[p++] = '"';
        this.pos = p;
        finishValue();
    }

    /**
     * Writes an unsigned 64-bit integer as a quoted decimal JSON string per Proto3 JSON mapping.
     *
     * @param value unsigned 64-bit integer value
     */
    public void writeUInt64(long value) {
        int p = this.pos;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && buf.length - p >= 23
            && maxMessageSize - p >= 23) {
            byte state = topState();
            if (state == STATE_OBJECT_VALUE
                || state == STATE_ARRAY_NONEMPTY
                || state == STATE_ARRAY_EMPTY) {
                byte[] dst = this.buf;
                if (state == STATE_ARRAY_NONEMPTY) {
                    dst[p++] = ',';
                } else {
                    setTopState(state == STATE_OBJECT_VALUE
                        ? STATE_OBJECT_NONEMPTY
                        : STATE_ARRAY_NONEMPTY);
                }
                dst[p++] = '"';
                p = JsonNumbers.writeUInt64(value, dst, p);
                dst[p++] = '"';
                this.pos = p;
                return;
            }
        }
        writeUInt64Slow(value);
    }

    private void writeUInt64Slow(long value) {
        int len = JsonNumbers.uint64Length(value);
        beforeScalarValueWithCapacity(len + 2);
        byte[] dst = this.buf;
        int p = this.pos;
        dst[p++] = '"';
        p = JsonNumbers.writeUInt64WithLength(value, len, dst, p);
        dst[p++] = '"';
        this.pos = p;
        finishValue();
    }

    /**
     * Writes a 32-bit floating-point value as a JSON number, or as {@code "NaN"},
     * {@code "Infinity"}, or {@code "-Infinity"} when non-finite. Preserves {@code -0.0f}.
     *
     * @param value float value
     */
    public void writeFloat(float value) {
        int p = this.pos;
        byte[] b = this.buf;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && Float.isFinite(value)
            && b.length - p >= JsonDoubles.MAX_FLOAT_BYTES + 1
            && maxMessageSize - p >= JsonDoubles.MAX_FLOAT_BYTES + 1) {
            byte state = topState();
            if (state == STATE_OBJECT_VALUE
                || state == STATE_ARRAY_EMPTY
                || state == STATE_ARRAY_NONEMPTY) {
                if (state == STATE_ARRAY_NONEMPTY) {
                    b[p++] = ',';
                } else {
                    setTopState(state == STATE_OBJECT_VALUE
                        ? STATE_OBJECT_NONEMPTY
                        : STATE_ARRAY_NONEMPTY);
                }
                this.pos = JsonDoubles.writeFloat(value, b, p);
                return;
            }
        }
        writeFloatSlow(value);
    }

    private void writeFloatSlow(float value) {
        if (!Float.isFinite(value)) {
            beforeScalarValue();
            if (Float.isNaN(value)) {
                writeAsciiLiteral(QUOTED_NAN);
            } else if (value == Float.POSITIVE_INFINITY) {
                writeAsciiLiteral(QUOTED_INFINITY);
            } else {
                writeAsciiLiteral(QUOTED_NEG_INFINITY);
            }
            finishValue();
            return;
        }
        byte[] tmp = new byte[JsonDoubles.MAX_FLOAT_BYTES];
        int len = JsonDoubles.writeFloat(value, tmp, 0);
        beforeScalarValueWithCapacity(len);
        System.arraycopy(tmp, 0, this.buf, this.pos, len);
        this.pos += len;
        finishValue();
    }

    /**
     * Writes a 64-bit floating-point value as a JSON number, or as {@code "NaN"},
     * {@code "Infinity"}, or {@code "-Infinity"} when non-finite. Preserves {@code -0.0d}.
     *
     * @param value double value
     */
    public void writeDouble(double value) {
        int p = this.pos;
        byte[] b = this.buf;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && Double.isFinite(value)
            && b.length - p >= JsonDoubles.MAX_DOUBLE_BYTES + 1
            && maxMessageSize - p >= JsonDoubles.MAX_DOUBLE_BYTES + 1) {
            byte state = topState();
            if (state == STATE_OBJECT_VALUE
                || state == STATE_ARRAY_EMPTY
                || state == STATE_ARRAY_NONEMPTY) {
                if (state == STATE_ARRAY_NONEMPTY) {
                    b[p++] = ',';
                } else {
                    setTopState(state == STATE_OBJECT_VALUE
                        ? STATE_OBJECT_NONEMPTY
                        : STATE_ARRAY_NONEMPTY);
                }
                this.pos = JsonDoubles.writeDouble(value, b, p);
                return;
            }
        }
        writeDoubleSlow(value);
    }

    private void writeDoubleSlow(double value) {
        if (!Double.isFinite(value)) {
            beforeScalarValue();
            if (Double.isNaN(value)) {
                writeAsciiLiteral(QUOTED_NAN);
            } else if (value == Double.POSITIVE_INFINITY) {
                writeAsciiLiteral(QUOTED_INFINITY);
            } else {
                writeAsciiLiteral(QUOTED_NEG_INFINITY);
            }
            finishValue();
            return;
        }
        byte[] tmp = new byte[JsonDoubles.MAX_DOUBLE_BYTES];
        int len = JsonDoubles.writeDouble(value, tmp, 0);
        beforeScalarValueWithCapacity(len);
        System.arraycopy(tmp, 0, this.buf, this.pos, len);
        this.pos += len;
        finishValue();
    }

    /**
     * Writes a JSON boolean literal ({@code true} or {@code false}).
     *
     * @param value boolean value
     */
    public void writeBool(boolean value) {
        int p = this.pos;
        byte[] b = this.buf;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && b.length - p >= 6
            && maxMessageSize - p >= 6) {
            byte state = topState();
            if (state == STATE_OBJECT_VALUE
                || state == STATE_ARRAY_EMPTY
                || state == STATE_ARRAY_NONEMPTY) {
                if (state == STATE_ARRAY_NONEMPTY) {
                    b[p++] = ',';
                } else {
                    setTopState(state == STATE_OBJECT_VALUE
                        ? STATE_OBJECT_NONEMPTY
                        : STATE_ARRAY_NONEMPTY);
                }
                if (value) {
                    b[p++] = 't';
                    b[p++] = 'r';
                    b[p++] = 'u';
                    b[p++] = 'e';
                } else {
                    b[p++] = 'f';
                    b[p++] = 'a';
                    b[p++] = 'l';
                    b[p++] = 's';
                    b[p++] = 'e';
                }
                this.pos = p;
                return;
            }
        }
        writeBoolSlow(value);
    }

    private void writeBoolSlow(boolean value) {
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
        int len = value.length();
        int p = this.pos;
        byte[] b = this.buf;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && len <= b.length - p - 3
            && len <= maxMessageSize - p - 3) {
            byte state = topState();
            if (state == STATE_OBJECT_VALUE
                || state == STATE_ARRAY_EMPTY
                || state == STATE_ARRAY_NONEMPTY) {
                if (state == STATE_ARRAY_NONEMPTY) {
                    b[p++] = ',';
                }
                b[p++] = '"';
                int i = 0;
                while (i < len) {
                    char c = value.charAt(i);
                    if ((char) (c - 0x20) < 0x60 && c != '"' && c != '\\') {
                        b[p++] = (byte) c;
                        i++;
                    } else {
                        break;
                    }
                }
                if (i == len) {
                    b[p++] = '"';
                    this.pos = p;
                } else {
                    this.pos = p;
                    writeQuotedStringSlow(value, i, 1);
                }
                if (state != STATE_ARRAY_NONEMPTY) {
                    setTopState(state == STATE_OBJECT_VALUE
                        ? STATE_OBJECT_NONEMPTY
                        : STATE_ARRAY_NONEMPTY);
                }
                return;
            }
        }
        writeStringSlow(value);
    }

    private void writeStringSlow(String value) {
        beforeScalarValue();
        writeQuotedString(value, 1);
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
     *     escape-free ASCII-only bytes ({@code 0x00..0x7F}). Non-ASCII bytes violate this contract
     *     and may corrupt {@link #toJsonString()} fast-path decoding.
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
        int len = this.pos;
        if (len == 0) {
            return "";
        }
        if (exactCharCountValid) {
            if (nonAsciiExtraBytes == 0) {
                return new String(buf, 0, len, StandardCharsets.ISO_8859_1);
            }
            return decodeTrackedUtf8ToString(buf, len, len - nonAsciiExtraBytes);
        }
        return new String(buf, 0, len, StandardCharsets.UTF_8);
    }

    private static String decodeTrackedUtf8ToString(byte[] src, int len, int charLen) {
        if (charLen < 0 || charLen > len) {
            return new String(src, 0, len, StandardCharsets.UTF_8);
        }
        char[] chars = new char[charLen];
        int i = 0;
        int out = 0;
        while (i < len) {
            while (i <= len - 8 && out <= charLen - 8) {
                long w = (long) LONG_LE.get(src, i);
                long mask = w & 0x8080_8080_8080_8080L;
                if (mask == 0L) {
                    chars[out]     = (char) (w & 0x7FL);
                    chars[out + 1] = (char) ((w >>> 8) & 0x7FL);
                    chars[out + 2] = (char) ((w >>> 16) & 0x7FL);
                    chars[out + 3] = (char) ((w >>> 24) & 0x7FL);
                    chars[out + 4] = (char) ((w >>> 32) & 0x7FL);
                    chars[out + 5] = (char) ((w >>> 40) & 0x7FL);
                    chars[out + 6] = (char) ((w >>> 48) & 0x7FL);
                    chars[out + 7] = (char) ((w >>> 56) & 0x7FL);
                    i += 8;
                    out += 8;
                    continue;
                }
                int ascii = Long.numberOfTrailingZeros(mask) >>> 3;
                for (int k = 0; k < ascii; k++) {
                    chars[out + k] = (char) src[i + k];
                }
                i += ascii;
                out += ascii;
                break;
            }
            if (i >= len) {
                break;
            }
            byte b = src[i];
            if (b >= 0) {
                if (out >= charLen) {
                    return new String(src, 0, len, StandardCharsets.UTF_8);
                }
                chars[out++] = (char) b;
                i++;
            } else if ((b & 0xE0) == 0xC0) {
                if (i + 1 >= len || out >= charLen) {
                    return new String(src, 0, len, StandardCharsets.UTF_8);
                }
                int b1 = src[i + 1];
                chars[out++] = (char) (((b & 0x1F) << 6) | (b1 & 0x3F));
                i += 2;
            } else if ((b & 0xF0) == 0xE0) {
                if (i + 2 >= len || out >= charLen) {
                    return new String(src, 0, len, StandardCharsets.UTF_8);
                }
                int b1 = src[i + 1];
                int b2 = src[i + 2];
                chars[out++] = (char) (((b & 0x0F) << 12) | ((b1 & 0x3F) << 6) | (b2 & 0x3F));
                i += 3;
            } else if ((b & 0xF8) == 0xF0) {
                if (i + 3 >= len || out + 1 >= charLen) {
                    return new String(src, 0, len, StandardCharsets.UTF_8);
                }
                int b1 = src[i + 1];
                int b2 = src[i + 2];
                int b3 = src[i + 3];
                int cp = ((b & 0x07) << 18)
                    | ((b1 & 0x3F) << 12)
                    | ((b2 & 0x3F) << 6)
                    | (b3 & 0x3F);
                chars[out++] = Character.highSurrogate(cp);
                chars[out++] = Character.lowSurrogate(cp);
                i += 4;
            } else {
                return new String(src, 0, len, StandardCharsets.UTF_8);
            }
        }
        if (out != charLen) {
            return new String(src, 0, len, StandardCharsets.UTF_8);
        }
        return new String(chars);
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

    private byte topState() {
        int d = this.depth;
        if (d <= 16) {
            return (byte) ((stateBits >>> ((d - 1) << 2)) & 0xFL);
        }
        return overflowStack[d - 17];
    }

    private void setTopState(byte state) {
        int d = this.depth;
        if (d <= 16) {
            int shift = (d - 1) << 2;
            stateBits = (stateBits & ~(0xFL << shift)) | ((long) state << shift);
        } else {
            overflowStack[d - 17] = state;
        }
    }

    private void checkValuePosition() {
        if (depth == 0) {
            if (rootWritten) {
                throw new IllegalStateException("root JSON value already written");
            }
            return;
        }
        byte state = topState();
        if (state == STATE_OBJECT_EMPTY || state == STATE_OBJECT_NONEMPTY) {
            throw new IllegalStateException("expected field name before value in JSON object");
        }
    }

    private void beforeScalarValue() {
        checkNoPendingAnyForNonObject();
        checkValuePosition();
        writeArrayPrefixIfNeeded();
    }

    private void beforeScalarValueWithCapacity(int scalarLen) {
        checkNoPendingAnyForNonObject();
        checkValuePosition();
        if (depth > 0) {
            byte state = topState();
            if (state == STATE_ARRAY_EMPTY) {
                if (prettyPrint) {
                    writeNewlineAndIndent(depth);
                }
                ensureCapacity(scalarLen);
                return;
            }
            if (state == STATE_ARRAY_NONEMPTY) {
                if (prettyPrint) {
                    writeCommaNewlineAndIndent(depth);
                    ensureCapacity(scalarLen);
                } else {
                    ensureCapacity(scalarLen + 1);
                    buf[pos++] = ',';
                }
                return;
            }
        }
        ensureCapacity(scalarLen);
    }

    private void writeArrayPrefixIfNeeded() {
        if (depth == 0) {
            return;
        }
        byte state = topState();
        if (state == STATE_ARRAY_EMPTY) {
            if (prettyPrint) {
                writeNewlineAndIndent(depth);
            }
        } else if (state == STATE_ARRAY_NONEMPTY) {
            if (prettyPrint) {
                writeCommaNewlineAndIndent(depth);
            } else {
                ensureCapacity(1);
                buf[pos++] = ',';
            }
        }
    }

    private void finishValue() {
        if (depth == 0) {
            rootWritten = true;
            return;
        }
        byte state = topState();
        if (state == STATE_OBJECT_VALUE) {
            setTopState(STATE_OBJECT_NONEMPTY);
        } else if (state == STATE_ARRAY_EMPTY) {
            setTopState(STATE_ARRAY_NONEMPTY);
        }
    }

    private void beforeFieldName() {
        if (pendingAnyTypeUrl != null) {
            throw new IllegalStateException("pending Any object was not started before writeFieldName");
        }
        if (depth == 0) {
            throw new IllegalStateException("cannot write field name outside a JSON object");
        }
        byte state = topState();
        if (state == STATE_OBJECT_EMPTY) {
            if (prettyPrint) {
                writeNewlineAndIndent(depth);
            }
        } else if (state == STATE_OBJECT_NONEMPTY) {
            if (prettyPrint) {
                writeCommaNewlineAndIndent(depth);
            } else {
                ensureCapacity(1);
                buf[pos++] = ',';
            }
        } else {
            throw new IllegalStateException("cannot write field name in current state");
        }
    }

    private void pushContainer(byte state) {
        int d = this.depth;
        if (d < 16) {
            int shift = d << 2;
            stateBits = (stateBits & ~(0xFL << shift)) | ((long) state << shift);
            this.depth = d + 1;
            return;
        }
        int cap = Math.min(maxDepth, MAX_ARRAY_SIZE);
        if (d >= cap) {
            throw ProtoException.limitExceeded(
                "JSON nesting depth exceeds max stack capacity " + cap + " at byte " + pos);
        }
        int overflowCap = cap - 16;
        int idx = d - 16;
        byte[] ov = this.overflowStack;
        if (ov == null) {
            ov = new byte[Math.min(16, overflowCap)];
            this.overflowStack = ov;
        } else if (idx == ov.length) {
            int newLen = ov.length << 1;
            if (newLen < 0 || newLen > overflowCap) {
                newLen = overflowCap;
            }
            ov = Arrays.copyOf(ov, newLen);
            this.overflowStack = ov;
        }
        ov[idx] = state;
        this.depth = d + 1;
    }

    private void writeNewlineAndIndent(int level) {
        long spaces = (long) level * 2L;
        ensureCapacityLong(1L + spaces);
        buf[pos++] = '\n';
        writeIndentSpaces((int) spaces);
    }

    private void writeCommaNewlineAndIndent(int level) {
        long spaces = (long) level * 2L;
        ensureCapacityLong(2L + spaces);
        buf[pos++] = ',';
        buf[pos++] = '\n';
        writeIndentSpaces((int) spaces);
    }

    private void writeIndentSpaces(int remaining) {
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

    private void writeQuotedString(String s, int suffixLen) {
        int len = s.length();
        int overhead = 1 + suffixLen;
        if (maxMessageSize - pos < overhead || len > maxMessageSize - pos - overhead) {
            throw ProtoException.limitExceeded(
                "JSON output exceeds max size " + maxMessageSize + " at byte " + pos);
        }
        ensureCapacity(len + overhead);
        byte[] b = this.buf;
        int p = this.pos;
        b[p++] = '"';

        int i = 0;
        while (i < len) {
            char c = s.charAt(i);
            if (((char) (c - 0x20) < 0x60) && c != '"' && c != '\\') {
                b[p++] = (byte) c;
                i++;
            } else {
                break;
            }
        }
        if (i == len) {
            b[p++] = '"';
            if (suffixLen > 1) {
                b[p++] = ':';
                if (suffixLen == 3) {
                    b[p++] = ' ';
                }
            }
            this.pos = p;
            return;
        }

        this.pos = p;
        writeQuotedStringSlow(s, i, suffixLen);
    }

    private void writeQuotedStringSlow(String s, int i, int suffixLen) {
        int len = s.length();
        // Fast chunked path: reserve worst-case 3 B/char + 1 B (for a surrogate pair straddling
        // chunkEnd) + suffixLen when well within maxMessageSize.
        while (i < len) {
            int chunkLen = Math.min(256, len - i);
            int chunkEnd = i + chunkLen;
            int budget = chunkLen * 3 + 1 + suffixLen;
            if (budget > maxMessageSize - this.pos) {
                break;
            }
            ensureCapacity(budget);
            byte[] dst = this.buf;
            int dp = this.pos;
            int extra = 0;
            while (i < chunkEnd) {
                char c = s.charAt(i++);
                if (((char) (c - 0x20) < 0x60) && c != '"' && c != '\\') {
                    dst[dp++] = (byte) c;
                } else if (c < 128) {
                    byte esc = JsonStrings.ESCAPE_TABLE[c];
                    if (esc == 'u') {
                        this.pos = dp;
                        this.nonAsciiExtraBytes += extra;
                        ensureCapacity(6);
                        dst = this.buf;
                        dp = this.pos;
                        dst[dp++] = '\\';
                        dst[dp++] = 'u';
                        dst[dp++] = '0';
                        dst[dp++] = '0';
                        dst[dp++] = JsonStrings.HEX_DIGITS[(c >>> 4) & 0x0F];
                        dst[dp++] = JsonStrings.HEX_DIGITS[c & 0x0F];
                        this.pos = dp;
                        extra = 0;
                        break;
                    }
                    dst[dp++] = '\\';
                    dst[dp++] = esc;
                } else if (c < 0x800) {
                    dst[dp++] = (byte) (0xC0 | (c >>> 6));
                    dst[dp++] = (byte) (0x80 | (c & 0x3F));
                    extra += 1;
                } else if (Character.isSurrogate(c)) {
                    if (Character.isHighSurrogate(c)
                        && i < len
                        && Character.isLowSurrogate(s.charAt(i))) {
                        int cp = Character.toCodePoint(c, s.charAt(i++));
                        dst[dp++] = (byte) (0xF0 | (cp >>> 18));
                        dst[dp++] = (byte) (0x80 | ((cp >>> 12) & 0x3F));
                        dst[dp++] = (byte) (0x80 | ((cp >>> 6) & 0x3F));
                        dst[dp++] = (byte) (0x80 | (cp & 0x3F));
                        extra += 2;
                    } else {
                        throw ProtoException.encodeError(
                            "unpaired UTF-16 surrogate in string at char " + (i - 1));
                    }
                } else {
                    dst[dp++] = (byte) (0xE0 | (c >>> 12));
                    dst[dp++] = (byte) (0x80 | ((c >>> 6) & 0x3F));
                    dst[dp++] = (byte) (0x80 | (c & 0x3F));
                    extra += 2;
                }
            }
            this.pos = dp;
            this.nonAsciiExtraBytes += extra;
        }

        // Exact per-character fallback when approaching maxMessageSize.
        while (i < len) {
            char c = s.charAt(i++);
            if (((char) (c - 0x20) < 0x60) && c != '"' && c != '\\') {
                ensureCapacity(1);
                this.buf[this.pos++] = (byte) c;
            } else if (c < 128) {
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
                this.nonAsciiExtraBytes += 1;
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
                    this.nonAsciiExtraBytes += 2;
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
                this.nonAsciiExtraBytes += 2;
            }
        }

        ensureCapacity(suffixLen);
        byte[] dst = this.buf;
        int dp = this.pos;
        dst[dp++] = '"';
        if (suffixLen > 1) {
            dst[dp++] = ':';
            if (suffixLen == 3) {
                dst[dp++] = ' ';
            }
        }
        this.pos = dp;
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
        int newCap = curLen == 0
            ? Math.min(INITIAL_BUF_CAPACITY, cap)
            : (curLen < 65_536 ? curLen << 1 : curLen + (curLen >>> 1));
        if (newCap < 0 || newCap > cap) {
            newCap = cap;
        }
        if (newCap < minCapacity) {
            newCap = minCapacity;
        }
        buf = Arrays.copyOf(buf, newCap);
    }
}

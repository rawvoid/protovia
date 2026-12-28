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
 * Low-level Proto3 JSON writer emitting UTF-8 bytes or adaptive Latin-1/UTF-16 {@link String}
 * output. Not thread-safe.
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
    private static final int SMALL_STRING_INITIAL_CAP = 512;
    private static final int MAX_ARRAY_SIZE = Integer.MAX_VALUE - 8;

    static final byte STATE_OBJECT_EMPTY = 1;
    static final byte STATE_OBJECT_VALUE = 2;
    static final byte STATE_OBJECT_NONEMPTY = 3;
    static final byte STATE_ARRAY_EMPTY = 4;
    static final byte STATE_ARRAY_NONEMPTY = 5;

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
    final int maxMessageSize;
    final int safeCharLimit;
    private final int maxDepth;
    final boolean prettyPrint;
    final boolean stringTarget;
    private final int sizeHint;

    byte[] buf;
    char[] cbuf;
    int pos;
    int bufLimit;
    int latin1MaxPos;
    private long stateBits;
    private byte[] overflowStack;
    int depth;
    private boolean rootWritten;
    private String pendingAnyTypeUrl;
    int utf8ExtraBytes;
    int utf8CountedUpTo;
    private byte[] numScratch;

    private JsonWriter(JsonOptions options, int initialCapacity, boolean stringTarget) {
        this.options = options;
        ProtoLimits limits = options.limits();
        this.maxMessageSize = limits.maxMessageSize();
        this.safeCharLimit = this.maxMessageSize / 3;
        this.maxDepth = limits.maxDepth();
        this.prettyPrint = options.prettyPrint();
        this.stringTarget = stringTarget;
        int clamped = Math.min(initialCapacity, Math.min(maxMessageSize, MAX_ARRAY_SIZE));
        this.sizeHint = clamped;
        int initCap = stringTarget ? Math.min(clamped, SMALL_STRING_INITIAL_CAP) : clamped;
        this.buf = new byte[initCap];
        this.bufLimit = initCap;
        this.latin1MaxPos = this.maxMessageSize;
    }

    /**
     * Creates a writer with {@link JsonOptions#DEFAULT}.
     *
     * @return new writer
     */
    public static JsonWriter of() {
        return new JsonWriter(JsonOptions.DEFAULT, INITIAL_BUF_CAPACITY, false);
    }

    /**
     * Creates a writer with explicit {@code options}.
     *
     * @param options non-null JSON options
     * @return new writer
     */
    public static JsonWriter of(JsonOptions options) {
        Objects.requireNonNull(options, "options");
        return new JsonWriter(options, INITIAL_BUF_CAPACITY, false);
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
        return new JsonWriter(options, initialCapacity, false);
    }

    static JsonWriter forString(JsonOptions options, int initialCapacity) {
        Objects.requireNonNull(options, "options");
        if (initialCapacity < 0) {
            throw new IllegalArgumentException(
                "initialCapacity must be non-negative: " + initialCapacity);
        }
        return new JsonWriter(options, initialCapacity, true);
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
        if (!stringTarget) {
            return pos;
        }
        return utf8Size();
    }

    int utf8Size() {
        if (cbuf != null) {
            syncUtf8Count();
        }
        return pos + utf8ExtraBytes;
    }

    void syncUtf8Count() {
        int counted = this.utf8CountedUpTo;
        int p = this.pos;
        if (counted < p) {
            this.utf8ExtraBytes += (int) JsonCharStrings.countUtf8ExtraBytes(this.cbuf, counted, p);
            this.utf8CountedUpTo = p;
        }
    }

    byte[] numScratch() {
        byte[] ns = this.numScratch;
        if (ns == null) {
            ns = new byte[JsonDoubles.MAX_DOUBLE_BYTES];
            this.numScratch = ns;
        }
        return ns;
    }

    // ---- Structure ----

    /**
     * Begins a JSON object (<code>'{'</code>).
     */
    public void beginObject() {
        checkValuePosition();
        if (depth >= maxDepth) {
            throw ProtoException.limitExceeded(
                "JSON nesting depth exceeds max depth " + maxDepth + " at byte " + currentBytePos());
        }
        String anyTypeUrl = this.pendingAnyTypeUrl;
        this.pendingAnyTypeUrl = null;

        writeArrayPrefixIfNeeded();
        finishValue();
        if (cbuf != null) {
            ensureCharAsciiCapacity(1);
            cbuf[pos++] = '{';
        } else {
            ensureCapacity(1);
            buf[pos++] = '{';
        }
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
        if (state == STATE_OBJECT_NONEMPTY) {
            if (prettyPrint) {
                writeNewlineAndIndent(depth - 1);
            }
        } else if (state != STATE_OBJECT_EMPTY) {
            throw new IllegalStateException("cannot call endObject in current state");
        }
        if (cbuf != null) {
            ensureCharAsciiCapacity(1);
            cbuf[pos++] = '}';
        } else {
            ensureCapacity(1);
            buf[pos++] = '}';
        }
        depth--;
    }

    /**
     * Begins a JSON array ({@code '['}).
     */
    public void beginArray() {
        checkNoPendingAnyForNonObject();
        checkValuePosition();
        if (depth >= maxDepth) {
            throw ProtoException.limitExceeded(
                "JSON nesting depth exceeds max depth " + maxDepth + " at byte " + currentBytePos());
        }
        writeArrayPrefixIfNeeded();
        finishValue();
        if (cbuf != null) {
            ensureCharAsciiCapacity(1);
            cbuf[pos++] = '[';
        } else {
            ensureCapacity(1);
            buf[pos++] = '[';
        }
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
        if (state == STATE_ARRAY_NONEMPTY) {
            if (prettyPrint) {
                writeNewlineAndIndent(depth - 1);
            }
        } else if (state != STATE_ARRAY_EMPTY) {
            throw new IllegalStateException("cannot call endArray in current state");
        }
        if (cbuf != null) {
            ensureCharAsciiCapacity(1);
            cbuf[pos++] = ']';
        } else {
            ensureCapacity(1);
            buf[pos++] = ']';
        }
        depth--;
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
        if (cbuf != null) {
            JsonCharWriterOps.writeQuotedStringChar(this, name, prettyPrint ? 3 : 2);
        } else {
            writeQuotedString(name, prettyPrint ? 3 : 2);
        }
        setTopState(STATE_OBJECT_VALUE);
    }

    void writeRawAsciiFieldName(byte[] encodedKeyColon) {
        Objects.requireNonNull(encodedKeyColon, "encodedKeyColon");
        if (cbuf != null) {
            writeRawAsciiFieldNameChar(encodedKeyColon);
            return;
        }
        writeRawFieldNameCore(encodedKeyColon);
    }

    void writeRawFieldName(byte[] encodedKeyColon) {
        Objects.requireNonNull(encodedKeyColon, "encodedKeyColon");
        if (stringTarget) {
            JsonCharWriterOps.writeRawFieldNameString(this, encodedKeyColon);
            return;
        }
        writeRawFieldNameCore(encodedKeyColon);
    }

    void writeRawFieldNameCore(byte[] encodedKeyColon) {
        if (!prettyPrint && pendingAnyTypeUrl == null && depth > 0) {
            byte state = topState();
            if (state == STATE_OBJECT_NONEMPTY || state == STATE_OBJECT_EMPTY) {
                int comma = state == STATE_OBJECT_NONEMPTY ? 1 : 0;
                int keyLen = encodedKeyColon.length;
                int p = this.pos;
                if (keyLen <= bufLimit - p - comma) {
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

    void writeRawAsciiFieldNameChar(byte[] encodedKeyColon) {
        if (!prettyPrint && pendingAnyTypeUrl == null && depth > 0) {
            byte state = topState();
            if (state == STATE_OBJECT_NONEMPTY || state == STATE_OBJECT_EMPTY) {
                int comma = state == STATE_OBJECT_NONEMPTY ? 1 : 0;
                int keyLen = encodedKeyColon.length;
                int p = this.pos;
                char[] dst = this.cbuf;
                if (keyLen <= dst.length - p - comma
                    && p <= safeCharLimit
                    && keyLen + comma <= safeCharLimit - p) {
                    if (comma != 0) {
                        dst[p++] = ',';
                    }
                    int i = 0;
                    for (; i + 4 <= keyLen; i += 4) {
                        dst[p + i] = (char) encodedKeyColon[i];
                        dst[p + i + 1] = (char) encodedKeyColon[i + 1];
                        dst[p + i + 2] = (char) encodedKeyColon[i + 2];
                        dst[p + i + 3] = (char) encodedKeyColon[i + 3];
                    }
                    for (; i < keyLen; i++) {
                        dst[p + i] = (char) encodedKeyColon[i];
                    }
                    this.pos = p + keyLen;
                    setTopState(STATE_OBJECT_VALUE);
                    return;
                }
            }
        }
        JsonCharWriterOps.writeRawAsciiFieldNameCharSlow(this, encodedKeyColon);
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
        if (cbuf != null) {
            JsonCharWriterOps.writeFieldNameInt32Char(this, key);
            return;
        }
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
        if (cbuf != null) {
            JsonCharWriterOps.writeFieldNameUInt32Char(this, key);
            return;
        }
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
        if (cbuf != null) {
            JsonCharWriterOps.writeFieldNameInt64Char(this, key);
            return;
        }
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
        if (cbuf != null) {
            JsonCharWriterOps.writeFieldNameUInt64Char(this, key);
            return;
        }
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
        if (cbuf != null) {
            writeInt32Char(value);
            return;
        }
        int p = this.pos;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && bufLimit - p >= 12) {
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

    private void writeInt32Char(int value) {
        int p = this.pos;
        char[] dst = this.cbuf;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && dst.length - p >= 12
            && p <= safeCharLimit
            && safeCharLimit - p >= 12) {
            byte state = topState();
            if (state == STATE_OBJECT_VALUE
                || state == STATE_ARRAY_NONEMPTY
                || state == STATE_ARRAY_EMPTY) {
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
        JsonCharWriterOps.writeInt32CharSlow(this, value);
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
        if (cbuf != null) {
            writeUInt32Char(value);
            return;
        }
        int p = this.pos;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && bufLimit - p >= 12) {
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

    private void writeUInt32Char(int value) {
        int p = this.pos;
        char[] dst = this.cbuf;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && dst.length - p >= 12
            && p <= safeCharLimit
            && safeCharLimit - p >= 12) {
            byte state = topState();
            if (state == STATE_OBJECT_VALUE
                || state == STATE_ARRAY_NONEMPTY
                || state == STATE_ARRAY_EMPTY) {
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
        JsonCharWriterOps.writeUInt32CharSlow(this, value);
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
        if (cbuf != null) {
            writeInt64Char(value);
            return;
        }
        int p = this.pos;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && bufLimit - p >= 23) {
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

    private void writeInt64Char(long value) {
        int p = this.pos;
        char[] dst = this.cbuf;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && dst.length - p >= 23
            && p <= safeCharLimit
            && safeCharLimit - p >= 23) {
            byte state = topState();
            if (state == STATE_OBJECT_VALUE
                || state == STATE_ARRAY_NONEMPTY
                || state == STATE_ARRAY_EMPTY) {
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
        JsonCharWriterOps.writeInt64CharSlow(this, value);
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
        if (cbuf != null) {
            writeUInt64Char(value);
            return;
        }
        int p = this.pos;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && bufLimit - p >= 23) {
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

    private void writeUInt64Char(long value) {
        int p = this.pos;
        char[] dst = this.cbuf;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && dst.length - p >= 23
            && p <= safeCharLimit
            && safeCharLimit - p >= 23) {
            byte state = topState();
            if (state == STATE_OBJECT_VALUE
                || state == STATE_ARRAY_NONEMPTY
                || state == STATE_ARRAY_EMPTY) {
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
        JsonCharWriterOps.writeUInt64CharSlow(this, value);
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
        if (cbuf != null) {
            writeFloatChar(value);
            return;
        }
        int p = this.pos;
        byte[] b = this.buf;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && Float.isFinite(value)
            && bufLimit - p >= JsonDoubles.MAX_FLOAT_BYTES + 1) {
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

    private void writeFloatChar(float value) {
        int p = this.pos;
        char[] dst = this.cbuf;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && Float.isFinite(value)
            && dst.length - p >= JsonDoubles.MAX_FLOAT_BYTES + 1
            && p <= safeCharLimit
            && safeCharLimit - p >= JsonDoubles.MAX_FLOAT_BYTES + 1) {
            byte state = topState();
            if (state == STATE_OBJECT_VALUE
                || state == STATE_ARRAY_EMPTY
                || state == STATE_ARRAY_NONEMPTY) {
                if (state == STATE_ARRAY_NONEMPTY) {
                    dst[p++] = ',';
                } else {
                    setTopState(state == STATE_OBJECT_VALUE
                        ? STATE_OBJECT_NONEMPTY
                        : STATE_ARRAY_NONEMPTY);
                }
                byte[] ns = numScratch();
                int n = JsonDoubles.writeFloat(value, ns, 0);
                for (int i = 0; i < n; i++) {
                    dst[p + i] = (char) ns[i];
                }
                this.pos = p + n;
                return;
            }
        }
        JsonCharWriterOps.writeFloatCharSlow(this, value);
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
        byte[] tmp = numScratch();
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
        if (cbuf != null) {
            writeDoubleChar(value);
            return;
        }
        int p = this.pos;
        byte[] b = this.buf;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && Double.isFinite(value)
            && bufLimit - p >= JsonDoubles.MAX_DOUBLE_BYTES + 1) {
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

    private void writeDoubleChar(double value) {
        int p = this.pos;
        char[] dst = this.cbuf;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && Double.isFinite(value)
            && dst.length - p >= JsonDoubles.MAX_DOUBLE_BYTES + 1
            && p <= safeCharLimit
            && safeCharLimit - p >= JsonDoubles.MAX_DOUBLE_BYTES + 1) {
            byte state = topState();
            if (state == STATE_OBJECT_VALUE
                || state == STATE_ARRAY_EMPTY
                || state == STATE_ARRAY_NONEMPTY) {
                if (state == STATE_ARRAY_NONEMPTY) {
                    dst[p++] = ',';
                } else {
                    setTopState(state == STATE_OBJECT_VALUE
                        ? STATE_OBJECT_NONEMPTY
                        : STATE_ARRAY_NONEMPTY);
                }
                byte[] ns = numScratch();
                int n = JsonDoubles.writeDouble(value, ns, 0);
                for (int i = 0; i < n; i++) {
                    dst[p + i] = (char) ns[i];
                }
                this.pos = p + n;
                return;
            }
        }
        JsonCharWriterOps.writeDoubleCharSlow(this, value);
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
        byte[] tmp = numScratch();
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
        if (cbuf != null) {
            writeBoolChar(value);
            return;
        }
        int p = this.pos;
        byte[] b = this.buf;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && bufLimit - p >= 6) {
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

    private void writeBoolChar(boolean value) {
        int p = this.pos;
        char[] dst = this.cbuf;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && dst.length - p >= 6
            && p <= safeCharLimit
            && safeCharLimit - p >= 6) {
            byte state = topState();
            if (state == STATE_OBJECT_VALUE
                || state == STATE_ARRAY_EMPTY
                || state == STATE_ARRAY_NONEMPTY) {
                if (state == STATE_ARRAY_NONEMPTY) {
                    dst[p++] = ',';
                } else {
                    setTopState(state == STATE_OBJECT_VALUE
                        ? STATE_OBJECT_NONEMPTY
                        : STATE_ARRAY_NONEMPTY);
                }
                if (value) {
                    dst[p++] = 't';
                    dst[p++] = 'r';
                    dst[p++] = 'u';
                    dst[p++] = 'e';
                } else {
                    dst[p++] = 'f';
                    dst[p++] = 'a';
                    dst[p++] = 'l';
                    dst[p++] = 's';
                    dst[p++] = 'e';
                }
                this.pos = p;
                return;
            }
        }
        JsonCharWriterOps.writeBoolCharSlow(this, value);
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
        if (cbuf != null) {
            writeStringChar(value);
            return;
        }
        int len = value.length();
        int p = this.pos;
        byte[] b = this.buf;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && len <= bufLimit - p - 3) {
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

    private void writeStringChar(String value) {
        int len = value.length();
        int p = this.pos;
        char[] dst = this.cbuf;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && len <= dst.length - p - 3
            && p <= safeCharLimit
            && len <= safeCharLimit - p - 3) {
            byte state = topState();
            if (state == STATE_OBJECT_VALUE
                || state == STATE_ARRAY_EMPTY
                || state == STATE_ARRAY_NONEMPTY) {
                if (state == STATE_ARRAY_NONEMPTY) {
                    dst[p++] = ',';
                }
                dst[p++] = '"';
                if (len < 24) {
                    int i = 0;
                    while (i < len) {
                        char c = value.charAt(i);
                        if ((char) (c - 0x20) < 0xD7E0 && c != '"' && c != '\\') {
                            dst[p++] = c;
                            i++;
                        } else {
                            break;
                        }
                    }
                    if (i == len) {
                        dst[p++] = '"';
                        this.pos = p;
                    } else {
                        this.pos = p;
                        JsonCharWriterOps.writeQuotedStringSlowChar(this, value, i, 1);
                    }
                } else {
                    value.getChars(0, len, dst, p);
                    if (JsonCharStrings.validatePlainJsonChars(dst, p, p + len) >= 0) {
                        dst[p + len] = '"';
                        this.pos = p + len + 1;
                    } else {
                        this.pos = p;
                        JsonCharWriterOps.writeQuotedStringSlowChar(this, value, 0, 1);
                    }
                }
                if (state != STATE_ARRAY_NONEMPTY) {
                    setTopState(state == STATE_OBJECT_VALUE
                        ? STATE_OBJECT_NONEMPTY
                        : STATE_ARRAY_NONEMPTY);
                }
                return;
            }
        }
        JsonCharWriterOps.writeStringCharSlow(this, value);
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
        if (cbuf != null) {
            JsonCharWriterOps.writeBytesChar(this, value, offset, length);
            return;
        }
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
        if (cbuf != null) {
            JsonCharWriterOps.writeBytesChar(this, value);
            return;
        }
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
        if (cbuf != null) {
            JsonCharWriterOps.writeNullChar(this);
            return;
        }
        beforeScalarValue();
        writeAsciiLiteral(NULL_BYTES);
        finishValue();
    }

    void writeRawQuotedAscii(byte[] quotedBytes) {
        Objects.requireNonNull(quotedBytes, "quotedBytes");
        if (cbuf != null) {
            writeRawQuotedAsciiChar(quotedBytes);
            return;
        }
        int len = quotedBytes.length;
        int p = this.pos;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && len <= bufLimit - p - 1) {
            byte state = topState();
            if (state == STATE_OBJECT_VALUE
                || state == STATE_ARRAY_EMPTY
                || state == STATE_ARRAY_NONEMPTY) {
                byte[] dst = this.buf;
                if (state == STATE_ARRAY_NONEMPTY) {
                    dst[p++] = ',';
                } else {
                    setTopState(state == STATE_OBJECT_VALUE
                        ? STATE_OBJECT_NONEMPTY
                        : STATE_ARRAY_NONEMPTY);
                }
                System.arraycopy(quotedBytes, 0, dst, p, len);
                this.pos = p + len;
                return;
            }
        }
        writeRawQuotedAsciiSlow(quotedBytes);
    }

    private void writeRawQuotedAsciiChar(byte[] quotedBytes) {
        int len = quotedBytes.length;
        int p = this.pos;
        char[] dst = this.cbuf;
        if (!prettyPrint
            && pendingAnyTypeUrl == null
            && depth > 0
            && len <= dst.length - p - 1
            && p <= safeCharLimit
            && len <= safeCharLimit - p - 1) {
            byte state = topState();
            if (state == STATE_OBJECT_VALUE
                || state == STATE_ARRAY_EMPTY
                || state == STATE_ARRAY_NONEMPTY) {
                if (state == STATE_ARRAY_NONEMPTY) {
                    dst[p++] = ',';
                } else {
                    setTopState(state == STATE_OBJECT_VALUE
                        ? STATE_OBJECT_NONEMPTY
                        : STATE_ARRAY_NONEMPTY);
                }
                for (int i = 0; i < len; i++) {
                    dst[p + i] = (char) quotedBytes[i];
                }
                this.pos = p + len;
                return;
            }
        }
        JsonCharWriterOps.writeRawQuotedAsciiChar(this, quotedBytes);
    }

    private void writeRawQuotedAsciiSlow(byte[] quotedBytes) {
        beforeScalarValue();
        ensureCapacity(quotedBytes.length);
        System.arraycopy(quotedBytes, 0, buf, pos, quotedBytes.length);
        pos += quotedBytes.length;
        finishValue();
    }

    // ---- Any inline SPI (package-private, exposed via JsonSpi) ----

    void beginAnyObject(String typeUrl) {
        Objects.requireNonNull(typeUrl, "typeUrl");
        if (pendingAnyTypeUrl != null) {
            throw new IllegalStateException("previous beginAnyObject was not consumed");
        }
        checkValuePosition();
        this.pendingAnyTypeUrl = typeUrl;
    }

    void endAnyObject() {
        if (pendingAnyTypeUrl != null) {
            pendingAnyTypeUrl = null;
            throw ProtoException.encodeError("Any delegate codec did not write a JSON object");
        }
    }

    void abortAnyObject() {
        this.pendingAnyTypeUrl = null;
    }

    // ---- Output ----

    /**
     * Returns an exact copy of the encoded UTF-8 JSON bytes.
     *
     * @return encoded UTF-8 bytes
     */
    public byte[] toUtf8Bytes() {
        ensureFinished();
        if (stringTarget) {
            return JsonCharWriterOps.toUtf8BytesString(this);
        }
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
        if (cbuf != null) {
            return new String(cbuf, 0, len);
        }
        if (stringTarget) {
            return new String(buf, 0, len, StandardCharsets.ISO_8859_1);
        }
        return new String(buf, 0, len, StandardCharsets.UTF_8);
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
        if (stringTarget) {
            JsonCharWriterOps.writeToString(this, out);
            return;
        }
        if (pos > 0) {
            out.write(buf, 0, pos);
        }
    }

    // ---- Internal state & buffer management ----

    private int currentBytePos() {
        return stringTarget ? utf8Size() : pos;
    }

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

    void setTopState(byte state) {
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

    void beforeScalarValue() {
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

    void beforeScalarValueWithCharAsciiCapacity(int scalarLen) {
        checkNoPendingAnyForNonObject();
        checkValuePosition();
        if (depth > 0) {
            byte state = topState();
            if (state == STATE_ARRAY_EMPTY) {
                if (prettyPrint) {
                    JsonCharWriterOps.writeNewlineAndIndentChar(this, depth);
                }
                ensureCharAsciiCapacity(scalarLen);
                return;
            }
            if (state == STATE_ARRAY_NONEMPTY) {
                if (prettyPrint) {
                    JsonCharWriterOps.writeCommaNewlineAndIndentChar(this, depth);
                    ensureCharAsciiCapacity(scalarLen);
                } else {
                    ensureCharAsciiCapacity(scalarLen + 1);
                    cbuf[pos++] = ',';
                }
                return;
            }
        }
        ensureCharAsciiCapacity(scalarLen);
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
            } else if (cbuf != null) {
                ensureCharAsciiCapacity(1);
                cbuf[pos++] = ',';
            } else {
                ensureCapacity(1);
                buf[pos++] = ',';
            }
        }
    }

    void finishValue() {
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

    void beforeFieldName() {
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
            } else if (cbuf != null) {
                ensureCharAsciiCapacity(1);
                cbuf[pos++] = ',';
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
                "JSON nesting depth exceeds max stack capacity " + cap + " at byte " + currentBytePos());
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
        if (cbuf != null) {
            JsonCharWriterOps.writeNewlineAndIndentChar(this, level);
            return;
        }
        long spaces = (long) level * 2L;
        ensureCapacityLong(1L + spaces);
        buf[pos++] = '\n';
        writeIndentSpaces((int) spaces);
    }

    private void writeCommaNewlineAndIndent(int level) {
        if (cbuf != null) {
            JsonCharWriterOps.writeCommaNewlineAndIndentChar(this, level);
            return;
        }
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
        if (latin1MaxPos - pos < overhead || len > latin1MaxPos - pos - overhead) {
            throw ProtoException.limitExceeded(
                "JSON output exceeds max size " + maxMessageSize + " at byte " + currentBytePos());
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
        if (stringTarget) {
            JsonCharWriterOps.writeQuotedStringLatin1OrPromote(this, s, i, suffixLen);
            return;
        }
        int len = s.length();
        // Fast chunked path: reserve worst-case 3 B/char + 1 B (for a surrogate pair straddling
        // chunkEnd) + suffixLen when well within maxMessageSize.
        while (i < len) {
            int chunkLen = Math.min(256, len - i);
            int chunkEnd = i + chunkLen;
            int budget = chunkLen * 3 + 1 + suffixLen;
            if (budget > latin1MaxPos - this.pos) {
                break;
            }
            ensureCapacity(budget);
            byte[] dst = this.buf;
            int dp = this.pos;
            while (i < chunkEnd) {
                char c = s.charAt(i++);
                if (((char) (c - 0x20) < 0x60) && c != '"' && c != '\\') {
                    dst[dp++] = (byte) c;
                } else if (c < 128) {
                    byte esc = JsonStrings.ESCAPE_TABLE[c];
                    if (esc == 'u') {
                        this.pos = dp;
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
                        break;
                    }
                    dst[dp++] = '\\';
                    dst[dp++] = esc;
                } else if (c < 0x800) {
                    dst[dp++] = (byte) (0xC0 | (c >>> 6));
                    dst[dp++] = (byte) (0x80 | (c & 0x3F));
                } else if (Character.isSurrogate(c)) {
                    if (Character.isHighSurrogate(c)
                        && i < len
                        && Character.isLowSurrogate(s.charAt(i))) {
                        int cp = Character.toCodePoint(c, s.charAt(i++));
                        dst[dp++] = (byte) (0xF0 | (cp >>> 18));
                        dst[dp++] = (byte) (0x80 | ((cp >>> 12) & 0x3F));
                        dst[dp++] = (byte) (0x80 | ((cp >>> 6) & 0x3F));
                        dst[dp++] = (byte) (0x80 | (cp & 0x3F));
                    } else {
                        throw ProtoException.encodeError(
                            "unpaired UTF-16 surrogate in string at char " + (i - 1));
                    }
                } else {
                    dst[dp++] = (byte) (0xE0 | (c >>> 12));
                    dst[dp++] = (byte) (0x80 | ((c >>> 6) & 0x3F));
                    dst[dp++] = (byte) (0x80 | (c & 0x3F));
                }
            }
            this.pos = dp;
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

    void promoteToCharBuffer(int extraChars) {
        int p = this.pos;
        int cap = Math.min(maxMessageSize, MAX_ARRAY_SIZE);
        long minCapLong = (long) p + Math.max(extraChars, 0);
        if (minCapLong > cap) {
            throw ProtoException.limitExceeded(
                "JSON output exceeds max array capacity " + cap + " at byte " + currentBytePos());
        }
        int target = (int) Math.min(Math.max(Math.max((long) sizeHint, minCapLong), INITIAL_BUF_CAPACITY), cap);
        if (target < p) {
            target = p;
        }
        char[] c = new char[target];
        byte[] src = this.buf;
        for (int k = 0; k < p; k++) {
            c[k] = (char) (src[k] & 0xFF);
        }
        this.cbuf = c;
        this.buf = null;
        this.bufLimit = 0;
        this.utf8CountedUpTo = p;
    }

    void addLatin1ExtraBytes(int extra) {
        if (extra != 0) {
            utf8ExtraBytes += extra;
            latin1MaxPos -= extra;
            if (bufLimit > latin1MaxPos) {
                bufLimit = latin1MaxPos;
            }
        }
    }

    void ensureCapacityLong(long needed) {
        if (needed > (long) (latin1MaxPos - pos)) {
            throw ProtoException.limitExceeded(
                "JSON output exceeds max size " + maxMessageSize + " at byte " + currentBytePos());
        }
        ensureCapacity((int) needed);
    }

    void ensureCapacity(int needed) {
        // Invariant: whenever cbuf == null, bufLimit == Math.min(buf.length, latin1MaxPos),
        // so needed <= bufLimit - pos guarantees both array bounds and UTF-8 maxMessageSize.
        if (needed <= bufLimit - pos) {
            return;
        }
        growBuffer(needed);
    }

    private void growBuffer(int needed) {
        if (needed > latin1MaxPos - pos) {
            throw ProtoException.limitExceeded(
                "JSON output exceeds max size " + maxMessageSize + " at byte " + currentBytePos());
        }
        int minCapacity = pos + needed;
        int cap = Math.min(latin1MaxPos, MAX_ARRAY_SIZE);
        if (minCapacity > cap) {
            throw ProtoException.limitExceeded(
                "JSON output exceeds max array capacity " + cap + " at byte " + currentBytePos());
        }
        int curLen = buf.length;
        int newCap;
        if (stringTarget && curLen < sizeHint) {
            newCap = Math.min(Math.max(sizeHint, minCapacity), cap);
        } else {
            newCap = curLen == 0
                ? Math.min(INITIAL_BUF_CAPACITY, cap)
                : (curLen < 65_536 ? curLen << 1 : curLen + (curLen >>> 1));
            if (newCap < 0 || newCap > cap) {
                newCap = cap;
            }
            if (newCap < minCapacity) {
                newCap = minCapacity;
            }
        }
        buf = Arrays.copyOf(buf, newCap);
        bufLimit = newCap;
    }

    void ensureCharAsciiCapacityLong(long needed) {
        if (pos > safeCharLimit || needed > (long) (safeCharLimit - pos)) {
            syncUtf8Count();
            long curUtf8 = (long) pos + utf8ExtraBytes;
            if (needed > (long) maxMessageSize - curUtf8) {
                throw ProtoException.limitExceeded(
                    "JSON output exceeds max size " + maxMessageSize + " at byte " + curUtf8);
            }
        }
        ensureCharBufferCapacity((int) needed);
    }

    void ensureCharAsciiCapacity(int needed) {
        if (pos > safeCharLimit || needed > safeCharLimit - pos) {
            syncUtf8Count();
            long curUtf8 = (long) pos + utf8ExtraBytes;
            if (needed > (long) maxMessageSize - curUtf8) {
                throw ProtoException.limitExceeded(
                    "JSON output exceeds max size " + maxMessageSize + " at byte " + curUtf8);
            }
        }
        ensureCharBufferCapacity(needed);
    }

    void ensureCharBufferCapacity(int needed) {
        if (needed <= cbuf.length - pos) {
            return;
        }
        growCharBuffer(needed);
    }

    private void growCharBuffer(int needed) {
        long minCapLong = (long) pos + needed;
        int cap = Math.min(maxMessageSize, MAX_ARRAY_SIZE);
        if (minCapLong > cap) {
            throw ProtoException.limitExceeded(
                "JSON output exceeds max array capacity " + cap + " at byte " + currentBytePos());
        }
        int minCapacity = (int) minCapLong;
        int curLen = cbuf.length;
        int newCap = curLen == 0
            ? Math.min(INITIAL_BUF_CAPACITY, cap)
            : (curLen < 65_536 ? curLen << 1 : curLen + (curLen >>> 1));
        if (newCap < 0 || newCap > cap) {
            newCap = cap;
        }
        if (newCap < minCapacity) {
            newCap = minCapacity;
        }
        cbuf = Arrays.copyOf(cbuf, newCap);
    }

    // ---- WKT SPI (package-private, exposed via JsonSpi) ----

    boolean hasPendingAny() {
        return pendingAnyTypeUrl != null;
    }

    byte currentTopState() {
        return topState();
    }

    void prepareScalarBytes(int len) {
        beforeScalarValueWithCapacity(len);
    }

    void writeTimestamp(
        int year, int month, int day,
        int hour, int minute, int second,
        int fracValue, int fracDigits) {
        JsonWktWriterOps.writeTimestamp(
            this, year, month, day, hour, minute, second, fracValue, fracDigits);
    }

    void writeDuration(
        boolean negative, long absSeconds,
        int fracValue, int fracDigits) {
        JsonWktWriterOps.writeDuration(this, negative, absSeconds, fracValue, fracDigits);
    }
}

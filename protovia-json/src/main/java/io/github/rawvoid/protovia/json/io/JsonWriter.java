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
    private static final int UTF16_STAGING_SIZE = 256;
    private static final int UTF16_PRETTY_STAGING_SIZE = 2048;
    private static final int UTF16_SB_THRESHOLD = 512;
    private static final int UTF16_MIN_DIRECT_CAPACITY = 64;
    private static final int MAX_ARRAY_SIZE = Integer.MAX_VALUE - 8;

    static final byte STATE_ROOT_AFTER = 0;
    static final byte STATE_OBJECT_EMPTY = 1;
    static final byte STATE_OBJECT_NONEMPTY = 2;
    static final byte STATE_OBJECT_VALUE = 3;
    static final byte STATE_ARRAY_EMPTY = 4;
    static final byte STATE_ARRAY_NONEMPTY = 5;
    static final byte STATE_ROOT_BEFORE = 6;
    private static final byte SLOW_FLAG = (byte) 0x80;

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
    final int maxDepth;
    final int fastMaxDepth;
    final boolean prettyPrint;
    final boolean stringTarget;
    final int sizeHint;

    byte[] buf;
    char[] cbuf;
    StringBuilder sb;
    boolean sbExpanded;
    boolean directCharMode;
    int pos;
    int bufLimit;
    int cbufSafeLimit;
    int latin1MaxPos;
    // Cached top container/root state in bits 0..6, folded with SLOW_FLAG (0x80) in bit 7.
    byte state;
    byte slowMask;
    private long stateBits;
    private byte[] overflowStack;
    int depth;
    private String pendingAnyTypeUrl;
    int utf8ExtraBytes;
    int utf8CountedUpTo;
    private byte[] numScratch;

    private JsonWriter(JsonOptions options, int initialCapacity, boolean stringTarget, boolean expectUtf16) {
        this.options = options;
        ProtoLimits limits = options.limits();
        this.maxMessageSize = limits.maxMessageSize();
        this.safeCharLimit = this.maxMessageSize / 3;
        this.maxDepth = limits.maxDepth();
        this.fastMaxDepth = Math.min(16, this.maxDepth);
        this.prettyPrint = options.prettyPrint();
        this.stringTarget = stringTarget;
        int clamped = Math.min(initialCapacity, Math.min(maxMessageSize, MAX_ARRAY_SIZE));
        this.sizeHint = clamped;
        this.latin1MaxPos = this.maxMessageSize;
        if (stringTarget && expectUtf16) {
            this.slowMask = SLOW_FLAG;
            this.state = (byte) (STATE_ROOT_BEFORE | SLOW_FLAG);
            if (clamped < UTF16_SB_THRESHOLD) {
                int cap = Math.max(clamped, UTF16_MIN_DIRECT_CAPACITY);
                this.directCharMode = true;
                this.cbuf = new char[cap];
                this.cbufSafeLimit = Math.min(cap, this.safeCharLimit);
            } else {
                int staging = this.prettyPrint
                    ? Math.min(UTF16_PRETTY_STAGING_SIZE, clamped)
                    : UTF16_STAGING_SIZE;
                this.cbuf = new char[staging];
                this.cbufSafeLimit = Math.min(staging, this.safeCharLimit);
            }
        } else {
            this.slowMask = this.prettyPrint ? SLOW_FLAG : 0;
            this.state = (byte) (STATE_ROOT_BEFORE | this.slowMask);
            this.buf = new byte[clamped];
            this.bufLimit = clamped;
        }
    }

    /**
     * Creates a writer with {@link JsonOptions#DEFAULT}.
     *
     * @return new writer
     */
    public static JsonWriter of() {
        return new JsonWriter(JsonOptions.DEFAULT, INITIAL_BUF_CAPACITY, false, false);
    }

    /**
     * Creates a writer with explicit {@code options}.
     *
     * @param options non-null JSON options
     * @return new writer
     */
    public static JsonWriter of(JsonOptions options) {
        Objects.requireNonNull(options, "options");
        return new JsonWriter(options, INITIAL_BUF_CAPACITY, false, false);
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
        return new JsonWriter(options, initialCapacity, false, false);
    }

    static JsonWriter forString(JsonOptions options, int initialCapacity) {
        return forString(options, initialCapacity, false);
    }

    static JsonWriter forString(JsonOptions options, int initialCapacity, boolean expectUtf16) {
        Objects.requireNonNull(options, "options");
        if (initialCapacity < 0) {
            throw new IllegalArgumentException(
                "initialCapacity must be non-negative: " + initialCapacity);
        }
        return new JsonWriter(options, initialCapacity, true, expectUtf16);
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

    int sbLen() {
        StringBuilder s = this.sb;
        return s != null ? s.length() : 0;
    }

    int totalChars() {
        StringBuilder s = this.sb;
        return (s != null ? s.length() : 0) + this.pos;
    }

    int utf8Size() {
        if (cbuf != null) {
            syncUtf8Count();
            return totalChars() + utf8ExtraBytes;
        }
        return pos + utf8ExtraBytes;
    }

    void syncUtf8Count() {
        int counted = this.utf8CountedUpTo;
        StringBuilder s = this.sb;
        int sl = s != null ? s.length() : 0;
        int total = sl + this.pos;
        if (counted < total) {
            if (counted < sl) {
                this.utf8ExtraBytes += (int) JsonCharStrings.countUtf8ExtraBytes(s, counted, sl);
                counted = sl;
            }
            if (counted < total) {
                this.utf8ExtraBytes += (int) JsonCharStrings.countUtf8ExtraBytes(
                    this.cbuf, counted - sl, this.pos);
            }
            this.utf8CountedUpTo = total;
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
        byte s = this.state;
        int d = this.depth;
        int p = this.pos;
        if (s >= STATE_OBJECT_VALUE && d < fastMaxDepth && bufLimit - p >= 2) {
            byte[] b = this.buf;
            if (s == STATE_ARRAY_NONEMPTY) {
                b[p++] = ',';
            }
            b[p++] = '{';
            this.pos = p;
            if (d > 0) {
                long parent = s == STATE_OBJECT_VALUE ? STATE_OBJECT_NONEMPTY : STATE_ARRAY_NONEMPTY;
                int shift = (d - 1) << 2;
                this.stateBits = (this.stateBits & ~(0xFL << shift)) | (parent << shift);
            }
            this.depth = d + 1;
            this.state = STATE_OBJECT_EMPTY;
            return;
        }
        beginObjectSlow();
    }

    private void beginObjectSlow() {
        checkValuePosition();
        if (depth >= maxDepth) {
            throw ProtoException.limitExceeded(
                "JSON nesting depth exceeds max depth " + maxDepth + " at byte " + currentBytePos());
        }
        String anyTypeUrl = this.pendingAnyTypeUrl;
        if (anyTypeUrl != null) {
            this.pendingAnyTypeUrl = null;
            syncSlowMask();
        }

        writeArrayPrefixIfNeeded();
        finishValue();
        if (cbuf != null) {
            int p = this.pos;
            if (p < this.cbufSafeLimit) {
                cbuf[p] = '{';
                this.pos = p + 1;
            } else {
                ensureCharAsciiCapacity(1);
                cbuf[pos++] = '{';
            }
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
        byte s = this.state;
        int p = this.pos;
        int d = this.depth;
        if ((s == STATE_OBJECT_NONEMPTY || s == STATE_OBJECT_EMPTY) && p < bufLimit && d <= 16) {
            this.buf[p] = '}';
            this.pos = p + 1;
            int nd = d - 1;
            this.depth = nd;
            this.state = nd == 0
                ? STATE_ROOT_AFTER
                : (byte) ((this.stateBits >>> ((nd - 1) << 2)) & 0xFL);
            return;
        }
        endObjectSlow();
    }

    private void endObjectSlow() {
        if (pendingAnyTypeUrl != null) {
            throw new IllegalStateException("pending Any object was not started before endObject");
        }
        if (depth == 0) {
            throw new IllegalStateException("not inside a JSON object");
        }
        byte s = topState();
        if (s == STATE_OBJECT_NONEMPTY) {
            if (prettyPrint) {
                writeNewlineAndIndent(depth - 1);
            }
        } else if (s != STATE_OBJECT_EMPTY) {
            throw new IllegalStateException("cannot call endObject in current state");
        }
        if (cbuf != null) {
            int p = this.pos;
            if (p < this.cbufSafeLimit) {
                cbuf[p] = '}';
                this.pos = p + 1;
            } else {
                ensureCharAsciiCapacity(1);
                cbuf[pos++] = '}';
            }
        } else {
            ensureCapacity(1);
            buf[pos++] = '}';
        }
        popContainer();
    }

    /**
     * Begins a JSON array ({@code '['}).
     */
    public void beginArray() {
        byte s = this.state;
        int d = this.depth;
        int p = this.pos;
        if (s >= STATE_OBJECT_VALUE && d < fastMaxDepth && bufLimit - p >= 2) {
            byte[] b = this.buf;
            if (s == STATE_ARRAY_NONEMPTY) {
                b[p++] = ',';
            }
            b[p++] = '[';
            this.pos = p;
            if (d > 0) {
                long parent = s == STATE_OBJECT_VALUE ? STATE_OBJECT_NONEMPTY : STATE_ARRAY_NONEMPTY;
                int shift = (d - 1) << 2;
                this.stateBits = (this.stateBits & ~(0xFL << shift)) | (parent << shift);
            }
            this.depth = d + 1;
            this.state = STATE_ARRAY_EMPTY;
            return;
        }
        beginArraySlow();
    }

    private void beginArraySlow() {
        checkNoPendingAnyForNonObject();
        checkValuePosition();
        if (depth >= maxDepth) {
            throw ProtoException.limitExceeded(
                "JSON nesting depth exceeds max depth " + maxDepth + " at byte " + currentBytePos());
        }
        writeArrayPrefixIfNeeded();
        finishValue();
        if (cbuf != null) {
            int p = this.pos;
            if (p < this.cbufSafeLimit) {
                cbuf[p] = '[';
                this.pos = p + 1;
            } else {
                ensureCharAsciiCapacity(1);
                cbuf[pos++] = '[';
            }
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
        byte s = this.state;
        int p = this.pos;
        int d = this.depth;
        if ((s == STATE_ARRAY_NONEMPTY || s == STATE_ARRAY_EMPTY) && p < bufLimit && d <= 16) {
            this.buf[p] = ']';
            this.pos = p + 1;
            int nd = d - 1;
            this.depth = nd;
            this.state = nd == 0
                ? STATE_ROOT_AFTER
                : (byte) ((this.stateBits >>> ((nd - 1) << 2)) & 0xFL);
            return;
        }
        endArraySlow();
    }

    private void endArraySlow() {
        if (pendingAnyTypeUrl != null) {
            throw new IllegalStateException("pending Any object was not started before endArray");
        }
        if (depth == 0) {
            throw new IllegalStateException("not inside a JSON array");
        }
        byte s = topState();
        if (s == STATE_ARRAY_NONEMPTY) {
            if (prettyPrint) {
                writeNewlineAndIndent(depth - 1);
            }
        } else if (s != STATE_ARRAY_EMPTY) {
            throw new IllegalStateException("cannot call endArray in current state");
        }
        if (cbuf != null) {
            int p = this.pos;
            if (p < this.cbufSafeLimit) {
                cbuf[p] = ']';
                this.pos = p + 1;
            } else {
                ensureCharAsciiCapacity(1);
                cbuf[pos++] = ']';
            }
        } else {
            ensureCapacity(1);
            buf[pos++] = ']';
        }
        popContainer();
    }

    // ---- Field names ----

    /**
     * Writes an escaped object field name followed by {@code ':'} (and a space when pretty-printing).
     *
     * @param name non-null field name
     */
    public void writeFieldName(String name) {
        Objects.requireNonNull(name, "name");
        byte s = this.state;
        if (s == STATE_OBJECT_NONEMPTY || s == STATE_OBJECT_EMPTY) {
            int len = name.length();
            int p = this.pos;
            int comma = s == STATE_OBJECT_NONEMPTY ? 1 : 0;
            if (len <= bufLimit - p - comma - 3) {
                byte[] b = this.buf;
                if (comma != 0) {
                    b[p++] = ',';
                }
                b[p++] = '"';
                int i = 0;
                while (i < len) {
                    char c = name.charAt(i);
                    if ((char) (c - 0x20) < 0x60 && c != '"' && c != '\\') {
                        b[p++] = (byte) c;
                        i++;
                    } else {
                        break;
                    }
                }
                if (i == len) {
                    b[p++] = '"';
                    b[p++] = ':';
                    this.pos = p;
                    this.state = STATE_OBJECT_VALUE;
                } else {
                    this.pos = p;
                    writeQuotedStringSlow(name, i, 2);
                    setTopState(STATE_OBJECT_VALUE);
                }
                return;
            }
        }
        writeFieldNameSlow(name);
    }

    private void writeFieldNameSlow(String name) {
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
        byte s = this.state;
        if (s == STATE_OBJECT_NONEMPTY || s == STATE_OBJECT_EMPTY) {
            int comma = s == STATE_OBJECT_NONEMPTY ? 1 : 0;
            int keyLen = encodedKeyColon.length;
            int p = this.pos;
            if (keyLen <= bufLimit - p - comma) {
                byte[] dst = this.buf;
                if (comma != 0) {
                    dst[p++] = ',';
                }
                System.arraycopy(encodedKeyColon, 0, dst, p, keyLen);
                this.pos = p + keyLen;
                this.state = STATE_OBJECT_VALUE;
                return;
            }
        }
        writeRawAsciiFieldNameSlow(encodedKeyColon);
    }

    void writeRawAsciiFieldNameSlow(byte[] encodedKeyColon) {
        if (cbuf != null) {
            if (pendingAnyTypeUrl == null) {
                byte s = topState();
                if (s == STATE_OBJECT_NONEMPTY || s == STATE_OBJECT_EMPTY) {
                    boolean comma = s == STATE_OBJECT_NONEMPTY;
                    int keyLen = encodedKeyColon.length;
                    int p = this.pos;
                    if (!prettyPrint) {
                        int commaLen = comma ? 1 : 0;
                        if (keyLen > this.cbufSafeLimit - p - commaLen) {
                            if (p == 0 || this.directCharMode || keyLen > this.cbuf.length - commaLen) {
                                JsonCharWriterOps.writeRawAsciiFieldNameCharSlow(this, encodedKeyColon);
                                return;
                            }
                            flushCharBuffer();
                            p = 0;
                            if (keyLen > this.cbufSafeLimit - commaLen) {
                                JsonCharWriterOps.writeRawAsciiFieldNameCharSlow(this, encodedKeyColon);
                                return;
                            }
                        }
                        char[] dst = this.cbuf;
                        if (comma) {
                            dst[p++] = ',';
                        }
                        for (int i = 0; i < keyLen; i++) {
                            dst[p + i] = (char) encodedKeyColon[i];
                        }
                        this.pos = p + keyLen;
                        setTopState(STATE_OBJECT_VALUE);
                        return;
                    }
                    int d = this.depth;
                    if (d <= 32) {
                        int spaces = d << 1;
                        int overhead = (comma ? 2 : 1) + spaces + 1;
                        if (keyLen > this.cbufSafeLimit - p - overhead) {
                            if (p == 0 || this.directCharMode || keyLen > this.cbuf.length - overhead) {
                                JsonCharWriterOps.writeRawAsciiFieldNameCharSlow(this, encodedKeyColon);
                                return;
                            }
                            flushCharBuffer();
                            p = 0;
                            if (keyLen > this.cbufSafeLimit - overhead) {
                                JsonCharWriterOps.writeRawAsciiFieldNameCharSlow(this, encodedKeyColon);
                                return;
                            }
                        }
                        char[] dst = this.cbuf;
                        if (comma) {
                            dst[p++] = ',';
                        }
                        dst[p++] = '\n';
                        System.arraycopy(JsonCharWriterOps.INDENT_SPACES, 0, dst, p, spaces);
                        p += spaces;
                        for (int i = 0; i < keyLen; i++) {
                            dst[p + i] = (char) encodedKeyColon[i];
                        }
                        p += keyLen;
                        dst[p++] = ' ';
                        this.pos = p;
                        setTopState(STATE_OBJECT_VALUE);
                        return;
                    }
                }
            }
            JsonCharWriterOps.writeRawAsciiFieldNameCharSlow(this, encodedKeyColon);
            return;
        }
        writeRawFieldNameSlow(encodedKeyColon);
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
        byte s = this.state;
        if (s == STATE_OBJECT_NONEMPTY || s == STATE_OBJECT_EMPTY) {
            int comma = s == STATE_OBJECT_NONEMPTY ? 1 : 0;
            int keyLen = encodedKeyColon.length;
            int p = this.pos;
            if (keyLen <= bufLimit - p - comma) {
                byte[] dst = this.buf;
                if (comma != 0) {
                    dst[p++] = ',';
                }
                System.arraycopy(encodedKeyColon, 0, dst, p, keyLen);
                this.pos = p + keyLen;
                this.state = STATE_OBJECT_VALUE;
                return;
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
        byte s = this.state;
        int p = this.pos;
        if (s >= STATE_OBJECT_VALUE && s <= STATE_ARRAY_NONEMPTY && bufLimit - p >= 12) {
            byte[] dst = this.buf;
            if (s == STATE_ARRAY_NONEMPTY) {
                dst[p++] = ',';
            } else {
                this.state = s == STATE_OBJECT_VALUE
                    ? STATE_OBJECT_NONEMPTY
                    : STATE_ARRAY_NONEMPTY;
            }
            this.pos = JsonNumbers.writeInt32(value, dst, p);
            return;
        }
        writeInt32Slow(value);
    }

    private void writeInt32Char(int value) {
        int p = this.pos;
        if (pendingAnyTypeUrl == null && this.cbufSafeLimit - p >= 12) {
            byte s = topState();
            if (s == STATE_OBJECT_VALUE
                || (!prettyPrint && (s == STATE_ARRAY_EMPTY || s == STATE_ARRAY_NONEMPTY))) {
                char[] dst = this.cbuf;
                if (s == STATE_ARRAY_NONEMPTY) {
                    dst[p++] = ',';
                } else {
                    setTopState(s == STATE_OBJECT_VALUE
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
        if (cbuf != null) {
            writeInt32Char(value);
            return;
        }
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
        byte s = this.state;
        int p = this.pos;
        if (s >= STATE_OBJECT_VALUE && s <= STATE_ARRAY_NONEMPTY && bufLimit - p >= 12) {
            byte[] dst = this.buf;
            if (s == STATE_ARRAY_NONEMPTY) {
                dst[p++] = ',';
            } else {
                this.state = s == STATE_OBJECT_VALUE
                    ? STATE_OBJECT_NONEMPTY
                    : STATE_ARRAY_NONEMPTY;
            }
            this.pos = JsonNumbers.writeUInt32(value, dst, p);
            return;
        }
        writeUInt32Slow(value);
    }

    private void writeUInt32Char(int value) {
        int p = this.pos;
        if (pendingAnyTypeUrl == null && this.cbufSafeLimit - p >= 12) {
            byte s = topState();
            if (s == STATE_OBJECT_VALUE
                || (!prettyPrint && (s == STATE_ARRAY_EMPTY || s == STATE_ARRAY_NONEMPTY))) {
                char[] dst = this.cbuf;
                if (s == STATE_ARRAY_NONEMPTY) {
                    dst[p++] = ',';
                } else {
                    setTopState(s == STATE_OBJECT_VALUE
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
        if (cbuf != null) {
            writeUInt32Char(value);
            return;
        }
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
        byte s = this.state;
        int p = this.pos;
        if (s >= STATE_OBJECT_VALUE && s <= STATE_ARRAY_NONEMPTY && bufLimit - p >= 23) {
            byte[] dst = this.buf;
            if (s == STATE_ARRAY_NONEMPTY) {
                dst[p++] = ',';
            } else {
                this.state = s == STATE_OBJECT_VALUE
                    ? STATE_OBJECT_NONEMPTY
                    : STATE_ARRAY_NONEMPTY;
            }
            dst[p++] = '"';
            p = JsonNumbers.writeInt64(value, dst, p);
            dst[p++] = '"';
            this.pos = p;
            return;
        }
        writeInt64Slow(value);
    }

    private void writeInt64Char(long value) {
        int p = this.pos;
        if (pendingAnyTypeUrl == null && this.cbufSafeLimit - p >= 23) {
            byte s = topState();
            if (s == STATE_OBJECT_VALUE
                || (!prettyPrint && (s == STATE_ARRAY_EMPTY || s == STATE_ARRAY_NONEMPTY))) {
                char[] dst = this.cbuf;
                if (s == STATE_ARRAY_NONEMPTY) {
                    dst[p++] = ',';
                } else {
                    setTopState(s == STATE_OBJECT_VALUE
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
        if (cbuf != null) {
            writeInt64Char(value);
            return;
        }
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
        byte s = this.state;
        int p = this.pos;
        if (s >= STATE_OBJECT_VALUE && s <= STATE_ARRAY_NONEMPTY && bufLimit - p >= 23) {
            byte[] dst = this.buf;
            if (s == STATE_ARRAY_NONEMPTY) {
                dst[p++] = ',';
            } else {
                this.state = s == STATE_OBJECT_VALUE
                    ? STATE_OBJECT_NONEMPTY
                    : STATE_ARRAY_NONEMPTY;
            }
            dst[p++] = '"';
            p = JsonNumbers.writeUInt64(value, dst, p);
            dst[p++] = '"';
            this.pos = p;
            return;
        }
        writeUInt64Slow(value);
    }

    private void writeUInt64Char(long value) {
        int p = this.pos;
        if (pendingAnyTypeUrl == null && this.cbufSafeLimit - p >= 23) {
            byte s = topState();
            if (s == STATE_OBJECT_VALUE
                || (!prettyPrint && (s == STATE_ARRAY_EMPTY || s == STATE_ARRAY_NONEMPTY))) {
                char[] dst = this.cbuf;
                if (s == STATE_ARRAY_NONEMPTY) {
                    dst[p++] = ',';
                } else {
                    setTopState(s == STATE_OBJECT_VALUE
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
        if (cbuf != null) {
            writeUInt64Char(value);
            return;
        }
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
        byte s = this.state;
        int p = this.pos;
        if (s >= STATE_OBJECT_VALUE
            && s <= STATE_ARRAY_NONEMPTY
            && Float.isFinite(value)
            && bufLimit - p >= JsonDoubles.MAX_FLOAT_BYTES + 1) {
            byte[] b = this.buf;
            if (s == STATE_ARRAY_NONEMPTY) {
                b[p++] = ',';
            } else {
                this.state = s == STATE_OBJECT_VALUE
                    ? STATE_OBJECT_NONEMPTY
                    : STATE_ARRAY_NONEMPTY;
            }
            this.pos = JsonDoubles.writeFloat(value, b, p);
            return;
        }
        writeFloatSlow(value);
    }

    private void writeFloatChar(float value) {
        int p = this.pos;
        if (pendingAnyTypeUrl == null
            && Float.isFinite(value)
            && this.cbufSafeLimit - p >= JsonDoubles.MAX_FLOAT_BYTES + 1) {
            byte s = topState();
            if (s == STATE_OBJECT_VALUE
                || (!prettyPrint && (s == STATE_ARRAY_EMPTY || s == STATE_ARRAY_NONEMPTY))) {
                char[] dst = this.cbuf;
                if (s == STATE_ARRAY_NONEMPTY) {
                    dst[p++] = ',';
                } else {
                    setTopState(s == STATE_OBJECT_VALUE
                        ? STATE_OBJECT_NONEMPTY
                        : STATE_ARRAY_NONEMPTY);
                }
                this.pos = JsonDoubles.writeFloat(value, dst, p);
                return;
            }
        }
        JsonCharWriterOps.writeFloatCharSlow(this, value);
    }

    private void writeFloatSlow(float value) {
        if (cbuf != null) {
            writeFloatChar(value);
            return;
        }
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
        byte s = this.state;
        int p = this.pos;
        if (s >= STATE_OBJECT_VALUE
            && s <= STATE_ARRAY_NONEMPTY
            && Double.isFinite(value)
            && bufLimit - p >= JsonDoubles.MAX_DOUBLE_BYTES + 1) {
            byte[] b = this.buf;
            if (s == STATE_ARRAY_NONEMPTY) {
                b[p++] = ',';
            } else {
                this.state = s == STATE_OBJECT_VALUE
                    ? STATE_OBJECT_NONEMPTY
                    : STATE_ARRAY_NONEMPTY;
            }
            this.pos = JsonDoubles.writeDouble(value, b, p);
            return;
        }
        writeDoubleSlow(value);
    }

    private void writeDoubleChar(double value) {
        int p = this.pos;
        if (pendingAnyTypeUrl == null
            && Double.isFinite(value)
            && this.cbufSafeLimit - p >= JsonDoubles.MAX_DOUBLE_BYTES + 1) {
            byte s = topState();
            if (s == STATE_OBJECT_VALUE
                || (!prettyPrint && (s == STATE_ARRAY_EMPTY || s == STATE_ARRAY_NONEMPTY))) {
                char[] dst = this.cbuf;
                if (s == STATE_ARRAY_NONEMPTY) {
                    dst[p++] = ',';
                } else {
                    setTopState(s == STATE_OBJECT_VALUE
                        ? STATE_OBJECT_NONEMPTY
                        : STATE_ARRAY_NONEMPTY);
                }
                this.pos = JsonDoubles.writeDouble(value, dst, p);
                return;
            }
        }
        JsonCharWriterOps.writeDoubleCharSlow(this, value);
    }

    private void writeDoubleSlow(double value) {
        if (cbuf != null) {
            writeDoubleChar(value);
            return;
        }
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
        byte s = this.state;
        int p = this.pos;
        if (s >= STATE_OBJECT_VALUE && s <= STATE_ARRAY_NONEMPTY && bufLimit - p >= 6) {
            byte[] b = this.buf;
            if (s == STATE_ARRAY_NONEMPTY) {
                b[p++] = ',';
            } else {
                this.state = s == STATE_OBJECT_VALUE
                    ? STATE_OBJECT_NONEMPTY
                    : STATE_ARRAY_NONEMPTY;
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
        writeBoolSlow(value);
    }

    private void writeBoolChar(boolean value) {
        int p = this.pos;
        if (pendingAnyTypeUrl == null && this.cbufSafeLimit - p >= 6) {
            byte s = topState();
            if (s == STATE_OBJECT_VALUE
                || (!prettyPrint && (s == STATE_ARRAY_EMPTY || s == STATE_ARRAY_NONEMPTY))) {
                char[] dst = this.cbuf;
                if (s == STATE_ARRAY_NONEMPTY) {
                    dst[p++] = ',';
                } else {
                    setTopState(s == STATE_OBJECT_VALUE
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
        if (cbuf != null) {
            writeBoolChar(value);
            return;
        }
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
        byte s = this.state;
        if (s >= STATE_OBJECT_VALUE && s <= STATE_ARRAY_NONEMPTY) {
            int len = value.length();
            int p = this.pos;
            if (len <= bufLimit - p - 3) {
                byte[] b = this.buf;
                if (s == STATE_ARRAY_NONEMPTY) {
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
                    if (s != STATE_ARRAY_NONEMPTY) {
                        this.state = s == STATE_OBJECT_VALUE
                            ? STATE_OBJECT_NONEMPTY
                            : STATE_ARRAY_NONEMPTY;
                    }
                } else {
                    this.pos = p;
                    writeQuotedStringSlow(value, i, 1);
                    if (s != STATE_ARRAY_NONEMPTY) {
                        setTopState(s == STATE_OBJECT_VALUE
                            ? STATE_OBJECT_NONEMPTY
                            : STATE_ARRAY_NONEMPTY);
                    }
                }
                return;
            }
        } else if (cbuf != null && pendingAnyTypeUrl == null) {
            byte ts = (byte) (s & 0x7F);
            if (ts == STATE_OBJECT_VALUE
                || (!prettyPrint && (ts == STATE_ARRAY_EMPTY || ts == STATE_ARRAY_NONEMPTY))) {
                int len = value.length();
                if (len < 24) {
                    int p = this.pos;
                    if (len > this.cbufSafeLimit - p - 3) {
                        if (p == 0 || this.directCharMode || len > this.cbuf.length - 3) {
                            writeStringSlow(value);
                            return;
                        }
                        flushCharBuffer();
                        p = 0;
                        if (len > this.cbufSafeLimit - 3) {
                            writeStringSlow(value);
                            return;
                        }
                    }
                    char[] dst = this.cbuf;
                    if (ts == STATE_ARRAY_NONEMPTY) {
                        dst[p++] = ',';
                    }
                    dst[p++] = '"';
                    int orMask = 0;
                    int i = 0;
                    while (i < len) {
                        char c = value.charAt(i);
                        if ((char) (c - 0x20) < 0xD7E0 && c != '"' && c != '\\') {
                            dst[p++] = c;
                            orMask |= c;
                            i++;
                        } else {
                            break;
                        }
                    }
                    if (i == len) {
                        dst[p++] = '"';
                    }
                    this.pos = p;
                    if (orMask > 0xFF && !this.sbExpanded && !this.directCharMode) {
                        flushAndExpandUtf16();
                    }
                    if (i != len) {
                        JsonCharWriterOps.writeQuotedStringSlowChar(this, value, i, 1);
                    }
                    if (ts != STATE_ARRAY_NONEMPTY) {
                        setTopState(ts == STATE_OBJECT_VALUE
                            ? STATE_OBJECT_NONEMPTY
                            : STATE_ARRAY_NONEMPTY);
                    }
                    return;
                }
            }
        }
        writeStringSlow(value);
    }

    private void writeStringSlow(String value) {
        if (cbuf != null) {
            if (pendingAnyTypeUrl == null && this.directCharMode) {
                byte ts = topState();
                if (ts == STATE_OBJECT_VALUE
                    || (!prettyPrint && (ts == STATE_ARRAY_EMPTY || ts == STATE_ARRAY_NONEMPTY))) {
                    int len = value.length();
                    int p = this.pos;
                    if (len <= this.cbufSafeLimit - p - 3) {
                        char[] dst = this.cbuf;
                        if (ts == STATE_ARRAY_NONEMPTY) {
                            dst[p++] = ',';
                        }
                        dst[p++] = '"';
                        value.getChars(0, len, dst, p);
                        if (JsonCharStrings.validatePlainJsonChars(dst, p, p + len) >= 0) {
                            p += len;
                            dst[p++] = '"';
                            this.pos = p;
                        } else {
                            this.pos = p;
                            JsonCharWriterOps.writeQuotedStringSlowChar(this, value, 0, 1);
                        }
                        if (ts != STATE_ARRAY_NONEMPTY) {
                            setTopState(ts == STATE_OBJECT_VALUE
                                ? STATE_OBJECT_NONEMPTY
                                : STATE_ARRAY_NONEMPTY);
                        }
                        return;
                    }
                }
            }
            JsonCharWriterOps.writeStringCharSlow(this, value);
            return;
        }
        checkNoPendingAnyForNonObject();
        checkValuePosition();
        byte s = topState();
        if (s == STATE_ARRAY_EMPTY) {
            if (prettyPrint) {
                writeNewlineAndIndent(depth);
            }
        } else if (s == STATE_ARRAY_NONEMPTY) {
            if (prettyPrint) {
                writeCommaNewlineAndIndent(depth);
            } else {
                ensureCapacity(1);
                buf[pos++] = ',';
            }
        }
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
        byte s = this.state;
        int len = quotedBytes.length;
        int p = this.pos;
        if (s >= STATE_OBJECT_VALUE && s <= STATE_ARRAY_NONEMPTY && len <= bufLimit - p - 1) {
            byte[] dst = this.buf;
            if (s == STATE_ARRAY_NONEMPTY) {
                dst[p++] = ',';
            } else {
                this.state = s == STATE_OBJECT_VALUE
                    ? STATE_OBJECT_NONEMPTY
                    : STATE_ARRAY_NONEMPTY;
            }
            System.arraycopy(quotedBytes, 0, dst, p, len);
            this.pos = p + len;
            return;
        }
        writeRawQuotedAsciiSlow(quotedBytes);
    }

    private void writeRawQuotedAsciiChar(byte[] quotedBytes) {
        int len = quotedBytes.length;
        int p = this.pos;
        if (pendingAnyTypeUrl == null && len <= this.cbufSafeLimit - p - 1) {
            byte s = topState();
            if (s == STATE_OBJECT_VALUE
                || (!prettyPrint && (s == STATE_ARRAY_EMPTY || s == STATE_ARRAY_NONEMPTY))) {
                char[] dst = this.cbuf;
                if (s == STATE_ARRAY_NONEMPTY) {
                    dst[p++] = ',';
                } else {
                    setTopState(s == STATE_OBJECT_VALUE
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
        if (cbuf != null) {
            writeRawQuotedAsciiChar(quotedBytes);
            return;
        }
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
        this.slowMask = SLOW_FLAG;
        this.state = (byte) (this.state | SLOW_FLAG);
    }

    void endAnyObject() {
        if (pendingAnyTypeUrl != null) {
            pendingAnyTypeUrl = null;
            syncSlowMask();
            throw ProtoException.encodeError("Any delegate codec did not write a JSON object");
        }
    }

    void abortAnyObject() {
        if (this.pendingAnyTypeUrl != null) {
            this.pendingAnyTypeUrl = null;
            syncSlowMask();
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
        if (cbuf != null) {
            StringBuilder s = this.sb;
            int p = this.pos;
            if (s != null) {
                if (p > 0) {
                    s.append(this.cbuf, 0, p);
                    this.pos = 0;
                }
                return s.isEmpty() ? "" : s.toString();
            }
            return p == 0 ? "" : new String(cbuf, 0, p);
        }
        int len = this.pos;
        if (len == 0) {
            return "";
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

    private void syncSlowMask() {
        byte mask = (prettyPrint || cbuf != null || pendingAnyTypeUrl != null) ? SLOW_FLAG : 0;
        this.slowMask = mask;
        this.state = (byte) ((this.state & 0x7F) | mask);
    }

    void checkNoPendingAnyForNonObject() {
        if (pendingAnyTypeUrl != null) {
            pendingAnyTypeUrl = null;
            syncSlowMask();
            throw ProtoException.encodeError("Any delegate codec did not write a JSON object");
        }
    }

    byte topState() {
        return (byte) (this.state & 0x7F);
    }

    void setTopState(byte s) {
        this.state = (byte) (s | this.slowMask);
    }

    void checkValuePosition() {
        byte s = topState();
        if (s == STATE_ROOT_AFTER) {
            throw new IllegalStateException("root JSON value already written");
        }
        if (s == STATE_OBJECT_EMPTY || s == STATE_OBJECT_NONEMPTY) {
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
        byte s = topState();
        if (s == STATE_ARRAY_EMPTY) {
            if (prettyPrint) {
                writeNewlineAndIndent(depth);
            }
            ensureCapacity(scalarLen);
            return;
        }
        if (s == STATE_ARRAY_NONEMPTY) {
            if (prettyPrint) {
                writeCommaNewlineAndIndent(depth);
                ensureCapacity(scalarLen);
            } else {
                ensureCapacity(scalarLen + 1);
                buf[pos++] = ',';
            }
            return;
        }
        ensureCapacity(scalarLen);
    }

    void beforeScalarValueWithCharAsciiCapacity(int scalarLen) {
        checkNoPendingAnyForNonObject();
        checkValuePosition();
        byte s = topState();
        if (s == STATE_ARRAY_EMPTY) {
            if (prettyPrint) {
                JsonCharWriterOps.writeNewlineAndIndentChar(this, depth);
            }
            ensureCharAsciiCapacity(scalarLen);
            return;
        }
        if (s == STATE_ARRAY_NONEMPTY) {
            if (prettyPrint) {
                JsonCharWriterOps.writeCommaNewlineAndIndentChar(this, depth);
                ensureCharAsciiCapacity(scalarLen);
            } else {
                ensureCharAsciiCapacity(scalarLen + 1);
                cbuf[pos++] = ',';
            }
            return;
        }
        ensureCharAsciiCapacity(scalarLen);
    }

    private void writeArrayPrefixIfNeeded() {
        byte s = topState();
        if (s == STATE_ARRAY_EMPTY) {
            if (prettyPrint) {
                writeNewlineAndIndent(depth);
            }
        } else if (s == STATE_ARRAY_NONEMPTY) {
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
        byte s = topState();
        if (s == STATE_OBJECT_VALUE) {
            setTopState(STATE_OBJECT_NONEMPTY);
        } else if (s == STATE_ARRAY_EMPTY) {
            setTopState(STATE_ARRAY_NONEMPTY);
        } else if (s == STATE_ROOT_BEFORE) {
            setTopState(STATE_ROOT_AFTER);
        }
    }

    void beforeFieldName() {
        if (pendingAnyTypeUrl != null) {
            throw new IllegalStateException("pending Any object was not started before writeFieldName");
        }
        if (depth == 0) {
            throw new IllegalStateException("cannot write field name outside a JSON object");
        }
        byte s = topState();
        if (s == STATE_OBJECT_EMPTY) {
            if (prettyPrint) {
                writeNewlineAndIndent(depth);
            }
        } else if (s == STATE_OBJECT_NONEMPTY) {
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

    private void pushContainer(byte childState) {
        int d = this.depth;
        if (d > 0) {
            byte parentState = (byte) (this.state & 0x7F);
            if (d <= 16) {
                int shift = (d - 1) << 2;
                stateBits = (stateBits & ~(0xFL << shift)) | ((long) parentState << shift);
            } else {
                int cap = Math.min(maxDepth, MAX_ARRAY_SIZE);
                if (d >= cap) {
                    throw ProtoException.limitExceeded(
                        "JSON nesting depth exceeds max stack capacity " + cap + " at byte " + currentBytePos());
                }
                int overflowCap = cap - 17;
                int idx = d - 17;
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
                ov[idx] = parentState;
            }
        }
        this.depth = d + 1;
        this.state = (byte) (childState | this.slowMask);
    }

    private void popContainer() {
        int nd = this.depth - 1;
        this.depth = nd;
        if (nd == 0) {
            this.state = (byte) (STATE_ROOT_AFTER | this.slowMask);
        } else if (nd <= 16) {
            this.state = (byte) (((this.stateBits >>> ((nd - 1) << 2)) & 0xFL) | this.slowMask);
        } else {
            this.state = (byte) (this.overflowStack[nd - 17] | this.slowMask);
        }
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
            int budget = chunkLen * 3 + 1 + suffixLen;
            if (budget > latin1MaxPos - this.pos) {
                break;
            }
            int avail = this.bufLimit - this.pos;
            if (budget > avail) {
                int fitChars = (avail - 1 - suffixLen) / 3;
                if (fitChars >= 8) {
                    chunkLen = fitChars;
                } else {
                    ensureCapacity(budget);
                }
            }
            int chunkEnd = i + chunkLen;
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

    void promoteToUtf16() {
        int p = this.pos;
        int target = Math.max(this.sizeHint, p);
        boolean direct = target < UTF16_SB_THRESHOLD;
        int staging = this.prettyPrint
            ? Math.min(UTF16_PRETTY_STAGING_SIZE, target)
            : UTF16_STAGING_SIZE;
        char[] c = new char[direct ? Math.max(target, UTF16_MIN_DIRECT_CAPACITY) : staging];
        byte[] src = this.buf;
        if (p <= c.length) {
            for (int k = 0; k < p; k++) {
                c[k] = (char) (src[k] & 0xFF);
            }
            this.cbuf = c;
            this.pos = p;
            this.directCharMode = direct;
        } else {
            StringBuilder s = new StringBuilder(p + 1);
            int off = 0;
            while (off < p) {
                int chunk = Math.min(c.length, p - off);
                for (int k = 0; k < chunk; k++) {
                    c[k] = (char) (src[off + k] & 0xFF);
                }
                s.append(c, 0, chunk);
                off += chunk;
            }
            this.cbuf = c;
            this.sb = s;
            this.pos = 0;
            this.directCharMode = false;
        }
        this.buf = null;
        this.bufLimit = 0;
        this.utf8CountedUpTo = p;
        this.slowMask = SLOW_FLAG;
        this.state = (byte) (this.state | SLOW_FLAG);
        updateCbufSafeLimit();
    }

    void updateCbufSafeLimit() {
        long rem = (long) this.safeCharLimit - sbLen();
        this.cbufSafeLimit = rem <= 0L ? 0 : (int) Math.min(this.cbuf.length, rem);
    }

    void flushCharBuffer() {
        this.directCharMode = false;
        int p = this.pos;
        if (p == 0) {
            return;
        }
        StringBuilder s = this.sb;
        if (s == null) {
            s = new StringBuilder(p);
            this.sb = s;
        }
        s.append(this.cbuf, 0, p);
        this.pos = 0;
        updateCbufSafeLimit();
    }

    void flushAndExpandUtf16() {
        this.directCharMode = false;
        int p = this.pos;
        StringBuilder s = this.sb;
        if (s == null) {
            int idx = 0;
            char[] c = this.cbuf;
            while (idx < p && c[idx] <= 0xFF) {
                idx++;
            }
            if (idx < p) {
                // Inflate a zero-capacity StringBuilder on the first >0xFF char (40 B temp) and
                // ensureCapacity(target) once in UTF-16 mode while keeping maybeLatin1 == false.
                s = new StringBuilder(0);
                s.append(c[idx]);
                int target = Math.max(this.sizeHint, p);
                if (target > s.capacity()) {
                    s.ensureCapacity(target);
                }
                if (idx > 0) {
                    s.insert(0, c, 0, idx);
                }
                if (idx + 1 < p) {
                    s.append(c, idx + 1, p - idx - 1);
                }
                this.sb = s;
                this.sbExpanded = true;
                this.pos = 0;
                updateCbufSafeLimit();
                return;
            }
            s = new StringBuilder(Math.max(p, 1));
            this.sb = s;
        }
        if (p > 0) {
            s.append(this.cbuf, 0, p);
            this.pos = 0;
        }
        expandSbToTarget();
        updateCbufSafeLimit();
    }

    void expandSbToTarget() {
        if (!this.sbExpanded) {
            this.sbExpanded = true;
            StringBuilder s = this.sb;
            int target = this.sizeHint;
            if (s != null && target > s.capacity()) {
                s.ensureCapacity(target);
            }
        }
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
        bufLimit = newCap;
    }

    void checkCharAsciiLimitLong(long needed) {
        int total = totalChars();
        if (total > safeCharLimit || needed > (long) (safeCharLimit - total)) {
            syncUtf8Count();
            long curUtf8 = (long) total + utf8ExtraBytes;
            if (needed > (long) maxMessageSize - curUtf8) {
                throw ProtoException.limitExceeded(
                    "JSON output exceeds max size " + maxMessageSize + " at byte " + curUtf8);
            }
        }
    }

    void checkCharAsciiLimit(int needed) {
        int total = totalChars();
        if (total > safeCharLimit || needed > safeCharLimit - total) {
            syncUtf8Count();
            long curUtf8 = (long) total + utf8ExtraBytes;
            if (needed > (long) maxMessageSize - curUtf8) {
                throw ProtoException.limitExceeded(
                    "JSON output exceeds max size " + maxMessageSize + " at byte " + curUtf8);
            }
        }
    }

    void ensureCharAsciiCapacity(int needed) {
        checkCharAsciiLimit(needed);
        ensureCharStagingRoom(needed);
    }

    void ensureCharStagingRoom(int needed) {
        if (needed > cbuf.length - pos) {
            flushCharBuffer();
        }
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

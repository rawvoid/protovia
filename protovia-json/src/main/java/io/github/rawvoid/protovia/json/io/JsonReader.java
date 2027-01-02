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

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;

/**
 * Low-level, strict RFC 8259 / Proto3 JSON reader over UTF-8 bytes or UTF-16 {@link String}
 * inputs. Not thread-safe.
 *
 * <p>Validates UTF-8 (for byte inputs) and UTF-16 surrogate pairing (for string inputs) strictly
 * across strings, object field names, and skipped values, enforces configured {@link ProtoLimits}
 * ({@code maxMessageSize} in UTF-8 bytes and {@code maxDepth}), and performs container skipping
 * iteratively without recursion.
 *
 * @author Rawvoid
 */
public final class JsonReader {

    private static final int INITIAL_STACK_CAPACITY = 16;
    private static final int INITIAL_SCRATCH_CAPACITY = 64;
    static final int MAX_ARRAY_SIZE = Integer.MAX_VALUE - 8;
    // 10^17: largest sig < MAX_FAST_SIG has 17 digits, so sig * 10 + d fits in 18 digits (< 10^18).
    static final long MAX_FAST_SIG = 100_000_000_000_000_000L;

    private static final VarHandle LONG_LE =
        MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);

    static final byte STATE_ROOT_BEFORE = 0;
    static final byte STATE_ROOT_AFTER = 1;
    static final byte STATE_OBJECT_START = 2;
    static final byte STATE_OBJECT_VALUE = 3;
    static final byte STATE_OBJECT_AFTER_VALUE = 4;
    static final byte STATE_OBJECT_END = 5;
    static final byte STATE_ARRAY_START = 6;
    static final byte STATE_ARRAY_VALUE = 7;
    static final byte STATE_ARRAY_AFTER_VALUE = 8;
    static final byte STATE_ARRAY_END = 9;
    static final byte STATE_OBJECT_PENDING_ANY = 10;
    private static final byte SLOW_FLAG = (byte) 0x80;

    static final byte SKIP_OBJ_START = 1;
    static final byte SKIP_OBJ_NEXT = 2;
    static final byte SKIP_ARR_START = 3;
    static final byte SKIP_ARR_NEXT = 4;

    private static final byte[] TRUE_BYTES = "true".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] FALSE_BYTES = "false".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] AT_TYPE_BYTES = "@type".getBytes(StandardCharsets.US_ASCII);
    private static final int AT_TYPE_HASH = JsonStrings.fnv1a32(AT_TYPE_BYTES, 0, AT_TYPE_BYTES.length);

    final byte[] buf;
    final String str;
    final int baseOffset;
    final int limit;
    private final JsonOptions options;
    final int maxDepth;

    int pos;
    // Cached top container/root state in bits 0..6, folded with SLOW_FLAG (0x80) in bit 7.
    byte state;
    byte slowMask;
    private long stateBits;
    private byte[] overflowStack;
    int depth;

    boolean hasActiveField;
    boolean keyAscii;
    byte[] keyBuf;
    int keyStart;
    int keyEnd;
    int keyHash;

    // Reusable buffers allocated lazily only when escaped/non-ASCII strings or deep skipped containers occur.
    byte[] scratch;
    char[] charScratch;
    byte[] skipOverflowStack;

    // Scratch slice output populated by readQuotedSlice() / readQuotedSliceStr() / tryReadStringSlice().
    boolean hasActiveSlice;
    byte[] sliceBuf;
    int sliceStart;
    int sliceEnd;
    int sliceHash;

    // Dynamic stack for Any "@type" ignore scopes (supports arbitrary Any-inside-Any nesting).
    int[] ignoreAtTypeDepths;
    boolean[] ignoreAtTypeSeen;
    int ignoreAtTypeSize;

    private JsonReader(byte[] utf8, int offset, int length, JsonOptions options) {
        this.buf = utf8;
        this.str = null;
        this.baseOffset = offset;
        this.pos = offset;
        this.limit = offset + length;
        this.options = options;
        this.maxDepth = options.limits().maxDepth();
        this.state = STATE_ROOT_BEFORE;
    }

    private JsonReader(String json, JsonOptions options) {
        this.buf = null;
        this.str = json;
        this.baseOffset = 0;
        this.pos = 0;
        this.limit = json.length();
        this.options = options;
        this.maxDepth = options.limits().maxDepth();
        this.state = STATE_ROOT_BEFORE;
    }

    // ---- Factories ----

    /**
     * Creates a reader for {@code json} using {@link JsonOptions#DEFAULT}.
     *
     * @param json non-null JSON text
     * @return new reader
     */
    public static JsonReader of(String json) {
        return of(json, JsonOptions.DEFAULT);
    }

    /**
     * Creates a reader directly over {@code json} with explicit {@code options}, enforcing
     * {@code options.limits().maxMessageSize()} in UTF-8 bytes without allocating a UTF-8 copy.
     * Unpaired UTF-16 surrogates are strictly rejected with {@link ProtoException.Kind#DECODE_ERROR}
     * as tokens are read or skipped (symmetric with UTF-8 validation on {@link #of(byte[], JsonOptions)}).
     *
     * @param json    non-null JSON text
     * @param options non-null JSON options
     * @return new reader
     */
    public static JsonReader of(String json, JsonOptions options) {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(options, "options");
        int len = json.length();
        int maxMessageSize = options.limits().maxMessageSize();
        if (len > maxMessageSize) {
            throw ProtoException.limitExceeded("JSON input exceeds max size " + maxMessageSize);
        }
        if ((long) len * 3L > maxMessageSize) {
            JsonCharStrings.checkUtf8ByteLimit(json, maxMessageSize);
        }
        return new JsonReader(json, options);
    }

    /**
     * Creates a reader over UTF-8 JSON bytes using {@link JsonOptions#DEFAULT}.
     *
     * @param utf8 non-null UTF-8 JSON bytes
     * @return new reader
     */
    public static JsonReader of(byte[] utf8) {
        return of(utf8, JsonOptions.DEFAULT);
    }

    /**
     * Creates a reader over UTF-8 JSON bytes with explicit {@code options}.
     *
     * @param utf8    non-null UTF-8 JSON bytes
     * @param options non-null JSON options
     * @return new reader
     */
    public static JsonReader of(byte[] utf8, JsonOptions options) {
        Objects.requireNonNull(utf8, "utf8");
        Objects.requireNonNull(options, "options");
        return of(utf8, 0, utf8.length, options);
    }

    /**
     * Creates a reader over {@code utf8[offset..offset+length)} using {@link JsonOptions#DEFAULT}.
     *
     * @param utf8   non-null UTF-8 buffer
     * @param offset start index
     * @param length byte count
     * @return new reader
     */
    public static JsonReader of(byte[] utf8, int offset, int length) {
        return of(utf8, offset, length, JsonOptions.DEFAULT);
    }

    /**
     * Creates a reader over {@code utf8[offset..offset+length)} with explicit {@code options}.
     *
     * @param utf8    non-null UTF-8 buffer
     * @param offset  start index
     * @param length  byte count
     * @param options non-null JSON options
     * @return new reader
     */
    public static JsonReader of(byte[] utf8, int offset, int length, JsonOptions options) {
        Objects.requireNonNull(utf8, "utf8");
        Objects.requireNonNull(options, "options");
        Objects.checkFromIndexSize(offset, length, utf8.length);
        int maxMessageSize = options.limits().maxMessageSize();
        if (length > maxMessageSize) {
            throw ProtoException.limitExceeded("JSON input exceeds max size " + maxMessageSize);
        }
        return new JsonReader(utf8, offset, length, options);
    }

    // ---- Accessors & SSOT field-name hash ----

    /**
     * @return non-null options configured on this reader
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

    static int hashFieldName(byte[] utf8) {
        Objects.requireNonNull(utf8, "utf8");
        return JsonStrings.fnv1a32(utf8, 0, utf8.length);
    }

    static int hashFieldName(String name) {
        Objects.requireNonNull(name, "name");
        return JsonStrings.fnv1a32(name);
    }

    // ---- Structure & Navigation ----

    /**
     * Returns the kind of the next JSON token without advancing the reader position.
     *
     * @return next token kind, or {@link JsonToken#EOF} at end of input
     */
    public JsonToken peek() {
        return buf != null ? peekUtf8() : JsonStringReaderOps.peekStr(this);
    }

    JsonToken peekUtf8() {
        if (this.state < 0 && (this.state & 0x7F) == STATE_OBJECT_PENDING_ANY) {
            return JsonToken.BEGIN_OBJECT;
        }
        int p = pos;
        while (p < limit && JsonNumbers.isWhitespace(buf[p])) {
            p++;
        }
        if (p >= limit) {
            return JsonToken.EOF;
        }
        return switch (buf[p]) {
            case '{' -> JsonToken.BEGIN_OBJECT;
            case '}' -> JsonToken.END_OBJECT;
            case '[' -> JsonToken.BEGIN_ARRAY;
            case ']' -> JsonToken.END_ARRAY;
            case '"' -> JsonToken.STRING;
            case '-', '0', '1', '2', '3', '4', '5', '6', '7', '8', '9' -> JsonToken.NUMBER;
            case 't', 'f' -> JsonToken.BOOLEAN;
            case 'n' -> JsonToken.NULL;
            default -> throw ProtoException.decodeError(
                "unexpected byte 0x" + Integer.toHexString(buf[p] & 0xFF)
                    + " at byte " + (p - baseOffset));
        };
    }

    /**
     * Consumes the opening <code>'{'</code> of a JSON object and pushes an object container frame.
     */
    public void beginObject() {
        if (buf != null) {
            beginObjectUtf8();
        } else {
            JsonStringReaderOps.beginObjectStr(this);
        }
    }

    void beginObjectUtf8() {
        if (ensureValuePositionOrPendingAny()) {
            setTopState(STATE_OBJECT_AFTER_VALUE);
            return;
        }
        skipWhitespace();
        if (pos >= limit || buf[pos] != '{') {
            throw ProtoException.decodeError("expected '{' at byte " + byteOffset());
        }
        if (depth >= maxDepth) {
            throw ProtoException.limitExceeded(
                "JSON nesting depth exceeds max depth " + maxDepth + " at byte " + byteOffset());
        }
        pos++;
        hasActiveField = false;
        finishValue();
        pushContainer(STATE_OBJECT_START);
    }

    /**
     * Advances to the next field in the current JSON object, reading its name and colon
     * ({@code ':'}). Returns {@code true} if a field is available for inspection via
     * {@link #fieldName()}, or {@code false} when the closing <code>'}'</code> is reached.
     *
     * @return {@code true} if another field is present, {@code false} at <code>'}'</code>
     */
    public boolean nextField() {
        return buf != null ? nextFieldUtf8() : nextFieldStr();
    }

    boolean nextFieldUtf8() {
        byte st = this.state;
        int p = this.pos;
        int lim = this.limit;
        if ((st != STATE_OBJECT_AFTER_VALUE && st != STATE_OBJECT_START) || p >= lim) {
            return nextFieldSlow();
        }
        byte[] b = this.buf;
        byte c = b[p];
        if (c == '}') {
            this.state = STATE_OBJECT_END;
            hasActiveField = false;
            hasActiveSlice = false;
            return false;
        }
        if (st == STATE_OBJECT_AFTER_VALUE) {
            if (c != ',' || ++p >= lim) {
                return nextFieldSlow();
            }
            c = b[p];
        }
        if (c != '"') {
            return nextFieldSlow();
        }
        hasActiveField = false;
        hasActiveSlice = false;
        this.pos = p;
        readFieldNameToken();
        p = this.pos;
        if (p < lim && b[p] == ':') {
            this.pos = p + 1;
        } else {
            nextFieldColonSlow();
        }
        this.state = STATE_OBJECT_VALUE;
        hasActiveField = true;
        return true;
    }

    boolean nextFieldStr() {
        byte st = this.state;
        int p = this.pos;
        int lim = this.limit;
        if ((st != STATE_OBJECT_AFTER_VALUE && st != STATE_OBJECT_START) || p >= lim) {
            return JsonStringReaderOps.nextFieldStrSlow(this);
        }
        String s = this.str;
        char c = s.charAt(p);
        if (c == '}') {
            this.state = STATE_OBJECT_END;
            hasActiveField = false;
            hasActiveSlice = false;
            return false;
        }
        if (st == STATE_OBJECT_AFTER_VALUE) {
            if (c != ',' || ++p >= lim) {
                return JsonStringReaderOps.nextFieldStrSlow(this);
            }
            c = s.charAt(p);
        }
        if (c != '"') {
            return JsonStringReaderOps.nextFieldStrSlow(this);
        }
        hasActiveField = false;
        hasActiveSlice = false;
        this.pos = p;
        readFieldNameStr();
        p = this.pos;
        if (p < lim && s.charAt(p) == ':') {
            this.pos = p + 1;
        } else {
            JsonStringReaderOps.nextFieldColonStrSlow(this);
        }
        this.state = STATE_OBJECT_VALUE;
        hasActiveField = true;
        return true;
    }

    private boolean nextFieldSlow() {
        if (depth == 0) {
            throw new IllegalStateException("not inside a JSON object");
        }
        byte state = topState();
        if (state == STATE_OBJECT_END) {
            hasActiveField = false;
            hasActiveSlice = false;
            return false;
        }
        if (state != STATE_OBJECT_START && state != STATE_OBJECT_AFTER_VALUE) {
            throw new IllegalStateException("cannot read next field in current state");
        }
        hasActiveField = false;
        hasActiveSlice = false;
        boolean ignoreAtType = ignoreAtTypeSize > 0
            && ignoreAtTypeDepths[ignoreAtTypeSize - 1] == depth;

        while (true) {
            if (pos < limit && JsonNumbers.isWhitespace(buf[pos])) {
                skipWhitespace();
            }
            if (pos >= limit) {
                throw ProtoException.decodeError("unterminated JSON object at byte " + byteOffset());
            }
            byte b = buf[pos];
            if (b == '}') {
                setTopState(STATE_OBJECT_END);
                return false;
            }
            if (state == STATE_OBJECT_AFTER_VALUE) {
                if (b != ',') {
                    throw ProtoException.decodeError("expected ',' or '}' at byte " + byteOffset());
                }
                pos++;
                if (pos < limit && JsonNumbers.isWhitespace(buf[pos])) {
                    skipWhitespace();
                }
                if (pos >= limit) {
                    throw ProtoException.decodeError(
                        "unterminated JSON object at byte " + byteOffset());
                }
                b = buf[pos];
            }
            if (b != '"') {
                throw ProtoException.decodeError(
                    "expected field name string at byte " + byteOffset());
            }
            readFieldNameToken();
            if (pos < limit && buf[pos] == ':') {
                pos++;
            } else {
                nextFieldColonSlow();
            }
            setTopState(STATE_OBJECT_VALUE);
            hasActiveField = true;

            if (ignoreAtType && isCurrentKeyAtType()) {
                int idx = ignoreAtTypeSize - 1;
                if (ignoreAtTypeSeen[idx]) {
                    throw ProtoException.decodeError(
                        "duplicate @type field in Any at byte " + byteOffset());
                }
                ignoreAtTypeSeen[idx] = true;
                // Consume and validate @type string value without allocating a String.
                hasActiveField = false;
                skipWhitespace();
                if (pos >= limit || buf[pos] != '"') {
                    throw ProtoException.decodeError(
                        "expected JSON string at byte " + byteOffset());
                }
                skipString();
                finishValue();
                state = STATE_OBJECT_AFTER_VALUE;
                continue;
            }
            return true;
        }
    }

    private void nextFieldColonSlow() {
        skipWhitespace();
        if (pos >= limit || buf[pos] != ':') {
            throw ProtoException.decodeError(
                "expected ':' after field name at byte " + byteOffset());
        }
        pos++;
    }

    /**
     * Consumes the closing <code>'}'</code> of the current JSON object and pops its container frame.
     */
    public void endObject() {
        if (buf != null) {
            endObjectUtf8();
        } else {
            JsonStringReaderOps.endObjectStr(this);
        }
    }

    void endObjectUtf8() {
        if (depth == 0) {
            throw new IllegalStateException("not inside a JSON object");
        }
        byte state = topState();
        if (state != STATE_OBJECT_START
            && state != STATE_OBJECT_AFTER_VALUE
            && state != STATE_OBJECT_END) {
            throw new IllegalStateException("cannot call endObject in current state");
        }
        skipWhitespace();
        if (pos >= limit || buf[pos] != '}') {
            throw ProtoException.decodeError("expected '}' at byte " + byteOffset());
        }
        pos++;
        hasActiveField = false;
        hasActiveSlice = false;
        popContainer();
    }

    /**
     * Consumes the opening {@code '['} of a JSON array and pushes an array container frame.
     */
    public void beginArray() {
        if (buf != null) {
            beginArrayUtf8();
        } else {
            JsonStringReaderOps.beginArrayStr(this);
        }
    }

    void beginArrayUtf8() {
        ensureValuePosition();
        skipWhitespace();
        if (pos >= limit || buf[pos] != '[') {
            throw ProtoException.decodeError("expected '[' at byte " + byteOffset());
        }
        if (depth >= maxDepth) {
            throw ProtoException.limitExceeded(
                "JSON nesting depth exceeds max depth " + maxDepth + " at byte " + byteOffset());
        }
        pos++;
        hasActiveField = false;
        finishValue();
        pushContainer(STATE_ARRAY_START);
    }

    /**
     * Advances to the next element in the current JSON array. Returns {@code true} if an element
     * is present, or {@code false} when the closing {@code ']'} is reached.
     *
     * @return {@code true} if another element is present, {@code false} at {@code ']'}
     */
    public boolean nextElement() {
        return buf != null ? nextElementUtf8() : JsonStringReaderOps.nextElementStr(this);
    }

    boolean nextElementUtf8() {
        if (depth == 0) {
            throw new IllegalStateException("not inside a JSON array");
        }
        byte state = topState();
        if (state == STATE_ARRAY_END) {
            hasActiveSlice = false;
            return false;
        }
        if (state != STATE_ARRAY_START && state != STATE_ARRAY_AFTER_VALUE) {
            throw new IllegalStateException("cannot read next array element in current state");
        }
        hasActiveSlice = false;
        if (pos < limit && JsonNumbers.isWhitespace(buf[pos])) {
            skipWhitespace();
        }
        if (pos >= limit) {
            throw ProtoException.decodeError("unterminated JSON array at byte " + byteOffset());
        }
        byte b = buf[pos];
        if (b == ']') {
            setTopState(STATE_ARRAY_END);
            return false;
        }
        if (state == STATE_ARRAY_AFTER_VALUE) {
            if (b != ',') {
                throw ProtoException.decodeError("expected ',' or ']' at byte " + byteOffset());
            }
            pos++;
            if (pos >= limit || JsonNumbers.isWhitespace(buf[pos])) {
                skipWhitespace();
                if (pos >= limit) {
                    throw ProtoException.decodeError(
                        "unterminated JSON array at byte " + byteOffset());
                }
            }
            if (buf[pos] == ']') {
                throw ProtoException.decodeError(
                    "trailing comma in JSON array at byte " + byteOffset());
            }
        }
        setTopState(STATE_ARRAY_VALUE);
        return true;
    }

    /**
     * Consumes the closing {@code ']'} of the current JSON array and pops its container frame.
     */
    public void endArray() {
        if (buf != null) {
            endArrayUtf8();
        } else {
            JsonStringReaderOps.endArrayStr(this);
        }
    }

    void endArrayUtf8() {
        if (depth == 0) {
            throw new IllegalStateException("not inside a JSON array");
        }
        byte state = topState();
        if (state != STATE_ARRAY_START
            && state != STATE_ARRAY_AFTER_VALUE
            && state != STATE_ARRAY_END) {
            throw new IllegalStateException("cannot call endArray in current state");
        }
        skipWhitespace();
        if (pos >= limit || buf[pos] != ']') {
            throw ProtoException.decodeError("expected ']' at byte " + byteOffset());
        }
        pos++;
        hasActiveSlice = false;
        popContainer();
    }

    /**
     * If the next token in the current value position is JSON {@code null}, consumes it,
     * transitions container state, and returns {@code true}; otherwise skips leading RFC 8259
     * insignificant whitespace and returns {@code false} without consuming the next non-null token.
     *
     * @return {@code true} if {@code null} was consumed
     */
    public boolean tryConsumeNull() {
        return buf != null ? tryConsumeNullUtf8() : tryConsumeNullStr();
    }

    boolean tryConsumeNullUtf8() {
        if (ensureValuePositionOrPendingAny()) {
            return false;
        }
        int p = pos;
        if (p < limit && buf[p] != 'n' && (buf[p] & 0xFF) > ' ') {
            return false;
        }
        while (p < limit && JsonNumbers.isWhitespace(buf[p])) {
            p++;
        }
        if (p >= limit || buf[p] != 'n') {
            if (p != pos) {
                pos = p;
            }
            return false;
        }
        if (limit - p < 4
            || buf[p + 1] != 'u'
            || buf[p + 2] != 'l'
            || buf[p + 3] != 'l'
            || (limit - p > 4 && !JsonNumbers.isTokenDelimiter(buf[p + 4]))) {
            throw ProtoException.decodeError("invalid JSON literal at byte " + (p - baseOffset));
        }
        pos = p + 4;
        hasActiveField = false;
        finishValue();
        return true;
    }

    boolean tryConsumeNullStr() {
        if (ensureValuePositionOrPendingAny()) {
            return false;
        }
        String s = this.str;
        int lim = this.limit;
        int p = this.pos;
        char c;
        if (p < lim && (c = s.charAt(p)) != 'n' && c > ' ') {
            return false;
        }
        while (p < lim && JsonNumbers.isWhitespace(s.charAt(p))) {
            p++;
        }
        if (p >= lim || s.charAt(p) != 'n') {
            if (p != this.pos) {
                this.pos = p;
            }
            return false;
        }
        if (lim - p < 4
            || s.charAt(p + 1) != 'u'
            || s.charAt(p + 2) != 'l'
            || s.charAt(p + 3) != 'l'
            || (lim - p > 4 && !JsonNumbers.isTokenDelimiter(s.charAt(p + 4)))) {
            throw ProtoException.decodeError(
                "invalid JSON literal at byte " + JsonStringReaderOps.errByte(this, p));
        }
        this.pos = p + 4;
        hasActiveField = false;
        finishValue();
        return true;
    }

    int tryMatchField(byte[] keyUtf8) {
        Objects.requireNonNull(keyUtf8, "keyUtf8");
        return buf != null
            ? tryMatchFieldUtf8(keyUtf8)
            : tryMatchFieldStr(new String(keyUtf8, StandardCharsets.UTF_8));
    }

    int tryMatchField(byte[] keyUtf8, String keyStr) {
        Objects.requireNonNull(keyUtf8, "keyUtf8");
        Objects.requireNonNull(keyStr, "keyStr");
        if (buf != null) {
            return tryMatchFieldUtf8(keyUtf8);
        }
        return tryMatchFieldStr(keyStr);
    }

    int tryMatchFieldUtf8(byte[] key) {
        byte st = this.state;
        int p = this.pos;
        int lim = this.limit;
        byte[] b = this.buf;
        if (st == STATE_OBJECT_AFTER_VALUE) {
            if (p >= lim || b[p] != ',') {
                return JsonSpi.MATCH_EXIT;
            }
            p++;
        } else if (st != STATE_OBJECT_START) {
            return JsonSpi.MATCH_EXIT;
        }
        int len = key.length;
        if (!isValidKeyUtf8(key, len)) {
            return JsonSpi.MATCH_EXIT;
        }
        int rem = lim - p;
        if (len > rem || !Arrays.equals(b, p, p + len, key, 0, len)) {
            return classifyMissUtf8(b, p, rem, key, len);
        }
        p += len;
        if (p < lim) {
            byte next = b[p];
            if (next == 'n' || (next & 0xFF) <= ' ') {
                return tryMatchFieldAfterColonSlow(p);
            }
        }
        this.pos = p;
        this.hasActiveField = false;
        this.hasActiveSlice = false;
        this.state = STATE_OBJECT_VALUE;
        return JsonSpi.MATCH_VALUE;
    }

    private static boolean isValidKeyUtf8(byte[] key, int len) {
        return len >= 3
            && key[0] == '"'
            && key[len - 2] == '"'
            && key[len - 1] == ':';
    }

    private static int classifyMissUtf8(byte[] b, int p, int rem, byte[] key, int len) {
        if (rem < 3 || b[p] != '"') {
            return JsonSpi.MATCH_EXIT;
        }
        if (b[p + 1] == '\\' && key[1] != '\\') {
            return JsonSpi.MATCH_EXIT;
        }
        if (len <= rem && b[p + len - 2] == '"' && JsonNumbers.isWhitespace(b[p + len - 1])) {
            return JsonSpi.MATCH_EXIT;
        }
        return JsonSpi.MATCH_MISS;
    }

    int tryMatchFieldStr(String keyStr) {
        byte st = this.state;
        int p = this.pos;
        int lim = this.limit;
        String s = this.str;
        if (st == STATE_OBJECT_AFTER_VALUE) {
            if (p >= lim || s.charAt(p) != ',') {
                return JsonSpi.MATCH_EXIT;
            }
            p++;
        } else if (st != STATE_OBJECT_START) {
            return JsonSpi.MATCH_EXIT;
        }
        int len = keyStr.length();
        if (!isValidKeyStr(keyStr, len)) {
            return JsonSpi.MATCH_EXIT;
        }
        if (!s.startsWith(keyStr, p)) {
            return classifyMissStr(s, p, lim - p, keyStr, len);
        }
        p += len;
        if (p < lim) {
            char next = s.charAt(p);
            if (next == 'n' || next <= ' ') {
                return JsonStringReaderOps.tryMatchFieldAfterColonStrSlow(this, p);
            }
        }
        this.pos = p;
        this.hasActiveField = false;
        this.hasActiveSlice = false;
        this.state = STATE_OBJECT_VALUE;
        return JsonSpi.MATCH_VALUE;
    }

    private static boolean isValidKeyStr(String keyStr, int len) {
        return len >= 3
            && keyStr.charAt(0) == '"'
            && keyStr.charAt(len - 2) == '"'
            && keyStr.charAt(len - 1) == ':';
    }

    private static int classifyMissStr(String s, int p, int rem, String keyStr, int len) {
        if (rem < 3 || s.charAt(p) != '"') {
            return JsonSpi.MATCH_EXIT;
        }
        if (s.charAt(p + 1) == '\\' && keyStr.charAt(1) != '\\') {
            return JsonSpi.MATCH_EXIT;
        }
        if (len <= rem && s.charAt(p + len - 2) == '"' && JsonNumbers.isWhitespace(s.charAt(p + len - 1))) {
            return JsonSpi.MATCH_EXIT;
        }
        return JsonSpi.MATCH_MISS;
    }

    private int tryMatchFieldAfterColonSlow(int p) {
        this.hasActiveField = false;
        this.hasActiveSlice = false;
        byte[] b = this.buf;
        int lim = this.limit;
        while (p < lim && JsonNumbers.isWhitespace(b[p])) {
            p++;
        }
        if (p < lim && b[p] == 'n') {
            if (lim - p < 4
                || b[p + 1] != 'u'
                || b[p + 2] != 'l'
                || b[p + 3] != 'l'
                || (lim - p > 4 && !JsonNumbers.isTokenDelimiter(b[p + 4]))) {
                throw ProtoException.decodeError(
                    "invalid JSON literal at byte " + (p - baseOffset));
            }
            this.pos = p + 4;
            setTopState(STATE_OBJECT_AFTER_VALUE);
            return 0;
        }
        this.pos = p;
        setTopState(STATE_OBJECT_VALUE);
        return 1;
    }

    boolean tryEndObject() {
        return buf != null ? tryEndObjectUtf8() : tryEndObjectStr();
    }

    boolean tryEndObjectUtf8() {
        int p = this.pos;
        if (p >= this.limit || this.buf[p] != '}') {
            return false;
        }
        byte st = (byte) (this.state & 0x7F);
        if (st != STATE_OBJECT_START
            && st != STATE_OBJECT_AFTER_VALUE
            && st != STATE_OBJECT_END) {
            return false;
        }
        this.pos = p + 1;
        this.hasActiveField = false;
        this.hasActiveSlice = false;
        popContainer();
        return true;
    }

    boolean tryEndObjectStr() {
        int p = this.pos;
        if (p >= this.limit || this.str.charAt(p) != '}') {
            return false;
        }
        byte st = (byte) (this.state & 0x7F);
        if (st != STATE_OBJECT_START
            && st != STATE_OBJECT_AFTER_VALUE
            && st != STATE_OBJECT_END) {
            return false;
        }
        this.pos = p + 1;
        this.hasActiveField = false;
        this.hasActiveSlice = false;
        popContainer();
        return true;
    }

    boolean tryReadStringSlice() {
        return buf != null ? tryReadStringSliceUtf8() : tryReadStringSliceStr();
    }

    boolean tryReadStringSliceUtf8() {
        ensureValuePosition();
        skipWhitespace();
        hasActiveSlice = false;
        byte[] b = this.buf;
        int lim = this.limit;
        int p = this.pos;
        if (p >= lim || b[p] != '"') {
            return false;
        }
        hasActiveField = false;
        int start = ++p;
        int h = JsonStrings.FNV1A_OFFSET_BASIS;
        while (p < lim) {
            byte ch = b[p];
            if (ch >= 0x20 && ch != '"' && ch != '\\') {
                h ^= ch;
                h *= JsonStrings.FNV1A_PRIME;
                p++;
            } else if (ch == '"') {
                this.sliceBuf = b;
                this.sliceStart = start;
                this.sliceEnd = p;
                this.sliceHash = h;
                this.hasActiveSlice = true;
                this.pos = p + 1;
                finishValue();
                return true;
            } else {
                return tryReadStringSliceSlow(start, p, h);
            }
        }
        throw ProtoException.decodeError("unterminated JSON string at byte " + (p - baseOffset));
    }

    boolean tryReadStringSliceStr() {
        ensureValuePosition();
        skipWhitespaceStr();
        hasActiveSlice = false;
        String s = this.str;
        int lim = this.limit;
        int p = this.pos;
        if (p >= lim || s.charAt(p) != '"') {
            return false;
        }
        hasActiveField = false;
        int start = ++p;
        int h = JsonStrings.FNV1A_OFFSET_BASIS;
        while (p < lim) {
            char c = s.charAt(p);
            if (c >= 0x20 && c < 0x80 && c != '"' && c != '\\') {
                h ^= c;
                h *= JsonStrings.FNV1A_PRIME;
                p++;
            } else if (c == '"') {
                this.sliceBuf = null;
                this.sliceStart = start;
                this.sliceEnd = p;
                this.sliceHash = h;
                this.hasActiveSlice = true;
                this.pos = p + 1;
                finishValue();
                return true;
            } else {
                return JsonStringReaderOps.tryReadStringSliceStrSlow(this, start, p);
            }
        }
        throw ProtoException.decodeError(
            "unterminated JSON string at byte " + JsonStringReaderOps.errByte(this, p));
    }

    private boolean tryReadStringSliceSlow(int start, int p, int h) {
        byte[] b = this.buf;
        int lim = this.limit;
        while (p < lim) {
            byte ch = b[p];
            if (ch >= 0x20 && ch != '"' && ch != '\\') {
                h ^= ch;
                h *= JsonStrings.FNV1A_PRIME;
                p++;
            } else if (ch == '"') {
                this.sliceBuf = b;
                this.sliceStart = start;
                this.sliceEnd = p;
                this.sliceHash = h;
                this.hasActiveSlice = true;
                this.pos = p + 1;
                finishValue();
                return true;
            } else if (ch == '\\') {
                int len = unescapeToScratch(start, p);
                this.sliceBuf = scratch;
                this.sliceStart = 0;
                this.sliceEnd = len;
                this.sliceHash = JsonStrings.fnv1a32(scratch, 0, len);
                this.hasActiveSlice = true;
                finishValue();
                return true;
            } else if (ch < 0) {
                int next = JsonStrings.validateUtf8Char(b, p, lim, baseOffset);
                for (int i = p; i < next; i++) {
                    h ^= (b[i] & 0xFF);
                    h *= JsonStrings.FNV1A_PRIME;
                }
                p = next;
            } else {
                throw ProtoException.decodeError(
                    "unescaped control character in JSON string at byte " + (p - baseOffset));
            }
        }
        throw ProtoException.decodeError("unterminated JSON string at byte " + (p - baseOffset));
    }

    int stringSliceHash() {
        ensureActiveSlice();
        return sliceHash;
    }

    boolean stringSliceEqualsQuoted(byte[] quotedUtf8) {
        Objects.requireNonNull(quotedUtf8, "quotedUtf8");
        ensureActiveSlice();
        int qLen = quotedUtf8.length;
        if (qLen < 2) {
            return false;
        }
        byte[] sb = this.sliceBuf;
        if (sb != null) {
            return Arrays.equals(sb, sliceStart, sliceEnd, quotedUtf8, 1, qLen - 1);
        }
        String expectedStr = new String(quotedUtf8, 1, qLen - 2, StandardCharsets.UTF_8);
        int start = this.sliceStart;
        return this.sliceEnd - start == expectedStr.length()
            && this.str.startsWith(expectedStr, start);
    }

    boolean stringSliceEquals(byte[] quotedUtf8, String expectedStr) {
        Objects.requireNonNull(quotedUtf8, "quotedUtf8");
        Objects.requireNonNull(expectedStr, "expectedStr");
        ensureActiveSlice();
        int qLen = quotedUtf8.length;
        if (qLen < 2) {
            return false;
        }
        byte[] sb = this.sliceBuf;
        if (sb != null) {
            return Arrays.equals(sb, sliceStart, sliceEnd, quotedUtf8, 1, qLen - 1);
        }
        int start = this.sliceStart;
        return this.sliceEnd - start == expectedStr.length()
            && this.str.startsWith(expectedStr, start);
    }

    String stringSlice() {
        ensureActiveSlice();
        if (sliceStart == sliceEnd) {
            return "";
        }
        byte[] sb = this.sliceBuf;
        if (sb != null) {
            return new String(sb, sliceStart, sliceEnd - sliceStart, StandardCharsets.UTF_8);
        }
        return str.substring(sliceStart, sliceEnd);
    }

    /**
     * Skips one complete JSON value (scalar, object, or array) with strict RFC 8259 grammar and
     * UTF-8 / UTF-16 surrogate validation. Nested containers are traversed iteratively and bounded
     * by {@code options().limits().maxDepth()}.
     */
    public void skipValue() {
        if (buf == null) {
            JsonStringReaderOps.skipValueStr(this);
            return;
        }
        skipValueUtf8();
    }

    private void skipValueUtf8() {
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespace();
        if (pos >= limit) {
            throw ProtoException.decodeError("unexpected end of JSON input at byte " + byteOffset());
        }

        byte first = buf[pos];
        if (first != '{' && first != '[') {
            skipScalar(first);
            finishValue();
            return;
        }

        if (depth >= maxDepth) {
            throw ProtoException.limitExceeded(
                "JSON nesting depth exceeds max depth " + maxDepth + " at byte " + byteOffset());
        }
        long skipBits = first == '{' ? SKIP_OBJ_START : SKIP_ARR_START;
        int skipDepth = 1;
        pos++;

        while (skipDepth > 0) {
            skipWhitespace();
            if (pos >= limit) {
                throw ProtoException.decodeError(
                    "unterminated JSON container at byte " + byteOffset());
            }
            byte state = skipDepth <= 16
                ? (byte) ((skipBits >>> ((skipDepth - 1) << 2)) & 0xFL)
                : skipOverflowStack[skipDepth - 17];
            byte b = buf[pos];
            if (state == SKIP_OBJ_START || state == SKIP_OBJ_NEXT) {
                if (b == '}') {
                    pos++;
                    skipDepth--;
                    continue;
                }
                if (state == SKIP_OBJ_NEXT) {
                    if (b != ',') {
                        throw ProtoException.decodeError(
                            "expected ',' or '}' at byte " + byteOffset());
                    }
                    pos++;
                    skipWhitespace();
                    if (pos >= limit) {
                        throw ProtoException.decodeError(
                            "unterminated JSON object at byte " + byteOffset());
                    }
                    b = buf[pos];
                }
                if (b != '"') {
                    throw ProtoException.decodeError(
                        "expected field name string at byte " + byteOffset());
                }
                skipString();
                skipWhitespace();
                if (pos >= limit || buf[pos] != ':') {
                    throw ProtoException.decodeError(
                        "expected ':' after field name at byte " + byteOffset());
                }
                pos++;
                if (skipDepth <= 16) {
                    int shift = (skipDepth - 1) << 2;
                    skipBits = (skipBits & ~(0xFL << shift)) | ((long) SKIP_OBJ_NEXT << shift);
                } else {
                    skipOverflowStack[skipDepth - 17] = SKIP_OBJ_NEXT;
                }

                skipWhitespace();
                if (pos >= limit) {
                    throw ProtoException.decodeError(
                        "expected field value at byte " + byteOffset());
                }
                b = buf[pos];
            } else {
                if (b == ']') {
                    pos++;
                    skipDepth--;
                    continue;
                }
                if (state == SKIP_ARR_NEXT) {
                    if (b != ',') {
                        throw ProtoException.decodeError(
                            "expected ',' or ']' at byte " + byteOffset());
                    }
                    pos++;
                    skipWhitespace();
                    if (pos >= limit) {
                        throw ProtoException.decodeError(
                            "unterminated JSON array at byte " + byteOffset());
                    }
                    b = buf[pos];
                }
                if (skipDepth <= 16) {
                    int shift = (skipDepth - 1) << 2;
                    skipBits = (skipBits & ~(0xFL << shift)) | ((long) SKIP_ARR_NEXT << shift);
                } else {
                    skipOverflowStack[skipDepth - 17] = SKIP_ARR_NEXT;
                }
            }

            if (b == '{' || b == '[') {
                if (skipDepth >= maxDepth - depth) {
                    throw ProtoException.limitExceeded(
                        "JSON nesting depth exceeds max depth " + maxDepth
                            + " at byte " + byteOffset());
                }
                byte nextState = b == '{' ? SKIP_OBJ_START : SKIP_ARR_START;
                if (skipDepth < 16) {
                    int shift = skipDepth << 2;
                    skipBits = (skipBits & ~(0xFL << shift)) | ((long) nextState << shift);
                } else {
                    pushSkipOverflow(skipDepth - 16, nextState);
                }
                skipDepth++;
                pos++;
            } else {
                skipScalar(b);
            }
        }
        finishValue();
    }

    /**
     * Skips trailing RFC 8259 whitespace and verifies that all containers are closed and no
     * trailing tokens remain.
     */
    public void ensureEnd() {
        if (buf != null) {
            ensureEndUtf8();
        } else {
            JsonStringReaderOps.ensureEndStr(this);
        }
    }

    void ensureEndUtf8() {
        if (depth != 0) {
            throw ProtoException.decodeError(
                "unclosed JSON container(s), depth=" + depth + " at byte " + byteOffset());
        }
        skipWhitespace();
        hasActiveSlice = false;
        if (pos != limit) {
            throw ProtoException.decodeError(
                "trailing content after JSON value at byte " + byteOffset());
        }
    }

    // ---- Field name inspection ----

    int fieldNameHash() {
        ensureActiveField();
        return keyHash;
    }

    boolean fieldNameEquals(byte[] expectedUtf8) {
        Objects.requireNonNull(expectedUtf8, "expectedUtf8");
        ensureActiveField();
        byte[] kb = this.keyBuf;
        if (kb != null) {
            return Arrays.equals(kb, keyStart, keyEnd, expectedUtf8, 0, expectedUtf8.length);
        }
        String expectedStr = new String(expectedUtf8, StandardCharsets.UTF_8);
        int start = this.keyStart;
        return this.keyEnd - start == expectedStr.length()
            && this.str.startsWith(expectedStr, start);
    }

    boolean fieldNameEquals(byte[] expectedUtf8, String expectedStr) {
        Objects.requireNonNull(expectedUtf8, "expectedUtf8");
        Objects.requireNonNull(expectedStr, "expectedStr");
        ensureActiveField();
        byte[] kb = this.keyBuf;
        if (kb != null) {
            return Arrays.equals(kb, keyStart, keyEnd, expectedUtf8, 0, expectedUtf8.length);
        }
        int start = this.keyStart;
        return this.keyEnd - start == expectedStr.length()
            && this.str.startsWith(expectedStr, start);
    }

    boolean fieldNameEqualsUtf8(byte[] expectedUtf8) {
        ensureActiveField();
        return Arrays.equals(keyBuf, keyStart, keyEnd, expectedUtf8, 0, expectedUtf8.length);
    }

    boolean fieldNameEqualsStr(byte[] expectedUtf8, String expectedStr) {
        ensureActiveField();
        byte[] kb = this.keyBuf;
        if (kb != null) {
            return Arrays.equals(kb, keyStart, keyEnd, expectedUtf8, 0, expectedUtf8.length);
        }
        int start = this.keyStart;
        return this.keyEnd - start == expectedStr.length()
            && this.str.startsWith(expectedStr, start);
    }

    /**
     * Materializes the current active field name as a {@link String}.
     *
     * @return field name string
     */
    public String fieldName() {
        return buf != null ? fieldNameUtf8() : fieldNameStr();
    }

    String fieldNameUtf8() {
        ensureActiveField();
        if (keyStart == keyEnd) {
            return "";
        }
        return new String(
            keyBuf, keyStart, keyEnd - keyStart,
            keyAscii ? StandardCharsets.ISO_8859_1 : StandardCharsets.UTF_8);
    }

    String fieldNameStr() {
        ensureActiveField();
        if (keyStart == keyEnd) {
            return "";
        }
        byte[] kb = this.keyBuf;
        if (kb != null) {
            return new String(kb, keyStart, keyEnd - keyStart, StandardCharsets.UTF_8);
        }
        return str.substring(keyStart, keyEnd);
    }

    /**
     * Parses the current active field name as a signed 32-bit integer map key.
     *
     * @return parsed key
     */
    public int fieldNameAsInt32() {
        ensureActiveField();
        byte[] kb = this.keyBuf;
        if (kb == null) {
            return JsonNumbers.parseMapKeyInt32(str, keyStart, keyEnd, pos);
        }
        return buf != null
            ? JsonNumbers.parseMapKeyInt32(kb, keyStart, keyEnd, byteOffset())
            : JsonNumbers.parseMapKeyInt32(kb, keyStart, keyEnd, str, pos);
    }

    /**
     * Parses the current active field name as an unsigned 32-bit integer map key.
     *
     * @return parsed unsigned key
     */
    public int fieldNameAsUInt32() {
        ensureActiveField();
        byte[] kb = this.keyBuf;
        if (kb == null) {
            return JsonNumbers.parseMapKeyUInt32(str, keyStart, keyEnd, pos);
        }
        return buf != null
            ? JsonNumbers.parseMapKeyUInt32(kb, keyStart, keyEnd, byteOffset())
            : JsonNumbers.parseMapKeyUInt32(kb, keyStart, keyEnd, str, pos);
    }

    /**
     * Parses the current active field name as a signed 64-bit integer map key.
     *
     * @return parsed key
     */
    public long fieldNameAsInt64() {
        ensureActiveField();
        byte[] kb = this.keyBuf;
        if (kb == null) {
            return JsonNumbers.parseMapKeyInt64(str, keyStart, keyEnd, pos);
        }
        return buf != null
            ? JsonNumbers.parseMapKeyInt64(kb, keyStart, keyEnd, byteOffset())
            : JsonNumbers.parseMapKeyInt64(kb, keyStart, keyEnd, str, pos);
    }

    /**
     * Parses the current active field name as an unsigned 64-bit integer map key.
     *
     * @return parsed unsigned key
     */
    public long fieldNameAsUInt64() {
        ensureActiveField();
        byte[] kb = this.keyBuf;
        if (kb == null) {
            return JsonNumbers.parseMapKeyUInt64(str, keyStart, keyEnd, pos);
        }
        return buf != null
            ? JsonNumbers.parseMapKeyUInt64(kb, keyStart, keyEnd, byteOffset())
            : JsonNumbers.parseMapKeyUInt64(kb, keyStart, keyEnd, str, pos);
    }

    /**
     * Parses the current active field name as a strict boolean map key ({@code "true"} or
     * {@code "false"}).
     *
     * @return parsed boolean key
     */
    public boolean fieldNameAsBool() {
        ensureActiveField();
        int len = keyEnd - keyStart;
        byte[] kb = this.keyBuf;
        if (kb != null) {
            if (len == 4 && Arrays.equals(kb, keyStart, keyEnd, TRUE_BYTES, 0, 4)) {
                return true;
            }
            if (len == 5 && Arrays.equals(kb, keyStart, keyEnd, FALSE_BYTES, 0, 5)) {
                return false;
            }
            throw ProtoException.decodeError(
                "invalid boolean map key at byte "
                    + (buf != null ? byteOffset() : JsonStringReaderOps.errByte(this, pos)));
        }
        if (len == 4 && str.regionMatches(keyStart, "true", 0, 4)) {
            return true;
        }
        if (len == 5 && str.regionMatches(keyStart, "false", 0, 5)) {
            return false;
        }
        throw ProtoException.decodeError(
            "invalid boolean map key at byte " + JsonStringReaderOps.errByte(this, pos));
    }

    // ---- Scalar readers ----

    /**
     * Reads a signed 32-bit integer from an unquoted JSON number or quoted string.
     *
     * @return parsed int32 value
     */
    public int readInt32() {
        return buf != null ? readInt32Utf8() : readInt32Str();
    }

    int readInt32Utf8() {
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespace();
        byte[] buf = this.buf;
        int limit = this.limit;
        int p = this.pos;
        if (p >= limit) {
            return readInt32Slow();
        }
        byte b = buf[p];
        boolean neg = false;
        if (b == '-') {
            neg = true;
            if (++p >= limit) {
                return readInt32Slow();
            }
            b = buf[p];
        }
        int val;
        if (b == '0') {
            p++;
            val = 0;
        } else if (b >= '1' && b <= '9') {
            val = b - '0';
            p++;
            int maxEnd = (limit - p > 8) ? (p + 8) : limit;
            while (p < maxEnd) {
                int d = buf[p] - '0';
                if (d < 0 || d > 9) {
                    break;
                }
                val = val * 10 + d;
                p++;
            }
        } else {
            return readInt32Slow();
        }
        if (p < limit && !JsonNumbers.isTokenDelimiter(buf[p])) {
            return readInt32Slow();
        }
        this.pos = p;
        finishValue();
        return neg ? -val : val;
    }

    int readInt32Str() {
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespaceStr();
        String s = this.str;
        int lim = this.limit;
        int p = this.pos;
        if (p >= lim) {
            return JsonStringReaderOps.readInt32StrSlow(this);
        }
        char c = s.charAt(p);
        boolean neg = false;
        if (c == '-') {
            neg = true;
            if (++p >= lim) {
                return JsonStringReaderOps.readInt32StrSlow(this);
            }
            c = s.charAt(p);
        }
        int val;
        if (c == '0') {
            p++;
            val = 0;
        } else if (c >= '1' && c <= '9') {
            val = c - '0';
            p++;
            int maxEnd = (lim - p > 8) ? (p + 8) : lim;
            while (p < maxEnd) {
                int d = s.charAt(p) - '0';
                if (d < 0 || d > 9) {
                    break;
                }
                val = val * 10 + d;
                p++;
            }
        } else {
            return JsonStringReaderOps.readInt32StrSlow(this);
        }
        if (p < lim && !JsonNumbers.isTokenDelimiter(s.charAt(p))) {
            return JsonStringReaderOps.readInt32StrSlow(this);
        }
        this.pos = p;
        finishValue();
        return neg ? -val : val;
    }

    private int readInt32Slow() {
        int errorPos = byteOffset();
        if (pos >= limit) {
            throw ProtoException.decodeError("expected int32 at byte " + errorPos);
        }
        int value;
        if (buf[pos] == '"') {
            readQuotedSlice();
            value = JsonNumbers.parseInt32(sliceBuf, sliceStart, sliceEnd, errorPos);
        } else {
            int start = pos;
            int end = JsonNumbers.scanJsonNumber(buf, start, limit, baseOffset);
            pos = end;
            value = JsonNumbers.parseInt32(buf, start, end, errorPos);
        }
        finishValue();
        return value;
    }

    /**
     * Reads an unsigned 32-bit integer from an unquoted JSON number or quoted string.
     *
     * @return parsed uint32 value
     */
    public int readUInt32() {
        return buf != null ? readUInt32Utf8() : readUInt32Str();
    }

    int readUInt32Utf8() {
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespace();
        byte[] buf = this.buf;
        int limit = this.limit;
        int p = this.pos;
        if (p >= limit) {
            return readUInt32Slow();
        }
        byte b = buf[p];
        int val;
        if (b == '0') {
            p++;
            val = 0;
        } else if (b >= '1' && b <= '9') {
            val = b - '0';
            p++;
            int maxEnd = (limit - p > 8) ? (p + 8) : limit;
            while (p < maxEnd) {
                int d = buf[p] - '0';
                if (d < 0 || d > 9) {
                    break;
                }
                val = val * 10 + d;
                p++;
            }
        } else {
            return readUInt32Slow();
        }
        if (p < limit && !JsonNumbers.isTokenDelimiter(buf[p])) {
            return readUInt32Slow();
        }
        this.pos = p;
        finishValue();
        return val;
    }

    int readUInt32Str() {
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespaceStr();
        String s = this.str;
        int lim = this.limit;
        int p = this.pos;
        if (p >= lim) {
            return JsonStringReaderOps.readUInt32StrSlow(this);
        }
        char c = s.charAt(p);
        int val;
        if (c == '0') {
            p++;
            val = 0;
        } else if (c >= '1' && c <= '9') {
            val = c - '0';
            p++;
            int maxEnd = (lim - p > 8) ? (p + 8) : lim;
            while (p < maxEnd) {
                int d = s.charAt(p) - '0';
                if (d < 0 || d > 9) {
                    break;
                }
                val = val * 10 + d;
                p++;
            }
        } else {
            return JsonStringReaderOps.readUInt32StrSlow(this);
        }
        if (p < lim && !JsonNumbers.isTokenDelimiter(s.charAt(p))) {
            return JsonStringReaderOps.readUInt32StrSlow(this);
        }
        this.pos = p;
        finishValue();
        return val;
    }

    private int readUInt32Slow() {
        int errorPos = byteOffset();
        if (pos >= limit) {
            throw ProtoException.decodeError("expected uint32 at byte " + errorPos);
        }
        int value;
        if (buf[pos] == '"') {
            readQuotedSlice();
            value = JsonNumbers.parseUInt32(sliceBuf, sliceStart, sliceEnd, errorPos);
        } else {
            int start = pos;
            int end = JsonNumbers.scanJsonNumber(buf, start, limit, baseOffset);
            pos = end;
            value = JsonNumbers.parseUInt32(buf, start, end, errorPos);
        }
        finishValue();
        return value;
    }

    /**
     * Reads a signed 64-bit integer from an unquoted JSON number or quoted string.
     *
     * @return parsed int64 value
     */
    public long readInt64() {
        return buf != null ? readInt64Utf8() : readInt64Str();
    }

    long readInt64Utf8() {
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespace();
        byte[] buf = this.buf;
        int limit = this.limit;
        int p = this.pos;
        fast:
        if (p < limit) {
            byte b = buf[p];
            boolean quoted = false;
            if (b == '"') {
                quoted = true;
                if (++p >= limit) {
                    break fast;
                }
                b = buf[p];
            }
            boolean neg = false;
            if (b == '-') {
                neg = true;
                if (++p >= limit) {
                    break fast;
                }
                b = buf[p];
            }
            long val;
            if (b == '0') {
                p++;
                val = 0L;
            } else if (b >= '1' && b <= '9') {
                val = b - '0';
                p++;
                int maxEnd = (limit - p > 17) ? (p + 17) : limit;
                while (p < maxEnd) {
                    int d = buf[p] - '0';
                    if (d < 0 || d > 9) {
                        break;
                    }
                    val = val * 10L + d;
                    p++;
                }
            } else {
                break fast;
            }
            if (quoted) {
                if (p >= limit || buf[p] != '"') {
                    break fast;
                }
                p++;
            } else if (p < limit && !JsonNumbers.isTokenDelimiter(buf[p])) {
                break fast;
            }
            this.pos = p;
            finishValue();
            return neg ? -val : val;
        }
        return readInt64Slow();
    }

    long readInt64Str() {
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespaceStr();
        String s = this.str;
        int lim = this.limit;
        int p = this.pos;
        fast:
        if (p < lim) {
            char c = s.charAt(p);
            boolean quoted = false;
            if (c == '"') {
                quoted = true;
                if (++p >= lim) {
                    break fast;
                }
                c = s.charAt(p);
            }
            boolean neg = false;
            if (c == '-') {
                neg = true;
                if (++p >= lim) {
                    break fast;
                }
                c = s.charAt(p);
            }
            long val;
            if (c == '0') {
                p++;
                val = 0L;
            } else if (c >= '1' && c <= '9') {
                val = c - '0';
                p++;
                int maxEnd = (lim - p > 17) ? (p + 17) : lim;
                while (p < maxEnd) {
                    int d = s.charAt(p) - '0';
                    if (d < 0 || d > 9) {
                        break;
                    }
                    val = val * 10L + d;
                    p++;
                }
            } else {
                break fast;
            }
            if (quoted) {
                if (p >= lim || s.charAt(p) != '"') {
                    break fast;
                }
                p++;
            } else if (p < lim && !JsonNumbers.isTokenDelimiter(s.charAt(p))) {
                break fast;
            }
            this.pos = p;
            finishValue();
            return neg ? -val : val;
        }
        return JsonStringReaderOps.readInt64StrSlow(this);
    }

    private long readInt64Slow() {
        int errorPos = byteOffset();
        if (pos >= limit) {
            throw ProtoException.decodeError("expected int64 at byte " + errorPos);
        }
        long value;
        if (buf[pos] == '"') {
            readQuotedSlice();
            value = JsonNumbers.parseInt64(sliceBuf, sliceStart, sliceEnd, errorPos);
        } else {
            int start = pos;
            int end = JsonNumbers.scanJsonNumber(buf, start, limit, baseOffset);
            pos = end;
            value = JsonNumbers.parseInt64(buf, start, end, errorPos);
        }
        finishValue();
        return value;
    }

    /**
     * Reads an unsigned 64-bit integer from an unquoted JSON number or quoted string.
     *
     * @return parsed uint64 value
     */
    public long readUInt64() {
        return buf != null ? readUInt64Utf8() : readUInt64Str();
    }

    long readUInt64Utf8() {
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespace();
        byte[] buf = this.buf;
        int limit = this.limit;
        int p = this.pos;
        if (p >= limit) {
            return readUInt64Slow();
        }
        byte b = buf[p];
        boolean quoted = false;
        if (b == '"') {
            quoted = true;
            if (++p >= limit) {
                return readUInt64Slow();
            }
            b = buf[p];
        }
        long val;
        if (b == '0') {
            p++;
            val = 0L;
        } else if (b >= '1' && b <= '9') {
            val = b - '0';
            p++;
            int maxEnd = (limit - p > 18) ? (p + 18) : limit;
            while (p < maxEnd) {
                int d = buf[p] - '0';
                if (d < 0 || d > 9) {
                    break;
                }
                val = val * 10L + d;
                p++;
            }
        } else {
            return readUInt64Slow();
        }
        if (quoted) {
            if (p >= limit || buf[p] != '"') {
                return readUInt64Slow();
            }
            p++;
        } else if (p < limit && !JsonNumbers.isTokenDelimiter(buf[p])) {
            return readUInt64Slow();
        }
        this.pos = p;
        finishValue();
        return val;
    }

    long readUInt64Str() {
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespaceStr();
        String s = this.str;
        int lim = this.limit;
        int p = this.pos;
        if (p >= lim) {
            return JsonStringReaderOps.readUInt64StrSlow(this);
        }
        char c = s.charAt(p);
        boolean quoted = false;
        if (c == '"') {
            quoted = true;
            if (++p >= lim) {
                return JsonStringReaderOps.readUInt64StrSlow(this);
            }
            c = s.charAt(p);
        }
        long val;
        if (c == '0') {
            p++;
            val = 0L;
        } else if (c >= '1' && c <= '9') {
            val = c - '0';
            p++;
            int maxEnd = (lim - p > 18) ? (p + 18) : lim;
            while (p < maxEnd) {
                int d = s.charAt(p) - '0';
                if (d < 0 || d > 9) {
                    break;
                }
                val = val * 10L + d;
                p++;
            }
        } else {
            return JsonStringReaderOps.readUInt64StrSlow(this);
        }
        if (quoted) {
            if (p >= lim || s.charAt(p) != '"') {
                return JsonStringReaderOps.readUInt64StrSlow(this);
            }
            p++;
        } else if (p < lim && !JsonNumbers.isTokenDelimiter(s.charAt(p))) {
            return JsonStringReaderOps.readUInt64StrSlow(this);
        }
        this.pos = p;
        finishValue();
        return val;
    }

    private long readUInt64Slow() {
        int errorPos = byteOffset();
        if (pos >= limit) {
            throw ProtoException.decodeError("expected uint64 at byte " + errorPos);
        }
        long value;
        if (buf[pos] == '"') {
            readQuotedSlice();
            value = JsonNumbers.parseUInt64(sliceBuf, sliceStart, sliceEnd, errorPos);
        } else {
            int start = pos;
            int end = JsonNumbers.scanJsonNumber(buf, start, limit, baseOffset);
            pos = end;
            value = JsonNumbers.parseUInt64(buf, start, end, errorPos);
        }
        finishValue();
        return value;
    }

    /**
     * Reads a 32-bit float from an unquoted JSON number or quoted string (including {@code "NaN"},
     * {@code "Infinity"}, and {@code "-Infinity"}).
     *
     * @return parsed float value
     */
    public float readFloat() {
        return buf != null ? readFloatUtf8() : readFloatStr();
    }

    float readFloatUtf8() {
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespace();
        byte[] b = this.buf;
        int lim = this.limit;
        int p = this.pos;
        fast:
        if (p < lim) {
            boolean neg = false;
            if (b[p] == '-') {
                neg = true;
                p++;
            }
            int d;
            if (p < lim && (d = (char) (b[p] - '0')) <= 9) {
                p++;
                long sig = d;
                int dotPos = d == 0 ? -1 : 0;
                byte c = 0;
                for (; p < lim; p++) {
                    int dig = (char) ((c = b[p]) - '0');
                    if (dig <= 9) {
                        if (sig >= MAX_FAST_SIG || dotPos < 0) {
                            break fast;
                        }
                        sig = sig * 10L + dig;
                    } else if (c == '.' && dotPos <= 0) {
                        dotPos = p + 1;
                    } else {
                        break;
                    }
                }
                int fracDigits = 0;
                if (dotPos <= 0 || (fracDigits = p - dotPos) != 0) {
                    if (p < lim && !JsonNumbers.isTokenDelimiter(c)) {
                        if ((c | 0x20) == 'e') {
                            return readFloatWithExp(p, neg, sig, fracDigits);
                        }
                        break fast;
                    }
                    float v = JsonDoubles.tryParseFloat(neg, sig, -fracDigits);
                    if (Float.isFinite(v)) {
                        this.pos = p;
                        finishValue();
                        return v;
                    }
                }
            }
        }
        return readFloatSlow();
    }

    float readFloatStr() {
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespaceStr();
        String s = this.str;
        int lim = this.limit;
        int p = this.pos;
        fast:
        if (p < lim) {
            boolean neg = false;
            if (s.charAt(p) == '-') {
                neg = true;
                p++;
            }
            int d;
            if (p < lim && (d = (char) (s.charAt(p) - '0')) <= 9) {
                p++;
                long sig = d;
                int dotPos = d == 0 ? -1 : 0;
                char c = 0;
                for (; p < lim; p++) {
                    int dig = (char) ((c = s.charAt(p)) - '0');
                    if (dig <= 9) {
                        if (sig >= MAX_FAST_SIG || dotPos < 0) {
                            break fast;
                        }
                        sig = sig * 10L + dig;
                    } else if (c == '.' && dotPos <= 0) {
                        dotPos = p + 1;
                    } else {
                        break;
                    }
                }
                int fracDigits = 0;
                if (dotPos <= 0 || (fracDigits = p - dotPos) != 0) {
                    if (p < lim && !JsonNumbers.isTokenDelimiter(c)) {
                        if ((c | 0x20) == 'e') {
                            return JsonStringReaderOps.readFloatWithExpStr(this, p, neg, sig, fracDigits);
                        }
                        break fast;
                    }
                    float v = JsonDoubles.tryParseFloat(neg, sig, -fracDigits);
                    if (Float.isFinite(v)) {
                        this.pos = p;
                        finishValue();
                        return v;
                    }
                }
            }
        }
        return JsonStringReaderOps.readFloatStrSlow(this);
    }

    private float readFloatWithExp(int p, boolean neg, long sig, int fracDigits) {
        byte[] b = this.buf;
        int lim = this.limit;
        if (++p >= lim) {
            return readFloatSlow();
        }
        boolean expNeg = false;
        byte c = b[p];
        if (c == '-' || c == '+') {
            expNeg = (c == '-');
            if (++p >= lim) {
                return readFloatSlow();
            }
            c = b[p];
        }
        int d = (char) (c - '0');
        if (d > 9) {
            return readFloatSlow();
        }
        int exp = d;
        p++;
        int expEnd = (lim - p > 3) ? (p + 3) : lim;
        while (p < expEnd && (d = (char) (b[p] - '0')) <= 9) {
            exp = exp * 10 + d;
            p++;
        }
        if (p < lim && !JsonNumbers.isTokenDelimiter(b[p])) {
            return readFloatSlow();
        }
        float v = sig == 0L
            ? (neg ? -0.0f : 0.0f)
            : JsonDoubles.tryParseFloat(neg, sig, (expNeg ? -exp : exp) - fracDigits);
        if (Float.isFinite(v)) {
            this.pos = p;
            finishValue();
            return v;
        }
        return readFloatSlow();
    }

    private float readFloatSlow() {
        int errorPos = byteOffset();
        if (pos >= limit) {
            throw ProtoException.decodeError("expected float at byte " + errorPos);
        }
        float value;
        if (buf[pos] == '"') {
            readQuotedSlice();
            value = JsonNumbers.parseFloat(sliceBuf, sliceStart, sliceEnd, true, errorPos);
        } else {
            int start = pos;
            int end = JsonNumbers.scanJsonNumber(buf, start, limit, baseOffset);
            pos = end;
            value = JsonNumbers.parseFloat(buf, start, end, false, errorPos);
        }
        finishValue();
        return value;
    }

    /**
     * Reads a 64-bit double from an unquoted JSON number or quoted string (including
     * {@code "NaN"}, {@code "Infinity"}, and {@code "-Infinity"}).
     *
     * @return parsed double value
     */
    public double readDouble() {
        return buf != null ? readDoubleUtf8() : readDoubleStr();
    }

    double readDoubleUtf8() {
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespace();
        byte[] b = this.buf;
        int lim = this.limit;
        int p = this.pos;
        fast:
        if (p < lim) {
            boolean neg = false;
            if (b[p] == '-') {
                neg = true;
                p++;
            }
            int d;
            if (p < lim && (d = (char) (b[p] - '0')) <= 9) {
                p++;
                long sig = d;
                int dotPos = d == 0 ? -1 : 0;
                byte c = 0;
                for (; p < lim; p++) {
                    int dig = (char) ((c = b[p]) - '0');
                    if (dig <= 9) {
                        if (sig >= MAX_FAST_SIG || dotPos < 0) {
                            break fast;
                        }
                        sig = sig * 10L + dig;
                    } else if (c == '.' && dotPos <= 0) {
                        dotPos = p + 1;
                    } else {
                        break;
                    }
                }
                int fracDigits = 0;
                if (dotPos <= 0 || (fracDigits = p - dotPos) != 0) {
                    if (p < lim && !JsonNumbers.isTokenDelimiter(c)) {
                        if ((c | 0x20) == 'e') {
                            return readDoubleWithExp(p, neg, sig, fracDigits);
                        }
                        break fast;
                    }
                    double v = JsonDoubles.tryParseDouble(neg, sig, -fracDigits);
                    if (Double.isFinite(v)) {
                        this.pos = p;
                        finishValue();
                        return v;
                    }
                }
            }
        }
        return readDoubleSlow();
    }

    double readDoubleStr() {
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespaceStr();
        String s = this.str;
        int lim = this.limit;
        int p = this.pos;
        fast:
        if (p < lim) {
            boolean neg = false;
            if (s.charAt(p) == '-') {
                neg = true;
                p++;
            }
            int d;
            if (p < lim && (d = (char) (s.charAt(p) - '0')) <= 9) {
                p++;
                long sig = d;
                int dotPos = d == 0 ? -1 : 0;
                char c = 0;
                for (; p < lim; p++) {
                    int dig = (char) ((c = s.charAt(p)) - '0');
                    if (dig <= 9) {
                        if (sig >= MAX_FAST_SIG || dotPos < 0) {
                            break fast;
                        }
                        sig = sig * 10L + dig;
                    } else if (c == '.' && dotPos <= 0) {
                        dotPos = p + 1;
                    } else {
                        break;
                    }
                }
                int fracDigits = 0;
                if (dotPos <= 0 || (fracDigits = p - dotPos) != 0) {
                    if (p < lim && !JsonNumbers.isTokenDelimiter(c)) {
                        if ((c | 0x20) == 'e') {
                            return JsonStringReaderOps.readDoubleWithExpStr(this, p, neg, sig, fracDigits);
                        }
                        break fast;
                    }
                    double v = JsonDoubles.tryParseDouble(neg, sig, -fracDigits);
                    if (Double.isFinite(v)) {
                        this.pos = p;
                        finishValue();
                        return v;
                    }
                }
            }
        }
        return JsonStringReaderOps.readDoubleStrSlow(this);
    }

    private double readDoubleWithExp(int p, boolean neg, long sig, int fracDigits) {
        byte[] b = this.buf;
        int lim = this.limit;
        if (++p >= lim) {
            return readDoubleSlow();
        }
        boolean expNeg = false;
        byte c = b[p];
        if (c == '-' || c == '+') {
            expNeg = (c == '-');
            if (++p >= lim) {
                return readDoubleSlow();
            }
            c = b[p];
        }
        int d = (char) (c - '0');
        if (d > 9) {
            return readDoubleSlow();
        }
        int exp = d;
        p++;
        int expEnd = (lim - p > 3) ? (p + 3) : lim;
        while (p < expEnd && (d = (char) (b[p] - '0')) <= 9) {
            exp = exp * 10 + d;
            p++;
        }
        if (p < lim && !JsonNumbers.isTokenDelimiter(b[p])) {
            return readDoubleSlow();
        }
        double v = sig == 0L
            ? (neg ? -0.0d : 0.0d)
            : JsonDoubles.tryParseDouble(neg, sig, (expNeg ? -exp : exp) - fracDigits);
        if (Double.isFinite(v)) {
            this.pos = p;
            finishValue();
            return v;
        }
        return readDoubleSlow();
    }

    private double readDoubleSlow() {
        int errorPos = byteOffset();
        if (pos >= limit) {
            throw ProtoException.decodeError("expected double at byte " + errorPos);
        }
        double value;
        if (buf[pos] == '"') {
            readQuotedSlice();
            value = JsonNumbers.parseDouble(sliceBuf, sliceStart, sliceEnd, true, errorPos);
        } else {
            int start = pos;
            int end = JsonNumbers.scanJsonNumber(buf, start, limit, baseOffset);
            pos = end;
            value = JsonNumbers.parseDouble(buf, start, end, false, errorPos);
        }
        finishValue();
        return value;
    }

    /**
     * Reads a strict JSON boolean literal ({@code true} or {@code false}).
     *
     * @return parsed boolean value
     */
    public boolean readBool() {
        return buf != null ? readBoolUtf8() : readBoolStr();
    }

    boolean readBoolUtf8() {
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespace();
        if (pos >= limit) {
            throw ProtoException.decodeError("expected JSON boolean at byte " + byteOffset());
        }
        byte b = buf[pos];
        boolean value;
        if (b == 't') {
            skipTrue();
            value = true;
        } else if (b == 'f') {
            skipFalse();
            value = false;
        } else {
            throw ProtoException.decodeError("expected JSON boolean at byte " + byteOffset());
        }
        finishValue();
        return value;
    }

    boolean readBoolStr() {
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespaceStr();
        if (pos >= limit) {
            throw ProtoException.decodeError(
                "expected JSON boolean at byte " + JsonStringReaderOps.errByte(this, pos));
        }
        char c = str.charAt(pos);
        boolean value;
        if (c == 't') {
            JsonStringReaderOps.skipTrueStr(this);
            value = true;
        } else if (c == 'f') {
            JsonStringReaderOps.skipFalseStr(this);
            value = false;
        } else {
            throw ProtoException.decodeError(
                "expected JSON boolean at byte " + JsonStringReaderOps.errByte(this, pos));
        }
        finishValue();
        return value;
    }

    /**
     * Reads a JSON string with strict RFC 8259 escape, surrogate-pair, and UTF-8 validation.
     *
     * @return decoded string
     */
    public String readString() {
        return buf != null ? readStringUtf8() : readStringStr();
    }

    String readStringUtf8() {
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespace();
        if (pos >= limit || buf[pos] != '"') {
            throw ProtoException.decodeError("expected JSON string at byte " + byteOffset());
        }
        int start = ++pos;
        if (start < limit && buf[start] == '"') {
            pos = start + 1;
            finishValue();
            return "";
        }
        int p = scanPlainAscii(start);
        if (p < limit && buf[p] == '"') {
            pos = p + 1;
            finishValue();
            return new String(buf, start, p - start, StandardCharsets.ISO_8859_1);
        }

        // Slow path: UTF-8 multi-byte characters or escape sequences decoded directly to UTF-16.
        return readUtf8StringFast(start, p);
    }

    String readStringStr() {
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespaceStr();
        String s = this.str;
        int lim = this.limit;
        int p = this.pos;
        if (p >= lim || s.charAt(p) != '"') {
            throw ProtoException.decodeError(
                "expected JSON string at byte " + JsonStringReaderOps.errByte(this, p));
        }
        int start = ++p;
        if (start < lim && s.charAt(start) == '"') {
            this.pos = start + 1;
            finishValue();
            return "";
        }
        int fastLim = (lim - start > 24) ? (start + 24) : lim;
        while (p < fastLim) {
            char c = s.charAt(p);
            if ((char) (c - 0x20) < 0xD7E0 && c != '"' && c != '\\') {
                p++;
            } else if (c == '"') {
                this.pos = p + 1;
                finishValue();
                return s.substring(start, p);
            } else {
                break;
            }
        }
        if (p < lim) {
            char c = s.charAt(p);
            if (c == '"') {
                this.pos = p + 1;
                finishValue();
                return s.substring(start, p);
            }
            if (c != '\\' && c >= 0x20) {
                int end = s.indexOf('"', p);
                if (end >= 0 && JsonCharStrings.validateNoBackslashCtrlSurrogate(s, p, end)) {
                    this.pos = end + 1;
                    finishValue();
                    return s.substring(start, end);
                }
            }
        }
        return JsonStringReaderOps.readStringStrSlow(this, start, p);
    }

    /**
     * Reads a Base64-encoded JSON string (standard {@code +/} or URL-safe {@code -_} with optional
     * {@code '='} padding).
     *
     * @return decoded bytes (shared empty array for {@code ""})
     */
    public byte[] readBytes() {
        return buf != null ? readBytesUtf8() : JsonStringReaderOps.readBytesStr(this);
    }

    byte[] readBytesUtf8() {
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespace();
        int errorPos = byteOffset();
        if (pos >= limit || buf[pos] != '"') {
            throw ProtoException.decodeError("expected Base64 JSON string at byte " + errorPos);
        }
        readQuotedSlice();
        byte[] decoded = JsonBase64.decode(sliceBuf, sliceStart, sliceEnd, errorPos);
        finishValue();
        return decoded;
    }

    /**
     * Reads a Base64-encoded JSON string wrapped in a {@link ByteBuffer}.
     *
     * @return decoded byte buffer
     */
    public ByteBuffer readByteBuffer() {
        return ByteBuffer.wrap(readBytes());
    }

    // ---- Any & WKT SPI (package-private, exposed via JsonSpi) ----

    <T> T readStringSlice(
        JsonSpi.ByteSliceParser<T> byteParser,
        JsonSpi.CharSliceParser<T> charParser) {
        return buf != null
            ? readStringSliceUtf8(byteParser)
            : JsonStringReaderOps.readStringSliceStr(this, byteParser, charParser);
    }

    <T> T readStringSliceUtf8(JsonSpi.ByteSliceParser<T> byteParser) {
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespace();
        if (pos >= limit || buf[pos] != '"') {
            throw ProtoException.decodeError("expected JSON string at byte " + byteOffset());
        }
        readQuotedSlice();
        finishValue();
        return byteParser.parse(sliceBuf, sliceStart, sliceEnd);
    }

    String tryBeginAnyAtType() {
        return buf != null ? tryBeginAnyAtTypeUtf8() : tryBeginAnyAtTypeStr();
    }

    String tryBeginAnyAtTypeUtf8() {
        ensureValuePosition();
        skipWhitespace();
        byte[] b = this.buf;
        int lim = this.limit;
        int p = this.pos;
        if (p >= lim || b[p] != '{') {
            throw expectedOpenBrace(p - baseOffset);
        }
        if (depth >= maxDepth) {
            throw maxDepthExceeded(p - baseOffset);
        }
        p++;
        while (p < lim && JsonNumbers.isWhitespace(b[p])) {
            p++;
        }
        if (p >= lim) {
            return null;
        }
        if (b[p] == '}') {
            this.pos = p + 1;
            this.hasActiveField = false;
            this.hasActiveSlice = false;
            finishValue();
            return "";
        }
        if (lim - p < 8
            || b[p] != '"'
            || b[p + 1] != '@'
            || b[p + 2] != 't'
            || b[p + 3] != 'y'
            || b[p + 4] != 'p'
            || b[p + 5] != 'e'
            || b[p + 6] != '"') {
            return null;
        }
        p += 7;
        while (p < lim && JsonNumbers.isWhitespace(b[p])) {
            p++;
        }
        if (p >= lim || b[p] != ':') {
            return null;
        }
        return finishBeginAnyAtTypeUtf8(p + 1);
    }

    String tryBeginAnyAtTypeStr() {
        ensureValuePosition();
        skipWhitespaceStr();
        String s = this.str;
        int lim = this.limit;
        int p = this.pos;
        if (p >= lim || s.charAt(p) != '{') {
            throw expectedOpenBrace(JsonStringReaderOps.errByte(this, p));
        }
        if (depth >= maxDepth) {
            throw maxDepthExceeded(JsonStringReaderOps.errByte(this, p));
        }
        p++;
        while (p < lim && JsonNumbers.isWhitespace(s.charAt(p))) {
            p++;
        }
        if (p >= lim) {
            return null;
        }
        if (s.charAt(p) == '}') {
            this.pos = p + 1;
            this.hasActiveField = false;
            this.hasActiveSlice = false;
            finishValue();
            return "";
        }
        if (lim - p < 8
            || s.charAt(p) != '"'
            || s.charAt(p + 1) != '@'
            || s.charAt(p + 2) != 't'
            || s.charAt(p + 3) != 'y'
            || s.charAt(p + 4) != 'p'
            || s.charAt(p + 5) != 'e'
            || s.charAt(p + 6) != '"') {
            return null;
        }
        p += 7;
        while (p < lim && JsonNumbers.isWhitespace(s.charAt(p))) {
            p++;
        }
        if (p >= lim || s.charAt(p) != ':') {
            return null;
        }
        return finishBeginAnyAtTypeStr(p + 1);
    }

    private String finishBeginAnyAtTypeUtf8(int afterColonPos) {
        this.pos = afterColonPos;
        this.hasActiveField = false;
        this.hasActiveSlice = false;
        finishValue();
        pushContainer(STATE_OBJECT_VALUE);
        String typeUrl = readStringUtf8();
        if (typeUrl.isEmpty()) {
            throw ProtoException.decodeError("invalid @type in Any: ");
        }
        return typeUrl;
    }

    private String finishBeginAnyAtTypeStr(int afterColonPos) {
        this.pos = afterColonPos;
        this.hasActiveField = false;
        this.hasActiveSlice = false;
        finishValue();
        pushContainer(STATE_OBJECT_VALUE);
        String typeUrl = readStringStr();
        if (typeUrl.isEmpty()) {
            throw ProtoException.decodeError("invalid @type in Any: ");
        }
        return typeUrl;
    }

    private ProtoException expectedOpenBrace(long offset) {
        return ProtoException.decodeError("expected '{' at byte " + offset);
    }

    private ProtoException maxDepthExceeded(long offset) {
        return ProtoException.limitExceeded(
            "JSON nesting depth exceeds max depth " + maxDepth + " at byte " + offset);
    }

    int beginOpenedAnyObject() {
        if (depth == 0) {
            throw new IllegalStateException("not inside an opened Any JSON object");
        }
        byte state = topState();
        if (state == STATE_OBJECT_PENDING_ANY) {
            throw new IllegalStateException("previous beginOpenedAnyObject was not consumed");
        }
        if (state != STATE_OBJECT_AFTER_VALUE) {
            throw new IllegalStateException("not positioned after @type in an opened Any JSON object");
        }
        int token = ignoreAtTypeSize;
        ensureIgnoreAtTypeCapacity(token);
        ignoreAtTypeDepths[token] = depth;
        ignoreAtTypeSeen[token] = true;
        ignoreAtTypeSize = token + 1;
        syncSlowMask();
        setTopState(STATE_OBJECT_PENDING_ANY);
        return token;
    }

    void endOpenedAnyObject(int token, boolean completed) {
        boolean unconsumed = token >= 0
            && token < ignoreAtTypeSize
            && depth == ignoreAtTypeDepths[token]
            && depth > 0
            && topState() == STATE_OBJECT_PENDING_ANY;
        if (unconsumed) {
            setTopState(STATE_OBJECT_AFTER_VALUE);
        }
        popIgnoreAtType(token);
        if (completed && unconsumed) {
            throw ProtoException.decodeError("Any delegate codec did not read a JSON object");
        }
    }

    JsonSpi.Mark mark() {
        byte[] overflowSnapshot = depth > 17
            ? Arrays.copyOf(overflowStack, depth - 17)
            : null;
        int[] ignoreDepthsSnapshot = null;
        boolean[] ignoreSeenSnapshot = null;
        if (ignoreAtTypeSize > 0) {
            ignoreDepthsSnapshot = Arrays.copyOf(ignoreAtTypeDepths, ignoreAtTypeSize);
            ignoreSeenSnapshot = Arrays.copyOf(ignoreAtTypeSeen, ignoreAtTypeSize);
        }
        return new JsonSpi.Mark(
            this, pos, depth, topState(), stateBits,
            overflowSnapshot, ignoreDepthsSnapshot, ignoreSeenSnapshot);
    }

    void rewindTo(JsonSpi.Mark mark) {
        Objects.requireNonNull(mark, "mark");
        if (mark.owner != this) {
            throw new IllegalArgumentException("mark belongs to a different JsonReader");
        }
        if (mark.depth < 0 || mark.depth > maxDepth) {
            throw new IllegalStateException("invalid mark depth: " + mark.depth);
        }
        if (mark.depth > 17) {
            if (this.overflowStack == null
                || mark.overflowSnapshot == null
                || mark.overflowSnapshot.length != mark.depth - 17
                || this.overflowStack.length < mark.overflowSnapshot.length) {
                throw new IllegalStateException("invalid mark depth: " + mark.depth);
            }
            System.arraycopy(
                mark.overflowSnapshot, 0, this.overflowStack, 0, mark.overflowSnapshot.length);
        }
        this.pos = mark.pos;
        this.depth = mark.depth;
        this.state = (byte) (mark.topState | this.slowMask);
        this.stateBits = mark.stateBits;
        if (this.ignoreAtTypeSize > 0) {
            int snapLen = mark.ignoreAtTypeSeenSnapshot != null
                ? mark.ignoreAtTypeSeenSnapshot.length
                : 0;
            for (int i = 0; i < this.ignoreAtTypeSize; i++) {
                if (i < snapLen
                    && this.ignoreAtTypeDepths[i] == mark.ignoreAtTypeDepthsSnapshot[i]) {
                    this.ignoreAtTypeSeen[i] = mark.ignoreAtTypeSeenSnapshot[i];
                } else {
                    this.ignoreAtTypeSeen[i] = false;
                }
            }
        }
        this.hasActiveField = false;
        this.hasActiveSlice = false;
    }

    int pushIgnoreAtTypeForNextObject() {
        int token = ignoreAtTypeSize;
        ensureIgnoreAtTypeCapacity(token);
        ignoreAtTypeDepths[token] = depth + 1;
        ignoreAtTypeSeen[token] = false;
        ignoreAtTypeSize = token + 1;
        syncSlowMask();
        return token;
    }

    private void ensureIgnoreAtTypeCapacity(int token) {
        if (ignoreAtTypeDepths == null) {
            ignoreAtTypeDepths = new int[4];
            ignoreAtTypeSeen = new boolean[4];
        } else if (token == ignoreAtTypeDepths.length) {
            if (token >= MAX_ARRAY_SIZE) {
                throw ProtoException.limitExceeded(
                    "Any @type ignore stack exceeds max capacity " + MAX_ARRAY_SIZE
                        + " at byte "
                        + (buf != null ? byteOffset() : JsonStringReaderOps.errByte(this, pos)));
            }
            int newLen = ignoreAtTypeDepths.length << 1;
            if (newLen < 0 || newLen > MAX_ARRAY_SIZE) {
                newLen = MAX_ARRAY_SIZE;
            }
            ignoreAtTypeDepths = Arrays.copyOf(ignoreAtTypeDepths, newLen);
            ignoreAtTypeSeen = Arrays.copyOf(ignoreAtTypeSeen, newLen);
        }
    }

    void popIgnoreAtType(int token) {
        if (token != ignoreAtTypeSize - 1) {
            throw new IllegalStateException("mismatched popIgnoreAtType token: " + token);
        }
        ignoreAtTypeSize = token;
        syncSlowMask();
    }

    // ---- Internal state & scanning helpers ----

    private void syncSlowMask() {
        byte mask = this.ignoreAtTypeSize != 0 ? SLOW_FLAG : 0;
        this.slowMask = mask;
        this.state = (byte) ((this.state & 0x7F) | mask);
    }

    private int byteOffset() {
        return pos - baseOffset;
    }

    private void ensureActiveField() {
        if (!hasActiveField) {
            throw new IllegalStateException("no active object field");
        }
    }

    private void ensureActiveSlice() {
        if (!hasActiveSlice) {
            throw new IllegalStateException("no active string slice");
        }
    }

    byte topState() {
        return (byte) (this.state & 0x7F);
    }

    void setTopState(byte s) {
        this.state = (byte) (s | this.slowMask);
    }

    void ensureValuePosition() {
        byte s = this.state;
        if (s != STATE_OBJECT_VALUE && s != STATE_ARRAY_VALUE) {
            ensureValuePositionSlow();
        }
    }

    private void ensureValuePositionSlow() {
        byte s = (byte) (this.state & 0x7F);
        if (s == STATE_OBJECT_VALUE || s == STATE_ARRAY_VALUE || s == STATE_ROOT_BEFORE) {
            return;
        }
        if (s == STATE_ROOT_AFTER) {
            throw new IllegalStateException("root JSON value already consumed");
        }
        throw new IllegalStateException("not positioned at a JSON value");
    }

    boolean ensureValuePositionOrPendingAny() {
        byte s = this.state;
        if (s == STATE_OBJECT_VALUE || s == STATE_ARRAY_VALUE || s == STATE_ROOT_BEFORE) {
            return false;
        }
        return ensureValuePositionOrPendingAnySlow();
    }

    private boolean ensureValuePositionOrPendingAnySlow() {
        byte s = (byte) (this.state & 0x7F);
        if (s == STATE_OBJECT_VALUE || s == STATE_ARRAY_VALUE || s == STATE_ROOT_BEFORE) {
            return false;
        }
        if (s == STATE_OBJECT_PENDING_ANY) {
            return true;
        }
        if (s == STATE_ROOT_AFTER) {
            throw new IllegalStateException("root JSON value already consumed");
        }
        throw new IllegalStateException("not positioned at a JSON value");
    }

    void finishValue() {
        this.state = (byte) (this.state + 1);
    }

    void pushContainer(byte childState) {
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
                        "JSON nesting depth exceeds max stack capacity " + cap
                            + " at byte "
                            + (buf != null ? byteOffset() : JsonStringReaderOps.errByte(this, pos)));
                }
                int overflowCap = cap - 17;
                int idx = d - 17;
                byte[] ov = this.overflowStack;
                if (ov == null) {
                    ov = new byte[Math.min(INITIAL_STACK_CAPACITY, overflowCap)];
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

    void popContainer() {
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

    void pushSkipOverflow(int idx, byte state) {
        if (skipOverflowStack == null) {
            skipOverflowStack = new byte[Math.min(INITIAL_STACK_CAPACITY, maxDepth - 16)];
        } else if (idx == skipOverflowStack.length) {
            int cap = Math.min(maxDepth, MAX_ARRAY_SIZE) - 16;
            if (idx >= cap) {
                throw ProtoException.limitExceeded(
                    "JSON nesting depth exceeds max stack capacity " + (cap + 16)
                        + " at byte "
                        + (buf != null ? byteOffset() : JsonStringReaderOps.errByte(this, pos)));
            }
            int newLen = skipOverflowStack.length << 1;
            if (newLen < 0 || newLen > cap) {
                newLen = cap;
            }
            skipOverflowStack = Arrays.copyOf(skipOverflowStack, newLen);
        }
        skipOverflowStack[idx] = state;
    }

    boolean isCurrentKeyAtType() {
        if (keyHash != AT_TYPE_HASH || (keyEnd - keyStart) != 5) {
            return false;
        }
        byte[] kb = this.keyBuf;
        return kb != null
            ? Arrays.equals(kb, keyStart, keyEnd, AT_TYPE_BYTES, 0, 5)
            : str.regionMatches(keyStart, "@type", 0, 5);
    }

    private void skipWhitespace() {
        int p = pos;
        if (p < limit && JsonNumbers.isWhitespace(buf[p])) {
            p++;
            while (p < limit && JsonNumbers.isWhitespace(buf[p])) {
                p++;
            }
            pos = p;
        }
    }

    private void skipWhitespaceStr() {
        int p = pos;
        if (p < limit && str.charAt(p) <= ' ') {
            JsonStringReaderOps.skipWhitespaceStr(this);
        }
    }

    private int scanPlainAscii(int p) {
        byte[] buf = this.buf;
        int limit = this.limit;
        int swarLimit = limit - 8;
        while (p <= swarLimit) {
            long w = (long) LONG_LE.get(buf, p);
            long q = w ^ 0x2222_2222_2222_2222L;
            long s = w ^ 0x5C5C_5C5C_5C5C_5C5CL;
            long mask = (w | (w - 0x2020_2020_2020_2020L)
                | (q - 0x0101_0101_0101_0101L)
                | (s - 0x0101_0101_0101_0101L)) & 0x8080_8080_8080_8080L;
            if (mask != 0L) {
                return p + (Long.numberOfTrailingZeros(mask) >>> 3);
            }
            p += 8;
        }
        while (p < limit) {
            byte b = buf[p];
            if (b >= 0x20 && b != '"' && b != '\\') {
                p++;
            } else {
                break;
            }
        }
        return p;
    }

    private String readUtf8StringFast(int start, int p) {
        byte[] buf = this.buf;
        int limit = this.limit;
        if (p >= limit) {
            throw ProtoException.decodeError(
                "unterminated JSON string at byte " + (p - baseOffset));
        }
        int prefixLen = p - start;
        long initCapLong = (long) prefixLen + 2L;
        if (initCapLong > MAX_ARRAY_SIZE) {
            throw ProtoException.limitExceeded("string scratch buffer exceeds max array size");
        }
        ensureCharScratchFresh((int) initCapLong);
        char[] out = this.charScratch;
        for (int i = 0; i < prefixLen; i++) {
            out[i] = (char) buf[start + i];
        }
        int outLen = prefixLen;
        int maxOut = out.length - 2;

        while (p < limit) {
            byte b = buf[p];
            if (b < 0) {
                if (outLen > maxOut) {
                    ensureCharScratch(outLen, 2);
                    out = this.charScratch;
                    maxOut = out.length - 2;
                }
                if (b >= (byte) 0xE1 && b <= (byte) 0xEF && b != (byte) 0xED) {
                    if (limit - p >= 3) {
                        byte b1 = buf[p + 1];
                        byte b2 = buf[p + 2];
                        if (b1 <= (byte) 0xBF && b2 <= (byte) 0xBF) {
                            out[outLen++] = (char) (((b & 0x0F) << 12)
                                | ((b1 & 0x3F) << 6)
                                | (b2 & 0x3F));
                            p += 3;
                            continue;
                        }
                    }
                } else if (b >= (byte) 0xC2 && b <= (byte) 0xDF) {
                    if (limit - p >= 2) {
                        byte b1 = buf[p + 1];
                        if (b1 <= (byte) 0xBF) {
                            out[outLen++] = (char) (((b & 0x1F) << 6) | (b1 & 0x3F));
                            p += 2;
                            continue;
                        }
                    }
                }
                int packed = JsonStrings.decodeUtf8Char(buf, p, limit, baseOffset);
                p += packed >>> 24;
                int cp = packed & 0x00FF_FFFF;
                if (cp <= 0xFFFF) {
                    out[outLen++] = (char) cp;
                } else {
                    out[outLen++] = Character.highSurrogate(cp);
                    out[outLen++] = Character.lowSurrogate(cp);
                }
            } else if (b >= 0x20 && b != '"' && b != '\\') {
                if (outLen >= out.length) {
                    ensureCharScratch(outLen, 1);
                    out = this.charScratch;
                    maxOut = out.length - 2;
                }
                int asciiLim = p + Math.min(limit - p, out.length - outLen);
                do {
                    out[outLen++] = (char) b;
                } while (++p < asciiLim && (b = buf[p]) >= 0x20 && b != '"' && b != '\\');
            } else if (b == '"') {
                this.pos = p + 1;
                finishValue();
                return outLen == 0 ? "" : new String(out, 0, outLen);
            } else if (b == '\\') {
                return unescapeUtf8StringSlow(p, outLen);
            } else {
                throw ProtoException.decodeError(
                    "unescaped control character in JSON string at byte " + (p - baseOffset));
            }
        }
        throw ProtoException.decodeError("unterminated JSON string at byte " + (p - baseOffset));
    }

    private String unescapeUtf8StringSlow(int p, int outLen) {
        byte[] buf = this.buf;
        int limit = this.limit;
        char[] out = this.charScratch;

        while (p < limit) {
            byte b = buf[p];
            if (b >= 0x20 && b != '"' && b != '\\') {
                int spanStart = p;
                p = scanPlainAscii(p + 1);
                int spanLen = p - spanStart;
                ensureCharScratch(outLen, spanLen);
                out = this.charScratch;
                for (int i = 0; i < spanLen; i++) {
                    out[outLen + i] = (char) buf[spanStart + i];
                }
                outLen += spanLen;
                continue;
            }
            if (b == '"') {
                this.pos = p + 1;
                finishValue();
                return outLen == 0 ? "" : new String(out, 0, outLen);
            }
            if (b == '\\') {
                int escStart = p;
                p++;
                if (p >= limit) {
                    throw ProtoException.decodeError(
                        "unterminated escape sequence at byte " + (p - baseOffset));
                }
                byte esc = buf[p++];
                ensureCharScratch(outLen, 2);
                out = this.charScratch;
                switch (esc) {
                    case '"' -> out[outLen++] = '"';
                    case '\\' -> out[outLen++] = '\\';
                    case '/' -> out[outLen++] = '/';
                    case 'b' -> out[outLen++] = '\b';
                    case 'f' -> out[outLen++] = '\f';
                    case 'n' -> out[outLen++] = '\n';
                    case 'r' -> out[outLen++] = '\r';
                    case 't' -> out[outLen++] = '\t';
                    case 'u' -> {
                        int cp = JsonStrings.parseHex4(buf, p, limit, baseOffset);
                        p += 4;
                        if (cp >= 0xDC00 && cp <= 0xDFFF) {
                            throw ProtoException.decodeError(
                                "unpaired low surrogate escape at byte "
                                    + (escStart - baseOffset));
                        }
                        if (cp >= 0xD800 && cp <= 0xDBFF) {
                            if (limit - p < 6 || buf[p] != '\\' || buf[p + 1] != 'u') {
                                throw ProtoException.decodeError(
                                    "unpaired high surrogate escape at byte "
                                        + (escStart - baseOffset));
                            }
                            int lo = JsonStrings.parseHex4(buf, p + 2, limit, baseOffset);
                            if (lo < 0xDC00 || lo > 0xDFFF) {
                                throw ProtoException.decodeError(
                                    "unpaired high surrogate escape at byte "
                                        + (escStart - baseOffset));
                            }
                            p += 6;
                            out[outLen++] = (char) cp;
                            out[outLen++] = (char) lo;
                        } else {
                            out[outLen++] = (char) cp;
                        }
                    }
                    default -> throw ProtoException.decodeError(
                        "invalid escape sequence at byte " + (escStart - baseOffset));
                }
            } else if (b < 0) {
                ensureCharScratch(outLen, 2);
                out = this.charScratch;
                int maxOut = out.length - 2;
                do {
                    int packed = JsonStrings.decodeUtf8Char(buf, p, limit, baseOffset);
                    p += packed >>> 24;
                    int cp = packed & 0x00FF_FFFF;
                    if (cp <= 0xFFFF) {
                        out[outLen++] = (char) cp;
                    } else {
                        out[outLen++] = Character.highSurrogate(cp);
                        out[outLen++] = Character.lowSurrogate(cp);
                    }
                } while (p < limit && buf[p] < 0 && outLen <= maxOut);
            } else {
                throw ProtoException.decodeError(
                    "unescaped control character in JSON string at byte " + (p - baseOffset));
            }
        }
        throw ProtoException.decodeError("unterminated JSON string at byte " + (p - baseOffset));
    }

    void ensureCharScratchFresh(int minCap) {
        char[] cs = this.charScratch;
        if (cs != null && cs.length >= minCap) {
            return;
        }
        if (minCap > MAX_ARRAY_SIZE) {
            throw ProtoException.limitExceeded("string scratch buffer exceeds max array size");
        }
        long newCap = Math.max(INITIAL_SCRATCH_CAPACITY, (long) minCap);
        if (cs != null) {
            newCap = Math.max(newCap, (long) cs.length << 1);
            if (newCap > MAX_ARRAY_SIZE) {
                newCap = MAX_ARRAY_SIZE;
            }
        }
        this.charScratch = new char[(int) newCap];
    }

    void ensureCharScratch(int currentLen, int extra) {
        char[] cs = this.charScratch;
        if (cs != null && extra <= cs.length - currentLen) {
            return;
        }
        growCharScratch(currentLen, extra);
    }

    private void growCharScratch(int currentLen, int extra) {
        char[] cs = this.charScratch;
        long minCap = (long) currentLen + extra;
        if (cs == null) {
            long cap = Math.max(INITIAL_SCRATCH_CAPACITY, minCap);
            if (cap > MAX_ARRAY_SIZE) {
                throw ProtoException.limitExceeded("string scratch buffer exceeds max array size");
            }
            this.charScratch = new char[(int) cap];
            return;
        }
        if (minCap > MAX_ARRAY_SIZE) {
            throw ProtoException.limitExceeded("string scratch buffer exceeds max array size");
        }
        long newCap = Math.max(minCap, (long) cs.length << 1);
        if (newCap > MAX_ARRAY_SIZE) {
            newCap = MAX_ARRAY_SIZE;
        }
        this.charScratch = Arrays.copyOf(cs, (int) newCap);
    }

    void readFieldNameStr() {
        String s = this.str;
        int lim = this.limit;
        int start = ++pos;
        int p = start;
        int h = JsonStrings.FNV1A_OFFSET_BASIS;
        while (p < lim) {
            char c = s.charAt(p);
            if (c >= 0x20 && c < 0x80 && c != '"' && c != '\\') {
                h ^= c;
                h *= JsonStrings.FNV1A_PRIME;
                p++;
            } else if (c == '"') {
                this.keyBuf = null;
                this.keyStart = start;
                this.keyEnd = p;
                this.keyHash = h;
                this.pos = p + 1;
                return;
            } else {
                JsonStringReaderOps.readFieldNameStrSlow(this, start, p);
                return;
            }
        }
        throw ProtoException.decodeError(
            "unterminated JSON field name at byte " + JsonStringReaderOps.errByte(this, p));
    }

    private void readFieldNameToken() {
        int start = ++pos; // skip opening '"'
        int p = start;
        int h = JsonStrings.FNV1A_OFFSET_BASIS;
        while (p < limit) {
            byte b = buf[p];
            if (b >= 0x20 && b != '"' && b != '\\') {
                h ^= b;
                h *= JsonStrings.FNV1A_PRIME;
                p++;
            } else if (b == '"') {
                this.keyBuf = buf;
                this.keyAscii = true;
                this.keyStart = start;
                this.keyEnd = p;
                this.keyHash = h;
                this.pos = p + 1;
                return;
            } else {
                readFieldNameSlow(start, p, h);
                return;
            }
        }
        throw ProtoException.decodeError("unterminated JSON field name at byte " + (p - baseOffset));
    }

    private void readFieldNameSlow(int start, int p, int h) {
        while (p < limit) {
            byte b = buf[p];
            if (b >= 0x20 && b != '"' && b != '\\') {
                h ^= b;
                h *= JsonStrings.FNV1A_PRIME;
                p++;
            } else if (b == '"') {
                this.keyBuf = buf;
                this.keyAscii = false;
                this.keyStart = start;
                this.keyEnd = p;
                this.keyHash = h;
                this.pos = p + 1;
                return;
            } else if (b == '\\') {
                int len = unescapeToScratch(start, p);
                this.keyBuf = scratch;
                this.keyAscii = false;
                this.keyStart = 0;
                this.keyEnd = len;
                this.keyHash = JsonStrings.fnv1a32(scratch, 0, len);
                return;
            } else if (b < 0) {
                int next = JsonStrings.validateUtf8Char(buf, p, limit, baseOffset);
                for (int i = p; i < next; i++) {
                    h ^= (buf[i] & 0xFF);
                    h *= JsonStrings.FNV1A_PRIME;
                }
                p = next;
            } else {
                throw ProtoException.decodeError(
                    "unescaped control character in JSON string at byte " + (p - baseOffset));
            }
        }
        throw ProtoException.decodeError("unterminated JSON field name at byte " + (p - baseOffset));
    }

    private void readQuotedSlice() {
        this.hasActiveSlice = false;
        int start = ++pos; // skip opening '"'
        int p = scanPlainAscii(start);
        if (p < limit && buf[p] == '"') {
            this.sliceBuf = buf;
            this.sliceStart = start;
            this.sliceEnd = p;
            this.pos = p + 1;
            return;
        }
        if (p >= limit) {
            throw ProtoException.decodeError("unterminated JSON string at byte " + (p - baseOffset));
        }
        readQuotedSliceSlow(start, p);
    }

    private void readQuotedSliceSlow(int start, int p) {
        while (p < limit) {
            p = scanPlainAscii(p);
            if (p >= limit) {
                throw ProtoException.decodeError(
                    "unterminated JSON string at byte " + (p - baseOffset));
            }
            byte b = buf[p];
            if (b == '"') {
                this.sliceBuf = buf;
                this.sliceStart = start;
                this.sliceEnd = p;
                this.pos = p + 1;
                return;
            }
            if (b == '\\') {
                int len = unescapeToScratch(start, p);
                this.sliceBuf = scratch;
                this.sliceStart = 0;
                this.sliceEnd = len;
                return;
            }
            if (b < 0) {
                p = JsonStrings.validateUtf8Char(buf, p, limit, baseOffset);
            } else {
                throw ProtoException.decodeError(
                    "unescaped control character in JSON string at byte " + (p - baseOffset));
            }
        }
        throw ProtoException.decodeError("unterminated JSON string at byte " + (p - baseOffset));
    }

    /**
     * Unescapes a JSON string whose validated prefix is {@code buf[start..firstEscape)} into
     * {@link #scratch} as valid UTF-8, advancing {@link #pos} past the closing quote.
     */
    private int unescapeToScratch(int start, int firstEscape) {
        this.hasActiveSlice = false;
        int prefixLen = firstEscape - start;
        ensureScratch(0, prefixLen);
        if (prefixLen > 0) {
            System.arraycopy(buf, start, scratch, 0, prefixLen);
        }
        int outLen = prefixLen;
        int p = firstEscape;

        while (p < limit) {
            int spanStart = p;
            p = scanPlainAscii(p);
            if (p > spanStart) {
                int spanLen = p - spanStart;
                ensureScratch(outLen, spanLen);
                System.arraycopy(buf, spanStart, scratch, outLen, spanLen);
                outLen += spanLen;
            }
            if (p >= limit) {
                throw ProtoException.decodeError(
                    "unterminated JSON string at byte " + (p - baseOffset));
            }

            byte b = buf[p];
            if (b == '"') {
                this.pos = p + 1;
                return outLen;
            }
            if (b == '\\') {
                int escStart = p;
                p++;
                if (p >= limit) {
                    throw ProtoException.decodeError(
                        "unterminated escape sequence at byte " + (p - baseOffset));
                }
                byte esc = buf[p++];
                ensureScratch(outLen, 4);
                switch (esc) {
                    case '"' -> scratch[outLen++] = '"';
                    case '\\' -> scratch[outLen++] = '\\';
                    case '/' -> scratch[outLen++] = '/';
                    case 'b' -> scratch[outLen++] = '\b';
                    case 'f' -> scratch[outLen++] = '\f';
                    case 'n' -> scratch[outLen++] = '\n';
                    case 'r' -> scratch[outLen++] = '\r';
                    case 't' -> scratch[outLen++] = '\t';
                    case 'u' -> {
                        int cp = JsonStrings.parseHex4(buf, p, limit, baseOffset);
                        p += 4;
                        if (cp >= 0xDC00 && cp <= 0xDFFF) {
                            throw ProtoException.decodeError(
                                "unpaired low surrogate escape at byte "
                                    + (escStart - baseOffset));
                        }
                        if (cp >= 0xD800 && cp <= 0xDBFF) {
                            if (limit - p < 6 || buf[p] != '\\' || buf[p + 1] != 'u') {
                                throw ProtoException.decodeError(
                                    "unpaired high surrogate escape at byte "
                                        + (escStart - baseOffset));
                            }
                            int lo = JsonStrings.parseHex4(buf, p + 2, limit, baseOffset);
                            if (lo < 0xDC00 || lo > 0xDFFF) {
                                throw ProtoException.decodeError(
                                    "unpaired high surrogate escape at byte "
                                        + (escStart - baseOffset));
                            }
                            p += 6;
                            cp = Character.toCodePoint((char) cp, (char) lo);
                        }
                        outLen = JsonStrings.writeUtf8CodePoint(cp, scratch, outLen);
                    }
                    default -> throw ProtoException.decodeError(
                        "invalid escape sequence at byte " + (escStart - baseOffset));
                }
            } else if (b < 0) {
                int next = JsonStrings.validateUtf8Char(buf, p, limit, baseOffset);
                int seqLen = next - p;
                ensureScratch(outLen, seqLen);
                System.arraycopy(buf, p, scratch, outLen, seqLen);
                outLen += seqLen;
                p = next;
            } else {
                throw ProtoException.decodeError(
                    "unescaped control character in JSON string at byte " + (p - baseOffset));
            }
        }
        throw ProtoException.decodeError("unterminated JSON string at byte " + (p - baseOffset));
    }

    void ensureScratch(int currentLen, int extra) {
        if (scratch == null) {
            long minCap = Math.max(INITIAL_SCRATCH_CAPACITY, (long) currentLen + extra);
            if (minCap > MAX_ARRAY_SIZE) {
                throw ProtoException.limitExceeded("string scratch buffer exceeds max array size");
            }
            scratch = new byte[(int) minCap];
            return;
        }
        if (extra <= scratch.length - currentLen) {
            return;
        }
        long minCap = (long) currentLen + extra;
        if (minCap > MAX_ARRAY_SIZE) {
            throw ProtoException.limitExceeded("string scratch buffer exceeds max array size");
        }
        long newCap = Math.max(minCap, (long) scratch.length << 1);
        if (newCap > MAX_ARRAY_SIZE) {
            newCap = MAX_ARRAY_SIZE;
        }
        scratch = Arrays.copyOf(scratch, (int) newCap);
    }

    private void skipScalar(byte b) {
        switch (b) {
            case '"' -> skipString();
            case 't' -> skipTrue();
            case 'f' -> skipFalse();
            case 'n' -> skipNull();
            case '-', '0', '1', '2', '3', '4', '5', '6', '7', '8', '9' ->
                pos = JsonNumbers.scanJsonNumber(buf, pos, limit, baseOffset);
            default -> throw ProtoException.decodeError(
                "unexpected byte 0x" + Integer.toHexString(b & 0xFF)
                    + " in JSON value at byte " + byteOffset());
        }
    }

    private void skipString() {
        int p = pos + 1; // skip opening '"'
        while (p < limit) {
            p = scanPlainAscii(p);
            if (p >= limit) {
                throw ProtoException.decodeError(
                    "unterminated JSON string at byte " + (p - baseOffset));
            }
            byte b = buf[p];
            if (b == '"') {
                pos = p + 1;
                return;
            }
            if (b == '\\') {
                int escStart = p;
                p++;
                if (p >= limit) {
                    throw ProtoException.decodeError(
                        "unterminated escape sequence at byte " + (p - baseOffset));
                }
                byte esc = buf[p++];
                switch (esc) {
                    case '"', '\\', '/', 'b', 'f', 'n', 'r', 't' -> {
                        // valid two-byte escape
                    }
                    case 'u' -> {
                        int cp = JsonStrings.parseHex4(buf, p, limit, baseOffset);
                        p += 4;
                        if (cp >= 0xDC00 && cp <= 0xDFFF) {
                            throw ProtoException.decodeError(
                                "unpaired low surrogate escape at byte "
                                    + (escStart - baseOffset));
                        }
                        if (cp >= 0xD800 && cp <= 0xDBFF) {
                            if (limit - p < 6 || buf[p] != '\\' || buf[p + 1] != 'u') {
                                throw ProtoException.decodeError(
                                    "unpaired high surrogate escape at byte "
                                        + (escStart - baseOffset));
                            }
                            int lo = JsonStrings.parseHex4(buf, p + 2, limit, baseOffset);
                            if (lo < 0xDC00 || lo > 0xDFFF) {
                                throw ProtoException.decodeError(
                                    "unpaired high surrogate escape at byte "
                                        + (escStart - baseOffset));
                            }
                            p += 6;
                        }
                    }
                    default -> throw ProtoException.decodeError(
                        "invalid escape sequence at byte " + (escStart - baseOffset));
                }
            } else if (b < 0) {
                p = JsonStrings.validateUtf8Char(buf, p, limit, baseOffset);
            } else {
                throw ProtoException.decodeError(
                    "unescaped control character in JSON string at byte " + (p - baseOffset));
            }
        }
        throw ProtoException.decodeError("unterminated JSON string at byte " + (p - baseOffset));
    }

    private void skipTrue() {
        if (limit - pos < 4
            || buf[pos + 1] != 'r'
            || buf[pos + 2] != 'u'
            || buf[pos + 3] != 'e'
            || (limit - pos > 4 && !JsonNumbers.isTokenDelimiter(buf[pos + 4]))) {
            throw ProtoException.decodeError("invalid JSON literal at byte " + byteOffset());
        }
        pos += 4;
    }

    private void skipFalse() {
        if (limit - pos < 5
            || buf[pos + 1] != 'a'
            || buf[pos + 2] != 'l'
            || buf[pos + 3] != 's'
            || buf[pos + 4] != 'e'
            || (limit - pos > 5 && !JsonNumbers.isTokenDelimiter(buf[pos + 5]))) {
            throw ProtoException.decodeError("invalid JSON literal at byte " + byteOffset());
        }
        pos += 5;
    }

    private void skipNull() {
        if (limit - pos < 4
            || buf[pos + 1] != 'u'
            || buf[pos + 2] != 'l'
            || buf[pos + 3] != 'l'
            || (limit - pos > 4 && !JsonNumbers.isTokenDelimiter(buf[pos + 4]))) {
            throw ProtoException.decodeError("invalid JSON literal at byte " + byteOffset());
        }
        pos += 4;
    }
}

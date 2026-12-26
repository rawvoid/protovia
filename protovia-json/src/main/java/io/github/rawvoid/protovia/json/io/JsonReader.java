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

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;

/**
 * Low-level, strict RFC 8259 / Proto3 JSON reader over UTF-8 bytes. Not thread-safe.
 *
 * <p>Validates UTF-8 strictly across strings, object field names, and skipped values, enforces
 * configured {@link ProtoLimits} ({@code maxMessageSize} and {@code maxDepth}), and performs
 * container skipping iteratively without recursion.
 *
 * @author Rawvoid
 */
public final class JsonReader {

    private static final int INITIAL_STACK_CAPACITY = 16;
    private static final int INITIAL_SCRATCH_CAPACITY = 64;
    private static final int MAX_ARRAY_SIZE = Integer.MAX_VALUE - 8;

    private static final byte ROOT_BEFORE = 0;
    private static final byte ROOT_AFTER = 1;

    private static final byte STATE_OBJECT_START = 1;
    private static final byte STATE_OBJECT_VALUE = 2;
    private static final byte STATE_OBJECT_AFTER_VALUE = 3;
    private static final byte STATE_OBJECT_END = 4;
    private static final byte STATE_ARRAY_START = 5;
    private static final byte STATE_ARRAY_VALUE = 6;
    private static final byte STATE_ARRAY_AFTER_VALUE = 7;
    private static final byte STATE_ARRAY_END = 8;

    private static final byte SKIP_OBJ_START = 1;
    private static final byte SKIP_OBJ_NEXT = 2;
    private static final byte SKIP_ARR_START = 3;
    private static final byte SKIP_ARR_NEXT = 4;

    private static final byte[] TRUE_BYTES = "true".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] FALSE_BYTES = "false".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] AT_TYPE_BYTES = "@type".getBytes(StandardCharsets.US_ASCII);
    private static final int AT_TYPE_HASH = JsonStrings.fnv1a32(AT_TYPE_BYTES, 0, AT_TYPE_BYTES.length);

    private final byte[] buf;
    private final int baseOffset;
    private final int limit;
    private final JsonOptions options;
    private final int maxDepth;

    private int pos;
    private byte rootState;
    private byte[] stack;
    private int depth;

    private boolean hasActiveField;
    private byte[] keyBuf;
    private int keyStart;
    private int keyEnd;
    private int keyHash;

    // Reusable buffers allocated lazily only when escaped strings or skipped containers occur.
    private byte[] scratch;
    private byte[] skipStack;

    // Scratch slice output populated by readQuotedSlice().
    private byte[] sliceBuf;
    private int sliceStart;
    private int sliceEnd;

    // Dynamic stack for Any "@type" ignore scopes (supports arbitrary Any-inside-Any nesting).
    private int[] ignoreAtTypeDepths;
    private boolean[] ignoreAtTypeSeen;
    private int ignoreAtTypeSize;

    private JsonReader(byte[] utf8, int offset, int length, JsonOptions options) {
        this.buf = utf8;
        this.baseOffset = offset;
        this.pos = offset;
        this.limit = offset + length;
        this.options = options;
        this.maxDepth = options.limits().maxDepth();
        this.stack = new byte[Math.min(INITIAL_STACK_CAPACITY, maxDepth)];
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
     * Creates a reader for {@code json} with explicit {@code options}, strictly encoding to UTF-8
     * while enforcing {@code options.limits().maxMessageSize()} and rejecting unpaired UTF-16
     * surrogates.
     *
     * @param json    non-null JSON text
     * @param options non-null JSON options
     * @return new reader
     */
    public static JsonReader of(String json, JsonOptions options) {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(options, "options");
        byte[] utf8 = JsonStrings.encodeUtf8Strict(json, options.limits().maxMessageSize());
        return new JsonReader(utf8, 0, utf8.length, options);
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

    /**
     * Computes the canonical FNV-1a 32-bit hash over UTF-8 field-name bytes.
     *
     * @param utf8 non-null UTF-8 field-name bytes
     * @return FNV-1a 32-bit hash
     */
    public static int hashFieldName(byte[] utf8) {
        Objects.requireNonNull(utf8, "utf8");
        return JsonStrings.fnv1a32(utf8, 0, utf8.length);
    }

    /**
     * Computes the canonical FNV-1a 32-bit hash over the UTF-8 byte sequence of {@code name}
     * without allocating a {@code byte[]}. Produces the exact same result as
     * {@code hashFieldName(name.getBytes(StandardCharsets.UTF_8))}.
     *
     * @param name non-null field name
     * @return FNV-1a 32-bit hash
     */
    public static int hashFieldName(String name) {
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
        int p = pos;
        while (p < limit && isWhitespace(buf[p])) {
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
            default -> throw ProtoException.wireFormat(
                "unexpected byte 0x" + Integer.toHexString(buf[p] & 0xFF)
                    + " at byte " + (p - baseOffset));
        };
    }

    /**
     * Consumes the opening <code>'{'</code> of a JSON object and pushes an object container frame.
     */
    public void beginObject() {
        ensureValuePosition();
        skipWhitespace();
        if (pos >= limit || buf[pos] != '{') {
            throw ProtoException.wireFormat("expected '{' at byte " + byteOffset());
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
     * {@link #fieldNameHash()} / {@link #fieldNameEquals(byte[])} / {@link #fieldName()}, or
     * {@code false} when the closing <code>'}'</code> is reached.
     *
     * @return {@code true} if another field is present, {@code false} at <code>'}'</code>
     */
    public boolean nextField() {
        if (depth == 0) {
            throw new IllegalStateException("not inside a JSON object");
        }
        byte state = stack[depth - 1];
        if (state == STATE_OBJECT_END) {
            hasActiveField = false;
            return false;
        }
        if (state != STATE_OBJECT_START && state != STATE_OBJECT_AFTER_VALUE) {
            throw new IllegalStateException("cannot read next field in current state");
        }
        hasActiveField = false;
        boolean ignoreAtType = ignoreAtTypeSize > 0
            && ignoreAtTypeDepths[ignoreAtTypeSize - 1] == depth;

        while (true) {
            skipWhitespace();
            if (pos >= limit) {
                throw ProtoException.wireFormat("unterminated JSON object at byte " + byteOffset());
            }
            byte b = buf[pos];
            if (b == '}') {
                stack[depth - 1] = STATE_OBJECT_END;
                return false;
            }
            if (state == STATE_OBJECT_AFTER_VALUE) {
                if (b != ',') {
                    throw ProtoException.wireFormat("expected ',' or '}' at byte " + byteOffset());
                }
                pos++;
                skipWhitespace();
                if (pos >= limit) {
                    throw ProtoException.wireFormat(
                        "unterminated JSON object at byte " + byteOffset());
                }
                b = buf[pos];
            }
            if (b != '"') {
                throw ProtoException.wireFormat(
                    "expected field name string at byte " + byteOffset());
            }
            readFieldNameToken();
            skipWhitespace();
            if (pos >= limit || buf[pos] != ':') {
                throw ProtoException.wireFormat(
                    "expected ':' after field name at byte " + byteOffset());
            }
            pos++;
            stack[depth - 1] = STATE_OBJECT_VALUE;
            hasActiveField = true;

            if (ignoreAtType && isCurrentKeyAtType()) {
                int idx = ignoreAtTypeSize - 1;
                if (ignoreAtTypeSeen[idx]) {
                    throw ProtoException.wireFormat(
                        "duplicate @type field in Any at byte " + byteOffset());
                }
                ignoreAtTypeSeen[idx] = true;
                // Consume and validate @type string value without allocating a String.
                hasActiveField = false;
                skipWhitespace();
                if (pos >= limit || buf[pos] != '"') {
                    throw ProtoException.wireFormat(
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

    /**
     * Consumes the closing <code>'}'</code> of the current JSON object and pops its container frame.
     */
    public void endObject() {
        if (depth == 0) {
            throw new IllegalStateException("not inside a JSON object");
        }
        byte state = stack[depth - 1];
        if (state != STATE_OBJECT_START
            && state != STATE_OBJECT_AFTER_VALUE
            && state != STATE_OBJECT_END) {
            throw new IllegalStateException("cannot call endObject in current state");
        }
        skipWhitespace();
        if (pos >= limit || buf[pos] != '}') {
            throw ProtoException.wireFormat("expected '}' at byte " + byteOffset());
        }
        pos++;
        hasActiveField = false;
        depth--;
    }

    /**
     * Consumes the opening {@code '['} of a JSON array and pushes an array container frame.
     */
    public void beginArray() {
        ensureValuePosition();
        skipWhitespace();
        if (pos >= limit || buf[pos] != '[') {
            throw ProtoException.wireFormat("expected '[' at byte " + byteOffset());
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
        if (depth == 0) {
            throw new IllegalStateException("not inside a JSON array");
        }
        byte state = stack[depth - 1];
        if (state == STATE_ARRAY_END) {
            return false;
        }
        if (state != STATE_ARRAY_START && state != STATE_ARRAY_AFTER_VALUE) {
            throw new IllegalStateException("cannot read next array element in current state");
        }
        skipWhitespace();
        if (pos >= limit) {
            throw ProtoException.wireFormat("unterminated JSON array at byte " + byteOffset());
        }
        byte b = buf[pos];
        if (b == ']') {
            stack[depth - 1] = STATE_ARRAY_END;
            return false;
        }
        if (state == STATE_ARRAY_AFTER_VALUE) {
            if (b != ',') {
                throw ProtoException.wireFormat("expected ',' or ']' at byte " + byteOffset());
            }
            pos++;
            skipWhitespace();
            if (pos >= limit) {
                throw ProtoException.wireFormat("unterminated JSON array at byte " + byteOffset());
            }
            if (buf[pos] == ']') {
                throw ProtoException.wireFormat(
                    "trailing comma in JSON array at byte " + byteOffset());
            }
        }
        stack[depth - 1] = STATE_ARRAY_VALUE;
        return true;
    }

    /**
     * Consumes the closing {@code ']'} of the current JSON array and pops its container frame.
     */
    public void endArray() {
        if (depth == 0) {
            throw new IllegalStateException("not inside a JSON array");
        }
        byte state = stack[depth - 1];
        if (state != STATE_ARRAY_START
            && state != STATE_ARRAY_AFTER_VALUE
            && state != STATE_ARRAY_END) {
            throw new IllegalStateException("cannot call endArray in current state");
        }
        skipWhitespace();
        if (pos >= limit || buf[pos] != ']') {
            throw ProtoException.wireFormat("expected ']' at byte " + byteOffset());
        }
        pos++;
        depth--;
    }

    /**
     * If the next token in the current value position is JSON {@code null}, consumes it,
     * transitions container state, and returns {@code true}; otherwise returns {@code false}
     * without advancing the reader position.
     *
     * @return {@code true} if {@code null} was consumed
     */
    public boolean tryConsumeNull() {
        ensureValuePosition();
        int p = pos;
        while (p < limit && isWhitespace(buf[p])) {
            p++;
        }
        if (p >= limit || buf[p] != 'n') {
            return false;
        }
        if (limit - p < 4
            || buf[p + 1] != 'u'
            || buf[p + 2] != 'l'
            || buf[p + 3] != 'l'
            || (limit - p > 4 && !JsonNumbers.isTokenDelimiter(buf[p + 4]))) {
            throw ProtoException.wireFormat("invalid JSON literal at byte " + (p - baseOffset));
        }
        pos = p + 4;
        hasActiveField = false;
        finishValue();
        return true;
    }

    /**
     * Skips one complete JSON value (scalar, object, or array) with strict RFC 8259 grammar and
     * UTF-8 validation. Nested containers are traversed iteratively and bounded by
     * {@code options().limits().maxDepth()}.
     */
    public void skipValue() {
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespace();
        if (pos >= limit) {
            throw ProtoException.wireFormat("unexpected end of JSON input at byte " + byteOffset());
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
        int skipDepth = 0;
        pushSkip(skipDepth++, first == '{' ? SKIP_OBJ_START : SKIP_ARR_START);
        pos++;

        while (skipDepth > 0) {
            skipWhitespace();
            if (pos >= limit) {
                throw ProtoException.wireFormat(
                    "unterminated JSON container at byte " + byteOffset());
            }
            byte state = skipStack[skipDepth - 1];
            byte b = buf[pos];
            if (state == SKIP_OBJ_START || state == SKIP_OBJ_NEXT) {
                if (b == '}') {
                    pos++;
                    skipDepth--;
                    continue;
                }
                if (state == SKIP_OBJ_NEXT) {
                    if (b != ',') {
                        throw ProtoException.wireFormat(
                            "expected ',' or '}' at byte " + byteOffset());
                    }
                    pos++;
                    skipWhitespace();
                    if (pos >= limit) {
                        throw ProtoException.wireFormat(
                            "unterminated JSON object at byte " + byteOffset());
                    }
                    b = buf[pos];
                }
                if (b != '"') {
                    throw ProtoException.wireFormat(
                        "expected field name string at byte " + byteOffset());
                }
                skipString();
                skipWhitespace();
                if (pos >= limit || buf[pos] != ':') {
                    throw ProtoException.wireFormat(
                        "expected ':' after field name at byte " + byteOffset());
                }
                pos++;
                skipStack[skipDepth - 1] = SKIP_OBJ_NEXT;

                skipWhitespace();
                if (pos >= limit) {
                    throw ProtoException.wireFormat(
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
                        throw ProtoException.wireFormat(
                            "expected ',' or ']' at byte " + byteOffset());
                    }
                    pos++;
                    skipWhitespace();
                    if (pos >= limit) {
                        throw ProtoException.wireFormat(
                            "unterminated JSON array at byte " + byteOffset());
                    }
                    b = buf[pos];
                }
                skipStack[skipDepth - 1] = SKIP_ARR_NEXT;
            }

            if (b == '{' || b == '[') {
                if (skipDepth >= maxDepth - depth) {
                    throw ProtoException.limitExceeded(
                        "JSON nesting depth exceeds max depth " + maxDepth
                            + " at byte " + byteOffset());
                }
                pushSkip(skipDepth++, b == '{' ? SKIP_OBJ_START : SKIP_ARR_START);
                pos++;
            } else {
                skipScalar(b);
            }
        }
        finishValue();
    }

    /**
     * Skips trailing RFC 8259 whitespace and verifies that all containers are closed and no
     * trailing bytes remain.
     */
    public void ensureEnd() {
        if (depth != 0) {
            throw ProtoException.wireFormat(
                "unclosed JSON container(s), depth=" + depth + " at byte " + byteOffset());
        }
        skipWhitespace();
        if (pos != limit) {
            throw ProtoException.wireFormat(
                "trailing content after JSON value at byte " + byteOffset());
        }
    }

    // ---- Field name inspection ----

    /**
     * @return FNV-1a 32-bit hash of the current active field name's unescaped UTF-8 bytes
     */
    public int fieldNameHash() {
        ensureActiveField();
        return keyHash;
    }

    /**
     * Checks whether the current active field name equals {@code expectedUtf8} byte-for-byte.
     *
     * @param expectedUtf8 non-null expected UTF-8 field name bytes
     * @return {@code true} if equal
     */
    public boolean fieldNameEquals(byte[] expectedUtf8) {
        ensureActiveField();
        Objects.requireNonNull(expectedUtf8, "expectedUtf8");
        return Arrays.equals(keyBuf, keyStart, keyEnd, expectedUtf8, 0, expectedUtf8.length);
    }

    /**
     * Materializes the current active field name as a {@link String}.
     *
     * @return field name string
     */
    public String fieldName() {
        ensureActiveField();
        return keyStart == keyEnd
            ? ""
            : new String(keyBuf, keyStart, keyEnd - keyStart, StandardCharsets.UTF_8);
    }

    /**
     * Parses the current active field name as a signed 32-bit integer map key.
     *
     * @return parsed key
     */
    public int fieldNameAsInt32() {
        ensureActiveField();
        return JsonNumbers.parseMapKeyInt32(keyBuf, keyStart, keyEnd, byteOffset());
    }

    /**
     * Parses the current active field name as an unsigned 32-bit integer map key.
     *
     * @return parsed unsigned key
     */
    public int fieldNameAsUInt32() {
        ensureActiveField();
        return JsonNumbers.parseMapKeyUInt32(keyBuf, keyStart, keyEnd, byteOffset());
    }

    /**
     * Parses the current active field name as a signed 64-bit integer map key.
     *
     * @return parsed key
     */
    public long fieldNameAsInt64() {
        ensureActiveField();
        return JsonNumbers.parseMapKeyInt64(keyBuf, keyStart, keyEnd, byteOffset());
    }

    /**
     * Parses the current active field name as an unsigned 64-bit integer map key.
     *
     * @return parsed unsigned key
     */
    public long fieldNameAsUInt64() {
        ensureActiveField();
        return JsonNumbers.parseMapKeyUInt64(keyBuf, keyStart, keyEnd, byteOffset());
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
        if (len == 4 && Arrays.equals(keyBuf, keyStart, keyEnd, TRUE_BYTES, 0, 4)) {
            return true;
        }
        if (len == 5 && Arrays.equals(keyBuf, keyStart, keyEnd, FALSE_BYTES, 0, 5)) {
            return false;
        }
        throw ProtoException.wireFormat("invalid boolean map key at byte " + byteOffset());
    }

    // ---- Scalar readers ----

    /**
     * Reads a signed 32-bit integer from an unquoted JSON number or quoted string.
     *
     * @return parsed int32 value
     */
    public int readInt32() {
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespace();
        int errorPos = byteOffset();
        if (pos >= limit) {
            throw ProtoException.wireFormat("expected int32 at byte " + errorPos);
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
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespace();
        int errorPos = byteOffset();
        if (pos >= limit) {
            throw ProtoException.wireFormat("expected uint32 at byte " + errorPos);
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
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespace();
        int errorPos = byteOffset();
        if (pos >= limit) {
            throw ProtoException.wireFormat("expected int64 at byte " + errorPos);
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
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespace();
        int errorPos = byteOffset();
        if (pos >= limit) {
            throw ProtoException.wireFormat("expected uint64 at byte " + errorPos);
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
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespace();
        int errorPos = byteOffset();
        if (pos >= limit) {
            throw ProtoException.wireFormat("expected float at byte " + errorPos);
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
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespace();
        int errorPos = byteOffset();
        if (pos >= limit) {
            throw ProtoException.wireFormat("expected double at byte " + errorPos);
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
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespace();
        if (pos >= limit) {
            throw ProtoException.wireFormat("expected JSON boolean at byte " + byteOffset());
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
            throw ProtoException.wireFormat("expected JSON boolean at byte " + byteOffset());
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
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespace();
        if (pos >= limit || buf[pos] != '"') {
            throw ProtoException.wireFormat("expected JSON string at byte " + byteOffset());
        }
        int start = ++pos;
        int p = start;
        while (p < limit) {
            byte b = buf[p];
            if (b >= 0x20 && b != '"' && b != '\\') {
                p++;
            } else {
                break;
            }
        }
        if (p < limit && buf[p] == '"') {
            pos = p + 1;
            finishValue();
            return p == start ? "" : new String(buf, start, p - start, StandardCharsets.US_ASCII);
        }

        // Slow path: UTF-8 multi-byte characters or escape sequences.
        readQuotedSliceSlow(start, p);
        finishValue();
        return sliceStart == sliceEnd
            ? ""
            : new String(sliceBuf, sliceStart, sliceEnd - sliceStart, StandardCharsets.UTF_8);
    }

    /**
     * Reads a Base64-encoded JSON string (standard {@code +/} or URL-safe {@code -_} with optional
     * {@code '='} padding).
     *
     * @return decoded bytes (shared empty array for {@code ""})
     */
    public byte[] readBytes() {
        ensureValuePosition();
        hasActiveField = false;
        skipWhitespace();
        int errorPos = byteOffset();
        if (pos >= limit || buf[pos] != '"') {
            throw ProtoException.wireFormat("expected Base64 JSON string at byte " + errorPos);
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

    // ---- Any SPI ----

    /**
     * Opaque snapshot of reader position and container state returned by {@link #mark()} and
     * restored by {@link #rewindTo(Mark)}.
     *
     * @implNote SPI for {@code AnyJsonCodec} two-pass {@code "@type"} discovery.
     */
    public static final class Mark {
        private final JsonReader owner;
        private final int pos;
        private final int depth;
        private final byte rootState;
        private final byte topState;
        private final byte[] stackSnapshot;
        private final int[] ignoreAtTypeDepthsSnapshot;
        private final boolean[] ignoreAtTypeSeenSnapshot;

        private Mark(
            JsonReader owner,
            int pos,
            int depth,
            byte rootState,
            byte topState,
            byte[] stackSnapshot,
            int[] ignoreAtTypeDepthsSnapshot,
            boolean[] ignoreAtTypeSeenSnapshot) {
            this.owner = owner;
            this.pos = pos;
            this.depth = depth;
            this.rootState = rootState;
            this.topState = topState;
            this.stackSnapshot = stackSnapshot;
            this.ignoreAtTypeDepthsSnapshot = ignoreAtTypeDepthsSnapshot;
            this.ignoreAtTypeSeenSnapshot = ignoreAtTypeSeenSnapshot;
        }
    }

    /**
     * Captures the current reader position and container frame state so decoding can rewind via
     * {@link #rewindTo(Mark)}.
     *
     * @return opaque reader mark
     * @implNote SPI for {@code AnyJsonCodec} pre-scanning of {@code "@type"}.
     */
    public Mark mark() {
        byte topState = depth > 0 ? stack[depth - 1] : 0;
        byte[] stackSnapshot = depth > 1 ? Arrays.copyOf(stack, depth) : null;
        int[] ignoreDepthsSnapshot = null;
        boolean[] ignoreSeenSnapshot = null;
        if (ignoreAtTypeSize > 0) {
            ignoreDepthsSnapshot = Arrays.copyOf(ignoreAtTypeDepths, ignoreAtTypeSize);
            ignoreSeenSnapshot = Arrays.copyOf(ignoreAtTypeSeen, ignoreAtTypeSize);
        }
        return new Mark(
            this, pos, depth, rootState, topState,
            stackSnapshot, ignoreDepthsSnapshot, ignoreSeenSnapshot);
    }

    /**
     * Restores the reader position and container frame state captured by {@code mark}, clearing
     * any active field-name state.
     *
     * @param mark non-null mark previously obtained from this reader
     * @implNote SPI for {@code AnyJsonCodec} rewinding before delegate decoding.
     */
    public void rewindTo(Mark mark) {
        Objects.requireNonNull(mark, "mark");
        if (mark.owner != this) {
            throw new IllegalArgumentException("mark belongs to a different JsonReader");
        }
        if (mark.depth < 0 || mark.depth > stack.length) {
            throw new IllegalStateException("invalid mark depth: " + mark.depth);
        }
        this.pos = mark.pos;
        this.depth = mark.depth;
        this.rootState = mark.rootState;
        if (mark.stackSnapshot != null) {
            System.arraycopy(mark.stackSnapshot, 0, this.stack, 0, mark.depth);
        } else if (mark.depth == 1) {
            this.stack[0] = mark.topState;
        }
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
    }

    /**
     * Arms ignoring (and validating) one {@code "@type"} string field for the JSON object entered
     * at {@code depth() + 1}, without affecting nested objects at deeper levels.
     *
     * @return opaque stack token to pass to {@link #popIgnoreAtType(int)}
     * @implNote SPI for {@code AnyJsonCodec} inline decoding of regular messages.
     */
    public int pushIgnoreAtTypeForNextObject() {
        int token = ignoreAtTypeSize;
        if (ignoreAtTypeDepths == null) {
            ignoreAtTypeDepths = new int[4];
            ignoreAtTypeSeen = new boolean[4];
        } else if (token == ignoreAtTypeDepths.length) {
            if (token >= MAX_ARRAY_SIZE) {
                throw ProtoException.limitExceeded(
                    "Any @type ignore stack exceeds max capacity " + MAX_ARRAY_SIZE
                        + " at byte " + byteOffset());
            }
            int newLen = ignoreAtTypeDepths.length << 1;
            if (newLen < 0 || newLen > MAX_ARRAY_SIZE) {
                newLen = MAX_ARRAY_SIZE;
            }
            ignoreAtTypeDepths = Arrays.copyOf(ignoreAtTypeDepths, newLen);
            ignoreAtTypeSeen = Arrays.copyOf(ignoreAtTypeSeen, newLen);
        }
        ignoreAtTypeDepths[token] = depth + 1;
        ignoreAtTypeSeen[token] = false;
        ignoreAtTypeSize = token + 1;
        return token;
    }

    /**
     * Restores the {@code "@type"}-ignore stack to the state before the matching
     * {@link #pushIgnoreAtTypeForNextObject()} call.
     *
     * @param token token returned by {@link #pushIgnoreAtTypeForNextObject()}
     * @implNote SPI for {@code AnyJsonCodec} inline decoding of regular messages.
     */
    public void popIgnoreAtType(int token) {
        if (token != ignoreAtTypeSize - 1) {
            throw new IllegalStateException("mismatched popIgnoreAtType token: " + token);
        }
        ignoreAtTypeSize = token;
    }

    // ---- Internal state & scanning helpers ----

    private int byteOffset() {
        return pos - baseOffset;
    }

    private void ensureActiveField() {
        if (!hasActiveField) {
            throw new IllegalStateException("no active object field");
        }
    }

    private void ensureValuePosition() {
        if (depth == 0) {
            if (rootState != ROOT_BEFORE) {
                throw new IllegalStateException("root JSON value already consumed");
            }
            return;
        }
        byte state = stack[depth - 1];
        if (state != STATE_OBJECT_VALUE && state != STATE_ARRAY_VALUE) {
            throw new IllegalStateException("not positioned at a JSON value");
        }
    }

    private void finishValue() {
        if (depth == 0) {
            rootState = ROOT_AFTER;
            return;
        }
        byte state = stack[depth - 1];
        if (state == STATE_OBJECT_VALUE) {
            stack[depth - 1] = STATE_OBJECT_AFTER_VALUE;
        } else if (state == STATE_ARRAY_VALUE) {
            stack[depth - 1] = STATE_ARRAY_AFTER_VALUE;
        }
    }

    private void pushContainer(byte state) {
        if (depth == stack.length) {
            int cap = Math.min(maxDepth, MAX_ARRAY_SIZE);
            if (depth >= cap) {
                throw ProtoException.limitExceeded(
                    "JSON nesting depth exceeds max stack capacity " + cap
                        + " at byte " + byteOffset());
            }
            int newLen = stack.length << 1;
            if (newLen < 0 || newLen > cap) {
                newLen = cap;
            }
            stack = Arrays.copyOf(stack, newLen);
        }
        stack[depth++] = state;
    }

    private void pushSkip(int skipDepth, byte state) {
        if (skipStack == null) {
            skipStack = new byte[Math.min(INITIAL_STACK_CAPACITY, maxDepth)];
        } else if (skipDepth == skipStack.length) {
            int cap = Math.min(maxDepth, MAX_ARRAY_SIZE);
            if (skipDepth >= cap) {
                throw ProtoException.limitExceeded(
                    "JSON nesting depth exceeds max stack capacity " + cap
                        + " at byte " + byteOffset());
            }
            int newLen = skipStack.length << 1;
            if (newLen < 0 || newLen > cap) {
                newLen = cap;
            }
            skipStack = Arrays.copyOf(skipStack, newLen);
        }
        skipStack[skipDepth] = state;
    }

    private boolean isCurrentKeyAtType() {
        return keyHash == AT_TYPE_HASH
            && (keyEnd - keyStart) == 5
            && Arrays.equals(keyBuf, keyStart, keyEnd, AT_TYPE_BYTES, 0, 5);
    }

    private static boolean isWhitespace(byte b) {
        return b == ' ' || b == '\t' || b == '\n' || b == '\r';
    }

    private void skipWhitespace() {
        int p = pos;
        while (p < limit && isWhitespace(buf[p])) {
            p++;
        }
        pos = p;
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
        throw ProtoException.wireFormat("unterminated JSON field name at byte " + (p - baseOffset));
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
                this.keyStart = start;
                this.keyEnd = p;
                this.keyHash = h;
                this.pos = p + 1;
                return;
            } else if (b == '\\') {
                int len = unescapeToScratch(start, p);
                this.keyBuf = scratch;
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
                throw ProtoException.wireFormat(
                    "unescaped control character in JSON string at byte " + (p - baseOffset));
            }
        }
        throw ProtoException.wireFormat("unterminated JSON field name at byte " + (p - baseOffset));
    }

    private void readQuotedSlice() {
        int start = ++pos; // skip opening '"'
        int p = start;
        while (p < limit) {
            byte b = buf[p];
            if (b >= 0x20 && b != '"' && b != '\\') {
                p++;
            } else if (b == '"') {
                this.sliceBuf = buf;
                this.sliceStart = start;
                this.sliceEnd = p;
                this.pos = p + 1;
                return;
            } else {
                readQuotedSliceSlow(start, p);
                return;
            }
        }
        throw ProtoException.wireFormat("unterminated JSON string at byte " + (p - baseOffset));
    }

    private void readQuotedSliceSlow(int start, int p) {
        while (p < limit) {
            byte b = buf[p];
            if (b >= 0x20 && b != '"' && b != '\\') {
                p++;
            } else if (b == '"') {
                this.sliceBuf = buf;
                this.sliceStart = start;
                this.sliceEnd = p;
                this.pos = p + 1;
                return;
            } else if (b == '\\') {
                int len = unescapeToScratch(start, p);
                this.sliceBuf = scratch;
                this.sliceStart = 0;
                this.sliceEnd = len;
                return;
            } else if (b < 0) {
                p = JsonStrings.validateUtf8Char(buf, p, limit, baseOffset);
            } else {
                throw ProtoException.wireFormat(
                    "unescaped control character in JSON string at byte " + (p - baseOffset));
            }
        }
        throw ProtoException.wireFormat("unterminated JSON string at byte " + (p - baseOffset));
    }

    /**
     * Unescapes a JSON string whose validated prefix is {@code buf[start..firstEscape)} into
     * {@link #scratch} as valid UTF-8, advancing {@link #pos} past the closing quote.
     */
    private int unescapeToScratch(int start, int firstEscape) {
        int prefixLen = firstEscape - start;
        ensureScratch(0, prefixLen);
        if (prefixLen > 0) {
            System.arraycopy(buf, start, scratch, 0, prefixLen);
        }
        int outLen = prefixLen;
        int p = firstEscape;

        while (p < limit) {
            int spanStart = p;
            while (p < limit) {
                byte b = buf[p];
                if (b >= 0x20 && b != '"' && b != '\\') {
                    p++;
                } else {
                    break;
                }
            }
            if (p > spanStart) {
                int spanLen = p - spanStart;
                ensureScratch(outLen, spanLen);
                System.arraycopy(buf, spanStart, scratch, outLen, spanLen);
                outLen += spanLen;
            }
            if (p >= limit) {
                throw ProtoException.wireFormat(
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
                    throw ProtoException.wireFormat(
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
                            throw ProtoException.wireFormat(
                                "unpaired low surrogate escape at byte "
                                    + (escStart - baseOffset));
                        }
                        if (cp >= 0xD800 && cp <= 0xDBFF) {
                            if (limit - p < 6 || buf[p] != '\\' || buf[p + 1] != 'u') {
                                throw ProtoException.wireFormat(
                                    "unpaired high surrogate escape at byte "
                                        + (escStart - baseOffset));
                            }
                            int lo = JsonStrings.parseHex4(buf, p + 2, limit, baseOffset);
                            if (lo < 0xDC00 || lo > 0xDFFF) {
                                throw ProtoException.wireFormat(
                                    "unpaired high surrogate escape at byte "
                                        + (escStart - baseOffset));
                            }
                            p += 6;
                            cp = Character.toCodePoint((char) cp, (char) lo);
                        }
                        outLen = JsonStrings.writeUtf8CodePoint(cp, scratch, outLen);
                    }
                    default -> throw ProtoException.wireFormat(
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
                throw ProtoException.wireFormat(
                    "unescaped control character in JSON string at byte " + (p - baseOffset));
            }
        }
        throw ProtoException.wireFormat("unterminated JSON string at byte " + (p - baseOffset));
    }

    private void ensureScratch(int currentLen, int extra) {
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
            default -> throw ProtoException.wireFormat(
                "unexpected byte 0x" + Integer.toHexString(b & 0xFF)
                    + " in JSON value at byte " + byteOffset());
        }
    }

    private void skipString() {
        int p = pos + 1; // skip opening '"'
        while (p < limit) {
            while (p < limit) {
                byte b = buf[p];
                if (b >= 0x20 && b != '"' && b != '\\') {
                    p++;
                } else {
                    break;
                }
            }
            if (p >= limit) {
                throw ProtoException.wireFormat(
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
                    throw ProtoException.wireFormat(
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
                            throw ProtoException.wireFormat(
                                "unpaired low surrogate escape at byte "
                                    + (escStart - baseOffset));
                        }
                        if (cp >= 0xD800 && cp <= 0xDBFF) {
                            if (limit - p < 6 || buf[p] != '\\' || buf[p + 1] != 'u') {
                                throw ProtoException.wireFormat(
                                    "unpaired high surrogate escape at byte "
                                        + (escStart - baseOffset));
                            }
                            int lo = JsonStrings.parseHex4(buf, p + 2, limit, baseOffset);
                            if (lo < 0xDC00 || lo > 0xDFFF) {
                                throw ProtoException.wireFormat(
                                    "unpaired high surrogate escape at byte "
                                        + (escStart - baseOffset));
                            }
                            p += 6;
                        }
                    }
                    default -> throw ProtoException.wireFormat(
                        "invalid escape sequence at byte " + (escStart - baseOffset));
                }
            } else if (b < 0) {
                p = JsonStrings.validateUtf8Char(buf, p, limit, baseOffset);
            } else {
                throw ProtoException.wireFormat(
                    "unescaped control character in JSON string at byte " + (p - baseOffset));
            }
        }
        throw ProtoException.wireFormat("unterminated JSON string at byte " + (p - baseOffset));
    }

    private void skipTrue() {
        if (limit - pos < 4
            || buf[pos + 1] != 'r'
            || buf[pos + 2] != 'u'
            || buf[pos + 3] != 'e'
            || (limit - pos > 4 && !JsonNumbers.isTokenDelimiter(buf[pos + 4]))) {
            throw ProtoException.wireFormat("invalid JSON literal at byte " + byteOffset());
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
            throw ProtoException.wireFormat("invalid JSON literal at byte " + byteOffset());
        }
        pos += 5;
    }

    private void skipNull() {
        if (limit - pos < 4
            || buf[pos + 1] != 'u'
            || buf[pos + 2] != 'l'
            || buf[pos + 3] != 'l'
            || (limit - pos > 4 && !JsonNumbers.isTokenDelimiter(buf[pos + 4]))) {
            throw ProtoException.wireFormat("invalid JSON literal at byte " + byteOffset());
        }
        pos += 4;
    }
}

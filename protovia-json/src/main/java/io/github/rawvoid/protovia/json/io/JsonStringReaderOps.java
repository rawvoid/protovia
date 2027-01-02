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

import java.nio.charset.StandardCharsets;

/**
 * Package-private helper hosting {@link JsonReader}'s String-mode slow paths, iterative
 * {@code skipValue}, and RFC 8259 unescaping so {@link JsonReader}'s hot methods stay well below
 * C2's {@code FreqInlineSize} threshold.
 *
 * @author Rawvoid
 */
final class JsonStringReaderOps {

    private JsonStringReaderOps() {
    }

    static long errByte(JsonReader r, int charPos) {
        return JsonCharStrings.utf8ByteOffset(r.str, charPos);
    }

    static JsonToken peekStr(JsonReader r) {
        if (r.state < 0 && (r.state & 0x7F) == JsonReader.STATE_OBJECT_PENDING_ANY) {
            return JsonToken.BEGIN_OBJECT;
        }
        String s = r.str;
        int lim = r.limit;
        int p = r.pos;
        while (p < lim && JsonNumbers.isWhitespace(s.charAt(p))) {
            p++;
        }
        if (p >= lim) {
            return JsonToken.EOF;
        }
        char c = s.charAt(p);
        return switch (c) {
            case '{' -> JsonToken.BEGIN_OBJECT;
            case '}' -> JsonToken.END_OBJECT;
            case '[' -> JsonToken.BEGIN_ARRAY;
            case ']' -> JsonToken.END_ARRAY;
            case '"' -> JsonToken.STRING;
            case '-', '0', '1', '2', '3', '4', '5', '6', '7', '8', '9' -> JsonToken.NUMBER;
            case 't', 'f' -> JsonToken.BOOLEAN;
            case 'n' -> JsonToken.NULL;
            default -> throw ProtoException.decodeError(
                "unexpected character U+" + Integer.toHexString(c)
                    + " at byte " + errByte(r, p));
        };
    }

    static void beginObjectStr(JsonReader r) {
        if (r.ensureValuePositionOrPendingAny()) {
            r.setTopState(JsonReader.STATE_OBJECT_AFTER_VALUE);
            return;
        }
        skipWhitespaceStr(r);
        if (r.pos >= r.limit || r.str.charAt(r.pos) != '{') {
            throw ProtoException.decodeError("expected '{' at byte " + errByte(r, r.pos));
        }
        if (r.depth >= r.maxDepth) {
            throw ProtoException.limitExceeded(
                "JSON nesting depth exceeds max depth " + r.maxDepth
                    + " at byte " + errByte(r, r.pos));
        }
        r.pos++;
        r.hasActiveField = false;
        r.finishValue();
        r.pushContainer(JsonReader.STATE_OBJECT_START);
    }

    static void endObjectStr(JsonReader r) {
        if (r.depth == 0) {
            throw new IllegalStateException("not inside a JSON object");
        }
        byte state = r.topState();
        if (state != JsonReader.STATE_OBJECT_START
            && state != JsonReader.STATE_OBJECT_AFTER_VALUE
            && state != JsonReader.STATE_OBJECT_END) {
            throw new IllegalStateException("cannot call endObject in current state");
        }
        skipWhitespaceStr(r);
        if (r.pos >= r.limit || r.str.charAt(r.pos) != '}') {
            throw ProtoException.decodeError("expected '}' at byte " + errByte(r, r.pos));
        }
        r.pos++;
        r.hasActiveField = false;
        r.hasActiveSlice = false;
        r.popContainer();
    }

    static void beginArrayStr(JsonReader r) {
        r.ensureValuePosition();
        skipWhitespaceStr(r);
        if (r.pos >= r.limit || r.str.charAt(r.pos) != '[') {
            throw ProtoException.decodeError("expected '[' at byte " + errByte(r, r.pos));
        }
        if (r.depth >= r.maxDepth) {
            throw ProtoException.limitExceeded(
                "JSON nesting depth exceeds max depth " + r.maxDepth
                    + " at byte " + errByte(r, r.pos));
        }
        r.pos++;
        r.hasActiveField = false;
        r.finishValue();
        r.pushContainer(JsonReader.STATE_ARRAY_START);
    }

    static boolean nextElementStr(JsonReader r) {
        if (r.depth == 0) {
            throw new IllegalStateException("not inside a JSON array");
        }
        byte state = r.topState();
        if (state == JsonReader.STATE_ARRAY_END) {
            r.hasActiveSlice = false;
            return false;
        }
        if (state != JsonReader.STATE_ARRAY_START && state != JsonReader.STATE_ARRAY_AFTER_VALUE) {
            throw new IllegalStateException("cannot read next array element in current state");
        }
        r.hasActiveSlice = false;
        String s = r.str;
        int lim = r.limit;
        if (r.pos < lim && JsonNumbers.isWhitespace(s.charAt(r.pos))) {
            skipWhitespaceStr(r);
        }
        if (r.pos >= lim) {
            throw ProtoException.decodeError("unterminated JSON array at byte " + errByte(r, r.pos));
        }
        char c = s.charAt(r.pos);
        if (c == ']') {
            r.setTopState(JsonReader.STATE_ARRAY_END);
            return false;
        }
        if (state == JsonReader.STATE_ARRAY_AFTER_VALUE) {
            if (c != ',') {
                throw ProtoException.decodeError("expected ',' or ']' at byte " + errByte(r, r.pos));
            }
            r.pos++;
            if (r.pos >= lim || JsonNumbers.isWhitespace(s.charAt(r.pos))) {
                skipWhitespaceStr(r);
                if (r.pos >= lim) {
                    throw ProtoException.decodeError(
                        "unterminated JSON array at byte " + errByte(r, r.pos));
                }
            }
            if (s.charAt(r.pos) == ']') {
                throw ProtoException.decodeError(
                    "trailing comma in JSON array at byte " + errByte(r, r.pos));
            }
        }
        r.setTopState(JsonReader.STATE_ARRAY_VALUE);
        return true;
    }

    static void endArrayStr(JsonReader r) {
        if (r.depth == 0) {
            throw new IllegalStateException("not inside a JSON array");
        }
        byte state = r.topState();
        if (state != JsonReader.STATE_ARRAY_START
            && state != JsonReader.STATE_ARRAY_AFTER_VALUE
            && state != JsonReader.STATE_ARRAY_END) {
            throw new IllegalStateException("cannot call endArray in current state");
        }
        skipWhitespaceStr(r);
        if (r.pos >= r.limit || r.str.charAt(r.pos) != ']') {
            throw ProtoException.decodeError("expected ']' at byte " + errByte(r, r.pos));
        }
        r.pos++;
        r.hasActiveSlice = false;
        r.popContainer();
    }

    static void ensureEndStr(JsonReader r) {
        if (r.depth != 0) {
            throw ProtoException.decodeError(
                "unclosed JSON container(s), depth=" + r.depth + " at byte " + errByte(r, r.pos));
        }
        skipWhitespaceStr(r);
        r.hasActiveSlice = false;
        if (r.pos != r.limit) {
            throw ProtoException.decodeError(
                "trailing content after JSON value at byte " + errByte(r, r.pos));
        }
    }

    static boolean nextFieldStrSlow(JsonReader r) {
        if (r.depth == 0) {
            throw new IllegalStateException("not inside a JSON object");
        }
        byte state = r.topState();
        if (state == JsonReader.STATE_OBJECT_END) {
            r.hasActiveField = false;
            r.hasActiveSlice = false;
            return false;
        }
        if (state != JsonReader.STATE_OBJECT_START && state != JsonReader.STATE_OBJECT_AFTER_VALUE) {
            throw new IllegalStateException("cannot read next field in current state");
        }
        r.hasActiveField = false;
        r.hasActiveSlice = false;
        boolean ignoreAtType = r.ignoreAtTypeSize > 0
            && r.ignoreAtTypeDepths[r.ignoreAtTypeSize - 1] == r.depth;
        String s = r.str;
        int lim = r.limit;

        while (true) {
            if (r.pos < lim && JsonNumbers.isWhitespace(s.charAt(r.pos))) {
                skipWhitespaceStr(r);
            }
            if (r.pos >= lim) {
                throw ProtoException.decodeError(
                    "unterminated JSON object at byte " + errByte(r, r.pos));
            }
            char c = s.charAt(r.pos);
            if (c == '}') {
                r.setTopState(JsonReader.STATE_OBJECT_END);
                return false;
            }
            if (state == JsonReader.STATE_OBJECT_AFTER_VALUE) {
                if (c != ',') {
                    throw ProtoException.decodeError(
                        "expected ',' or '}' at byte " + errByte(r, r.pos));
                }
                r.pos++;
                if (r.pos < lim && JsonNumbers.isWhitespace(s.charAt(r.pos))) {
                    skipWhitespaceStr(r);
                }
                if (r.pos >= lim) {
                    throw ProtoException.decodeError(
                        "unterminated JSON object at byte " + errByte(r, r.pos));
                }
                c = s.charAt(r.pos);
            }
            if (c != '"') {
                throw ProtoException.decodeError(
                    "expected field name string at byte " + errByte(r, r.pos));
            }
            r.readFieldNameStr();
            if (r.pos < lim && s.charAt(r.pos) == ':') {
                r.pos++;
            } else {
                nextFieldColonStrSlow(r);
            }
            r.setTopState(JsonReader.STATE_OBJECT_VALUE);
            r.hasActiveField = true;

            if (ignoreAtType && r.isCurrentKeyAtType()) {
                int idx = r.ignoreAtTypeSize - 1;
                if (r.ignoreAtTypeSeen[idx]) {
                    throw ProtoException.decodeError(
                        "duplicate @type field in Any at byte " + errByte(r, r.pos));
                }
                r.ignoreAtTypeSeen[idx] = true;
                r.hasActiveField = false;
                skipWhitespaceStr(r);
                if (r.pos >= lim || s.charAt(r.pos) != '"') {
                    throw ProtoException.decodeError(
                        "expected JSON string at byte " + errByte(r, r.pos));
                }
                skipStringStr(r);
                r.finishValue();
                state = JsonReader.STATE_OBJECT_AFTER_VALUE;
                continue;
            }
            return true;
        }
    }

    static void nextFieldColonStrSlow(JsonReader r) {
        skipWhitespaceStr(r);
        if (r.pos >= r.limit || r.str.charAt(r.pos) != ':') {
            throw ProtoException.decodeError(
                "expected ':' after field name at byte " + errByte(r, r.pos));
        }
        r.pos++;
    }

    static int tryMatchFieldAfterColonStrSlow(JsonReader r, int p) {
        r.hasActiveField = false;
        r.hasActiveSlice = false;
        String s = r.str;
        int lim = r.limit;
        while (p < lim && JsonNumbers.isWhitespace(s.charAt(p))) {
            p++;
        }
        if (p < lim && s.charAt(p) == 'n') {
            if (lim - p < 4
                || s.charAt(p + 1) != 'u'
                || s.charAt(p + 2) != 'l'
                || s.charAt(p + 3) != 'l'
                || (lim - p > 4 && !JsonNumbers.isTokenDelimiter(s.charAt(p + 4)))) {
                throw ProtoException.decodeError(
                    "invalid JSON literal at byte " + errByte(r, p));
            }
            r.pos = p + 4;
            r.setTopState(JsonReader.STATE_OBJECT_AFTER_VALUE);
            return 0;
        }
        r.pos = p;
        r.setTopState(JsonReader.STATE_OBJECT_VALUE);
        return 1;
    }

    static boolean tryReadStringSliceStrSlow(JsonReader r, int start, int p) {
        if (p >= r.limit) {
            throw ProtoException.decodeError("unterminated JSON string at byte " + errByte(r, p));
        }
        int len = unescapeStrToScratch(r, start, p);
        r.sliceBuf = r.scratch;
        r.sliceStart = 0;
        r.sliceEnd = len;
        r.sliceHash = JsonStrings.fnv1a32(r.scratch, 0, len);
        r.hasActiveSlice = true;
        r.finishValue();
        return true;
    }

    static void skipWhitespaceStr(JsonReader r) {
        String s = r.str;
        int lim = r.limit;
        int p = r.pos;
        if (p < lim && JsonNumbers.isWhitespace(s.charAt(p))) {
            p++;
            while (p < lim && JsonNumbers.isWhitespace(s.charAt(p))) {
                p++;
            }
            r.pos = p;
        }
    }

    /**
     * Slow string decoder for String mode handling RFC 8259 escapes, escaped surrogate pairs,
     * raw surrogate pairs, and strict rejection of unescaped control characters and unpaired
     * (including mixed raw+escaped) surrogates.
     */
    static String readStringStrSlow(JsonReader r, int start, int p) {
        String s = r.str;
        int lim = r.limit;
        if (p >= lim) {
            throw ProtoException.decodeError("unterminated JSON string at byte " + errByte(r, p));
        }
        int prefixLen = p - start;
        int initCap = prefixLen <= JsonReader.MAX_ARRAY_SIZE - 2 ? prefixLen + 2 : prefixLen;
        r.ensureCharScratchFresh(initCap);
        char[] out = r.charScratch;
        if (prefixLen > 0) {
            s.getChars(start, p, out, 0);
        }
        int outLen = prefixLen;

        while (p < lim) {
            char c = s.charAt(p);
            if ((char) (c - 0x20) < 0xD7E0 && c != '"' && c != '\\') {
                int spanStart = p++;
                while (p < lim) {
                    char ch = s.charAt(p);
                    if ((char) (ch - 0x20) < 0xD7E0 && ch != '"' && ch != '\\') {
                        p++;
                    } else {
                        break;
                    }
                }
                int spanLen = p - spanStart;
                r.ensureCharScratch(outLen, spanLen);
                out = r.charScratch;
                s.getChars(spanStart, p, out, outLen);
                outLen += spanLen;
                continue;
            }
            if (c == '"') {
                r.pos = p + 1;
                r.finishValue();
                return outLen == 0 ? "" : new String(out, 0, outLen);
            }
            if (c == '\\') {
                int escStart = p++;
                if (p >= lim) {
                    throw ProtoException.decodeError(
                        "unterminated escape sequence at byte " + errByte(r, p));
                }
                char esc = s.charAt(p++);
                r.ensureCharScratch(outLen, 2);
                out = r.charScratch;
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
                        int cp = JsonCharStrings.parseHex4(s, p, lim);
                        p += 4;
                        if (cp >= 0xDC00 && cp <= 0xDFFF) {
                            throw ProtoException.decodeError(
                                "unpaired low surrogate escape at byte " + errByte(r, escStart));
                        }
                        if (cp >= 0xD800 && cp <= 0xDBFF) {
                            if (lim - p < 6 || s.charAt(p) != '\\' || s.charAt(p + 1) != 'u') {
                                throw ProtoException.decodeError(
                                    "unpaired high surrogate escape at byte " + errByte(r, escStart));
                            }
                            int lo = JsonCharStrings.parseHex4(s, p + 2, lim);
                            if (lo < 0xDC00 || lo > 0xDFFF) {
                                throw ProtoException.decodeError(
                                    "unpaired high surrogate escape at byte " + errByte(r, escStart));
                            }
                            p += 6;
                            out[outLen++] = (char) cp;
                            out[outLen++] = (char) lo;
                        } else {
                            out[outLen++] = (char) cp;
                        }
                    }
                    default -> throw ProtoException.decodeError(
                        "invalid escape sequence at byte " + errByte(r, escStart));
                }
            } else if (c >= 0xE000) {
                r.ensureCharScratch(outLen, 1);
                out = r.charScratch;
                out[outLen++] = c;
                p++;
            } else if (c >= 0xD800 && c <= 0xDBFF) {
                if (p + 1 >= lim || !Character.isLowSurrogate(s.charAt(p + 1))) {
                    throw ProtoException.decodeError(
                        "unpaired UTF-16 surrogate in JSON string at byte " + errByte(r, p));
                }
                r.ensureCharScratch(outLen, 2);
                out = r.charScratch;
                out[outLen++] = c;
                out[outLen++] = s.charAt(p + 1);
                p += 2;
            } else if (c < 0x20) {
                throw ProtoException.decodeError(
                    "unescaped control character in JSON string at byte " + errByte(r, p));
            } else {
                // Raw unpaired low surrogate (0xDC00..0xDFFF).
                throw ProtoException.decodeError(
                    "unpaired UTF-16 surrogate in JSON string at byte " + errByte(r, p));
            }
        }
        throw ProtoException.decodeError("unterminated JSON string at byte " + errByte(r, p));
    }

    /**
     * Handles non-ASCII, escaped, or invalid field names in String mode by strictly decoding and
     * UTF-8 encoding the active key into {@code r.scratch} and computing its canonical UTF-8
     * FNV-1a32 hash.
     */
    static void readFieldNameStrSlow(JsonReader r, int start, int p) {
        int len = unescapeStrToScratch(r, start, p);
        r.keyBuf = r.scratch;
        r.keyAscii = false;
        r.keyStart = 0;
        r.keyEnd = len;
        r.keyHash = JsonStrings.fnv1a32(r.scratch, 0, len);
    }

    /**
     * Strictly validates, unescapes, and UTF-8 encodes a JSON string from {@code r.str} whose
     * pure-ASCII prefix is {@code [start..firstSpecial)} into {@code r.scratch}, advancing
     * {@code r.pos} past the closing quote.
     */
    static int unescapeStrToScratch(JsonReader r, int start, int firstSpecial) {
        r.hasActiveSlice = false;
        String s = r.str;
        int lim = r.limit;
        int prefixLen = firstSpecial - start;
        r.ensureScratch(0, prefixLen);
        byte[] out = r.scratch;
        for (int i = 0; i < prefixLen; i++) {
            out[i] = (byte) s.charAt(start + i);
        }
        int outLen = prefixLen;
        int p = firstSpecial;

        while (p < lim) {
            char c = s.charAt(p);
            if (c >= 0x20 && c < 0x80 && c != '"' && c != '\\') {
                int spanStart = p++;
                while (p < lim) {
                    char ch = s.charAt(p);
                    if (ch >= 0x20 && ch < 0x80 && ch != '"' && ch != '\\') {
                        p++;
                    } else {
                        break;
                    }
                }
                int spanLen = p - spanStart;
                r.ensureScratch(outLen, spanLen);
                out = r.scratch;
                for (int i = 0; i < spanLen; i++) {
                    out[outLen + i] = (byte) s.charAt(spanStart + i);
                }
                outLen += spanLen;
                continue;
            }
            if (c == '"') {
                r.pos = p + 1;
                return outLen;
            }
            if (c == '\\') {
                int escStart = p++;
                if (p >= lim) {
                    throw ProtoException.decodeError(
                        "unterminated escape sequence at byte " + errByte(r, p));
                }
                char esc = s.charAt(p++);
                r.ensureScratch(outLen, 4);
                out = r.scratch;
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
                        int cp = JsonCharStrings.parseHex4(s, p, lim);
                        p += 4;
                        if (cp >= 0xDC00 && cp <= 0xDFFF) {
                            throw ProtoException.decodeError(
                                "unpaired low surrogate escape at byte " + errByte(r, escStart));
                        }
                        if (cp >= 0xD800 && cp <= 0xDBFF) {
                            if (lim - p < 6 || s.charAt(p) != '\\' || s.charAt(p + 1) != 'u') {
                                throw ProtoException.decodeError(
                                    "unpaired high surrogate escape at byte " + errByte(r, escStart));
                            }
                            int lo = JsonCharStrings.parseHex4(s, p + 2, lim);
                            if (lo < 0xDC00 || lo > 0xDFFF) {
                                throw ProtoException.decodeError(
                                    "unpaired high surrogate escape at byte " + errByte(r, escStart));
                            }
                            p += 6;
                            cp = Character.toCodePoint((char) cp, (char) lo);
                        }
                        outLen = JsonStrings.writeUtf8CodePoint(cp, out, outLen);
                    }
                    default -> throw ProtoException.decodeError(
                        "invalid escape sequence at byte " + errByte(r, escStart));
                }
            } else if (c >= 0x80) {
                int cp;
                if (Character.isSurrogate(c)) {
                    if (Character.isHighSurrogate(c)
                        && p + 1 < lim
                        && Character.isLowSurrogate(s.charAt(p + 1))) {
                        cp = Character.toCodePoint(c, s.charAt(p + 1));
                        p += 2;
                    } else {
                        throw ProtoException.decodeError(
                            "unpaired UTF-16 surrogate in JSON string at byte " + errByte(r, p));
                    }
                } else {
                    cp = c;
                    p++;
                }
                r.ensureScratch(outLen, 4);
                outLen = JsonStrings.writeUtf8CodePoint(cp, r.scratch, outLen);
            } else {
                throw ProtoException.decodeError(
                    "unescaped control character in JSON string at byte " + errByte(r, p));
            }
        }
        throw ProtoException.decodeError("unterminated JSON string at byte " + errByte(r, p));
    }

    /**
     * Reads a quoted JSON string into either a direct ASCII {@code r.str} slice
     * ({@code r.sliceBuf == null}) or UTF-8 {@code r.scratch} ({@code r.sliceBuf == r.scratch}).
     */
    static void readQuotedSliceStr(JsonReader r) {
        r.hasActiveSlice = false;
        String s = r.str;
        int lim = r.limit;
        int start = ++r.pos;
        int p = start;
        while (p < lim) {
            char c = s.charAt(p);
            if (c >= 0x20 && c < 0x80 && c != '"' && c != '\\') {
                p++;
            } else if (c == '"') {
                r.sliceBuf = null;
                r.sliceStart = start;
                r.sliceEnd = p;
                r.pos = p + 1;
                return;
            } else {
                int len = unescapeStrToScratch(r, start, p);
                r.sliceBuf = r.scratch;
                r.sliceStart = 0;
                r.sliceEnd = len;
                return;
            }
        }
        throw ProtoException.decodeError("unterminated JSON string at byte " + errByte(r, p));
    }

    private static int copyAsciiSliceToScratch(JsonReader r, int start, int end, int errCharPos) {
        r.hasActiveSlice = false;
        String s = r.str;
        int len = end - start;
        r.ensureScratch(0, len);
        byte[] out = r.scratch;
        for (int i = 0; i < len; i++) {
            char c = s.charAt(start + i);
            if (c >= 0x80) {
                throw ProtoException.decodeError("invalid JSON number at byte " + errByte(r, errCharPos));
            }
            out[i] = (byte) c;
        }
        return len;
    }

    static int readInt32StrSlow(JsonReader r) {
        int errPos = r.pos;
        if (errPos >= r.limit) {
            throw ProtoException.decodeError("expected int32 at byte " + errByte(r, errPos));
        }
        int value;
        if (r.str.charAt(errPos) == '"') {
            readQuotedSliceStr(r);
            if (r.sliceBuf != null) {
                value = JsonNumbers.parseInt32(r.sliceBuf, r.sliceStart, r.sliceEnd, r.str, errPos);
            } else {
                int len = copyAsciiSliceToScratch(r, r.sliceStart, r.sliceEnd, errPos);
                value = JsonNumbers.parseInt32(r.scratch, 0, len, r.str, errPos);
            }
        } else {
            int end = JsonNumbers.scanJsonNumber(r.str, errPos, r.limit);
            r.pos = end;
            int len = copyAsciiSliceToScratch(r, errPos, end, errPos);
            value = JsonNumbers.parseInt32(r.scratch, 0, len, r.str, errPos);
        }
        r.finishValue();
        return value;
    }

    static int readUInt32StrSlow(JsonReader r) {
        int errPos = r.pos;
        if (errPos >= r.limit) {
            throw ProtoException.decodeError("expected uint32 at byte " + errByte(r, errPos));
        }
        int value;
        if (r.str.charAt(errPos) == '"') {
            readQuotedSliceStr(r);
            if (r.sliceBuf != null) {
                value = JsonNumbers.parseUInt32(r.sliceBuf, r.sliceStart, r.sliceEnd, r.str, errPos);
            } else {
                int len = copyAsciiSliceToScratch(r, r.sliceStart, r.sliceEnd, errPos);
                value = JsonNumbers.parseUInt32(r.scratch, 0, len, r.str, errPos);
            }
        } else {
            int end = JsonNumbers.scanJsonNumber(r.str, errPos, r.limit);
            r.pos = end;
            int len = copyAsciiSliceToScratch(r, errPos, end, errPos);
            value = JsonNumbers.parseUInt32(r.scratch, 0, len, r.str, errPos);
        }
        r.finishValue();
        return value;
    }

    static long readInt64StrSlow(JsonReader r) {
        int errPos = r.pos;
        if (errPos >= r.limit) {
            throw ProtoException.decodeError("expected int64 at byte " + errByte(r, errPos));
        }
        long value;
        if (r.str.charAt(errPos) == '"') {
            readQuotedSliceStr(r);
            if (r.sliceBuf != null) {
                value = JsonNumbers.parseInt64(r.sliceBuf, r.sliceStart, r.sliceEnd, r.str, errPos);
            } else {
                int len = copyAsciiSliceToScratch(r, r.sliceStart, r.sliceEnd, errPos);
                value = JsonNumbers.parseInt64(r.scratch, 0, len, r.str, errPos);
            }
        } else {
            int end = JsonNumbers.scanJsonNumber(r.str, errPos, r.limit);
            r.pos = end;
            int len = copyAsciiSliceToScratch(r, errPos, end, errPos);
            value = JsonNumbers.parseInt64(r.scratch, 0, len, r.str, errPos);
        }
        r.finishValue();
        return value;
    }

    static long readUInt64StrSlow(JsonReader r) {
        int errPos = r.pos;
        if (errPos >= r.limit) {
            throw ProtoException.decodeError("expected uint64 at byte " + errByte(r, errPos));
        }
        long value;
        if (r.str.charAt(errPos) == '"') {
            readQuotedSliceStr(r);
            if (r.sliceBuf != null) {
                value = JsonNumbers.parseUInt64(r.sliceBuf, r.sliceStart, r.sliceEnd, r.str, errPos);
            } else {
                int len = copyAsciiSliceToScratch(r, r.sliceStart, r.sliceEnd, errPos);
                value = JsonNumbers.parseUInt64(r.scratch, 0, len, r.str, errPos);
            }
        } else {
            int end = JsonNumbers.scanJsonNumber(r.str, errPos, r.limit);
            r.pos = end;
            int len = copyAsciiSliceToScratch(r, errPos, end, errPos);
            value = JsonNumbers.parseUInt64(r.scratch, 0, len, r.str, errPos);
        }
        r.finishValue();
        return value;
    }

    static float readFloatWithExpStr(JsonReader r, int p, boolean neg, long sig, int fracDigits) {
        if (fracDigits > 350) {
            return readFloatStrSlow(r);
        }
        String s = r.str;
        int lim = r.limit;
        if (++p >= lim) {
            return readFloatStrSlow(r);
        }
        boolean expNeg = false;
        char c = s.charAt(p);
        if (c == '-' || c == '+') {
            expNeg = (c == '-');
            if (++p >= lim) {
                return readFloatStrSlow(r);
            }
            c = s.charAt(p);
        }
        int d = (char) (c - '0');
        if (d > 9) {
            return readFloatStrSlow(r);
        }
        int exp = d;
        p++;
        int expEnd = (lim - p > 3) ? (p + 3) : lim;
        while (p < expEnd && (d = (char) (s.charAt(p) - '0')) <= 9) {
            exp = exp * 10 + d;
            p++;
        }
        if (p < lim && !JsonNumbers.isTokenDelimiter(s.charAt(p))) {
            return readFloatStrSlow(r);
        }
        float v = sig == 0L
            ? (neg ? -0.0f : 0.0f)
            : JsonDoubles.tryParseFloat(neg, sig, (expNeg ? -exp : exp) - fracDigits);
        if (Float.isFinite(v)) {
            r.pos = p;
            r.finishValue();
            return v;
        }
        return readFloatStrSlow(r);
    }

    static float readFloatStrSlow(JsonReader r) {
        int errPos = r.pos;
        if (errPos >= r.limit) {
            throw ProtoException.decodeError("expected float at byte " + errByte(r, errPos));
        }
        float value;
        if (r.str.charAt(errPos) == '"') {
            readQuotedSliceStr(r);
            if (r.sliceBuf != null) {
                value = JsonNumbers.parseFloat(r.sliceBuf, r.sliceStart, r.sliceEnd, true, r.str, errPos);
            } else {
                int len = copyAsciiSliceToScratch(r, r.sliceStart, r.sliceEnd, errPos);
                value = JsonNumbers.parseFloat(r.scratch, 0, len, true, r.str, errPos);
            }
        } else {
            int end = JsonNumbers.scanJsonNumber(r.str, errPos, r.limit);
            r.pos = end;
            int len = copyAsciiSliceToScratch(r, errPos, end, errPos);
            value = JsonNumbers.parseFloat(r.scratch, 0, len, false, r.str, errPos);
        }
        r.finishValue();
        return value;
    }

    static double readDoubleWithExpStr(JsonReader r, int p, boolean neg, long sig, int fracDigits) {
        if (fracDigits > 350) {
            return readDoubleStrSlow(r);
        }
        String s = r.str;
        int lim = r.limit;
        if (++p >= lim) {
            return readDoubleStrSlow(r);
        }
        boolean expNeg = false;
        char c = s.charAt(p);
        if (c == '-' || c == '+') {
            expNeg = (c == '-');
            if (++p >= lim) {
                return readDoubleStrSlow(r);
            }
            c = s.charAt(p);
        }
        int d = (char) (c - '0');
        if (d > 9) {
            return readDoubleStrSlow(r);
        }
        int exp = d;
        p++;
        int expEnd = (lim - p > 3) ? (p + 3) : lim;
        while (p < expEnd && (d = (char) (s.charAt(p) - '0')) <= 9) {
            exp = exp * 10 + d;
            p++;
        }
        if (p < lim && !JsonNumbers.isTokenDelimiter(s.charAt(p))) {
            return readDoubleStrSlow(r);
        }
        double v = sig == 0L
            ? (neg ? -0.0d : 0.0d)
            : JsonDoubles.tryParseDouble(neg, sig, (expNeg ? -exp : exp) - fracDigits);
        if (Double.isFinite(v)) {
            r.pos = p;
            r.finishValue();
            return v;
        }
        return readDoubleStrSlow(r);
    }

    static double readDoubleStrSlow(JsonReader r) {
        int errPos = r.pos;
        if (errPos >= r.limit) {
            throw ProtoException.decodeError("expected double at byte " + errByte(r, errPos));
        }
        double value;
        if (r.str.charAt(errPos) == '"') {
            readQuotedSliceStr(r);
            if (r.sliceBuf != null) {
                value = JsonNumbers.parseDouble(r.sliceBuf, r.sliceStart, r.sliceEnd, true, r.str, errPos);
            } else {
                int len = copyAsciiSliceToScratch(r, r.sliceStart, r.sliceEnd, errPos);
                value = JsonNumbers.parseDouble(r.scratch, 0, len, true, r.str, errPos);
            }
        } else {
            int end = JsonNumbers.scanJsonNumber(r.str, errPos, r.limit);
            r.pos = end;
            int len = copyAsciiSliceToScratch(r, errPos, end, errPos);
            value = JsonNumbers.parseDouble(r.scratch, 0, len, false, r.str, errPos);
        }
        r.finishValue();
        return value;
    }

    static byte[] readBytesStr(JsonReader r) {
        r.ensureValuePosition();
        r.hasActiveField = false;
        skipWhitespaceStr(r);
        int errPos = r.pos;
        if (errPos >= r.limit || r.str.charAt(errPos) != '"') {
            throw ProtoException.decodeError("expected Base64 JSON string at byte " + errByte(r, errPos));
        }
        readQuotedSliceStr(r);
        byte[] decoded = r.sliceBuf != null
            ? JsonBase64.decode(r.sliceBuf, r.sliceStart, r.sliceEnd, r.str, errPos)
            : JsonBase64.decode(r.str, r.sliceStart, r.sliceEnd, errPos);
        r.finishValue();
        return decoded;
    }

    static <T> T readStringSliceStr(
        JsonReader r,
        JsonSpi.ByteSliceParser<T> byteParser,
        JsonSpi.CharSliceParser<T> charParser) {
        r.ensureValuePosition();
        r.hasActiveField = false;
        skipWhitespaceStr(r);
        if (r.pos >= r.limit || r.str.charAt(r.pos) != '"') {
            throw ProtoException.decodeError(
                "expected JSON string at byte " + errByte(r, r.pos));
        }
        readQuotedSliceStr(r);
        r.finishValue();
        if (r.sliceBuf != null) {
            return byteParser.parse(r.sliceBuf, r.sliceStart, r.sliceEnd);
        }
        return charParser.parse(r.str, r.sliceStart, r.sliceEnd);
    }

    static <T> T readStringSliceStr(JsonReader r, JsonSpi.CharSliceParser<T> charParser) {
        r.ensureValuePosition();
        r.hasActiveField = false;
        skipWhitespaceStr(r);
        if (r.pos >= r.limit || r.str.charAt(r.pos) != '"') {
            throw ProtoException.decodeError(
                "expected JSON string at byte " + errByte(r, r.pos));
        }
        readQuotedSliceStr(r);
        r.finishValue();
        if (r.sliceBuf != null) {
            return parseEscapedStringSliceStr(r, charParser);
        }
        return charParser.parse(r.str, r.sliceStart, r.sliceEnd);
    }

    private static <T> T parseEscapedStringSliceStr(
        JsonReader r, JsonSpi.CharSliceParser<T> charParser) {
        String decoded = new String(
            r.sliceBuf, r.sliceStart, r.sliceEnd - r.sliceStart, StandardCharsets.UTF_8);
        return charParser.parse(decoded, 0, decoded.length());
    }

    static void skipValueStr(JsonReader r) {
        r.ensureValuePosition();
        r.hasActiveField = false;
        skipWhitespaceStr(r);
        String s = r.str;
        int lim = r.limit;
        if (r.pos >= lim) {
            throw ProtoException.decodeError("unexpected end of JSON input at byte " + errByte(r, r.pos));
        }

        char first = s.charAt(r.pos);
        if (first != '{' && first != '[') {
            skipScalarStr(r, first);
            r.finishValue();
            return;
        }

        if (r.depth >= r.maxDepth) {
            throw ProtoException.limitExceeded(
                "JSON nesting depth exceeds max depth " + r.maxDepth
                    + " at byte " + errByte(r, r.pos));
        }
        long skipBits = first == '{' ? JsonReader.SKIP_OBJ_START : JsonReader.SKIP_ARR_START;
        int skipDepth = 1;
        r.pos++;

        while (skipDepth > 0) {
            skipWhitespaceStr(r);
            if (r.pos >= lim) {
                throw ProtoException.decodeError(
                    "unterminated JSON container at byte " + errByte(r, r.pos));
            }
            byte state = skipDepth <= 16
                ? (byte) ((skipBits >>> ((skipDepth - 1) << 2)) & 0xFL)
                : r.skipOverflowStack[skipDepth - 17];
            char c = s.charAt(r.pos);
            if (state == JsonReader.SKIP_OBJ_START || state == JsonReader.SKIP_OBJ_NEXT) {
                if (c == '}') {
                    r.pos++;
                    skipDepth--;
                    continue;
                }
                if (state == JsonReader.SKIP_OBJ_NEXT) {
                    if (c != ',') {
                        throw ProtoException.decodeError(
                            "expected ',' or '}' at byte " + errByte(r, r.pos));
                    }
                    r.pos++;
                    skipWhitespaceStr(r);
                    if (r.pos >= lim) {
                        throw ProtoException.decodeError(
                            "unterminated JSON object at byte " + errByte(r, r.pos));
                    }
                    c = s.charAt(r.pos);
                }
                if (c != '"') {
                    throw ProtoException.decodeError(
                        "expected field name string at byte " + errByte(r, r.pos));
                }
                skipStringStr(r);
                skipWhitespaceStr(r);
                if (r.pos >= lim || s.charAt(r.pos) != ':') {
                    throw ProtoException.decodeError(
                        "expected ':' after field name at byte " + errByte(r, r.pos));
                }
                r.pos++;
                if (skipDepth <= 16) {
                    int shift = (skipDepth - 1) << 2;
                    skipBits = (skipBits & ~(0xFL << shift)) | ((long) JsonReader.SKIP_OBJ_NEXT << shift);
                } else {
                    r.skipOverflowStack[skipDepth - 17] = JsonReader.SKIP_OBJ_NEXT;
                }
                skipWhitespaceStr(r);
                if (r.pos >= lim) {
                    throw ProtoException.decodeError(
                        "expected field value at byte " + errByte(r, r.pos));
                }
                c = s.charAt(r.pos);
            } else {
                if (c == ']') {
                    r.pos++;
                    skipDepth--;
                    continue;
                }
                if (state == JsonReader.SKIP_ARR_NEXT) {
                    if (c != ',') {
                        throw ProtoException.decodeError(
                            "expected ',' or ']' at byte " + errByte(r, r.pos));
                    }
                    r.pos++;
                    skipWhitespaceStr(r);
                    if (r.pos >= lim) {
                        throw ProtoException.decodeError(
                            "unterminated JSON array at byte " + errByte(r, r.pos));
                    }
                    c = s.charAt(r.pos);
                }
                if (skipDepth <= 16) {
                    int shift = (skipDepth - 1) << 2;
                    skipBits = (skipBits & ~(0xFL << shift)) | ((long) JsonReader.SKIP_ARR_NEXT << shift);
                } else {
                    r.skipOverflowStack[skipDepth - 17] = JsonReader.SKIP_ARR_NEXT;
                }
            }

            if (c == '{' || c == '[') {
                if (skipDepth >= r.maxDepth - r.depth) {
                    throw ProtoException.limitExceeded(
                        "JSON nesting depth exceeds max depth " + r.maxDepth
                            + " at byte " + errByte(r, r.pos));
                }
                byte nextState = c == '{' ? JsonReader.SKIP_OBJ_START : JsonReader.SKIP_ARR_START;
                if (skipDepth < 16) {
                    int shift = skipDepth << 2;
                    skipBits = (skipBits & ~(0xFL << shift)) | ((long) nextState << shift);
                } else {
                    r.pushSkipOverflow(skipDepth - 16, nextState);
                }
                skipDepth++;
                r.pos++;
            } else {
                skipScalarStr(r, c);
            }
        }
        r.finishValue();
    }

    private static void skipScalarStr(JsonReader r, char c) {
        switch (c) {
            case '"' -> skipStringStr(r);
            case 't' -> skipTrueStr(r);
            case 'f' -> skipFalseStr(r);
            case 'n' -> skipNullStr(r);
            case '-', '0', '1', '2', '3', '4', '5', '6', '7', '8', '9' ->
                r.pos = JsonNumbers.scanJsonNumber(r.str, r.pos, r.limit);
            default -> throw ProtoException.decodeError(
                "unexpected character U+" + Integer.toHexString(c)
                    + " in JSON value at byte " + errByte(r, r.pos));
        }
    }

    static void skipStringStr(JsonReader r) {
        String s = r.str;
        int start = r.pos + 1;
        int end = s.indexOf('"', start);
        if (end >= 0 && JsonCharStrings.validateNoBackslashCtrlSurrogate(s, start, end)) {
            r.pos = end + 1;
            return;
        }
        skipStringStrSlow(r, start);
    }

    private static void skipStringStrSlow(JsonReader r, int p) {
        String s = r.str;
        int lim = r.limit;
        while (p < lim) {
            char c = s.charAt(p);
            if ((char) (c - 0x20) < 0xD7E0 && c != '"' && c != '\\') {
                p++;
                continue;
            }
            if (c == '"') {
                r.pos = p + 1;
                return;
            }
            if (c == '\\') {
                int escStart = p++;
                if (p >= lim) {
                    throw ProtoException.decodeError(
                        "unterminated escape sequence at byte " + errByte(r, p));
                }
                char esc = s.charAt(p++);
                switch (esc) {
                    case '"', '\\', '/', 'b', 'f', 'n', 'r', 't' -> {
                        // valid two-char escape
                    }
                    case 'u' -> {
                        int cp = JsonCharStrings.parseHex4(s, p, lim);
                        p += 4;
                        if (cp >= 0xDC00 && cp <= 0xDFFF) {
                            throw ProtoException.decodeError(
                                "unpaired low surrogate escape at byte " + errByte(r, escStart));
                        }
                        if (cp >= 0xD800 && cp <= 0xDBFF) {
                            if (lim - p < 6 || s.charAt(p) != '\\' || s.charAt(p + 1) != 'u') {
                                throw ProtoException.decodeError(
                                    "unpaired high surrogate escape at byte " + errByte(r, escStart));
                            }
                            int lo = JsonCharStrings.parseHex4(s, p + 2, lim);
                            if (lo < 0xDC00 || lo > 0xDFFF) {
                                throw ProtoException.decodeError(
                                    "unpaired high surrogate escape at byte " + errByte(r, escStart));
                            }
                            p += 6;
                        }
                    }
                    default -> throw ProtoException.decodeError(
                        "invalid escape sequence at byte " + errByte(r, escStart));
                }
            } else if (c >= 0xE000) {
                p++;
            } else if (c >= 0xD800 && c <= 0xDBFF) {
                if (p + 1 >= lim || !Character.isLowSurrogate(s.charAt(p + 1))) {
                    throw ProtoException.decodeError(
                        "unpaired UTF-16 surrogate in JSON string at byte " + errByte(r, p));
                }
                p += 2;
            } else if (c < 0x20) {
                throw ProtoException.decodeError(
                    "unescaped control character in JSON string at byte " + errByte(r, p));
            } else {
                throw ProtoException.decodeError(
                    "unpaired UTF-16 surrogate in JSON string at byte " + errByte(r, p));
            }
        }
        throw ProtoException.decodeError("unterminated JSON string at byte " + errByte(r, p));
    }

    static void skipTrueStr(JsonReader r) {
        String s = r.str;
        int p = r.pos;
        int lim = r.limit;
        if (lim - p < 4
            || s.charAt(p + 1) != 'r'
            || s.charAt(p + 2) != 'u'
            || s.charAt(p + 3) != 'e'
            || (lim - p > 4 && !JsonNumbers.isTokenDelimiter(s.charAt(p + 4)))) {
            throw ProtoException.decodeError("invalid JSON literal at byte " + errByte(r, p));
        }
        r.pos = p + 4;
    }

    static void skipFalseStr(JsonReader r) {
        String s = r.str;
        int p = r.pos;
        int lim = r.limit;
        if (lim - p < 5
            || s.charAt(p + 1) != 'a'
            || s.charAt(p + 2) != 'l'
            || s.charAt(p + 3) != 's'
            || s.charAt(p + 4) != 'e'
            || (lim - p > 5 && !JsonNumbers.isTokenDelimiter(s.charAt(p + 5)))) {
            throw ProtoException.decodeError("invalid JSON literal at byte " + errByte(r, p));
        }
        r.pos = p + 5;
    }

    static void skipNullStr(JsonReader r) {
        String s = r.str;
        int p = r.pos;
        int lim = r.limit;
        if (lim - p < 4
            || s.charAt(p + 1) != 'u'
            || s.charAt(p + 2) != 'l'
            || s.charAt(p + 3) != 'l'
            || (lim - p > 4 && !JsonNumbers.isTokenDelimiter(s.charAt(p + 4)))) {
            throw ProtoException.decodeError("invalid JSON literal at byte " + errByte(r, p));
        }
        r.pos = p + 4;
    }
}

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

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Package-private helper hosting {@link JsonWriter}'s String-mode ({@code char[]} and Latin-1
 * promotion) slow paths, UTF-8 transcoding fallbacks, and pretty-printing operations so
 * {@link JsonWriter}'s hot methods stay compact and well under C2's {@code FreqInlineSize} limit.
 *
 * @author Rawvoid
 */
final class JsonCharWriterOps {

    private static final char[] TRUE_CHARS = {'t', 'r', 'u', 'e'};
    private static final char[] FALSE_CHARS = {'f', 'a', 'l', 's', 'e'};
    private static final char[] NULL_CHARS = {'n', 'u', 'l', 'l'};
    private static final char[] QUOTED_NAN_CHARS = {'"', 'N', 'a', 'N', '"'};
    private static final char[] QUOTED_INFINITY_CHARS = {'"', 'I', 'n', 'f', 'i', 'n', 'i', 't', 'y', '"'};
    private static final char[] QUOTED_NEG_INFINITY_CHARS = {'"', '-', 'I', 'n', 'f', 'i', 'n', 'i', 't', 'y', '"'};
    private static final char[] INDENT_SPACES = new char[64];

    static {
        Arrays.fill(INDENT_SPACES, ' ');
    }

    private JsonCharWriterOps() {
    }

    static void writeNewlineAndIndentChar(JsonWriter w, int level) {
        long spaces = (long) level * 2L;
        w.ensureCharAsciiCapacityLong(1L + spaces);
        w.cbuf[w.pos++] = '\n';
        writeIndentSpacesChar(w, (int) spaces);
    }

    static void writeCommaNewlineAndIndentChar(JsonWriter w, int level) {
        long spaces = (long) level * 2L;
        w.ensureCharAsciiCapacityLong(2L + spaces);
        w.cbuf[w.pos++] = ',';
        w.cbuf[w.pos++] = '\n';
        writeIndentSpacesChar(w, (int) spaces);
    }

    private static void writeIndentSpacesChar(JsonWriter w, int remaining) {
        while (remaining > 0) {
            int chunk = Math.min(remaining, INDENT_SPACES.length);
            System.arraycopy(INDENT_SPACES, 0, w.cbuf, w.pos, chunk);
            w.pos += chunk;
            remaining -= chunk;
        }
    }

    static void writeRawAsciiFieldNameCharSlow(JsonWriter w, byte[] encodedKeyColon) {
        w.beforeFieldName();
        long needed = (long) encodedKeyColon.length + (w.prettyPrint ? 1L : 0L);
        w.ensureCharAsciiCapacityLong(needed);
        char[] dst = w.cbuf;
        int p = w.pos;
        for (int i = 0; i < encodedKeyColon.length; i++) {
            dst[p + i] = (char) encodedKeyColon[i];
        }
        p += encodedKeyColon.length;
        if (w.prettyPrint) {
            dst[p++] = ' ';
        }
        w.pos = p;
        w.setTopState(JsonWriter.STATE_OBJECT_VALUE);
    }

    /**
     * Handles {@link JsonWriter#writeRawFieldName(byte[])} when {@code stringTarget == true}.
     * Pure-ASCII keys stay in the active buffer mode; any non-ASCII UTF-8 key promotes to
     * {@code char[]} and decodes the UTF-8 bytes faithfully while enforcing UTF-8
     * {@code maxMessageSize}.
     */
    static void writeRawFieldNameString(JsonWriter w, byte[] encodedKeyColon) {
        boolean ascii = true;
        for (byte b : encodedKeyColon) {
            if (b < 0) {
                ascii = false;
                break;
            }
        }
        if (ascii) {
            if (w.cbuf != null) {
                w.writeRawAsciiFieldNameChar(encodedKeyColon);
            } else {
                w.writeRawFieldNameCore(encodedKeyColon);
            }
            return;
        }

        w.beforeFieldName();
        long utf8Needed = (long) encodedKeyColon.length + (w.prettyPrint ? 1L : 0L);
        if (w.cbuf == null) {
            if (utf8Needed > (long) (w.latin1MaxPos - w.pos)) {
                throw ProtoException.limitExceeded(
                    "JSON output exceeds max size " + w.maxMessageSize + " at byte " + w.utf8Size());
            }
            String decoded = new String(encodedKeyColon, StandardCharsets.UTF_8);
            int charLen = decoded.length();
            int totalChars = charLen + (w.prettyPrint ? 1 : 0);
            w.promoteToCharBuffer(totalChars);
            decoded.getChars(0, charLen, w.cbuf, w.pos);
            w.pos += charLen;
            if (w.prettyPrint) {
                w.cbuf[w.pos++] = ' ';
            }
            w.utf8ExtraBytes += encodedKeyColon.length - charLen;
            w.utf8CountedUpTo = w.pos;
            w.setTopState(JsonWriter.STATE_OBJECT_VALUE);
            return;
        }

        w.syncUtf8Count();
        long currentUtf8 = (long) w.pos + w.utf8ExtraBytes;
        if (utf8Needed > (long) w.maxMessageSize - currentUtf8) {
            throw ProtoException.limitExceeded(
                "JSON output exceeds max size " + w.maxMessageSize + " at byte " + currentUtf8);
        }
        String decoded = new String(encodedKeyColon, StandardCharsets.UTF_8);
        int charLen = decoded.length();
        int totalChars = charLen + (w.prettyPrint ? 1 : 0);
        w.ensureCharBufferCapacity(totalChars);
        decoded.getChars(0, charLen, w.cbuf, w.pos);
        w.pos += charLen;
        if (w.prettyPrint) {
            w.cbuf[w.pos++] = ' ';
        }
        w.utf8ExtraBytes += encodedKeyColon.length - charLen;
        w.utf8CountedUpTo = w.pos;
        w.setTopState(JsonWriter.STATE_OBJECT_VALUE);
    }

    static void writeFieldNameInt32Char(JsonWriter w, int key) {
        w.beforeFieldName();
        int len = JsonNumbers.int32Length(key);
        w.ensureCharAsciiCapacity(len + (w.prettyPrint ? 4 : 3));
        char[] dst = w.cbuf;
        int p = w.pos;
        dst[p++] = '"';
        p = JsonNumbers.writeInt32WithLength(key, len, dst, p);
        dst[p++] = '"';
        dst[p++] = ':';
        if (w.prettyPrint) {
            dst[p++] = ' ';
        }
        w.pos = p;
        w.setTopState(JsonWriter.STATE_OBJECT_VALUE);
    }

    static void writeFieldNameUInt32Char(JsonWriter w, int key) {
        w.beforeFieldName();
        int len = JsonNumbers.uint32Length(key);
        w.ensureCharAsciiCapacity(len + (w.prettyPrint ? 4 : 3));
        char[] dst = w.cbuf;
        int p = w.pos;
        dst[p++] = '"';
        p = JsonNumbers.writeUInt32WithLength(key, len, dst, p);
        dst[p++] = '"';
        dst[p++] = ':';
        if (w.prettyPrint) {
            dst[p++] = ' ';
        }
        w.pos = p;
        w.setTopState(JsonWriter.STATE_OBJECT_VALUE);
    }

    static void writeFieldNameInt64Char(JsonWriter w, long key) {
        w.beforeFieldName();
        int len = JsonNumbers.int64Length(key);
        w.ensureCharAsciiCapacity(len + (w.prettyPrint ? 4 : 3));
        char[] dst = w.cbuf;
        int p = w.pos;
        dst[p++] = '"';
        p = JsonNumbers.writeInt64WithLength(key, len, dst, p);
        dst[p++] = '"';
        dst[p++] = ':';
        if (w.prettyPrint) {
            dst[p++] = ' ';
        }
        w.pos = p;
        w.setTopState(JsonWriter.STATE_OBJECT_VALUE);
    }

    static void writeFieldNameUInt64Char(JsonWriter w, long key) {
        w.beforeFieldName();
        int len = JsonNumbers.uint64Length(key);
        w.ensureCharAsciiCapacity(len + (w.prettyPrint ? 4 : 3));
        char[] dst = w.cbuf;
        int p = w.pos;
        dst[p++] = '"';
        p = JsonNumbers.writeUInt64WithLength(key, len, dst, p);
        dst[p++] = '"';
        dst[p++] = ':';
        if (w.prettyPrint) {
            dst[p++] = ' ';
        }
        w.pos = p;
        w.setTopState(JsonWriter.STATE_OBJECT_VALUE);
    }

    static void writeInt32CharSlow(JsonWriter w, int value) {
        int len = JsonNumbers.int32Length(value);
        w.beforeScalarValueWithCharAsciiCapacity(len);
        w.pos = JsonNumbers.writeInt32WithLength(value, len, w.cbuf, w.pos);
        w.finishValue();
    }

    static void writeUInt32CharSlow(JsonWriter w, int value) {
        int len = JsonNumbers.uint32Length(value);
        w.beforeScalarValueWithCharAsciiCapacity(len);
        w.pos = JsonNumbers.writeUInt32WithLength(value, len, w.cbuf, w.pos);
        w.finishValue();
    }

    static void writeInt64CharSlow(JsonWriter w, long value) {
        int len = JsonNumbers.int64Length(value);
        w.beforeScalarValueWithCharAsciiCapacity(len + 2);
        char[] dst = w.cbuf;
        int p = w.pos;
        dst[p++] = '"';
        p = JsonNumbers.writeInt64WithLength(value, len, dst, p);
        dst[p++] = '"';
        w.pos = p;
        w.finishValue();
    }

    static void writeUInt64CharSlow(JsonWriter w, long value) {
        int len = JsonNumbers.uint64Length(value);
        w.beforeScalarValueWithCharAsciiCapacity(len + 2);
        char[] dst = w.cbuf;
        int p = w.pos;
        dst[p++] = '"';
        p = JsonNumbers.writeUInt64WithLength(value, len, dst, p);
        dst[p++] = '"';
        w.pos = p;
        w.finishValue();
    }

    static void writeFloatCharSlow(JsonWriter w, float value) {
        if (!Float.isFinite(value)) {
            w.beforeScalarValue();
            if (Float.isNaN(value)) {
                writeAsciiChars(w, QUOTED_NAN_CHARS);
            } else if (value == Float.POSITIVE_INFINITY) {
                writeAsciiChars(w, QUOTED_INFINITY_CHARS);
            } else {
                writeAsciiChars(w, QUOTED_NEG_INFINITY_CHARS);
            }
            w.finishValue();
            return;
        }
        byte[] ns = w.numScratch();
        int len = JsonDoubles.writeFloat(value, ns, 0);
        w.beforeScalarValueWithCharAsciiCapacity(len);
        char[] dst = w.cbuf;
        int p = w.pos;
        for (int i = 0; i < len; i++) {
            dst[p + i] = (char) ns[i];
        }
        w.pos = p + len;
        w.finishValue();
    }

    static void writeDoubleCharSlow(JsonWriter w, double value) {
        if (!Double.isFinite(value)) {
            w.beforeScalarValue();
            if (Double.isNaN(value)) {
                writeAsciiChars(w, QUOTED_NAN_CHARS);
            } else if (value == Double.POSITIVE_INFINITY) {
                writeAsciiChars(w, QUOTED_INFINITY_CHARS);
            } else {
                writeAsciiChars(w, QUOTED_NEG_INFINITY_CHARS);
            }
            w.finishValue();
            return;
        }
        byte[] ns = w.numScratch();
        int len = JsonDoubles.writeDouble(value, ns, 0);
        w.beforeScalarValueWithCharAsciiCapacity(len);
        char[] dst = w.cbuf;
        int p = w.pos;
        for (int i = 0; i < len; i++) {
            dst[p + i] = (char) ns[i];
        }
        w.pos = p + len;
        w.finishValue();
    }

    static void writeBoolCharSlow(JsonWriter w, boolean value) {
        w.beforeScalarValue();
        writeAsciiChars(w, value ? TRUE_CHARS : FALSE_CHARS);
        w.finishValue();
    }

    static void writeNullChar(JsonWriter w) {
        w.beforeScalarValue();
        writeAsciiChars(w, NULL_CHARS);
        w.finishValue();
    }

    static void writeRawQuotedAsciiChar(JsonWriter w, byte[] quotedBytes) {
        w.beforeScalarValue();
        w.ensureCharAsciiCapacity(quotedBytes.length);
        char[] dst = w.cbuf;
        int p = w.pos;
        for (int i = 0; i < quotedBytes.length; i++) {
            dst[p + i] = (char) quotedBytes[i];
        }
        w.pos = p + quotedBytes.length;
        w.finishValue();
    }

    static void writeBytesChar(JsonWriter w, byte[] value, int offset, int length) {
        w.beforeScalarValue();
        long encodedLen = JsonBase64.encodedLength(length) + 2L;
        w.ensureCharAsciiCapacityLong(encodedLen);
        w.cbuf[w.pos++] = '"';
        w.pos = JsonBase64.encode(value, offset, length, w.cbuf, w.pos);
        w.cbuf[w.pos++] = '"';
        w.finishValue();
    }

    static void writeBytesChar(JsonWriter w, ByteBuffer value) {
        w.beforeScalarValue();
        long encodedLen = JsonBase64.encodedLength(value.remaining()) + 2L;
        w.ensureCharAsciiCapacityLong(encodedLen);
        w.cbuf[w.pos++] = '"';
        w.pos = JsonBase64.encode(value, w.cbuf, w.pos);
        w.cbuf[w.pos++] = '"';
        w.finishValue();
    }

    private static void writeAsciiChars(JsonWriter w, char[] chars) {
        w.ensureCharAsciiCapacity(chars.length);
        System.arraycopy(chars, 0, w.cbuf, w.pos, chars.length);
        w.pos += chars.length;
    }

    /**
     * Continues writing a quoted string in String Latin-1 mode starting at index {@code i} (opening
     * quote and ASCII prefix {@code [0..i)} already written into {@code w.buf}, {@code w.pos}
     * pointing immediately after that prefix). Latin-1 characters ({@code 0x80..0xFF}) stay in
     * {@code w.buf} with exact UTF-8 byte accounting; the first character {@code > 0xFF} triggers
     * one-time promotion to {@code w.cbuf} and continues in {@link #writeQuotedStringSlowChar}.
     */
    static void writeQuotedStringLatin1OrPromote(JsonWriter w, String s, int i, int suffixLen) {
        int len = s.length();
        while (i < len) {
            int chunkLen = Math.min(256, len - i);
            int chunkEnd = i + chunkLen;
            // Worst-case in Latin-1 loop before breaking on esc=='u' or >0xFF is 2 UTF-8 bytes/char.
            int budget = chunkLen * 2 + suffixLen;
            if (budget > w.latin1MaxPos - w.pos) {
                break;
            }
            w.ensureCapacity(budget);
            byte[] dst = w.buf;
            int dp = w.pos;
            int extra = 0;
            while (i < chunkEnd) {
                char c = s.charAt(i++);
                if (((char) (c - 0x20) < 0x60) && c != '"' && c != '\\') {
                    dst[dp++] = (byte) c;
                } else if (c < 128) {
                    byte esc = JsonStrings.ESCAPE_TABLE[c];
                    if (esc == 'u') {
                        w.pos = dp;
                        w.addLatin1ExtraBytes(extra);
                        w.ensureCapacity(6);
                        dst = w.buf;
                        dp = w.pos;
                        dst[dp++] = '\\';
                        dst[dp++] = 'u';
                        dst[dp++] = '0';
                        dst[dp++] = '0';
                        dst[dp++] = JsonStrings.HEX_DIGITS[(c >>> 4) & 0x0F];
                        dst[dp++] = JsonStrings.HEX_DIGITS[c & 0x0F];
                        w.pos = dp;
                        extra = 0;
                        break;
                    }
                    dst[dp++] = '\\';
                    dst[dp++] = esc;
                } else if (c <= 0xFF) {
                    dst[dp++] = (byte) c;
                    extra += 1;
                } else {
                    // First char > 0xFF: commit Latin-1 progress, promote to char[], hand off at i - 1.
                    w.pos = dp;
                    w.utf8ExtraBytes += extra;
                    w.latin1MaxPos -= extra;
                    w.promoteToCharBuffer((len - (i - 1)) + suffixLen);
                    writeQuotedStringSlowChar(w, s, i - 1, suffixLen);
                    return;
                }
            }
            w.pos = dp;
            w.addLatin1ExtraBytes(extra);
        }

        // Exact per-character fallback when approaching maxMessageSize in Latin-1 mode.
        while (i < len) {
            char c = s.charAt(i++);
            if (((char) (c - 0x20) < 0x60) && c != '"' && c != '\\') {
                w.ensureCapacity(1);
                w.buf[w.pos++] = (byte) c;
            } else if (c < 128) {
                byte esc = JsonStrings.ESCAPE_TABLE[c];
                if (esc == 'u') {
                    w.ensureCapacity(6);
                    byte[] dst = w.buf;
                    int dp = w.pos;
                    dst[dp++] = '\\';
                    dst[dp++] = 'u';
                    dst[dp++] = '0';
                    dst[dp++] = '0';
                    dst[dp++] = JsonStrings.HEX_DIGITS[(c >>> 4) & 0x0F];
                    dst[dp++] = JsonStrings.HEX_DIGITS[c & 0x0F];
                    w.pos = dp;
                } else {
                    w.ensureCapacity(2);
                    byte[] dst = w.buf;
                    int dp = w.pos;
                    dst[dp++] = '\\';
                    dst[dp++] = esc;
                    w.pos = dp;
                }
            } else if (c <= 0xFF) {
                // One Latin-1 byte in buf, 2 UTF-8 bytes against maxMessageSize.
                if (2 > w.latin1MaxPos - w.pos) {
                    throw ProtoException.limitExceeded(
                        "JSON output exceeds max size " + w.maxMessageSize + " at byte " + w.utf8Size());
                }
                w.ensureCapacity(1);
                w.buf[w.pos++] = (byte) c;
                w.addLatin1ExtraBytes(1);
            } else {
                w.promoteToCharBuffer((len - (i - 1)) + suffixLen);
                writeQuotedStringSlowChar(w, s, i - 1, suffixLen);
                return;
            }
        }

        w.ensureCapacity(suffixLen);
        byte[] dst = w.buf;
        int dp = w.pos;
        dst[dp++] = '"';
        if (suffixLen > 1) {
            dst[dp++] = ':';
            if (suffixLen == 3) {
                dst[dp++] = ' ';
            }
        }
        w.pos = dp;
    }

    static void writeStringCharSlow(JsonWriter w, String value) {
        w.beforeScalarValue();
        writeQuotedStringChar(w, value, 1);
        w.finishValue();
    }

    static void writeQuotedStringChar(JsonWriter w, String s, int suffixLen) {
        int len = s.length();
        long overhead = 1L + suffixLen;
        // Fast safe-limit path: when total worst-case UTF-8 bytes (3 per char) fit maxMessageSize.
        if (w.pos <= w.safeCharLimit && (long) len + overhead <= (long) (w.safeCharLimit - w.pos)) {
            w.ensureCharBufferCapacity((int) (len + overhead));
            char[] dst = w.cbuf;
            int p = w.pos;
            dst[p++] = '"';
            if (len > 0) {
                if (len < 24) {
                    int i = 0;
                    while (i < len) {
                        char c = s.charAt(i);
                        if ((char) (c - 0x20) < 0xD7E0 && c != '"' && c != '\\') {
                            dst[p++] = c;
                            i++;
                        } else {
                            break;
                        }
                    }
                    if (i != len) {
                        w.pos = p;
                        writeQuotedStringSlowChar(w, s, i, suffixLen);
                        return;
                    }
                } else {
                    s.getChars(0, len, dst, p);
                    if (JsonCharStrings.validatePlainJsonChars(dst, p, p + len) < 0) {
                        w.pos = p;
                        writeQuotedStringSlowChar(w, s, 0, suffixLen);
                        return;
                    }
                    p += len;
                }
            }
            dst[p++] = '"';
            if (suffixLen > 1) {
                dst[p++] = ':';
                if (suffixLen == 3) {
                    dst[p++] = ' ';
                }
            }
            w.pos = p;
            return;
        }

        writeQuotedStringCharExactSlow(w, s, len, suffixLen);
    }

    private static void writeQuotedStringCharExactSlow(JsonWriter w, String s, int len, int suffixLen) {
        // Exact UTF-8 byte budget path (tight maxMessageSize or very large message).
        long overhead = 1L + suffixLen;
        w.syncUtf8Count();
        long curUtf8 = (long) w.pos + w.utf8ExtraBytes;
        if (overhead > (long) w.maxMessageSize - curUtf8
            || (long) len > (long) w.maxMessageSize - curUtf8 - overhead) {
            throw ProtoException.limitExceeded(
                "JSON output exceeds max size " + w.maxMessageSize + " at byte " + curUtf8);
        }
        w.ensureCharBufferCapacity(1);
        w.cbuf[w.pos++] = '"';
        w.utf8CountedUpTo = w.pos;
        writeQuotedStringSlowChar(w, s, 0, suffixLen);
    }

    /**
     * Escapes and validates UTF-16 surrogates from {@code s[i..len)} into {@code w.cbuf} and
     * appends the closing quote (plus {@code ':'} / {@code ": "} per {@code suffixLen}).
     * Enforces exact UTF-8 byte {@code maxMessageSize} when outside {@code safeCharLimit}.
     */
    static void writeQuotedStringSlowChar(JsonWriter w, String s, int i, int suffixLen) {
        int len = s.length();
        // Fast chunked path when safely within safeCharLimit (worst-case 3 UTF-8 bytes/char).
        fastChunk:
        while (i < len) {
            int chunkLen = Math.min(256, len - i);
            int chunkEnd = i + chunkLen;
            // Worst-case chars for chunk without Unicode u00XX escapes: 2 chars/input char + 1 for straddling surrogate.
            int charBudget = chunkLen * 2 + 1 + suffixLen;
            if (w.pos > w.safeCharLimit || charBudget > w.safeCharLimit - w.pos) {
                break;
            }
            w.ensureCharBufferCapacity(charBudget);
            char[] dst = w.cbuf;
            int dp = w.pos;
            while (i < chunkEnd) {
                char c = s.charAt(i++);
                if ((char) (c - 0x20) < 0xD7E0 && c != '"' && c != '\\') {
                    dst[dp++] = c;
                } else if (c < 128) {
                    byte esc = JsonStrings.ESCAPE_TABLE[c];
                    if (esc == 'u') {
                        w.pos = dp;
                        if (w.pos > w.safeCharLimit || 6 > w.safeCharLimit - w.pos) {
                            i--;
                            break fastChunk;
                        }
                        w.ensureCharBufferCapacity(6);
                        dst = w.cbuf;
                        dp = w.pos;
                        dst[dp++] = '\\';
                        dst[dp++] = 'u';
                        dst[dp++] = '0';
                        dst[dp++] = '0';
                        dst[dp++] = (char) JsonStrings.HEX_DIGITS[(c >>> 4) & 0x0F];
                        dst[dp++] = (char) JsonStrings.HEX_DIGITS[c & 0x0F];
                        w.pos = dp;
                        break;
                    }
                    dst[dp++] = '\\';
                    dst[dp++] = (char) esc;
                } else if (c >= 0xE000) {
                    dst[dp++] = c;
                } else {
                    if (Character.isHighSurrogate(c)
                        && i < len
                        && Character.isLowSurrogate(s.charAt(i))) {
                        dst[dp++] = c;
                        dst[dp++] = s.charAt(i++);
                    } else {
                        throw ProtoException.encodeError(
                            "unpaired UTF-16 surrogate in string at char " + (i - 1));
                    }
                }
            }
            w.pos = dp;
        }

        // Exact per-character UTF-8 byte budget fallback when approaching maxMessageSize.
        if (i < len) {
            w.syncUtf8Count();
            while (i < len) {
                char c = s.charAt(i++);
                long curUtf8 = (long) w.pos + w.utf8ExtraBytes;
                if (((char) (c - 0x20) < 0x60) && c != '"' && c != '\\') {
                    checkExactUtf8Room(w, curUtf8, 1);
                    w.ensureCharBufferCapacity(1);
                    w.cbuf[w.pos++] = c;
                    w.utf8CountedUpTo = w.pos;
                } else if (c < 128) {
                    byte esc = JsonStrings.ESCAPE_TABLE[c];
                    if (esc == 'u') {
                        checkExactUtf8Room(w, curUtf8, 6);
                        w.ensureCharBufferCapacity(6);
                        char[] dst = w.cbuf;
                        int dp = w.pos;
                        dst[dp++] = '\\';
                        dst[dp++] = 'u';
                        dst[dp++] = '0';
                        dst[dp++] = '0';
                        dst[dp++] = (char) JsonStrings.HEX_DIGITS[(c >>> 4) & 0x0F];
                        dst[dp++] = (char) JsonStrings.HEX_DIGITS[c & 0x0F];
                        w.pos = dp;
                        w.utf8CountedUpTo = dp;
                    } else {
                        checkExactUtf8Room(w, curUtf8, 2);
                        w.ensureCharBufferCapacity(2);
                        char[] dst = w.cbuf;
                        int dp = w.pos;
                        dst[dp++] = '\\';
                        dst[dp++] = (char) esc;
                        w.pos = dp;
                        w.utf8CountedUpTo = dp;
                    }
                } else if (c < 0x800) {
                    checkExactUtf8Room(w, curUtf8, 2);
                    w.ensureCharBufferCapacity(1);
                    w.cbuf[w.pos++] = c;
                    w.utf8ExtraBytes += 1;
                    w.utf8CountedUpTo = w.pos;
                } else if (Character.isSurrogate(c)) {
                    if (Character.isHighSurrogate(c)
                        && i < len
                        && Character.isLowSurrogate(s.charAt(i))) {
                        char lo = s.charAt(i++);
                        checkExactUtf8Room(w, curUtf8, 4);
                        w.ensureCharBufferCapacity(2);
                        char[] dst = w.cbuf;
                        dst[w.pos++] = c;
                        dst[w.pos++] = lo;
                        w.utf8ExtraBytes += 2;
                        w.utf8CountedUpTo = w.pos;
                    } else {
                        throw ProtoException.encodeError(
                            "unpaired UTF-16 surrogate in string at char " + (i - 1));
                    }
                } else {
                    checkExactUtf8Room(w, curUtf8, 3);
                    w.ensureCharBufferCapacity(1);
                    w.cbuf[w.pos++] = c;
                    w.utf8ExtraBytes += 2;
                    w.utf8CountedUpTo = w.pos;
                }
            }
        }

        w.ensureCharAsciiCapacity(suffixLen);
        char[] dst = w.cbuf;
        int dp = w.pos;
        dst[dp++] = '"';
        if (suffixLen > 1) {
            dst[dp++] = ':';
            if (suffixLen == 3) {
                dst[dp++] = ' ';
            }
        }
        w.pos = dp;
    }

    private static void checkExactUtf8Room(JsonWriter w, long curUtf8, int neededUtf8) {
        if (neededUtf8 > (long) w.maxMessageSize - curUtf8) {
            throw ProtoException.limitExceeded(
                "JSON output exceeds max size " + w.maxMessageSize + " at byte " + curUtf8);
        }
    }

    static byte[] toUtf8BytesString(JsonWriter w) {
        int len = w.pos;
        if (len == 0) {
            return JsonStrings.EMPTY_BYTES;
        }
        if (w.cbuf == null) {
            if (w.utf8ExtraBytes == 0) {
                return Arrays.copyOf(w.buf, len);
            }
            return JsonCharStrings.encodeLatin1ToUtf8(w.buf, len, w.utf8ExtraBytes);
        }
        w.syncUtf8Count();
        return JsonCharStrings.encodeCharsToUtf8(w.cbuf, len, len + w.utf8ExtraBytes);
    }

    static void writeToString(JsonWriter w, OutputStream out) throws IOException {
        int len = w.pos;
        if (len == 0) {
            return;
        }
        if (w.cbuf == null && w.utf8ExtraBytes == 0) {
            out.write(w.buf, 0, len);
            return;
        }
        byte[] utf8 = toUtf8BytesString(w);
        out.write(utf8, 0, utf8.length);
    }
}

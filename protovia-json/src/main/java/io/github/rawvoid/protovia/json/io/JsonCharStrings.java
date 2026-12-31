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

import java.util.Arrays;

/**
 * Package-private UTF-16 character validation, UTF-8 byte-length accounting, and transcoding
 * helpers shared by {@link JsonWriter} String mode and {@link JsonReader} String mode.
 *
 * @author Rawvoid
 */
final class JsonCharStrings {

    static final int VALIDATION_CHUNK_SIZE = 512;

    /**
     * Plain-JSON lookup table for ASCII code points {@code 0x00..0x7F}:
     * {@code 0} means safe unescaped JSON text; {@code -1} means escaping is required.
     */
    private static final byte[] PLAIN_ASCII = new byte[128];

    static {
        Arrays.fill(PLAIN_ASCII, 0, 0x20, (byte) -1);
        PLAIN_ASCII['"'] = -1;
        PLAIN_ASCII['\\'] = -1;
    }

    private JsonCharStrings() {
    }

    /**
     * Single-pass validator over {@code a[start..end)} verifying that every character is safe
     * unescaped JSON text ({@code >= 0x20}, not {@code '"'}, not {@code '\\'}) and that all
     * UTF-16 surrogates are validly paired.
     *
     * @return non-negative if completely valid and escape-free, or negative ({@code < 0}) if any
     *     character requires escaping or any surrogate is unpaired
     */
    static int validatePlainJsonChars(char[] a, int start, int end) {
        byte[] plain = PLAIN_ASCII;
        int i = start;
        int limit4 = end - 3;
        while (i < limit4) {
            int c0 = a[i];
            int c1 = a[i + 1];
            int c2 = a[i + 2];
            int c3 = a[i + 3];
            int or4 = c0 | c1 | c2 | c3;
            if (or4 < 0x80) {
                if ((plain[c0] | plain[c1] | plain[c2] | plain[c3]) < 0) {
                    return -1;
                }
                i += 4;
            } else if (((c0 - 0x80) | (c1 - 0x80) | (c2 - 0x80) | (c3 - 0x80)
                | (0xD7FF - c0) | (0xD7FF - c1) | (0xD7FF - c2) | (0xD7FF - c3)) >= 0) {
                // Fast-path 4 non-ASCII BMP chars in [0x80..0xD7FF] (guaranteed non-surrogate).
                i += 4;
            } else if (c0 < 0x80) {
                if (plain[c0] < 0) {
                    return -1;
                }
                i++;
            } else if ((c0 & 0xF800) != 0xD800) {
                i++;
            } else if (c0 < 0xDC00 && (c1 & 0xFC00) == 0xDC00) {
                i += 2;
            } else {
                return -1;
            }
        }
        return i < end ? validatePlainJsonCharsTail(a, i, end) : 0;
    }

    private static int validatePlainJsonCharsTail(char[] a, int i, int end) {
        byte[] plain = PLAIN_ASCII;
        while (i < end) {
            int c = a[i];
            if (c < 0x80) {
                if (plain[c] < 0) {
                    return -1;
                }
                i++;
            } else if ((c & 0xF800) != 0xD800) {
                i++;
            } else if (c < 0xDC00 && i + 1 < end && (a[i + 1] & 0xFC00) == 0xDC00) {
                i += 2;
            } else {
                return -1;
            }
        }
        return 0;
    }

    /**
     * Single-pass validator directly over {@link String} {@code s} verifying that every character
     * is safe unescaped JSON text ({@code >= 0x20}, not {@code '"'}, not {@code '\\'}) and that
     * all UTF-16 surrogates are validly paired, while detecting whether any character exceeds
     * {@code 0xFF}.
     *
     * @return {@code -1} if any character requires escaping or any surrogate is unpaired;
     *     {@code 0} if completely valid plain Latin-1 ({@code <= 0xFF}); or {@code 1} if
     *     completely valid and contains at least one non-Latin-1 ({@code > 0xFF}) character
     */
    static int validatePlainJsonChars(String s) {
        byte[] plain = PLAIN_ASCII;
        int len = s.length();
        int orNonAscii = 0;
        int i = 0;
        int limit4 = len - 3;
        while (i < limit4) {
            int c0 = s.charAt(i);
            int c1 = s.charAt(i + 1);
            int c2 = s.charAt(i + 2);
            int c3 = s.charAt(i + 3);
            if ((c0 | c1 | c2 | c3) < 0x80) {
                if ((plain[c0] | plain[c1] | plain[c2] | plain[c3]) < 0) {
                    return -1;
                }
                i += 4;
            } else if (c0 < 0x80) {
                if (plain[c0] < 0) {
                    return -1;
                }
                i++;
            } else if ((c0 & 0xF800) != 0xD800) {
                orNonAscii |= c0;
                i++;
            } else if (c0 < 0xDC00 && (c1 & 0xFC00) == 0xDC00) {
                orNonAscii |= c0;
                i += 2;
            } else {
                return -1;
            }
        }
        return i < len
            ? validatePlainJsonCharsTail(s, i, len, orNonAscii)
            : (orNonAscii > 0xFF ? 1 : 0);
    }

    private static int validatePlainJsonCharsTail(String s, int i, int len, int orNonAscii) {
        byte[] plain = PLAIN_ASCII;
        while (i < len) {
            int c = s.charAt(i);
            if (c < 0x80) {
                if (plain[c] < 0) {
                    return -1;
                }
                i++;
            } else if ((c & 0xF800) != 0xD800) {
                orNonAscii |= c;
                i++;
            } else if (c < 0xDC00 && i + 1 < len && (s.charAt(i + 1) & 0xFC00) == 0xDC00) {
                orNonAscii |= c;
                i += 2;
            } else {
                return -1;
            }
        }
        return orNonAscii > 0xFF ? 1 : 0;
    }

    /**
     * Returns the index of the first character {@code > 0xFF} in {@code s}, or {@code -1} if all
     * characters are Latin-1.
     */
    static int indexOfNonLatin1(String s) {
        int len = s.length();
        for (int i = 0; i < len; i++) {
            if (s.charAt(i) > 0xFF) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Branchless single-pass validator over {@code a[start..end)} assuming {@code '"'} is absent
     * (e.g. after {@link String#indexOf(int, int)}), verifying that every character is
     * {@code >= 0x20}, not {@code '\\'}, and that all UTF-16 surrogates are validly paired.
     *
     * @return non-negative if completely valid and escape-free, or negative ({@code < 0}) if any
     *     character is {@code < 0x20}, {@code '\\'}, or an unpaired surrogate
     */
    static int validateNoBackslashCtrlSurrogate(char[] a, int start, int end) {
        if (start >= end) {
            return 0;
        }
        int first = a[start];
        int last = a[end - 1];
        int bad = (first - 0x20)
            | ((first ^ '\\') - 1)
            | (((first & 0xFC00) ^ 0xDC00) - 1)
            | (((last & 0xFC00) ^ 0xD800) - 1);
        for (int i = start + 1; i < end; i++) {
            int c = a[i];
            int prev = a[i - 1];
            int surMismatch = (((prev & 0xFC00) ^ 0xD800) - 1)
                ^ (((c & 0xFC00) ^ 0xDC00) - 1);
            bad |= (c - 0x20) | ((c ^ '\\') - 1) | surMismatch;
        }
        return bad;
    }

    /**
     * Enforces {@code maxMessageSize} in UTF-8 bytes over {@code json} without allocating a
     * {@code byte[]}. Does not throw {@code DECODE_ERROR} on lone surrogates (counting them
     * conservatively as 3 bytes so {@link ProtoException.Kind} never drifts across
     * {@code maxMessageSize} settings; lone surrogates are rejected per-token on read/skip).
     */
    static void checkUtf8ByteLimit(String json, int maxMessageSize) {
        int len = json.length();
        long utf8Len = 0L;
        int i = 0;
        while (i < len) {
            while (i <= len - 4
                && ((json.charAt(i)
                    | json.charAt(i + 1)
                    | json.charAt(i + 2)
                    | json.charAt(i + 3)) & 0xFF80) == 0) {
                i += 4;
                utf8Len += 4L;
            }
            if (utf8Len > maxMessageSize) {
                throw ProtoException.limitExceeded("JSON input exceeds max size " + maxMessageSize);
            }
            if (i >= len) {
                break;
            }
            char c = json.charAt(i);
            if (c < 0x80) {
                utf8Len += 1L;
            } else if (c < 0x800) {
                utf8Len += 2L;
            } else if (Character.isHighSurrogate(c)
                && i + 1 < len
                && Character.isLowSurrogate(json.charAt(i + 1))) {
                utf8Len += 4L;
                i++;
            } else {
                // BMP >= 0x800 (3 bytes) or unpaired surrogate (conservative 3 bytes).
                utf8Len += 3L;
            }
            if (utf8Len > maxMessageSize) {
                throw ProtoException.limitExceeded("JSON input exceeds max size " + maxMessageSize);
            }
            i++;
        }
    }

    /**
     * Returns the exact number of UTF-8 bytes exceeding {@code end - start} for validated UTF-16
     * characters in {@code a[start..end)}. Each surrogate {@code char} contributes {@code +1}
     * (so a valid surrogate pair of 2 chars contributes {@code +2} → 4 UTF-8 bytes total).
     */
    static long countUtf8ExtraBytes(char[] a, int start, int end) {
        long extra = 0L;
        for (int i = start; i < end; i++) {
            char c = a[i];
            if (c >= 0x80) {
                extra += (c < 0x800 || (c >= 0xD800 && c <= 0xDFFF)) ? 1L : 2L;
            }
        }
        return extra;
    }

    /**
     * Returns the exact number of UTF-8 bytes exceeding {@code end - start} for validated UTF-16
     * characters in {@code cs[start..end)}.
     */
    static long countUtf8ExtraBytes(CharSequence cs, int start, int end) {
        long extra = 0L;
        for (int i = start; i < end; i++) {
            char c = cs.charAt(i);
            if (c >= 0x80) {
                extra += (c < 0x800 || (c >= 0xD800 && c <= 0xDFFF)) ? 1L : 2L;
            }
        }
        return extra;
    }

    /**
     * Cold-path helper computing the UTF-8 byte offset corresponding to {@code charPos} in
     * {@code s}, used solely when constructing {@link ProtoException} error messages.
     */
    static long utf8ByteOffset(String s, int charPos) {
        int end = Math.min(Math.max(charPos, 0), s.length());
        long bytes = 0L;
        for (int i = 0; i < end; i++) {
            char c = s.charAt(i);
            if (c < 0x80) {
                bytes += 1L;
            } else if (c < 0x800) {
                bytes += 2L;
            } else if (Character.isHighSurrogate(c)
                && i + 1 < end
                && Character.isLowSurrogate(s.charAt(i + 1))) {
                bytes += 4L;
                i++;
            } else {
                bytes += 3L;
            }
        }
        return bytes;
    }

    /**
     * Parses four hex digits of a JSON {@code \\uXXXX} escape sequence directly from {@code s}
     * starting at {@code pos}, guarding against non-ASCII code units ({@code >= 128}).
     */
    static int parseHex4(String s, int pos, int limit) {
        if (limit - pos < 4) {
            throw ProtoException.decodeError(
                "truncated \\u escape sequence at byte " + utf8ByteOffset(s, pos));
        }
        char c0 = s.charAt(pos);
        char c1 = s.charAt(pos + 1);
        char c2 = s.charAt(pos + 2);
        char c3 = s.charAt(pos + 3);
        if ((c0 | c1 | c2 | c3) >= 128) {
            throw ProtoException.decodeError(
                "invalid hex digit in \\u escape sequence at byte " + utf8ByteOffset(s, pos));
        }
        int d0 = JsonStrings.hexValue(c0);
        int d1 = JsonStrings.hexValue(c1);
        int d2 = JsonStrings.hexValue(c2);
        int d3 = JsonStrings.hexValue(c3);
        if ((d0 | d1 | d2 | d3) < 0) {
            throw ProtoException.decodeError(
                "invalid hex digit in \\u escape sequence at byte " + utf8ByteOffset(s, pos));
        }
        return (d0 << 12) | (d1 << 8) | (d2 << 4) | d3;
    }

    /**
     * Encodes ISO-8859-1 bytes {@code latin1[0..len)} (with known {@code utf8ExtraBytes} count of
     * bytes {@code >= 0x80}) to exact RFC 3629 UTF-8 bytes.
     */
    static byte[] encodeLatin1ToUtf8(byte[] latin1, int len, int utf8ExtraBytes) {
        byte[] out = new byte[len + utf8ExtraBytes];
        int p = 0;
        for (int i = 0; i < len; i++) {
            int c = latin1[i] & 0xFF;
            if (c < 0x80) {
                out[p++] = (byte) c;
            } else {
                out[p++] = (byte) (0xC0 | (c >>> 6));
                out[p++] = (byte) (0x80 | (c & 0x3F));
            }
        }
        return out;
    }

    /**
     * Encodes validated UTF-16 chars {@code chars[0..len)} to exact RFC 3629 UTF-8 bytes.
     */
    static byte[] encodeCharsToUtf8(char[] chars, int len, int utf8TotalBytes) {
        byte[] out = new byte[utf8TotalBytes];
        encodeCharArrayIntoUtf8(chars, len, out, 0);
        return out;
    }

    /**
     * Encodes validated UTF-16 chars from {@code sb} followed by {@code cbuf[0..cpos)} to exact
     * RFC 3629 UTF-8 bytes. Note that surrogate pairs are never split across {@code sb} and
     * {@code cbuf} because every surrogate pair is written atomically.
     */
    static byte[] encodeCharsToUtf8(StringBuilder sb, char[] cbuf, int cpos, int utf8TotalBytes) {
        byte[] out = new byte[utf8TotalBytes];
        int p = 0;
        int sbLen = sb.length();
        for (int i = 0; i < sbLen; i++) {
            char c = sb.charAt(i);
            if (c < 0x80) {
                out[p++] = (byte) c;
            } else if (c < 0x800) {
                out[p++] = (byte) (0xC0 | (c >>> 6));
                out[p++] = (byte) (0x80 | (c & 0x3F));
            } else if (Character.isHighSurrogate(c)
                && i + 1 < sbLen
                && Character.isLowSurrogate(sb.charAt(i + 1))) {
                int cp = Character.toCodePoint(c, sb.charAt(++i));
                out[p++] = (byte) (0xF0 | (cp >>> 18));
                out[p++] = (byte) (0x80 | ((cp >>> 12) & 0x3F));
                out[p++] = (byte) (0x80 | ((cp >>> 6) & 0x3F));
                out[p++] = (byte) (0x80 | (cp & 0x3F));
            } else {
                out[p++] = (byte) (0xE0 | (c >>> 12));
                out[p++] = (byte) (0x80 | ((c >>> 6) & 0x3F));
                out[p++] = (byte) (0x80 | (c & 0x3F));
            }
        }
        if (cpos > 0) {
            encodeCharArrayIntoUtf8(cbuf, cpos, out, p);
        }
        return out;
    }

    private static int encodeCharArrayIntoUtf8(char[] chars, int len, byte[] out, int p) {
        for (int i = 0; i < len; i++) {
            char c = chars[i];
            if (c < 0x80) {
                out[p++] = (byte) c;
            } else if (c < 0x800) {
                out[p++] = (byte) (0xC0 | (c >>> 6));
                out[p++] = (byte) (0x80 | (c & 0x3F));
            } else if (Character.isHighSurrogate(c)
                && i + 1 < len
                && Character.isLowSurrogate(chars[i + 1])) {
                int cp = Character.toCodePoint(c, chars[++i]);
                out[p++] = (byte) (0xF0 | (cp >>> 18));
                out[p++] = (byte) (0x80 | ((cp >>> 12) & 0x3F));
                out[p++] = (byte) (0x80 | ((cp >>> 6) & 0x3F));
                out[p++] = (byte) (0x80 | (cp & 0x3F));
            } else {
                out[p++] = (byte) (0xE0 | (c >>> 12));
                out[p++] = (byte) (0x80 | ((c >>> 6) & 0x3F));
                out[p++] = (byte) (0x80 | (c & 0x3F));
            }
        }
        return p;
    }
}

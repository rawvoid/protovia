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
import java.util.Arrays;

/**
 * Package-private UTF-8 validation, strict encoding, RFC 8259 string escaping tables,
 * and FNV-1a 32-bit field-name hashing helpers.
 *
 * @author Rawvoid
 */
final class JsonStrings {

    static final byte[] EMPTY_BYTES = new byte[0];
    private static final int MAX_ARRAY_SIZE = Integer.MAX_VALUE - 8;

    static final int FNV1A_OFFSET_BASIS = 0x811c9dc5;
    static final int FNV1A_PRIME = 0x01000193;

    /**
     * Escape dispatch table for ASCII code points {@code 0x00..0x7F}:
     * {@code 0} means safe unescaped ASCII; {@code 'u'} means four-hex-digit unicode escape;
     * any other value {@code e} means the two-byte escape {@code \e}.
     */
    static final byte[] ESCAPE_TABLE = new byte[128];

    static final byte[] HEX_DIGITS = "0123456789abcdef".getBytes(StandardCharsets.US_ASCII);

    private static final byte[] HEX_VALUES = new byte[256];

    static {
        for (int i = 0; i < 0x20; i++) {
            ESCAPE_TABLE[i] = 'u';
        }
        ESCAPE_TABLE['\b'] = 'b';
        ESCAPE_TABLE['\t'] = 't';
        ESCAPE_TABLE['\n'] = 'n';
        ESCAPE_TABLE['\f'] = 'f';
        ESCAPE_TABLE['\r'] = 'r';
        ESCAPE_TABLE['"'] = '"';
        ESCAPE_TABLE['\\'] = '\\';

        Arrays.fill(HEX_VALUES, (byte) -1);
        for (int i = '0'; i <= '9'; i++) {
            HEX_VALUES[i] = (byte) (i - '0');
        }
        for (int i = 'a'; i <= 'f'; i++) {
            HEX_VALUES[i] = (byte) (10 + i - 'a');
        }
        for (int i = 'A'; i <= 'F'; i++) {
            HEX_VALUES[i] = (byte) (10 + i - 'A');
        }
    }

    private JsonStrings() {
    }

    /**
     * Encodes {@code json} strictly to UTF-8, enforcing {@code maxMessageSize} before allocation
     * and rejecting unpaired UTF-16 surrogates with {@link ProtoException.Kind#WIRE_FORMAT}.
     */
    static byte[] encodeUtf8Strict(String json, int maxMessageSize) {
        int len = json.length();
        if (len > maxMessageSize) {
            throw ProtoException.limitExceeded("JSON input exceeds max size " + maxMessageSize);
        }
        if (len > MAX_ARRAY_SIZE) {
            throw ProtoException.limitExceeded(
                "JSON input exceeds max array capacity " + MAX_ARRAY_SIZE);
        }
        if (len == 0) {
            return EMPTY_BYTES;
        }
        int firstNonAscii = 0;
        while (firstNonAscii + 4 <= len
            && ((json.charAt(firstNonAscii)
                | json.charAt(firstNonAscii + 1)
                | json.charAt(firstNonAscii + 2)
                | json.charAt(firstNonAscii + 3)) & 0xFF80) == 0) {
            firstNonAscii += 4;
        }
        while (firstNonAscii < len && json.charAt(firstNonAscii) < 0x80) {
            firstNonAscii++;
        }
        if (firstNonAscii == len) {
            return json.getBytes(StandardCharsets.ISO_8859_1);
        }

        boolean checkLimitInLoop = (long) len * 3L > Math.min(maxMessageSize, MAX_ARRAY_SIZE);

        // Single counting pass validating surrogates and running UTF-8 byte budget.
        long utf8Len = firstNonAscii;
        int i = firstNonAscii;
        while (i < len) {
            while (i + 4 <= len
                && ((json.charAt(i)
                    | json.charAt(i + 1)
                    | json.charAt(i + 2)
                    | json.charAt(i + 3)) & 0xFF80) == 0) {
                i += 4;
                utf8Len += 4L;
            }
            if (checkLimitInLoop && utf8Len > maxMessageSize) {
                throw ProtoException.limitExceeded("JSON input exceeds max size " + maxMessageSize);
            }
            if (i >= len) {
                break;
            }
            char c = json.charAt(i);
            if (c < 0x80) {
                utf8Len += 1L;
            } else if (c >= 0x800 && !Character.isSurrogate(c)) {
                utf8Len += 3L;
            } else if (c < 0x800) {
                utf8Len += 2L;
            } else if (Character.isHighSurrogate(c)
                && i + 1 < len
                && Character.isLowSurrogate(json.charAt(i + 1))) {
                utf8Len += 4L;
                i++;
            } else {
                throw ProtoException.wireFormat(
                    "unpaired UTF-16 surrogate in JSON input at char " + i);
            }
            if (checkLimitInLoop && utf8Len > maxMessageSize) {
                throw ProtoException.limitExceeded("JSON input exceeds max size " + maxMessageSize);
            }
            i++;
        }

        if (utf8Len > MAX_ARRAY_SIZE) {
            throw ProtoException.limitExceeded(
                "JSON input exceeds max array capacity " + MAX_ARRAY_SIZE);
        }
        byte[] out = new byte[(int) utf8Len];
        int p = 0;
        while (p + 4 <= firstNonAscii) {
            out[p] = (byte) json.charAt(p);
            out[p + 1] = (byte) json.charAt(p + 1);
            out[p + 2] = (byte) json.charAt(p + 2);
            out[p + 3] = (byte) json.charAt(p + 3);
            p += 4;
        }
        while (p < firstNonAscii) {
            out[p] = (byte) json.charAt(p);
            p++;
        }
        i = firstNonAscii;
        while (i < len) {
            while (i + 4 <= len) {
                char c0 = json.charAt(i);
                char c1 = json.charAt(i + 1);
                char c2 = json.charAt(i + 2);
                char c3 = json.charAt(i + 3);
                if (((c0 | c1 | c2 | c3) & 0xFF80) != 0) {
                    break;
                }
                out[p] = (byte) c0;
                out[p + 1] = (byte) c1;
                out[p + 2] = (byte) c2;
                out[p + 3] = (byte) c3;
                p += 4;
                i += 4;
            }
            if (i >= len) {
                break;
            }
            char c = json.charAt(i);
            if (c < 0x80) {
                out[p++] = (byte) c;
            } else if (c >= 0x800 && !Character.isSurrogate(c)) {
                out[p++] = (byte) (0xE0 | (c >>> 12));
                out[p++] = (byte) (0x80 | ((c >>> 6) & 0x3F));
                out[p++] = (byte) (0x80 | (c & 0x3F));
            } else if (c < 0x800) {
                out[p++] = (byte) (0xC0 | (c >>> 6));
                out[p++] = (byte) (0x80 | (c & 0x3F));
            } else {
                int cp = Character.toCodePoint(c, json.charAt(++i));
                out[p++] = (byte) (0xF0 | (cp >>> 18));
                out[p++] = (byte) (0x80 | ((cp >>> 12) & 0x3F));
                out[p++] = (byte) (0x80 | ((cp >>> 6) & 0x3F));
                out[p++] = (byte) (0x80 | (cp & 0x3F));
            }
            i++;
        }
        return out;
    }

    /**
     * Strictly validates and decodes one multi-byte UTF-8 sequence starting at {@code pos}
     * (where {@code buf[pos] < 0}) per RFC 3629, rejecting invalid lead/continuation bytes,
     * overlong encodings, surrogates, and code points above {@code U+10FFFF}.
     *
     * @return packed {@code (seqLen << 24) | codePoint}
     */
    static int decodeUtf8Char(byte[] buf, int pos, int limit, int baseOffset) {
        int b0 = buf[pos] & 0xFF;
        if (b0 >= 0xE0 && b0 <= 0xEF) {
            if (limit - pos < 3) {
                throw invalidUtf8(pos - baseOffset);
            }
            int b1 = buf[pos + 1] & 0xFF;
            int b2 = buf[pos + 2] & 0xFF;
            if ((b2 & 0xC0) != 0x80) {
                throw invalidUtf8(pos - baseOffset);
            }
            if (b0 == 0xE0) {
                if (b1 < 0xA0 || b1 > 0xBF) {
                    throw invalidUtf8(pos - baseOffset);
                }
            } else if (b0 == 0xED) {
                if (b1 < 0x80 || b1 > 0x9F) {
                    throw invalidUtf8(pos - baseOffset);
                }
            } else if ((b1 & 0xC0) != 0x80) {
                throw invalidUtf8(pos - baseOffset);
            }
            int cp = ((b0 & 0x0F) << 12) | ((b1 & 0x3F) << 6) | (b2 & 0x3F);
            return (3 << 24) | cp;
        }
        if (b0 >= 0xC2 && b0 <= 0xDF) {
            if (limit - pos < 2) {
                throw invalidUtf8(pos - baseOffset);
            }
            int b1 = buf[pos + 1] & 0xFF;
            if ((b1 & 0xC0) != 0x80) {
                throw invalidUtf8(pos - baseOffset);
            }
            int cp = ((b0 & 0x1F) << 6) | (b1 & 0x3F);
            return (2 << 24) | cp;
        }
        if (b0 >= 0xF0 && b0 <= 0xF4) {
            if (limit - pos < 4) {
                throw invalidUtf8(pos - baseOffset);
            }
            int b1 = buf[pos + 1] & 0xFF;
            int b2 = buf[pos + 2] & 0xFF;
            int b3 = buf[pos + 3] & 0xFF;
            if ((b2 & 0xC0) != 0x80 || (b3 & 0xC0) != 0x80) {
                throw invalidUtf8(pos - baseOffset);
            }
            if (b0 == 0xF0) {
                if (b1 < 0x90 || b1 > 0xBF) {
                    throw invalidUtf8(pos - baseOffset);
                }
            } else if (b0 == 0xF4) {
                if (b1 < 0x80 || b1 > 0x8F) {
                    throw invalidUtf8(pos - baseOffset);
                }
            } else if ((b1 & 0xC0) != 0x80) {
                throw invalidUtf8(pos - baseOffset);
            }
            int cp = ((b0 & 0x07) << 18) | ((b1 & 0x3F) << 12) | ((b2 & 0x3F) << 6) | (b3 & 0x3F);
            return (4 << 24) | cp;
        }
        throw invalidUtf8(pos - baseOffset);
    }

    /**
     * Decodes one multi-byte UTF-8 sequence starting at {@code pos} (where {@code buf[pos] < 0})
     * from a buffer already guaranteed valid RFC 3629 UTF-8 by {@link #encodeUtf8Strict}.
     *
     * @return packed {@code (seqLen << 24) | codePoint}
     */
    static int decodeTrustedUtf8Char(byte[] buf, int pos) {
        int b0 = buf[pos] & 0xFF;
        if (b0 >= 0xE0 && b0 < 0xF0) {
            int cp = ((b0 & 0x0F) << 12)
                | ((buf[pos + 1] & 0x3F) << 6)
                | (buf[pos + 2] & 0x3F);
            return (3 << 24) | cp;
        }
        if (b0 < 0xE0) {
            int cp = ((b0 & 0x1F) << 6) | (buf[pos + 1] & 0x3F);
            return (2 << 24) | cp;
        }
        int cp = ((b0 & 0x07) << 18)
            | ((buf[pos + 1] & 0x3F) << 12)
            | ((buf[pos + 2] & 0x3F) << 6)
            | (buf[pos + 3] & 0x3F);
        return (4 << 24) | cp;
    }

    /**
     * Validates one multi-byte UTF-8 sequence starting at {@code pos} (where {@code buf[pos] < 0})
     * per RFC 3629, rejecting invalid lead/continuation bytes, overlong encodings, surrogates,
     * and code points above {@code U+10FFFF}.
     *
     * @return index immediately after the validated UTF-8 sequence
     */
    static int validateUtf8Char(byte[] buf, int pos, int limit, int baseOffset) {
        return pos + (decodeUtf8Char(buf, pos, limit, baseOffset) >>> 24);
    }

    /**
     * Parses four hex digits of a JSON unicode escape sequence starting at {@code pos}.
     */
    static int parseHex4(byte[] buf, int pos, int limit, int baseOffset) {
        if (limit - pos < 4) {
            throw ProtoException.wireFormat(
                "truncated \\u escape sequence at byte " + (pos - baseOffset));
        }
        int d0 = HEX_VALUES[buf[pos] & 0xFF];
        int d1 = HEX_VALUES[buf[pos + 1] & 0xFF];
        int d2 = HEX_VALUES[buf[pos + 2] & 0xFF];
        int d3 = HEX_VALUES[buf[pos + 3] & 0xFF];
        if ((d0 | d1 | d2 | d3) < 0) {
            throw ProtoException.wireFormat(
                "invalid hex digit in \\u escape sequence at byte " + (pos - baseOffset));
        }
        return (d0 << 12) | (d1 << 8) | (d2 << 4) | d3;
    }

    /**
     * Writes one valid Unicode scalar value ({@code 0x0000..0x10FFFF}, non-surrogate) as UTF-8
     * into {@code out} at {@code pos}. Caller must ensure at least 4 bytes of remaining space.
     *
     * @return new position after the written UTF-8 bytes
     */
    static int writeUtf8CodePoint(int cp, byte[] out, int pos) {
        if (cp < 0x80) {
            out[pos++] = (byte) cp;
        } else if (cp < 0x800) {
            out[pos++] = (byte) (0xC0 | (cp >>> 6));
            out[pos++] = (byte) (0x80 | (cp & 0x3F));
        } else if (cp < 0x10000) {
            out[pos++] = (byte) (0xE0 | (cp >>> 12));
            out[pos++] = (byte) (0x80 | ((cp >>> 6) & 0x3F));
            out[pos++] = (byte) (0x80 | (cp & 0x3F));
        } else {
            out[pos++] = (byte) (0xF0 | (cp >>> 18));
            out[pos++] = (byte) (0x80 | ((cp >>> 12) & 0x3F));
            out[pos++] = (byte) (0x80 | ((cp >>> 6) & 0x3F));
            out[pos++] = (byte) (0x80 | (cp & 0x3F));
        }
        return pos;
    }

    /**
     * Computes FNV-1a 32-bit hash over UTF-8 bytes {@code buf[start..end)}.
     */
    static int fnv1a32(byte[] buf, int start, int end) {
        int h = FNV1A_OFFSET_BASIS;
        for (int i = start; i < end; i++) {
            h ^= (buf[i] & 0xFF);
            h *= FNV1A_PRIME;
        }
        return h;
    }

    /**
     * Computes FNV-1a 32-bit hash over the UTF-8 encoding of {@code name} directly without
     * allocating a {@code byte[]}. Produces the exact same hash as
     * {@code fnv1a32(name.getBytes(StandardCharsets.UTF_8))} for all strings.
     */
    static int fnv1a32(String name) {
        int h = FNV1A_OFFSET_BASIS;
        int len = name.length();
        for (int i = 0; i < len; i++) {
            char c = name.charAt(i);
            if (c < 0x80) {
                h ^= c;
                h *= FNV1A_PRIME;
            } else if (c < 0x800) {
                h ^= (0xC0 | (c >>> 6));
                h *= FNV1A_PRIME;
                h ^= (0x80 | (c & 0x3F));
                h *= FNV1A_PRIME;
            } else if (Character.isSurrogate(c)) {
                if (Character.isHighSurrogate(c)
                    && i + 1 < len
                    && Character.isLowSurrogate(name.charAt(i + 1))) {
                    int cp = Character.toCodePoint(c, name.charAt(++i));
                    h ^= (0xF0 | (cp >>> 18));
                    h *= FNV1A_PRIME;
                    h ^= (0x80 | ((cp >>> 12) & 0x3F));
                    h *= FNV1A_PRIME;
                    h ^= (0x80 | ((cp >>> 6) & 0x3F));
                    h *= FNV1A_PRIME;
                    h ^= (0x80 | (cp & 0x3F));
                    h *= FNV1A_PRIME;
                } else {
                    // Matches String.getBytes(UTF_8) replacement ('?' = 0x3F).
                    h ^= '?';
                    h *= FNV1A_PRIME;
                }
            } else {
                h ^= (0xE0 | (c >>> 12));
                h *= FNV1A_PRIME;
                h ^= (0x80 | ((c >>> 6) & 0x3F));
                h *= FNV1A_PRIME;
                h ^= (0x80 | (c & 0x3F));
                h *= FNV1A_PRIME;
            }
        }
        return h;
    }

    private static ProtoException invalidUtf8(int bytePos) {
        return ProtoException.wireFormat("invalid UTF-8 sequence at byte " + bytePos);
    }
}

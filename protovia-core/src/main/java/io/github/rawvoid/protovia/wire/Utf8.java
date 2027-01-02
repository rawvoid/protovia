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

package io.github.rawvoid.protovia.wire;

import io.github.rawvoid.protovia.ProtoException;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

import static io.github.rawvoid.protovia.wire.WireVarHandles.LONG_LE;

/**
 * UTF-8 encode/decode matching official {@code protobuf-java}:
 * encoding uses tight ASCII fast paths and direct writes into the output buffer
 * (replacing unpaired surrogates with ASCII {@code '?'}, matching
 * {@link String#getBytes(java.nio.charset.Charset)});
 * decoding uses JDK UTF-8 SIMD decoding for short strings and an 8-byte SWAR ASCII fast path
 * plus a single-pass strict RFC 3629 UTF-8 decoder for longer strings.
 *
 * @author Rawvoid
 */
final class Utf8 {

    /**
     * Maximum UTF-8 bytes produced by one UTF-16 {@code char} (supplementary planes use two chars).
     */
    static final int MAX_BYTES_PER_CHAR = 3;

    private Utf8() {
    }

    /**
     * Byte length of {@code value} encoded as UTF-8. Unpaired surrogates are replaced with ASCII
     * {@code '?'} ({@code 0x3F}, 1 byte), matching {@code String.getBytes(StandardCharsets.UTF_8)}
     * and official {@code protobuf-java} (not {@code U+FFFD}).
     */
    static int encodedLength(String value) {
        int n = value.length();
        // Keep <= 31 scalar (matches decode threshold; unrolling regresses short ASCII); >= 32 uses 8-char OR SWAR.
        if (n <= 31) {
            for (int i = 0; i < n; i++) {
                if (value.charAt(i) > 0x7F) {
                    return encodedLengthNonAscii(value, i, n);
                }
            }
            return n;
        }
        return encodedLengthLong(value, n);
    }

    // Intentionally self-contained and > HotSpot FreqInlineSize (325 B): handles the 8-char SWAR
    // ASCII prefix scan and the non-ASCII length accumulator (with 8-char SWAR re-entry on
    // subsequent ASCII runs, mirroring decodeNonAscii) in one out-of-line method. Prevents C2 from
    // hot-inlining the 8-char dual-coder scan into encodedLength and blowing computeSize callers
    // past InlineSmallCode (2500 B).
    private static int encodedLengthLong(String value, int n) {
        int i = 0;
        int limit8 = n - 7;
        if (value.charAt(0) <= 0x7F) {
            while (i < limit8) {
                int or = value.charAt(i) | value.charAt(i + 1) | value.charAt(i + 2) | value.charAt(i + 3)
                    | value.charAt(i + 4) | value.charAt(i + 5) | value.charAt(i + 6) | value.charAt(i + 7);
                if ((or & ~0x7F) != 0) {
                    break;
                }
                i += 8;
            }
            while (i < n && value.charAt(i) <= 0x7F) {
                i++;
            }
            if (i == n) {
                return n;
            }
        }
        long extra = 0L;
        while (i < n) {
            char c = value.charAt(i);
            if (c < 0x800) {
                if (c <= 0x7F) {
                    i++;
                    if (i < n && value.charAt(i) <= 0x7F) {
                        i++;
                        while (i < limit8) {
                            int or = value.charAt(i) | value.charAt(i + 1) | value.charAt(i + 2) | value.charAt(i + 3)
                                | value.charAt(i + 4) | value.charAt(i + 5) | value.charAt(i + 6) | value.charAt(i + 7);
                            if ((or & ~0x7F) != 0) {
                                break;
                            }
                            i += 8;
                        }
                        while (i < n && value.charAt(i) <= 0x7F) {
                            i++;
                        }
                    }
                    continue;
                }
                extra += 1L;
            } else if ((c & 0xF800) != 0xD800) {
                extra += 2L;
            } else if (Character.isHighSurrogate(c)
                && i + 1 < n
                && Character.isLowSurrogate(value.charAt(i + 1))) {
                extra += 2L;
                i++;
            }
            i++;
        }
        long total = (long) n + extra;
        if (total > Integer.MAX_VALUE) {
            throw ProtoException.encodeError("UTF-8 length does not fit in int: " + total);
        }
        return (int) total;
    }

    /**
     * Scans {@code s[from..limit)} with an 8-char bitwise-OR SWAR loop and returns the end index
     * {@code asciiEnd} in {@code [from, limit]} of the maximal pure-ASCII ({@code <= 0x7F}) prefix.
     *
     * <p>Short-circuits immediately when {@code s.charAt(from) > 0x7F} so non-ASCII-leading
     * strings (such as CJK) do not pay for an 8-char block load.
     */
    static int scanAsciiPrefixSwar8(String s, int from, int limit) {
        if (from >= limit || s.charAt(from) > 0x7F) {
            return from;
        }
        int i = from;
        int limit8 = limit - 7;
        while (i < limit8) {
            int or = s.charAt(i) | s.charAt(i + 1) | s.charAt(i + 2) | s.charAt(i + 3)
                | s.charAt(i + 4) | s.charAt(i + 5) | s.charAt(i + 6) | s.charAt(i + 7);
            if ((or & ~0x7F) != 0) {
                break;
            }
            i += 8;
        }
        while (i < limit && s.charAt(i) <= 0x7F) {
            i++;
        }
        return i;
    }

    static int encode(String in, byte[] out, int offset, int length) {
        Objects.requireNonNull(in, "in");
        Objects.requireNonNull(out, "out");
        Objects.checkFromIndexSize(offset, length, out.length);
        return encodeUnchecked(in, out, offset, length);
    }

    static String decode(byte[] bytes, int offset, int length) {
        Objects.requireNonNull(bytes, "bytes");
        Objects.checkFromIndexSize(offset, length, bytes.length);
        if (length == 0) {
            return "";
        }
        if (length < 32) {
            String s = new String(bytes, offset, length, StandardCharsets.UTF_8);
            if (s.indexOf('\uFFFD') >= 0) {
                decodeNonAscii(bytes, offset, length, 0, new char[length]);
            }
            return s;
        }
        return decodeLong(bytes, offset, length);
    }

    private static String decodeLong(byte[] buf, int start, int length) {
        int asciiPrefixLen = scanAsciiPrefix(buf, start, length);
        if (asciiPrefixLen == length) {
            return new String(buf, start, length, StandardCharsets.ISO_8859_1);
        }
        char[] out = new char[length];
        int outLen = decodeNonAscii(buf, start, length, asciiPrefixLen, out);
        return new String(out, 0, outLen);
    }

    static int encodeUnchecked(String in, byte[] out, int offset, int length) {
        int utf16Length = in.length();
        int limit = Math.min(utf16Length, length);
        int copied = limit >= 32
            ? encodeAsciiPrefixLong(in, 0, limit, out, offset)
            : encodeAsciiPrefix(in, limit, out, offset);
        if (copied == utf16Length) {
            return offset + copied;
        }
        return encodeNonAscii(in, copied, out, offset + copied, offset + length);
    }

    static int encodeAsciiPrefix(String in, int limit, byte[] out, int j) {
        int i = 0;
        for (char c; i < limit && (c = in.charAt(i)) <= 0x7F; i++, j++) {
            out[j] = (byte) c;
        }
        return i;
    }

    /**
     * Scans and copies the maximal pure-ASCII prefix of {@code in[srcBegin..srcEnd)} into
     * {@code out[dstBegin..)}, returning {@code asciiEnd} in {@code [srcBegin, srcEnd]}.
     *
     * <p>Only calls {@link #copyAsciiBytes} after {@link #scanAsciiPrefixSwar8} proves every char
     * in {@code [srcBegin, asciiEnd)} is {@code <= 0x7F} and the verified prefix is at least 8
     * chars; shorter prefixes stay scalar to avoid {@code String.getBytes} overhead on CJK/mixed
     * strings.
     */
    static int encodeAsciiPrefixLong(String in, int srcBegin, int srcEnd, byte[] out, int dstBegin) {
        int asciiEnd = scanAsciiPrefixSwar8(in, srcBegin, srcEnd);
        if (asciiEnd - srcBegin >= 8) {
            copyAsciiBytes(in, srcBegin, asciiEnd, out, dstBegin);
            return asciiEnd;
        }
        for (int i = srcBegin, j = dstBegin; i < asciiEnd; i++, j++) {
            out[j] = (byte) in.charAt(i);
        }
        return asciiEnd;
    }

    /**
     * Copies a verified pure-ASCII slice {@code s[srcBegin..srcEnd)} into
     * {@code dst[dstBegin..dstBegin + (srcEnd - srcBegin))}.
     *
     * <p>Precondition: caller must have already proved every {@code char} in
     * {@code [srcBegin, srcEnd)} is {@code <= 0x7F} via explicit bitmask scanning. Never infer
     * ASCII from {@code utf8Len == utf16Len} because unpaired surrogates encode to 1 byte
     * ({@code '?'}).
     */
    @SuppressWarnings("deprecation")
    private static void copyAsciiBytes(String s, int srcBegin, int srcEnd, byte[] dst, int dstBegin) {
        s.getBytes(srcBegin, srcEnd, dst, dstBegin);
    }

    static int encodeNonAscii(String in, int start, byte[] out, int j, int limit) {
        int utf16Length = in.length();
        int i = start;
        int fastLimit = limit - 4;
        while (i < utf16Length && j <= fastLimit) {
            char c = in.charAt(i++);
            if (c < 0x80) {
                out[j++] = (byte) c;
            } else if (c < 0x800) {
                out[j++] = (byte) (0xC0 | (c >>> 6));
                out[j++] = (byte) (0x80 | (0x3F & c));
            } else if ((c & 0xF800) != 0xD800) {
                out[j++] = (byte) (0xE0 | (c >>> 12));
                out[j++] = (byte) (0x80 | (0x3F & (c >>> 6)));
                out[j++] = (byte) (0x80 | (0x3F & c));
            } else if (Character.isHighSurrogate(c)
                && i < utf16Length
                && Character.isLowSurrogate(in.charAt(i))) {
                j = writeSurrogatePair(c, in.charAt(i++), out, j);
            } else {
                out[j++] = '?';
            }
        }
        return i < utf16Length ? encodeNonAsciiTail(in, i, utf16Length, out, j, limit) : j;
    }

    private static int encodeNonAsciiTail(
        String in, int i, int utf16Length, byte[] out, int j, int limit) {
        while (i < utf16Length) {
            char c = in.charAt(i++);
            if (c < 0x80) {
                if (j >= limit) {
                    throw encodeOverflow();
                }
                out[j++] = (byte) c;
            } else if (c < 0x800) {
                if (limit - j < 2) {
                    throw encodeOverflow();
                }
                out[j++] = (byte) (0xC0 | (c >>> 6));
                out[j++] = (byte) (0x80 | (0x3F & c));
            } else if ((c & 0xF800) != 0xD800) {
                if (limit - j < 3) {
                    throw encodeOverflow();
                }
                out[j++] = (byte) (0xE0 | (c >>> 12));
                out[j++] = (byte) (0x80 | (0x3F & (c >>> 6)));
                out[j++] = (byte) (0x80 | (0x3F & c));
            } else if (Character.isHighSurrogate(c)
                && i < utf16Length
                && Character.isLowSurrogate(in.charAt(i))) {
                if (limit - j < 4) {
                    throw encodeOverflow();
                }
                j = writeSurrogatePair(c, in.charAt(i++), out, j);
            } else {
                if (j >= limit) {
                    throw encodeOverflow();
                }
                out[j++] = '?';
            }
        }
        return j;
    }

    private static int writeSurrogatePair(char high, char low, byte[] out, int j) {
        int cp = Character.toCodePoint(high, low);
        out[j] = (byte) (0xF0 | (cp >>> 18));
        out[j + 1] = (byte) (0x80 | (0x3F & (cp >>> 12)));
        out[j + 2] = (byte) (0x80 | (0x3F & (cp >>> 6)));
        out[j + 3] = (byte) (0x80 | (0x3F & cp));
        return j + 4;
    }

    static int scanAsciiPrefix(byte[] buf, int start, int length) {
        int end = start + length;
        int i = start;
        int swarEnd = end - 8;
        while (i <= swarEnd) {
            long w = (long) LONG_LE.get(buf, i);
            long hi = w & 0x8080_8080_8080_8080L;
            if (hi != 0L) {
                return (i - start) + (Long.numberOfTrailingZeros(hi) >>> 3);
            }
            i += 8;
        }
        while (i < end) {
            if (buf[i] < 0) {
                return i - start;
            }
            i++;
        }
        return length;
    }

    private static void unpackAscii8(long w, char[] out, int outPos) {
        int lo = (int) w;
        int hi = (int) (w >>> 32);
        out[outPos] = (char) (lo & 0x7F);
        out[outPos + 1] = (char) ((lo >>> 8) & 0x7F);
        out[outPos + 2] = (char) ((lo >>> 16) & 0x7F);
        out[outPos + 3] = (char) (lo >>> 24);
        out[outPos + 4] = (char) (hi & 0x7F);
        out[outPos + 5] = (char) ((hi >>> 8) & 0x7F);
        out[outPos + 6] = (char) ((hi >>> 16) & 0x7F);
        out[outPos + 7] = (char) (hi >>> 24);
    }

    /**
     * Unpacks the verified ASCII prefix {@code buf[start..start+asciiPrefixLen)} and strictly
     * decodes the remaining RFC 3629 UTF-8 bytes {@code buf[start+asciiPrefixLen..start+length)}
     * into {@code out[0..outLen)}. Caller must guarantee {@code out.length >= length}.
     */
    static int decodeNonAscii(byte[] buf, int start, int length, int asciiPrefixLen, char[] out) {
        int outPos = 0;
        int p = start;
        int prefixEnd = start + asciiPrefixLen;
        int prefixSwarEnd = prefixEnd - 8;
        while (p <= prefixSwarEnd) {
            unpackAscii8((long) LONG_LE.get(buf, p), out, outPos);
            p += 8;
            outPos += 8;
        }
        while (p < prefixEnd) {
            out[outPos++] = (char) buf[p++];
        }

        int end = start + length;
        int swarEnd = end - 8;
        while (p < end) {
            byte b0 = buf[p];
            if (b0 >= 0) {
                while (p <= swarEnd) {
                    long w = (long) LONG_LE.get(buf, p);
                    if ((w & 0x8080_8080_8080_8080L) != 0L) {
                        break;
                    }
                    unpackAscii8(w, out, outPos);
                    p += 8;
                    outPos += 8;
                }
                while (p < end) {
                    byte b = buf[p];
                    if (b < 0) {
                        break;
                    }
                    out[outPos++] = (char) b;
                    p++;
                }
                continue;
            }
            do {
                if (b0 >= (byte) 0xE0) {
                    if (b0 < (byte) 0xF0) {
                        if (end - p < 3) {
                            throw invalidUtf8();
                        }
                        byte b1 = buf[p + 1];
                        byte b2 = buf[p + 2];
                        if (b1 > (byte) 0xBF
                            || (b0 == (byte) 0xE0 && b1 < (byte) 0xA0)
                            || (b0 == (byte) 0xED && b1 >= (byte) 0xA0)
                            || b2 > (byte) 0xBF) {
                            throw invalidUtf8();
                        }
                        out[outPos++] = (char) (((b0 & 0x0F) << 12) | ((b1 & 0x3F) << 6) | (b2 & 0x3F));
                        p += 3;
                    } else {
                        if (b0 > (byte) 0xF4 || end - p < 4) {
                            throw invalidUtf8();
                        }
                        byte b1 = buf[p + 1];
                        byte b2 = buf[p + 2];
                        byte b3 = buf[p + 3];
                        if (b1 > (byte) 0xBF
                            || (b0 == (byte) 0xF0 && b1 < (byte) 0x90)
                            || (b0 == (byte) 0xF4 && b1 >= (byte) 0x90)
                            || b2 > (byte) 0xBF
                            || b3 > (byte) 0xBF) {
                            throw invalidUtf8();
                        }
                        int cp = ((b0 & 0x07) << 18)
                            | ((b1 & 0x3F) << 12)
                            | ((b2 & 0x3F) << 6)
                            | (b3 & 0x3F);
                        out[outPos++] = Character.highSurrogate(cp);
                        out[outPos++] = Character.lowSurrogate(cp);
                        p += 4;
                    }
                } else {
                    if (b0 < (byte) 0xC2 || end - p < 2) {
                        throw invalidUtf8();
                    }
                    byte b1 = buf[p + 1];
                    if (b1 > (byte) 0xBF) {
                        throw invalidUtf8();
                    }
                    out[outPos++] = (char) (((b0 & 0x1F) << 6) | (b1 & 0x3F));
                    p += 2;
                }
            } while (p < end && (b0 = buf[p]) < 0);
        }
        return outPos;
    }

    private static int encodedLengthNonAscii(String value, int start, int utf16Length) {
        long extra = 0L;
        for (int i = start; i < utf16Length; i++) {
            char c = value.charAt(i);
            if (c < 0x800) {
                extra += (0x7F - c) >>> 31;
            } else if ((c & 0xF800) != 0xD800) {
                extra += 2L;
            } else if (Character.isHighSurrogate(c)
                && i + 1 < utf16Length
                && Character.isLowSurrogate(value.charAt(i + 1))) {
                extra += 2L;
                i++;
            }
        }
        long total = (long) utf16Length + extra;
        if (total > Integer.MAX_VALUE) {
            throw ProtoException.encodeError("UTF-8 length does not fit in int: " + total);
        }
        return (int) total;
    }

    private static ProtoException encodeOverflow() {
        return ProtoException.encodeError("Not enough space in output buffer to encode UTF-8 string");
    }

    private static ProtoException invalidUtf8() {
        return ProtoException.decodeError("invalid UTF-8 in string field");
    }
}

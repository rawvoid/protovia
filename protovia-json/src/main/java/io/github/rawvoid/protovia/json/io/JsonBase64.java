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

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Package-private RFC 4648 Base64 encoder (standard alphabet with padding) and strict decoder
 * (accepting standard {@code +/} or URL-safe {@code -_} with optional padding, rejecting mixed
 * alphabets, partial padding, whitespace, invalid characters, and non-zero trailing pad bits).
 *
 * @author Rawvoid
 */
final class JsonBase64 {

    private static final byte[] ENCODE_TABLE =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
            .getBytes(StandardCharsets.US_ASCII);

    private static final int STD_FLAG = 0x100;
    private static final int URL_FLAG = 0x200;
    private static final int BOTH_ALPHABETS = STD_FLAG | URL_FLAG;

    private static final int[] DECODE_TABLE = new int[256];

    static {
        Arrays.fill(DECODE_TABLE, -1);
        for (int i = 'A'; i <= 'Z'; i++) {
            DECODE_TABLE[i] = i - 'A';
        }
        for (int i = 'a'; i <= 'z'; i++) {
            DECODE_TABLE[i] = 26 + (i - 'a');
        }
        for (int i = '0'; i <= '9'; i++) {
            DECODE_TABLE[i] = 52 + (i - '0');
        }
        DECODE_TABLE['+'] = 62 | STD_FLAG;
        DECODE_TABLE['/'] = 63 | STD_FLAG;
        DECODE_TABLE['-'] = 62 | URL_FLAG;
        DECODE_TABLE['_'] = 63 | URL_FLAG;
    }

    private JsonBase64() {
    }

    static long encodedLength(int length) {
        return ((length + 2L) / 3L) * 4L;
    }

    static int encode(byte[] src, int offset, int length, byte[] dst, int dstPos) {
        int p = offset;
        int end = offset + length;
        int fullEnd = offset + (length / 3) * 3;
        while (p < fullEnd) {
            int triple = ((src[p] & 0xFF) << 16)
                | ((src[p + 1] & 0xFF) << 8)
                | (src[p + 2] & 0xFF);
            p += 3;
            dst[dstPos++] = ENCODE_TABLE[(triple >>> 18) & 0x3F];
            dst[dstPos++] = ENCODE_TABLE[(triple >>> 12) & 0x3F];
            dst[dstPos++] = ENCODE_TABLE[(triple >>> 6) & 0x3F];
            dst[dstPos++] = ENCODE_TABLE[triple & 0x3F];
        }
        int tail = end - p;
        if (tail == 1) {
            int b0 = src[p] & 0xFF;
            dst[dstPos++] = ENCODE_TABLE[b0 >>> 2];
            dst[dstPos++] = ENCODE_TABLE[(b0 & 0x03) << 4];
            dst[dstPos++] = '=';
            dst[dstPos++] = '=';
        } else if (tail == 2) {
            int b0 = src[p] & 0xFF;
            int b1 = src[p + 1] & 0xFF;
            dst[dstPos++] = ENCODE_TABLE[b0 >>> 2];
            dst[dstPos++] = ENCODE_TABLE[((b0 & 0x03) << 4) | (b1 >>> 4)];
            dst[dstPos++] = ENCODE_TABLE[(b1 & 0x0F) << 2];
            dst[dstPos++] = '=';
        }
        return dstPos;
    }

    /**
     * Encodes the remaining bytes {@code [src.position(), src.limit())} into {@code dst} without
     * mutating {@code src}'s position or limit.
     */
    static int encode(ByteBuffer src, byte[] dst, int dstPos) {
        if (src.hasArray()) {
            return encode(
                src.array(),
                src.arrayOffset() + src.position(),
                src.remaining(),
                dst,
                dstPos);
        }
        int p = src.position();
        int end = src.limit();
        int length = end - p;
        int fullEnd = p + (length / 3) * 3;
        while (p < fullEnd) {
            int triple = ((src.get(p) & 0xFF) << 16)
                | ((src.get(p + 1) & 0xFF) << 8)
                | (src.get(p + 2) & 0xFF);
            p += 3;
            dst[dstPos++] = ENCODE_TABLE[(triple >>> 18) & 0x3F];
            dst[dstPos++] = ENCODE_TABLE[(triple >>> 12) & 0x3F];
            dst[dstPos++] = ENCODE_TABLE[(triple >>> 6) & 0x3F];
            dst[dstPos++] = ENCODE_TABLE[triple & 0x3F];
        }
        int tail = end - p;
        if (tail == 1) {
            int b0 = src.get(p) & 0xFF;
            dst[dstPos++] = ENCODE_TABLE[b0 >>> 2];
            dst[dstPos++] = ENCODE_TABLE[(b0 & 0x03) << 4];
            dst[dstPos++] = '=';
            dst[dstPos++] = '=';
        } else if (tail == 2) {
            int b0 = src.get(p) & 0xFF;
            int b1 = src.get(p + 1) & 0xFF;
            dst[dstPos++] = ENCODE_TABLE[b0 >>> 2];
            dst[dstPos++] = ENCODE_TABLE[((b0 & 0x03) << 4) | (b1 >>> 4)];
            dst[dstPos++] = ENCODE_TABLE[(b1 & 0x0F) << 2];
            dst[dstPos++] = '=';
        }
        return dstPos;
    }

    static int encode(byte[] src, int offset, int length, char[] dst, int dstPos) {
        int p = offset;
        int end = offset + length;
        int fullEnd = offset + (length / 3) * 3;
        while (p < fullEnd) {
            int triple = ((src[p] & 0xFF) << 16)
                | ((src[p + 1] & 0xFF) << 8)
                | (src[p + 2] & 0xFF);
            p += 3;
            dst[dstPos++] = (char) ENCODE_TABLE[(triple >>> 18) & 0x3F];
            dst[dstPos++] = (char) ENCODE_TABLE[(triple >>> 12) & 0x3F];
            dst[dstPos++] = (char) ENCODE_TABLE[(triple >>> 6) & 0x3F];
            dst[dstPos++] = (char) ENCODE_TABLE[triple & 0x3F];
        }
        int tail = end - p;
        if (tail == 1) {
            int b0 = src[p] & 0xFF;
            dst[dstPos++] = (char) ENCODE_TABLE[b0 >>> 2];
            dst[dstPos++] = (char) ENCODE_TABLE[(b0 & 0x03) << 4];
            dst[dstPos++] = '=';
            dst[dstPos++] = '=';
        } else if (tail == 2) {
            int b0 = src[p] & 0xFF;
            int b1 = src[p + 1] & 0xFF;
            dst[dstPos++] = (char) ENCODE_TABLE[b0 >>> 2];
            dst[dstPos++] = (char) ENCODE_TABLE[((b0 & 0x03) << 4) | (b1 >>> 4)];
            dst[dstPos++] = (char) ENCODE_TABLE[(b1 & 0x0F) << 2];
            dst[dstPos++] = '=';
        }
        return dstPos;
    }

    static int encode(ByteBuffer src, char[] dst, int dstPos) {
        if (src.hasArray()) {
            return encode(
                src.array(),
                src.arrayOffset() + src.position(),
                src.remaining(),
                dst,
                dstPos);
        }
        int p = src.position();
        int end = src.limit();
        int length = end - p;
        int fullEnd = p + (length / 3) * 3;
        while (p < fullEnd) {
            int triple = ((src.get(p) & 0xFF) << 16)
                | ((src.get(p + 1) & 0xFF) << 8)
                | (src.get(p + 2) & 0xFF);
            p += 3;
            dst[dstPos++] = (char) ENCODE_TABLE[(triple >>> 18) & 0x3F];
            dst[dstPos++] = (char) ENCODE_TABLE[(triple >>> 12) & 0x3F];
            dst[dstPos++] = (char) ENCODE_TABLE[(triple >>> 6) & 0x3F];
            dst[dstPos++] = (char) ENCODE_TABLE[triple & 0x3F];
        }
        int tail = end - p;
        if (tail == 1) {
            int b0 = src.get(p) & 0xFF;
            dst[dstPos++] = (char) ENCODE_TABLE[b0 >>> 2];
            dst[dstPos++] = (char) ENCODE_TABLE[(b0 & 0x03) << 4];
            dst[dstPos++] = '=';
            dst[dstPos++] = '=';
        } else if (tail == 2) {
            int b0 = src.get(p) & 0xFF;
            int b1 = src.get(p + 1) & 0xFF;
            dst[dstPos++] = (char) ENCODE_TABLE[b0 >>> 2];
            dst[dstPos++] = (char) ENCODE_TABLE[((b0 & 0x03) << 4) | (b1 >>> 4)];
            dst[dstPos++] = (char) ENCODE_TABLE[(b1 & 0x0F) << 2];
            dst[dstPos++] = '=';
        }
        return dstPos;
    }

    static byte[] decode(byte[] buf, int start, int end, int errorPos) {
        return decode(buf, start, end, null, errorPos);
    }

    static byte[] decode(byte[] buf, int start, int end, String errSrc, int errPos) {
        int len = end - start;
        if (len == 0) {
            return JsonStrings.EMPTY_BYTES;
        }

        int pad = 0;
        if (buf[end - 1] == '=') {
            pad = 1;
            if (len >= 2 && buf[end - 2] == '=') {
                pad = 2;
            }
            if ((len & 3) != 0) {
                throw ProtoException.decodeError("invalid Base64 padding at byte " + errByte(errSrc, errPos));
            }
        }

        int dataLen = len - pad;
        int rem = dataLen & 3;
        if (rem == 1) {
            throw ProtoException.decodeError("invalid Base64 length at byte " + errByte(errSrc, errPos));
        }

        int outLen = (dataLen >>> 2) * 3 + (rem == 0 ? 0 : rem - 1);
        byte[] out = new byte[outLen];
        int outPos = 0;
        int flags = 0;

        int p = start;
        int fullEnd = start + (dataLen & ~3);
        while (p < fullEnd) {
            int d0 = DECODE_TABLE[buf[p] & 0xFF];
            int d1 = DECODE_TABLE[buf[p + 1] & 0xFF];
            int d2 = DECODE_TABLE[buf[p + 2] & 0xFF];
            int d3 = DECODE_TABLE[buf[p + 3] & 0xFF];
            p += 4;
            int or = d0 | d1 | d2 | d3;
            if (or < 0) {
                throw ProtoException.decodeError("invalid Base64 character at byte " + errByte(errSrc, errPos));
            }
            flags |= or;
            int triple = ((d0 & 0x3F) << 18)
                | ((d1 & 0x3F) << 12)
                | ((d2 & 0x3F) << 6)
                | (d3 & 0x3F);
            out[outPos++] = (byte) (triple >>> 16);
            out[outPos++] = (byte) (triple >>> 8);
            out[outPos++] = (byte) triple;
        }

        if (rem == 2) {
            int d0 = DECODE_TABLE[buf[p] & 0xFF];
            int d1 = DECODE_TABLE[buf[p + 1] & 0xFF];
            int or = d0 | d1;
            if (or < 0) {
                throw ProtoException.decodeError("invalid Base64 character at byte " + errByte(errSrc, errPos));
            }
            flags |= or;
            int v1 = d1 & 0x3F;
            if ((v1 & 0x0F) != 0) {
                throw ProtoException.decodeError(
                    "non-zero Base64 trailing pad bits at byte " + errByte(errSrc, errPos));
            }
            out[outPos] = (byte) (((d0 & 0x3F) << 2) | (v1 >>> 4));
        } else if (rem == 3) {
            int d0 = DECODE_TABLE[buf[p] & 0xFF];
            int d1 = DECODE_TABLE[buf[p + 1] & 0xFF];
            int d2 = DECODE_TABLE[buf[p + 2] & 0xFF];
            int or = d0 | d1 | d2;
            if (or < 0) {
                throw ProtoException.decodeError("invalid Base64 character at byte " + errByte(errSrc, errPos));
            }
            flags |= or;
            int v1 = d1 & 0x3F;
            int v2 = d2 & 0x3F;
            if ((v2 & 0x03) != 0) {
                throw ProtoException.decodeError(
                    "non-zero Base64 trailing pad bits at byte " + errByte(errSrc, errPos));
            }
            out[outPos++] = (byte) (((d0 & 0x3F) << 2) | (v1 >>> 4));
            out[outPos] = (byte) (((v1 & 0x0F) << 4) | (v2 >>> 2));
        }

        if ((flags & BOTH_ALPHABETS) == BOTH_ALPHABETS) {
            throw ProtoException.decodeError(
                "mixed standard and URL-safe Base64 alphabets at byte " + errByte(errSrc, errPos));
        }
        return out;
    }

    static byte[] decode(String s, int start, int end, int errPos) {
        int len = end - start;
        if (len == 0) {
            return JsonStrings.EMPTY_BYTES;
        }
        int pad = 0;
        if (s.charAt(end - 1) == '=') {
            pad = 1;
            if (len >= 2 && s.charAt(end - 2) == '=') {
                pad = 2;
            }
            if ((len & 3) != 0) {
                throw ProtoException.decodeError("invalid Base64 padding at byte " + errByte(s, errPos));
            }
        }
        int dataLen = len - pad;
        int rem = dataLen & 3;
        if (rem == 1) {
            throw ProtoException.decodeError("invalid Base64 length at byte " + errByte(s, errPos));
        }
        int outLen = (dataLen >>> 2) * 3 + (rem == 0 ? 0 : rem - 1);
        byte[] out = new byte[outLen];
        int outPos = 0;
        int flags = 0;
        int p = start;
        int fullEnd = start + (dataLen & ~3);
        while (p < fullEnd) {
            char c0 = s.charAt(p);
            char c1 = s.charAt(p + 1);
            char c2 = s.charAt(p + 2);
            char c3 = s.charAt(p + 3);
            p += 4;
            if ((c0 | c1 | c2 | c3) >= 128) {
                throw ProtoException.decodeError("invalid Base64 character at byte " + errByte(s, errPos));
            }
            int d0 = DECODE_TABLE[c0];
            int d1 = DECODE_TABLE[c1];
            int d2 = DECODE_TABLE[c2];
            int d3 = DECODE_TABLE[c3];
            int or = d0 | d1 | d2 | d3;
            if (or < 0) {
                throw ProtoException.decodeError("invalid Base64 character at byte " + errByte(s, errPos));
            }
            flags |= or;
            int triple = ((d0 & 0x3F) << 18)
                | ((d1 & 0x3F) << 12)
                | ((d2 & 0x3F) << 6)
                | (d3 & 0x3F);
            out[outPos++] = (byte) (triple >>> 16);
            out[outPos++] = (byte) (triple >>> 8);
            out[outPos++] = (byte) triple;
        }
        if (rem == 2) {
            char c0 = s.charAt(p);
            char c1 = s.charAt(p + 1);
            if ((c0 | c1) >= 128) {
                throw ProtoException.decodeError("invalid Base64 character at byte " + errByte(s, errPos));
            }
            int d0 = DECODE_TABLE[c0];
            int d1 = DECODE_TABLE[c1];
            int or = d0 | d1;
            if (or < 0) {
                throw ProtoException.decodeError("invalid Base64 character at byte " + errByte(s, errPos));
            }
            flags |= or;
            int v1 = d1 & 0x3F;
            if ((v1 & 0x0F) != 0) {
                throw ProtoException.decodeError(
                    "non-zero Base64 trailing pad bits at byte " + errByte(s, errPos));
            }
            out[outPos] = (byte) (((d0 & 0x3F) << 2) | (v1 >>> 4));
        } else if (rem == 3) {
            char c0 = s.charAt(p);
            char c1 = s.charAt(p + 1);
            char c2 = s.charAt(p + 2);
            if ((c0 | c1 | c2) >= 128) {
                throw ProtoException.decodeError("invalid Base64 character at byte " + errByte(s, errPos));
            }
            int d0 = DECODE_TABLE[c0];
            int d1 = DECODE_TABLE[c1];
            int d2 = DECODE_TABLE[c2];
            int or = d0 | d1 | d2;
            if (or < 0) {
                throw ProtoException.decodeError("invalid Base64 character at byte " + errByte(s, errPos));
            }
            flags |= or;
            int v1 = d1 & 0x3F;
            int v2 = d2 & 0x3F;
            if ((v2 & 0x03) != 0) {
                throw ProtoException.decodeError(
                    "non-zero Base64 trailing pad bits at byte " + errByte(s, errPos));
            }
            out[outPos++] = (byte) (((d0 & 0x3F) << 2) | (v1 >>> 4));
            out[outPos] = (byte) (((v1 & 0x0F) << 4) | (v2 >>> 2));
        }
        if ((flags & BOTH_ALPHABETS) == BOTH_ALPHABETS) {
            throw ProtoException.decodeError(
                "mixed standard and URL-safe Base64 alphabets at byte " + errByte(s, errPos));
        }
        return out;
    }

    private static long errByte(String errSrc, int errPos) {
        return errSrc == null ? errPos : JsonCharStrings.utf8ByteOffset(errSrc, errPos);
    }
}

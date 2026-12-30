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

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Package-private fast ASCII integer formatting and strict RFC 8259 / Proto3 JSON number parsing.
 *
 * <p>Integer parsing uses an exact significand + saturating exponent algorithm and never converts
 * through {@code double}. Floating-point parsing validates strict RFC 8259 number grammar, tries
 * the zero-allocation fast path in {@link JsonDoubles}, falls back to
 * {@link Float#parseFloat(String)} / {@link Double#parseDouble(String)} when needed, and rejects
 * finite literals that overflow to infinity.
 *
 * @author Rawvoid
 */
final class JsonNumbers {

    static final byte FLAG_WS = 1;
    static final byte FLAG_DELIM = 2;
    static final byte[] CHAR_CLASS = new byte[256];

    static final VarHandle SHORT_LE =
        MethodHandles.byteArrayViewVarHandle(short[].class, ByteOrder.LITTLE_ENDIAN);

    static final short[] DIGIT_PAIRS = new short[100];
    static final byte[] DIGIT_TENS_B = new byte[100];
    static final byte[] DIGIT_ONES_B = new byte[100];
    static final char[] DIGIT_TENS = new char[100];
    static final char[] DIGIT_ONES = new char[100];

    private static final int[] POW10_INT = {
        0,
        10,
        100,
        1_000,
        10_000,
        100_000,
        1_000_000,
        10_000_000,
        100_000_000,
        1_000_000_000
    };

    private static final long[] POW10_LONG = {
        0L,
        10L,
        100L,
        1_000L,
        10_000L,
        100_000L,
        1_000_000L,
        10_000_000L,
        100_000_000L,
        1_000_000_000L,
        10_000_000_000L,
        100_000_000_000L,
        1_000_000_000_000L,
        10_000_000_000_000L,
        100_000_000_000_000L,
        1_000_000_000_000_000L,
        10_000_000_000_000_000L,
        100_000_000_000_000_000L,
        1_000_000_000_000_000_000L
    };

    private static final byte[] MIN_INT_BYTES = "-2147483648".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] MIN_LONG_BYTES = "-9223372036854775808".getBytes(StandardCharsets.US_ASCII);
    private static final char[] MIN_INT_CHARS = "-2147483648".toCharArray();
    private static final char[] MIN_LONG_CHARS = "-9223372036854775808".toCharArray();

    private static final byte[] NAN_BYTES = "NaN".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] INFINITY_BYTES = "Infinity".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] NEG_INFINITY_BYTES = "-Infinity".getBytes(StandardCharsets.US_ASCII);

    // 10^19 mod 2^64 (unsigned representation of 10_000_000_000_000_000_000).
    private static final long TEN_POW_19_UNSIGNED = 1_000_000_000_000_000_000L * 10L;

    // Unsigned (2^64 - 1) / 10 = 1_844_674_407_370_955_161, remainder 5.
    private static final long UNSIGNED_LONG_MAX_DIV_10 = 1_844_674_407_370_955_161L;

    // Exceeds Integer.MAX_VALUE + max integer digits so any saturated non-zero exponent is
    // guaranteed to overflow (positive) or become non-integer (negative) without int/long wrap.
    private static final long EXP_CAP = 3_000_000_000L;

    static {
        for (int i = 0; i < 100; i++) {
            byte tensB = (byte) ('0' + (i / 10));
            byte onesB = (byte) ('0' + (i % 10));
            DIGIT_TENS_B[i] = tensB;
            DIGIT_ONES_B[i] = onesB;
            char tens = (char) tensB;
            char ones = (char) onesB;
            DIGIT_TENS[i] = tens;
            DIGIT_ONES[i] = ones;
            DIGIT_PAIRS[i] = (short) ((ones << 8) | tens);
        }
        byte wsDelim = (byte) (FLAG_WS | FLAG_DELIM);
        CHAR_CLASS[' '] = wsDelim;
        CHAR_CLASS['\t'] = wsDelim;
        CHAR_CLASS['\n'] = wsDelim;
        CHAR_CLASS['\r'] = wsDelim;
        CHAR_CLASS[','] = FLAG_DELIM;
        CHAR_CLASS[']'] = FLAG_DELIM;
        CHAR_CLASS['}'] = FLAG_DELIM;
    }

    private JsonNumbers() {
    }

    // ---- Fast ASCII integer length & formatting ----

    static int int32Length(int v) {
        if (v == Integer.MIN_VALUE) {
            return 11;
        }
        return v < 0 ? 1 + positiveIntLength(-v) : positiveIntLength(v);
    }

    static int uint32Length(int v) {
        if (v >= 0) {
            return positiveIntLength(v);
        }
        // Unsigned value in [2^31, 2^32 - 1] is always 10 digits (2147483648..4294967295).
        return 10;
    }

    static int int64Length(long v) {
        if (v == Long.MIN_VALUE) {
            return 20;
        }
        return v < 0 ? 1 + positiveLongLength(-v) : positiveLongLength(v);
    }

    static int uint64Length(long v) {
        if (v >= 0) {
            return positiveLongLength(v);
        }
        return Long.compareUnsigned(v, TEN_POW_19_UNSIGNED) < 0 ? 19 : 20;
    }

    static int writeInt32(int v, byte[] buf, int pos) {
        if (v >= 0) {
            if (v < 10) {
                buf[pos] = (byte) ('0' + v);
                return pos + 1;
            }
            if (v < 100) {
                buf[pos] = DIGIT_TENS_B[v];
                buf[pos + 1] = DIGIT_ONES_B[v];
                return pos + 2;
            }
            int end = pos + positiveIntLength(v);
            writePositiveInt(v, buf, end);
            return end;
        }
        if (v == Integer.MIN_VALUE) {
            System.arraycopy(MIN_INT_BYTES, 0, buf, pos, 11);
            return pos + 11;
        }
        buf[pos++] = '-';
        v = -v;
        if (v < 10) {
            buf[pos] = (byte) ('0' + v);
            return pos + 1;
        }
        if (v < 100) {
            buf[pos] = DIGIT_TENS_B[v];
            buf[pos + 1] = DIGIT_ONES_B[v];
            return pos + 2;
        }
        int end = pos + positiveIntLength(v);
        writePositiveInt(v, buf, end);
        return end;
    }

    static int writeInt32WithLength(int v, int len, byte[] buf, int pos) {
        if (v == Integer.MIN_VALUE) {
            System.arraycopy(MIN_INT_BYTES, 0, buf, pos, 11);
            return pos + 11;
        }
        int end = pos + len;
        if (v < 0) {
            buf[pos] = '-';
            v = -v;
        }
        writePositiveInt(v, buf, end);
        return end;
    }

    static int writeUInt32(int v, byte[] buf, int pos) {
        if (v >= 0) {
            if (v < 10) {
                buf[pos] = (byte) ('0' + v);
                return pos + 1;
            }
            if (v < 100) {
                buf[pos] = DIGIT_TENS_B[v];
                buf[pos + 1] = DIGIT_ONES_B[v];
                return pos + 2;
            }
            int end = pos + positiveIntLength(v);
            writePositiveInt(v, buf, end);
            return end;
        }
        long u = Integer.toUnsignedLong(v);
        int end = pos + 10;
        writePositiveLong(u, buf, end);
        return end;
    }

    static int writeUInt32WithLength(int v, int len, byte[] buf, int pos) {
        int end = pos + len;
        if (v >= 0) {
            writePositiveInt(v, buf, end);
        } else {
            writePositiveLong(Integer.toUnsignedLong(v), buf, end);
        }
        return end;
    }

    static int writeInt64(long v, byte[] buf, int pos) {
        if (v == Long.MIN_VALUE) {
            System.arraycopy(MIN_LONG_BYTES, 0, buf, pos, 20);
            return pos + 20;
        }
        if (v < 0) {
            buf[pos++] = '-';
            v = -v;
        }
        int end = pos + positiveLongLength(v);
        writePositiveLong(v, buf, end);
        return end;
    }

    static int writeInt64WithLength(long v, int len, byte[] buf, int pos) {
        if (v == Long.MIN_VALUE) {
            System.arraycopy(MIN_LONG_BYTES, 0, buf, pos, 20);
            return pos + 20;
        }
        int end = pos + len;
        if (v < 0) {
            buf[pos] = '-';
            v = -v;
        }
        writePositiveLong(v, buf, end);
        return end;
    }

    static int writeUInt64(long v, byte[] buf, int pos) {
        if (v >= 0) {
            int end = pos + positiveLongLength(v);
            writePositiveLong(v, buf, end);
            return end;
        }
        int len = Long.compareUnsigned(v, TEN_POW_19_UNSIGNED) < 0 ? 19 : 20;
        return writeNegativeUInt64(v, len, buf, pos);
    }

    static int writeUInt64WithLength(long v, int len, byte[] buf, int pos) {
        if (v >= 0) {
            int end = pos + len;
            writePositiveLong(v, buf, end);
            return end;
        }
        return writeNegativeUInt64(v, len, buf, pos);
    }

    private static int writeNegativeUInt64(long v, int len, byte[] buf, int pos) {
        int end = pos + len;
        long q = Long.divideUnsigned(v, 100L);
        int r = (int) (v - q * 100L);
        int p = end - 2;
        SHORT_LE.set(buf, p, DIGIT_PAIRS[r]);
        writePositiveLong(q, buf, p);
        return end;
    }

    static int positiveIntLength(int v) {
        int t = ((32 - Integer.numberOfLeadingZeros(v | 1)) * 1233) >>> 12;
        return t + 1 - ((v - POW10_INT[t]) >>> 31);
    }

    static int positiveLongLength(long v) {
        int t = ((64 - Long.numberOfLeadingZeros(v | 1L)) * 1233) >>> 12;
        return t + 1 - (int) ((v - POW10_LONG[t]) >>> 63);
    }

    static void writePositiveInt(int v, byte[] buf, int end) {
        int p = end;
        while (v >= 100) {
            int q = v / 100;
            int r = v - q * 100;
            v = q;
            p -= 2;
            buf[p] = DIGIT_TENS_B[r];
            buf[p + 1] = DIGIT_ONES_B[r];
        }
        if (v >= 10) {
            p -= 2;
            buf[p] = DIGIT_TENS_B[v];
            buf[p + 1] = DIGIT_ONES_B[v];
        } else {
            buf[--p] = (byte) ('0' + v);
        }
    }

    static void writePositiveLong(long v, byte[] buf, int end) {
        int p = end;
        while (v > Integer.MAX_VALUE) {
            long q = v / 100L;
            int r = (int) (v - q * 100L);
            v = q;
            p -= 2;
            SHORT_LE.set(buf, p, DIGIT_PAIRS[r]);
        }
        writePositiveInt((int) v, buf, p);
    }

    // ---- Fast ASCII integer formatting into char[] ----

    static int writeInt32(int v, char[] buf, int pos) {
        if (v >= 0) {
            if (v < 10) {
                buf[pos] = (char) ('0' + v);
                return pos + 1;
            }
            if (v < 100) {
                buf[pos] = DIGIT_TENS[v];
                buf[pos + 1] = DIGIT_ONES[v];
                return pos + 2;
            }
            int end = pos + positiveIntLength(v);
            writePositiveInt(v, buf, end);
            return end;
        }
        if (v == Integer.MIN_VALUE) {
            System.arraycopy(MIN_INT_CHARS, 0, buf, pos, 11);
            return pos + 11;
        }
        buf[pos++] = '-';
        v = -v;
        if (v < 10) {
            buf[pos] = (char) ('0' + v);
            return pos + 1;
        }
        if (v < 100) {
            buf[pos] = DIGIT_TENS[v];
            buf[pos + 1] = DIGIT_ONES[v];
            return pos + 2;
        }
        int end = pos + positiveIntLength(v);
        writePositiveInt(v, buf, end);
        return end;
    }

    static int writeInt32WithLength(int v, int len, char[] buf, int pos) {
        if (v == Integer.MIN_VALUE) {
            System.arraycopy(MIN_INT_CHARS, 0, buf, pos, 11);
            return pos + 11;
        }
        int end = pos + len;
        if (v < 0) {
            buf[pos] = '-';
            v = -v;
        }
        writePositiveInt(v, buf, end);
        return end;
    }

    static int writeUInt32(int v, char[] buf, int pos) {
        if (v >= 0) {
            if (v < 10) {
                buf[pos] = (char) ('0' + v);
                return pos + 1;
            }
            if (v < 100) {
                buf[pos] = DIGIT_TENS[v];
                buf[pos + 1] = DIGIT_ONES[v];
                return pos + 2;
            }
            int end = pos + positiveIntLength(v);
            writePositiveInt(v, buf, end);
            return end;
        }
        long u = Integer.toUnsignedLong(v);
        int end = pos + 10;
        writePositiveLong(u, buf, end);
        return end;
    }

    static int writeUInt32WithLength(int v, int len, char[] buf, int pos) {
        int end = pos + len;
        if (v >= 0) {
            writePositiveInt(v, buf, end);
        } else {
            writePositiveLong(Integer.toUnsignedLong(v), buf, end);
        }
        return end;
    }

    static int writeInt64(long v, char[] buf, int pos) {
        if (v == Long.MIN_VALUE) {
            System.arraycopy(MIN_LONG_CHARS, 0, buf, pos, 20);
            return pos + 20;
        }
        if (v < 0) {
            buf[pos++] = '-';
            v = -v;
        }
        int end = pos + positiveLongLength(v);
        writePositiveLong(v, buf, end);
        return end;
    }

    static int writeInt64WithLength(long v, int len, char[] buf, int pos) {
        if (v == Long.MIN_VALUE) {
            System.arraycopy(MIN_LONG_CHARS, 0, buf, pos, 20);
            return pos + 20;
        }
        int end = pos + len;
        if (v < 0) {
            buf[pos] = '-';
            v = -v;
        }
        writePositiveLong(v, buf, end);
        return end;
    }

    static int writeUInt64(long v, char[] buf, int pos) {
        if (v >= 0) {
            int end = pos + positiveLongLength(v);
            writePositiveLong(v, buf, end);
            return end;
        }
        int len = Long.compareUnsigned(v, TEN_POW_19_UNSIGNED) < 0 ? 19 : 20;
        return writeNegativeUInt64(v, len, buf, pos);
    }

    static int writeUInt64WithLength(long v, int len, char[] buf, int pos) {
        if (v >= 0) {
            int end = pos + len;
            writePositiveLong(v, buf, end);
            return end;
        }
        return writeNegativeUInt64(v, len, buf, pos);
    }

    private static int writeNegativeUInt64(long v, int len, char[] buf, int pos) {
        int end = pos + len;
        long q = Long.divideUnsigned(v, 100L);
        int r = (int) (v - q * 100L);
        buf[end - 2] = DIGIT_TENS[r];
        buf[end - 1] = DIGIT_ONES[r];
        writePositiveLong(q, buf, end - 2);
        return end;
    }

    static void writePositiveInt(int v, char[] buf, int end) {
        int p = end;
        while (v >= 100) {
            int q = v / 100;
            int r = v - q * 100;
            v = q;
            p -= 2;
            buf[p] = DIGIT_TENS[r];
            buf[p + 1] = DIGIT_ONES[r];
        }
        if (v >= 10) {
            p -= 2;
            buf[p] = DIGIT_TENS[v];
            buf[p + 1] = DIGIT_ONES[v];
        } else {
            buf[--p] = (char) ('0' + v);
        }
    }

    static void writePositiveLong(long v, char[] buf, int end) {
        int p = end;
        while (v > Integer.MAX_VALUE) {
            long q = v / 100L;
            int r = (int) (v - q * 100L);
            v = q;
            p -= 2;
            buf[p] = DIGIT_TENS[r];
            buf[p + 1] = DIGIT_ONES[r];
        }
        writePositiveInt((int) v, buf, p);
    }

    // ---- Strict RFC 8259 number scanning & parsing ----

    static boolean isWhitespace(byte b) {
        return (CHAR_CLASS[b & 0xFF] & FLAG_WS) != 0;
    }

    static boolean isTokenDelimiter(byte b) {
        return (CHAR_CLASS[b & 0xFF] & FLAG_DELIM) != 0;
    }

    static boolean isWhitespace(char c) {
        return c <= ' ' && (CHAR_CLASS[c] & FLAG_WS) != 0;
    }

    static boolean isTokenDelimiter(char c) {
        return c < 128 && (CHAR_CLASS[c] & FLAG_DELIM) != 0;
    }

    /**
     * Scans one unquoted JSON number starting at {@code pos} in {@code s} per RFC 8259 Section 6
     * and verifies that it terminates cleanly at EOF or a valid JSON delimiter.
     *
     * @return index immediately after the scanned number
     */
    static int scanJsonNumber(String s, int pos, int limit) {
        int p = pos;
        if (p < limit && s.charAt(p) == '-') {
            p++;
        }
        if (p >= limit) {
            throw ProtoException.decodeError(
                "invalid JSON number at byte " + JsonCharStrings.utf8ByteOffset(s, pos));
        }
        char c = s.charAt(p);
        if (c == '0') {
            p++;
            if (p < limit && isDigit(s.charAt(p))) {
                throw ProtoException.decodeError(
                    "leading zero in JSON number at byte " + JsonCharStrings.utf8ByteOffset(s, pos));
            }
        } else if (c >= '1' && c <= '9') {
            p++;
            while (p < limit && isDigit(s.charAt(p))) {
                p++;
            }
        } else {
            throw ProtoException.decodeError(
                "invalid JSON number at byte " + JsonCharStrings.utf8ByteOffset(s, pos));
        }

        if (p < limit && s.charAt(p) == '.') {
            p++;
            if (p >= limit || !isDigit(s.charAt(p))) {
                throw ProtoException.decodeError(
                    "invalid fractional part in JSON number at byte "
                        + JsonCharStrings.utf8ByteOffset(s, pos));
            }
            p++;
            while (p < limit && isDigit(s.charAt(p))) {
                p++;
            }
        }

        if (p < limit && (s.charAt(p) == 'e' || s.charAt(p) == 'E')) {
            p++;
            if (p < limit && (s.charAt(p) == '+' || s.charAt(p) == '-')) {
                p++;
            }
            if (p >= limit || !isDigit(s.charAt(p))) {
                throw ProtoException.decodeError(
                    "invalid exponent in JSON number at byte "
                        + JsonCharStrings.utf8ByteOffset(s, pos));
            }
            p++;
            while (p < limit && isDigit(s.charAt(p))) {
                p++;
            }
        }

        if (p < limit && !isTokenDelimiter(s.charAt(p))) {
            throw ProtoException.decodeError(
                "invalid trailing character in JSON number at byte "
                    + JsonCharStrings.utf8ByteOffset(s, p));
        }
        return p;
    }

    /**
     * Scans one unquoted JSON number starting at {@code pos} per RFC 8259 Section 6 and verifies
     * that it terminates cleanly at EOF or a valid JSON delimiter.
     *
     * @return index immediately after the scanned number
     */
    static int scanJsonNumber(byte[] buf, int pos, int limit, int baseOffset) {
        int p = pos;
        if (p < limit && buf[p] == '-') {
            p++;
        }
        if (p >= limit) {
            throw ProtoException.decodeError("invalid JSON number at byte " + (pos - baseOffset));
        }
        byte b = buf[p];
        if (b == '0') {
            p++;
            if (p < limit && isDigit(buf[p])) {
                throw ProtoException.decodeError(
                    "leading zero in JSON number at byte " + (pos - baseOffset));
            }
        } else if (b >= '1' && b <= '9') {
            p++;
            while (p < limit && isDigit(buf[p])) {
                p++;
            }
        } else {
            throw ProtoException.decodeError("invalid JSON number at byte " + (pos - baseOffset));
        }

        if (p < limit && buf[p] == '.') {
            p++;
            if (p >= limit || !isDigit(buf[p])) {
                throw ProtoException.decodeError(
                    "invalid fractional part in JSON number at byte " + (pos - baseOffset));
            }
            p++;
            while (p < limit && isDigit(buf[p])) {
                p++;
            }
        }

        if (p < limit && (buf[p] == 'e' || buf[p] == 'E')) {
            p++;
            if (p < limit && (buf[p] == '+' || buf[p] == '-')) {
                p++;
            }
            if (p >= limit || !isDigit(buf[p])) {
                throw ProtoException.decodeError(
                    "invalid exponent in JSON number at byte " + (pos - baseOffset));
            }
            p++;
            while (p < limit && isDigit(buf[p])) {
                p++;
            }
        }

        if (p < limit && !isTokenDelimiter(buf[p])) {
            throw ProtoException.decodeError(
                "invalid trailing character in JSON number at byte " + (p - baseOffset));
        }
        return p;
    }

    static int parseInt32(byte[] buf, int start, int end, int errorPos) {
        return (int) parseExactInteger(buf, start, end, null, errorPos, false, true);
    }

    static int parseInt32(byte[] buf, int start, int end, String errSrc, int errPos) {
        return (int) parseExactInteger(buf, start, end, errSrc, errPos, false, true);
    }

    static int parseUInt32(byte[] buf, int start, int end, int errorPos) {
        return (int) parseExactInteger(buf, start, end, null, errorPos, true, true);
    }

    static int parseUInt32(byte[] buf, int start, int end, String errSrc, int errPos) {
        return (int) parseExactInteger(buf, start, end, errSrc, errPos, true, true);
    }

    static long parseInt64(byte[] buf, int start, int end, int errorPos) {
        return parseExactInteger(buf, start, end, null, errorPos, false, false);
    }

    static long parseInt64(byte[] buf, int start, int end, String errSrc, int errPos) {
        return parseExactInteger(buf, start, end, errSrc, errPos, false, false);
    }

    static long parseUInt64(byte[] buf, int start, int end, int errorPos) {
        return parseExactInteger(buf, start, end, null, errorPos, true, false);
    }

    static long parseUInt64(byte[] buf, int start, int end, String errSrc, int errPos) {
        return parseExactInteger(buf, start, end, errSrc, errPos, true, false);
    }

    static int parseMapKeyInt32(byte[] buf, int start, int end, int errorPos) {
        return (int) parseStrictDecimalInteger(buf, start, end, null, errorPos, false, true);
    }

    static int parseMapKeyInt32(String s, int start, int end, int errPos) {
        return (int) parseStrictDecimalIntegerStr(s, start, end, errPos, false, true);
    }

    static int parseMapKeyUInt32(byte[] buf, int start, int end, int errorPos) {
        return (int) parseStrictDecimalInteger(buf, start, end, null, errorPos, true, true);
    }

    static int parseMapKeyUInt32(String s, int start, int end, int errPos) {
        return (int) parseStrictDecimalIntegerStr(s, start, end, errPos, true, true);
    }

    static long parseMapKeyInt64(byte[] buf, int start, int end, int errorPos) {
        return parseStrictDecimalInteger(buf, start, end, null, errorPos, false, false);
    }

    static long parseMapKeyInt64(String s, int start, int end, int errPos) {
        return parseStrictDecimalIntegerStr(s, start, end, errPos, false, false);
    }

    static long parseMapKeyUInt64(byte[] buf, int start, int end, int errorPos) {
        return parseStrictDecimalInteger(buf, start, end, null, errorPos, true, false);
    }

    static long parseMapKeyUInt64(String s, int start, int end, int errPos) {
        return parseStrictDecimalIntegerStr(s, start, end, errPos, true, false);
    }

    static int parseMapKeyInt32(byte[] buf, int start, int end, String errSrc, int errPos) {
        return (int) parseStrictDecimalInteger(buf, start, end, errSrc, errPos, false, true);
    }

    static int parseMapKeyUInt32(byte[] buf, int start, int end, String errSrc, int errPos) {
        return (int) parseStrictDecimalInteger(buf, start, end, errSrc, errPos, true, true);
    }

    static long parseMapKeyInt64(byte[] buf, int start, int end, String errSrc, int errPos) {
        return parseStrictDecimalInteger(buf, start, end, errSrc, errPos, false, false);
    }

    static long parseMapKeyUInt64(byte[] buf, int start, int end, String errSrc, int errPos) {
        return parseStrictDecimalInteger(buf, start, end, errSrc, errPos, true, false);
    }

    static float parseFloat(byte[] buf, int start, int end, boolean quoted, int errorPos) {
        return parseFloat(buf, start, end, quoted, null, errorPos);
    }

    static float parseFloat(byte[] buf, int start, int end, boolean quoted, String errSrc, int errPos) {
        if (quoted) {
            int len = end - start;
            if (len == 3 && Arrays.equals(buf, start, end, NAN_BYTES, 0, 3)) {
                return Float.NaN;
            }
            if (len == 8 && Arrays.equals(buf, start, end, INFINITY_BYTES, 0, 8)) {
                return Float.POSITIVE_INFINITY;
            }
            if (len == 9 && Arrays.equals(buf, start, end, NEG_INFINITY_BYTES, 0, 9)) {
                return Float.NEGATIVE_INFINITY;
            }
            validateJsonNumberSlice(buf, start, end, errSrc, errPos);
        }
        float fast = JsonDoubles.tryParseFloat(buf, start, end);
        if (!Float.isNaN(fast)) {
            return fast;
        }
        String text = new String(buf, start, end - start, StandardCharsets.US_ASCII);
        float value = Float.parseFloat(text);
        if (!Float.isFinite(value)) {
            throw ProtoException.decodeError("float value out of range at byte " + errByte(errSrc, errPos));
        }
        return value;
    }

    static double parseDouble(byte[] buf, int start, int end, boolean quoted, int errorPos) {
        return parseDouble(buf, start, end, quoted, null, errorPos);
    }

    static double parseDouble(byte[] buf, int start, int end, boolean quoted, String errSrc, int errPos) {
        if (quoted) {
            int len = end - start;
            if (len == 3 && Arrays.equals(buf, start, end, NAN_BYTES, 0, 3)) {
                return Double.NaN;
            }
            if (len == 8 && Arrays.equals(buf, start, end, INFINITY_BYTES, 0, 8)) {
                return Double.POSITIVE_INFINITY;
            }
            if (len == 9 && Arrays.equals(buf, start, end, NEG_INFINITY_BYTES, 0, 9)) {
                return Double.NEGATIVE_INFINITY;
            }
            validateJsonNumberSlice(buf, start, end, errSrc, errPos);
        }
        double fast = JsonDoubles.tryParseDouble(buf, start, end);
        if (!Double.isNaN(fast)) {
            return fast;
        }
        String text = new String(buf, start, end - start, StandardCharsets.US_ASCII);
        double value = Double.parseDouble(text);
        if (!Double.isFinite(value)) {
            throw ProtoException.decodeError("double value out of range at byte " + errByte(errSrc, errPos));
        }
        return value;
    }

    private static long errByte(String errSrc, int errPos) {
        return errSrc == null ? errPos : JsonCharStrings.utf8ByteOffset(errSrc, errPos);
    }

    /**
     * Parses a strict RFC 8259 number slice as an exact integer without floating-point conversion.
     */
    private static long parseExactInteger(
        byte[] buf, int start, int end, String errSrc, int errPos, boolean unsigned, boolean bits32) {
        if (start >= end) {
            throw ProtoException.decodeError("empty JSON integer at byte " + errByte(errSrc, errPos));
        }
        int p = start;
        boolean negative = false;
        if (buf[p] == '-') {
            negative = true;
            p++;
            if (p >= end) {
                throw ProtoException.decodeError("invalid JSON integer at byte " + errByte(errSrc, errPos));
            }
        }

        int intStart = p;
        byte first = buf[p];
        if (first == '0') {
            p++;
            if (p < end && isDigit(buf[p])) {
                throw ProtoException.decodeError("leading zero in JSON number at byte " + errByte(errSrc, errPos));
            }
        } else if (first >= '1' && first <= '9') {
            p++;
            while (p < end && isDigit(buf[p])) {
                p++;
            }
        } else {
            throw ProtoException.decodeError("invalid JSON integer at byte " + errByte(errSrc, errPos));
        }
        int intEnd = p;

        // Fast path: plain decimal integer without fraction or exponent.
        if (p == end) {
            int intLen = intEnd - intStart;
            if (intLen == 1 && first == '0') {
                // Both "0" and "-0" represent exact zero for signed and unsigned.
                return 0L;
            }
            if (negative && unsigned) {
                throw ProtoException.decodeError(
                    "negative value for unsigned integer at byte " + errByte(errSrc, errPos));
            }
            int maxDigits = bits32 ? 10 : (unsigned ? 20 : 19);
            if (intLen > maxDigits) {
                throw ProtoException.decodeError("JSON integer out of range at byte " + errByte(errSrc, errPos));
            }
            long mag = 0L;
            for (int i = intStart; i < intEnd; i++) {
                int d = buf[i] - '0';
                if (Long.compareUnsigned(mag, UNSIGNED_LONG_MAX_DIV_10) > 0
                    || (mag == UNSIGNED_LONG_MAX_DIV_10 && d > 5)) {
                    throw ProtoException.decodeError(
                        "JSON integer out of range at byte " + errByte(errSrc, errPos));
                }
                mag = mag * 10L + d;
            }
            return finishInteger(mag, negative, unsigned, bits32, errSrc, errPos);
        }

        // General path: fractional part and/or exponent present.
        int fracStart = p;
        int fracEnd = p;
        if (p < end && buf[p] == '.') {
            p++;
            fracStart = p;
            if (p >= end || !isDigit(buf[p])) {
                throw ProtoException.decodeError(
                    "invalid fractional part in JSON number at byte " + errByte(errSrc, errPos));
            }
            p++;
            while (p < end && isDigit(buf[p])) {
                p++;
            }
            fracEnd = p;
        }

        long exp = 0L;
        if (p < end && (buf[p] == 'e' || buf[p] == 'E')) {
            p++;
            boolean expNeg = false;
            if (p < end && (buf[p] == '+' || buf[p] == '-')) {
                expNeg = (buf[p] == '-');
                p++;
            }
            if (p >= end || !isDigit(buf[p])) {
                throw ProtoException.decodeError(
                    "invalid exponent in JSON number at byte " + errByte(errSrc, errPos));
            }
            long expMag = 0L;
            while (p < end && isDigit(buf[p])) {
                if (expMag < EXP_CAP) {
                    expMag = expMag * 10L + (buf[p] - '0');
                }
                p++;
            }
            exp = expNeg ? -expMag : expMag;
        }

        if (p != end) {
            throw ProtoException.decodeError("invalid JSON integer at byte " + errByte(errSrc, errPos));
        }

        int intLen = intEnd - intStart;
        int fracLen = fracEnd - fracStart;
        int firstNz = -1;
        int lastNz = -1;
        for (int i = 0; i < intLen; i++) {
            if (buf[intStart + i] != '0') {
                if (firstNz < 0) {
                    firstNz = i;
                }
                lastNz = i;
            }
        }
        for (int i = 0; i < fracLen; i++) {
            if (buf[fracStart + i] != '0') {
                int idx = intLen + i;
                if (firstNz < 0) {
                    firstNz = idx;
                }
                lastNz = idx;
            }
        }
        if (firstNz < 0) {
            // Mathematically zero (e.g. -0.0, 0e999999999, 0.00e-999999999).
            return 0L;
        }

        long pointPos = (long) intLen + exp;
        long trailingZeros = pointPos - (lastNz + 1L);
        if (trailingZeros < 0L) {
            throw ProtoException.decodeError("non-integer JSON number at byte " + errByte(errSrc, errPos));
        }
        if (negative && unsigned) {
            throw ProtoException.decodeError(
                "negative value for unsigned integer at byte " + errByte(errSrc, errPos));
        }

        int sigDigits = (lastNz - firstNz) + 1;
        long totalDigits = sigDigits + trailingZeros;
        int maxDigits = bits32 ? 10 : (unsigned ? 20 : 19);
        if (totalDigits > maxDigits) {
            throw ProtoException.decodeError("JSON integer out of range at byte " + errByte(errSrc, errPos));
        }

        long mag = 0L;
        for (int idx = firstNz; idx <= lastNz; idx++) {
            int d = (idx < intLen ? buf[intStart + idx] : buf[fracStart + (idx - intLen)]) - '0';
            if (Long.compareUnsigned(mag, UNSIGNED_LONG_MAX_DIV_10) > 0
                || (mag == UNSIGNED_LONG_MAX_DIV_10 && d > 5)) {
                throw ProtoException.decodeError("JSON integer out of range at byte " + errByte(errSrc, errPos));
            }
            mag = mag * 10L + d;
        }
        for (int t = 0; t < (int) trailingZeros; t++) {
            if (Long.compareUnsigned(mag, UNSIGNED_LONG_MAX_DIV_10) > 0) {
                throw ProtoException.decodeError("JSON integer out of range at byte " + errByte(errSrc, errPos));
            }
            mag = mag * 10L;
        }
        return finishInteger(mag, negative, unsigned, bits32, errSrc, errPos);
    }

    private static ProtoException decodeErrorAt(String prefix, String errSrc, int errPos) {
        return ProtoException.decodeError(prefix + errByte(errSrc, errPos));
    }

    /**
     * Parses a strict canonical decimal integer map key (no whitespace, {@code +}, decimals,
     * exponents, or leading zeros; unsigned keys reject {@code -}).
     */
    private static long parseStrictDecimalInteger(
        byte[] buf, int start, int end, String errSrc, int errPos, boolean unsigned, boolean bits32) {
        if (start >= end) {
            throw decodeErrorAt("empty integer map key at byte ", errSrc, errPos);
        }
        int p = start;
        boolean negative = false;
        if (buf[p] == '-') {
            if (unsigned) {
                throw decodeErrorAt("negative unsigned integer map key at byte ", errSrc, errPos);
            }
            negative = true;
            p++;
            if (p >= end) {
                throw decodeErrorAt("invalid integer map key at byte ", errSrc, errPos);
            }
        }
        int intStart = p;
        byte first = buf[p];
        if (first == '0') {
            p++;
            if (negative || p != end) {
                throw decodeErrorAt("invalid integer map key at byte ", errSrc, errPos);
            }
            return 0L;
        }
        if (first < '1' || first > '9') {
            throw decodeErrorAt("invalid integer map key at byte ", errSrc, errPos);
        }
        int intLen = end - intStart;
        int maxDigits = bits32 ? 10 : (unsigned ? 20 : 19);
        long mag = 0L;
        for (int i = intStart; i < end; i++) {
            byte b = buf[i];
            if (!isDigit(b)) {
                throw decodeErrorAt("invalid integer map key at byte ", errSrc, errPos);
            }
            if (intLen > maxDigits) {
                continue; // keep checking characters so syntax errors vs range are clean
            }
            int d = b - '0';
            if (Long.compareUnsigned(mag, UNSIGNED_LONG_MAX_DIV_10) > 0
                || (mag == UNSIGNED_LONG_MAX_DIV_10 && d > 5)) {
                throw decodeErrorAt("integer map key out of range at byte ", errSrc, errPos);
            }
            mag = mag * 10L + d;
        }
        if (intLen > maxDigits) {
            throw decodeErrorAt("integer map key out of range at byte ", errSrc, errPos);
        }
        return finishInteger(mag, negative, unsigned, bits32, errSrc, errPos);
    }

    private static long parseStrictDecimalIntegerStr(
        String s, int start, int end, int errPos, boolean unsigned, boolean bits32) {
        if (start >= end) {
            throw decodeErrorAt("empty integer map key at byte ", s, errPos);
        }
        int p = start;
        boolean negative = false;
        if (s.charAt(p) == '-') {
            if (unsigned) {
                throw decodeErrorAt("negative unsigned integer map key at byte ", s, errPos);
            }
            negative = true;
            p++;
            if (p >= end) {
                throw decodeErrorAt("invalid integer map key at byte ", s, errPos);
            }
        }
        int intStart = p;
        char first = s.charAt(p);
        if (first == '0') {
            p++;
            if (negative || p != end) {
                throw decodeErrorAt("invalid integer map key at byte ", s, errPos);
            }
            return 0L;
        }
        if (first < '1' || first > '9') {
            throw decodeErrorAt("invalid integer map key at byte ", s, errPos);
        }
        int intLen = end - intStart;
        int maxDigits = bits32 ? 10 : (unsigned ? 20 : 19);
        long mag = 0L;
        for (int i = intStart; i < end; i++) {
            char c = s.charAt(i);
            if (!isDigit(c)) {
                throw decodeErrorAt("invalid integer map key at byte ", s, errPos);
            }
            if (intLen > maxDigits) {
                continue;
            }
            int d = c - '0';
            if (Long.compareUnsigned(mag, UNSIGNED_LONG_MAX_DIV_10) > 0
                || (mag == UNSIGNED_LONG_MAX_DIV_10 && d > 5)) {
                throw decodeErrorAt("integer map key out of range at byte ", s, errPos);
            }
            mag = mag * 10L + d;
        }
        if (intLen > maxDigits) {
            throw decodeErrorAt("integer map key out of range at byte ", s, errPos);
        }
        return finishInteger(mag, negative, unsigned, bits32, s, errPos);
    }

    private static long finishInteger(
        long mag, boolean negative, boolean unsigned, boolean bits32, String errSrc, int errPos) {
        if (bits32) {
            if (unsigned) {
                if (Long.compareUnsigned(mag, 0xFFFF_FFFFL) > 0) {
                    throw ProtoException.decodeError(
                        "uint32 value out of range at byte " + errByte(errSrc, errPos));
                }
                return mag;
            }
            if (negative) {
                if (Long.compareUnsigned(mag, 0x8000_0000L) > 0) {
                    throw ProtoException.decodeError("int32 value out of range at byte " + errByte(errSrc, errPos));
                }
                return -mag;
            }
            if (Long.compareUnsigned(mag, Integer.MAX_VALUE) > 0) {
                throw ProtoException.decodeError("int32 value out of range at byte " + errByte(errSrc, errPos));
            }
            return mag;
        }
        if (unsigned) {
            return mag;
        }
        if (negative) {
            if (Long.compareUnsigned(mag, Long.MIN_VALUE) > 0) {
                throw ProtoException.decodeError("int64 value out of range at byte " + errByte(errSrc, errPos));
            }
            return -mag;
        }
        if (mag < 0L) {
            throw ProtoException.decodeError("int64 value out of range at byte " + errByte(errSrc, errPos));
        }
        return mag;
    }

    private static void validateJsonNumberSlice(byte[] buf, int start, int end, String errSrc, int errPos) {
        int p = start;
        if (p < end && buf[p] == '-') {
            p++;
        }
        if (p >= end) {
            throw ProtoException.decodeError("invalid JSON number at byte " + errByte(errSrc, errPos));
        }
        byte b = buf[p];
        if (b == '0') {
            p++;
            if (p < end && isDigit(buf[p])) {
                throw ProtoException.decodeError("leading zero in JSON number at byte " + errByte(errSrc, errPos));
            }
        } else if (b >= '1' && b <= '9') {
            p++;
            while (p < end && isDigit(buf[p])) {
                p++;
            }
        } else {
            throw ProtoException.decodeError("invalid JSON number at byte " + errByte(errSrc, errPos));
        }

        if (p < end && buf[p] == '.') {
            p++;
            if (p >= end || !isDigit(buf[p])) {
                throw ProtoException.decodeError(
                    "invalid fractional part in JSON number at byte " + errByte(errSrc, errPos));
            }
            p++;
            while (p < end && isDigit(buf[p])) {
                p++;
            }
        }

        if (p < end && (buf[p] == 'e' || buf[p] == 'E')) {
            p++;
            if (p < end && (buf[p] == '+' || buf[p] == '-')) {
                p++;
            }
            if (p >= end || !isDigit(buf[p])) {
                throw ProtoException.decodeError(
                    "invalid exponent in JSON number at byte " + errByte(errSrc, errPos));
            }
            p++;
            while (p < end && isDigit(buf[p])) {
                p++;
            }
        }

        if (p != end) {
            throw ProtoException.decodeError("invalid JSON number at byte " + errByte(errSrc, errPos));
        }
    }

    private static boolean isDigit(byte b) {
        return b >= '0' && b <= '9';
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }
}

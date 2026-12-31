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

/**
 * Package-private zero-allocation IEEE-754 floating-point ASCII formatter implementing Raffaello
 * Giulietti's Schubfach algorithm with standard Java 21 APIs only.
 *
 * <p>Guarantees character-for-character parity with {@link Double#toString(double)} and
 * {@link Float#toString(float)} for all finite IEEE-754 values, reusing the shared 128-bit power
 * of 5 table in {@link JsonDoubleTables}.
 *
 * @author Rawvoid
 */
final class JsonDoubleWriter {

    private static final int DOUBLE_Q_MIN = -1074;
    private static final long DOUBLE_C_MIN = 1L << 52;
    private static final long DOUBLE_MANT_MASK = 0x000F_FFFF_FFFF_FFFFL;
    private static final long DOUBLE_C_TINY = 3L;

    private static final int FLOAT_Q_MIN = -149;
    private static final int FLOAT_C_MIN = 1 << 23;
    private static final int FLOAT_MANT_MASK = 0x007F_FFFF;
    private static final int FLOAT_C_TINY = 8;

    private JsonDoubleWriter() {
    }

    /**
     * Formats a finite {@code double} into {@code buf} starting at {@code pos} with exact
     * byte-for-byte parity with {@link Double#toString(double)}.
     *
     * <p>Preconditions: {@code Double.isFinite(v)} and
     * {@code buf.length - pos >= JsonDoubles.MAX_DOUBLE_BYTES}.
     *
     * @param v finite double value
     * @param buf destination ASCII byte buffer
     * @param pos start write position in {@code buf}
     * @return updated position immediately after the written ASCII bytes
     */
    static int writeDouble(double v, byte[] buf, int pos) {
        long bits = Double.doubleToRawLongBits(v);
        if (bits < 0L) {
            buf[pos++] = '-';
            bits &= 0x7FFF_FFFF_FFFF_FFFFL;
        }
        if (bits == 0L) {
            buf[pos] = '0';
            buf[pos + 1] = '.';
            buf[pos + 2] = '0';
            return pos + 3;
        }

        int bq = (int) (bits >>> 52);
        long t = bits & DOUBLE_MANT_MASK;
        long c;
        int q;
        if (bq > 0) {
            q = bq - 1075;
            c = DOUBLE_C_MIN | t;
            int shift = -q;
            if (shift > 0 && shift < 53) {
                long f = c >>> shift;
                if ((f << shift) == c) {
                    if (f < 10_000_000L) {
                        int iv = (int) f;
                        int len = JsonNumbers.positiveIntLength(iv);
                        int end = pos + len;
                        JsonNumbers.writePositiveInt(iv, buf, end);
                        buf[end] = '.';
                        buf[end + 1] = '0';
                        return end + 2;
                    }
                    return toCharsDouble(f, 0, buf, pos);
                }
            }
        } else {
            c = t;
            q = DOUBLE_Q_MIN;
        }

        int out = (int) c & 1;
        long cb = c << 2;
        long cbr = cb + 2L;
        long cbl;
        int k;
        if (c != DOUBLE_C_MIN || q == DOUBLE_Q_MIN) {
            cbl = cb - 2L;
            k = flog10pow2(q);
        } else {
            cbl = cb - 1L;
            k = flog10threeQuartersPow2(q);
        }

        int e = -k;
        int h = q + flog2pow10(e) + 1;
        if (c < DOUBLE_C_TINY) {
            // Subnormals c == 1 or 2 have < 10 scaled significand; multiply by 10 to preserve
            // at least 2 significant digits as required by Double.toString without needing e = 325.
            cb *= 10L;
            cbl *= 10L;
            cbr *= 10L;
            k--;
        }

        long g1 = JsonDoubleTables.pow5CeilHi(e);
        long g0 = JsonDoubleTables.pow5CeilLo(e);

        long vb = rop(g1, g0, cb << h);
        long vbl = rop(g1, g0, cbl << h);
        long vbr = rop(g1, g0, cbr << h);
        return selectAndFormatDouble(vb, vbl + out, vbr - out, k, buf, pos);
    }

    private static int selectAndFormatDouble(
        long vb, long lower, long upper, int k, byte[] buf, int pos) {
        long s = vb >>> 2;
        long chosen = 0L;
        int e = k;
        if (s >= 100L) {
            long sp = s / 10L;
            long sp10 = sp * 10L;
            boolean upin = lower <= (sp10 << 2);
            boolean wpin = ((sp10 + 10L) << 2) <= upper;
            if (upin != wpin) {
                chosen = upin ? sp : sp + 1L;
                e = k + 1;
            }
        }
        if (chosen == 0L) {
            long tp = s + 1L;
            boolean uin = lower <= (s << 2);
            boolean win = (tp << 2) <= upper;
            if (uin != win) {
                chosen = uin ? s : tp;
            } else {
                long cmp = vb - ((s + tp) << 1);
                chosen = (cmp < 0L || (cmp == 0L && (s & 1L) == 0L)) ? s : tp;
            }
        }
        return toCharsDouble(chosen, e, buf, pos);
    }

    /**
     * Formats a finite {@code float} into {@code buf} starting at {@code pos} with exact
     * byte-for-byte parity with {@link Float#toString(float)}.
     *
     * <p>Preconditions: {@code Float.isFinite(v)} and
     * {@code buf.length - pos >= JsonDoubles.MAX_FLOAT_BYTES}.
     *
     * @param v finite float value
     * @param buf destination ASCII byte buffer
     * @param pos start write position in {@code buf}
     * @return updated position immediately after the written ASCII bytes
     */
    static int writeFloat(float v, byte[] buf, int pos) {
        int bits = Float.floatToRawIntBits(v);
        if (bits < 0) {
            buf[pos++] = '-';
            bits &= 0x7FFF_FFFF;
        }
        if (bits == 0) {
            buf[pos] = '0';
            buf[pos + 1] = '.';
            buf[pos + 2] = '0';
            return pos + 3;
        }

        int bq = bits >>> 23;
        int t = bits & FLOAT_MANT_MASK;
        int c;
        int q;
        if (bq > 0) {
            q = bq - 150;
            c = FLOAT_C_MIN | t;
            int shift = -q;
            if (shift > 0 && shift < 24) {
                int f = c >>> shift;
                if ((f << shift) == c) {
                    // Since c < 2^24 and shift >= 1, 1 <= f < 2^23 = 8,388,608 < 10^7.
                    int len = JsonNumbers.positiveIntLength(f);
                    int end = pos + len;
                    JsonNumbers.writePositiveInt(f, buf, end);
                    buf[end] = '.';
                    buf[end + 1] = '0';
                    return end + 2;
                }
            }
        } else {
            c = t;
            q = FLOAT_Q_MIN;
        }

        int out = c & 1;
        long cb = (long) c << 2;
        long cbr = cb + 2L;
        long cbl;
        int k;
        if (c != FLOAT_C_MIN || q == FLOAT_Q_MIN) {
            cbl = cb - 2L;
            k = flog10pow2(q);
        } else {
            cbl = cb - 1L;
            k = flog10threeQuartersPow2(q);
        }

        int e = -k;
        int h = q + flog2pow10(e) + 1;
        if (c < FLOAT_C_TINY) {
            // Subnormals 1 <= c <= 7 have < 10 scaled significand; multiply by 10 to preserve
            // at least 2 significant digits as required by Float.toString.
            cb *= 10L;
            cbl *= 10L;
            cbr *= 10L;
            k--;
        }

        long g1 = JsonDoubleTables.pow5CeilHi(e);
        long g0 = JsonDoubleTables.pow5CeilLo(e);

        long vb = rop(g1, g0, cb << h);
        long vbl = rop(g1, g0, cbl << h);
        long vbr = rop(g1, g0, cbr << h);
        return selectAndFormatFloat(vb, vbl + out, vbr - out, k, buf, pos);
    }

    private static int selectAndFormatFloat(
        long vb, long lower, long upper, int k, byte[] buf, int pos) {
        int s = (int) (vb >>> 2);
        int chosen = 0;
        int e = k;
        if (s >= 100) {
            int sp = s / 10;
            int sp10 = sp * 10;
            boolean upin = lower <= ((long) sp10 << 2);
            boolean wpin = ((long) (sp10 + 10) << 2) <= upper;
            if (upin != wpin) {
                chosen = upin ? sp : sp + 1;
                e = k + 1;
            }
        }
        if (chosen == 0) {
            int tp = s + 1;
            boolean uin = lower <= ((long) s << 2);
            boolean win = ((long) tp << 2) <= upper;
            if (uin != win) {
                chosen = uin ? s : tp;
            } else {
                long cmp = vb - ((long) (s + tp) << 1);
                chosen = (cmp < 0L || (cmp == 0L && (s & 1) == 0)) ? s : tp;
            }
        }
        return toCharsFloat(chosen, e, buf, pos);
    }

    /**
     * Computes round-to-odd of {@code p * (g1 * 2^64 + g0) / 2^128}, where unsigned
     * {@code (g1, g0)} is {@code ceil(10^e * 2^(127 - floor(log2(10^e))))} and {@code p < 2^59}.
     */
    private static long rop(long g1, long g0, long p) {
        long x1 = Math.unsignedMultiplyHigh(g0, p);
        long y0 = g1 * p;
        long y1 = Math.unsignedMultiplyHigh(g1, p);
        long sum = y0 + x1;
        long z = y1 + (Long.compareUnsigned(sum, y0) < 0 ? 1L : 0L);
        return z | ((sum | -sum) >>> 63);
    }

    private static int toCharsDouble(long f, int e, byte[] buf, int pos) {
        long q = f / 10L;
        if (f == q * 10L) {
            long packed = trimTrailingZerosLong(q);
            f = packed & 0x00FF_FFFF_FFFF_FFFFL;
            e += (int) (packed >>> 56);
        }
        int len = JsonNumbers.positiveLongLength(f);
        int exp = e + len - 1;

        if (exp >= 0 && exp <= 6) {
            int intDigits = exp + 1;
            if (len <= intDigits) {
                JsonNumbers.writePositiveInt((int) f, buf, pos + len);
                int p = pos + len;
                int zerosEnd = pos + intDigits;
                while (p < zerosEnd) {
                    buf[p++] = '0';
                }
                buf[p] = '.';
                buf[p + 1] = '0';
                return p + 2;
            }
            int end = pos + len + 1;
            JsonNumbers.writePositiveLong(f, buf, end);
            for (int i = 0; i < intDigits; i++) {
                buf[pos + i] = buf[pos + i + 1];
            }
            buf[pos + intDigits] = '.';
            return end;
        }
        if (exp >= -3 && exp < 0) {
            buf[pos++] = '0';
            buf[pos++] = '.';
            for (int i = -1; i > exp; i--) {
                buf[pos++] = '0';
            }
            int end = pos + len;
            JsonNumbers.writePositiveLong(f, buf, end);
            return end;
        }

        return toCharsDoubleScientific(f, len, exp, buf, pos);
    }

    /**
     * Strips remaining trailing decimal zeros from {@code f = orig / 10} where {@code 1 <= f < 10^16}
     * (at most 15 remaining zeros), returning {@code ((long) totalTrimmedZeros << 56) | trimmed}.
     */
    private static long trimTrailingZerosLong(long f) {
        int zeros = 1;
        if (f >= 100_000_000L) {
            long q = f / 100_000_000L;
            if (f == q * 100_000_000L) {
                f = q;
                zeros += 8;
            }
        }
        if (f >= 10_000L) {
            long q = f / 10_000L;
            if (f == q * 10_000L) {
                f = q;
                zeros += 4;
            }
        }
        if (f >= 100L) {
            long q = f / 100L;
            if (f == q * 100L) {
                f = q;
                zeros += 2;
            }
        }
        if (f >= 10L) {
            long q = f / 10L;
            if (f == q * 10L) {
                f = q;
                zeros++;
            }
        }
        return ((long) zeros << 56) | f;
    }

    private static int toCharsDoubleScientific(long f, int len, int exp, byte[] buf, int pos) {
        if (len == 1) {
            buf[pos] = (byte) ('0' + f);
            buf[pos + 1] = '.';
            buf[pos + 2] = '0';
            pos += 3;
        } else {
            int end = pos + len + 1;
            JsonNumbers.writePositiveLong(f, buf, end);
            buf[pos] = buf[pos + 1];
            buf[pos + 1] = '.';
            pos = end;
        }
        return writeExponent(exp, buf, pos);
    }

    private static int toCharsFloat(int f, int e, byte[] buf, int pos) {
        int q = f / 10;
        if (f == q * 10) {
            int packed = trimTrailingZerosInt(q);
            f = packed & 0x0FFF_FFFF;
            e += packed >>> 28;
        }
        int len = JsonNumbers.positiveIntLength(f);
        int exp = e + len - 1;

        if (exp >= 0 && exp <= 6) {
            int intDigits = exp + 1;
            if (len <= intDigits) {
                JsonNumbers.writePositiveInt(f, buf, pos + len);
                int p = pos + len;
                int zerosEnd = pos + intDigits;
                while (p < zerosEnd) {
                    buf[p++] = '0';
                }
                buf[p] = '.';
                buf[p + 1] = '0';
                return p + 2;
            }
            int end = pos + len + 1;
            JsonNumbers.writePositiveInt(f, buf, end);
            for (int i = 0; i < intDigits; i++) {
                buf[pos + i] = buf[pos + i + 1];
            }
            buf[pos + intDigits] = '.';
            return end;
        }
        if (exp >= -3 && exp < 0) {
            buf[pos++] = '0';
            buf[pos++] = '.';
            for (int i = -1; i > exp; i--) {
                buf[pos++] = '0';
            }
            int end = pos + len;
            JsonNumbers.writePositiveInt(f, buf, end);
            return end;
        }

        return toCharsFloatScientific(f, len, exp, buf, pos);
    }

    /**
     * Strips remaining trailing decimal zeros from {@code f = orig / 10} where {@code 1 <= f < 10^8}
     * (at most 7 remaining zeros), returning {@code (totalTrimmedZeros << 28) | trimmed}.
     */
    private static int trimTrailingZerosInt(int f) {
        int zeros = 1;
        if (f >= 10_000) {
            int q = f / 10_000;
            if (f == q * 10_000) {
                f = q;
                zeros += 4;
            }
        }
        if (f >= 100) {
            int q = f / 100;
            if (f == q * 100) {
                f = q;
                zeros += 2;
            }
        }
        if (f >= 10) {
            int q = f / 10;
            if (f == q * 10) {
                f = q;
                zeros++;
            }
        }
        return (zeros << 28) | f;
    }

    private static int toCharsFloatScientific(int f, int len, int exp, byte[] buf, int pos) {
        if (len == 1) {
            buf[pos] = (byte) ('0' + f);
            buf[pos + 1] = '.';
            buf[pos + 2] = '0';
            pos += 3;
        } else {
            int end = pos + len + 1;
            JsonNumbers.writePositiveInt(f, buf, end);
            buf[pos] = buf[pos + 1];
            buf[pos + 1] = '.';
            pos = end;
        }
        return writeExponent(exp, buf, pos);
    }

    private static int writeExponent(int exp, byte[] buf, int pos) {
        buf[pos++] = 'E';
        if (exp < 0) {
            buf[pos++] = '-';
            exp = -exp;
        }
        if (exp >= 100) {
            int h = exp / 100;
            buf[pos++] = (byte) ('0' + h);
            exp -= h * 100;
            JsonNumbers.SHORT_LE.set(buf, pos, JsonNumbers.DIGIT_PAIRS[exp]);
            return pos + 2;
        }
        if (exp >= 10) {
            JsonNumbers.SHORT_LE.set(buf, pos, JsonNumbers.DIGIT_PAIRS[exp]);
            return pos + 2;
        }
        buf[pos++] = (byte) ('0' + exp);
        return pos;
    }

    /** Exact {@code floor(e * log10(2))} for {@code -2620 <= e <= 2620}. */
    private static int flog10pow2(int e) {
        return (e * 315_653) >> 20;
    }

    /** Exact {@code floor(e * log10(2) + log10(3/4))} for {@code -2111 <= e <= 2111}. */
    private static int flog10threeQuartersPow2(int e) {
        return (e * 315_653 - 131_008) >> 20;
    }

    /** Exact {@code floor(e * log2(10))} for {@code -1233 <= e <= 1233}. */
    private static int flog2pow10(int e) {
        return (e * 1_741_647) >> 19;
    }

    /**
     * Formats a finite {@code double} directly into {@code buf} starting at {@code pos} with exact
     * character-for-character parity with {@link Double#toString(double)}.
     *
     * <p>Preconditions: {@code Double.isFinite(v)} and
     * {@code buf.length - pos >= JsonDoubles.MAX_DOUBLE_BYTES}.
     *
     * @param v finite double value
     * @param buf destination char buffer
     * @param pos start write position in {@code buf}
     * @return updated position immediately after the written ASCII characters
     */
    static int writeDouble(double v, char[] buf, int pos) {
        long bits = Double.doubleToRawLongBits(v);
        if (bits < 0L) {
            buf[pos++] = '-';
            bits &= 0x7FFF_FFFF_FFFF_FFFFL;
        }
        if (bits == 0L) {
            buf[pos] = '0';
            buf[pos + 1] = '.';
            buf[pos + 2] = '0';
            return pos + 3;
        }

        int bq = (int) (bits >>> 52);
        long t = bits & DOUBLE_MANT_MASK;
        long c;
        int q;
        if (bq > 0) {
            q = bq - 1075;
            c = DOUBLE_C_MIN | t;
            int shift = -q;
            if (shift > 0 && shift < 53) {
                long f = c >>> shift;
                if ((f << shift) == c) {
                    if (f < 10_000_000L) {
                        int iv = (int) f;
                        int len = JsonNumbers.positiveIntLength(iv);
                        int end = pos + len;
                        JsonNumbers.writePositiveInt(iv, buf, end);
                        buf[end] = '.';
                        buf[end + 1] = '0';
                        return end + 2;
                    }
                    return toCharsDouble(f, 0, buf, pos);
                }
            }
        } else {
            c = t;
            q = DOUBLE_Q_MIN;
        }

        int out = (int) c & 1;
        long cb = c << 2;
        long cbr = cb + 2L;
        long cbl;
        int k;
        if (c != DOUBLE_C_MIN || q == DOUBLE_Q_MIN) {
            cbl = cb - 2L;
            k = flog10pow2(q);
        } else {
            cbl = cb - 1L;
            k = flog10threeQuartersPow2(q);
        }

        int e = -k;
        int h = q + flog2pow10(e) + 1;
        if (c < DOUBLE_C_TINY) {
            cb *= 10L;
            cbl *= 10L;
            cbr *= 10L;
            k--;
        }

        long g1 = JsonDoubleTables.pow5CeilHi(e);
        long g0 = JsonDoubleTables.pow5CeilLo(e);

        long vb = rop(g1, g0, cb << h);
        long vbl = rop(g1, g0, cbl << h);
        long vbr = rop(g1, g0, cbr << h);
        return selectAndFormatDouble(vb, vbl + out, vbr - out, k, buf, pos);
    }

    private static int selectAndFormatDouble(
        long vb, long lower, long upper, int k, char[] buf, int pos) {
        long s = vb >>> 2;
        long chosen = 0L;
        int e = k;
        if (s >= 100L) {
            long sp = s / 10L;
            long sp10 = sp * 10L;
            boolean upin = lower <= (sp10 << 2);
            boolean wpin = ((sp10 + 10L) << 2) <= upper;
            if (upin != wpin) {
                chosen = upin ? sp : sp + 1L;
                e = k + 1;
            }
        }
        if (chosen == 0L) {
            long tp = s + 1L;
            boolean uin = lower <= (s << 2);
            boolean win = (tp << 2) <= upper;
            if (uin != win) {
                chosen = uin ? s : tp;
            } else {
                long cmp = vb - ((s + tp) << 1);
                chosen = (cmp < 0L || (cmp == 0L && (s & 1L) == 0L)) ? s : tp;
            }
        }
        return toCharsDouble(chosen, e, buf, pos);
    }

    private static int toCharsDouble(long f, int e, char[] buf, int pos) {
        long q = f / 10L;
        if (f == q * 10L) {
            long packed = trimTrailingZerosLong(q);
            f = packed & 0x00FF_FFFF_FFFF_FFFFL;
            e += (int) (packed >>> 56);
        }
        int len = JsonNumbers.positiveLongLength(f);
        int exp = e + len - 1;

        if (exp >= 0 && exp <= 6) {
            int intDigits = exp + 1;
            if (len <= intDigits) {
                JsonNumbers.writePositiveInt((int) f, buf, pos + len);
                int p = pos + len;
                int zerosEnd = pos + intDigits;
                while (p < zerosEnd) {
                    buf[p++] = '0';
                }
                buf[p] = '.';
                buf[p + 1] = '0';
                return p + 2;
            }
            int end = pos + len + 1;
            JsonNumbers.writePositiveLong(f, buf, end);
            for (int i = 0; i < intDigits; i++) {
                buf[pos + i] = buf[pos + i + 1];
            }
            buf[pos + intDigits] = '.';
            return end;
        }
        if (exp >= -3 && exp < 0) {
            buf[pos++] = '0';
            buf[pos++] = '.';
            for (int i = -1; i > exp; i--) {
                buf[pos++] = '0';
            }
            int end = pos + len;
            JsonNumbers.writePositiveLong(f, buf, end);
            return end;
        }

        return toCharsDoubleScientific(f, len, exp, buf, pos);
    }

    private static int toCharsDoubleScientific(long f, int len, int exp, char[] buf, int pos) {
        if (len == 1) {
            buf[pos] = (char) ('0' + f);
            buf[pos + 1] = '.';
            buf[pos + 2] = '0';
            pos += 3;
        } else {
            int end = pos + len + 1;
            JsonNumbers.writePositiveLong(f, buf, end);
            buf[pos] = buf[pos + 1];
            buf[pos + 1] = '.';
            pos = end;
        }
        return writeExponent(exp, buf, pos);
    }

    /**
     * Formats a finite {@code float} directly into {@code buf} starting at {@code pos} with exact
     * character-for-character parity with {@link Float#toString(float)}.
     *
     * <p>Preconditions: {@code Float.isFinite(v)} and
     * {@code buf.length - pos >= JsonDoubles.MAX_FLOAT_BYTES}.
     *
     * @param v finite float value
     * @param buf destination char buffer
     * @param pos start write position in {@code buf}
     * @return updated position immediately after the written ASCII characters
     */
    static int writeFloat(float v, char[] buf, int pos) {
        int bits = Float.floatToRawIntBits(v);
        if (bits < 0) {
            buf[pos++] = '-';
            bits &= 0x7FFF_FFFF;
        }
        if (bits == 0) {
            buf[pos] = '0';
            buf[pos + 1] = '.';
            buf[pos + 2] = '0';
            return pos + 3;
        }

        int bq = bits >>> 23;
        int t = bits & FLOAT_MANT_MASK;
        int c;
        int q;
        if (bq > 0) {
            q = bq - 150;
            c = FLOAT_C_MIN | t;
            int shift = -q;
            if (shift > 0 && shift < 24) {
                int f = c >>> shift;
                if ((f << shift) == c) {
                    int len = JsonNumbers.positiveIntLength(f);
                    int end = pos + len;
                    JsonNumbers.writePositiveInt(f, buf, end);
                    buf[end] = '.';
                    buf[end + 1] = '0';
                    return end + 2;
                }
            }
        } else {
            c = t;
            q = FLOAT_Q_MIN;
        }

        int out = c & 1;
        long cb = (long) c << 2;
        long cbr = cb + 2L;
        long cbl;
        int k;
        if (c != FLOAT_C_MIN || q == FLOAT_Q_MIN) {
            cbl = cb - 2L;
            k = flog10pow2(q);
        } else {
            cbl = cb - 1L;
            k = flog10threeQuartersPow2(q);
        }

        int e = -k;
        int h = q + flog2pow10(e) + 1;
        if (c < FLOAT_C_TINY) {
            cb *= 10L;
            cbl *= 10L;
            cbr *= 10L;
            k--;
        }

        long g1 = JsonDoubleTables.pow5CeilHi(e);
        long g0 = JsonDoubleTables.pow5CeilLo(e);

        long vb = rop(g1, g0, cb << h);
        long vbl = rop(g1, g0, cbl << h);
        long vbr = rop(g1, g0, cbr << h);
        return selectAndFormatFloat(vb, vbl + out, vbr - out, k, buf, pos);
    }

    private static int selectAndFormatFloat(
        long vb, long lower, long upper, int k, char[] buf, int pos) {
        int s = (int) (vb >>> 2);
        int chosen = 0;
        int e = k;
        if (s >= 100) {
            int sp = s / 10;
            int sp10 = sp * 10;
            boolean upin = lower <= ((long) sp10 << 2);
            boolean wpin = ((long) (sp10 + 10) << 2) <= upper;
            if (upin != wpin) {
                chosen = upin ? sp : sp + 1;
                e = k + 1;
            }
        }
        if (chosen == 0) {
            int tp = s + 1;
            boolean uin = lower <= ((long) s << 2);
            boolean win = ((long) tp << 2) <= upper;
            if (uin != win) {
                chosen = uin ? s : tp;
            } else {
                long cmp = vb - ((long) (s + tp) << 1);
                chosen = (cmp < 0L || (cmp == 0L && (s & 1) == 0)) ? s : tp;
            }
        }
        return toCharsFloat(chosen, e, buf, pos);
    }

    private static int toCharsFloat(int f, int e, char[] buf, int pos) {
        int q = f / 10;
        if (f == q * 10) {
            int packed = trimTrailingZerosInt(q);
            f = packed & 0x0FFF_FFFF;
            e += packed >>> 28;
        }
        int len = JsonNumbers.positiveIntLength(f);
        int exp = e + len - 1;

        if (exp >= 0 && exp <= 6) {
            int intDigits = exp + 1;
            if (len <= intDigits) {
                JsonNumbers.writePositiveInt(f, buf, pos + len);
                int p = pos + len;
                int zerosEnd = pos + intDigits;
                while (p < zerosEnd) {
                    buf[p++] = '0';
                }
                buf[p] = '.';
                buf[p + 1] = '0';
                return p + 2;
            }
            int end = pos + len + 1;
            JsonNumbers.writePositiveInt(f, buf, end);
            for (int i = 0; i < intDigits; i++) {
                buf[pos + i] = buf[pos + i + 1];
            }
            buf[pos + intDigits] = '.';
            return end;
        }
        if (exp >= -3 && exp < 0) {
            buf[pos++] = '0';
            buf[pos++] = '.';
            for (int i = -1; i > exp; i--) {
                buf[pos++] = '0';
            }
            int end = pos + len;
            JsonNumbers.writePositiveInt(f, buf, end);
            return end;
        }

        return toCharsFloatScientific(f, len, exp, buf, pos);
    }

    private static int toCharsFloatScientific(int f, int len, int exp, char[] buf, int pos) {
        if (len == 1) {
            buf[pos] = (char) ('0' + f);
            buf[pos + 1] = '.';
            buf[pos + 2] = '0';
            pos += 3;
        } else {
            int end = pos + len + 1;
            JsonNumbers.writePositiveInt(f, buf, end);
            buf[pos] = buf[pos + 1];
            buf[pos + 1] = '.';
            pos = end;
        }
        return writeExponent(exp, buf, pos);
    }

    private static int writeExponent(int exp, char[] buf, int pos) {
        buf[pos++] = 'E';
        if (exp < 0) {
            buf[pos++] = '-';
            exp = -exp;
        }
        if (exp >= 100) {
            int h = exp / 100;
            buf[pos++] = (char) ('0' + h);
            exp -= h * 100;
            buf[pos++] = JsonNumbers.DIGIT_TENS[exp];
            buf[pos++] = JsonNumbers.DIGIT_ONES[exp];
            return pos;
        }
        if (exp >= 10) {
            buf[pos++] = JsonNumbers.DIGIT_TENS[exp];
            buf[pos++] = JsonNumbers.DIGIT_ONES[exp];
            return pos;
        }
        buf[pos++] = (char) ('0' + exp);
        return pos;
    }
}

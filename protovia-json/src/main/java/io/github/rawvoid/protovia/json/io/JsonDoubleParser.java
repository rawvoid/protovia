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
 * Package-private pure-Java Clinger + Eisel-Lemire floating-point parser for IEEE-754
 * {@code double} (binary64) and {@code float} (binary32).
 *
 * <p>All methods return exact IEEE-754 results matching {@link Double#parseDouble(String)} and
 * {@link Float#parseFloat(String)} with zero allocations and zero double-rounding through
 * {@code double} for {@code float}. Overflow to infinity, subnormal values, exact midpoint ties
 * that cannot be resolved locally, and inputs exceeding 19 significant decimal digits return
 * {@code NaN} so callers fall back to the JDK parser and enforce finite-value checks consistently.
 *
 * <p>Uses the shared 128-bit power-of-5 table in {@link JsonDoubleTables}.
 *
 * @author Rawvoid
 */
final class JsonDoubleParser {

    // Maximum exact integer significands representable in binary64 (2^53) and binary32 (2^24).
    private static final long MAX_CLINGER_DOUBLE_SIG = 1L << 53;
    private static final long MAX_CLINGER_FLOAT_SIG = 1L << 24;

    // Clinger exact power-of-10 bounds: 5^22 < 2^53 < 5^23, 5^10 < 2^24 < 5^11.
    private static final int MAX_CLINGER_DOUBLE_EXP10 = 22;
    private static final int MAX_CLINGER_FLOAT_EXP10 = 10;

    // Normal finite exponent bounds for arbitrary unsigned 64-bit significands (1 .. 2^64 - 1).
    // Both ranges lie strictly inside [JsonDoubleTables.MIN_Q, JsonDoubleTables.MAX_Q] = [-342, 324].
    private static final int MIN_DOUBLE_EXP10 = -326;
    private static final int MAX_DOUBLE_EXP10 = 308;
    private static final int MIN_FLOAT_EXP10 = -57;
    private static final int MAX_FLOAT_EXP10 = 38;

    // Carry-check masks below the rounding bit when upperBit == 0.
    // Double: mantissa bits [62..10], round bit 9, lower 9 bits [8..0].
    // Float:  mantissa bits [62..39], round bit 38, lower 38 bits [37..0].
    private static final long DOUBLE_CARRY_MASK = (1L << 9) - 1L;
    private static final long FLOAT_CARRY_MASK = (1L << 38) - 1L;

    // Maximum decimal digits guaranteed to fit in an unsigned 64-bit long (10^19 - 1 < 2^64 - 1).
    private static final int MAX_SIG_DIGITS = 19;

    // Clamp threshold for parsed explicit exponent magnitude (> 4 * Integer.MAX_VALUE so it can
    // never cancel with mantissa exponent adjustments from byte[] length <= Integer.MAX_VALUE).
    private static final long MAX_EXPONENT_MAGNITUDE = 10_000_000_000L;

    private static final long DOUBLE_NAN_BITS = 0x7FF8_0000_0000_0000L;
    private static final long FLOAT_NAN_BITS = 0x7FC0_0000L;

    // Exact powers of 10 in IEEE-754 double (10^0 .. 10^22).
    private static final double[] POW10_DOUBLE = {
        1e0, 1e1, 1e2, 1e3, 1e4, 1e5, 1e6, 1e7, 1e8, 1e9, 1e10,
        1e11, 1e12, 1e13, 1e14, 1e15, 1e16, 1e17, 1e18, 1e19, 1e20, 1e21, 1e22
    };

    // Exact powers of 10 in IEEE-754 float (10^0 .. 10^10).
    private static final float[] POW10_FLOAT = {
        1e0f, 1e1f, 1e2f, 1e3f, 1e4f, 1e5f, 1e6f, 1e7f, 1e8f, 1e9f, 1e10f
    };

    private JsonDoubleParser() {
    }

    /**
     * Parses {@code (-1)^negative * sig * 10^exp10} into an exact finite IEEE-754 {@code double},
     * where {@code sig} is interpreted as an unsigned 64-bit integer.
     *
     * @param negative whether the result is negative
     * @param sig unsigned 64-bit decimal significand
     * @param exp10 base-10 exponent
     * @return the exact finite {@code double}, or {@link Double#NaN} if the caller must fall back
     *     to {@link Double#parseDouble(String)}; never returns {@code ±Infinity}
     */
    static double tryParseDouble(boolean negative, long sig, int exp10) {
        if (sig == 0L) {
            return negative ? -0.0d : 0.0d;
        }

        // Clinger exact fast path: both sig and 10^|exp10| are exact in IEEE-754 double.
        if (Long.compareUnsigned(sig, MAX_CLINGER_DOUBLE_SIG) <= 0
            && exp10 >= -MAX_CLINGER_DOUBLE_EXP10
            && exp10 <= MAX_CLINGER_DOUBLE_EXP10) {
            double d = (double) sig;
            if (exp10 > 0) {
                d *= POW10_DOUBLE[exp10];
            } else if (exp10 < 0) {
                d /= POW10_DOUBLE[-exp10];
            }
            return negative ? -d : d;
        }

        return tryParseDoubleEiselLemire(negative, sig, exp10);
    }

    private static double tryParseDoubleEiselLemire(boolean negative, long sig, int exp10) {
        if (exp10 < MIN_DOUBLE_EXP10 || exp10 > MAX_DOUBLE_EXP10) {
            return Double.NaN;
        }

        // Eisel-Lemire: normalize w = sig * 2^lz in [2^63, 2^64) and multiply by 128-bit 5^exp10.
        int lz = Long.numberOfLeadingZeros(sig);
        long w = sig << lz;
        long hi = JsonDoubleTables.pow5FloorHi(exp10);
        long upper = Math.unsignedMultiplyHigh(w, hi);

        if ((upper & DOUBLE_CARRY_MASK) == DOUBLE_CARRY_MASK) {
            long low = w * hi;
            long lo = JsonDoubleTables.pow5FloorLo(exp10);
            long upper2 = Math.unsignedMultiplyHigh(w, lo);
            long mid = low + upper2;
            if (Long.compareUnsigned(mid, low) < 0) {
                upper++;
            } else if (mid == -1L) {
                return Double.NaN;
            }
        }

        // Exact floor(exp10 * log2(10)) = (exp10 * 217706) >> 16 for all exp10 in [-342, 324].
        int upperBit = (int) (upper >>> 63);
        int biasedExp = ((exp10 * 217706) >> 16) - lz + 1086 + upperBit;
        if (biasedExp <= 0 || biasedExp >= 2047) {
            return Double.NaN;
        }

        // Extract 54 bits: 53-bit significand + 1 halfway rounding bit.
        int shift = upperBit + 9;
        long m54 = upper >>> shift;

        // If roundBit == 1 and significand is even, bail out when all lower bits of upper are 0
        // because an exact halfway tie cannot be distinguished from strictly-above here.
        long remMask = (1L << shift) - 1L;
        if ((m54 & 3L) == 1L && (upper & remMask) == 0L) {
            return Double.NaN;
        }

        long m = (m54 + 1L) >>> 1;
        if (m == (1L << 53)) {
            m >>>= 1;
            biasedExp++;
            if (biasedExp >= 2047) {
                return Double.NaN;
            }
        }

        long bits = (negative ? 0x8000_0000_0000_0000L : 0L)
            | ((long) biasedExp << 52)
            | (m & 0x000F_FFFF_FFFF_FFFFL);
        return Double.longBitsToDouble(bits);
    }

    /**
     * Parses {@code (-1)^negative * sig * 10^exp10} directly into an exact finite IEEE-754
     * {@code float} without intermediate rounding through {@code double}, where {@code sig} is
     * interpreted as an unsigned 64-bit integer.
     *
     * @param negative whether the result is negative
     * @param sig unsigned 64-bit decimal significand
     * @param exp10 base-10 exponent
     * @return the exact finite {@code float}, or {@link Float#NaN} if the caller must fall back
     *     to {@link Float#parseFloat(String)}; never returns {@code ±Infinity}
     */
    static float tryParseFloat(boolean negative, long sig, int exp10) {
        if (sig == 0L) {
            return negative ? -0.0f : 0.0f;
        }

        // Clinger exact fast path: both sig and 10^|exp10| are exact in IEEE-754 float.
        if (Long.compareUnsigned(sig, MAX_CLINGER_FLOAT_SIG) <= 0
            && exp10 >= -MAX_CLINGER_FLOAT_EXP10
            && exp10 <= MAX_CLINGER_FLOAT_EXP10) {
            float f = (float) sig;
            if (exp10 > 0) {
                f *= POW10_FLOAT[exp10];
            } else if (exp10 < 0) {
                f /= POW10_FLOAT[-exp10];
            }
            return negative ? -f : f;
        }

        return tryParseFloatEiselLemire(negative, sig, exp10);
    }

    private static float tryParseFloatEiselLemire(boolean negative, long sig, int exp10) {
        if (exp10 < MIN_FLOAT_EXP10 || exp10 > MAX_FLOAT_EXP10) {
            return Float.NaN;
        }

        // Direct 24-bit Eisel-Lemire (single rounding directly to binary32).
        int lz = Long.numberOfLeadingZeros(sig);
        long w = sig << lz;
        long hi = JsonDoubleTables.pow5FloorHi(exp10);
        long upper = Math.unsignedMultiplyHigh(w, hi);

        if ((upper & FLOAT_CARRY_MASK) == FLOAT_CARRY_MASK) {
            long low = w * hi;
            long lo = JsonDoubleTables.pow5FloorLo(exp10);
            long upper2 = Math.unsignedMultiplyHigh(w, lo);
            long mid = low + upper2;
            if (Long.compareUnsigned(mid, low) < 0) {
                upper++;
            } else if (mid == -1L) {
                return Float.NaN;
            }
        }

        int upperBit = (int) (upper >>> 63);
        int biasedExp = ((exp10 * 217706) >> 16) - lz + 190 + upperBit;
        if (biasedExp <= 0 || biasedExp >= 255) {
            return Float.NaN;
        }

        // Extract 25 bits: 24-bit significand + 1 halfway rounding bit.
        int shift = upperBit + 38;
        long m25 = upper >>> shift;

        long remMask = (1L << shift) - 1L;
        if ((m25 & 3L) == 1L && (upper & remMask) == 0L) {
            return Float.NaN;
        }

        int m = (int) ((m25 + 1L) >>> 1);
        if (m == (1 << 24)) {
            m >>>= 1;
            biasedExp++;
            if (biasedExp >= 255) {
                return Float.NaN;
            }
        }

        int bits = (negative ? 0x8000_0000 : 0)
            | (biasedExp << 23)
            | (m & 0x007F_FFFF);
        return Float.intBitsToFloat(bits);
    }

    /**
     * Parses a validated RFC 8259 ASCII JSON number slice {@code buf[start..end)} into an exact
     * finite IEEE-754 {@code double} without allocating a {@link String}.
     *
     * @param buf ASCII byte buffer
     * @param start inclusive start index
     * @param end exclusive end index
     * @return the exact finite {@code double}, or {@link Double#NaN} to signal JDK fallback
     */
    static double tryParseDouble(byte[] buf, int start, int end) {
        return Double.longBitsToDouble(tryParseSliceBits(buf, start, end, false));
    }

    /**
     * Parses a validated RFC 8259 ASCII JSON number slice {@code buf[start..end)} directly into an
     * exact finite IEEE-754 {@code float} without allocating a {@link String}.
     *
     * @param buf ASCII byte buffer
     * @param start inclusive start index
     * @param end exclusive end index
     * @return the exact finite {@code float}, or {@link Float#NaN} to signal JDK fallback
     */
    static float tryParseFloat(byte[] buf, int start, int end) {
        return Float.intBitsToFloat((int) tryParseSliceBits(buf, start, end, true));
    }

    private static long tryParseSliceBits(byte[] buf, int start, int end, boolean isFloat) {
        final long nanBits = isFloat ? FLOAT_NAN_BITS : DOUBLE_NAN_BITS;
        if (start >= end) {
            return nanBits;
        }
        int p = start;
        boolean negative = false;
        if (buf[p] == '-') {
            negative = true;
            if (++p >= end) {
                return nanBits;
            }
        }

        // Integer part: '0' | [1-9][0-9]*
        int first = (char) (buf[p] - '0');
        if (first > 9) {
            return nanBits;
        }
        p++;
        long sig = first;
        int sigDigits = (first != 0) ? 1 : 0;
        long exp10 = 0L;

        if (first == 0) {
            if (p < end && (char) (buf[p] - '0') <= 9) {
                return nanBits;
            }
        } else {
            while (p < end) {
                int d = (char) (buf[p] - '0');
                if (d > 9) {
                    break;
                }
                if (sigDigits < MAX_SIG_DIGITS) {
                    sig = sig * 10L + d;
                    sigDigits++;
                } else if (d == 0) {
                    exp10++;
                } else {
                    return nanBits;
                }
                p++;
            }
        }

        // Optional fractional part: '.' [0-9]+
        if (p < end && buf[p] == '.') {
            p++;
            int fracStart = p;
            while (p < end) {
                int d = (char) (buf[p] - '0');
                if (d > 9) {
                    break;
                }
                if (sigDigits == 0) {
                    exp10--;
                    if (d != 0) {
                        sig = d;
                        sigDigits = 1;
                    }
                } else if (sigDigits < MAX_SIG_DIGITS) {
                    sig = sig * 10L + d;
                    sigDigits++;
                    exp10--;
                } else if (d != 0) {
                    return nanBits;
                }
                p++;
            }
            if (p == fracStart) {
                return nanBits;
            }
        }

        // Optional exponent part: ('e' | 'E') ['+' | '-'] [0-9]+
        if (p < end) {
            byte c = buf[p];
            if (c != 'e' && c != 'E') {
                return nanBits;
            }
            p++;
            boolean expNeg = false;
            if (p < end) {
                byte sign = buf[p];
                if (sign == '-') {
                    expNeg = true;
                    p++;
                } else if (sign == '+') {
                    p++;
                }
            }
            if (p >= end) {
                return nanBits;
            }
            long exp = 0L;
            while (p < end) {
                int d = (char) (buf[p] - '0');
                if (d > 9) {
                    return nanBits;
                }
                if (exp < MAX_EXPONENT_MAGNITUDE) {
                    exp = exp * 10L + d;
                }
                p++;
            }
            exp10 += expNeg ? -exp : exp;
        }

        if (sig == 0L) {
            if (isFloat) {
                return negative ? 0x8000_0000L : 0L;
            }
            return negative ? 0x8000_0000_0000_0000L : 0L;
        }

        if (isFloat) {
            if (exp10 < MIN_FLOAT_EXP10 || exp10 > MAX_FLOAT_EXP10) {
                return FLOAT_NAN_BITS;
            }
            return Float.floatToRawIntBits(tryParseFloat(negative, sig, (int) exp10));
        }
        if (exp10 < MIN_DOUBLE_EXP10 || exp10 > MAX_DOUBLE_EXP10) {
            return DOUBLE_NAN_BITS;
        }
        return Double.doubleToRawLongBits(tryParseDouble(negative, sig, (int) exp10));
    }
}

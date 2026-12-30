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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Exhaustive table verification, boundary tests, exact midpoint tests, float double-rounding trap
 * tests, and seeded differential fuzzing for {@link JsonDoubles} ({@link JsonDoubleTables},
 * {@link JsonDoubleWriter}, and {@link JsonDoubleParser}).
 *
 * @author Rawvoid
 */
class JsonDoublesTest {

    private static final int CANARY_PREFIX = 5;
    private static final int CANARY_SUFFIX = 5;
    private static final byte CANARY = 0x5A;
    private static final char CHAR_CANARY = 0x5A5A;
    private static final int FUZZ_COUNT = 500_000;
    private static final char[] DOUBLE_CHAR_BUF = newCharCanaryBuffer(JsonDoubles.MAX_DOUBLE_BYTES);
    private static final char[] FLOAT_CHAR_BUF = newCharCanaryBuffer(JsonDoubles.MAX_FLOAT_BYTES);

    private static final BigInteger FIVE = BigInteger.valueOf(5);
    private static final BigInteger MASK_64 = BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE);
    private static final BigInteger MIN_128 = BigInteger.ONE.shiftLeft(127);
    private static final BigInteger MAX_128_EXCL = BigInteger.ONE.shiftLeft(128);

    // ---- 1. Exact BigInteger proof of all 667 table entries ----

    @Test
    void verifyAllPow5TableEntriesWithBigInteger() {
        assertEquals(-342, JsonDoubleTables.MIN_Q);
        assertEquals(324, JsonDoubleTables.MAX_Q);
        int count = JsonDoubleTables.MAX_Q - JsonDoubleTables.MIN_Q + 1;
        assertEquals(667, count);
        assertEquals(count * 2, JsonDoubleTables.POW5_128.length);

        for (int q = JsonDoubleTables.MIN_Q; q <= JsonDoubleTables.MAX_Q; q++) {
            BigInteger floorVal;
            boolean exact;
            if (q >= 0) {
                BigInteger pow5 = FIVE.pow(q);
                int shift = 128 - pow5.bitLength();
                if (shift >= 0) {
                    floorVal = pow5.shiftLeft(shift);
                    exact = true;
                } else {
                    int rightShift = -shift;
                    floorVal = pow5.shiftRight(rightShift);
                    exact = pow5.getLowestSetBit() >= rightShift;
                }
            } else {
                BigInteger den = FIVE.pow(-q);
                int s = 127 + den.bitLength();
                BigInteger[] divRem = BigInteger.ONE.shiftLeft(s).divideAndRemainder(den);
                floorVal = divRem[0];
                exact = divRem[1].signum() == 0;
            }

            assertTrue(
                floorVal.compareTo(MIN_128) >= 0 && floorVal.compareTo(MAX_128_EXCL) < 0,
                "out of [2^127, 2^128) for q=" + q);

            long expectedFloorHi = floorVal.shiftRight(64).longValue();
            long expectedFloorLo = floorVal.and(MASK_64).longValue();

            assertTrue(expectedFloorHi < 0L, "MSB bit 63 must be 1 for q=" + q);
            assertNotEquals(-1L, expectedFloorLo, "lo must not be -1L for q=" + q);
            assertEquals(q >= 0 && q <= 55, exact, "exactness mismatch for q=" + q);

            long actualFloorHi = JsonDoubleTables.pow5FloorHi(q);
            long actualFloorLo = JsonDoubleTables.pow5FloorLo(q);
            assertEquals(expectedFloorHi, actualFloorHi, "pow5FloorHi mismatch for q=" + q);
            assertEquals(expectedFloorLo, actualFloorLo, "pow5FloorLo mismatch for q=" + q);

            BigInteger ceilVal = exact ? floorVal : floorVal.add(BigInteger.ONE);
            assertTrue(ceilVal.compareTo(MAX_128_EXCL) < 0, "ceil carry overflow for q=" + q);
            long expectedCeilHi = ceilVal.shiftRight(64).longValue();
            long expectedCeilLo = ceilVal.and(MASK_64).longValue();

            assertEquals(expectedCeilHi, JsonDoubleTables.pow5CeilHi(q), "pow5CeilHi mismatch for q=" + q);
            assertEquals(expectedCeilLo, JsonDoubleTables.pow5CeilLo(q), "pow5CeilLo mismatch for q=" + q);
        }
    }

    // ---- 2. Exhaustive powers of 2, special values, and notation boundaries ----

    @Test
    void exhaustivePowersOfTwoAndSpecialDoubles() {
        byte[] buf = newCanaryBuffer(JsonDoubles.MAX_DOUBLE_BYTES);

        double[] specials = {
            0.0d, -0.0d,
            Double.MIN_VALUE, -Double.MIN_VALUE,
            Double.MIN_NORMAL, -Double.MIN_NORMAL,
            Double.MAX_VALUE, -Double.MAX_VALUE,
            1e-4d, -1e-4d, Math.nextDown(1e-4d), Math.nextUp(1e-4d),
            1e-3d, -1e-3d, Math.nextDown(1e-3d), Math.nextUp(1e-3d),
            9_999_999.0d, 9_999_999.5d, Math.nextDown(9_999_999.5d), Math.nextUp(9_999_999.5d),
            1e7d, -1e7d, Math.nextDown(1e7d), Math.nextUp(1e7d),
            1e22d, -1e22d, 1e23d, -1e23d,
            (double) ((1L << 52) - 1L), (double) (1L << 52),
            (double) ((1L << 53) - 2L), (double) ((1L << 53) - 1L),
            Math.PI, -Math.PI, Math.E, -Math.E,
            0.1d, 0.2d, 0.3d, 1.0d / 3.0d, 1.0d / 7.0d
        };
        for (double v : specials) {
            assertDoubleWriteAndRoundTrip(v, buf);
        }

        // All decimal powers of 10 (plus multiples) across binary64 range to stress trailing-zero trimming.
        for (int exp = -324; exp <= 308; exp++) {
            double p10 = Double.parseDouble("1e" + exp);
            if (Double.isFinite(p10)) {
                assertDoubleWriteAndRoundTrip(p10, buf);
                assertDoubleWriteAndRoundTrip(-p10, buf);
            }
            double p10m9 = Double.parseDouble("9e" + exp);
            if (Double.isFinite(p10m9)) {
                assertDoubleWriteAndRoundTrip(p10m9, buf);
            }
            double p10m125 = Double.parseDouble("1.25e" + exp);
            if (Double.isFinite(p10m125)) {
                assertDoubleWriteAndRoundTrip(p10m125, buf);
            }
        }

        // Tiny subnormals 1..100 (both signs), explicitly covering DOUBLE_C_TINY (1, 2).
        for (long bits = 1L; bits <= 100L; bits++) {
            assertDoubleWriteAndRoundTrip(Double.longBitsToDouble(bits), buf);
            assertDoubleWriteAndRoundTrip(Double.longBitsToDouble(bits | 0x8000_0000_0000_0000L), buf);
        }

        // All powers of 2: 2^k, 2^k - ulp, 2^k + ulp for k in [-1074, 1023], both signs.
        for (int k = -1074; k <= 1023; k++) {
            double p = Math.scalb(1.0d, k);
            assertDoubleWriteAndRoundTrip(p, buf);
            assertDoubleWriteAndRoundTrip(-p, buf);

            double down = Math.nextDown(p);
            if (Double.isFinite(down)) {
                assertDoubleWriteAndRoundTrip(down, buf);
                assertDoubleWriteAndRoundTrip(-down, buf);
            }
            double up = Math.nextUp(p);
            if (Double.isFinite(up)) {
                assertDoubleWriteAndRoundTrip(up, buf);
                assertDoubleWriteAndRoundTrip(-up, buf);
            }
        }
    }

    @Test
    void exhaustivePowersOfTwoAndSpecialFloats() {
        byte[] buf = newCanaryBuffer(JsonDoubles.MAX_FLOAT_BYTES);

        float[] specials = {
            0.0f, -0.0f,
            Float.MIN_VALUE, -Float.MIN_VALUE,
            Float.MIN_NORMAL, -Float.MIN_NORMAL,
            Float.MAX_VALUE, -Float.MAX_VALUE,
            1e-4f, -1e-4f, Math.nextDown(1e-4f), Math.nextUp(1e-4f),
            1e-3f, -1e-3f, Math.nextDown(1e-3f), Math.nextUp(1e-3f),
            9_999_999.0f, 9_999_999.5f, Math.nextDown(9_999_999.5f), Math.nextUp(9_999_999.5f),
            1e7f, -1e7f, Math.nextDown(1e7f), Math.nextUp(1e7f),
            1e10f, -1e10f, 1e11f, -1e11f,
            (float) ((1 << 23) - 1), (float) (1 << 23),
            (float) ((1 << 24) - 2), (float) ((1 << 24) - 1),
            (float) Math.PI, -(float) Math.PI, 0.1f, 0.2f, 0.3f, 1.0f / 3.0f
        };
        for (float v : specials) {
            assertFloatWriteAndRoundTrip(v, buf);
        }

        // All decimal powers of 10 (plus multiples) across binary32 range to stress trailing-zero trimming.
        for (int exp = -45; exp <= 38; exp++) {
            float p10 = Float.parseFloat("1e" + exp);
            if (Float.isFinite(p10)) {
                assertFloatWriteAndRoundTrip(p10, buf);
                assertFloatWriteAndRoundTrip(-p10, buf);
            }
            float p10m9 = Float.parseFloat("9e" + exp);
            if (Float.isFinite(p10m9)) {
                assertFloatWriteAndRoundTrip(p10m9, buf);
            }
            float p10m125 = Float.parseFloat("1.25e" + exp);
            if (Float.isFinite(p10m125)) {
                assertFloatWriteAndRoundTrip(p10m125, buf);
            }
        }

        // Tiny subnormals 1..100 (both signs), explicitly covering FLOAT_C_TINY (1..7).
        for (int bits = 1; bits <= 100; bits++) {
            assertFloatWriteAndRoundTrip(Float.intBitsToFloat(bits), buf);
            assertFloatWriteAndRoundTrip(Float.intBitsToFloat(bits | 0x8000_0000), buf);
        }

        // All powers of 2: 2^k, 2^k - ulp, 2^k + ulp for k in [-149, 127], both signs.
        for (int k = -149; k <= 127; k++) {
            float p = Math.scalb(1.0f, k);
            assertFloatWriteAndRoundTrip(p, buf);
            assertFloatWriteAndRoundTrip(-p, buf);

            float down = Math.nextDown(p);
            if (Float.isFinite(down)) {
                assertFloatWriteAndRoundTrip(down, buf);
                assertFloatWriteAndRoundTrip(-down, buf);
            }
            float up = Math.nextUp(p);
            if (Float.isFinite(up)) {
                assertFloatWriteAndRoundTrip(up, buf);
                assertFloatWriteAndRoundTrip(-up, buf);
            }
        }
    }

    // ---- 3. Exact binary53 & binary24 half-ULP midpoints + float double-rounding traps ----

    @Test
    void exactBinary53HalfUlpMidpointsAndPerturbations() {
        long[] mantissas = {
            1L << 52,
            (1L << 52) + 1L,
            (1L << 52) + 2L,
            0x0015_5555_5555_5555L,
            (1L << 53) - 2L,
            (1L << 53) - 1L
        };
        int[] exponents = {
            -1074, -1073, -1023, -1022, -512, -300, -100, -53, -52, -10, -1, 0,
            1, 10, 52, 53, 100, 300, 512, 970, 971
        };

        for (int e : exponents) {
            for (long m : mantissas) {
                // Midpoint between m*2^e and (m+1)*2^e is (2*m + 1)*2^(e - 1).
                BigDecimal mid = exactBinaryValue(BigInteger.valueOf(m).shiftLeft(1).add(BigInteger.ONE), e - 1);
                assertDoubleDecimalParity(mid.toPlainString());
                assertDoubleDecimalParity("-" + mid.toPlainString());

                // Small perturbations strictly below and above exact midpoint.
                BigDecimal eps = BigDecimal.ONE.movePointLeft(Math.max(1, mid.scale()) + 1);
                assertDoubleDecimalParity(mid.subtract(eps).toPlainString());
                assertDoubleDecimalParity(mid.add(eps).toPlainString());
            }
            // Lower midpoint just below 2^52 * 2^e (where ULP halves): (2^53 - 1) * 2^(e - 2).
            BigDecimal lowerMid = exactBinaryValue(BigInteger.ONE.shiftLeft(53).subtract(BigInteger.ONE), e - 2);
            assertDoubleDecimalParity(lowerMid.toPlainString());
        }
    }

    @Test
    void exactBinary24HalfUlpMidpointsAndDoubleRoundingTraps() {
        int[] mantissas = {
            1 << 23,
            (1 << 23) + 1,
            (1 << 23) + 2,
            0x00AA_AAAA,
            (1 << 24) - 2,
            (1 << 24) - 1
        };
        int[] exponents = {
            -149, -148, -127, -126, -100, -50, -24, -23, -10, -1, 0,
            1, 10, 23, 24, 50, 100, 103, 104
        };

        for (int e : exponents) {
            for (int m : mantissas) {
                BigDecimal mid = exactBinaryValue(BigInteger.valueOf(m).shiftLeft(1).add(BigInteger.ONE), e - 1);
                assertFloatDecimalParity(mid.toPlainString());
                assertFloatDecimalParity("-" + mid.toPlainString());

                BigDecimal eps = BigDecimal.ONE.movePointLeft(Math.max(1, mid.scale()) + 1);
                assertFloatDecimalParity(mid.subtract(eps).toPlainString());
                assertFloatDecimalParity(mid.add(eps).toPlainString());
            }
            // Lower midpoint just below 2^23 * 2^e: (2^24 - 1) * 2^(e - 2).
            BigDecimal lowerMid = exactBinaryValue(BigInteger.ONE.shiftLeft(24).subtract(BigInteger.ONE), e - 2);
            assertFloatDecimalParity(lowerMid.toPlainString());
        }

        // Classic float double-rounding traps (must NOT round through double!).
        String[] traps = {
            "16777217.5",
            "8388608.5",
            "8388609.5",
            "7.038531e-26",
            "1.401298464324817e-45",
            "3.4028235677973366e38",
            "1.000000059604644775390625",
            "-1.000000059604644775390625",
            "1.000000059604644775390626",
            "1.000000059604644775390624"
        };
        for (String s : traps) {
            assertFloatDecimalParity(s);
        }

        // Just above the float overflow midpoint: must return NaN from tryParseFloat and be rejected.
        byte[] overflowTrap = ascii("3.4028235677973367e38");
        assertTrue(Float.isNaN(JsonDoubles.tryParseFloat(overflowTrap, 0, overflowTrap.length)));
        assertWireFormat(
            () -> JsonNumbers.parseFloat(overflowTrap, 0, overflowTrap.length, false, 0),
            "3.4028235677973367e38");
    }

    // ---- 4. Seeded differential fuzzing (500,000 doubles + 500,000 floats) ----

    @Test
    void seededDifferentialFuzzDoubles() {
        Random rng = new Random(0x5EED_D0B1_E500_0001L);
        byte[] buf = newCanaryBuffer(JsonDoubles.MAX_DOUBLE_BYTES);
        int[] interestingExps = {0, 1, 2, 1022, 1023, 1012, 1013, 1020, 1021, 1024, 1045, 1046, 2045, 2046};

        for (int i = 0; i < FUZZ_COUNT; i++) {
            long bits;
            int mode = i & 3;
            if (mode == 0) {
                // Uniform across all bit patterns.
                bits = rng.nextLong();
            } else if (mode == 1) {
                // Subnormal & near-normal biased.
                long sign = rng.nextBoolean() ? 0x8000_0000_0000_0000L : 0L;
                long exp = (long) rng.nextInt(4) << 52;
                long mant = rng.nextLong() & 0x000F_FFFF_FFFF_FFFFL;
                bits = sign | exp | mant;
            } else if (mode == 2) {
                // Exponent-boundary biased (including notation switch & max/min boundaries).
                long sign = rng.nextBoolean() ? 0x8000_0000_0000_0000L : 0L;
                long exp = (long) interestingExps[rng.nextInt(interestingExps.length)] << 52;
                long mant = rng.nextLong() & 0x000F_FFFF_FFFF_FFFFL;
                bits = sign | exp | mant;
            } else {
                // Low-bit/high-bit mantissa patterns (near midpoints & integer fast path).
                bits = rng.nextLong();
                if ((i & 7) == 3) {
                    bits &= ~0xFFL;
                } else {
                    bits |= 0x800000L;
                }
            }
            if ((bits & 0x7FF0_0000_0000_0000L) == 0x7FF0_0000_0000_0000L) {
                // Clear exponent MSB to force a finite value.
                bits &= ~0x4000_0000_0000_0000L;
            }
            assertDoubleWriteAndRoundTrip(Double.longBitsToDouble(bits), buf);
        }
    }

    @Test
    void seededDifferentialFuzzFloats() {
        Random rng = new Random(0x5EED_F10A_7500_0002L);
        byte[] buf = newCanaryBuffer(JsonDoubles.MAX_FLOAT_BYTES);
        int[] interestingExps = {0, 1, 2, 113, 114, 125, 126, 127, 136, 137, 149, 150, 253, 254};

        for (int i = 0; i < FUZZ_COUNT; i++) {
            int bits;
            int mode = i & 3;
            if (mode == 0) {
                bits = rng.nextInt();
            } else if (mode == 1) {
                int sign = rng.nextBoolean() ? 0x8000_0000 : 0;
                int exp = rng.nextInt(4) << 23;
                int mant = rng.nextInt() & 0x007F_FFFF;
                bits = sign | exp | mant;
            } else if (mode == 2) {
                int sign = rng.nextBoolean() ? 0x8000_0000 : 0;
                int exp = interestingExps[rng.nextInt(interestingExps.length)] << 23;
                int mant = rng.nextInt() & 0x007F_FFFF;
                bits = sign | exp | mant;
            } else {
                bits = rng.nextInt();
                if ((i & 7) == 3) {
                    bits &= ~0x1F;
                } else {
                    bits |= 0x400;
                }
            }
            if ((bits & 0x7F80_0000) == 0x7F80_0000) {
                bits &= ~0x4000_0000;
            }
            assertFloatWriteAndRoundTrip(Float.intBitsToFloat(bits), buf);
        }
    }

    // ---- 5. Fallback, overflow, underflow, long mantissas & direct API edge cases ----

    @Test
    void overflowUnderflowLongMantissasAndLeadingTrailingZeros() {
        // Overflow literals: tryParse* MUST return NaN (never ±Infinity); parse* throws WIRE_FORMAT.
        for (String s : new String[]{"1e309", "-1e309", "1.7976931348623159e308", "-1.7976931348623159e308"}) {
            byte[] b = ascii(s);
            assertTrue(Double.isNaN(JsonDoubles.tryParseDouble(b, 0, b.length)), s);
            assertWireFormat(() -> JsonNumbers.parseDouble(b, 0, b.length, false, 0), s);
        }
        for (String s : new String[]{"3.4028236e38", "-3.4028236e38", "1e39", "-1e39", "1e309", "-1e309"}) {
            byte[] b = ascii(s);
            assertTrue(Float.isNaN(JsonDoubles.tryParseFloat(b, 0, b.length)), s);
            assertWireFormat(() -> JsonNumbers.parseFloat(b, 0, b.length, false, 0), s);
        }

        // Underflow literals: exact signed zero.
        for (String s : new String[]{"1e-400", "-1e-400", "1e-999999999999", "-1e-999999999999"}) {
            byte[] b = ascii(s);
            double fast = JsonDoubles.tryParseDouble(b, 0, b.length);
            assertFalse(Double.isInfinite(fast), s);
            long expectedBits = Double.doubleToRawLongBits(Double.parseDouble(s));
            if (!Double.isNaN(fast)) {
                assertEquals(expectedBits, Double.doubleToRawLongBits(fast), s);
            }
            assertEquals(expectedBits, Double.doubleToRawLongBits(JsonNumbers.parseDouble(b, 0, b.length, false, 0)), s);
        }
        for (String s : new String[]{"1e-50", "-1e-50", "1e-400", "-1e-400"}) {
            byte[] b = ascii(s);
            float fast = JsonDoubles.tryParseFloat(b, 0, b.length);
            assertFalse(Float.isInfinite(fast), s);
            int expectedBits = Float.floatToRawIntBits(Float.parseFloat(s));
            if (!Float.isNaN(fast)) {
                assertEquals(expectedBits, Float.floatToRawIntBits(fast), s);
            }
            assertEquals(expectedBits, Float.floatToRawIntBits(JsonNumbers.parseFloat(b, 0, b.length, false, 0)), s);
        }

        // 25+ digit mantissas (both trailing zeros and non-zero truncated digits) + leading/trailing zeros.
        String[] edgeLiterals = {
            "12345678901234567890000000",
            "12345678901234567890000001",
            "-99999999999999999999999999",
            "1.23456789012345678900000000",
            "1.23456789012345678900000001",
            "0.000000000000000000000123",
            "-0.000000000000000000000123",
            "1.2300000000000000000000",
            "0.0000000000000000000000000000",
            "-0.0000000000000000000000000000",
            "0e999999999",
            "-0e-999999999",
            "0.0e999999999999",
            "-0.0e-999999999999",
            "1.0e000000000000000000005",
            "1.0e-000000000000000000005",
            "1234567890123456789e-18",
            "12345678901234567890123456789e-28"
        };
        for (String s : edgeLiterals) {
            assertDoubleDecimalParity(s);
            assertFloatDecimalParity(s);
        }

        // Slice overload respects non-zero start/end offsets and rejects invalid slices with NaN.
        byte[] padded = ascii("XXX-1.25e2YYY");
        assertEquals(
            Double.doubleToRawLongBits(-125.0d),
            Double.doubleToRawLongBits(JsonDoubles.tryParseDouble(padded, 3, 10)));
        assertEquals(
            Float.floatToRawIntBits(-125.0f),
            Float.floatToRawIntBits(JsonDoubles.tryParseFloat(padded, 3, 10)));
        for (String invalid : new String[]{"", "-", "01", "1.", ".5", "1e", "1e+", "1e-", "1.2x", "+1"}) {
            byte[] b = ascii(invalid);
            assertTrue(Double.isNaN(JsonDoubles.tryParseDouble(b, 0, b.length)), invalid);
            assertTrue(Float.isNaN(JsonDoubles.tryParseFloat(b, 0, b.length)), invalid);
        }
    }

    @Test
    void directTryParseOverloadsBoundaries() {
        // Signed zeros.
        assertEquals(0L, Double.doubleToRawLongBits(JsonDoubles.tryParseDouble(false, 0L, 0)));
        assertEquals(0x8000_0000_0000_0000L, Double.doubleToRawLongBits(JsonDoubles.tryParseDouble(true, 0L, 999)));
        assertEquals(0, Float.floatToRawIntBits(JsonDoubles.tryParseFloat(false, 0L, 0)));
        assertEquals(0x8000_0000, Float.floatToRawIntBits(JsonDoubles.tryParseFloat(true, 0L, -999)));

        // Clinger boundaries for double (2^53, 10^±22) and float (2^24, 10^±10).
        assertEquals(
            Double.doubleToRawLongBits((double) (1L << 53) * 1e22),
            Double.doubleToRawLongBits(JsonDoubles.tryParseDouble(false, 1L << 53, 22)));
        assertEquals(
            Double.doubleToRawLongBits((double) (1L << 53) / 1e22),
            Double.doubleToRawLongBits(JsonDoubles.tryParseDouble(false, 1L << 53, -22)));
        assertEquals(
            Double.doubleToRawLongBits(Double.parseDouble("9007199254740993e23")),
            Double.doubleToRawLongBits(JsonDoubles.tryParseDouble(false, (1L << 53) + 1L, 23)));
        assertEquals(
            Float.floatToRawIntBits((float) (1L << 24) * 1e10f),
            Float.floatToRawIntBits(JsonDoubles.tryParseFloat(false, 1L << 24, 10)));
        assertEquals(
            Float.floatToRawIntBits((float) (1L << 24) / 1e10f),
            Float.floatToRawIntBits(JsonDoubles.tryParseFloat(false, 1L << 24, -10)));
        assertEquals(
            Float.floatToRawIntBits(Float.parseFloat("16777217e11")),
            Float.floatToRawIntBits(JsonDoubles.tryParseFloat(false, (1L << 24) + 1L, 11)));

        // Unsigned 64-bit max significand (-1L) and out-of-range exponents return NaN.
        assertTrue(Double.isNaN(JsonDoubles.tryParseDouble(false, -1L, -327)));
        assertTrue(Double.isNaN(JsonDoubles.tryParseDouble(false, -1L, 309)));
        assertTrue(Double.isNaN(JsonDoubles.tryParseDouble(false, 1L, 309)));
        assertTrue(Double.isNaN(JsonDoubles.tryParseDouble(true, 1L, 309)));
        assertTrue(Float.isNaN(JsonDoubles.tryParseFloat(false, -1L, -58)));
        assertTrue(Float.isNaN(JsonDoubles.tryParseFloat(false, -1L, 39)));
        assertTrue(Float.isNaN(JsonDoubles.tryParseFloat(false, 1L, 39)));
        assertTrue(Float.isNaN(JsonDoubles.tryParseFloat(true, 1L, 39)));

        // Unsigned 64-bit significand inside exponent bounds matches JDK exact bits.
        long uMax = -1L; // 18446744073709551615
        double dUMax = JsonDoubles.tryParseDouble(false, uMax, 0);
        assertFalse(Double.isInfinite(dUMax));
        if (!Double.isNaN(dUMax)) {
            assertEquals(
                Double.doubleToRawLongBits(Double.parseDouble("18446744073709551615")),
                Double.doubleToRawLongBits(dUMax));
        }
        float fUMax = JsonDoubles.tryParseFloat(false, uMax, 0);
        assertFalse(Float.isInfinite(fUMax));
        if (!Float.isNaN(fUMax)) {
            assertEquals(
                Float.floatToRawIntBits(Float.parseFloat("18446744073709551615")),
                Float.floatToRawIntBits(fUMax));
        }
    }

    @Test
    void clingerVsEiselLemireTrailingZerosAndScientificNotationBoundaries() {
        // Clinger fast path vs Eisel-Lemire slow path transitions (both signs, +/- exp10).
        assertEquals(
            Double.doubleToRawLongBits(-9007199254740992e22),
            Double.doubleToRawLongBits(JsonDoubles.tryParseDouble(true, 1L << 53, 22)));
        assertEquals(
            Double.doubleToRawLongBits(-9007199254740992e-22),
            Double.doubleToRawLongBits(JsonDoubles.tryParseDouble(true, 1L << 53, -22)));
        assertEquals(
            Double.doubleToRawLongBits(Double.parseDouble("-9007199254740993e-23")),
            Double.doubleToRawLongBits(JsonDoubles.tryParseDouble(true, (1L << 53) + 1L, -23)));
        assertEquals(
            Float.floatToRawIntBits(-16777216e10f),
            Float.floatToRawIntBits(JsonDoubles.tryParseFloat(true, 1L << 24, 10)));
        assertEquals(
            Float.floatToRawIntBits(-16777216e-10f),
            Float.floatToRawIntBits(JsonDoubles.tryParseFloat(true, 1L << 24, -10)));
        assertEquals(
            Float.floatToRawIntBits(Float.parseFloat("-16777217e-11")),
            Float.floatToRawIntBits(JsonDoubles.tryParseFloat(true, (1L << 24) + 1L, -11)));

        // Non-finite quoted literals via JsonNumbers + JsonWriter (UTF-8, small UTF-16, large UTF-16) parity.
        for (String lit : new String[]{"NaN", "Infinity", "-Infinity"}) {
            byte[] b = ascii(lit);
            double d = JsonNumbers.parseDouble(b, 0, b.length, true, 0);
            float f = JsonNumbers.parseFloat(b, 0, b.length, true, 0);
            for (int mode = 0; mode < 3; mode++) {
                JsonWriter wd = mode == 0
                    ? JsonWriter.of()
                    : JsonWriter.forString(io.github.rawvoid.protovia.json.JsonOptions.DEFAULT, mode == 1 ? 64 : 1024, true);
                wd.writeDouble(d);
                assertEquals("\"" + lit + "\"", wd.toJsonString());
                JsonWriter wf = mode == 0
                    ? JsonWriter.of()
                    : JsonWriter.forString(io.github.rawvoid.protovia.json.JsonOptions.DEFAULT, mode == 1 ? 64 : 1024, true);
                wf.writeFloat(f);
                assertEquals("\"" + lit + "\"", wf.toJsonString());
            }
        }

        // Trailing-zero trimming & scientific notation boundaries (1-digit & multi-digit mantissa,
        // 1-, 2-, and 3-digit positive/negative exponents, exact integers >= 10^7, subnormals).
        byte[] dbuf = newCanaryBuffer(JsonDoubles.MAX_DOUBLE_BYTES);
        double[] doubleEdgeCases = {
            0.0d, -0.0d, 1.0d, -1.0d, 10.0d, 100.0d, 1000.0d, 100_000.0d,
            9_999_999.0d, 10_000_000.0d, 12_345_678.0d, 100_000_000.0d,
            1e6d, 1e7d, 1e8d, 1e10d, 1e20d, 1e100d, 1e300d,
            1.2e7d, 1.23e100d, -1.23e100d,
            1e-3d, 1e-4d, 1e-5d, 1e-10d, 1e-100d, 1e-300d,
            1.2e-4d, 1.23e-100d, -1.23e-100d,
            0.001d, 0.01d, 0.1d, 0.0009999999999999999d,
            Double.MIN_VALUE, Double.longBitsToDouble(2L), Double.MIN_NORMAL, Double.MAX_VALUE
        };
        for (double v : doubleEdgeCases) {
            assertDoubleWriteAndRoundTrip(v, dbuf);
        }

        byte[] fbuf = newCanaryBuffer(JsonDoubles.MAX_FLOAT_BYTES);
        float[] floatEdgeCases = {
            0.0f, -0.0f, 1.0f, -1.0f, 10.0f, 100.0f, 1000.0f, 100_000.0f,
            8_388_607.0f, 8_388_608.0f, 9_999_999.0f, 1e7f, 1e8f, 1e10f, 1e20f, 1e38f,
            1.2e7f, 1.23e20f, -1.23e38f,
            1e-3f, 1e-4f, 1e-5f, 1e-10f, 1e-20f, 1e-38f,
            1.2e-4f, 1.23e-20f, -1.23e-38f,
            0.001f, 0.01f, 0.1f,
            Float.MIN_VALUE, Float.intBitsToFloat(7), Float.MIN_NORMAL, Float.MAX_VALUE
        };
        for (float v : floatEdgeCases) {
            assertFloatWriteAndRoundTrip(v, fbuf);
        }
    }

    // ---- Helpers ----

    private static void assertDoubleWriteAndRoundTrip(double v, byte[] buf) {
        int end = JsonDoubles.writeDouble(v, buf, CANARY_PREFIX);
        int len = end - CANARY_PREFIX;
        assertTrue(len >= 3 && len <= JsonDoubles.MAX_DOUBLE_BYTES,
            "bad length " + len + " for " + v);
        assertCanariesIntact(buf, end);

        String expected = Double.toString(v);
        if (len != expected.length() || !matchesAscii(buf, CANARY_PREFIX, len, expected)) {
            String actual = new String(buf, CANARY_PREFIX, len, StandardCharsets.US_ASCII);
            assertEquals(expected, actual, "double bits=" + Long.toHexString(Double.doubleToRawLongBits(v)));
        }

        int cend = JsonDoubles.writeDouble(v, DOUBLE_CHAR_BUF, CANARY_PREFIX);
        int clen = cend - CANARY_PREFIX;
        assertEquals(len, clen, "char[] vs byte[] length mismatch for double " + expected);
        assertCharCanariesIntact(DOUBLE_CHAR_BUF, cend);
        for (int i = 0; i < len; i++) {
            if (DOUBLE_CHAR_BUF[CANARY_PREFIX + i] != (char) buf[CANARY_PREFIX + i]) {
                assertEquals(
                    new String(buf, CANARY_PREFIX, len, StandardCharsets.US_ASCII),
                    new String(DOUBLE_CHAR_BUF, CANARY_PREFIX, clen),
                    "char[] vs byte[] mismatch for double bits=" + Long.toHexString(Double.doubleToRawLongBits(v)));
            }
        }
        Arrays.fill(DOUBLE_CHAR_BUF, CANARY_PREFIX, cend, CHAR_CANARY);

        long expectedBits = Double.doubleToRawLongBits(v);
        double fast = JsonDoubles.tryParseDouble(buf, CANARY_PREFIX, end);
        assertFalse(Double.isInfinite(fast), "tryParseDouble returned Infinity for " + expected);
        if (!Double.isNaN(fast)) {
            assertEquals(expectedBits, Double.doubleToRawLongBits(fast), "tryParseDouble mismatch for " + expected);
        }
        double parsed = JsonNumbers.parseDouble(buf, CANARY_PREFIX, end, false, 0);
        assertEquals(expectedBits, Double.doubleToRawLongBits(parsed), "parseDouble mismatch for " + expected);
        Arrays.fill(buf, CANARY_PREFIX, end, CANARY);
    }

    private static void assertFloatWriteAndRoundTrip(float v, byte[] buf) {
        int end = JsonDoubles.writeFloat(v, buf, CANARY_PREFIX);
        int len = end - CANARY_PREFIX;
        assertTrue(len >= 3 && len <= JsonDoubles.MAX_FLOAT_BYTES,
            "bad length " + len + " for " + v);
        assertCanariesIntact(buf, end);

        String expected = Float.toString(v);
        if (len != expected.length() || !matchesAscii(buf, CANARY_PREFIX, len, expected)) {
            String actual = new String(buf, CANARY_PREFIX, len, StandardCharsets.US_ASCII);
            assertEquals(expected, actual, "float bits=" + Integer.toHexString(Float.floatToRawIntBits(v)));
        }

        int cend = JsonDoubles.writeFloat(v, FLOAT_CHAR_BUF, CANARY_PREFIX);
        int clen = cend - CANARY_PREFIX;
        assertEquals(len, clen, "char[] vs byte[] length mismatch for float " + expected);
        assertCharCanariesIntact(FLOAT_CHAR_BUF, cend);
        for (int i = 0; i < len; i++) {
            if (FLOAT_CHAR_BUF[CANARY_PREFIX + i] != (char) buf[CANARY_PREFIX + i]) {
                assertEquals(
                    new String(buf, CANARY_PREFIX, len, StandardCharsets.US_ASCII),
                    new String(FLOAT_CHAR_BUF, CANARY_PREFIX, clen),
                    "char[] vs byte[] mismatch for float bits=" + Integer.toHexString(Float.floatToRawIntBits(v)));
            }
        }
        Arrays.fill(FLOAT_CHAR_BUF, CANARY_PREFIX, cend, CHAR_CANARY);

        int expectedBits = Float.floatToRawIntBits(v);
        float fast = JsonDoubles.tryParseFloat(buf, CANARY_PREFIX, end);
        assertFalse(Float.isInfinite(fast), "tryParseFloat returned Infinity for " + expected);
        if (!Float.isNaN(fast)) {
            assertEquals(expectedBits, Float.floatToRawIntBits(fast), "tryParseFloat mismatch for " + expected);
        }
        float parsed = JsonNumbers.parseFloat(buf, CANARY_PREFIX, end, false, 0);
        assertEquals(expectedBits, Float.floatToRawIntBits(parsed), "parseFloat mismatch for " + expected);
        Arrays.fill(buf, CANARY_PREFIX, end, CANARY);
    }

    private static void assertDoubleDecimalParity(String s) {
        byte[] bytes = ascii(s);
        double jdk = Double.parseDouble(s);
        double fast = JsonDoubles.tryParseDouble(bytes, 0, bytes.length);
        assertFalse(Double.isInfinite(fast), "tryParseDouble returned Infinity for " + s);
        if (!Double.isFinite(jdk)) {
            assertTrue(Double.isNaN(fast), "expected NaN on overflow for " + s);
            assertWireFormat(() -> JsonNumbers.parseDouble(bytes, 0, bytes.length, false, 0), s);
            return;
        }
        long expectedBits = Double.doubleToRawLongBits(jdk);
        if (!Double.isNaN(fast)) {
            assertEquals(expectedBits, Double.doubleToRawLongBits(fast), "tryParseDouble mismatch for " + s);
        }
        assertEquals(
            expectedBits,
            Double.doubleToRawLongBits(JsonNumbers.parseDouble(bytes, 0, bytes.length, false, 0)),
            "parseDouble mismatch for " + s);
    }

    private static void assertFloatDecimalParity(String s) {
        byte[] bytes = ascii(s);
        float jdk = Float.parseFloat(s);
        float fast = JsonDoubles.tryParseFloat(bytes, 0, bytes.length);
        assertFalse(Float.isInfinite(fast), "tryParseFloat returned Infinity for " + s);
        if (!Float.isFinite(jdk)) {
            assertTrue(Float.isNaN(fast), "expected NaN on overflow for " + s);
            assertWireFormat(() -> JsonNumbers.parseFloat(bytes, 0, bytes.length, false, 0), s);
            return;
        }
        int expectedBits = Float.floatToRawIntBits(jdk);
        if (!Float.isNaN(fast)) {
            assertEquals(expectedBits, Float.floatToRawIntBits(fast), "tryParseFloat mismatch for " + s);
        }
        assertEquals(
            expectedBits,
            Float.floatToRawIntBits(JsonNumbers.parseFloat(bytes, 0, bytes.length, false, 0)),
            "parseFloat mismatch for " + s);
    }

    private static BigDecimal exactBinaryValue(BigInteger significand, int exp2) {
        if (exp2 >= 0) {
            return new BigDecimal(significand.shiftLeft(exp2));
        }
        int p = -exp2;
        return new BigDecimal(significand.multiply(FIVE.pow(p))).movePointLeft(p);
    }

    private static byte[] newCanaryBuffer(int maxPayload) {
        byte[] buf = new byte[CANARY_PREFIX + maxPayload + CANARY_SUFFIX];
        Arrays.fill(buf, CANARY);
        return buf;
    }

    private static char[] newCharCanaryBuffer(int maxPayload) {
        char[] buf = new char[CANARY_PREFIX + maxPayload + CANARY_SUFFIX];
        Arrays.fill(buf, CHAR_CANARY);
        return buf;
    }

    private static void assertCanariesIntact(byte[] buf, int end) {
        for (int i = 0; i < CANARY_PREFIX; i++) {
            assertEquals(CANARY, buf[i], "prefix canary overwritten at " + i);
        }
        for (int i = end; i < buf.length; i++) {
            assertEquals(CANARY, buf[i], "suffix canary overwritten at " + i);
        }
    }

    private static void assertCharCanariesIntact(char[] buf, int end) {
        for (int i = 0; i < CANARY_PREFIX; i++) {
            assertEquals(CHAR_CANARY, buf[i], "char prefix canary overwritten at " + i);
        }
        for (int i = end; i < buf.length; i++) {
            assertEquals(CHAR_CANARY, buf[i], "char suffix canary overwritten at " + i);
        }
    }

    private static boolean matchesAscii(byte[] buf, int offset, int len, String s) {
        for (int i = 0; i < len; i++) {
            if (buf[offset + i] != (byte) s.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    private static void assertWireFormat(Executable action, String label) {
        ProtoException ex = assertThrows(ProtoException.class, action, label);
        assertEquals(ProtoException.Kind.DECODE_ERROR, ex.kind(), label + ": " + ex.getMessage());
    }
}

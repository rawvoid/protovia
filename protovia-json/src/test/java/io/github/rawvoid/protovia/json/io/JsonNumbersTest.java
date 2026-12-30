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

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for JSON numeric parsing/formatting, strict boolean handling, and
 * typed map-key field name parsing in {@link JsonReader} and {@link JsonWriter}.
 *
 * @author Rawvoid
 */
class JsonNumbersTest {

    // ---- Number grammar ----

    @Test
    void rejectsLeadingZerosAndMalformedNumbers() {
        String[] bad = {
            "01", "-01", "00", "-00", "-", "+1", ".5", "1.", "1.e2", "1e", "1e+", "1e-", "0.1.2", "1a"
        };
        for (String num : bad) {
            byte[] utf8 = num.getBytes(StandardCharsets.UTF_8);
            assertWireFormat(() -> JsonReader.of(num).readInt32(), "str int32: " + num);
            assertWireFormat(() -> JsonReader.of(num).readDouble(), "str double: " + num);
            assertWireFormat(() -> JsonReader.of(num).skipValue(), "str skipValue: " + num);
            assertWireFormat(() -> JsonReader.of(utf8).readInt32(), "utf8 int32: " + num);
            assertWireFormat(() -> JsonReader.of(utf8).readDouble(), "utf8 double: " + num);
            assertWireFormat(() -> JsonReader.of(utf8).skipValue(), "utf8 skipValue: " + num);
        }
    }

    // ---- Integers ----

    @Test
    void int32ValidAndRejected() {
        assertEquals(0, JsonReader.of("0").readInt32());
        assertEquals(0, JsonReader.of("-0").readInt32());
        assertEquals(Integer.MIN_VALUE, JsonReader.of("-2147483648").readInt32());
        assertEquals(Integer.MAX_VALUE, JsonReader.of("2147483647").readInt32());
        assertEquals(42, JsonReader.of("\"42\"").readInt32());
        assertEquals(42, JsonReader.of("\"\\u0034\\u0032\"").readInt32());
        assertEquals(1000, JsonReader.of("1e3").readInt32());
        assertEquals(1000, JsonReader.of("\"1e3\"").readInt32());
        assertEquals(1, JsonReader.of("1.0").readInt32());
        assertEquals(1, JsonReader.of("\"1.0\"").readInt32());
        assertEquals(15, JsonReader.of("1.5e1").readInt32());
        assertEquals(15, JsonReader.of("\"1.5e1\"").readInt32());
        assertEquals(0, JsonReader.of("0e999999999").readInt32());
        assertEquals(0, JsonReader.of("\"0e999999999\"").readInt32());
        assertEquals(0, JsonReader.of("\"-0.00e-999999999\"").readInt32());
        assertEquals(1, JsonReader.of("100e-2").readInt32());

        String[] rejected = {
            "2147483648",
            "\"2147483648\"",
            "-2147483649",
            "\"-2147483649\"",
            "1.5",
            "\"1.5\"",
            "01",
            "\"01\"",
            "+1",
            "\"+1\"",
            "\" 1 \"",
            "1e4294967296",
            "\"1e4294967296\"",
            "\"1e-4294967296\"",
            "\"\"",
            "\"-\"",
            "true",
            "null"
        };
        for (String json : rejected) {
            assertWireFormat(() -> JsonReader.of(json).readInt32(), "str: " + json);
            assertWireFormat(() -> JsonReader.of(json.getBytes(StandardCharsets.UTF_8)).readInt32(), "utf8: " + json);
        }

        int[] writeValues = {0, 1, -1, 9, 10, 99, 100, Integer.MAX_VALUE, Integer.MIN_VALUE};
        for (int v : writeValues) {
            JsonWriter w = JsonWriter.of();
            w.writeInt32(v);
            assertEquals(Integer.toString(v), w.toJsonString());
            assertEquals(v, JsonReader.of(w.toUtf8Bytes()).readInt32());
        }
    }

    @Test
    void writeInt32AndUInt32ByteAndCharParityAcrossSmallAndBoundaryValues() {
        byte[] bbuf = new byte[24];
        char[] cbuf = new char[24];
        int off = 4;

        int[] extras = {
            -1000, -999, -101, -100, 100, 101, 999, 1000,
            999_999, 1_000_000, 999_999_999, 1_000_000_000,
            Integer.MAX_VALUE - 1, Integer.MAX_VALUE,
            Integer.MIN_VALUE, Integer.MIN_VALUE + 1,
            0x8000_0000, 0x8000_0001, 0xFFFF_FFFE, 0xFFFF_FFFF
        };

        for (int v = -105; v <= 105; v++) {
            assertInt32AndUInt32FormatParity(v, bbuf, cbuf, off);
        }
        for (int v : extras) {
            assertInt32AndUInt32FormatParity(v, bbuf, cbuf, off);
        }
    }

    @Test
    void writeInt32MergedSignAndUnalignedShortLeBoundaryValues() {
        String[][] cases = {
            {String.valueOf(Integer.MIN_VALUE), "-2147483648"},
            {String.valueOf(Integer.MIN_VALUE + 1), "-2147483647"},
            {"-1000", "-1000"},
            {"-100", "-100"},
            {"-99", "-99"},
            {"-10", "-10"},
            {"-9", "-9"},
            {"-1", "-1"},
            {"0", "0"},
            {"1", "1"},
            {"9", "9"},
            {"10", "10"},
            {"99", "99"},
            {"100", "100"},
            {"1000", "1000"},
            {String.valueOf(Integer.MAX_VALUE - 1), "2147483646"},
            {String.valueOf(Integer.MAX_VALUE), "2147483647"}
        };
        byte[] bbuf = new byte[32];
        char[] cbuf = new char[32];
        for (int off = 1; off <= 8; off++) {
            for (String[] tc : cases) {
                int v = Integer.parseInt(tc[0]);
                String expected = tc[1];
                java.util.Arrays.fill(bbuf, (byte) 0x5A);
                java.util.Arrays.fill(cbuf, '\u5A5A');
                int bend = JsonNumbers.writeInt32(v, bbuf, off);
                int cend = JsonNumbers.writeInt32(v, cbuf, off);
                assertEquals(expected, new String(bbuf, off, bend - off, StandardCharsets.US_ASCII),
                    "byte[] off=" + off + " v=" + v);
                assertEquals(expected, new String(cbuf, off, cend - off),
                    "char[] off=" + off + " v=" + v);
                assertEquals((byte) 0x5A, bbuf[off - 1]);
                assertEquals((byte) 0x5A, bbuf[bend]);
                assertEquals('\u5A5A', cbuf[off - 1]);
                assertEquals('\u5A5A', cbuf[cend]);
            }
        }
    }

    private static void assertInt32AndUInt32FormatParity(int v, byte[] bbuf, char[] cbuf, int off) {
        String expectedSigned = Integer.toString(v);
        java.util.Arrays.fill(bbuf, (byte) 0x5A);
        java.util.Arrays.fill(cbuf, '\u5A5A');
        int bend = JsonNumbers.writeInt32(v, bbuf, off);
        int cend = JsonNumbers.writeInt32(v, cbuf, off);
        assertEquals(expectedSigned, new String(bbuf, off, bend - off, StandardCharsets.US_ASCII));
        assertEquals(expectedSigned, new String(cbuf, off, cend - off));
        assertEquals((byte) 0x5A, bbuf[off - 1]);
        assertEquals((byte) 0x5A, bbuf[bend]);
        assertEquals('\u5A5A', cbuf[off - 1]);
        assertEquals('\u5A5A', cbuf[cend]);

        String expectedUnsigned = Integer.toUnsignedString(v);
        java.util.Arrays.fill(bbuf, (byte) 0x5A);
        java.util.Arrays.fill(cbuf, '\u5A5A');
        int ubend = JsonNumbers.writeUInt32(v, bbuf, off);
        int ucend = JsonNumbers.writeUInt32(v, cbuf, off);
        assertEquals(expectedUnsigned, new String(bbuf, off, ubend - off, StandardCharsets.US_ASCII));
        assertEquals(expectedUnsigned, new String(cbuf, off, ucend - off));
        assertEquals((byte) 0x5A, bbuf[off - 1]);
        assertEquals((byte) 0x5A, bbuf[ubend]);
        assertEquals('\u5A5A', cbuf[off - 1]);
        assertEquals('\u5A5A', cbuf[ucend]);
    }

    @Test
    void uint32ValidAndRejected() {
        assertEquals(0, JsonReader.of("0").readUInt32());
        assertEquals(0, JsonReader.of("-0").readUInt32());
        assertEquals(0, JsonReader.of("\"-0\"").readUInt32());
        assertEquals(0, JsonReader.of("-0.0").readUInt32());
        assertEquals(0xFFFF_FFFF, JsonReader.of("4294967295").readUInt32());
        assertEquals(0xFFFF_FFFF, JsonReader.of("\"4294967295\"").readUInt32());
        assertEquals(0x8000_0000, JsonReader.of("2147483648").readUInt32());
        assertEquals(1000, JsonReader.of("\"1e3\"").readUInt32());
        assertEquals(15, JsonReader.of("1.5e1").readUInt32());
        assertEquals(0, JsonReader.of("\"0e999999999\"").readUInt32());

        String[] rejected = {
            "-1", "\"-1\"", "-1.0", "4294967296", "\"4294967296\"",
            "1.5", "\"1.5\"", "01", "\"01\"", "\"+1\"", "\" 1 \"", "\"1e4294967296\""
        };
        for (String json : rejected) {
            assertWireFormat(() -> JsonReader.of(json).readUInt32(), "str: " + json);
            assertWireFormat(() -> JsonReader.of(json.getBytes(StandardCharsets.UTF_8)).readUInt32(), "utf8: " + json);
        }

        int[] writeValues = {0, 1, 9, 10, Integer.MAX_VALUE, 0x8000_0000, -1};
        for (int v : writeValues) {
            JsonWriter w = JsonWriter.of();
            w.writeUInt32(v);
            assertEquals(Integer.toUnsignedString(v), w.toJsonString());
            assertEquals(v, JsonReader.of(w.toUtf8Bytes()).readUInt32());
        }
    }

    @Test
    void int64ValidAndRejected() {
        assertEquals(0L, JsonReader.of("0").readInt64());
        assertEquals(0L, JsonReader.of("-0").readInt64());
        assertEquals(Long.MIN_VALUE, JsonReader.of("-9223372036854775808").readInt64());
        assertEquals(Long.MIN_VALUE, JsonReader.of("\"-9223372036854775808\"").readInt64());
        assertEquals(Long.MAX_VALUE, JsonReader.of("9223372036854775807").readInt64());
        assertEquals(Long.MAX_VALUE, JsonReader.of("\"9223372036854775807\"").readInt64());
        // Beyond IEEE 754 double 2^53 exact precision.
        assertEquals(9007199254740993L, JsonReader.of("9007199254740993").readInt64());
        assertEquals(9007199254740993L, JsonReader.of("\"9007199254740993\"").readInt64());
        assertEquals(-9007199254740993L, JsonReader.of("-9007199254740993").readInt64());
        assertEquals(1_000_000_000_000_000_000L, JsonReader.of("\"1e18\"").readInt64());
        assertEquals(Long.MAX_VALUE, JsonReader.of("\"9223372036854775807.0\"").readInt64());
        assertEquals(0L, JsonReader.of("\"0e999999999\"").readInt64());

        String[] rejected = {
            "9223372036854775808",
            "\"9223372036854775808\"",
            "-9223372036854775809",
            "\"-9223372036854775809\"",
            "\"18446744073709551615\"",
            "\"1e19\"",
            "\"1e4294967296\"",
            "\"1.5\"",
            "\"01\"",
            "\"+1\"",
            "\" 1 \""
        };
        for (String json : rejected) {
            assertWireFormat(() -> JsonReader.of(json).readInt64(), json);
        }

        long[] writeValues = {
            0L, 1L, -1L, 9007199254740993L, 1_000_000_000_000_000_000L,
            Long.MAX_VALUE, Long.MIN_VALUE
        };
        for (long v : writeValues) {
            JsonWriter w = JsonWriter.of();
            w.writeInt64(v);
            assertEquals("\"" + Long.toString(v) + "\"", w.toJsonString());
            assertEquals(v, JsonReader.of(w.toUtf8Bytes()).readInt64());
        }
    }

    @Test
    void uint64ValidAndRejected() {
        assertEquals(0L, JsonReader.of("0").readUInt64());
        assertEquals(0L, JsonReader.of("-0").readUInt64());
        assertEquals(0L, JsonReader.of("\"-0\"").readUInt64());
        assertEquals(-1L, JsonReader.of("18446744073709551615").readUInt64());
        assertEquals(-1L, JsonReader.of("\"18446744073709551615\"").readUInt64());
        assertEquals(-1L, JsonReader.of("\"18446744073709551615.0\"").readUInt64());
        assertEquals(Long.parseUnsignedLong("10000000000000000000"), JsonReader.of("\"1e19\"").readUInt64());
        assertEquals(0L, JsonReader.of("\"0e999999999\"").readUInt64());

        String[] rejected = {
            "-1", "\"-1\"", "-1.0", "18446744073709551616", "\"18446744073709551616\"",
            "184467440737095516150", "\"1e20\"", "\"1e4294967296\"",
            "\"1.5\"", "\"01\"", "\"+1\"", "\" 1 \""
        };
        for (String json : rejected) {
            assertWireFormat(() -> JsonReader.of(json).readUInt64(), json);
        }

        long[] writeValues = {
            0L, 1L, Long.MAX_VALUE,
            Long.parseUnsignedLong("9999999999999999999"),
            Long.parseUnsignedLong("10000000000000000000"),
            -1L
        };
        String[] expectedText = {
            "\"0\"",
            "\"1\"",
            "\"9223372036854775807\"",
            "\"9999999999999999999\"",
            "\"10000000000000000000\"",
            "\"18446744073709551615\""
        };
        for (int i = 0; i < writeValues.length; i++) {
            JsonWriter w = JsonWriter.of();
            w.writeUInt64(writeValues[i]);
            assertEquals(expectedText[i], w.toJsonString());
            assertEquals(writeValues[i], JsonReader.of(w.toUtf8Bytes()).readUInt64());
        }
    }

    @Test
    void exactIntegerExponentAndBoundaryCases() {
        // Unsigned 64-bit max via negative and positive exponents.
        assertEquals(-1L, JsonReader.of("184467440737095516150e-1").readUInt64());
        assertEquals(-1L, JsonReader.of("\"184467440737095516150e-1\"").readUInt64());
        assertEquals(-1L, JsonReader.of("1.8446744073709551615e19").readUInt64());
        assertEquals(-1L, JsonReader.of("\"1.8446744073709551615e19\"").readUInt64());
        assertWireFormat(() -> JsonReader.of("184467440737095516150e-1").readInt64());
        assertWireFormat(() -> JsonReader.of("1.8446744073709551615e19").readInt64());

        // Signed 64-bit min vs max+1 via scientific notation.
        assertEquals(Long.MIN_VALUE, JsonReader.of("-9.223372036854775808e18").readInt64());
        assertEquals(Long.MIN_VALUE, JsonReader.of("\"-9.223372036854775808e18\"").readInt64());
        assertWireFormat(() -> JsonReader.of("9.223372036854775808e18").readInt64());
        assertWireFormat(() -> JsonReader.of("\"9.223372036854775808e18\"").readInt64());
        assertEquals(Long.MIN_VALUE, JsonReader.of("9.223372036854775808e18").readUInt64());

        // Unsigned 64-bit trailing-zero multiplication boundary: (2^64-1)/10 * 10 vs +10 overflow.
        assertEquals(
            Long.parseUnsignedLong("18446744073709551610"),
            JsonReader.of("1844674407370955161e1").readUInt64());
        assertEquals(
            Long.parseUnsignedLong("18446744073709551610"),
            JsonReader.of("\"1844674407370955161e1\"").readUInt64());
        assertWireFormat(() -> JsonReader.of("1844674407370955162e1").readUInt64());
        assertWireFormat(() -> JsonReader.of("\"1844674407370955162e1\"").readUInt64());

        // Fractional shift to exact integer vs remaining fractional digit.
        assertEquals(1, JsonReader.of("0.001e3").readInt32());
        assertEquals(1, JsonReader.of("\"0.001e3\"").readInt32());
        assertEquals(1, JsonReader.of("0.001e3").readUInt32());
        assertEquals(1L, JsonReader.of("0.001e3").readInt64());
        assertEquals(1L, JsonReader.of("0.001e3").readUInt64());
        assertWireFormat(() -> JsonReader.of("0.001e2").readInt32());
        assertWireFormat(() -> JsonReader.of("\"0.001e2\"").readInt32());
        assertWireFormat(() -> JsonReader.of("0.001e2").readUInt32());
        assertWireFormat(() -> JsonReader.of("0.001e2").readInt64());
        assertWireFormat(() -> JsonReader.of("0.001e2").readUInt64());

        // RFC 8259 leading zero in exponent and signed zero exponents.
        assertEquals(10, JsonReader.of("1e01").readInt32());
        assertEquals(10, JsonReader.of("\"1e01\"").readInt32());
        assertEquals(10L, JsonReader.of("1e01").readInt64());
        assertEquals(1, JsonReader.of("1e+0").readInt32());
        assertEquals(1, JsonReader.of("\"1e+0\"").readUInt32());
        assertEquals(1L, JsonReader.of("1e-0").readInt64());
        assertEquals(1L, JsonReader.of("\"1e-0\"").readUInt64());
    }

    // ---- Floating-point & Booleans ----

    @Test
    void floatAndDoubleSpecialValuesNegativeZeroAndRejections() {
        // Negative zero sign preserved for float and double.
        JsonWriter wf = JsonWriter.of();
        wf.writeFloat(-0.0f);
        assertEquals("-0.0", wf.toJsonString());
        assertEquals(Float.floatToRawIntBits(-0.0f), Float.floatToRawIntBits(JsonReader.of(wf.toUtf8Bytes()).readFloat()));
        assertEquals(Float.floatToRawIntBits(-0.0f), Float.floatToRawIntBits(JsonReader.of("-0").readFloat()));
        assertEquals(Float.floatToRawIntBits(-0.0f), Float.floatToRawIntBits(JsonReader.of("\"-0.0\"").readFloat()));

        JsonWriter wd = JsonWriter.of();
        wd.writeDouble(-0.0d);
        assertEquals("-0.0", wd.toJsonString());
        assertEquals(Double.doubleToRawLongBits(-0.0d), Double.doubleToRawLongBits(JsonReader.of(wd.toUtf8Bytes()).readDouble()));
        assertEquals(Double.doubleToRawLongBits(-0.0d), Double.doubleToRawLongBits(JsonReader.of("-0").readDouble()));
        assertEquals(Double.doubleToRawLongBits(-0.0d), Double.doubleToRawLongBits(JsonReader.of("\"-0.0\"").readDouble()));

        // Quoted NaN / Infinity / -Infinity output and input.
        JsonWriter wNaN = JsonWriter.of();
        wNaN.writeFloat(Float.NaN);
        assertEquals("\"NaN\"", wNaN.toJsonString());
        assertTrue(Float.isNaN(JsonReader.of("\"NaN\"").readFloat()));
        assertTrue(Double.isNaN(JsonReader.of("\"NaN\"").readDouble()));

        JsonWriter wInf = JsonWriter.of();
        wInf.writeDouble(Double.POSITIVE_INFINITY);
        assertEquals("\"Infinity\"", wInf.toJsonString());
        assertEquals(Float.POSITIVE_INFINITY, JsonReader.of("\"Infinity\"").readFloat());
        assertEquals(Double.POSITIVE_INFINITY, JsonReader.of("\"Infinity\"").readDouble());

        JsonWriter wNegInf = JsonWriter.of();
        wNegInf.writeFloat(Float.NEGATIVE_INFINITY);
        assertEquals("\"-Infinity\"", wNegInf.toJsonString());
        assertEquals(Float.NEGATIVE_INFINITY, JsonReader.of("\"-Infinity\"").readFloat());
        assertEquals(Double.NEGATIVE_INFINITY, JsonReader.of("\"-Infinity\"").readDouble());

        // Finite values round-trip.
        assertEquals(3.25f, JsonReader.of("3.25").readFloat());
        assertEquals(3.25d, JsonReader.of("\"3.25\"").readDouble());

        // Exact IEEE 754 finite-max vs overflow boundaries.
        assertEquals(Float.MAX_VALUE, JsonReader.of("3.4028235e38").readFloat());
        assertEquals(Float.MAX_VALUE, JsonReader.of("\"3.4028235e38\"").readFloat());
        assertEquals(-Float.MAX_VALUE, JsonReader.of("-3.4028235e38").readFloat());
        assertWireFormat(() -> JsonReader.of("3.4028236e38").readFloat());
        assertWireFormat(() -> JsonReader.of("\"3.4028236e38\"").readFloat());
        assertWireFormat(() -> JsonReader.of("-3.4028236e38").readFloat());

        assertEquals(Double.MAX_VALUE, JsonReader.of("1.7976931348623157e308").readDouble());
        assertEquals(Double.MAX_VALUE, JsonReader.of("\"1.7976931348623157e308\"").readDouble());
        assertEquals(-Double.MAX_VALUE, JsonReader.of("-1.7976931348623157e308").readDouble());
        // IEEE 754 half-ULP above Double.MAX_VALUE is ~1.7976931348623158079e308:
        // 1.7976931348623158e308 rounds to Double.MAX_VALUE; 1.797693134862315808e308 overflows.
        assertEquals(Double.MAX_VALUE, JsonReader.of("1.7976931348623158e308").readDouble());
        assertEquals(Double.MAX_VALUE, JsonReader.of("1.797693134862315807e308").readDouble());
        assertWireFormat(() -> JsonReader.of("1.797693134862315808e308").readDouble());
        assertWireFormat(() -> JsonReader.of("\"1.797693134862315808e308\"").readDouble());
        assertWireFormat(() -> JsonReader.of("-1.797693134862315808e308").readDouble());
        assertWireFormat(() -> JsonReader.of("1.7976931348623159e308").readDouble());
        assertWireFormat(() -> JsonReader.of("\"1.7976931348623159e308\"").readDouble());

        // Unquoted NaN / Infinity rejected.
        for (String unquoted : new String[]{"NaN", "Infinity", "-Infinity"}) {
            assertWireFormat(() -> JsonReader.of(unquoted).readFloat(), "float: " + unquoted);
            assertWireFormat(() -> JsonReader.of(unquoted).readDouble(), "double: " + unquoted);
        }

        // Overflow rejected.
        assertWireFormat(() -> JsonReader.of("1e40").readFloat());
        assertWireFormat(() -> JsonReader.of("-1e40").readFloat());
        assertWireFormat(() -> JsonReader.of("\"1e40\"").readFloat());
        assertWireFormat(() -> JsonReader.of("1e309").readDouble());
        assertWireFormat(() -> JsonReader.of("-1e309").readDouble());
        assertWireFormat(() -> JsonReader.of("\"1e309\"").readDouble());

        // Java-specific / non-RFC-8259 quoted strings rejected.
        String[] badQuoted = {
            "\"1.0f\"", "\"1.0F\"", "\"1.0d\"", "\"1.0D\"", "\"0x1p0\"",
            "\"+1.0\"", "\" 1.0 \"", "\"\\u00001.0\"", "\"01\"", "\".5\"",
            "\"1.\"", "\"+Infinity\"", "\"nan\"", "\"infinity\"", "\"\"", "\"-\""
        };
        for (String json : badQuoted) {
            assertWireFormat(() -> JsonReader.of(json).readFloat(), "float: " + json);
            assertWireFormat(() -> JsonReader.of(json).readDouble(), "double: " + json);
        }
    }

    @Test
    void boolStrict() {
        JsonWriter w = JsonWriter.of();
        w.beginArray();
        w.writeBool(true);
        w.writeBool(false);
        w.endArray();
        assertEquals("[true,false]", w.toJsonString());

        JsonReader r = JsonReader.of(w.toUtf8Bytes());
        r.beginArray();
        assertTrue(r.nextElement());
        assertTrue(r.readBool());
        assertTrue(r.nextElement());
        assertFalse(r.readBool());
        assertFalse(r.nextElement());
        r.endArray();
        r.ensureEnd();

        for (String bad : new String[]{"\"true\"", "\"false\"", "1", "0", "null", "True", "FALSE"}) {
            assertWireFormat(() -> JsonReader.of(bad).readBool(), bad);
        }
    }

    // ---- Typed map-key parsing ----

    @Test
    void fieldNameAsTypedMapKeys() {
        JsonReader r = JsonReader.of(
            "{\"-2147483648\":1,\"4294967295\":2,\"-9223372036854775808\":3,"
                + "\"18446744073709551615\":4,\"true\":5,\"false\":6,\"0\":7}");
        r.beginObject();

        assertTrue(r.nextField());
        assertEquals(Integer.MIN_VALUE, r.fieldNameAsInt32());
        assertEquals(1, r.readInt32());

        assertTrue(r.nextField());
        assertEquals(0xFFFF_FFFF, r.fieldNameAsUInt32());
        assertEquals(2, r.readInt32());

        assertTrue(r.nextField());
        assertEquals(Long.MIN_VALUE, r.fieldNameAsInt64());
        assertEquals(3, r.readInt32());

        assertTrue(r.nextField());
        assertEquals(-1L, r.fieldNameAsUInt64());
        assertEquals(4, r.readInt32());

        assertTrue(r.nextField());
        assertTrue(r.fieldNameAsBool());
        assertEquals(5, r.readInt32());

        assertTrue(r.nextField());
        assertFalse(r.fieldNameAsBool());
        assertEquals(6, r.readInt32());

        assertTrue(r.nextField());
        assertEquals(0, r.fieldNameAsInt32());
        assertEquals(0, r.fieldNameAsUInt32());
        assertEquals(0L, r.fieldNameAsInt64());
        assertEquals(0L, r.fieldNameAsUInt64());
        assertEquals(7, r.readInt32());

        assertFalse(r.nextField());
        r.endObject();
        r.ensureEnd();

        String[] badIntKeys = {"", "-", "-0", "00", "-00", "-01", "01", "+1", " 1", "1 ", "1.0", "1e2", "abc"};
        for (String key : badIntKeys) {
            String json = "{\"" + key + "\":1}";
            assertWireFormat(() -> {
                JsonReader jr = JsonReader.of(json);
                jr.beginObject();
                assertTrue(jr.nextField());
                jr.fieldNameAsInt32();
            }, "int32 key: " + key);
            assertWireFormat(() -> {
                JsonReader jr = JsonReader.of(json);
                jr.beginObject();
                assertTrue(jr.nextField());
                jr.fieldNameAsUInt32();
            }, "uint32 key: " + key);
            assertWireFormat(() -> {
                JsonReader jr = JsonReader.of(json);
                jr.beginObject();
                assertTrue(jr.nextField());
                jr.fieldNameAsInt64();
            }, "int64 key: " + key);
            assertWireFormat(() -> {
                JsonReader jr = JsonReader.of(json);
                jr.beginObject();
                assertTrue(jr.nextField());
                jr.fieldNameAsUInt64();
            }, "uint64 key: " + key);
        }

        // Range and sign rejections on map keys.
        assertKeyError("2147483648", JsonReader::fieldNameAsInt32);
        assertKeyError("-2147483649", JsonReader::fieldNameAsInt32);
        assertKeyError("-1", JsonReader::fieldNameAsUInt32);
        assertKeyError("-0", JsonReader::fieldNameAsUInt32);
        assertKeyError("4294967296", JsonReader::fieldNameAsUInt32);
        assertKeyError("9223372036854775808", JsonReader::fieldNameAsInt64);
        assertKeyError("-9223372036854775809", JsonReader::fieldNameAsInt64);
        assertKeyError("-1", JsonReader::fieldNameAsUInt64);
        assertKeyError("-0", JsonReader::fieldNameAsUInt64);
        assertKeyError("18446744073709551616", JsonReader::fieldNameAsUInt64);

        for (String badBool : new String[]{"", "TRUE", "False", "1", "0", " true"}) {
            assertKeyError(badBool, JsonReader::fieldNameAsBool);
        }
    }

    // ---- Fast length, DIGIT_PAIRS & fused reader vs slow fallback ----

    @Test
    void integerLengthAtEveryPowerOf10Boundary() {
        byte[] buf = new byte[32];

        // int32: 0, +-10^k (+-1) for k=0..9, Integer.MAX_VALUE, Integer.MIN_VALUE (+1).
        int p32 = 1;
        for (int k = 0; k <= 9; k++) {
            int[] candidates = (k == 0)
                ? new int[]{0, 1, -1}
                : new int[]{p32 - 1, p32, p32 + 1, -(p32 - 1), -p32, -(p32 + 1)};
            for (int v : candidates) {
                assertInt32LengthAndWrite(v, buf);
            }
            if (k < 9) {
                p32 *= 10;
            }
        }
        assertInt32LengthAndWrite(Integer.MAX_VALUE, buf);
        assertInt32LengthAndWrite(Integer.MIN_VALUE + 1, buf);
        assertInt32LengthAndWrite(Integer.MIN_VALUE, buf);

        // uint32: 0, 10^k (+-1) for k=0..9, 0x7FFF_FFFF, 0x8000_0000, -1 (4294967295).
        int u32 = 1;
        for (int k = 0; k <= 9; k++) {
            int[] candidates = (k == 0) ? new int[]{0, 1} : new int[]{u32 - 1, u32, u32 + 1};
            for (int v : candidates) {
                assertUInt32LengthAndWrite(v, buf);
            }
            if (k < 9) {
                u32 *= 10;
            }
        }
        assertUInt32LengthAndWrite(0x7FFF_FFFF, buf);
        assertUInt32LengthAndWrite(0x8000_0000, buf);
        assertUInt32LengthAndWrite(-1, buf);

        // int64: 0, +-10^k (+-1) for k=0..18, Long.MAX_VALUE, Long.MIN_VALUE (+1).
        long p64 = 1L;
        for (int k = 0; k <= 18; k++) {
            long[] candidates = (k == 0)
                ? new long[]{0L, 1L, -1L}
                : new long[]{p64 - 1L, p64, p64 + 1L, -(p64 - 1L), -p64, -(p64 + 1L)};
            for (long v : candidates) {
                assertInt64LengthAndWrite(v, buf);
            }
            if (k < 18) {
                p64 *= 10L;
            }
        }
        assertInt64LengthAndWrite(Long.MAX_VALUE, buf);
        assertInt64LengthAndWrite(Long.MIN_VALUE + 1L, buf);
        assertInt64LengthAndWrite(Long.MIN_VALUE, buf);

        // uint64: 0, 10^k (+-1) for k=0..18, Long.MAX_VALUE, 10^19 - 1, 10^19, -1L.
        long u64 = 1L;
        for (int k = 0; k <= 18; k++) {
            long[] candidates = (k == 0) ? new long[]{0L, 1L} : new long[]{u64 - 1L, u64, u64 + 1L};
            for (long v : candidates) {
                assertUInt64LengthAndWrite(v, buf);
            }
            if (k < 18) {
                u64 *= 10L;
            }
        }
        long tenPow19 = Long.parseUnsignedLong("10000000000000000000");
        assertUInt64LengthAndWrite(Long.MAX_VALUE, buf);
        assertUInt64LengthAndWrite(tenPow19 - 1L, buf);
        assertUInt64LengthAndWrite(tenPow19, buf);
        assertUInt64LengthAndWrite(-1L, buf);
    }

    @Test
    void digitPairsLittleEndianByteOrderAllRanges() {
        byte[] buf = new byte[32];
        for (int v = 0; v <= 99_999; v++) {
            String expected = Integer.toString(v);
            int len32 = JsonNumbers.writeInt32(v, buf, 0);
            assertEquals(expected, new String(buf, 0, len32, StandardCharsets.US_ASCII), "i32 " + v);
            int lenU32 = JsonNumbers.writeUInt32(v, buf, 0);
            assertEquals(expected, new String(buf, 0, lenU32, StandardCharsets.US_ASCII), "u32 " + v);
            int len64 = JsonNumbers.writeInt64(v, buf, 0);
            assertEquals(expected, new String(buf, 0, len64, StandardCharsets.US_ASCII), "i64 " + v);
            int lenU64 = JsonNumbers.writeUInt64(v, buf, 0);
            assertEquals(expected, new String(buf, 0, lenU64, StandardCharsets.US_ASCII), "u64 " + v);
        }
    }

    @Test
    void fusedIntegerReadersVsSlowFallbacks() {
        // Negative zero forms on all four integer readers.
        for (String zero : new String[]{"0", "-0", "\"-0\"", "-0.0", "\"-0.0\""}) {
            assertEquals(0, JsonReader.of(zero).readInt32(), "int32 " + zero);
            assertEquals(0, JsonReader.of(zero).readUInt32(), "uint32 " + zero);
            assertEquals(0L, JsonReader.of(zero).readInt64(), "int64 " + zero);
            assertEquals(0L, JsonReader.of(zero).readUInt64(), "uint64 " + zero);
        }

        // 9-digit (fused fast path) and 10-digit (slow fallback) int32 & uint32, standalone & delimited.
        assertInt32Both("999999999", 999_999_999);
        assertInt32Both("-999999999", -999_999_999);
        assertInt32Both("1000000000", 1_000_000_000);
        assertInt32Both("-1000000000", -1_000_000_000);
        assertInt32Both("2147483647", Integer.MAX_VALUE);
        assertInt32Both("-2147483648", Integer.MIN_VALUE);
        assertWireFormat(() -> JsonReader.of("2147483648").readInt32(), "int32 max+1");
        assertWireFormat(() -> JsonReader.of("-2147483649").readInt32(), "int32 min-1");

        assertUInt32Both("999999999", 999_999_999);
        assertUInt32Both("1000000000", 1_000_000_000);
        assertUInt32Both("2147483648", 0x8000_0000);
        assertUInt32Both("4294967295", 0xFFFF_FFFF);
        assertWireFormat(() -> JsonReader.of("4294967296").readUInt32(), "uint32 max+1");

        // 18/19/20-digit quoted and unquoted int64 & uint64 (fast vs slow path).
        assertInt64QuotedAndUnquoted("999999999999999999", 999_999_999_999_999_999L);
        assertInt64QuotedAndUnquoted("-999999999999999999", -999_999_999_999_999_999L);
        assertInt64QuotedAndUnquoted("9223372036854775807", Long.MAX_VALUE);
        assertInt64QuotedAndUnquoted("-9223372036854775808", Long.MIN_VALUE);
        assertWireFormat(() -> JsonReader.of("9223372036854775808").readInt64(), "int64 max+1");
        assertWireFormat(() -> JsonReader.of("\"9223372036854775808\"").readInt64(), "int64 q max+1");
        assertWireFormat(() -> JsonReader.of("-9223372036854775809").readInt64(), "int64 min-1");
        assertWireFormat(() -> JsonReader.of("\"-9223372036854775809\"").readInt64(), "int64 q min-1");

        long u64_19 = Long.parseUnsignedLong("9999999999999999999");
        long u64_20 = Long.parseUnsignedLong("10000000000000000000");
        assertUInt64QuotedAndUnquoted("9223372036854775808", Long.MIN_VALUE);
        assertUInt64QuotedAndUnquoted("9999999999999999999", u64_19);
        assertUInt64QuotedAndUnquoted("10000000000000000000", u64_20);
        assertUInt64QuotedAndUnquoted("18446744073709551615", -1L);
        assertWireFormat(() -> JsonReader.of("18446744073709551616").readUInt64(), "uint64 max+1");
        assertWireFormat(() -> JsonReader.of("\"18446744073709551616\"").readUInt64(), "uint64 q max+1");

        // Fallback syntax across all four readers.
        assertEquals(42, JsonReader.of("\"\\u0034\\u0032\"").readInt32());
        assertEquals(42, JsonReader.of("\"\\u0034\\u0032\"").readUInt32());
        assertEquals(42L, JsonReader.of("\"\\u0034\\u0032\"").readInt64());
        assertEquals(42L, JsonReader.of("\"\\u0034\\u0032\"").readUInt64());

        assertEquals(1000, JsonReader.of("1e3").readInt32());
        assertEquals(1000, JsonReader.of("1e3").readUInt32());
        assertEquals(1000L, JsonReader.of("1e3").readInt64());
        assertEquals(1000L, JsonReader.of("1e3").readUInt64());

        assertEquals(1, JsonReader.of("1.0").readInt32());
        assertEquals(1, JsonReader.of("1.0").readUInt32());
        assertEquals(1L, JsonReader.of("1.0").readInt64());
        assertEquals(1L, JsonReader.of("1.0").readUInt64());

        for (String bad : new String[]{"\"123", "01", "1a"}) {
            assertWireFormat(() -> JsonReader.of(bad).readInt32(), "int32 " + bad);
            assertWireFormat(() -> JsonReader.of(bad).readUInt32(), "uint32 " + bad);
            assertWireFormat(() -> JsonReader.of(bad).readInt64(), "int64 " + bad);
            assertWireFormat(() -> JsonReader.of(bad).readUInt64(), "uint64 " + bad);
        }
        assertWireFormat(() -> JsonReader.of("-1").readUInt32(), "uint32 -1");
        assertWireFormat(() -> JsonReader.of("-1").readUInt64(), "uint64 -1");
    }

    @Test
    void mapKeyErrorByteOffsetParityBetweenStringAndUtf8Readers() {
        String json = "{\"中bad\":1}";
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        KeyParser[] parsers = {
            JsonReader::fieldNameAsInt32,
            JsonReader::fieldNameAsUInt32,
            JsonReader::fieldNameAsInt64,
            JsonReader::fieldNameAsUInt64,
            JsonReader::fieldNameAsBool
        };
        for (KeyParser parser : parsers) {
            ProtoException strEx = assertThrows(ProtoException.class, () -> {
                JsonReader r = JsonReader.of(json);
                r.beginObject();
                assertTrue(r.nextField());
                parser.parse(r);
            });
            ProtoException utf8Ex = assertThrows(ProtoException.class, () -> {
                JsonReader r = JsonReader.of(bytes);
                r.beginObject();
                assertTrue(r.nextField());
                parser.parse(r);
            });
            assertEquals(utf8Ex.getMessage(), strEx.getMessage());
        }
        String asciiBad = "{\"bad\":1}";
        byte[] asciiBytes = asciiBad.getBytes(StandardCharsets.UTF_8);
        for (KeyParser parser : parsers) {
            ProtoException strEx = assertThrows(ProtoException.class, () -> {
                JsonReader r = JsonReader.of(asciiBad);
                r.beginObject();
                assertTrue(r.nextField());
                parser.parse(r);
            });
            ProtoException utf8Ex = assertThrows(ProtoException.class, () -> {
                JsonReader r = JsonReader.of(asciiBytes);
                r.beginObject();
                assertTrue(r.nextField());
                parser.parse(r);
            });
            assertEquals(utf8Ex.getMessage(), strEx.getMessage());
        }
    }

    @Test
    void strictDecimalIntegerMapKeyExactErrorMessagesAndOffsets() {
        // Exercises all cold decodeErrorAt branches in parseStrictDecimalInteger (byte[] + errSrc)
        // and parseStrictDecimalIntegerStr (String) with exact message parity.
        assertMapKeyExactError("", JsonReader::fieldNameAsInt32, "empty integer map key at byte ");
        assertMapKeyExactError("-1", JsonReader::fieldNameAsUInt32, "negative unsigned integer map key at byte ");
        assertMapKeyExactError("-0", JsonReader::fieldNameAsUInt64, "negative unsigned integer map key at byte ");
        assertMapKeyExactError("-", JsonReader::fieldNameAsInt32, "invalid integer map key at byte ");
        assertMapKeyExactError("-0", JsonReader::fieldNameAsInt32, "invalid integer map key at byte ");
        assertMapKeyExactError("01", JsonReader::fieldNameAsInt64, "invalid integer map key at byte ");
        assertMapKeyExactError("a1", JsonReader::fieldNameAsInt64, "invalid integer map key at byte ");
        assertMapKeyExactError("12x", JsonReader::fieldNameAsInt32, "invalid integer map key at byte ");
        // Over-long key containing a non-digit must still report syntax error ("invalid"), not range.
        assertMapKeyExactError(
            "123456789012345678901x", JsonReader::fieldNameAsUInt64, "invalid integer map key at byte ");
        assertMapKeyExactError(
            "18446744073709551616", JsonReader::fieldNameAsUInt64, "integer map key out of range at byte ");
        assertMapKeyExactError(
            "999999999999999999999", JsonReader::fieldNameAsUInt64, "integer map key out of range at byte ");
        assertMapKeyExactError(
            "12345678901", JsonReader::fieldNameAsInt32, "integer map key out of range at byte ");

        // Escaped key path in String reader (uses byte[] + non-null errSrc).
        String escapedOver = "{\"\\u00318446744073709551616\":1}";
        int escapedExpectedByte = escapedOver.indexOf(':') + 1;
        ProtoException ex = assertThrows(ProtoException.class, () -> {
            JsonReader r = JsonReader.of(escapedOver);
            r.beginObject();
            assertTrue(r.nextField());
            r.fieldNameAsUInt64();
        });
        assertEquals(ProtoException.Kind.DECODE_ERROR, ex.kind());
        assertEquals("integer map key out of range at byte " + escapedExpectedByte, ex.getMessage());
    }

    private static void assertMapKeyExactError(String key, KeyParser parser, String expectedPrefix) {
        String json = "{\"" + key + "\":1}";
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        String expectedMessage = expectedPrefix + (json.indexOf(':') + 1);
        ProtoException strEx = assertThrows(ProtoException.class, () -> {
            JsonReader r = JsonReader.of(json);
            r.beginObject();
            assertTrue(r.nextField());
            parser.parse(r);
        }, "str key=" + key);
        assertEquals(ProtoException.Kind.DECODE_ERROR, strEx.kind());
        assertEquals(expectedMessage, strEx.getMessage(), "str key=" + key);

        ProtoException utf8Ex = assertThrows(ProtoException.class, () -> {
            JsonReader r = JsonReader.of(bytes);
            r.beginObject();
            assertTrue(r.nextField());
            parser.parse(r);
        }, "utf8 key=" + key);
        assertEquals(ProtoException.Kind.DECODE_ERROR, utf8Ex.kind());
        assertEquals(expectedMessage, utf8Ex.getMessage(), "utf8 key=" + key);
    }

    // ---- Helpers ----

    private static void assertInt32LengthAndWrite(int v, byte[] buf) {
        String expected = Integer.toString(v);
        int len = JsonNumbers.int32Length(v);
        assertEquals(expected.length(), len, "int32Length(" + v + ")");
        assertEquals(len, JsonNumbers.writeInt32(v, buf, 0));
        assertEquals(expected, new String(buf, 0, len, StandardCharsets.US_ASCII));
        assertEquals(len, JsonNumbers.writeInt32WithLength(v, len, buf, 0));
        assertEquals(expected, new String(buf, 0, len, StandardCharsets.US_ASCII));
        char[] cbuf = new char[buf.length];
        assertEquals(len, JsonNumbers.writeInt32(v, cbuf, 0));
        assertEquals(expected, new String(cbuf, 0, len));
        assertEquals(len, JsonNumbers.writeInt32WithLength(v, len, cbuf, 0));
        assertEquals(expected, new String(cbuf, 0, len));
    }

    private static void assertUInt32LengthAndWrite(int v, byte[] buf) {
        String expected = Integer.toUnsignedString(v);
        int len = JsonNumbers.uint32Length(v);
        assertEquals(expected.length(), len, "uint32Length(" + Integer.toUnsignedString(v) + ")");
        assertEquals(len, JsonNumbers.writeUInt32(v, buf, 0));
        assertEquals(expected, new String(buf, 0, len, StandardCharsets.US_ASCII));
        assertEquals(len, JsonNumbers.writeUInt32WithLength(v, len, buf, 0));
        assertEquals(expected, new String(buf, 0, len, StandardCharsets.US_ASCII));
        char[] cbuf = new char[buf.length];
        assertEquals(len, JsonNumbers.writeUInt32(v, cbuf, 0));
        assertEquals(expected, new String(cbuf, 0, len));
        assertEquals(len, JsonNumbers.writeUInt32WithLength(v, len, cbuf, 0));
        assertEquals(expected, new String(cbuf, 0, len));
    }

    private static void assertInt64LengthAndWrite(long v, byte[] buf) {
        String expected = Long.toString(v);
        int len = JsonNumbers.int64Length(v);
        assertEquals(expected.length(), len, "int64Length(" + v + ")");
        assertEquals(len, JsonNumbers.writeInt64(v, buf, 0));
        assertEquals(expected, new String(buf, 0, len, StandardCharsets.US_ASCII));
        assertEquals(len, JsonNumbers.writeInt64WithLength(v, len, buf, 0));
        assertEquals(expected, new String(buf, 0, len, StandardCharsets.US_ASCII));
        char[] cbuf = new char[buf.length];
        assertEquals(len, JsonNumbers.writeInt64(v, cbuf, 0));
        assertEquals(expected, new String(cbuf, 0, len));
        assertEquals(len, JsonNumbers.writeInt64WithLength(v, len, cbuf, 0));
        assertEquals(expected, new String(cbuf, 0, len));
    }

    private static void assertUInt64LengthAndWrite(long v, byte[] buf) {
        String expected = Long.toUnsignedString(v);
        int len = JsonNumbers.uint64Length(v);
        assertEquals(expected.length(), len, "uint64Length(" + expected + ")");
        assertEquals(len, JsonNumbers.writeUInt64(v, buf, 0));
        assertEquals(expected, new String(buf, 0, len, StandardCharsets.US_ASCII));
        assertEquals(len, JsonNumbers.writeUInt64WithLength(v, len, buf, 0));
        assertEquals(expected, new String(buf, 0, len, StandardCharsets.US_ASCII));
        char[] cbuf = new char[buf.length];
        assertEquals(len, JsonNumbers.writeUInt64(v, cbuf, 0));
        assertEquals(expected, new String(cbuf, 0, len));
        assertEquals(len, JsonNumbers.writeUInt64WithLength(v, len, cbuf, 0));
        assertEquals(expected, new String(cbuf, 0, len));
    }

    private static void assertInt32Both(String literal, int expected) {
        assertEquals(expected, JsonReader.of(literal).readInt32(), literal);
        assertEquals(expected, JsonReader.of(literal.getBytes(StandardCharsets.UTF_8)).readInt32(), "utf8 " + literal);
        for (JsonReader r : new JsonReader[]{
            JsonReader.of("[" + literal + ",0]"),
            JsonReader.of(("[" + literal + ",0]").getBytes(StandardCharsets.UTF_8))
        }) {
            r.beginArray();
            assertTrue(r.nextElement());
            assertEquals(expected, r.readInt32(), "arr " + literal);
            assertTrue(r.nextElement());
            assertEquals(0, r.readInt32());
            assertFalse(r.nextElement());
            r.endArray();
            r.ensureEnd();
        }
    }

    private static void assertUInt32Both(String literal, int expected) {
        assertEquals(expected, JsonReader.of(literal).readUInt32(), literal);
        assertEquals(expected, JsonReader.of(literal.getBytes(StandardCharsets.UTF_8)).readUInt32(), "utf8 " + literal);
        for (JsonReader r : new JsonReader[]{
            JsonReader.of("[" + literal + ",0]"),
            JsonReader.of(("[" + literal + ",0]").getBytes(StandardCharsets.UTF_8))
        }) {
            r.beginArray();
            assertTrue(r.nextElement());
            assertEquals(expected, r.readUInt32(), "arr " + literal);
            assertTrue(r.nextElement());
            assertEquals(0, r.readUInt32());
            assertFalse(r.nextElement());
            r.endArray();
            r.ensureEnd();
        }
    }

    private static void assertInt64QuotedAndUnquoted(String literal, long expected) {
        String quoted = "\"" + literal + "\"";
        assertEquals(expected, JsonReader.of(literal).readInt64(), literal);
        assertEquals(expected, JsonReader.of(quoted).readInt64(), "q " + literal);
        assertEquals(expected, JsonReader.of(literal.getBytes(StandardCharsets.UTF_8)).readInt64(), "utf8 " + literal);
        assertEquals(expected, JsonReader.of(quoted.getBytes(StandardCharsets.UTF_8)).readInt64(), "utf8 q " + literal);
        String arr = "[" + literal + "," + quoted + "]";
        for (JsonReader r : new JsonReader[]{JsonReader.of(arr), JsonReader.of(arr.getBytes(StandardCharsets.UTF_8))}) {
            r.beginArray();
            assertTrue(r.nextElement());
            assertEquals(expected, r.readInt64(), "arr " + literal);
            assertTrue(r.nextElement());
            assertEquals(expected, r.readInt64(), "arr q " + literal);
            assertFalse(r.nextElement());
            r.endArray();
            r.ensureEnd();
        }
    }

    private static void assertUInt64QuotedAndUnquoted(String literal, long expected) {
        String quoted = "\"" + literal + "\"";
        assertEquals(expected, JsonReader.of(literal).readUInt64(), literal);
        assertEquals(expected, JsonReader.of(quoted).readUInt64(), "q " + literal);
        assertEquals(expected, JsonReader.of(literal.getBytes(StandardCharsets.UTF_8)).readUInt64(), "utf8 " + literal);
        assertEquals(expected, JsonReader.of(quoted.getBytes(StandardCharsets.UTF_8)).readUInt64(), "utf8 q " + literal);
        String arr = "[" + literal + "," + quoted + "]";
        for (JsonReader r : new JsonReader[]{JsonReader.of(arr), JsonReader.of(arr.getBytes(StandardCharsets.UTF_8))}) {
            r.beginArray();
            assertTrue(r.nextElement());
            assertEquals(expected, r.readUInt64(), "arr " + literal);
            assertTrue(r.nextElement());
            assertEquals(expected, r.readUInt64(), "arr q " + literal);
            assertFalse(r.nextElement());
            r.endArray();
            r.ensureEnd();
        }
    }

    @FunctionalInterface
    private interface KeyParser {
        Object parse(JsonReader reader);
    }

    private static void assertKeyError(String key, KeyParser parser) {
        String json = "{\"" + key + "\":1}";
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of(json);
            r.beginObject();
            assertTrue(r.nextField());
            parser.parse(r);
        }, "str key: " + key);
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of(json.getBytes(StandardCharsets.UTF_8));
            r.beginObject();
            assertTrue(r.nextField());
            parser.parse(r);
        }, "utf8 key: " + key);
    }

    private static void assertWireFormat(Executable action) {
        ProtoException ex = assertThrows(ProtoException.class, action);
        assertEquals(ProtoException.Kind.DECODE_ERROR, ex.kind(), ex.getMessage());
    }

    private static void assertWireFormat(Executable action, String label) {
        ProtoException ex = assertThrows(ProtoException.class, action, label);
        assertEquals(ProtoException.Kind.DECODE_ERROR, ex.kind(), label + ": " + ex.getMessage());
    }
}

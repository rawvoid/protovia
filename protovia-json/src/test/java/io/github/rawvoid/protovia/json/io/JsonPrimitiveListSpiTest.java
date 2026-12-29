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
import io.github.rawvoid.protovia.ProtoLimits;
import io.github.rawvoid.protovia.collect.BooleanArrayList;
import io.github.rawvoid.protovia.collect.DoubleArrayList;
import io.github.rawvoid.protovia.collect.FloatArrayList;
import io.github.rawvoid.protovia.collect.IntArrayList;
import io.github.rawvoid.protovia.collect.LongArrayList;
import io.github.rawvoid.protovia.json.JsonOptions;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for batch primitive list JSON read/write SPI operations on {@link JsonSpi}.
 *
 * @author Rawvoid
 */
class JsonPrimitiveListSpiTest {

    @Test
    void roundTripsAllSevenScalarListTypesInBytesAndStringModes() {
        int[] int32Vals = {0, 1, -1, 42, -999_999_999, 999_999_999, Integer.MAX_VALUE, Integer.MIN_VALUE};
        int[] uint32Vals = {0, 1, 42, 999_999_999, Integer.MAX_VALUE, Integer.MIN_VALUE, -1};
        long[] int64Vals = {0L, 1L, -1L, 123_456_789_012_345_678L, -123_456_789_012_345_678L,
            Long.MAX_VALUE, Long.MIN_VALUE};
        long[] uint64Vals = {0L, 1L, 999_999_999_999_999_999L, Long.MAX_VALUE, Long.MIN_VALUE, -1L};
        float[] floatVals = {0.0f, -0.0f, 1.5f, -3.25e-4f, 1.0e20f, Float.MAX_VALUE, Float.MIN_VALUE,
            Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY};
        double[] doubleVals = {0.0d, -0.0d, 1.5d, -2.25e-100d, 1.0e120d, Double.MAX_VALUE, Double.MIN_VALUE,
            Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};
        boolean[] boolVals = {true, false, false, true, true};

        IntArrayList int32List = toIntList(int32Vals);
        IntArrayList uint32List = toIntList(uint32Vals);
        LongArrayList int64List = toLongList(int64Vals);
        LongArrayList uint64List = toLongList(uint64Vals);
        FloatArrayList floatList = toFloatList(floatVals);
        DoubleArrayList doubleList = toDoubleList(doubleVals);
        BooleanArrayList boolList = toBoolList(boolVals);

        // Verify both *ArrayList and raw primitive array write overloads match byte-for-byte.
        for (boolean useStringWriter : new boolean[]{false, true}) {
            JsonWriter listWriter = useStringWriter
                ? JsonSpi.newStringWriter(JsonOptions.DEFAULT, 64)
                : JsonWriter.of(JsonOptions.DEFAULT, 64);
            listWriter.beginObject();
            listWriter.writeFieldName("i32");
            JsonSpi.writeInt32Array(listWriter, int32List);
            listWriter.writeFieldName("u32");
            JsonSpi.writeUInt32Array(listWriter, uint32List);
            listWriter.writeFieldName("i64");
            JsonSpi.writeInt64Array(listWriter, int64List);
            listWriter.writeFieldName("u64");
            JsonSpi.writeUInt64Array(listWriter, uint64List);
            listWriter.writeFieldName("f");
            JsonSpi.writeFloatArray(listWriter, floatList);
            listWriter.writeFieldName("d");
            JsonSpi.writeDoubleArray(listWriter, doubleList);
            listWriter.writeFieldName("b");
            JsonSpi.writeBoolArray(listWriter, boolList);
            listWriter.endObject();

            JsonWriter arrWriter = useStringWriter
                ? JsonSpi.newStringWriter(JsonOptions.DEFAULT, 64)
                : JsonWriter.of(JsonOptions.DEFAULT, 64);
            arrWriter.beginObject();
            arrWriter.writeFieldName("i32");
            JsonSpi.writeInt32Array(arrWriter, int32Vals);
            arrWriter.writeFieldName("u32");
            JsonSpi.writeUInt32Array(arrWriter, uint32Vals);
            arrWriter.writeFieldName("i64");
            JsonSpi.writeInt64Array(arrWriter, int64Vals);
            arrWriter.writeFieldName("u64");
            JsonSpi.writeUInt64Array(arrWriter, uint64Vals);
            arrWriter.writeFieldName("f");
            JsonSpi.writeFloatArray(arrWriter, floatVals);
            arrWriter.writeFieldName("d");
            JsonSpi.writeDoubleArray(arrWriter, doubleVals);
            arrWriter.writeFieldName("b");
            JsonSpi.writeBoolArray(arrWriter, boolVals);
            arrWriter.endObject();

            String json = listWriter.toJsonString();
            assertEquals(json, arrWriter.toJsonString());
            assertTrue(json.contains("\"u32\":[0,1,42,999999999,2147483647,2147483648,4294967295]"));
            assertTrue(json.contains("\"i64\":[\"0\",\"1\",\"-1\",\"123456789012345678\","
                + "\"-123456789012345678\",\"9223372036854775807\",\"-9223372036854775808\"]"));
            assertTrue(json.contains("\"u64\":[\"0\",\"1\",\"999999999999999999\","
                + "\"9223372036854775807\",\"9223372036854775808\",\"18446744073709551615\"]"));
            assertTrue(json.contains("\"NaN\",\"Infinity\",\"-Infinity\""));

            // Round-trip read in both UTF-8 byte[] and String reader modes.
            for (JsonReader reader : bothReaders(json)) {
                reader.beginObject();
                assertTrue(reader.nextField());
                assertArrayEquals(int32Vals, JsonSpi.readInt32List(reader).toIntArray());
                assertTrue(reader.nextField());
                assertArrayEquals(uint32Vals, JsonSpi.readUInt32List(reader).toIntArray());
                assertTrue(reader.nextField());
                assertArrayEquals(int64Vals, JsonSpi.readInt64List(reader).toLongArray());
                assertTrue(reader.nextField());
                assertArrayEquals(uint64Vals, JsonSpi.readUInt64List(reader).toLongArray());
                assertTrue(reader.nextField());
                assertFloatArraysBitEqual(floatVals, JsonSpi.readFloatList(reader).toFloatArray());
                assertTrue(reader.nextField());
                assertDoubleArraysBitEqual(doubleVals, JsonSpi.readDoubleList(reader).toDoubleArray());
                assertTrue(reader.nextField());
                assertArrayEquals(boolVals, JsonSpi.readBoolList(reader).toBooleanArray());
                assertFalse(reader.nextField());
                reader.endObject();
                reader.ensureEnd();
            }
        }
    }

    @Test
    void handlesLargeArraysForcingMultipleBufferAndListGrowths() {
        int count = 600;
        IntArrayList ints = new IntArrayList();
        LongArrayList longs = new LongArrayList();
        DoubleArrayList doubles = new DoubleArrayList();
        BooleanArrayList bools = new BooleanArrayList();
        for (int i = 0; i < count; i++) {
            ints.addInt((i % 2 == 0 ? 1 : -1) * (i * 100_003));
            longs.addLong((i % 2 == 0 ? 1L : -1L) * (i * 1_000_000_007L));
            doubles.addDouble((i - 300) * 0.125d);
            bools.addBoolean((i % 3) == 0);
        }

        // Start with tiny initial buffer (16B) to exercise tryGrowBatch repeatedly.
        JsonWriter w = JsonWriter.of(JsonOptions.DEFAULT, 16);
        w.beginObject();
        w.writeFieldName("i");
        JsonSpi.writeInt32Array(w, ints);
        w.writeFieldName("l");
        JsonSpi.writeInt64Array(w, longs);
        w.writeFieldName("d");
        JsonSpi.writeDoubleArray(w, doubles);
        w.writeFieldName("b");
        JsonSpi.writeBoolArray(w, bools);
        w.endObject();
        String json = w.toJsonString();

        for (JsonReader r : bothReaders(json)) {
            r.beginObject();
            assertTrue(r.nextField());
            assertEquals(ints, JsonSpi.readInt32List(r));
            assertTrue(r.nextField());
            assertEquals(longs, JsonSpi.readInt64List(r));
            assertTrue(r.nextField());
            assertEquals(doubles, JsonSpi.readDoubleList(r));
            assertTrue(r.nextField());
            assertEquals(bools, JsonSpi.readBoolList(r));
            assertFalse(r.nextField());
            r.endObject();
            r.ensureEnd();
        }
    }

    @Test
    void supportsTargetReuseAppendAndEmptyArrays() {
        String json = "{\"empty\":[],\"ws\":[  \n\t ],\"vals\":[10,20,30]}";
        for (JsonReader r : bothReaders(json)) {
            r.beginObject();

            assertTrue(r.nextField());
            IntArrayList emptyTarget = new IntArrayList();
            IntArrayList resEmpty = JsonSpi.readInt32List(r, emptyTarget);
            assertSame(emptyTarget, resEmpty);
            assertTrue(resEmpty.isEmpty());

            assertTrue(r.nextField());
            IntArrayList wsRes = JsonSpi.readInt32List(r, null);
            assertTrue(wsRes.isEmpty());

            assertTrue(r.nextField());
            IntArrayList preFilled = new IntArrayList();
            preFilled.addInt(5);
            IntArrayList appended = JsonSpi.readInt32List(r, preFilled);
            assertSame(preFilled, appended);
            assertArrayEquals(new int[]{5, 10, 20, 30}, appended.toIntArray());

            assertFalse(r.nextField());
            r.endObject();
            r.ensureEnd();
        }

        // Fallback on very first element with non-empty target preserves existing items.
        for (JsonReader r : bothReaders("[\"42\", 99]")) {
            IntArrayList preFilled = new IntArrayList();
            preFilled.addInt(7);
            IntArrayList result = JsonSpi.readInt32List(r, preFilled);
            assertSame(preFilled, result);
            assertArrayEquals(new int[]{7, 42, 99}, result.toIntArray());
            r.ensureEnd();
        }

        // Fresh allocation when target is null.
        IntArrayList a = JsonSpi.readInt32List(JsonReader.of("[1,2]"), null);
        IntArrayList b = JsonSpi.readInt32List(JsonReader.of("[1,2]"), null);
        assertNotSame(a, b);
        assertEquals(a, b);
    }

    @Test
    void supportsQuotedScientificPrettyPrintCharPromotedAndNestedArrays() {
        // Promoted char[] mode: non-Latin-1 prefix forces cbuf != null on String writer.
        JsonWriter charWriter = JsonSpi.newStringWriter(JsonOptions.DEFAULT, 64);
        charWriter.beginObject();
        charWriter.writeFieldName("prefix");
        charWriter.writeString("中文🚀");
        charWriter.writeFieldName("i");
        JsonSpi.writeInt32Array(charWriter, new int[]{1, -2, 3});
        charWriter.writeFieldName("u");
        JsonSpi.writeUInt32Array(charWriter, new int[]{-1});
        charWriter.writeFieldName("l");
        JsonSpi.writeInt64Array(charWriter, new long[]{-5L});
        charWriter.writeFieldName("ul");
        JsonSpi.writeUInt64Array(charWriter, new long[]{-1L});
        charWriter.writeFieldName("f");
        JsonSpi.writeFloatArray(charWriter, new float[]{Float.NaN, 2.5f});
        charWriter.writeFieldName("d");
        JsonSpi.writeDoubleArray(charWriter, new double[]{Double.NEGATIVE_INFINITY, -0.0d});
        charWriter.writeFieldName("b");
        JsonSpi.writeBoolArray(charWriter, new boolean[]{true, false});
        charWriter.writeFieldName("e");
        JsonSpi.writeInt32Array(charWriter, new IntArrayList());
        charWriter.endObject();
        String promotedJson = charWriter.toJsonString();
        assertEquals(
            "{\"prefix\":\"中文🚀\",\"i\":[1,-2,3],\"u\":[4294967295],\"l\":[\"-5\"],"
                + "\"ul\":[\"18446744073709551615\"],\"f\":[\"NaN\",2.5],"
                + "\"d\":[\"-Infinity\",-0.0],\"b\":[true,false],\"e\":[]}",
            promotedJson);

        // Pretty-print matches manual beginArray/write/endArray output byte-for-byte.
        JsonOptions pretty = JsonOptions.builder().prettyPrint(true).build();
        JsonWriter batchPretty = JsonWriter.of(pretty);
        batchPretty.beginObject();
        batchPretty.writeFieldName("nums");
        JsonSpi.writeInt32Array(batchPretty, new int[]{1, 2, 3});
        batchPretty.writeFieldName("empty");
        JsonSpi.writeInt32Array(batchPretty, new int[0]);
        batchPretty.endObject();

        JsonWriter manualPretty = JsonWriter.of(pretty);
        manualPretty.beginObject();
        manualPretty.writeFieldName("nums");
        manualPretty.beginArray();
        manualPretty.writeInt32(1);
        manualPretty.writeInt32(2);
        manualPretty.writeInt32(3);
        manualPretty.endArray();
        manualPretty.writeFieldName("empty");
        manualPretty.beginArray();
        manualPretty.endArray();
        manualPretty.endObject();
        assertEquals(manualPretty.toJsonString(), batchPretty.toJsonString());

        // Read pretty-printed JSON with mixed quoted, unquoted, scientific, and non-finite elements.
        String mixed = """
            {
              "i32": [ 1 , "2" , 3e2 , 4.0 , -0 ],
              "u32": [ 0 , "4294967295" , 1e2 ],
              "i64": [ 1 , "-9223372036854775808" , "42" , 9223372036854775807 ],
              "u64": [ "0" , 123 , "18446744073709551615" ],
              "f": [ 1.25 , "NaN" , "-Infinity" , "Infinity" , "3.5" , 2e-2 ],
              "d": [ -0.0 , "NaN" , 1.5e+3 , "-2.5" , "Infinity" ],
              "b": [ true , false , true ],
              "nullArr": null
            }
            """;
        for (JsonReader r : bothReaders(mixed)) {
            r.beginObject();
            assertTrue(r.nextField());
            assertArrayEquals(new int[]{1, 2, 300, 4, 0}, JsonSpi.readInt32List(r).toIntArray());
            assertTrue(r.nextField());
            assertArrayEquals(new int[]{0, -1, 100}, JsonSpi.readUInt32List(r).toIntArray());
            assertTrue(r.nextField());
            assertArrayEquals(new long[]{1L, Long.MIN_VALUE, 42L, Long.MAX_VALUE},
                JsonSpi.readInt64List(r).toLongArray());
            assertTrue(r.nextField());
            assertArrayEquals(new long[]{0L, 123L, -1L}, JsonSpi.readUInt64List(r).toLongArray());
            assertTrue(r.nextField());
            assertFloatArraysBitEqual(
                new float[]{1.25f, Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY, 3.5f, 0.02f},
                JsonSpi.readFloatList(r).toFloatArray());
            assertTrue(r.nextField());
            assertDoubleArraysBitEqual(
                new double[]{-0.0d, Double.NaN, 1500.0d, -2.5d, Double.POSITIVE_INFINITY},
                JsonSpi.readDoubleList(r).toDoubleArray());
            assertTrue(r.nextField());
            assertArrayEquals(new boolean[]{true, false, true}, JsonSpi.readBoolList(r).toBooleanArray());
            assertTrue(r.nextField());
            assertTrue(r.tryConsumeNull());
            assertFalse(r.nextField());
            r.endObject();
            r.ensureEnd();
        }

        // Root & nested arrays (exercises STATE_ARRAY_EMPTY and STATE_ARRAY_NONEMPTY).
        JsonWriter nestedWriter = JsonWriter.of();
        nestedWriter.beginArray();
        JsonSpi.writeInt32Array(nestedWriter, new int[]{1, 2});
        JsonSpi.writeInt32Array(nestedWriter, new int[0]);
        JsonSpi.writeInt32Array(nestedWriter, new int[]{3});
        nestedWriter.endArray();
        assertEquals("[[1,2],[],[3]]", nestedWriter.toJsonString());

        JsonWriter rootWriter = JsonWriter.of();
        JsonSpi.writeInt32Array(rootWriter, new int[]{7, 8});
        assertEquals("[7,8]", rootWriter.toJsonString());
    }

    @Test
    void enforcesMaxMessageSizeMaxDepthPendingAnyAndWriterState() {
        // Exact maxMessageSize boundary: {"a":[1,2]} is 11 bytes.
        JsonOptions exact11 = JsonOptions.builder().limits(ProtoLimits.of(11, 16)).build();
        JsonWriter ok = JsonWriter.of(exact11);
        ok.beginObject();
        ok.writeFieldName("a");
        JsonSpi.writeInt32Array(ok, new int[]{1, 2});
        ok.endObject();
        assertEquals("{\"a\":[1,2]}", ok.toJsonString());

        JsonOptions tight10 = JsonOptions.builder().limits(ProtoLimits.of(10, 16)).build();
        JsonWriter fail = JsonWriter.of(tight10);
        fail.beginObject();
        fail.writeFieldName("a");
        JsonSpi.writeInt32Array(fail, new int[]{1, 2});
        ProtoException ex = assertThrows(ProtoException.class, fail::endObject);
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED, ex.kind());

        JsonOptions tight9 = JsonOptions.builder().limits(ProtoLimits.of(9, 16)).build();
        JsonWriter failInside = JsonWriter.of(tight9);
        failInside.beginObject();
        failInside.writeFieldName("a");
        ProtoException exInside = assertThrows(ProtoException.class,
            () -> JsonSpi.writeInt32Array(failInside, new int[]{1, 2}));
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED, exInside.kind());

        // maxDepth = 1 allows {"a":1} (depth 1) but rejects {"a":[1]} (depth 2) on both write & read.
        JsonOptions depth1 = JsonOptions.builder().limits(ProtoLimits.of(1024, 1)).build();
        JsonWriter depthWriter = JsonWriter.of(depth1);
        depthWriter.beginObject();
        depthWriter.writeFieldName("a");
        ProtoException depthWriteEx = assertThrows(ProtoException.class,
            () -> JsonSpi.writeInt32Array(depthWriter, new int[]{1}));
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED, depthWriteEx.kind());

        for (JsonReader depthReader : bothReaders("{\"a\":[1]}", depth1)) {
            depthReader.beginObject();
            assertTrue(depthReader.nextField());
            ProtoException depthReadEx = assertThrows(ProtoException.class,
                () -> JsonSpi.readInt32List(depthReader));
            assertEquals(ProtoException.Kind.LIMIT_EXCEEDED, depthReadEx.kind());
        }

        // pendingAnyTypeUrl rejects non-object primitive array write.
        JsonWriter anyWriter = JsonWriter.of();
        JsonSpi.beginAnyObject(anyWriter, "type.googleapis.com/demo.Msg");
        ProtoException anyEx = assertThrows(ProtoException.class,
            () -> JsonSpi.writeInt32Array(anyWriter, new int[]{1}));
        assertEquals(ProtoException.Kind.ENCODE_ERROR, anyEx.kind());

        // Invalid writer state (expecting field name inside object).
        JsonWriter badState = JsonWriter.of();
        badState.beginObject();
        assertThrows(IllegalStateException.class, () -> JsonSpi.writeInt32Array(badState, new int[]{1}));
    }

    @Test
    void stringWriterBatchGrowthRespectsSizeHintWithoutWorstCaseOvershoot() {
        int sizeHint = 1647;
        IntArrayList ranks = new IntArrayList(256);
        for (int i = 0; i < 256; i++) {
            ranks.addInt(i);
        }

        JsonWriter w = JsonSpi.newStringWriter(JsonOptions.DEFAULT, sizeHint);
        w.beginObject();
        w.writeFieldName("prefix");
        w.writeString("x".repeat(120));
        w.writeFieldName("ranks");
        JsonSpi.writeInt32Array(w, ranks);
        w.endObject();

        assertEquals(sizeHint, w.buf.length);
        assertEquals(ranks, JsonSpi.readInt32List(
            JsonReader.of(w.toJsonString().substring(w.toJsonString().indexOf('['),
                w.toJsonString().indexOf(']') + 1))));
    }

    @Test
    void rejectsMalformedArraysAndValuesInBothUtf8AndStringModes() {
        List<String> badInt32 = List.of(
            "null", "123", "[", "[1,", "[1,2", "[1,2,]", "[1 2]", "[01]",
            "[2147483648]", "[-2147483649]", "[1.5]", "[\"abc\"]", "[true]");
        for (String bad : badInt32) {
            assertDecodeErrorBoth(bad, JsonSpi::readInt32List);
        }

        List<String> badUInt32 = List.of(
            "null", "[-1]", "[4294967296]", "[01]", "[1,]", "[1 2]");
        for (String bad : badUInt32) {
            assertDecodeErrorBoth(bad, JsonSpi::readUInt32List);
        }

        List<String> badInt64 = List.of(
            "null", "[\"9223372036854775808\"]", "[\"-9223372036854775809\"]",
            "[\"\"]", "[\"01\"]", "[\"1\"2]", "[1,]");
        for (String bad : badInt64) {
            assertDecodeErrorBoth(bad, JsonSpi::readInt64List);
        }

        List<String> badUInt64 = List.of(
            "null", "[\"-1\"]", "[-1]", "[\"18446744073709551616\"]", "[1,]");
        for (String bad : badUInt64) {
            assertDecodeErrorBoth(bad, JsonSpi::readUInt64List);
        }

        List<String> badFloat = List.of(
            "null", "[1.]", "[01.5]", "[1e]", "[1e+]", "[3.5e38]", "[\"bad\"]", "[1,]");
        for (String bad : badFloat) {
            assertDecodeErrorBoth(bad, JsonSpi::readFloatList);
        }

        List<String> badDouble = List.of(
            "null", "[1.]", "[01.5]", "[1e]", "[1e999]", "[\"bad\"]", "[1,]");
        for (String bad : badDouble) {
            assertDecodeErrorBoth(bad, JsonSpi::readDoubleList);
        }

        List<String> badBool = List.of(
            "null", "[1]", "[\"true\"]", "[tru]", "[truefalse]", "[true,]");
        for (String bad : badBool) {
            assertDecodeErrorBoth(bad, JsonSpi::readBoolList);
        }
    }

    private static void assertDecodeErrorBoth(String json, Function<JsonReader, ?> op) {
        for (JsonReader r : bothReaders(json)) {
            ProtoException ex = assertThrows(ProtoException.class, () -> op.apply(r),
                () -> "expected DECODE_ERROR for: " + json);
            assertEquals(ProtoException.Kind.DECODE_ERROR, ex.kind(), () -> "input: " + json);
        }
    }

    private static List<JsonReader> bothReaders(String json) {
        return bothReaders(json, JsonOptions.DEFAULT);
    }

    private static List<JsonReader> bothReaders(String json, JsonOptions opts) {
        return List.of(
            JsonReader.of(json.getBytes(StandardCharsets.UTF_8), opts),
            JsonReader.of(json, opts));
    }

    private static void assertFloatArraysBitEqual(float[] expected, float[] actual) {
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            if (Float.isNaN(expected[i])) {
                assertTrue(Float.isNaN(actual[i]), "index " + i);
            } else {
                assertEquals(Float.floatToRawIntBits(expected[i]), Float.floatToRawIntBits(actual[i]),
                    "index " + i);
            }
        }
    }

    private static void assertDoubleArraysBitEqual(double[] expected, double[] actual) {
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            if (Double.isNaN(expected[i])) {
                assertTrue(Double.isNaN(actual[i]), "index " + i);
            } else {
                assertEquals(Double.doubleToRawLongBits(expected[i]), Double.doubleToRawLongBits(actual[i]),
                    "index " + i);
            }
        }
    }

    private static IntArrayList toIntList(int[] vals) {
        IntArrayList list = new IntArrayList(vals.length);
        for (int v : vals) {
            list.addInt(v);
        }
        return list;
    }

    private static LongArrayList toLongList(long[] vals) {
        LongArrayList list = new LongArrayList(vals.length);
        for (long v : vals) {
            list.addLong(v);
        }
        return list;
    }

    private static FloatArrayList toFloatList(float[] vals) {
        FloatArrayList list = new FloatArrayList(vals.length);
        for (float v : vals) {
            list.addFloat(v);
        }
        return list;
    }

    private static DoubleArrayList toDoubleList(double[] vals) {
        DoubleArrayList list = new DoubleArrayList(vals.length);
        for (double v : vals) {
            list.addDouble(v);
        }
        return list;
    }

    private static BooleanArrayList toBoolList(boolean[] vals) {
        BooleanArrayList list = new BooleanArrayList(vals.length);
        for (boolean v : vals) {
            list.addBoolean(v);
        }
        return list;
    }
}

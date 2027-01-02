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
    void fusedStringLoopsCoverEmptySingleMultiAndTargetReuseGrowthAcrossAllSevenFamilies() {
        // Empty and whitespace-only arrays across all 7 families.
        for (String emptyJson : List.of("[]", "[ \t\r\n ]")) {
            for (JsonReader r : bothReaders(emptyJson)) {
                assertArrayEquals(new int[0], JsonSpi.readInt32List(r).toIntArray());
                r.ensureEnd();
            }
            for (JsonReader r : bothReaders(emptyJson)) {
                assertArrayEquals(new int[0], JsonSpi.readUInt32List(r).toIntArray());
                r.ensureEnd();
            }
            for (JsonReader r : bothReaders(emptyJson)) {
                assertArrayEquals(new long[0], JsonSpi.readInt64List(r).toLongArray());
                r.ensureEnd();
            }
            for (JsonReader r : bothReaders(emptyJson)) {
                assertArrayEquals(new long[0], JsonSpi.readUInt64List(r).toLongArray());
                r.ensureEnd();
            }
            for (JsonReader r : bothReaders(emptyJson)) {
                assertFloatArraysBitEqual(new float[0], JsonSpi.readFloatList(r).toFloatArray());
                r.ensureEnd();
            }
            for (JsonReader r : bothReaders(emptyJson)) {
                assertDoubleArraysBitEqual(new double[0], JsonSpi.readDoubleList(r).toDoubleArray());
                r.ensureEnd();
            }
            for (JsonReader r : bothReaders(emptyJson)) {
                assertArrayEquals(new boolean[0], JsonSpi.readBoolList(r).toBooleanArray());
                r.ensureEnd();
            }
        }

        // Single-element arrays and whitespace variations across all 7 families.
        for (JsonReader r : bothReaders("[42]")) {
            assertArrayEquals(new int[]{42}, JsonSpi.readInt32List(r).toIntArray());
            r.ensureEnd();
        }
        for (JsonReader r : bothReaders("[\t\r\n 1 \n,\t 2 , 3 ]")) {
            assertArrayEquals(new int[]{1, 2, 3}, JsonSpi.readInt32List(r).toIntArray());
            r.ensureEnd();
        }
        for (JsonReader r : bothReaders("[ 4294967295 ]")) {
            assertArrayEquals(new int[]{-1}, JsonSpi.readUInt32List(r).toIntArray());
            r.ensureEnd();
        }
        for (JsonReader r : bothReaders("[\t\r\n 0 \n,\t 7 , 4294967295 ]")) {
            assertArrayEquals(new int[]{0, 7, -1}, JsonSpi.readUInt32List(r).toIntArray());
            r.ensureEnd();
        }
        for (JsonReader r : bothReaders("[\"-42\"]")) {
            assertArrayEquals(new long[]{-42L}, JsonSpi.readInt64List(r).toLongArray());
            r.ensureEnd();
        }
        for (JsonReader r : bothReaders("[\t\r\n \"1\" \n,\t -2 , \"0\" ]")) {
            assertArrayEquals(new long[]{1L, -2L, 0L}, JsonSpi.readInt64List(r).toLongArray());
            r.ensureEnd();
        }
        for (JsonReader r : bothReaders("[\"12345\"]")) {
            assertArrayEquals(new long[]{12345L}, JsonSpi.readUInt64List(r).toLongArray());
            r.ensureEnd();
        }
        for (JsonReader r : bothReaders("[\t\r\n \"0\" \n,\t 99 , \"100\" ]")) {
            assertArrayEquals(new long[]{0L, 99L, 100L}, JsonSpi.readUInt64List(r).toLongArray());
            r.ensureEnd();
        }
        for (JsonReader r : bothReaders("[1.5]")) {
            assertFloatArraysBitEqual(new float[]{1.5f}, JsonSpi.readFloatList(r).toFloatArray());
            r.ensureEnd();
        }
        for (JsonReader r : bothReaders("[\t\r\n 1.25 \n,\t -2.5 ]")) {
            assertFloatArraysBitEqual(new float[]{1.25f, -2.5f}, JsonSpi.readFloatList(r).toFloatArray());
            r.ensureEnd();
        }
        for (JsonReader r : bothReaders("[-3.75]")) {
            assertDoubleArraysBitEqual(new double[]{-3.75d}, JsonSpi.readDoubleList(r).toDoubleArray());
            r.ensureEnd();
        }
        for (JsonReader r : bothReaders("[\t\r\n 0.5 \n,\t -1.25 ]")) {
            assertDoubleArraysBitEqual(new double[]{0.5d, -1.25d}, JsonSpi.readDoubleList(r).toDoubleArray());
            r.ensureEnd();
        }
        for (JsonReader r : bothReaders("[true]")) {
            assertArrayEquals(new boolean[]{true}, JsonSpi.readBoolList(r).toBooleanArray());
            r.ensureEnd();
        }
        for (JsonReader r : bothReaders("[false]")) {
            assertArrayEquals(new boolean[]{false}, JsonSpi.readBoolList(r).toBooleanArray());
            r.ensureEnd();
        }
        for (JsonReader r : bothReaders("[\t\r\n true \n,\t false , true \r\n]")) {
            assertArrayEquals(new boolean[]{true, false, true}, JsonSpi.readBoolList(r).toBooleanArray());
            r.ensureEnd();
        }

        // > 600 elements with pre-filled target reuse forcing multiple backing-array growths across all 7 families.
        int count = 650;
        StringBuilder i32Json = new StringBuilder("[");
        StringBuilder u32Json = new StringBuilder("[");
        StringBuilder i64Json = new StringBuilder("[");
        StringBuilder u64Json = new StringBuilder("[");
        StringBuilder fltJson = new StringBuilder("[");
        StringBuilder dblJson = new StringBuilder("[");
        StringBuilder blnJson = new StringBuilder("[");

        int[] expectedI32 = new int[count + 2];
        int[] expectedU32 = new int[count + 2];
        long[] expectedI64 = new long[count + 2];
        long[] expectedU64 = new long[count + 2];
        float[] expectedFlt = new float[count + 2];
        double[] expectedDbl = new double[count + 2];
        boolean[] expectedBln = new boolean[count + 2];

        expectedI32[0] = -77;
        expectedI32[1] = 88;
        expectedU32[0] = 11;
        expectedU32[1] = -1;
        expectedI64[0] = -999L;
        expectedI64[1] = 1001L;
        expectedU64[0] = 7L;
        expectedU64[1] = 42L;
        expectedFlt[0] = -0.5f;
        expectedFlt[1] = 2.25f;
        expectedDbl[0] = -1.5d;
        expectedDbl[1] = 3.125d;
        expectedBln[0] = true;
        expectedBln[1] = false;

        for (int i = 0; i < count; i++) {
            if (i > 0) {
                i32Json.append(',');
                u32Json.append(',');
                i64Json.append(',');
                u64Json.append(',');
                fltJson.append(',');
                dblJson.append(',');
                blnJson.append(',');
            }
            int i32 = (i % 2 == 0 ? 1 : -1) * (i * 12345);
            expectedI32[i + 2] = i32;
            i32Json.append(i32);

            long u32Unsigned = (i % 3 == 0) ? (3_000_000_000L + i) : (i * 97L);
            expectedU32[i + 2] = (int) u32Unsigned;
            u32Json.append(u32Unsigned);

            long i64 = (i % 2 == 0 ? 1L : -1L) * (i * 1_000_003L);
            expectedI64[i + 2] = i64;
            if (i % 2 == 0) {
                i64Json.append('"').append(i64).append('"');
            } else {
                i64Json.append(i64);
            }

            long u64 = i * 10_000_019L;
            expectedU64[i + 2] = u64;
            if (i % 2 == 0) {
                u64Json.append('"').append(u64).append('"');
            } else {
                u64Json.append(u64);
            }

            float f = (i - 325) * 0.25f;
            expectedFlt[i + 2] = f;
            fltJson.append(f);

            double d = (i - 325) * 0.125d;
            expectedDbl[i + 2] = d;
            dblJson.append(d);

            boolean b = (i % 3) != 0;
            expectedBln[i + 2] = b;
            blnJson.append(b);
        }
        i32Json.append(']');
        u32Json.append(']');
        i64Json.append(']');
        u64Json.append(']');
        fltJson.append(']');
        dblJson.append(']');
        blnJson.append(']');

        for (JsonReader r : bothReaders(i32Json.toString())) {
            IntArrayList target = toIntList(new int[]{-77, 88});
            IntArrayList out = JsonSpi.readInt32List(r, target);
            assertSame(target, out);
            assertArrayEquals(expectedI32, out.toIntArray());
            r.ensureEnd();
        }
        for (JsonReader r : bothReaders(u32Json.toString())) {
            IntArrayList target = toIntList(new int[]{11, -1});
            IntArrayList out = JsonSpi.readUInt32List(r, target);
            assertSame(target, out);
            assertArrayEquals(expectedU32, out.toIntArray());
            r.ensureEnd();
        }
        for (JsonReader r : bothReaders(i64Json.toString())) {
            LongArrayList target = toLongList(new long[]{-999L, 1001L});
            LongArrayList out = JsonSpi.readInt64List(r, target);
            assertSame(target, out);
            assertArrayEquals(expectedI64, out.toLongArray());
            r.ensureEnd();
        }
        for (JsonReader r : bothReaders(u64Json.toString())) {
            LongArrayList target = toLongList(new long[]{7L, 42L});
            LongArrayList out = JsonSpi.readUInt64List(r, target);
            assertSame(target, out);
            assertArrayEquals(expectedU64, out.toLongArray());
            r.ensureEnd();
        }
        for (JsonReader r : bothReaders(fltJson.toString())) {
            FloatArrayList target = toFloatList(new float[]{-0.5f, 2.25f});
            FloatArrayList out = JsonSpi.readFloatList(r, target);
            assertSame(target, out);
            assertFloatArraysBitEqual(expectedFlt, out.toFloatArray());
            r.ensureEnd();
        }
        for (JsonReader r : bothReaders(dblJson.toString())) {
            DoubleArrayList target = toDoubleList(new double[]{-1.5d, 3.125d});
            DoubleArrayList out = JsonSpi.readDoubleList(r, target);
            assertSame(target, out);
            assertDoubleArraysBitEqual(expectedDbl, out.toDoubleArray());
            r.ensureEnd();
        }
        for (JsonReader r : bothReaders(blnJson.toString())) {
            BooleanArrayList target = toBoolList(new boolean[]{true, false});
            BooleanArrayList out = JsonSpi.readBoolList(r, target);
            assertSame(target, out);
            assertArrayEquals(expectedBln, out.toBooleanArray());
            r.ensureEnd();
        }
    }

    @Test
    void handlesIntegerExtremesNegativeZeroAndQuotedUnquotedInt64UInt64Mixes() {
        // int32 extremes, 0, and -0 (both compact and spaced, including 10-digit boundary values).
        for (JsonReader r : bothReaders("[-2147483648,2147483647,0,-0,-1,1,1000000000,-1000000000]")) {
            assertArrayEquals(
                new int[]{Integer.MIN_VALUE, Integer.MAX_VALUE, 0, 0, -1, 1, 1_000_000_000, -1_000_000_000},
                JsonSpi.readInt32List(r).toIntArray());
            r.ensureEnd();
        }

        // uint32 extremes including 0, -0 (slow path), 2^31 - 1, 2^31, and 2^32 - 1.
        for (JsonReader r : bothReaders("[0,2147483647,2147483648,4294967295,-0]")) {
            assertArrayEquals(
                new int[]{0, Integer.MAX_VALUE, Integer.MIN_VALUE, -1, 0},
                JsonSpi.readUInt32List(r).toIntArray());
            r.ensureEnd();
        }

        // int64 quoted/unquoted mix, 18-digit fast-path max, 19-digit slow-path extremes, and -0 / "-0".
        String int64Mix = "[\"1\", 2, \"-9223372036854775808\", \"9223372036854775807\", "
            + "-9223372036854775808, 9223372036854775807, "
            + "\"999999999999999999\", -999999999999999999, 0, -0, \"0\", \"-0\"]";
        for (JsonReader r : bothReaders(int64Mix)) {
            assertArrayEquals(
                new long[]{
                    1L, 2L, Long.MIN_VALUE, Long.MAX_VALUE,
                    Long.MIN_VALUE, Long.MAX_VALUE,
                    999_999_999_999_999_999L, -999_999_999_999_999_999L, 0L, 0L, 0L, 0L
                },
                JsonSpi.readInt64List(r).toLongArray());
            r.ensureEnd();
        }

        // uint64 quoted/unquoted mix, 18-digit fast-path max, 19/20-digit slow-path precision, and -0 / "-0".
        String uint64Mix = "[\"0\", \"18446744073709551615\", 18446744073709551615, "
            + "\"9223372036854775807\", \"9223372036854775808\", 999999999999999999, "
            + "\"999999999999999999\", 0, -0, \"-0\"]";
        for (JsonReader r : bothReaders(uint64Mix)) {
            assertArrayEquals(
                new long[]{
                    0L, -1L, -1L,
                    Long.MAX_VALUE, Long.MIN_VALUE, 999_999_999_999_999_999L,
                    999_999_999_999_999_999L, 0L, 0L, 0L
                },
                JsonSpi.readUInt64List(r).toLongArray());
            r.ensureEnd();
        }
    }

    @Test
    void handlesFloatingPointScientificOver18DigitsNegativeZeroAndSpecialValues() {
        // Scientific notation (both fast 1..4-digit exponents and >4-digit slow fallback) + -0.0 bit preservation.
        String floatSci = "[0,-0,0.0,-0.0,1.25E-4,3.45E7,-0.0e0,1e+10,1.25e-00004,0e+99999,-0e-12]";
        float[] expectedFloatSci = {
            0.0f, -0.0f, 0.0f, -0.0f, 1.25e-4f, 3.45e7f, -0.0f, 1e10f, 1.25e-4f, 0.0f, -0.0f
        };
        for (JsonReader r : bothReaders(floatSci)) {
            assertFloatArraysBitEqual(expectedFloatSci, JsonSpi.readFloatList(r).toFloatArray());
            r.ensureEnd();
        }

        String doubleSci = "[0,-0,0.0,-0.0,1.25E-4,3.45E7,-0.0e0,1e+10,1.7976931348623157e+308,"
            + "1.25e-00004,0e+99999,-0e-12]";
        double[] expectedDoubleSci = {
            0.0d, -0.0d, 0.0d, -0.0d, 1.25e-4d, 3.45e7d, -0.0d, 1e10d, Double.MAX_VALUE,
            1.25e-4d, 0.0d, -0.0d
        };
        for (JsonReader r : bothReaders(doubleSci)) {
            assertDoubleArraysBitEqual(expectedDoubleSci, JsonSpi.readDoubleList(r).toDoubleArray());
            r.ensureEnd();
        }

        // > 18 decimal digits and > 350 fractional zero digits (forcing slow path) + non-finite strings.
        String zeros360 = "0".repeat(360);
        String floatSpecial = "[1.234567890123456789012345,0.1234567890123456789012345,"
            + "0." + zeros360 + "0,0." + zeros360 + "1,0." + zeros360 + "1e+361,"
            + "\"NaN\",\"Infinity\",\"-Infinity\",2.5]";
        float[] expectedFloatSpecial = {
            1.2345679f, 0.12345679f, 0.0f, 0.0f, 1.0f,
            Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 2.5f
        };
        for (JsonReader r : bothReaders(floatSpecial)) {
            assertFloatArraysBitEqual(expectedFloatSpecial, JsonSpi.readFloatList(r).toFloatArray());
            r.ensureEnd();
        }

        String doubleSpecial = "[1.234567890123456789012345,0.1234567890123456789012345,"
            + "0." + zeros360 + "0,0." + zeros360 + "1,0." + zeros360 + "1e+361,"
            + "\"NaN\",\"Infinity\",\"-Infinity\",-2.5]";
        double[] expectedDoubleSpecial = {
            1.2345678901234567d, 0.12345678901234568d, 0.0d, 0.0d, 1.0d,
            Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -2.5d
        };
        for (JsonReader r : bothReaders(doubleSpecial)) {
            assertDoubleArraysBitEqual(expectedDoubleSpecial, JsonSpi.readDoubleList(r).toDoubleArray());
            r.ensureEnd();
        }
    }

    @Test
    void rejectsMalformedArraysAndValuesInBothUtf8AndStringModes() {
        List<String> badInt32 = List.of(
            "null", "123", "[", "[-", "[0", "[1", "[1,", "[1, ", "[1,2", "[1,]", "[1,2,]", "[,]",
            "[1 2]", "[01]", "[-01]", "[1, 01]", "[1, -01]", "[1, 2,]",
            "[2147483648]", "[-2147483649]", "[10000000000]", "[-10000000000]",
            "[1.5]", "[\"abc\"]", "[true]", "[\u00001]", "[1\u000B,2]");
        for (String bad : badInt32) {
            assertDecodeErrorParity(bad, JsonSpi::readInt32List);
        }

        List<String> badUInt32 = List.of(
            "null", "[", "[0", "[1", "[1,", "[1,]", "[-1]", "[1, -1]", "[4294967296]",
            "[10000000000]", "[01]", "[-01]", "[1, 01]", "[1 2]", "[\u000C1]");
        for (String bad : badUInt32) {
            assertDecodeErrorParity(bad, JsonSpi::readUInt32List);
        }

        List<String> badInt64 = List.of(
            "null", "[", "[1", "[1,", "[\"1", "[\"1\"", "[\"1\",", "[\"1\",]", "[1,]",
            "[\"9223372036854775808\"]", "[9223372036854775808]",
            "[\"-9223372036854775809\"]", "[-9223372036854775809]",
            "[\"\"]", "[\"-\"]", "[01]", "[-01]", "[\"01\"]", "[\"-01\"]", "[1, 01]",
            "[\"1\"2]", "[1 2]");
        for (String bad : badInt64) {
            assertDecodeErrorParity(bad, JsonSpi::readInt64List);
        }

        List<String> badUInt64 = List.of(
            "null", "[", "[1", "[1,", "[\"1", "[\"1\"", "[\"1\",]", "[1,]",
            "[\"-1\"]", "[-1]", "[\"18446744073709551616\"]", "[18446744073709551616]",
            "[01]", "[\"01\"]", "[1, 01]", "[\"\"]", "[\"1\"2]");
        for (String bad : badUInt64) {
            assertDecodeErrorParity(bad, JsonSpi::readUInt64List);
        }

        List<String> badFloat = List.of(
            "null", "[", "[1", "[1.", "[1.]", "[0.]", "[.5]", "[-.5]", "[1.e5]", "[1.2.3]",
            "[01]", "[-01]", "[00.5]", "[01.5]", "[-01.5]", "[1, 01]",
            "[1e]", "[1e+]", "[1e-]", "[1e5a]", "[3.5e38]", "[\"bad\"]",
            "[1.5,]", "[1.5", "[1.5,", "[1.5 2.5]");
        for (String bad : badFloat) {
            assertDecodeErrorParity(bad, JsonSpi::readFloatList);
        }

        List<String> badDouble = List.of(
            "null", "[", "[1", "[1.", "[1.]", "[0.]", "[.5]", "[-.5]", "[1.e5]", "[1.2.3]",
            "[01]", "[-01]", "[00.5]", "[01.5]", "[-01.5]", "[1, 01]",
            "[1e]", "[1e+]", "[1e-]", "[1e5a]", "[1e309]", "[1.7976931348623159e+308]",
            "[\"bad\"]", "[1.5,]", "[1.5", "[1.5,", "[1.5 2.5]");
        for (String bad : badDouble) {
            assertDecodeErrorParity(bad, JsonSpi::readDoubleList);
        }

        List<String> badBool = List.of(
            "null", "[", "[1]", "[\"true\"]", "[TRUE]", "[tru]", "[fals]",
            "[truee]", "[falsee]", "[truefalse]", "[true", "[false", "[true,",
            "[true,]", "[false,]", "[true, false,]", "[true false]");
        for (String bad : badBool) {
            assertDecodeErrorParity(bad, JsonSpi::readBoolList);
        }

        // Exact UTF-8 byte-offset parity after non-ASCII prefix when slow-path error triggers mid-array.
        assertObjectFieldDecodeErrorParity("{\"中文\":[1,]}", JsonSpi::readInt32List);
        assertObjectFieldDecodeErrorParity("{\"中文\":[1, 01]}", JsonSpi::readInt32List);
        assertObjectFieldDecodeErrorParity("{\"中文\":[1, -1]}", JsonSpi::readUInt32List);
        assertObjectFieldDecodeErrorParity("{\"中文\":[\"1\",]}", JsonSpi::readInt64List);
        assertObjectFieldDecodeErrorParity("{\"中文\":[\"1\", -1]}", JsonSpi::readUInt64List);
        assertObjectFieldDecodeErrorParity("{\"中文\":[1.5,]}", JsonSpi::readFloatList);
        assertObjectFieldDecodeErrorParity("{\"中文\":[1.5, 1.]}", JsonSpi::readDoubleList);
        assertObjectFieldDecodeErrorParity("{\"中文\":[true,]}", JsonSpi::readBoolList);
        assertObjectFieldDecodeErrorParity("{\"中文\":[true, tru]}", JsonSpi::readBoolList);
    }

    @Test
    void fusedUtf8RejectsHighBytesAndIllegalControlCharsAcrossAllSevenFamilies() {
        record FamilySpec(String first, String second, Function<JsonReader, ?> reader) {
        }
        List<FamilySpec> families = List.of(
            new FamilySpec("1", "2", JsonSpi::readInt32List),
            new FamilySpec("1", "2", JsonSpi::readUInt32List),
            new FamilySpec("\"1\"", "2", JsonSpi::readInt64List),
            new FamilySpec("\"1\"", "2", JsonSpi::readUInt64List),
            new FamilySpec("1.5", "2.5", JsonSpi::readFloatList),
            new FamilySpec("1.5", "2.5", JsonSpi::readDoubleList),
            new FamilySpec("true", "false", JsonSpi::readBoolList));

        // 1. Raw high bytes (0x80..0xFF, negative as signed Java byte) must NEVER be treated as
        // whitespace or as exponent marker ('e'/'E' vs 0xC5/0xE5).
        byte[] highBytes = {
            (byte) 0x80, (byte) 0xA0, (byte) 0xC0, (byte) 0xC5, (byte) 0xE5, (byte) 0xFE, (byte) 0xFF
        };
        for (FamilySpec family : families) {
            byte[] e1 = family.first().getBytes(StandardCharsets.US_ASCII);
            byte[] e2 = family.second().getBytes(StandardCharsets.US_ASCII);
            for (byte hi : highBytes) {
                // Before first element, between element and comma, after space before comma,
                // after comma before second element, after comma+space before second element,
                // and before closing ']'.
                List<byte[]> malformed = List.of(
                    concatBytes(new byte[]{'[', hi}, e1, new byte[]{']'}),
                    concatBytes(new byte[]{'['}, e1, new byte[]{hi, ','}, e2, new byte[]{']'}),
                    concatBytes(new byte[]{'['}, e1, new byte[]{' ', hi, ','}, e2, new byte[]{']'}),
                    concatBytes(new byte[]{'['}, e1, new byte[]{',', hi}, e2, new byte[]{']'}),
                    concatBytes(new byte[]{'['}, e1, new byte[]{',', ' ', hi}, e2, new byte[]{']'}),
                    concatBytes(new byte[]{'['}, e1, new byte[]{hi, ']'}),
                    concatBytes(new byte[]{'['}, e1, new byte[]{' ', hi, ']'}));
                for (byte[] bytes : malformed) {
                    JsonReader utf8 = JsonReader.of(bytes);
                    ProtoException ex = assertThrows(ProtoException.class, () -> family.reader().apply(utf8));
                    assertEquals(ProtoException.Kind.DECODE_ERROR, ex.kind());
                }
            }
        }

        // 2. Valid UTF-8 non-ASCII whitespace characters must be rejected with UTF-8 vs String parity.
        List<String> nonAsciiWs = List.of("\u00A0", "\u2000", "\u3000", "\uFEFF");
        for (FamilySpec family : families) {
            String e1 = family.first();
            String e2 = family.second();
            for (String ws : nonAsciiWs) {
                assertDecodeErrorParity("[" + ws + e1 + "]", family.reader());
                assertDecodeErrorParity("[" + e1 + ws + "," + e2 + "]", family.reader());
                assertDecodeErrorParity("[" + e1 + " " + ws + "," + e2 + "]", family.reader());
                assertDecodeErrorParity("[" + e1 + "," + ws + e2 + "]", family.reader());
                assertDecodeErrorParity("[" + e1 + ws + "]", family.reader());
            }
        }

        // 3. Every illegal ASCII control character (0x00..0x1F except \t/\n/\r, plus 0x7F) must be
        // rejected and never skipped by the (c & 0xFF) <= ' ' guard or skipWsToSepUtf8.
        for (int cp = 0; cp <= 0x1F; cp++) {
            if (cp == '\t' || cp == '\n' || cp == '\r') {
                continue;
            }
            String ctrl = String.valueOf((char) cp);
            for (FamilySpec family : families) {
                String e1 = family.first();
                String e2 = family.second();
                assertDecodeErrorParity("[" + ctrl + e1 + "]", family.reader());
                assertDecodeErrorParity("[" + e1 + ctrl + "," + e2 + "]", family.reader());
                assertDecodeErrorParity("[" + e1 + " " + ctrl + "," + e2 + "]", family.reader());
                assertDecodeErrorParity("[" + e1 + "," + ctrl + e2 + "]", family.reader());
                assertDecodeErrorParity("[" + e1 + ctrl + "]", family.reader());
            }
        }
        for (FamilySpec family : families) {
            String e1 = family.first();
            String e2 = family.second();
            assertDecodeErrorParity("[\u007F" + e1 + "]", family.reader());
            assertDecodeErrorParity("[" + e1 + "\u007F," + e2 + "]", family.reader());
        }
    }

    @Test
    void fusedUtf8CoversBoundariesQuotesExtremesSubnormalsAndSlicedBuffersWithStringParity() {
        // Int32: quoted/unquoted, scientific/decimal integers, -0, 10-digit bounds, whitespace.
        String i32Json = "[\t\r\n 0 , -0 , \"0\" , \"-0\" , \"123\" , \"-2147483648\" , "
            + "\"2147483647\" , -2147483648 , 2147483647 , 1e3 , 5.0 \n]";
        int[] i32Expected = {0, 0, 0, 0, 123, Integer.MIN_VALUE, Integer.MAX_VALUE,
            Integer.MIN_VALUE, Integer.MAX_VALUE, 1000, 5};
        for (JsonReader r : allThreeReaders(i32Json)) {
            assertArrayEquals(i32Expected, JsonSpi.readInt32List(r).toIntArray());
            r.ensureEnd();
        }

        // UInt32: quoted/unquoted extremes, -0, 2^31-1, 2^31, 2^32-1, scientific integer.
        String u32Json = "[ 0 , -0 , \"0\" , \"4294967295\" , 2147483647 , 2147483648 , 4294967295 , 2e3 ]";
        int[] u32Expected = {0, 0, 0, -1, Integer.MAX_VALUE, Integer.MIN_VALUE, -1, 2000};
        for (JsonReader r : allThreeReaders(u32Json)) {
            assertArrayEquals(u32Expected, JsonSpi.readUInt32List(r).toIntArray());
            r.ensureEnd();
        }

        // Int64: 18-digit fast-path boundary, 19-digit slow-path boundary, MIN/MAX, quoted/unquoted.
        String i64Json = "[\"999999999999999999\",\"-999999999999999999\","
            + "999999999999999999,-999999999999999999,"
            + "\"1000000000000000000\",\"-1000000000000000000\","
            + "1000000000000000000,-1000000000000000000,"
            + "\"9223372036854775807\",\"-9223372036854775808\","
            + "9223372036854775807,-9223372036854775808,0,-0,\"0\",\"-0\"]";
        long[] i64Expected = {
            999_999_999_999_999_999L, -999_999_999_999_999_999L,
            999_999_999_999_999_999L, -999_999_999_999_999_999L,
            1_000_000_000_000_000_000L, -1_000_000_000_000_000_000L,
            1_000_000_000_000_000_000L, -1_000_000_000_000_000_000L,
            Long.MAX_VALUE, Long.MIN_VALUE,
            Long.MAX_VALUE, Long.MIN_VALUE, 0L, 0L, 0L, 0L
        };
        for (JsonReader r : allThreeReaders(i64Json)) {
            assertArrayEquals(i64Expected, JsonSpi.readInt64List(r).toLongArray());
            r.ensureEnd();
        }

        // UInt64: 18-digit fast-path max, 19-digit and 20-digit slow-path extremes, quoted/unquoted.
        String u64Json = "[\"999999999999999999\",999999999999999999,"
            + "\"1000000000000000000\",1000000000000000000,"
            + "\"9223372036854775807\",\"9223372036854775808\","
            + "\"18446744073709551615\",18446744073709551615,0,-0,\"0\",\"-0\"]";
        long[] u64Expected = {
            999_999_999_999_999_999L, 999_999_999_999_999_999L,
            1_000_000_000_000_000_000L, 1_000_000_000_000_000_000L,
            Long.MAX_VALUE, Long.MIN_VALUE,
            -1L, -1L, 0L, 0L, 0L, 0L
        };
        for (JsonReader r : allThreeReaders(u64Json)) {
            assertArrayEquals(u64Expected, JsonSpi.readUInt64List(r).toLongArray());
            r.ensureEnd();
        }

        // Float: -0.0 preservation, >350 fractional digits with/without exp, underflow, subnormal,
        // 18- vs 19-digit significands, quoted values & non-finite literals.
        String zeros360 = "0".repeat(360);
        String floatJson = "[-0,-0.0,-0.0e0,-0.0e5,-0.0e-5,-0e+9999,-0e-9999,0e+9999,0e-9999,"
            + "0." + zeros360 + "0,-0." + zeros360 + "0,"
            + "0." + zeros360 + "0e+5,-0." + zeros360 + "0e-5,"
            + "0." + zeros360 + "1,0." + zeros360 + "1e+361,"
            + "1e-50,-1e-50,1.4e-45,3.4028235e38,"
            + "123456789012345678,1234567890123456789,"
            + "0.000123456789012345678,0.0001234567890123456789,"
            + "\"1.5\",\"-0.0\",\"NaN\",\"Infinity\",\"-Infinity\"]";
        float[] floatExpected = {
            -0.0f, -0.0f, -0.0f, -0.0f, -0.0f, -0.0f, -0.0f, 0.0f, 0.0f,
            0.0f, -0.0f,
            0.0f, -0.0f,
            0.0f, 1.0f,
            0.0f, -0.0f, Float.MIN_VALUE, Float.MAX_VALUE,
            1.2345679e17f, 1.2345679e18f,
            0.00012345679f, 0.00012345679f,
            1.5f, -0.0f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY
        };
        for (JsonReader r : allThreeReaders(floatJson)) {
            assertFloatArraysBitEqual(floatExpected, JsonSpi.readFloatList(r).toFloatArray());
            r.ensureEnd();
        }

        // Double: same comprehensive coverage at binary64 precision.
        String doubleJson = "[-0,-0.0,-0.0e0,-0.0e5,-0.0e-5,-0e+9999,-0e-9999,0e+9999,0e-9999,"
            + "0." + zeros360 + "0,-0." + zeros360 + "0,"
            + "0." + zeros360 + "0e+5,-0." + zeros360 + "0e-5,"
            + "0." + zeros360 + "1,0." + zeros360 + "1e+361,"
            + "1e-400,-1e-9999,4.9e-324,1.7976931348623157e308,"
            + "123456789012345678,1234567890123456789,"
            + "0.000123456789012345678,0.0001234567890123456789,"
            + "\"1.5\",\"-0.0\",\"NaN\",\"Infinity\",\"-Infinity\"]";
        double[] doubleExpected = {
            -0.0d, -0.0d, -0.0d, -0.0d, -0.0d, -0.0d, -0.0d, 0.0d, 0.0d,
            0.0d, -0.0d,
            0.0d, -0.0d,
            0.0d, 1.0d,
            0.0d, -0.0d, Double.MIN_VALUE, Double.MAX_VALUE,
            123456789012345680.0d, 1234567890123456768.0d,
            0.00012345678901234568d, 0.00012345678901234568d,
            1.5d, -0.0d, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY
        };
        for (JsonReader r : allThreeReaders(doubleJson)) {
            assertDoubleArraysBitEqual(doubleExpected, JsonSpi.readDoubleList(r).toDoubleArray());
            r.ensureEnd();
        }

        // Bool: mixed whitespace & sliced buffer parity.
        String boolJson = "[\t\r\n true , false , true \r\n , \t false ]";
        boolean[] boolExpected = {true, false, true, false};
        for (JsonReader r : allThreeReaders(boolJson)) {
            assertArrayEquals(boolExpected, JsonSpi.readBoolList(r).toBooleanArray());
            r.ensureEnd();
        }

        // Additional float/double overflow, exponent truncation, and mid-array error parity.
        for (String bad : List.of("[1e39]", "[1e9999]", "[1e10000]", "[1e", "[1e+", "[1e-", "[1e1",
            "[1.0e+1", "[0.5,01]", "[0.5,-01]", "[0.5,1.]", "[0.5,0.e1]", "[0." + zeros360 + "1e+400]")) {
            assertDecodeErrorParity(bad, JsonSpi::readFloatList);
        }
        for (String bad : List.of("[1e309]", "[1e9999]", "[1e10000]", "[1e", "[1e+", "[1e-", "[1e1",
            "[1.0e+1", "[0.5,01]", "[0.5,-01]", "[0.5,1.]", "[0.5,0.e1]", "[0." + zeros360 + "1e+700]")) {
            assertDecodeErrorParity(bad, JsonSpi::readDoubleList);
        }
        for (String bad : List.of("[\"false\"]", "[true, \"false\"]", "[true, false", "[true, false,")) {
            assertDecodeErrorParity(bad, JsonSpi::readBoolList);
        }
    }

    @Test
    void fusedUtf8MidArraySlowFallbackPreservesFastParsedPrefixAndTargetReuseGrowth() {
        // 20 fast-path elements (forcing backing-array growth past initial capacity) + mid-array
        // slow-path element + 20 trailing elements, appended onto a pre-filled target list.
        int fastPrefix = 20;
        int fastSuffix = 20;
        int preExisting = 2;
        int total = preExisting + fastPrefix + 1 + fastSuffix;

        StringBuilder i32Sb = new StringBuilder("[");
        StringBuilder u32Sb = new StringBuilder("[");
        StringBuilder i64Sb = new StringBuilder("[");
        StringBuilder u64Sb = new StringBuilder("[");
        StringBuilder fltSb = new StringBuilder("[");
        StringBuilder dblSb = new StringBuilder("[");
        StringBuilder blnSb = new StringBuilder("[");

        int[] expI32 = new int[total];
        int[] expU32 = new int[total];
        long[] expI64 = new long[total];
        long[] expU64 = new long[total];
        float[] expFlt = new float[total];
        double[] expDbl = new double[total];
        boolean[] expBln = new boolean[total];

        expI32[0] = -10; expI32[1] = 20;
        expU32[0] = 3; expU32[1] = -1;
        expI64[0] = -50L; expI64[1] = 60L;
        expU64[0] = 7L; expU64[1] = 8L;
        expFlt[0] = -1.25f; expFlt[1] = 2.5f;
        expDbl[0] = -3.5d; expDbl[1] = 4.25d;
        expBln[0] = true; expBln[1] = false;

        int idx = preExisting;
        for (int i = 0; i < fastPrefix; i++, idx++) {
            if (i > 0) {
                i32Sb.append(','); u32Sb.append(','); i64Sb.append(',');
                u64Sb.append(','); fltSb.append(','); dblSb.append(','); blnSb.append(',');
            }
            expI32[idx] = i - 10; i32Sb.append(expI32[idx]);
            expU32[idx] = i * 100; u32Sb.append(expU32[idx]);
            expI64[idx] = i * 1000L; i64Sb.append('"').append(expI64[idx]).append('"');
            expU64[idx] = i * 2000L; u64Sb.append('"').append(expU64[idx]).append('"');
            expFlt[idx] = i * 0.5f; fltSb.append(expFlt[idx]);
            expDbl[idx] = i * 0.25d; dblSb.append(expDbl[idx]);
            expBln[idx] = (i & 1) == 0; blnSb.append(expBln[idx]);
        }

        // Mid-array slow-path trigger element (quoted int32/uint32, 19-digit int64, 20-digit uint64,
        // non-finite float/double; spaced bool element for bool growth).
        expI32[idx] = 777; i32Sb.append(",\"777\"");
        expU32[idx] = -1; u32Sb.append(",\"4294967295\"");
        expI64[idx] = Long.MIN_VALUE; i64Sb.append(",\"-9223372036854775808\"");
        expU64[idx] = -1L; u64Sb.append(",\"18446744073709551615\"");
        expFlt[idx] = Float.NaN; fltSb.append(",\"NaN\"");
        expDbl[idx] = Double.NEGATIVE_INFINITY; dblSb.append(",\"-Infinity\"");
        expBln[idx] = true; blnSb.append(" , \n\t true ");
        idx++;

        for (int i = 0; i < fastSuffix; i++, idx++) {
            expI32[idx] = 100 + i; i32Sb.append(',').append(expI32[idx]);
            expU32[idx] = 500 + i; u32Sb.append(',').append(expU32[idx]);
            expI64[idx] = -5000L - i; i64Sb.append(',').append(expI64[idx]);
            expU64[idx] = 9000L + i; u64Sb.append(',').append(expU64[idx]);
            expFlt[idx] = -0.25f * (i + 1); fltSb.append(',').append(expFlt[idx]);
            expDbl[idx] = 0.125d * (i + 1); dblSb.append(',').append(expDbl[idx]);
            expBln[idx] = (i % 3) == 0; blnSb.append(',').append(expBln[idx]);
        }
        i32Sb.append(']'); u32Sb.append(']'); i64Sb.append(']');
        u64Sb.append(']'); fltSb.append(']'); dblSb.append(']'); blnSb.append(']');

        for (JsonReader r : allThreeReaders(i32Sb.toString())) {
            IntArrayList target = toIntList(new int[]{-10, 20});
            IntArrayList out = JsonSpi.readInt32List(r, target);
            assertSame(target, out);
            assertArrayEquals(expI32, out.toIntArray());
            r.ensureEnd();
        }
        for (JsonReader r : allThreeReaders(u32Sb.toString())) {
            IntArrayList target = toIntList(new int[]{3, -1});
            IntArrayList out = JsonSpi.readUInt32List(r, target);
            assertSame(target, out);
            assertArrayEquals(expU32, out.toIntArray());
            r.ensureEnd();
        }
        for (JsonReader r : allThreeReaders(i64Sb.toString())) {
            LongArrayList target = toLongList(new long[]{-50L, 60L});
            LongArrayList out = JsonSpi.readInt64List(r, target);
            assertSame(target, out);
            assertArrayEquals(expI64, out.toLongArray());
            r.ensureEnd();
        }
        for (JsonReader r : allThreeReaders(u64Sb.toString())) {
            LongArrayList target = toLongList(new long[]{7L, 8L});
            LongArrayList out = JsonSpi.readUInt64List(r, target);
            assertSame(target, out);
            assertArrayEquals(expU64, out.toLongArray());
            r.ensureEnd();
        }
        for (JsonReader r : allThreeReaders(fltSb.toString())) {
            FloatArrayList target = toFloatList(new float[]{-1.25f, 2.5f});
            FloatArrayList out = JsonSpi.readFloatList(r, target);
            assertSame(target, out);
            assertFloatArraysBitEqual(expFlt, out.toFloatArray());
            r.ensureEnd();
        }
        for (JsonReader r : allThreeReaders(dblSb.toString())) {
            DoubleArrayList target = toDoubleList(new double[]{-3.5d, 4.25d});
            DoubleArrayList out = JsonSpi.readDoubleList(r, target);
            assertSame(target, out);
            assertDoubleArraysBitEqual(expDbl, out.toDoubleArray());
            r.ensureEnd();
        }
        for (JsonReader r : allThreeReaders(blnSb.toString())) {
            BooleanArrayList target = toBoolList(new boolean[]{true, false});
            BooleanArrayList out = JsonSpi.readBoolList(r, target);
            assertSame(target, out);
            assertArrayEquals(expBln, out.toBooleanArray());
            r.ensureEnd();
        }

        // Bool mid-array slow-path error after growth (20 fast elements before malformed token).
        StringBuilder badBoolAfterGrowth = new StringBuilder("[");
        for (int i = 0; i < 20; i++) {
            badBoolAfterGrowth.append(i % 2 == 0 ? "true," : "false,");
        }
        badBoolAfterGrowth.append("\"true\"]");
        assertDecodeErrorParity(badBoolAfterGrowth.toString(), JsonSpi::readBoolList);
    }

    private static List<JsonReader> allThreeReaders(String json) {
        byte[] raw = json.getBytes(StandardCharsets.UTF_8);
        // Embed inside a larger buffer with non-ASCII sentinel bytes around the slice to ensure
        // UTF-8 loops strictly honor [offset, limit) and never read past r.limit.
        byte[] padded = new byte[raw.length + 10];
        for (int i = 0; i < 5; i++) {
            padded[i] = (byte) 0xFF;
            padded[raw.length + 5 + i] = (byte) 0xFF;
        }
        System.arraycopy(raw, 0, padded, 5, raw.length);
        return List.of(
            JsonReader.of(raw),
            JsonReader.of(padded, 5, raw.length),
            JsonReader.of(json));
    }

    private static byte[] concatBytes(byte[]... parts) {
        int len = 0;
        for (byte[] p : parts) {
            len += p.length;
        }
        byte[] out = new byte[len];
        int pos = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, pos, p.length);
            pos += p.length;
        }
        return out;
    }

    private static void assertDecodeErrorParity(String json, Function<JsonReader, ?> op) {
        JsonReader utf8Reader = JsonReader.of(json.getBytes(StandardCharsets.UTF_8));
        JsonReader strReader = JsonReader.of(json);
        ProtoException utf8Ex = assertThrows(ProtoException.class, () -> op.apply(utf8Reader),
            () -> "expected UTF-8 DECODE_ERROR for: " + json);
        ProtoException strEx = assertThrows(ProtoException.class, () -> op.apply(strReader),
            () -> "expected String DECODE_ERROR for: " + json);
        assertEquals(ProtoException.Kind.DECODE_ERROR, utf8Ex.kind(), () -> "input: " + json);
        assertEquals(ProtoException.Kind.DECODE_ERROR, strEx.kind(), () -> "input: " + json);
        assertEquals(utf8Ex.getMessage(), strEx.getMessage(),
            () -> "UTF-8 vs String error message mismatch for: " + json);
    }

    private static void assertObjectFieldDecodeErrorParity(String json, Function<JsonReader, ?> op) {
        JsonReader utf8Reader = JsonReader.of(json.getBytes(StandardCharsets.UTF_8));
        utf8Reader.beginObject();
        assertTrue(utf8Reader.nextField());
        ProtoException utf8Ex = assertThrows(ProtoException.class, () -> op.apply(utf8Reader),
            () -> "expected UTF-8 DECODE_ERROR for: " + json);

        JsonReader strReader = JsonReader.of(json);
        strReader.beginObject();
        assertTrue(strReader.nextField());
        ProtoException strEx = assertThrows(ProtoException.class, () -> op.apply(strReader),
            () -> "expected String DECODE_ERROR for: " + json);

        assertEquals(ProtoException.Kind.DECODE_ERROR, utf8Ex.kind(), () -> "input: " + json);
        assertEquals(ProtoException.Kind.DECODE_ERROR, strEx.kind(), () -> "input: " + json);
        assertEquals(utf8Ex.getMessage(), strEx.getMessage(),
            () -> "UTF-8 vs String error message mismatch for: " + json);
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

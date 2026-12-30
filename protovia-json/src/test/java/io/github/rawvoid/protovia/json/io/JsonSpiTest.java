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

import io.github.rawvoid.protovia.json.JsonCodec;
import io.github.rawvoid.protovia.json.JsonOptions;
import io.github.rawvoid.protovia.json.runtime.JsonRuntime;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link JsonSpi} gateway and helper methods.
 *
 * @author Rawvoid
 */
class JsonSpiTest {

    @Test
    void spiReaderAndWriterDelegationRoundTrip() {
        byte[] keyName = "\"name\":".getBytes(StandardCharsets.US_ASCII);
        byte[] keyEnum = "\"kind\":".getBytes(StandardCharsets.US_ASCII);
        byte[] valEnum = "\"ACTIVE\"".getBytes(StandardCharsets.US_ASCII);

        JsonWriter writer = JsonSpi.newStringWriter(JsonOptions.DEFAULT, 128);
        JsonSpi.beginAnyObject(writer, "type.googleapis.com/demo.Item");
        writer.beginObject();
        JsonSpi.writeRawAsciiFieldName(writer, keyName);
        writer.writeString("hello");
        JsonSpi.writeRawFieldName(writer, keyEnum);
        JsonSpi.writeRawQuotedAscii(writer, valEnum);
        writer.endObject();
        JsonSpi.endAnyObject(writer);

        String json = writer.toJsonString();
        assertEquals("{\"@type\":\"type.googleapis.com/demo.Item\",\"name\":\"hello\",\"kind\":\"ACTIVE\"}", json);

        JsonReader reader = JsonReader.of(json);
        reader.beginObject();
        JsonSpi.Mark mark = JsonSpi.mark(reader);
        assertTrue(reader.nextField());
        assertEquals("@type", reader.fieldName());
        reader.skipValue();
        JsonSpi.rewindTo(reader, mark);

        int depth = JsonSpi.pushIgnoreAtTypeForNextObject(reader);
        // After rewind we are already inside the object, so popIgnoreAtType restores cleanly.
        JsonSpi.popIgnoreAtType(reader, depth);

        assertTrue(JsonSpi.tryMatchField(reader, "\"@type\":".getBytes(StandardCharsets.US_ASCII)) > 0);
        assertEquals("type.googleapis.com/demo.Item", reader.readString());
        assertTrue(JsonSpi.tryMatchField(reader, keyName) > 0);
        assertEquals("hello", reader.readString());
        assertTrue(JsonSpi.tryMatchField(reader, keyEnum) > 0);
        assertTrue(JsonSpi.tryReadStringSlice(reader));
        assertEquals(JsonSpi.hashFieldName("ACTIVE"), JsonSpi.stringSliceHash(reader));
        assertTrue(JsonSpi.stringSliceEqualsQuoted(reader, valEnum));
        assertEquals("ACTIVE", JsonSpi.stringSlice(reader));
        assertTrue(JsonSpi.tryEndObject(reader));
        assertFalse(JsonSpi.tryEndObject(reader));

        JsonReader hashReader = JsonReader.of("{\"alpha\":1}");
        hashReader.beginObject();
        assertTrue(hashReader.nextField());
        assertEquals(JsonSpi.hashFieldName("alpha"), JsonSpi.fieldNameHash(hashReader));
        assertEquals(JsonSpi.hashFieldName("alpha".getBytes(StandardCharsets.UTF_8)),
            JsonSpi.fieldNameHash(hashReader));
        assertTrue(JsonSpi.fieldNameEquals(hashReader, "alpha".getBytes(StandardCharsets.UTF_8)));
        assertFalse(JsonSpi.fieldNameEquals(hashReader, "beta".getBytes(StandardCharsets.UTF_8)));

        // Direct WKT write & zero-alloc slice read SPI round-trip
        JsonWriter wktWriter = JsonWriter.of();
        wktWriter.beginObject();
        wktWriter.writeFieldName("ts");
        JsonSpi.writeTimestamp(wktWriter, 2026, 3, 4, 5, 6, 7, 123, 3);
        wktWriter.writeFieldName("dur");
        JsonSpi.writeDuration(wktWriter, true, 12L, 500, 3);
        wktWriter.endObject();
        String wktJson = wktWriter.toJsonString();
        assertEquals("{\"ts\":\"2026-03-04T05:06:07.123Z\",\"dur\":\"-12.500s\"}", wktJson);

        for (JsonReader sliceReader : List.of(
            JsonReader.of(wktJson.getBytes(StandardCharsets.UTF_8)),
            JsonReader.of(wktJson))) {
            sliceReader.beginObject();
            assertTrue(sliceReader.nextField());
            String tsSlice = JsonSpi.readStringSlice(
                sliceReader,
                (b, s, e) -> new String(b, s, e - s, StandardCharsets.UTF_8),
                String::substring);
            assertEquals("2026-03-04T05:06:07.123Z", tsSlice);
            assertTrue(sliceReader.nextField());
            String durSlice = JsonSpi.readStringSlice(
                sliceReader,
                (b, s, e) -> new String(b, s, e - s, StandardCharsets.UTF_8),
                String::substring);
            assertEquals("-12.500s", durSlice);
            assertFalse(sliceReader.nextField());
            sliceReader.endObject();
            sliceReader.ensureEnd();
        }

        // Canonical @type-first Any SPI round-trip (both String and UTF-8, including peek/tryConsumeNull/mark/rewind)
        String anyJson = "{\"@type\":\"type.googleapis.com/demo.Item\",\"x\":1}";
        for (JsonReader anyReader : List.of(
            JsonReader.of(anyJson.getBytes(StandardCharsets.UTF_8)),
            JsonReader.of(anyJson))) {
            assertEquals("type.googleapis.com/demo.Item", JsonSpi.tryBeginAnyAtType(anyReader));
            int openedToken = JsonSpi.beginOpenedAnyObject(anyReader);
            assertEquals(JsonToken.BEGIN_OBJECT, anyReader.peek());
            assertFalse(anyReader.tryConsumeNull());
            JsonSpi.Mark pendingMark = JsonSpi.mark(anyReader);
            anyReader.beginObject();
            assertTrue(anyReader.nextField());
            assertEquals("x", anyReader.fieldName());
            assertEquals(1, anyReader.readInt32());
            JsonSpi.rewindTo(anyReader, pendingMark);
            assertEquals(JsonToken.BEGIN_OBJECT, anyReader.peek());
            assertFalse(anyReader.tryConsumeNull());
            anyReader.beginObject();
            assertTrue(anyReader.nextField());
            assertEquals("x", anyReader.fieldName());
            assertEquals(1, anyReader.readInt32());
            assertFalse(anyReader.nextField());
            anyReader.endObject();
            JsonSpi.endOpenedAnyObject(anyReader, openedToken, true);
            anyReader.ensureEnd();
        }
    }

    @Test
    void jsonApiAndSpiEncapsulationBoundaries() throws Exception {
        assertNoPublicMethods(JsonReader.class, Set.of(
            "hashFieldName",
            "fieldNameHash",
            "fieldNameEquals",
            "tryMatchField",
            "tryEndObject",
            "tryReadStringSlice",
            "readStringSlice",
            "stringSliceHash",
            "stringSliceEqualsQuoted",
            "stringSlice",
            "tryBeginAnyAtType",
            "beginOpenedAnyObject",
            "endOpenedAnyObject",
            "mark",
            "rewindTo",
            "pushIgnoreAtTypeForNextObject",
            "popIgnoreAtType"));

        assertNoPublicMethods(JsonWriter.class, Set.of(
            "forString",
            "writeRawAsciiFieldName",
            "writeRawFieldName",
            "writeRawQuotedAscii",
            "beginAnyObject",
            "endAnyObject",
            "abortAnyObject",
            "hasPendingAny",
            "currentTopState",
            "prepareScalarBytes",
            "writeTimestamp",
            "writeDuration"));

        assertNoPublicMethods(JsonSpi.class, Set.of("ascii", "utf8", "compareUtf8"));
        for (Field field : JsonSpi.class.getFields()) {
            assertFalse("UTF8_COMPARATOR".equals(field.getName()),
                "JsonSpi must not expose UTF8_COMPARATOR (moved to JsonRuntime)");
        }

        Constructor<JsonCodec> ctor = JsonCodec.class.getDeclaredConstructor(JsonOptions.class);
        assertFalse(Modifier.isPublic(ctor.getModifiers()));
        assertFalse(Modifier.isProtected(ctor.getModifiers()));
        assertFalse(Modifier.isPrivate(ctor.getModifiers()));

        Class<?> lookupClass = Class.forName("io.github.rawvoid.protovia.json.JsonCodecLookup");
        assertFalse(Modifier.isPublic(lookupClass.getModifiers()));
        assertFalse(Modifier.isProtected(lookupClass.getModifiers()));
        assertFalse(Modifier.isPrivate(lookupClass.getModifiers()));
        for (Method method : lookupClass.getDeclaredMethods()) {
            assertFalse(Modifier.isPublic(method.getModifiers()),
                "JsonCodecLookup must not declare public method " + method.getName());
        }

        Set<String> removedJsonCodecMethods =
            Set.of("estimateJsonSize", "estimateJsonCharSize", "estimateNestedJsonSize");
        for (Method method : JsonCodec.class.getDeclaredMethods()) {
            assertFalse(removedJsonCodecMethods.contains(method.getName()),
                "JsonCodec must not declare " + method.getName());
        }
    }

    @Test
    void asciiUtf8AndCompareUtf8MatchStandardEncodings() {
        assertArrayEquals(
            new byte[]{'"', 'n', 'a', 'm', 'e', '"', ':'},
            JsonRuntime.ascii("\"name\":"));
        assertArrayEquals(new byte[0], JsonRuntime.ascii(""));
        assertArrayEquals(
            new byte[]{'c', 'a', 'f', (byte) 0xC3, (byte) 0xA9},
            JsonRuntime.utf8("café"));
        assertArrayEquals(
            new byte[]{(byte) 0xEE, (byte) 0x80, (byte) 0x80},
            JsonRuntime.utf8("\uE000"));
        assertArrayEquals(
            new byte[]{(byte) 0xF0, (byte) 0x9F, (byte) 0x9A, (byte) 0x80},
            JsonRuntime.utf8("\uD83D\uDE80"));
        assertArrayEquals(
            "\"中文😀\":".getBytes(StandardCharsets.UTF_8),
            JsonRuntime.utf8("\"中文😀\":"));

        // UTF-16 order reverses U+E000 (0xE000) vs supplementary U+1F680 (lead 0xD83D);
        // UTF-8 unsigned bytes are EE 80 80 < F0 9F 9A 80.
        String pua = "\uE000";
        String rocket = "\uD83D\uDE80";
        assertTrue(pua.compareTo(rocket) > 0, "sanity: UTF-16 order must be reversed");
        assertTrue(JsonRuntime.compareUtf8(pua, rocket) < 0);
        assertTrue(JsonRuntime.compareUtf8(rocket, pua) > 0);
        assertTrue(JsonRuntime.UTF8_COMPARATOR.compare(pua, rocket) < 0);
        assertTrue(JsonRuntime.UTF8_COMPARATOR.compare(rocket, pua) > 0);

        // Identical strings and prefix-length ties.
        for (String s : List.of("", "hello", pua, rocket)) {
            assertEquals(0, JsonRuntime.compareUtf8(s, s));
            assertEquals(0, JsonRuntime.UTF8_COMPARATOR.compare(s, s));
        }
        assertTrue(JsonRuntime.compareUtf8("", "a") < 0);
        assertTrue(JsonRuntime.compareUtf8("a", "") > 0);
        assertTrue(JsonRuntime.compareUtf8("abc", "abcd") < 0);
        assertTrue(JsonRuntime.compareUtf8("abcd", "abc") > 0);
        assertTrue(JsonRuntime.UTF8_COMPARATOR.compare(pua, pua + rocket) < 0);
        assertTrue(JsonRuntime.UTF8_COMPARATOR.compare(pua + rocket, pua) > 0);

        // Full matrix check across ASCII, BMP < U+D800, U+E000..U+FFFF, and U+10000+ supplementary.
        List<String> samples = List.of(
            "",
            "a",
            "aa",
            "ab",
            "b",
            "café",
            "\uD7FF",
            pua,
            "\uFFFD",
            "\uFFFF",
            "\uD800\uDC00",
            "😀",
            rocket,
            "a" + pua,
            "a" + rocket);
        for (String a : samples) {
            byte[] ba = a.getBytes(StandardCharsets.UTF_8);
            for (String b : samples) {
                byte[] bb = b.getBytes(StandardCharsets.UTF_8);
                int expectedSign = Integer.signum(Arrays.compareUnsigned(ba, bb));
                assertEquals(expectedSign, Integer.signum(JsonRuntime.compareUtf8(a, b)),
                    () -> "compareUtf8 mismatch for " + a + " vs " + b);
                assertEquals(expectedSign, Integer.signum(JsonRuntime.UTF8_COMPARATOR.compare(a, b)),
                    () -> "UTF8_COMPARATOR mismatch for " + a + " vs " + b);
            }
        }

        // Lone surrogates are not valid UTF-8 (getBytes replaces them with U+FFFD); verify strict total order.
        // Order: U+E000 (D800) < U+FFFF (F7FF) < U+D800 (F800) < U+1F680 (lead F83D) < U+DC00 (FC00).
        List<String> surrogateSamples = List.of("\uE000", "\uFFFF", "\uD800", rocket, "\uDC00");
        for (int i = 0; i < surrogateSamples.size(); i++) {
            String a = surrogateSamples.get(i);
            for (int j = 0; j < surrogateSamples.size(); j++) {
                String b = surrogateSamples.get(j);
                int expected = Integer.compare(i, j);
                assertEquals(expected, Integer.signum(JsonRuntime.compareUtf8(a, b)),
                    () -> "compareUtf8 surrogate order mismatch for " + a + " vs " + b);
                assertEquals(expected, Integer.signum(JsonRuntime.UTF8_COMPARATOR.compare(a, b)),
                    () -> "UTF8_COMPARATOR surrogate order mismatch for " + a + " vs " + b);
                assertEquals(0, Integer.signum(JsonRuntime.compareUtf8(a, b))
                    + Integer.signum(JsonRuntime.compareUtf8(b, a)));
            }
        }
    }

    @Test
    void tryMatchFieldReturnsExplicitSentinelsForSkipOmittedAndExitConditions() {
        byte[] keyA = "\"a\":".getBytes(StandardCharsets.US_ASCII);
        byte[] keyB = "\"b\":".getBytes(StandardCharsets.US_ASCII);
        byte[] keyLong = "\"veryLongOmittedFieldName\":".getBytes(StandardCharsets.US_ASCII);
        byte[] keyField1 = "\"field1\":".getBytes(StandardCharsets.US_ASCII);
        byte[] keyField2 = "\"field2\":".getBytes(StandardCharsets.US_ASCII);
        byte[] keyEmpty = "\"\":".getBytes(StandardCharsets.US_ASCII);
        byte[] keyBad = "notAKey".getBytes(StandardCharsets.US_ASCII);

        assertEquals(1, JsonSpi.MATCH_VALUE);
        assertEquals(0, JsonSpi.MATCH_NULL);
        assertEquals(-1, JsonSpi.MATCH_MISS);
        assertEquals(-2, JsonSpi.MATCH_EXIT);

        // 1. Skip-omitted mismatch (including longer expected key and shared-prefix same-length keys) + null + end '}'
        String sparse = "{\"b\":2,\"field2\":null,\"\":7}";
        for (JsonReader r : List.of(
            JsonReader.of(sparse.getBytes(StandardCharsets.UTF_8)),
            JsonReader.of(sparse))) {
            // Outside object -> MATCH_EXIT
            assertEquals(JsonSpi.MATCH_EXIT, JsonSpi.tryMatchField(r, keyA));
            r.beginObject();
            assertEquals(JsonSpi.MATCH_MISS, JsonSpi.tryMatchField(r, keyA));
            assertEquals(JsonSpi.MATCH_MISS, JsonSpi.tryMatchField(r, keyLong));
            assertEquals(JsonSpi.MATCH_EXIT, JsonSpi.tryMatchField(r, keyBad));
            assertEquals(JsonSpi.MATCH_VALUE, JsonSpi.tryMatchField(r, keyB));
            // While expecting value -> MATCH_EXIT
            assertEquals(JsonSpi.MATCH_EXIT, JsonSpi.tryMatchField(r, keyA));
            assertEquals(2, r.readInt32());

            // Shared-prefix same-length mismatch ("field1": vs "field2":) -> MATCH_MISS
            assertEquals(JsonSpi.MATCH_MISS, JsonSpi.tryMatchField(r, keyField1));
            // Longer omitted key than remaining input -> still MATCH_MISS so shorter key can match
            assertEquals(JsonSpi.MATCH_MISS, JsonSpi.tryMatchField(r, keyLong));
            assertEquals(JsonSpi.MATCH_NULL, JsonSpi.tryMatchField(r, keyField2));

            // Empty field name "":7 -> MATCH_VALUE
            assertEquals(JsonSpi.MATCH_MISS, JsonSpi.tryMatchField(r, keyA));
            assertEquals(JsonSpi.MATCH_VALUE, JsonSpi.tryMatchField(r, keyEmpty));
            assertEquals(7, r.readInt32());

            // At closing '}' -> MATCH_EXIT
            assertEquals(JsonSpi.MATCH_EXIT, JsonSpi.tryMatchField(r, keyA));
            assertTrue(JsonSpi.tryEndObject(r));
            r.ensureEnd();
        }

        // 2. Empty object '{}' -> MATCH_EXIT
        for (JsonReader r : List.of(JsonReader.of("{}".getBytes(StandardCharsets.UTF_8)), JsonReader.of("{}"))) {
            r.beginObject();
            assertEquals(JsonSpi.MATCH_EXIT, JsonSpi.tryMatchField(r, keyA));
            assertTrue(JsonSpi.tryEndObject(r));
        }

        // 3. Pretty-print whitespace, space after comma, space before colon -> MATCH_EXIT
        for (String pretty : List.of("{\n  \"a\": 1\n}", "{\"a\" :1}", "{\"b\":1, \"a\":2}")) {
            for (JsonReader r : List.of(
                JsonReader.of(pretty.getBytes(StandardCharsets.UTF_8)),
                JsonReader.of(pretty))) {
                r.beginObject();
                if (pretty.startsWith("{\"b\"")) {
                    assertEquals(JsonSpi.MATCH_VALUE, JsonSpi.tryMatchField(r, keyB));
                    assertEquals(1, r.readInt32());
                }
                assertEquals(JsonSpi.MATCH_EXIT, JsonSpi.tryMatchField(r, keyA));
            }
        }

        // 4. Space after colon is accepted when key is compact -> MATCH_VALUE
        for (JsonReader r : List.of(
            JsonReader.of("{\"a\": 42}".getBytes(StandardCharsets.UTF_8)),
            JsonReader.of("{\"a\": 42}"))) {
            r.beginObject();
            assertEquals(JsonSpi.MATCH_VALUE, JsonSpi.tryMatchField(r, keyA));
            assertEquals(42, r.readInt32());
            assertTrue(JsonSpi.tryEndObject(r));
        }

        // 5. Escaped key prefix -> MATCH_EXIT
        for (JsonReader r : List.of(
            JsonReader.of("{\"\\u0061\":1}".getBytes(StandardCharsets.UTF_8)),
            JsonReader.of("{\"\\u0061\":1}"))) {
            r.beginObject();
            assertEquals(JsonSpi.MATCH_EXIT, JsonSpi.tryMatchField(r, keyA));
            assertTrue(r.nextField());
            assertEquals("a", r.fieldName());
            assertEquals(1, r.readInt32());
            r.endObject();
        }

        // 6. Active @type ignore scope -> MATCH_EXIT
        String anyJson = "{\"@type\":\"type.googleapis.com/demo.Msg\",\"a\":1}";
        for (JsonReader r : List.of(
            JsonReader.of(anyJson.getBytes(StandardCharsets.UTF_8)),
            JsonReader.of(anyJson))) {
            int tok = JsonSpi.pushIgnoreAtTypeForNextObject(r);
            r.beginObject();
            assertEquals(JsonSpi.MATCH_EXIT, JsonSpi.tryMatchField(r, keyA));
            assertTrue(r.nextField());
            assertEquals("a", r.fieldName());
            assertEquals(1, r.readInt32());
            r.endObject();
            JsonSpi.popIgnoreAtType(r, tok);
        }

        // 7. Truncated EOF -> MATCH_EXIT
        for (String truncated : List.of("{", "{\"a", "{\"b\":1,")) {
            for (JsonReader r : List.of(
                JsonReader.of(truncated.getBytes(StandardCharsets.UTF_8)),
                JsonReader.of(truncated))) {
                r.beginObject();
                if (truncated.startsWith("{\"b\"")) {
                    assertEquals(JsonSpi.MATCH_VALUE, JsonSpi.tryMatchField(r, keyB));
                    assertEquals(1, r.readInt32());
                }
                assertEquals(JsonSpi.MATCH_EXIT, JsonSpi.tryMatchField(r, keyA));
            }
        }
    }

    @Test
    void newStringWriterExpectUtf16AndHasNonLatin1Sample() {
        assertThrows(IllegalArgumentException.class,
            () -> JsonSpi.newStringWriter(JsonOptions.DEFAULT, -1));
        assertThrows(IllegalArgumentException.class,
            () -> JsonSpi.newStringWriter(JsonOptions.DEFAULT, -1, false));
        assertThrows(IllegalArgumentException.class,
            () -> JsonSpi.newStringWriter(JsonOptions.DEFAULT, -1, true));

        JsonWriter w = JsonSpi.newStringWriter(JsonOptions.DEFAULT, 128, true);
        w.beginObject();
        w.writeFieldName("text");
        w.writeString("中文🚀");
        w.endObject();
        assertEquals("{\"text\":\"中文🚀\"}", w.toJsonString());

        assertFalse(JsonRuntime.hasNonLatin1Sample(""));
        assertFalse(JsonRuntime.hasNonLatin1Sample("pure-ascii-".repeat(30)));
        assertFalse(JsonRuntime.hasNonLatin1Sample("café-résumé-".repeat(30)));
        assertTrue(JsonRuntime.hasNonLatin1Sample("a".repeat(20) + "中文测试" + "b".repeat(20)));
        assertTrue(JsonRuntime.hasNonLatin1Sample("a".repeat(300) + "中"));
    }

    private static void assertNoPublicMethods(Class<?> type, Set<String> forbiddenNames) {
        for (Method method : type.getMethods()) {
            assertFalse(forbiddenNames.contains(method.getName()),
                type.getSimpleName() + " must not expose public method " + method.getName());
        }
    }
}

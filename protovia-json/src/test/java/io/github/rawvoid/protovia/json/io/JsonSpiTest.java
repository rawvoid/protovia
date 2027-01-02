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
            "stringSliceEquals",
            "stringSliceEqualsQuoted",
            "stringSlice",
            "tryBeginAnyAtType",
            "beginOpenedAnyObject",
            "endOpenedAnyObject",
            "mark",
            "rewindTo",
            "pushIgnoreAtTypeForNextObject",
            "popIgnoreAtType",
            "peekUtf8", "peekStr",
            "beginObjectUtf8", "beginObjectStr",
            "endObjectUtf8", "endObjectStr",
            "nextFieldUtf8", "nextFieldStr",
            "beginArrayUtf8", "beginArrayStr",
            "nextElementUtf8", "nextElementStr",
            "endArrayUtf8", "endArrayStr",
            "tryConsumeNullUtf8", "tryConsumeNullStr",
            "tryEndObjectUtf8", "tryEndObjectStr",
            "tryMatchFieldUtf8", "tryMatchFieldStr",
            "tryReadStringSliceUtf8", "tryReadStringSliceStr",
            "readInt32Utf8", "readInt32Str",
            "readUInt32Utf8", "readUInt32Str",
            "readInt64Utf8", "readInt64Str",
            "readUInt64Utf8", "readUInt64Str",
            "readFloatUtf8", "readFloatStr",
            "readDoubleUtf8", "readDoubleStr",
            "readBoolUtf8", "readBoolStr",
            "readStringUtf8", "readStringStr",
            "readBytesUtf8", "readBytesStr",
            "ensureEndUtf8", "ensureEndStr",
            "tryBeginAnyAtTypeUtf8", "tryBeginAnyAtTypeStr",
            "readStringSliceUtf8", "readStringSliceStr",
            "fieldNameUtf8", "fieldNameStr",
            "fieldNameEqualsUtf8", "fieldNameEqualsStr"));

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

        Set<String> removedJsonCodecMethods = Set.of(
            "estimateJsonSize", "estimateJsonCharSize", "estimateNestedJsonSize",
            "readFromUtf8", "readFromStr");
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

    @Test
    void dualArgFieldAndStringSliceMatchBoundaries() {
        byte[] keyFooUtf8 = "\"foo\":".getBytes(StandardCharsets.UTF_8);
        byte[] nameFooUtf8 = "foo".getBytes(StandardCharsets.UTF_8);
        byte[] keyCjkUtf8 = "\"姓名\":".getBytes(StandardCharsets.UTF_8);
        byte[] nameCjkUtf8 = "姓名".getBytes(StandardCharsets.UTF_8);
        byte[] keyQuoteUtf8 = "\"a\\\"b\":".getBytes(StandardCharsets.UTF_8);
        byte[] nameQuoteUtf8 = "a\"b".getBytes(StandardCharsets.UTF_8);
        byte[] keySlashUtf8 = "\"a\\\\b\":".getBytes(StandardCharsets.UTF_8);
        byte[] nameSlashUtf8 = "a\\b".getBytes(StandardCharsets.UTF_8);
        byte[] enumActiveUtf8 = "\"ACTIVE\"".getBytes(StandardCharsets.US_ASCII);
        byte[] enumPausedUtf8 = "\"PAUSED\"".getBytes(StandardCharsets.US_ASCII);

        // 1. Null parameter NPE contracts on all dual-arg SPI methods (both modes, inactive & active).
        for (boolean stringMode : new boolean[]{false, true}) {
            String mode = stringMode ? "string" : "utf8";
            String sample = "{\"foo\":\"ACTIVE\"}";
            JsonReader r = stringMode
                ? JsonReader.of(sample)
                : JsonReader.of(sample.getBytes(StandardCharsets.UTF_8));

            assertThrows(NullPointerException.class, () -> JsonSpi.tryMatchField(null, keyFooUtf8, "\"foo\":"), mode);
            assertThrows(NullPointerException.class, () -> JsonSpi.tryMatchField(r, null, "\"foo\":"), mode);
            assertThrows(NullPointerException.class, () -> JsonSpi.tryMatchField(r, keyFooUtf8, null), mode);

            assertThrows(NullPointerException.class, () -> JsonSpi.fieldNameEquals(null, nameFooUtf8, "foo"), mode);
            assertThrows(NullPointerException.class, () -> JsonSpi.fieldNameEquals(r, null, "foo"), mode);
            assertThrows(NullPointerException.class, () -> JsonSpi.fieldNameEquals(r, nameFooUtf8, null), mode);
            assertThrows(IllegalStateException.class, () -> JsonSpi.fieldNameEquals(r, nameFooUtf8, "foo"), mode);

            assertThrows(NullPointerException.class, () -> JsonSpi.stringSliceEquals(null, enumActiveUtf8, "ACTIVE"), mode);
            assertThrows(NullPointerException.class, () -> JsonSpi.stringSliceEquals(r, null, "ACTIVE"), mode);
            assertThrows(NullPointerException.class, () -> JsonSpi.stringSliceEquals(r, enumActiveUtf8, null), mode);
            assertThrows(IllegalStateException.class, () -> JsonSpi.stringSliceEquals(r, enumActiveUtf8, "ACTIVE"), mode);

            r.beginObject();
            assertTrue(r.nextField(), mode);
            assertThrows(NullPointerException.class, () -> JsonSpi.fieldNameEquals(r, null, "foo"), mode);
            assertThrows(NullPointerException.class, () -> JsonSpi.fieldNameEquals(r, nameFooUtf8, null), mode);
            assertTrue(JsonSpi.fieldNameEquals(r, nameFooUtf8, "foo"), mode);
            assertTrue(JsonSpi.tryReadStringSlice(r), mode);
            assertThrows(NullPointerException.class, () -> JsonSpi.stringSliceEquals(r, null, "ACTIVE"), mode);
            assertThrows(NullPointerException.class, () -> JsonSpi.stringSliceEquals(r, enumActiveUtf8, null), mode);
            assertTrue(JsonSpi.stringSliceEquals(r, enumActiveUtf8, "ACTIVE"), mode);
            assertFalse(JsonSpi.stringSliceEquals(r, new byte[1], "ACTIVE"), mode);
            r.endObject();
            r.ensureEnd();
        }

        // 2. Malformed keyStr (no colon, no quote, length < 3, matching prefix) returns MATCH_EXIT without mutating state.
        List<String> invalidKeyStrs = List.of("", "\"", "\"a", "foo\":", "\"foo\"", "\"foo\"x", "\"ab:", "notAKey");
        for (boolean stringMode : new boolean[]{false, true}) {
            String mode = stringMode ? "string" : "utf8";
            String json = "{\"foo\":42}";
            JsonReader r = stringMode
                ? JsonReader.of(json)
                : JsonReader.of(json.getBytes(StandardCharsets.UTF_8));
            r.beginObject();
            for (String bad : invalidKeyStrs) {
                byte[] badUtf8 = bad.getBytes(StandardCharsets.UTF_8);
                assertEquals(JsonSpi.MATCH_EXIT, JsonSpi.tryMatchField(r, badUtf8, bad),
                    mode + " badKey=" + bad);
            }
            // State machine must remain completely intact at STATE_OBJECT_START.
            assertEquals(JsonSpi.MATCH_VALUE, JsonSpi.tryMatchField(r, keyFooUtf8, "\"foo\":"), mode);
            assertEquals(42, r.readInt32(), mode);
            assertTrue(JsonSpi.tryEndObject(r), mode);
            r.ensureEnd();
        }

        // 3. Space before colon ("foo" : 1, "姓名" : 1) and escaped key ("\u0066oo":1) return MATCH_EXIT then fallback cleanly.
        for (boolean stringMode : new boolean[]{false, true}) {
            String mode = stringMode ? "string" : "utf8";
            for (String json : List.of("{\"foo\" : 1}", "{\"\\u0066oo\":1}")) {
                JsonReader r = stringMode
                    ? JsonReader.of(json)
                    : JsonReader.of(json.getBytes(StandardCharsets.UTF_8));
                r.beginObject();
                assertEquals(JsonSpi.MATCH_EXIT, JsonSpi.tryMatchField(r, keyFooUtf8, "\"foo\":"), mode + " " + json);
                assertTrue(r.nextField(), mode + " " + json);
                assertTrue(JsonSpi.fieldNameEquals(r, nameFooUtf8, "foo"), mode + " " + json);
                assertEquals(1, r.readInt32(), mode + " " + json);
                assertFalse(r.nextField(), mode + " " + json);
                r.endObject();
                r.ensureEnd();
            }

            // Non-ASCII key with space before colon verifies classifyMissStr uses keyStr.length() (5), not keyUtf8.length (9).
            String spacedCjk = "{\"姓名\" : 1}";
            JsonReader cjkReader = stringMode
                ? JsonReader.of(spacedCjk)
                : JsonReader.of(spacedCjk.getBytes(StandardCharsets.UTF_8));
            cjkReader.beginObject();
            assertEquals(JsonSpi.MATCH_EXIT, JsonSpi.tryMatchField(cjkReader, keyCjkUtf8, "\"姓名\":"), mode);
            assertTrue(cjkReader.nextField(), mode);
            assertTrue(JsonSpi.fieldNameEquals(cjkReader, nameCjkUtf8, "姓名"), mode);
            assertEquals(1, cjkReader.readInt32(), mode);
            assertFalse(cjkReader.nextField(), mode);
            cjkReader.endObject();
            cjkReader.ensureEnd();
        }

        // 4. Non-ASCII and escaped quote/backslash keys match directly in both speculative and fallback paths.
        String specialKeysJson = "{\"姓名\":11,\"a\\\"b\":\"q\",\"a\\\\b\":\"bs\"}";
        for (boolean stringMode : new boolean[]{false, true}) {
            String mode = stringMode ? "string" : "utf8";
            JsonReader spec = stringMode
                ? JsonReader.of(specialKeysJson)
                : JsonReader.of(specialKeysJson.getBytes(StandardCharsets.UTF_8));
            spec.beginObject();
            assertEquals(JsonSpi.MATCH_VALUE, JsonSpi.tryMatchField(spec, keyCjkUtf8, "\"姓名\":"), mode);
            assertEquals(11, spec.readInt32(), mode);
            assertEquals(JsonSpi.MATCH_VALUE, JsonSpi.tryMatchField(spec, keyQuoteUtf8, "\"a\\\"b\":"), mode);
            assertEquals("q", spec.readString(), mode);
            assertEquals(JsonSpi.MATCH_VALUE, JsonSpi.tryMatchField(spec, keySlashUtf8, "\"a\\\\b\":"), mode);
            assertEquals("bs", spec.readString(), mode);
            assertTrue(JsonSpi.tryEndObject(spec), mode);
            spec.ensureEnd();

            JsonReader fb = stringMode
                ? JsonReader.of(specialKeysJson)
                : JsonReader.of(specialKeysJson.getBytes(StandardCharsets.UTF_8));
            fb.beginObject();
            assertTrue(fb.nextField(), mode);
            assertTrue(JsonSpi.fieldNameEquals(fb, nameCjkUtf8, "姓名"), mode);
            assertEquals(11, fb.readInt32(), mode);
            assertTrue(fb.nextField(), mode);
            assertTrue(JsonSpi.fieldNameEquals(fb, nameQuoteUtf8, "a\"b"), mode);
            assertEquals("q", fb.readString(), mode);
            assertTrue(fb.nextField(), mode);
            assertTrue(JsonSpi.fieldNameEquals(fb, nameSlashUtf8, "a\\b"), mode);
            assertEquals("bs", fb.readString(), mode);
            assertFalse(fb.nextField(), mode);
            fb.endObject();
            fb.ensureEnd();
        }

        // 5. UTF-16 CJK JSON payload matching Latin-1 field names and enum names (cross-coder String.startsWith).
        String utf16PayloadJson = "{\"note\":\"中文日本語🚀\",\"status\":\"ACTIVE\",\"foo\":7}";
        byte[] keyNoteUtf8 = "\"note\":".getBytes(StandardCharsets.US_ASCII);
        byte[] nameNoteUtf8 = "note".getBytes(StandardCharsets.US_ASCII);
        byte[] keyStatusUtf8 = "\"status\":".getBytes(StandardCharsets.US_ASCII);
        byte[] nameStatusUtf8 = "status".getBytes(StandardCharsets.US_ASCII);
        for (boolean stringMode : new boolean[]{false, true}) {
            String mode = stringMode ? "string" : "utf8";
            // Speculative path
            JsonReader spec = stringMode
                ? JsonReader.of(utf16PayloadJson)
                : JsonReader.of(utf16PayloadJson.getBytes(StandardCharsets.UTF_8));
            spec.beginObject();
            assertEquals(JsonSpi.MATCH_VALUE, JsonSpi.tryMatchField(spec, keyNoteUtf8, "\"note\":"), mode);
            assertEquals("中文日本語🚀", spec.readString(), mode);
            assertEquals(JsonSpi.MATCH_VALUE, JsonSpi.tryMatchField(spec, keyStatusUtf8, "\"status\":"), mode);
            assertTrue(JsonSpi.tryReadStringSlice(spec), mode);
            assertTrue(JsonSpi.stringSliceEquals(spec, enumActiveUtf8, "ACTIVE"), mode);
            assertFalse(JsonSpi.stringSliceEquals(spec, enumPausedUtf8, "PAUSED"), mode);
            assertFalse(JsonSpi.stringSliceEquals(spec, "\"ACT\"".getBytes(StandardCharsets.US_ASCII), "ACT"), mode);
            assertFalse(JsonSpi.stringSliceEquals(spec, "\"ACTIVES\"".getBytes(StandardCharsets.US_ASCII), "ACTIVES"), mode);
            assertEquals(JsonSpi.MATCH_VALUE, JsonSpi.tryMatchField(spec, keyFooUtf8, "\"foo\":"), mode);
            assertEquals(7, spec.readInt32(), mode);
            assertTrue(JsonSpi.tryEndObject(spec), mode);
            spec.ensureEnd();

            // Fallback fieldNameEquals + stringSliceEquals path
            JsonReader fb = stringMode
                ? JsonReader.of(utf16PayloadJson)
                : JsonReader.of(utf16PayloadJson.getBytes(StandardCharsets.UTF_8));
            fb.beginObject();
            assertTrue(fb.nextField(), mode);
            assertTrue(JsonSpi.fieldNameEquals(fb, nameNoteUtf8, "note"), mode);
            assertFalse(JsonSpi.fieldNameEquals(fb, "not".getBytes(StandardCharsets.US_ASCII), "not"), mode);
            assertFalse(JsonSpi.fieldNameEquals(fb, "notes".getBytes(StandardCharsets.US_ASCII), "notes"), mode);
            assertEquals("中文日本語🚀", fb.readString(), mode);
            assertTrue(fb.nextField(), mode);
            assertTrue(JsonSpi.fieldNameEquals(fb, nameStatusUtf8, "status"), mode);
            assertTrue(JsonSpi.tryReadStringSlice(fb), mode);
            assertTrue(JsonSpi.stringSliceEquals(fb, enumActiveUtf8, "ACTIVE"), mode);
            assertFalse(JsonSpi.stringSliceEquals(fb, enumPausedUtf8, "PAUSED"), mode);
            assertTrue(fb.nextField(), mode);
            assertTrue(JsonSpi.fieldNameEquals(fb, nameFooUtf8, "foo"), mode);
            assertEquals(7, fb.readInt32(), mode);
            assertFalse(fb.nextField(), mode);
            fb.endObject();
            fb.ensureEnd();
        }
    }

    @Test
    void modeSpecializedReaderSpiSymmetryAndBoundaries() {
        String fullJson = "{\"i32\":-42,\"u32\":4294967295,\"i64\":\"-9223372036854775808\","
            + "\"u64\":\"18446744073709551615\",\"f\":1.5,\"d\":-2.25,\"b\":true,"
            + "\"s\":\"hello-中文\",\"bin\":\"AQID\",\"arr\":[10,20],\"nul\":null,\"e\":\"ACTIVE\"}";
        byte[] fullUtf8 = fullJson.getBytes(StandardCharsets.UTF_8);

        byte[] keyI32 = "\"i32\":".getBytes(StandardCharsets.US_ASCII);
        byte[] keySkip = "\"omitted\":".getBytes(StandardCharsets.US_ASCII);
        byte[] keyU32 = "\"u32\":".getBytes(StandardCharsets.US_ASCII);
        byte[] keyBad = "bad".getBytes(StandardCharsets.US_ASCII);
        byte[] enumActive = "\"ACTIVE\"".getBytes(StandardCharsets.US_ASCII);

        // Interleave UTF-8 and String single-mode SPI sequences across multiple iterations.
        for (int iter = 0; iter < 4; iter++) {
            JsonReader ur = JsonReader.of(fullUtf8);
            assertTrue(JsonSpi.isUtf8(ur));
            assertEquals(JsonToken.BEGIN_OBJECT, JsonSpi.peekUtf8(ur));
            JsonSpi.beginObjectUtf8(ur);
            assertEquals(JsonSpi.MATCH_MISS, JsonSpi.tryMatchFieldUtf8(ur, keySkip));
            assertEquals(JsonSpi.MATCH_EXIT, JsonSpi.tryMatchFieldUtf8(ur, keyBad));
            assertEquals(JsonSpi.MATCH_VALUE, JsonSpi.tryMatchFieldUtf8(ur, keyI32));
            assertEquals(-42, JsonSpi.readInt32Utf8(ur));
            assertEquals(JsonSpi.MATCH_VALUE, JsonSpi.tryMatchFieldUtf8(ur, keyU32));
            assertEquals(-1, JsonSpi.readUInt32Utf8(ur));
            assertTrue(JsonSpi.nextFieldUtf8(ur));
            assertEquals("i64", ur.fieldName());
            assertEquals(Long.MIN_VALUE, JsonSpi.readInt64Utf8(ur));
            assertTrue(JsonSpi.nextFieldUtf8(ur));
            assertEquals(-1L, JsonSpi.readUInt64Utf8(ur));
            assertTrue(JsonSpi.nextFieldUtf8(ur));
            assertEquals(1.5f, JsonSpi.readFloatUtf8(ur));
            assertTrue(JsonSpi.nextFieldUtf8(ur));
            assertEquals(-2.25d, JsonSpi.readDoubleUtf8(ur));
            assertTrue(JsonSpi.nextFieldUtf8(ur));
            assertTrue(JsonSpi.readBoolUtf8(ur));
            assertTrue(JsonSpi.nextFieldUtf8(ur));
            assertEquals("hello-中文", JsonSpi.readStringUtf8(ur));
            assertTrue(JsonSpi.nextFieldUtf8(ur));
            assertArrayEquals(new byte[]{1, 2, 3}, JsonSpi.readBytesUtf8(ur));
            assertTrue(JsonSpi.nextFieldUtf8(ur));
            JsonSpi.beginArrayUtf8(ur);
            assertTrue(JsonSpi.nextElementUtf8(ur));
            assertEquals(10, JsonSpi.readInt32Utf8(ur));
            assertTrue(JsonSpi.nextElementUtf8(ur));
            assertEquals(20, JsonSpi.readInt32Utf8(ur));
            assertFalse(JsonSpi.nextElementUtf8(ur));
            JsonSpi.endArrayUtf8(ur);
            assertTrue(JsonSpi.nextFieldUtf8(ur));
            assertTrue(JsonSpi.tryConsumeNullUtf8(ur));
            assertTrue(JsonSpi.nextFieldUtf8(ur));
            assertFalse(JsonSpi.tryConsumeNullUtf8(ur));
            assertTrue(JsonSpi.tryReadStringSliceUtf8(ur));
            assertTrue(JsonSpi.stringSliceEqualsQuoted(ur, enumActive));
            assertTrue(JsonSpi.tryEndObjectUtf8(ur));
            assertFalse(JsonSpi.tryEndObjectUtf8(ur));
            JsonSpi.ensureEndUtf8(ur);

            JsonReader sr = JsonReader.of(fullJson);
            assertFalse(JsonSpi.isUtf8(sr));
            assertEquals(JsonToken.BEGIN_OBJECT, JsonSpi.peekStr(sr));
            JsonSpi.beginObjectStr(sr);
            assertEquals(JsonSpi.MATCH_MISS, JsonSpi.tryMatchFieldStr(sr, "\"omitted\":"));
            assertEquals(JsonSpi.MATCH_EXIT, JsonSpi.tryMatchFieldStr(sr, "bad"));
            assertEquals(JsonSpi.MATCH_VALUE, JsonSpi.tryMatchFieldStr(sr, "\"i32\":"));
            assertEquals(-42, JsonSpi.readInt32Str(sr));
            assertEquals(JsonSpi.MATCH_VALUE, JsonSpi.tryMatchFieldStr(sr, "\"u32\":"));
            assertEquals(-1, JsonSpi.readUInt32Str(sr));
            assertTrue(JsonSpi.nextFieldStr(sr));
            assertEquals("i64", sr.fieldName());
            assertEquals(Long.MIN_VALUE, JsonSpi.readInt64Str(sr));
            assertTrue(JsonSpi.nextFieldStr(sr));
            assertEquals(-1L, JsonSpi.readUInt64Str(sr));
            assertTrue(JsonSpi.nextFieldStr(sr));
            assertEquals(1.5f, JsonSpi.readFloatStr(sr));
            assertTrue(JsonSpi.nextFieldStr(sr));
            assertEquals(-2.25d, JsonSpi.readDoubleStr(sr));
            assertTrue(JsonSpi.nextFieldStr(sr));
            assertTrue(JsonSpi.readBoolStr(sr));
            assertTrue(JsonSpi.nextFieldStr(sr));
            assertEquals("hello-中文", JsonSpi.readStringStr(sr));
            assertTrue(JsonSpi.nextFieldStr(sr));
            assertArrayEquals(new byte[]{1, 2, 3}, JsonSpi.readBytesStr(sr));
            assertTrue(JsonSpi.nextFieldStr(sr));
            JsonSpi.beginArrayStr(sr);
            assertTrue(JsonSpi.nextElementStr(sr));
            assertEquals(10, JsonSpi.readInt32Str(sr));
            assertTrue(JsonSpi.nextElementStr(sr));
            assertEquals(20, JsonSpi.readInt32Str(sr));
            assertFalse(JsonSpi.nextElementStr(sr));
            JsonSpi.endArrayStr(sr);
            assertTrue(JsonSpi.nextFieldStr(sr));
            assertTrue(JsonSpi.tryConsumeNullStr(sr));
            assertTrue(JsonSpi.nextFieldStr(sr));
            assertFalse(JsonSpi.tryConsumeNullStr(sr));
            assertTrue(JsonSpi.tryReadStringSliceStr(sr));
            assertTrue(JsonSpi.stringSliceEquals(sr, enumActive, "ACTIVE"));
            assertTrue(JsonSpi.tryEndObjectStr(sr));
            assertFalse(JsonSpi.tryEndObjectStr(sr));
            JsonSpi.ensureEndStr(sr);
        }

        // Single-mode endObject + readStringSliceUtf8/Str (plain ASCII, escaped unicode, non-ASCII)
        for (String raw : List.of("\"2026-03-04T05:06:07Z\"", "\"\\u0032026-03-04T05:06:07Z\"", "\"caf\\u00e9-中\"")) {
            String expected = raw.contains("caf") ? "café-中" : "2026-03-04T05:06:07Z";
            JsonReader ur = JsonReader.of(raw.getBytes(StandardCharsets.UTF_8));
            String uOut = JsonSpi.readStringSliceUtf8(ur,
                (b, s, e) -> new String(b, s, e - s, StandardCharsets.UTF_8));
            assertEquals(expected, uOut);
            JsonSpi.ensureEndUtf8(ur);

            JsonReader sr = JsonReader.of(raw);
            String sOut = JsonSpi.readStringSliceStr(sr, String::substring);
            assertEquals(expected, sOut);
            JsonSpi.ensureEndStr(sr);
        }

        // Single-mode tryBeginAnyAtType + peek{Utf8,Str} during STATE_OBJECT_PENDING_ANY
        String anyJson = "{\"@type\":\"type.googleapis.com/demo.Item\",\"x\":7}";
        JsonReader ua = JsonReader.of(anyJson.getBytes(StandardCharsets.UTF_8));
        assertEquals("type.googleapis.com/demo.Item", JsonSpi.tryBeginAnyAtTypeUtf8(ua));
        int uTok = JsonSpi.beginOpenedAnyObject(ua);
        assertEquals(JsonToken.BEGIN_OBJECT, JsonSpi.peekUtf8(ua));
        assertFalse(JsonSpi.tryConsumeNullUtf8(ua));
        JsonSpi.beginObjectUtf8(ua);
        assertTrue(JsonSpi.nextFieldUtf8(ua));
        assertEquals(7, JsonSpi.readInt32Utf8(ua));
        assertFalse(JsonSpi.nextFieldUtf8(ua));
        JsonSpi.endObjectUtf8(ua);
        JsonSpi.endOpenedAnyObject(ua, uTok, true);
        JsonSpi.ensureEndUtf8(ua);

        JsonReader sa = JsonReader.of(anyJson);
        assertEquals("type.googleapis.com/demo.Item", JsonSpi.tryBeginAnyAtTypeStr(sa));
        int sTok = JsonSpi.beginOpenedAnyObject(sa);
        assertEquals(JsonToken.BEGIN_OBJECT, JsonSpi.peekStr(sa));
        assertFalse(JsonSpi.tryConsumeNullStr(sa));
        JsonSpi.beginObjectStr(sa);
        assertTrue(JsonSpi.nextFieldStr(sa));
        assertEquals(7, JsonSpi.readInt32Str(sa));
        assertFalse(JsonSpi.nextFieldStr(sa));
        JsonSpi.endObjectStr(sa);
        JsonSpi.endOpenedAnyObject(sa, sTok, true);
        JsonSpi.ensureEndStr(sa);

        // Empty {} and non-@type-first Any single-mode checks
        assertEquals("", JsonSpi.tryBeginAnyAtTypeUtf8(JsonReader.of("{}".getBytes(StandardCharsets.UTF_8))));
        assertEquals("", JsonSpi.tryBeginAnyAtTypeStr(JsonReader.of("{}")));
        assertEquals(null, JsonSpi.tryBeginAnyAtTypeUtf8(JsonReader.of("{\"x\":1}".getBytes(StandardCharsets.UTF_8))));
        assertEquals(null, JsonSpi.tryBeginAnyAtTypeStr(JsonReader.of("{\"x\":1}")));
    }

    @Test
    void fieldNameAndFieldNameEqualsSingleModeSymmetryAndCharScratchGrowth() {
        String objJson = "{\"\":0,\"alpha\":1,\"\\u0061lpha\":2,\"姓名🚀\":3,"
            + "\"\\u59d3\\u540d\":4,\"a\\\"b\":5,\"a\\\\b\":6}";
        byte[] objUtf8 = objJson.getBytes(StandardCharsets.UTF_8);

        String[] expectedNames = {"", "alpha", "alpha", "姓名🚀", "姓名", "a\"b", "a\\b"};
        byte[][] expectedUtf8s = new byte[expectedNames.length][];
        for (int i = 0; i < expectedNames.length; i++) {
            expectedUtf8s[i] = expectedNames[i].getBytes(StandardCharsets.UTF_8);
        }
        byte[] wrongUtf8 = "other".getBytes(StandardCharsets.UTF_8);

        // Inactive field throws IllegalStateException in both single-mode SPIs.
        JsonReader idleUtf8 = JsonReader.of(objUtf8);
        JsonReader idleStr = JsonReader.of(objJson);
        assertThrows(IllegalStateException.class, () -> JsonSpi.fieldNameUtf8(idleUtf8));
        assertThrows(IllegalStateException.class, () -> JsonSpi.fieldNameStr(idleStr));
        assertThrows(IllegalStateException.class, () -> JsonSpi.fieldNameEqualsUtf8(idleUtf8, wrongUtf8));
        assertThrows(IllegalStateException.class, () -> JsonSpi.fieldNameEqualsStr(idleStr, wrongUtf8, "other"));

        for (int iter = 0; iter < 4; iter++) {
            JsonReader ur = JsonReader.of(objUtf8);
            JsonSpi.beginObjectUtf8(ur);
            for (int i = 0; i < expectedNames.length; i++) {
                assertTrue(JsonSpi.nextFieldUtf8(ur));
                assertEquals(expectedNames[i], JsonSpi.fieldNameUtf8(ur));
                assertTrue(JsonSpi.fieldNameEqualsUtf8(ur, expectedUtf8s[i]));
                assertFalse(JsonSpi.fieldNameEqualsUtf8(ur, wrongUtf8));
                assertEquals(i, JsonSpi.readInt32Utf8(ur));
            }
            assertFalse(JsonSpi.nextFieldUtf8(ur));
            JsonSpi.endObjectUtf8(ur);
            JsonSpi.ensureEndUtf8(ur);

            JsonReader sr = JsonReader.of(objJson);
            JsonSpi.beginObjectStr(sr);
            for (int i = 0; i < expectedNames.length; i++) {
                assertTrue(JsonSpi.nextFieldStr(sr));
                assertEquals(expectedNames[i], JsonSpi.fieldNameStr(sr));
                assertTrue(JsonSpi.fieldNameEqualsStr(sr, expectedUtf8s[i], expectedNames[i]));
                assertFalse(JsonSpi.fieldNameEqualsStr(sr, wrongUtf8, "other"));
                assertEquals(i, JsonSpi.readInt32Str(sr));
            }
            assertFalse(JsonSpi.nextFieldStr(sr));
            JsonSpi.endObjectStr(sr);
            JsonSpi.ensureEndStr(sr);
        }

        // Exercise charScratch fresh init + multi-step growCharScratch across both UTF-8 and String modes.
        String longExpected = "a".repeat(80) + "\n\"\\" + "中文🚀".repeat(40) + "\t" + "z".repeat(200);
        String longJson = "\"" + "a".repeat(80) + "\\n\\\"\\\\" + "中文🚀".repeat(40) + "\\t" + "z".repeat(200) + "\"";
        byte[] longUtf8 = longJson.getBytes(StandardCharsets.UTF_8);
        for (int iter = 0; iter < 4; iter++) {
            JsonReader ur = JsonReader.of(longUtf8);
            assertEquals(longExpected, JsonSpi.readStringUtf8(ur));
            JsonSpi.ensureEndUtf8(ur);

            JsonReader sr = JsonReader.of(longJson);
            assertEquals(longExpected, JsonSpi.readStringStr(sr));
            JsonSpi.ensureEndStr(sr);
        }
    }

    private static void assertNoPublicMethods(Class<?> type, Set<String> forbiddenNames) {
        for (Method method : type.getMethods()) {
            assertFalse(forbiddenNames.contains(method.getName()),
                type.getSimpleName() + " must not expose public method " + method.getName());
        }
    }
}

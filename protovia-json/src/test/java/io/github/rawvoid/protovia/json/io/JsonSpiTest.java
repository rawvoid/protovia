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
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
        assertEquals(JsonReader.hashFieldName("ACTIVE"), JsonSpi.stringSliceHash(reader));
        assertTrue(JsonSpi.stringSliceEqualsQuoted(reader, valEnum));
        assertEquals("ACTIVE", JsonSpi.stringSlice(reader));
        assertTrue(JsonSpi.tryEndObject(reader));
        assertFalse(JsonSpi.tryEndObject(reader));
    }

    @Test
    void jsonApiAndSpiEncapsulationBoundaries() {
        assertNoPublicMethods(JsonReader.class, Set.of(
            "tryMatchField",
            "tryEndObject",
            "tryReadStringSlice",
            "stringSliceHash",
            "stringSliceEqualsQuoted",
            "stringSlice",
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
            "endAnyObject"));

        Set<String> removedJsonCodecMethods = Set.of("estimateJsonSize", "estimateNestedJsonSize");
        for (Method method : JsonCodec.class.getDeclaredMethods()) {
            assertFalse(removedJsonCodecMethods.contains(method.getName()),
                "JsonCodec must not declare " + method.getName());
        }
    }

    @Test
    void asciiUtf8AndCompareUtf8MatchStandardEncodings() {
        assertArrayEquals(
            new byte[]{'"', 'n', 'a', 'm', 'e', '"', ':'},
            JsonSpi.ascii("\"name\":"));
        assertArrayEquals(new byte[0], JsonSpi.ascii(""));
        assertArrayEquals(
            new byte[]{'c', 'a', 'f', (byte) 0xC3, (byte) 0xA9},
            JsonSpi.utf8("café"));
        assertArrayEquals(
            new byte[]{(byte) 0xEE, (byte) 0x80, (byte) 0x80},
            JsonSpi.utf8("\uE000"));
        assertArrayEquals(
            new byte[]{(byte) 0xF0, (byte) 0x9F, (byte) 0x9A, (byte) 0x80},
            JsonSpi.utf8("\uD83D\uDE80"));
        assertArrayEquals(
            "\"中文😀\":".getBytes(StandardCharsets.UTF_8),
            JsonSpi.utf8("\"中文😀\":"));

        // UTF-16 order reverses U+E000 (0xE000) vs supplementary U+1F680 (lead 0xD83D);
        // UTF-8 unsigned bytes are EE 80 80 < F0 9F 9A 80.
        String pua = "\uE000";
        String rocket = "\uD83D\uDE80";
        assertTrue(pua.compareTo(rocket) > 0, "sanity: UTF-16 order must be reversed");
        assertTrue(JsonSpi.compareUtf8(pua, rocket) < 0);
        assertTrue(JsonSpi.compareUtf8(rocket, pua) > 0);
        assertTrue(JsonSpi.UTF8_COMPARATOR.compare(pua, rocket) < 0);
        assertTrue(JsonSpi.UTF8_COMPARATOR.compare(rocket, pua) > 0);

        // Identical strings and prefix-length ties.
        for (String s : List.of("", "hello", pua, rocket)) {
            assertEquals(0, JsonSpi.compareUtf8(s, s));
            assertEquals(0, JsonSpi.UTF8_COMPARATOR.compare(s, s));
        }
        assertTrue(JsonSpi.compareUtf8("", "a") < 0);
        assertTrue(JsonSpi.compareUtf8("a", "") > 0);
        assertTrue(JsonSpi.compareUtf8("abc", "abcd") < 0);
        assertTrue(JsonSpi.compareUtf8("abcd", "abc") > 0);
        assertTrue(JsonSpi.UTF8_COMPARATOR.compare(pua, pua + rocket) < 0);
        assertTrue(JsonSpi.UTF8_COMPARATOR.compare(pua + rocket, pua) > 0);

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
                assertEquals(expectedSign, Integer.signum(JsonSpi.compareUtf8(a, b)),
                    () -> "compareUtf8 mismatch for " + a + " vs " + b);
                assertEquals(expectedSign, Integer.signum(JsonSpi.UTF8_COMPARATOR.compare(a, b)),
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
                assertEquals(expected, Integer.signum(JsonSpi.compareUtf8(a, b)),
                    () -> "compareUtf8 surrogate order mismatch for " + a + " vs " + b);
                assertEquals(expected, Integer.signum(JsonSpi.UTF8_COMPARATOR.compare(a, b)),
                    () -> "UTF8_COMPARATOR surrogate order mismatch for " + a + " vs " + b);
                assertEquals(0, Integer.signum(JsonSpi.compareUtf8(a, b))
                    + Integer.signum(JsonSpi.compareUtf8(b, a)));
            }
        }
    }

    private static void assertNoPublicMethods(Class<?> type, Set<String> forbiddenNames) {
        for (Method method : type.getMethods()) {
            assertFalse(forbiddenNames.contains(method.getName()),
                type.getSimpleName() + " must not expose public method " + method.getName());
        }
    }
}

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
import java.util.Set;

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

    private static void assertNoPublicMethods(Class<?> type, Set<String> forbiddenNames) {
        for (Method method : type.getMethods()) {
            assertFalse(forbiddenNames.contains(method.getName()),
                type.getSimpleName() + " must not expose public method " + method.getName());
        }
    }
}

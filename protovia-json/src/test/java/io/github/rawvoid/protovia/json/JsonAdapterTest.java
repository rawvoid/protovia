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

package io.github.rawvoid.protovia.json;

import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.json.io.JsonReader;
import io.github.rawvoid.protovia.json.io.JsonWriter;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link JsonAdapter} and {@link JsonStringAdapter}.
 *
 * @author Rawvoid
 */
class JsonAdapterTest {

    private static final JsonStringAdapter<String> IDENTITY_STRING_ADAPTER = new JsonStringAdapter<>() {
        @Override
        public String toJsonString(String value) {
            return value;
        }

        @Override
        public String fromJsonString(String value) {
            return value;
        }
    };

    @Test
    void stringAdapterDefaultRoundTripWithEscapesAndUnicode() {
        String[] samples = {
            "",
            "plain-ascii-123",
            "quote\"backslash\\newline\ntab\tcr\rbs\bff\fctrl\u0007",
            "café-naïve",
            "你好世界-こんにちは",
            "emoji-😀-end"
        };
        for (String sample : samples) {
            JsonWriter writer = JsonWriter.of();
            IDENTITY_STRING_ADAPTER.writeTo(writer, sample);
            String json = writer.toJsonString();
            String decoded = IDENTITY_STRING_ADAPTER.readFrom(JsonReader.of(json));
            assertEquals(sample, decoded);
        }
    }

    @Test
    void stringAdapterRejectsNullArguments() {
        JsonWriter writer = JsonWriter.of();
        assertThrows(NullPointerException.class, () -> IDENTITY_STRING_ADAPTER.writeTo(null, "value"));
        assertThrows(NullPointerException.class, () -> IDENTITY_STRING_ADAPTER.writeTo(writer, null));
        assertThrows(NullPointerException.class, () -> IDENTITY_STRING_ADAPTER.readFrom(null));
    }

    @Test
    void stringAdapterThrowsEncodeErrorWhenToJsonStringReturnsNull() {
        JsonStringAdapter<String> returningNull = new JsonStringAdapter<>() {
            @Override
            public String toJsonString(String value) {
                return null;
            }

            @Override
            public String fromJsonString(String value) {
                return value;
            }
        };
        JsonWriter writer = JsonWriter.of();
        ProtoException ex = assertThrows(ProtoException.class, () -> returningNull.writeTo(writer, "x"));
        assertEquals(ProtoException.Kind.ENCODE_ERROR, ex.kind());
    }

    @Test
    void stringAdapterThrowsWireFormatWhenFromJsonStringReturnsNull() {
        JsonStringAdapter<String> returningNull = new JsonStringAdapter<>() {
            @Override
            public String toJsonString(String value) {
                return value;
            }

            @Override
            public String fromJsonString(String value) {
                return null;
            }
        };
        ProtoException ex = assertThrows(
            ProtoException.class,
            () -> returningNull.readFrom(JsonReader.of("\"hello\"")));
        assertEquals(ProtoException.Kind.DECODE_ERROR, ex.kind());
    }

    @Test
    void stringAdapterRejectsNonStringJsonTokens() {
        String[] invalidTokens = {"123", "true", "false", "null", "{}", "[]"};
        for (String token : invalidTokens) {
            ProtoException ex = assertThrows(
                ProtoException.class,
                () -> IDENTITY_STRING_ADAPTER.readFrom(JsonReader.of(token)),
                "expected WIRE_FORMAT for token " + token);
            assertEquals(ProtoException.Kind.DECODE_ERROR, ex.kind(), token);
        }
    }

    @Test
    void stringAdapterSubclassCanOverrideWriteToDirectly() {
        AtomicBoolean toJsonStringCalled = new AtomicBoolean(false);
        JsonStringAdapter<Integer> customWrite = new JsonStringAdapter<>() {
            @Override
            public String toJsonString(Integer value) {
                toJsonStringCalled.set(true);
                return Integer.toString(value);
            }

            @Override
            public Integer fromJsonString(String value) {
                return Integer.parseInt(value);
            }

            @Override
            public void writeTo(JsonWriter writer, Integer value) {
                writer.writeInt32(value);
            }
        };

        JsonWriter writer = JsonWriter.of();
        customWrite.writeTo(writer, 42);
        assertEquals("42", writer.toJsonString());
        assertFalse(toJsonStringCalled.get());
        assertEquals(42, customWrite.readFrom(JsonReader.of("\"42\"")));
    }

    @Test
    void customJsonAdapterWritesAndReadsObjectValue() {
        record Point(int x, int y) {}

        JsonAdapter<Point> pointAdapter = new JsonAdapter<>() {
            @Override
            public void writeTo(JsonWriter writer, Point value) {
                writer.beginObject();
                writer.writeFieldName("x");
                writer.writeInt32(value.x());
                writer.writeFieldName("y");
                writer.writeInt32(value.y());
                writer.endObject();
            }

            @Override
            public Point readFrom(JsonReader reader) {
                int x = 0;
                int y = 0;
                reader.beginObject();
                while (reader.nextField()) {
                    switch (reader.fieldName()) {
                        case "x" -> x = reader.readInt32();
                        case "y" -> y = reader.readInt32();
                        default -> throw ProtoException.decodeError("unexpected field: " + reader.fieldName());
                    }
                }
                reader.endObject();
                return new Point(x, y);
            }
        };

        Point input = new Point(-7, 19);
        JsonWriter writer = JsonWriter.of();
        pointAdapter.writeTo(writer, input);
        String json = writer.toJsonString();
        assertEquals("{\"x\":-7,\"y\":19}", json);

        JsonReader reader = JsonReader.of(json);
        Point output = pointAdapter.readFrom(reader);
        reader.ensureEnd();
        assertEquals(input, output);
    }
}

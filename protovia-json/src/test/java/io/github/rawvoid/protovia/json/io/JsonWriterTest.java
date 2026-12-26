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
import io.github.rawvoid.protovia.json.JsonOptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for pretty printing, raw writers, limits, Any SPI, and protocol
 * misuse guards in {@link JsonWriter}.
 *
 * @author Rawvoid
 */
class JsonWriterTest {

    // ---- 1. Pretty print & raw writers ----

    @Test
    void prettyPrintFormattingAndRawWriters() throws IOException {
        JsonOptions pretty = JsonOptions.builder().prettyPrint(true).build();
        JsonWriter w = JsonWriter.of(pretty);
        w.beginObject();
        w.writeRawFieldName(utf8("\"raw\":"));
        w.beginObject();
        w.writeFieldName("nested");
        w.beginArray();
        w.writeInt32(1);
        w.writeRawQuotedAscii(utf8("\"ENUM_A\""));
        w.beginObject();
        w.endObject();
        w.beginArray();
        w.endArray();
        w.endArray();
        w.endObject();
        w.writeFieldName("emptyObj");
        w.beginObject();
        w.endObject();
        w.writeFieldNameInt32(-7);
        w.writeInt32(1);
        w.writeFieldNameUInt32(-1);
        w.writeInt32(2);
        w.writeFieldNameInt64(Long.MIN_VALUE);
        w.writeInt32(3);
        w.writeFieldNameUInt64(-1L);
        w.writeInt32(4);
        w.writeFieldNameBool(true);
        w.writeBool(false);
        w.endObject();

        String expected = """
            {
              "raw": {
                "nested": [
                  1,
                  "ENUM_A",
                  {},
                  []
                ]
              },
              "emptyObj": {},
              "-7": 1,
              "4294967295": 2,
              "-9223372036854775808": 3,
              "18446744073709551615": 4,
              "true": false
            }""";
        assertEquals(expected, w.toJsonString());
        assertEquals(utf8(expected).length, w.size());
        assertSame(pretty, w.options());
        assertEquals(0, w.depth());

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        w.writeTo(baos);
        assertArrayEquals(utf8(expected), baos.toByteArray());

        // Compact mode with the same raw/typed field name writers.
        JsonWriter compact = JsonWriter.of();
        compact.beginObject();
        compact.writeRawFieldName(utf8("\"raw\":"));
        compact.writeRawQuotedAscii(utf8("\"OK\""));
        compact.writeFieldNameInt32(-7);
        compact.writeInt32(1);
        compact.writeFieldNameUInt32(-1);
        compact.writeInt32(2);
        compact.writeFieldNameInt64(Long.MIN_VALUE);
        compact.writeInt32(3);
        compact.writeFieldNameUInt64(-1L);
        compact.writeInt32(4);
        compact.writeFieldNameBool(false);
        compact.writeBool(true);
        compact.endObject();
        assertEquals(
            "{\"raw\":\"OK\",\"-7\":1,\"4294967295\":2,\"-9223372036854775808\":3,\"18446744073709551615\":4,\"false\":true}",
            compact.toJsonString());

        // Pretty-print empty root object and array remain compact {} / [].
        JsonWriter emptyPrettyObj = JsonWriter.of(pretty);
        emptyPrettyObj.beginObject();
        emptyPrettyObj.endObject();
        assertEquals("{}", emptyPrettyObj.toJsonString());

        JsonWriter emptyPrettyArr = JsonWriter.of(pretty);
        emptyPrettyArr.beginArray();
        emptyPrettyArr.endArray();
        assertEquals("[]", emptyPrettyArr.toJsonString());
    }

    // ---- 2. Limits & security ----

    @Test
    void maxMessageSizeEnforced() {
        JsonOptions limit5 = JsonOptions.builder().limits(5, 10).build();

        // Exact fit on JsonWriter succeeds ("abc" -> 5 bytes).
        JsonWriter wOk = JsonWriter.of(limit5);
        wOk.writeString("abc");
        assertEquals("\"abc\"", wOk.toJsonString());

        // +1 byte fails with LIMIT_EXCEEDED.
        assertLimitExceeded(() -> JsonWriter.of(limit5).writeString("abcd"));
        // Escape expansion fails ("\"\\n\"" is 4 bytes, "\"\\n\\n\"" is 6 bytes > 5).
        JsonWriter wEsc = JsonWriter.of(limit5);
        wEsc.writeString("\n");
        assertEquals("\"\\n\"", wEsc.toJsonString());
        assertLimitExceeded(() -> JsonWriter.of(limit5).writeString("\n\n"));
        // UTF-8 expansion fails ("\"中\"" is 5 bytes, "\"中a\"" is 6 bytes > 5).
        JsonWriter wUtf8 = JsonWriter.of(limit5);
        wUtf8.writeString("中");
        assertEquals("\"中\"", wUtf8.toJsonString());
        assertLimitExceeded(() -> JsonWriter.of(limit5).writeString("中a"));

        // Base64 size limit guard (6 bytes -> 8 b64 + 2 quotes = 10; 7 bytes -> 12 + 2 = 14).
        JsonOptions limit10 = JsonOptions.builder().limits(10, 10).build();
        JsonWriter wB64 = JsonWriter.of(limit10);
        wB64.writeBytes(new byte[6]);
        assertEquals(10, wB64.size());
        assertLimitExceeded(() -> JsonWriter.of(limit10).writeBytes(new byte[7]));

        ByteBuffer direct7 = ByteBuffer.allocateDirect(7);
        assertLimitExceeded(() -> JsonWriter.of(limit10).writeBytes(direct7));
        assertEquals(0, direct7.position());
        assertEquals(7, direct7.limit());
    }

    @Test
    void maxDepthEnforced() {
        JsonOptions depth3 = JsonOptions.builder().limits(1024, 3).build();

        JsonWriter wOk = JsonWriter.of(depth3);
        wOk.beginArray();
        wOk.beginObject();
        wOk.writeFieldName("a");
        wOk.beginArray();
        wOk.endArray();
        wOk.endObject();
        wOk.endArray();
        assertEquals("[{\"a\":[]}]", wOk.toJsonString());

        assertLimitExceeded(() -> {
            JsonWriter w = JsonWriter.of(depth3);
            w.beginArray();
            w.beginArray();
            w.beginArray();
            w.beginArray();
        });
    }

    @Test
    void maxDepthIntegerMaxValueDoesNotOom() {
        ProtoLimits limits = ProtoLimits.of(1024, Integer.MAX_VALUE);
        JsonOptions opts = JsonOptions.builder().limits(limits).build();

        JsonWriter w = JsonWriter.of(opts);
        w.beginObject();
        w.writeFieldName("a");
        w.writeInt32(42);
        w.endObject();
        assertEquals("{\"a\":42}", w.toJsonString());
    }

    // ---- 3. Any SPI & protocol guards ----

    @Test
    void anyObjectSpi() {
        // Empty delegate compact.
        JsonWriter w1 = JsonWriter.of();
        w1.beginAnyObject("type.googleapis.com/Empty");
        w1.beginObject();
        w1.endObject();
        w1.endAnyObject();
        assertEquals("{\"@type\":\"type.googleapis.com/Empty\"}", w1.toJsonString());

        // Non-empty delegate compact.
        JsonWriter w2 = JsonWriter.of();
        w2.beginAnyObject("type.googleapis.com/Foo");
        w2.beginObject();
        w2.writeFieldName("x");
        w2.writeInt32(7);
        w2.endObject();
        w2.endAnyObject();
        assertEquals("{\"@type\":\"type.googleapis.com/Foo\",\"x\":7}", w2.toJsonString());

        // Pretty print empty and non-empty Any.
        JsonOptions pretty = JsonOptions.builder().prettyPrint(true).build();
        JsonWriter w3 = JsonWriter.of(pretty);
        w3.beginAnyObject("type.googleapis.com/Empty");
        w3.beginObject();
        w3.endObject();
        w3.endAnyObject();
        assertEquals("{\n  \"@type\": \"type.googleapis.com/Empty\"\n}", w3.toJsonString());

        JsonWriter w4 = JsonWriter.of(pretty);
        w4.beginAnyObject("type.googleapis.com/Foo");
        w4.beginObject();
        w4.writeFieldName("x");
        w4.writeInt32(7);
        w4.endObject();
        w4.endAnyObject();
        assertEquals("{\n  \"@type\": \"type.googleapis.com/Foo\",\n  \"x\": 7\n}", w4.toJsonString());

        // beginAnyObject inside an array (compact and pretty-printed).
        JsonWriter wArrCompact = JsonWriter.of();
        wArrCompact.beginArray();
        wArrCompact.beginAnyObject("type.googleapis.com/First");
        wArrCompact.beginObject();
        wArrCompact.writeFieldName("a");
        wArrCompact.writeInt32(1);
        wArrCompact.endObject();
        wArrCompact.endAnyObject();
        wArrCompact.beginAnyObject("type.googleapis.com/Empty");
        wArrCompact.beginObject();
        wArrCompact.endObject();
        wArrCompact.endAnyObject();
        wArrCompact.writeInt32(42);
        wArrCompact.endArray();
        assertEquals(
            "[{\"@type\":\"type.googleapis.com/First\",\"a\":1},{\"@type\":\"type.googleapis.com/Empty\"},42]",
            wArrCompact.toJsonString());

        JsonWriter wArrPretty = JsonWriter.of(pretty);
        wArrPretty.beginArray();
        wArrPretty.beginAnyObject("type.googleapis.com/First");
        wArrPretty.beginObject();
        wArrPretty.writeFieldName("a");
        wArrPretty.writeInt32(1);
        wArrPretty.endObject();
        wArrPretty.endAnyObject();
        wArrPretty.beginAnyObject("type.googleapis.com/Empty");
        wArrPretty.beginObject();
        wArrPretty.endObject();
        wArrPretty.endAnyObject();
        wArrPretty.endArray();
        assertEquals("""
            [
              {
                "@type": "type.googleapis.com/First",
                "a": 1
              },
              {
                "@type": "type.googleapis.com/Empty"
              }
            ]""", wArrPretty.toJsonString());

        // Unconsumed beginAnyObject throws ENCODE_ERROR on endAnyObject or non-object value.
        assertEncodeError(() -> {
            JsonWriter w = JsonWriter.of();
            w.beginAnyObject("type.googleapis.com/Foo");
            w.endAnyObject();
        });
        assertEncodeError(() -> {
            JsonWriter w = JsonWriter.of();
            w.beginAnyObject("type.googleapis.com/Foo");
            w.writeInt32(1);
        });
        assertEncodeError(() -> {
            JsonWriter w = JsonWriter.of();
            w.beginAnyObject("type.googleapis.com/Foo");
            w.beginArray();
        });
        assertEncodeError(() -> {
            JsonWriter w = JsonWriter.of();
            w.beginAnyObject("type.googleapis.com/\uD800");
            w.beginObject();
        });

        // Misuse throws IllegalStateException.
        assertThrows(IllegalStateException.class, () -> {
            JsonWriter w = JsonWriter.of();
            w.beginAnyObject("type.googleapis.com/A");
            w.beginAnyObject("type.googleapis.com/B");
        });
        assertThrows(IllegalStateException.class, () -> {
            JsonWriter w = JsonWriter.of();
            w.beginAnyObject("type.googleapis.com/A");
            w.toJsonString();
        });
    }

    @Test
    void protocolMisuseThrowsIllegalStateException() {
        assertThrows(IllegalStateException.class, () -> {
            JsonWriter w = JsonWriter.of();
            w.writeInt32(1);
            w.writeInt32(2);
        });
        assertThrows(IllegalStateException.class, () -> JsonWriter.of().writeFieldName("a"));
        assertThrows(IllegalStateException.class, () -> {
            JsonWriter w = JsonWriter.of();
            w.beginArray();
            w.writeFieldName("a");
        });
        assertThrows(IllegalStateException.class, () -> {
            JsonWriter w = JsonWriter.of();
            w.beginObject();
            w.writeFieldName("a");
            w.writeFieldName("b");
        });
        assertThrows(IllegalStateException.class, () -> {
            JsonWriter w = JsonWriter.of();
            w.beginObject();
            w.writeInt32(1);
        });
        assertThrows(IllegalStateException.class, () -> JsonWriter.of().endObject());
        assertThrows(IllegalStateException.class, () -> JsonWriter.of().endArray());
        assertThrows(IllegalStateException.class, () -> {
            JsonWriter w = JsonWriter.of();
            w.beginObject();
            w.endArray();
        });
        assertThrows(IllegalStateException.class, () -> {
            JsonWriter w = JsonWriter.of();
            w.beginArray();
            w.endObject();
        });
        assertThrows(IllegalStateException.class, () -> {
            JsonWriter w = JsonWriter.of();
            w.beginObject();
            w.writeFieldName("a");
            w.endObject();
        });
        assertThrows(IllegalStateException.class, () -> {
            JsonWriter w = JsonWriter.of();
            w.beginObject();
            w.toJsonString();
        });
        assertThrows(IllegalStateException.class, () -> {
            JsonWriter w = JsonWriter.of();
            w.beginArray();
            w.toUtf8Bytes();
        });
        assertThrows(IllegalStateException.class, () -> {
            JsonWriter w = JsonWriter.of();
            w.beginArray();
            w.writeTo(new ByteArrayOutputStream());
        });
    }

    // ---- Helpers ----

    private static void assertLimitExceeded(Executable action) {
        ProtoException ex = assertThrows(ProtoException.class, action);
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED, ex.kind(), ex.getMessage());
    }

    private static void assertEncodeError(Executable action) {
        ProtoException ex = assertThrows(ProtoException.class, action);
        assertEquals(ProtoException.Kind.ENCODE_ERROR, ex.kind(), ex.getMessage());
    }

    private static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }
}

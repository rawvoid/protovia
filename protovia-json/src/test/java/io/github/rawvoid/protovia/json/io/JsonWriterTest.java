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
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;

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

    // ---- 4. Buffer sizing, UTF-8 decoding, depth & fast-path edge cases ----

    @Test
    void ofOptionsAndInitialCapacityBoundaries() {
        assertThrows(NullPointerException.class, () -> JsonWriter.of(null));
        assertThrows(NullPointerException.class, () -> JsonWriter.of(null, 16));
        assertThrows(IllegalArgumentException.class, () -> JsonWriter.of(JsonOptions.DEFAULT, -1));
        assertThrows(
            IllegalArgumentException.class,
            () -> JsonWriter.of(JsonOptions.DEFAULT, Integer.MIN_VALUE));

        int[] capacities = {0, 1, 4, 16, 1024, Integer.MAX_VALUE};
        JsonOptions limit64 = JsonOptions.builder().limits(64, 16).build();
        for (int cap : capacities) {
            JsonWriter w = JsonWriter.of(limit64, cap);
            w.beginObject();
            w.writeFieldName("msg");
            w.writeString("hello, 世界");
            w.endObject();
            String expected = "{\"msg\":\"hello, 世界\"}";
            assertEquals(expected, w.toJsonString(), "cap=" + cap);
            assertArrayEquals(utf8(expected), w.toUtf8Bytes(), "cap=" + cap);
        }
    }

    @Test
    void segmentedGrowthAcross64KiBBoundary() {
        String chunk = "aé中😀"; // 1 + 2 + 3 + 4 = 10 UTF-8 bytes, 5 UTF-16 chars
        String large = chunk.repeat(7200); // 72,000 UTF-8 bytes (> 65,536)

        for (int cap : new int[]{0, 4, 256}) {
            JsonWriter wStr = JsonWriter.of(JsonOptions.DEFAULT, cap);
            wStr.writeString(large);
            assertTrue(wStr.size() > 70_000);
            String expected = "\"" + large + "\"";
            assertArrayEquals(utf8(expected), wStr.toUtf8Bytes(), "str cap=" + cap);
            assertEquals(
                new String(wStr.toUtf8Bytes(), StandardCharsets.UTF_8),
                wStr.toJsonString(),
                "str parity cap=" + cap);
            assertEquals(expected, wStr.toJsonString(), "str value cap=" + cap);
        }

        // Repeated array elements crossing 64 KiB from small initial capacity.
        JsonWriter wArr = JsonWriter.of(JsonOptions.DEFAULT, 4);
        StringBuilder sb = new StringBuilder("[");
        wArr.beginArray();
        int count = 10_000;
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                sb.append(',');
            }
            wArr.writeInt32(1_000_000 + i);
            sb.append(1_000_000 + i);
        }
        wArr.endArray();
        sb.append(']');
        assertTrue(wArr.size() > 70_000);
        assertEquals(sb.toString(), wArr.toJsonString());
        assertArrayEquals(utf8(sb.toString()), wArr.toUtf8Bytes());
    }

    @Test
    void toJsonStringExactUtf8Parity() {
        String[] samples = {
            "",
            "abc",
            "ascii-only-".repeat(40),
            "éЖα",
            "éЖα".repeat(30),
            "你好世界".repeat(32),
            "😀🚀👨‍👩‍👧‍👦\uD840\uDC00",
            "aé中😀\"\\\b\f\n\r\t\u0000\u001F\u007F"
        };
        for (String s : samples) {
            JsonWriter w = JsonWriter.of();
            w.writeString(s);
            assertUtf8Parity(w, "sample len=" + s.length());
        }

        // Non-ASCII map keys, boolean keys, and beginAnyObject/endAnyObject.
        JsonWriter wObj = JsonWriter.of();
        wObj.beginAnyObject("type.googleapis.com/pkg.中😀");
        wObj.beginObject();
        wObj.writeFieldName("éЖα");
        wObj.writeString("你好");
        wObj.writeFieldName("😀\uD840\uDC00");
        wObj.writeString("👨‍👩‍👧‍👦");
        wObj.writeFieldNameBool(true);
        wObj.writeBool(false);
        wObj.writeFieldNameBool(false);
        wObj.writeInt32(7);
        wObj.endObject();
        wObj.endAnyObject();
        assertUtf8Parity(wObj, "object with non-ASCII keys and Any");
        assertEquals(
            "{\"@type\":\"type.googleapis.com/pkg.中😀\",\"éЖα\":\"你好\","
                + "\"😀\uD840\uDC00\":\"👨‍👩‍👧‍👦\",\"true\":false,\"false\":7}",
            wObj.toJsonString());

        // writeRawFieldName with non-ASCII UTF-8 bytes forces UTF-8 fallback.
        JsonWriter wRawNonAscii = JsonWriter.of();
        wRawNonAscii.beginObject();
        wRawNonAscii.writeRawFieldName(utf8("\"中文\":"));
        wRawNonAscii.writeInt32(1);
        wRawNonAscii.endObject();
        assertUtf8Parity(wRawNonAscii, "writeRawFieldName non-ASCII");
        assertEquals("{\"中文\":1}", wRawNonAscii.toJsonString());

        // writeRawFieldName non-ASCII mixed with non-ASCII value.
        JsonWriter wRawMixed = JsonWriter.of();
        wRawMixed.beginObject();
        wRawMixed.writeRawFieldName(utf8("\"ключ\":"));
        wRawMixed.writeString("😀");
        wRawMixed.endObject();
        assertUtf8Parity(wRawMixed, "writeRawFieldName non-ASCII + value");
        assertEquals("{\"ключ\":\"😀\"}", wRawMixed.toJsonString());

        // writeRawAsciiFieldName with valid ASCII key.
        JsonWriter wRawAscii = JsonWriter.of();
        wRawAscii.beginObject();
        wRawAscii.writeRawAsciiFieldName(utf8("\"ascii_key\":"));
        wRawAscii.writeString("value");
        wRawAscii.endObject();
        assertUtf8Parity(wRawAscii, "writeRawAsciiFieldName ASCII");
        assertEquals("{\"ascii_key\":\"value\"}", wRawAscii.toJsonString());

        // Hand-written caller passing non-ASCII UTF-8 bytes to writeRawAsciiFieldName when
        // nonAsciiExtraBytes > 0 hits decodeTrackedUtf8ToString's out != charLen fallback
        // (no trailing '\0' chars).
        JsonWriter wRawAsciiMisuse = JsonWriter.of();
        wRawAsciiMisuse.beginObject();
        wRawAsciiMisuse.writeRawAsciiFieldName(utf8("\"中文\":"));
        wRawAsciiMisuse.writeString("😀");
        wRawAsciiMisuse.endObject();
        String misuseStr = wRawAsciiMisuse.toJsonString();
        assertEquals("{\"中文\":\"😀\"}", misuseStr);
        assertEquals(-1, misuseStr.indexOf('\0'));
        assertUtf8Parity(wRawAsciiMisuse, "writeRawAsciiFieldName misuse fallback");
    }

    @Test
    void surrogatePairAcrossChunkBoundariesAndControlRebudget() {
        // Trigger writeQuotedStringSlow at i=0 via leading 2-byte char so chunkEnd lands at 256.
        String str255 = "é" + "a".repeat(254) + "😀" + "b".repeat(10);
        assertEquals(255, str255.indexOf('\uD83D'));
        JsonWriter w255 = JsonWriter.of();
        w255.writeString(str255);
        assertUtf8Parity(w255, "surrogate at 255/256");
        assertEquals("\"" + str255 + "\"", w255.toJsonString());

        // Worst-case chunk budget: 255 3-byte BMP chars + surrogate pair straddling 255/256.
        String worstChunk = "中".repeat(255) + "😀" + "中".repeat(25);
        JsonWriter wWorst = JsonWriter.of();
        wWorst.writeString(worstChunk);
        assertUtf8Parity(wWorst, "worst-case 3-byte chunk + surrogate at 255/256");
        assertEquals("\"" + worstChunk + "\"", wWorst.toJsonString());

        // Surrogate pair straddling 511/512 (second 256-char chunk boundary).
        String str511 = "é" + "a".repeat(510) + "😀" + "c".repeat(10);
        assertEquals(511, str511.indexOf('\uD83D'));
        JsonWriter w511 = JsonWriter.of();
        w511.writeString(str511);
        assertUtf8Parity(w511, "surrogate at 511/512");
        assertEquals("\"" + str511 + "\"", w511.toJsonString());

        // Control char \u0000 inside chunk forces re-budget; surrogate pair straddles new chunkEnd.
        String withCtrl = "é" + "a".repeat(99) + "\u0000" + "b".repeat(255) + "😀" + "z".repeat(20);
        JsonWriter wCtrl = JsonWriter.of();
        wCtrl.writeString(withCtrl);
        assertUtf8Parity(wCtrl, "control char re-budget + straddling surrogate");
        String expectedCtrl = "\"" + "é" + "a".repeat(99) + "\\u0000"
            + "b".repeat(255) + "😀" + "z".repeat(20) + "\"";
        assertEquals(expectedCtrl, wCtrl.toJsonString());
    }

    @Test
    void exactMaxMessageSizeAndTightInitialCapacityBoundaries() {
        // writeString("中") -> 5 bytes (" + 3-byte UTF-8 + ").
        JsonWriter wCjk = JsonWriter.of(JsonOptions.builder().limits(5, 10).build());
        wCjk.writeString("中");
        assertEquals("\"中\"", wCjk.toJsonString());
        assertEquals(5, wCjk.size());
        assertLimitExceeded(() -> JsonWriter.of(JsonOptions.builder().limits(4, 10).build()).writeString("中"));

        // writeString("\u0000") -> 8 bytes ("\u0000").
        JsonWriter wNul = JsonWriter.of(JsonOptions.builder().limits(8, 10).build());
        wNul.writeString("\u0000");
        assertEquals("\"\\u0000\"", wNul.toJsonString());
        assertEquals(8, wNul.size());
        assertLimitExceeded(
            () -> JsonWriter.of(JsonOptions.builder().limits(7, 10).build()).writeString("\u0000"));

        // Compact array of 1-digit ints: [1,2,3] -> 7 bytes.
        assertEquals("[1,2,3]", writeInt32Array(7, 1, 2, 3));
        assertLimitExceeded(() -> writeInt32Array(6, 1, 2, 3));

        // Compact array of 11-digit Integer.MIN_VALUE ints: [-2147483648,-2147483648] -> 25 bytes.
        assertEquals(
            "[-2147483648,-2147483648]",
            writeInt32Array(25, Integer.MIN_VALUE, Integer.MIN_VALUE));
        assertLimitExceeded(() -> writeInt32Array(24, Integer.MIN_VALUE, Integer.MIN_VALUE));

        // Compact array of 20-digit Long.MIN_VALUE quoted int64s -> 47 bytes.
        assertEquals(
            "[\"-9223372036854775808\",\"-9223372036854775808\"]",
            writeInt64Array(47, Long.MIN_VALUE, Long.MIN_VALUE));
        assertLimitExceeded(() -> writeInt64Array(46, Long.MIN_VALUE, Long.MIN_VALUE));

        // Tail write into tightly sized initialCapacity.
        JsonWriter tightArr = JsonWriter.of(JsonOptions.builder().limits(5, 10).build(), 5);
        tightArr.beginArray();
        tightArr.writeInt32(1);
        tightArr.writeInt32(2);
        tightArr.endArray();
        assertEquals("[1,2]", tightArr.toJsonString());

        JsonWriter tightMinInt = JsonWriter.of(JsonOptions.builder().limits(11, 10).build(), 11);
        tightMinInt.writeInt32(Integer.MIN_VALUE);
        assertEquals("-2147483648", tightMinInt.toJsonString());

        JsonWriter tightMinLong = JsonWriter.of(JsonOptions.builder().limits(22, 10).build(), 22);
        tightMinLong.writeInt64(Long.MIN_VALUE);
        assertEquals("\"-9223372036854775808\"", tightMinLong.toJsonString());
    }

    @Test
    void depthTransitionsAcrossStateBitsAndOverflowStack() {
        int[] depths = {15, 16, 17, 18, 32, 64, 100};
        JsonOptions opts = JsonOptions.builder().limits(64 * 1024, 128).build();
        JsonOptions prettyOpts = JsonOptions.builder().limits(64 * 1024, 128).prettyPrint(true).build();

        for (int target : depths) {
            // Nested objects with fields at every depth (and sibling fields at depth 16 & 17).
            JsonWriter wObj = JsonWriter.of(opts);
            StringBuilder expectedObj = new StringBuilder();
            for (int d = 1; d <= target; d++) {
                wObj.beginObject();
                wObj.writeFieldName("a");
                expectedObj.append("{\"a\":");
            }
            wObj.writeInt32(target);
            expectedObj.append(target);
            for (int d = target; d >= 1; d--) {
                if (d == 16 || d == 17) {
                    wObj.writeFieldName("s");
                    wObj.writeInt32(d);
                    expectedObj.append(",\"s\":").append(d);
                }
                wObj.endObject();
                expectedObj.append('}');
            }
            assertEquals(expectedObj.toString(), wObj.toJsonString(), "nested obj depth=" + target);
            assertEquals(0, wObj.depth());

            // Nested arrays with multiple elements at depth 16 & 17 (bit-60..63 clear-before-OR).
            JsonWriter wArr = JsonWriter.of(opts);
            StringBuilder expectedArr = new StringBuilder();
            for (int d = 1; d <= target; d++) {
                wArr.beginArray();
                expectedArr.append('[');
            }
            wArr.writeInt32(target);
            expectedArr.append(target);
            for (int d = target; d >= 1; d--) {
                if (d == 16 || d == 17) {
                    wArr.writeInt32(1);
                    wArr.beginObject();
                    wArr.writeFieldName("k");
                    wArr.writeInt32(d);
                    wArr.endObject();
                    expectedArr.append(",1,{\"k\":").append(d).append('}');
                }
                wArr.endArray();
                expectedArr.append(']');
            }
            assertEquals(expectedArr.toString(), wArr.toJsonString(), "nested arr depth=" + target);

            // Mixed alternating object/array nesting.
            JsonWriter wMixed = JsonWriter.of(opts);
            StringBuilder expectedMixed = new StringBuilder();
            for (int d = 1; d <= target; d++) {
                if ((d & 1) == 1) {
                    wMixed.beginObject();
                    wMixed.writeFieldName("m");
                    expectedMixed.append("{\"m\":");
                } else {
                    wMixed.beginArray();
                    expectedMixed.append('[');
                }
            }
            wMixed.writeBool(true);
            expectedMixed.append("true");
            for (int d = target; d >= 1; d--) {
                if ((d & 1) == 1) {
                    wMixed.endObject();
                    expectedMixed.append('}');
                } else {
                    wMixed.endArray();
                    expectedMixed.append(']');
                }
            }
            assertEquals(expectedMixed.toString(), wMixed.toJsonString(), "mixed depth=" + target);

            // Verify pretty-print indentation past INDENT_SPACES.length (64) at depth 100.
            if (target == 100) {
                JsonWriter wPretty = JsonWriter.of(prettyOpts);
                for (int d = 1; d <= target; d++) {
                    wPretty.beginArray();
                }
                wPretty.writeInt32(1);
                for (int d = target; d >= 1; d--) {
                    wPretty.endArray();
                }
                String expectedLeaf = "\n" + " ".repeat(target * 2) + "1\n";
                assertTrue(wPretty.toJsonString().contains(expectedLeaf));
            }
        }

        // Pop depth 16 and re-push depth 16 object over prior array state (clear-before-OR).
        JsonWriter wReuse16 = JsonWriter.of(opts);
        for (int d = 1; d <= 15; d++) {
            wReuse16.beginArray();
        }
        wReuse16.beginArray();
        wReuse16.writeInt32(1);
        wReuse16.writeInt32(2);
        wReuse16.endArray();
        wReuse16.beginObject();
        wReuse16.writeFieldName("x");
        wReuse16.writeInt32(3);
        wReuse16.writeFieldName("y");
        wReuse16.writeInt32(4);
        wReuse16.endObject();
        for (int d = 15; d >= 1; d--) {
            wReuse16.endArray();
        }
        assertEquals(
            "[".repeat(15) + "[1,2],{\"x\":3,\"y\":4}" + "]".repeat(15),
            wReuse16.toJsonString());
    }

    @Test
    void compactFastPathIntegerWritesInArraysAndObjects() {
        int[] i32s = {0, 1, -1, Integer.MIN_VALUE, Integer.MAX_VALUE};
        long[] i64s = {0L, 1L, -1L, Long.MIN_VALUE, Long.MAX_VALUE};

        // Array fast path (exercises STATE_ARRAY_EMPTY and STATE_ARRAY_NONEMPTY).
        JsonWriter wArr = JsonWriter.of();
        StringBuilder expectedArr = new StringBuilder("[");
        wArr.beginArray();
        boolean first = true;
        for (int v : i32s) {
            if (!first) expectedArr.append(',');
            first = false;
            wArr.writeInt32(v);
            expectedArr.append(Integer.toString(v));
        }
        for (int v : i32s) {
            expectedArr.append(',');
            wArr.writeUInt32(v);
            expectedArr.append(Integer.toUnsignedString(v));
        }
        for (long v : i64s) {
            expectedArr.append(',');
            wArr.writeInt64(v);
            expectedArr.append('"').append(Long.toString(v)).append('"');
        }
        for (long v : i64s) {
            expectedArr.append(',');
            wArr.writeUInt64(v);
            expectedArr.append('"').append(Long.toUnsignedString(v)).append('"');
        }
        wArr.endArray();
        expectedArr.append(']');
        assertEquals(expectedArr.toString(), wArr.toJsonString());

        // Object fast path (exercises STATE_OBJECT_VALUE).
        JsonWriter wObj = JsonWriter.of();
        StringBuilder expectedObj = new StringBuilder("{");
        wObj.beginObject();
        first = true;
        for (int i = 0; i < i32s.length; i++) {
            if (!first) expectedObj.append(',');
            first = false;
            wObj.writeFieldName("i" + i);
            wObj.writeInt32(i32s[i]);
            expectedObj.append("\"i").append(i).append("\":").append(Integer.toString(i32s[i]));
        }
        for (int i = 0; i < i32s.length; i++) {
            wObj.writeFieldName("u" + i);
            wObj.writeUInt32(i32s[i]);
            expectedObj.append(",\"u").append(i).append("\":").append(Integer.toUnsignedString(i32s[i]));
        }
        for (int i = 0; i < i64s.length; i++) {
            wObj.writeFieldName("l" + i);
            wObj.writeInt64(i64s[i]);
            expectedObj.append(",\"l").append(i).append("\":\"").append(Long.toString(i64s[i])).append('"');
        }
        for (int i = 0; i < i64s.length; i++) {
            wObj.writeFieldName("ul" + i);
            wObj.writeUInt64(i64s[i]);
            expectedObj.append(",\"ul").append(i).append("\":\"")
                .append(Long.toUnsignedString(i64s[i])).append('"');
        }
        wObj.endObject();
        expectedObj.append('}');
        assertEquals(expectedObj.toString(), wObj.toJsonString());
    }

    @Test
    void compactFastPathWriteStringAndExactMaxMessageSizeBoundaries() throws Exception {
        // Root writeString("") exact boundary: 2 bytes.
        JsonWriter rootEmpty = JsonWriter.of(JsonOptions.builder().limits(2, 10).build());
        rootEmpty.writeString("");
        assertEquals("\"\"", rootEmpty.toJsonString());
        assertEquals(2, rootEmpty.size());
        assertLimitExceeded(() -> JsonWriter.of(JsonOptions.builder().limits(1, 10).build()).writeString(""));

        // Object writeString(""): value-exact (7B) and full-container-exact (8B) boundaries.
        JsonWriter objValExact = JsonWriter.of(JsonOptions.builder().limits(7, 10).build());
        objValExact.beginObject();
        objValExact.writeFieldName("a");
        objValExact.writeString("");
        assertEquals(7, objValExact.size());
        assertLimitExceeded(objValExact::endObject);
        assertLimitExceeded(() -> {
            JsonWriter w = JsonWriter.of(JsonOptions.builder().limits(6, 10).build());
            w.beginObject();
            w.writeFieldName("a");
            w.writeString("");
        });
        JsonWriter objFull = JsonWriter.of(JsonOptions.builder().limits(8, 10).build());
        objFull.beginObject();
        objFull.writeFieldName("a");
        objFull.writeString("");
        objFull.endObject();
        assertEquals("{\"a\":\"\"}", objFull.toJsonString());

        // Empty array writeString(""): value-exact (3B) and full-container-exact (4B).
        JsonWriter arrEmptyValExact = JsonWriter.of(JsonOptions.builder().limits(3, 10).build());
        arrEmptyValExact.beginArray();
        arrEmptyValExact.writeString("");
        assertEquals(3, arrEmptyValExact.size());
        assertLimitExceeded(arrEmptyValExact::endArray);
        assertLimitExceeded(() -> {
            JsonWriter w = JsonWriter.of(JsonOptions.builder().limits(2, 10).build());
            w.beginArray();
            w.writeString("");
        });
        JsonWriter arrEmptyFull = JsonWriter.of(JsonOptions.builder().limits(4, 10).build());
        arrEmptyFull.beginArray();
        arrEmptyFull.writeString("");
        arrEmptyFull.endArray();
        assertEquals("[\"\"]", arrEmptyFull.toJsonString());

        // Non-empty array writeString(""): value-exact (7B including ',') and full-container-exact (8B).
        JsonWriter arrNonEmptyValExact = JsonWriter.of(JsonOptions.builder().limits(7, 10).build());
        arrNonEmptyValExact.beginArray();
        arrNonEmptyValExact.writeString("x");
        arrNonEmptyValExact.writeString("");
        assertEquals(7, arrNonEmptyValExact.size());
        assertLimitExceeded(arrNonEmptyValExact::endArray);
        assertLimitExceeded(() -> {
            JsonWriter w = JsonWriter.of(JsonOptions.builder().limits(6, 10).build());
            w.beginArray();
            w.writeString("x");
            w.writeString("");
        });
        JsonWriter arrNonEmptyFull = JsonWriter.of(JsonOptions.builder().limits(8, 10).build());
        arrNonEmptyFull.beginArray();
        arrNonEmptyFull.writeString("x");
        arrNonEmptyFull.writeString("");
        arrNonEmptyFull.endArray();
        assertEquals("[\"x\",\"\"]", arrNonEmptyFull.toJsonString());

        // Mid-string escape and non-ASCII inside compact object, empty array, and non-empty array
        // produce no duplicate comma or quote.
        JsonWriter objMid = JsonWriter.of();
        objMid.beginObject();
        objMid.writeFieldName("e");
        objMid.writeString("abc\ndef");
        objMid.writeFieldName("u");
        objMid.writeString("abc中def");
        objMid.writeFieldName("s");
        objMid.writeString("plain");
        objMid.writeFieldName("empty");
        objMid.writeString("");
        objMid.endObject();
        assertEquals("{\"e\":\"abc\\ndef\",\"u\":\"abc中def\",\"s\":\"plain\",\"empty\":\"\"}", objMid.toJsonString());
        assertUtf8Parity(objMid, "compact object mid-string escape & non-ASCII");

        JsonWriter arrEsc = JsonWriter.of();
        arrEsc.beginArray();
        arrEsc.writeString("abc\ndef");
        arrEsc.writeString("abc中def");
        arrEsc.writeString("plain");
        arrEsc.writeString("");
        arrEsc.endArray();
        assertEquals("[\"abc\\ndef\",\"abc中def\",\"plain\",\"\"]", arrEsc.toJsonString());
        assertUtf8Parity(arrEsc, "compact array mid-string escape first & non-ASCII second");

        JsonWriter arrCjkFirst = JsonWriter.of();
        arrCjkFirst.beginArray();
        arrCjkFirst.writeString("abc中def");
        arrCjkFirst.writeString("abc\ndef");
        arrCjkFirst.endArray();
        assertEquals("[\"abc中def\",\"abc\\ndef\"]", arrCjkFirst.toJsonString());
        assertUtf8Parity(arrCjkFirst, "compact array mid-string non-ASCII first & escape second");

        // Mid-string unpaired surrogate throws ENCODE_ERROR without transitioning container state.
        Field stateBitsField = JsonWriter.class.getDeclaredField("stateBits");
        stateBitsField.setAccessible(true);

        JsonWriter badObj = JsonWriter.of();
        badObj.beginObject();
        badObj.writeFieldName("a");
        long objStateBefore = (long) stateBitsField.get(badObj);
        assertEncodeError(() -> badObj.writeString("abc\uD800"));
        assertEquals(objStateBefore, (long) stateBitsField.get(badObj));
        assertThrows(IllegalStateException.class, badObj::endObject);

        JsonWriter badArrEmpty = JsonWriter.of();
        badArrEmpty.beginArray();
        long arrEmptyStateBefore = (long) stateBitsField.get(badArrEmpty);
        assertEncodeError(() -> badArrEmpty.writeString("abc\uD800"));
        assertEquals(arrEmptyStateBefore, (long) stateBitsField.get(badArrEmpty));

        JsonWriter badArrNonEmpty = JsonWriter.of();
        badArrNonEmpty.beginArray();
        badArrNonEmpty.writeInt32(1);
        long arrNonEmptyStateBefore = (long) stateBitsField.get(badArrNonEmpty);
        assertEncodeError(() -> badArrNonEmpty.writeString("abc\uD800"));
        assertEquals(arrNonEmptyStateBefore, (long) stateBitsField.get(badArrNonEmpty));
    }

    @Test
    void compactFastPathWriteBoolAndExactMaxMessageSizeBoundaries() {
        // Ample headroom exercises the compact fast path in object, empty array, and non-empty array.
        JsonWriter obj = JsonWriter.of();
        obj.beginObject();
        obj.writeFieldName("t");
        obj.writeBool(true);
        obj.writeFieldName("f");
        obj.writeBool(false);
        obj.endObject();
        assertEquals("{\"t\":true,\"f\":false}", obj.toJsonString());

        JsonWriter arr1 = JsonWriter.of();
        arr1.beginArray();
        arr1.writeBool(true);
        arr1.writeBool(false);
        arr1.endArray();
        assertEquals("[true,false]", arr1.toJsonString());

        JsonWriter arr2 = JsonWriter.of();
        arr2.beginArray();
        arr2.writeBool(false);
        arr2.writeBool(true);
        arr2.endArray();
        assertEquals("[false,true]", arr2.toJsonString());

        // Object exact boundaries: true (4B) and false (5B).
        assertWriteBoolObjectBoundary(true, 9, 10);
        assertWriteBoolObjectBoundary(false, 10, 11);

        // Empty array exact boundaries: true (4B) and false (5B).
        assertWriteBoolEmptyArrayBoundary(true, 5, 6);
        assertWriteBoolEmptyArrayBoundary(false, 6, 7);

        // Non-empty array exact boundaries: ,true (5B) and ,false (6B).
        assertWriteBoolNonEmptyArrayBoundary(true, 7, 8);
        assertWriteBoolNonEmptyArrayBoundary(false, 8, 9);
    }

    @Test
    void decodeTrackedUtf8ToStringSwar8ByteBoundariesAndCatalogPayload() {
        // Pure ASCII lengths 0..32 standalone and paired with non-ASCII sibling to force
        // decodeTrackedUtf8ToString on the pure-ASCII prefix.
        for (int len = 0; len <= 32; len++) {
            String ascii = "a".repeat(len);
            JsonWriter wPure = JsonWriter.of();
            wPure.writeString(ascii);
            assertUtf8Parity(wPure, "pure ascii len=" + len);
            assertEquals("\"" + ascii + "\"", wPure.toJsonString());

            JsonWriter wTracked = JsonWriter.of();
            wTracked.beginArray();
            wTracked.writeString(ascii);
            wTracked.writeString("é");
            wTracked.endArray();
            assertUtf8Parity(wTracked, "tracked ascii len=" + len);
            assertEquals("[\"" + ascii + "\",\"é\"]", wTracked.toJsonString());
        }

        // Non-ASCII (é, 中, 😀) at every byte lane 0..7 across blocks 0, 8, 16.
        String[] nonAscii = {"é", "中", "😀"};
        int[] blocks = {0, 8, 16};
        for (int block : blocks) {
            for (int lane = 0; lane < 8; lane++) {
                int prefixLen = block + lane;
                String prefix = "a".repeat(prefixLen);
                String tail = "z".repeat(12);
                for (String ch : nonAscii) {
                    String s = prefix + ch + tail;
                    JsonWriter w = JsonWriter.of();
                    w.writeString(s);
                    assertUtf8Parity(w, "swar lane=" + lane + " block=" + block + " ch=" + ch);
                    assertEquals("\"" + s + "\"", w.toJsonString());
                }
            }
        }

        // ~32 KiB payload: ~99.8% ASCII + ~0.2% CJK/Emoji (NestedCatalogBatch20 shape).
        JsonWriter wCatalog = JsonWriter.of();
        wCatalog.beginObject();
        wCatalog.writeFieldName("items");
        wCatalog.beginArray();
        String asciiBody = "catalog-item-description-ascii-0123456789-".repeat(3); // 126 bytes
        for (int i = 0; i < 220; i++) {
            wCatalog.beginObject();
            wCatalog.writeFieldName("id");
            wCatalog.writeInt32(i);
            wCatalog.writeFieldName("desc");
            if (i == 50) {
                wCatalog.writeString(asciiBody + "中文" + asciiBody);
            } else if (i == 150) {
                wCatalog.writeString(asciiBody + "😀" + asciiBody);
            } else {
                wCatalog.writeString(asciiBody);
            }
            wCatalog.endObject();
        }
        wCatalog.endArray();
        wCatalog.endObject();
        assertTrue(wCatalog.size() >= 30_000 && wCatalog.size() <= 40_000, "size=" + wCatalog.size());
        assertEquals(
            new String(wCatalog.toUtf8Bytes(), StandardCharsets.UTF_8),
            wCatalog.toJsonString());
    }

    @Test
    void writeFloatAndDoubleExactMaxMessageSizeBoundaries() {
        float maxLenFloat = Float.intBitsToFloat(0xaedbe701); // -1.00000015E-10 (15 bytes)
        assertEquals("-1.00000015E-10", Float.toString(maxLenFloat));
        assertEquals(JsonDoubles.MAX_FLOAT_BYTES, Float.toString(maxLenFloat).length());

        double maxLenDouble = -Double.MIN_NORMAL; // -2.2250738585072014E-308 (24 bytes)
        assertEquals("-2.2250738585072014E-308", Double.toString(maxLenDouble));
        assertEquals(JsonDoubles.MAX_DOUBLE_BYTES, Double.toString(maxLenDouble).length());

        // Float finite values & quoted specials across top-level, object, empty array, non-empty array.
        assertFloatBoundaries(1.5f, "1.5");
        assertFloatBoundaries(-0.0f, "-0.0");
        assertFloatBoundaries(maxLenFloat, "-1.00000015E-10");
        assertFloatBoundaries(Float.NaN, "\"NaN\"");
        assertFloatBoundaries(Float.POSITIVE_INFINITY, "\"Infinity\"");
        assertFloatBoundaries(Float.NEGATIVE_INFINITY, "\"-Infinity\"");

        // Double finite values & quoted specials across top-level, object, empty array, non-empty array.
        assertDoubleBoundaries(1.5d, "1.5");
        assertDoubleBoundaries(-0.0d, "-0.0");
        assertDoubleBoundaries(maxLenDouble, "-2.2250738585072014E-308");
        assertDoubleBoundaries(Double.NaN, "\"NaN\"");
        assertDoubleBoundaries(Double.POSITIVE_INFINITY, "\"Infinity\"");
        assertDoubleBoundaries(Double.NEGATIVE_INFINITY, "\"-Infinity\"");

        // Explicit fast-path headroom (MAX + 1) vs slow-path staging headroom (MAX) inside array.
        // Prefix "[1" is 2 bytes; comma + value needs 1 + len bytes.
        JsonWriter fFast = JsonWriter.of(JsonOptions.builder().limits(2 + 16, 10).build(), 2 + 16);
        fFast.beginArray();
        fFast.writeInt32(1);
        fFast.writeFloat(maxLenFloat); // headroom 16 >= MAX_FLOAT_BYTES + 1 -> fast path
        assertEquals(18, fFast.size());
        assertLimitExceeded(fFast::endArray);

        float len14Float = Math.abs(maxLenFloat); // 1.00000015E-10 (14 bytes)
        assertEquals(14, Float.toString(len14Float).length());
        JsonWriter fSlow = JsonWriter.of(JsonOptions.builder().limits(2 + 15, 10).build(), 2 + 15);
        fSlow.beginArray();
        fSlow.writeInt32(1);
        fSlow.writeFloat(len14Float); // headroom 15 < 16 -> slow-path byte[15] staging, exact fit
        assertEquals(17, fSlow.size());
        assertLimitExceeded(fSlow::endArray);

        JsonWriter fSlowOverflow = JsonWriter.of(JsonOptions.builder().limits(2 + 15, 10).build(), 2 + 15);
        fSlowOverflow.beginArray();
        fSlowOverflow.writeInt32(1);
        assertLimitExceeded(() -> fSlowOverflow.writeFloat(maxLenFloat)); // needs 16 > 15

        JsonWriter dFast = JsonWriter.of(JsonOptions.builder().limits(2 + 25, 10).build(), 2 + 25);
        dFast.beginArray();
        dFast.writeInt32(1);
        dFast.writeDouble(maxLenDouble); // headroom 25 >= MAX_DOUBLE_BYTES + 1 -> fast path
        assertEquals(27, dFast.size());
        assertLimitExceeded(dFast::endArray);

        double len23Double = -Double.MAX_VALUE; // -1.7976931348623157E308 (23 bytes)
        assertEquals(23, Double.toString(len23Double).length());
        JsonWriter dSlow = JsonWriter.of(JsonOptions.builder().limits(2 + 24, 10).build(), 2 + 24);
        dSlow.beginArray();
        dSlow.writeInt32(1);
        dSlow.writeDouble(len23Double); // headroom 24 < 25 -> slow-path byte[24] staging, exact fit
        assertEquals(26, dSlow.size());
        assertLimitExceeded(dSlow::endArray);

        JsonWriter dSlowOverflow = JsonWriter.of(JsonOptions.builder().limits(2 + 24, 10).build(), 2 + 24);
        dSlowOverflow.beginArray();
        dSlowOverflow.writeInt32(1);
        assertLimitExceeded(() -> dSlowOverflow.writeDouble(maxLenDouble)); // needs 25 > 24

        // Ample headroom fast path produces exact bytes inside object, empty array, and non-empty array.
        JsonWriter fastMix = JsonWriter.of();
        fastMix.beginObject();
        fastMix.writeFieldName("f");
        fastMix.writeFloat(maxLenFloat);
        fastMix.writeFieldName("d");
        fastMix.writeDouble(maxLenDouble);
        fastMix.writeFieldName("arr");
        fastMix.beginArray();
        fastMix.writeFloat(-0.0f);
        fastMix.writeDouble(-0.0d);
        fastMix.writeFloat(Float.NaN);
        fastMix.writeDouble(Double.POSITIVE_INFINITY);
        fastMix.writeDouble(Double.NEGATIVE_INFINITY);
        fastMix.endArray();
        fastMix.endObject();
        assertEquals(
            "{\"f\":-1.00000015E-10,\"d\":-2.2250738585072014E-308,"
                + "\"arr\":[-0.0,-0.0,\"NaN\",\"Infinity\",\"-Infinity\"]}",
            fastMix.toJsonString());
    }

    // ---- Helpers ----

    private static void assertFloatBoundaries(float value, String expected) {
        int len = expected.length();
        // Top-level exact & -1, with tight initial capacities.
        for (int cap : new int[]{0, 1, len}) {
            JsonWriter wTop = JsonWriter.of(JsonOptions.builder().limits(len, 10).build(), cap);
            wTop.writeFloat(value);
            assertEquals(expected, wTop.toJsonString());
            assertEquals(len, wTop.size());
        }
        assertLimitExceeded(() -> JsonWriter.of(JsonOptions.builder().limits(len - 1, 10).build()).writeFloat(value));

        // Object: {"a":<val>} -> value-exact (5 + len), container-exact (6 + len).
        int objValExact = 5 + len;
        JsonWriter wObjVal = JsonWriter.of(JsonOptions.builder().limits(objValExact, 10).build());
        wObjVal.beginObject();
        wObjVal.writeFieldName("a");
        wObjVal.writeFloat(value);
        assertEquals(objValExact, wObjVal.size());
        assertLimitExceeded(wObjVal::endObject);
        assertLimitExceeded(() -> {
            JsonWriter w = JsonWriter.of(JsonOptions.builder().limits(objValExact - 1, 10).build());
            w.beginObject();
            w.writeFieldName("a");
            w.writeFloat(value);
        });
        JsonWriter wObjFull = JsonWriter.of(JsonOptions.builder().limits(objValExact + 1, 10).build());
        wObjFull.beginObject();
        wObjFull.writeFieldName("a");
        wObjFull.writeFloat(value);
        wObjFull.endObject();
        assertEquals("{\"a\":" + expected + "}", wObjFull.toJsonString());

        // Empty array: [<val>] -> value-exact (1 + len), container-exact (2 + len).
        int arrEmptyValExact = 1 + len;
        JsonWriter wArrEmpty = JsonWriter.of(JsonOptions.builder().limits(arrEmptyValExact, 10).build());
        wArrEmpty.beginArray();
        wArrEmpty.writeFloat(value);
        assertEquals(arrEmptyValExact, wArrEmpty.size());
        assertLimitExceeded(wArrEmpty::endArray);
        assertLimitExceeded(() -> {
            JsonWriter w = JsonWriter.of(JsonOptions.builder().limits(arrEmptyValExact - 1, 10).build());
            w.beginArray();
            w.writeFloat(value);
        });
        JsonWriter wArrEmptyFull = JsonWriter.of(JsonOptions.builder().limits(arrEmptyValExact + 1, 10).build());
        wArrEmptyFull.beginArray();
        wArrEmptyFull.writeFloat(value);
        wArrEmptyFull.endArray();
        assertEquals("[" + expected + "]", wArrEmptyFull.toJsonString());

        // Non-empty array (with preceding comma): [1,<val>] -> value-exact (3 + len), container-exact (4 + len).
        int arrNonEmptyValExact = 3 + len;
        JsonWriter wArrNonEmpty = JsonWriter.of(JsonOptions.builder().limits(arrNonEmptyValExact, 10).build());
        wArrNonEmpty.beginArray();
        wArrNonEmpty.writeInt32(1);
        wArrNonEmpty.writeFloat(value);
        assertEquals(arrNonEmptyValExact, wArrNonEmpty.size());
        assertLimitExceeded(wArrNonEmpty::endArray);
        assertLimitExceeded(() -> {
            JsonWriter w = JsonWriter.of(JsonOptions.builder().limits(arrNonEmptyValExact - 1, 10).build());
            w.beginArray();
            w.writeInt32(1);
            w.writeFloat(value);
        });
        JsonWriter wArrNonEmptyFull = JsonWriter.of(JsonOptions.builder().limits(arrNonEmptyValExact + 1, 10).build());
        wArrNonEmptyFull.beginArray();
        wArrNonEmptyFull.writeInt32(1);
        wArrNonEmptyFull.writeFloat(value);
        wArrNonEmptyFull.endArray();
        assertEquals("[1," + expected + "]", wArrNonEmptyFull.toJsonString());
    }

    private static void assertDoubleBoundaries(double value, String expected) {
        int len = expected.length();
        // Top-level exact & -1, with tight initial capacities.
        for (int cap : new int[]{0, 1, len}) {
            JsonWriter wTop = JsonWriter.of(JsonOptions.builder().limits(len, 10).build(), cap);
            wTop.writeDouble(value);
            assertEquals(expected, wTop.toJsonString());
            assertEquals(len, wTop.size());
        }
        assertLimitExceeded(() -> JsonWriter.of(JsonOptions.builder().limits(len - 1, 10).build()).writeDouble(value));

        // Object: {"a":<val>} -> value-exact (5 + len), container-exact (6 + len).
        int objValExact = 5 + len;
        JsonWriter wObjVal = JsonWriter.of(JsonOptions.builder().limits(objValExact, 10).build());
        wObjVal.beginObject();
        wObjVal.writeFieldName("a");
        wObjVal.writeDouble(value);
        assertEquals(objValExact, wObjVal.size());
        assertLimitExceeded(wObjVal::endObject);
        assertLimitExceeded(() -> {
            JsonWriter w = JsonWriter.of(JsonOptions.builder().limits(objValExact - 1, 10).build());
            w.beginObject();
            w.writeFieldName("a");
            w.writeDouble(value);
        });
        JsonWriter wObjFull = JsonWriter.of(JsonOptions.builder().limits(objValExact + 1, 10).build());
        wObjFull.beginObject();
        wObjFull.writeFieldName("a");
        wObjFull.writeDouble(value);
        wObjFull.endObject();
        assertEquals("{\"a\":" + expected + "}", wObjFull.toJsonString());

        // Empty array: [<val>] -> value-exact (1 + len), container-exact (2 + len).
        int arrEmptyValExact = 1 + len;
        JsonWriter wArrEmpty = JsonWriter.of(JsonOptions.builder().limits(arrEmptyValExact, 10).build());
        wArrEmpty.beginArray();
        wArrEmpty.writeDouble(value);
        assertEquals(arrEmptyValExact, wArrEmpty.size());
        assertLimitExceeded(wArrEmpty::endArray);
        assertLimitExceeded(() -> {
            JsonWriter w = JsonWriter.of(JsonOptions.builder().limits(arrEmptyValExact - 1, 10).build());
            w.beginArray();
            w.writeDouble(value);
        });
        JsonWriter wArrEmptyFull = JsonWriter.of(JsonOptions.builder().limits(arrEmptyValExact + 1, 10).build());
        wArrEmptyFull.beginArray();
        wArrEmptyFull.writeDouble(value);
        wArrEmptyFull.endArray();
        assertEquals("[" + expected + "]", wArrEmptyFull.toJsonString());

        // Non-empty array (with preceding comma): [1,<val>] -> value-exact (3 + len), container-exact (4 + len).
        int arrNonEmptyValExact = 3 + len;
        JsonWriter wArrNonEmpty = JsonWriter.of(JsonOptions.builder().limits(arrNonEmptyValExact, 10).build());
        wArrNonEmpty.beginArray();
        wArrNonEmpty.writeInt32(1);
        wArrNonEmpty.writeDouble(value);
        assertEquals(arrNonEmptyValExact, wArrNonEmpty.size());
        assertLimitExceeded(wArrNonEmpty::endArray);
        assertLimitExceeded(() -> {
            JsonWriter w = JsonWriter.of(JsonOptions.builder().limits(arrNonEmptyValExact - 1, 10).build());
            w.beginArray();
            w.writeInt32(1);
            w.writeDouble(value);
        });
        JsonWriter wArrNonEmptyFull = JsonWriter.of(JsonOptions.builder().limits(arrNonEmptyValExact + 1, 10).build());
        wArrNonEmptyFull.beginArray();
        wArrNonEmptyFull.writeInt32(1);
        wArrNonEmptyFull.writeDouble(value);
        wArrNonEmptyFull.endArray();
        assertEquals("[1," + expected + "]", wArrNonEmptyFull.toJsonString());
    }

    private static void assertWriteBoolObjectBoundary(boolean value, int valExact, int fullExact) {
        String expected = "{\"a\":" + value + "}";
        JsonWriter wVal = JsonWriter.of(JsonOptions.builder().limits(valExact, 10).build());
        wVal.beginObject();
        wVal.writeFieldName("a");
        wVal.writeBool(value);
        assertEquals(valExact, wVal.size());
        assertLimitExceeded(wVal::endObject);
        assertLimitExceeded(() -> {
            JsonWriter w = JsonWriter.of(JsonOptions.builder().limits(valExact - 1, 10).build());
            w.beginObject();
            w.writeFieldName("a");
            w.writeBool(value);
        });
        JsonWriter wFull = JsonWriter.of(JsonOptions.builder().limits(fullExact, 10).build());
        wFull.beginObject();
        wFull.writeFieldName("a");
        wFull.writeBool(value);
        wFull.endObject();
        assertEquals(expected, wFull.toJsonString());
    }

    private static void assertWriteBoolEmptyArrayBoundary(boolean value, int valExact, int fullExact) {
        String expected = "[" + value + "]";
        JsonWriter wVal = JsonWriter.of(JsonOptions.builder().limits(valExact, 10).build());
        wVal.beginArray();
        wVal.writeBool(value);
        assertEquals(valExact, wVal.size());
        assertLimitExceeded(wVal::endArray);
        assertLimitExceeded(() -> {
            JsonWriter w = JsonWriter.of(JsonOptions.builder().limits(valExact - 1, 10).build());
            w.beginArray();
            w.writeBool(value);
        });
        JsonWriter wFull = JsonWriter.of(JsonOptions.builder().limits(fullExact, 10).build());
        wFull.beginArray();
        wFull.writeBool(value);
        wFull.endArray();
        assertEquals(expected, wFull.toJsonString());
    }

    private static void assertWriteBoolNonEmptyArrayBoundary(boolean value, int valExact, int fullExact) {
        String expected = "[1," + value + "]";
        JsonWriter wVal = JsonWriter.of(JsonOptions.builder().limits(valExact, 10).build());
        wVal.beginArray();
        wVal.writeInt32(1);
        wVal.writeBool(value);
        assertEquals(valExact, wVal.size());
        assertLimitExceeded(wVal::endArray);
        assertLimitExceeded(() -> {
            JsonWriter w = JsonWriter.of(JsonOptions.builder().limits(valExact - 1, 10).build());
            w.beginArray();
            w.writeInt32(1);
            w.writeBool(value);
        });
        JsonWriter wFull = JsonWriter.of(JsonOptions.builder().limits(fullExact, 10).build());
        wFull.beginArray();
        wFull.writeInt32(1);
        wFull.writeBool(value);
        wFull.endArray();
        assertEquals(expected, wFull.toJsonString());
    }

    private static String writeInt32Array(int maxMessageSize, int... values) {
        JsonWriter w = JsonWriter.of(JsonOptions.builder().limits(maxMessageSize, 10).build());
        w.beginArray();
        for (int v : values) {
            w.writeInt32(v);
        }
        w.endArray();
        return w.toJsonString();
    }

    private static String writeInt64Array(int maxMessageSize, long... values) {
        JsonWriter w = JsonWriter.of(JsonOptions.builder().limits(maxMessageSize, 10).build());
        w.beginArray();
        for (long v : values) {
            w.writeInt64(v);
        }
        w.endArray();
        return w.toJsonString();
    }

    // ---- 7. Adaptive String-target writer (forString) parity, limits, and state atomicity ----

    @Test
    void forStringAdaptiveLatin1AndUtf16ParityAndPrettyPrint() throws Exception {
        Field cbufField = JsonWriter.class.getDeclaredField("cbuf");
        cbufField.setAccessible(true);

        // Verify pure Latin-1 stays in byte[] mode and writeTo/toUtf8Bytes transcode faithfully.
        JsonWriter latin1Only = JsonWriter.forString(JsonOptions.DEFAULT, 64);
        latin1Only.beginObject();
        latin1Only.writeFieldName("café");
        latin1Only.writeString("crème brûlée\u0001é");
        latin1Only.endObject();
        assertNull(cbufField.get(latin1Only), "Latin-1 must stay in byte[] mode");
        assertEquals("{\"café\":\"crème brûlée\\u0001é\"}", latin1Only.toJsonString());
        assertEquals(utf8(latin1Only.toJsonString()).length, latin1Only.size());
        ByteArrayOutputStream latin1Out = new ByteArrayOutputStream();
        latin1Only.writeTo(latin1Out);
        assertArrayEquals(utf8(latin1Only.toJsonString()), latin1Out.toByteArray());

        for (boolean pretty : new boolean[]{false, true}) {
            JsonOptions opts = JsonOptions.builder().prettyPrint(pretty).build();
            JsonWriter utf8W = JsonWriter.of(opts, 16);
            JsonWriter strW = JsonWriter.forString(opts, 16);

            for (JsonWriter w : new JsonWriter[]{utf8W, strW}) {
                w.beginObject();
                // Pure ASCII prefix
                w.writeRawFieldName(utf8("\"ascii\":"));
                w.writeString("hello-world-24chars-1234");
                // Latin-1 via writeFieldName/writeString stays in byte[] before promotion
                w.writeFieldName("café");
                w.writeString("crème brûlée");
                if (w == strW) {
                    assertNull(cbufField.get(strW), "must stay Latin-1 before CJK");
                }
                // Promote to char[] via CJK + Emoji
                w.writeFieldName("日本語");
                if (w == strW) {
                    assertNotNull(cbufField.get(strW), "must promote to char[] on CJK");
                }
                w.beginArray();
                w.writeString("東京🗼🚀\n\t\"\\/\u0001");
                // >= 24 chars plain, escaped, and chunk-straddling surrogate pair in char[] mode
                w.writeString("日本語の長いプレーン文字列テスト0123456789😀");
                w.writeString("a".repeat(30) + "中\n\"\\😀" + "b".repeat(10));
                w.writeString("中".repeat(255) + "😀" + "\n");
                w.writeInt32(Integer.MIN_VALUE);
                w.writeUInt32(-1);
                w.writeInt64(Long.MIN_VALUE);
                w.writeUInt64(-1L);
                w.writeFloat(Float.NaN);
                w.writeFloat(Float.POSITIVE_INFINITY);
                w.writeFloat(-3.25f);
                w.writeDouble(Double.NEGATIVE_INFINITY);
                w.writeDouble(1.2345678901234567e-120);
                w.writeBool(true);
                w.writeBool(false);
                w.writeNull();
                w.writeBytes(new byte[]{1, 2, 3, (byte) 0xFF});
                w.writeBytes(ByteBuffer.wrap(new byte[]{4, 5, 6, 7}));
                // Direct (non-heap) and read-only ByteBuffer in promoted char[] mode (tail 0, 1, 2)
                for (int len : new int[]{0, 1, 2, 3, 4, 5, 6}) {
                    ByteBuffer direct = ByteBuffer.allocateDirect(len);
                    for (int k = 0; k < len; k++) {
                        direct.put((byte) (k * 37 + 1));
                    }
                    direct.flip();
                    w.writeBytes(direct);
                    assertEquals(0, direct.position());
                    assertEquals(len, direct.limit());
                }
                ByteBuffer ro = ByteBuffer.wrap(new byte[]{10, 20, 30, 40, 50}).asReadOnlyBuffer();
                ro.position(1).limit(5);
                w.writeBytes(ro);
                assertEquals(1, ro.position());
                assertEquals(5, ro.limit());
                w.writeRawQuotedAscii(utf8("\"RAW_ENUM\""));
                w.beginObject();
                w.writeRawFieldName(utf8("\"中文键\":"));
                w.writeInt32(42);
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
                w.endArray();
                w.endObject();
            }

            assertEquals(utf8W.toJsonString(), strW.toJsonString(), "toJsonString pretty=" + pretty);
            assertArrayEquals(utf8W.toUtf8Bytes(), strW.toUtf8Bytes(), "toUtf8Bytes pretty=" + pretty);
            assertEquals(utf8W.size(), strW.size(), "size pretty=" + pretty);
            ByteArrayOutputStream outUtf8 = new ByteArrayOutputStream();
            ByteArrayOutputStream outStr = new ByteArrayOutputStream();
            utf8W.writeTo(outUtf8);
            strW.writeTo(outStr);
            assertArrayEquals(outUtf8.toByteArray(), outStr.toByteArray(), "writeTo pretty=" + pretty);
        }
    }

    @Test
    void forStringValidationAnySpiAndNoQuadraticLatin1Copies() throws Exception {
        assertThrows(NullPointerException.class, () -> JsonWriter.forString(null, 64));
        assertThrows(IllegalArgumentException.class, () -> JsonWriter.forString(JsonOptions.DEFAULT, -1));

        // Any SPI in forString: Latin-1, promoting typeUrl, promoted char[], and ENCODE_ERROR on non-object
        JsonWriter wAny = JsonWriter.forString(JsonOptions.DEFAULT, 64);
        wAny.beginArray();
        wAny.beginAnyObject("type.googleapis.com/Café");
        wAny.beginObject();
        wAny.writeFieldName("a");
        wAny.writeInt32(1);
        wAny.endObject();
        wAny.endAnyObject();
        wAny.beginAnyObject("type.googleapis.com/日本語");
        wAny.beginObject();
        wAny.writeFieldName("b");
        wAny.writeString("😀");
        wAny.endObject();
        wAny.endAnyObject();
        wAny.endArray();
        assertEquals(
            "[{\"@type\":\"type.googleapis.com/Café\",\"a\":1},{\"@type\":\"type.googleapis.com/日本語\",\"b\":\"😀\"}]",
            wAny.toJsonString());
        assertUtf8Parity(wAny, "forString Any");

        assertEncodeError(() -> {
            JsonWriter w = JsonWriter.forString(JsonOptions.DEFAULT, 64);
            w.beginAnyObject("type.googleapis.com/日本語");
            w.writeInt32(1);
        });

        // Regression test (High #1): writing 12,000 Latin-1 strings when buf.length reaches latin1MaxPos
        // must NOT trigger quadratic Arrays.copyOf shrinks; buf reference stays identical after growth.
        Field bufField = JsonWriter.class.getDeclaredField("buf");
        bufField.setAccessible(true);
        JsonOptions tightOpts = JsonOptions.builder().limits(65_536, 16).build();
        JsonWriter wBulk = JsonWriter.forString(tightOpts, 65_536);
        wBulk.beginArray();
        byte[] grownBuf = null;
        for (int i = 0; i < 12_000; i++) {
            wBulk.writeString("é");
            if (i == 200) {
                grownBuf = (byte[]) bufField.get(wBulk);
            } else if (i > 200) {
                assertSame(grownBuf, bufField.get(wBulk), "buf must not be reallocated on Latin-1 write " + i);
            }
        }
        wBulk.endArray();
        assertEquals(1 + 12_000 * 5, wBulk.size()); // '[' + 12000 * ('"' + 2B + '"' + ','/']')
        assertUtf8Parity(wBulk, "bulk Latin-1");
    }

    @Test
    void forStringSmallStartZeroAndMaxCapacity() {
        JsonWriter w0 = JsonWriter.forString(JsonOptions.DEFAULT, 0);
        w0.beginArray();
        w0.writeString("abc");
        w0.writeString("日本語😀");
        w0.endArray();
        assertEquals("[\"abc\",\"日本語😀\"]", w0.toJsonString());
        assertEquals(utf8(w0.toJsonString()).length, w0.size());

        JsonWriter wBig = JsonWriter.forString(JsonOptions.DEFAULT, Integer.MAX_VALUE);
        wBig.writeString("a".repeat(600) + "中");
        assertEquals("\"" + "a".repeat(600) + "中\"", wBig.toJsonString());
        assertEquals(605, wBig.size());
    }

    @Test
    void forStringTightUtf8LimitsLatin1AndPromotedCharModes() {
        // 1. Latin-1 mode: "é" is 2 UTF-8 bytes but 1 byte in Latin-1 buf; latin1MaxPos must track exact UTF-8 bytes!
        // ["é",12345] -> 1 + 4 + 1 + 5 + 1 = 12 UTF-8 bytes
        String expectedLatin1 = "[\"é\",12345]";
        int exactLatin1 = utf8(expectedLatin1).length;
        JsonWriter okL1 = JsonWriter.forString(JsonOptions.builder().limits(exactLatin1, 10).build(), 64);
        okL1.beginArray();
        okL1.writeString("é");
        assertEquals(5, okL1.size()); // ["é" = 1 + 1 + 2 + 1
        okL1.writeInt32(12345);
        okL1.endArray();
        assertEquals(expectedLatin1, okL1.toJsonString());
        assertEquals(exactLatin1, okL1.size());
        assertUtf8Parity(okL1, "latin1 exact");

        assertLimitExceeded(() -> {
            JsonWriter w = JsonWriter.forString(JsonOptions.builder().limits(exactLatin1 - 1, 10).build(), 64);
            w.beginArray();
            w.writeString("é");
            w.writeInt32(12345);
            w.endArray();
        });

        // Latin-1 prefix followed by every scalar/container/raw writer at exact and exact-1 UTF-8 limits
        assertForStringExactLimit("[\"é\",true]", w -> { w.beginArray(); w.writeString("é"); w.writeBool(true); w.endArray(); });
        assertForStringExactLimit("[\"é\",null]", w -> { w.beginArray(); w.writeString("é"); w.writeNull(); w.endArray(); });
        assertForStringExactLimit("[\"é\",1.5]", w -> { w.beginArray(); w.writeString("é"); w.writeDouble(1.5); w.endArray(); });
        assertForStringExactLimit("[\"é\",\"AQID\"]", w -> { w.beginArray(); w.writeString("é"); w.writeBytes(new byte[]{1, 2, 3}); w.endArray(); });
        assertForStringExactLimit("[\"é\",\"ENUM\"]", w -> { w.beginArray(); w.writeString("é"); w.writeRawQuotedAscii(utf8("\"ENUM\"")); w.endArray(); });

        // 2. Promoted char[] mode (CJK + Emoji) at tight UTF-8 limits (forcing exit from safeCharLimit = max/3)
        assertForStringExactLimit("[\"中\",12345]", w -> { w.beginArray(); w.writeString("中"); w.writeInt32(12345); w.endArray(); });
        assertForStringExactLimit("[\"😀\",true]", w -> { w.beginArray(); w.writeString("😀"); w.writeBool(true); w.endArray(); });
        assertForStringExactLimit("[\"中\",null]", w -> { w.beginArray(); w.writeString("中"); w.writeNull(); w.endArray(); });
        assertForStringExactLimit("[\"中\",3.5]", w -> { w.beginArray(); w.writeString("中"); w.writeFloat(3.5f); w.endArray(); });
        assertForStringExactLimit("[\"中\",\"-9223372036854775808\"]", w -> { w.beginArray(); w.writeString("中"); w.writeInt64(Long.MIN_VALUE); w.endArray(); });
        assertForStringExactLimit("[\"中\",\"AQID\"]", w -> { w.beginArray(); w.writeString("中"); w.writeBytes(new byte[]{1, 2, 3}); w.endArray(); });
        assertForStringExactLimit("[\"中\",\"ENUM\"]", w -> { w.beginArray(); w.writeString("中"); w.writeRawQuotedAscii(utf8("\"ENUM\"")); w.endArray(); });
        assertForStringExactLimit("{\"中\":\"\\u0001\"}", w -> { w.beginObject(); w.writeFieldName("中"); w.writeString("\u0001"); w.endObject(); });
        // Mid-string Latin-1 -> char[] promotion in both chunk and exact per-char loops
        assertForStringExactLimit("[\"éé中\"]", w -> { w.beginArray(); w.writeString("éé中"); w.endArray(); });
        assertForStringExactLimit("[\"é\\u0001é\"]", w -> { w.beginArray(); w.writeString("é\u0001é"); w.endArray(); });
        assertForStringExactLimit("[\"é\",\"éaa中\"]", w -> { w.beginArray(); w.writeString("é"); w.writeString("éaa中"); w.endArray(); });
        // Regression test: control escape \u0001 triggers `i--; break fastChunk;` inside writeQuotedStringSlowChar.
        // maxMessageSize = 54 => safeCharLimit = 18; after `["中",` pos=5, `"\"\"\"\"\u0001"` has len=5, charBudget=12 <= 18-6
        // so it enters fastChunk, writes four `\"` (dp=14), then hits `6 > 18 - 14` -> `i--; break fastChunk;`.
        JsonWriter wFastBreak = JsonWriter.forString(JsonOptions.builder().limits(54, 10).build(), 64);
        wFastBreak.beginArray();
        wFastBreak.writeString("中");
        wFastBreak.writeString("\"\"\"\"\u0001");
        wFastBreak.endArray();
        assertEquals("[\"中\",\"\\\"\\\"\\\"\\\"\\u0001\"]", wFastBreak.toJsonString());
        assertUtf8Parity(wFastBreak, "fastChunk esc=='u' break");
        assertForStringExactLimit("{\"中文\":\"😀\"}", w -> { w.beginObject(); w.writeRawFieldName(utf8("\"中文\":")); w.writeString("😀"); w.endObject(); });
    }

    @Test
    void forStringEncodeErrorPreservesWriterStateAtomicity() throws Exception {
        Field stateBitsField = JsonWriter.class.getDeclaredField("stateBits");
        stateBitsField.setAccessible(true);

        // In Latin-1 mode: ENCODE_ERROR does not transition container stateBits.
        JsonWriter w1 = JsonWriter.forString(JsonOptions.DEFAULT, 64);
        w1.beginObject();
        long s1 = (long) stateBitsField.get(w1);
        assertEncodeError(() -> w1.writeFieldName("bad\uD800"));
        assertEquals(s1, (long) stateBitsField.get(w1));
        w1.writeFieldName("ok");
        long s2 = (long) stateBitsField.get(w1);
        assertEncodeError(() -> w1.writeString("bad\uDC00"));
        assertEquals(s2, (long) stateBitsField.get(w1));
        assertThrows(IllegalStateException.class, w1::endObject);

        // In promoted char[] mode: ENCODE_ERROR does not transition container stateBits.
        JsonWriter w2 = JsonWriter.forString(JsonOptions.DEFAULT, 64);
        w2.beginObject();
        w2.writeFieldName("中");
        w2.writeString("文");
        long s3 = (long) stateBitsField.get(w2);
        assertEncodeError(() -> w2.writeFieldName("bad\uD800"));
        assertEquals(s3, (long) stateBitsField.get(w2));
        w2.writeFieldName("ok");
        long s4 = (long) stateBitsField.get(w2);
        assertEncodeError(() -> w2.writeString("bad\uD83D"));
        assertEquals(s4, (long) stateBitsField.get(w2));
        assertThrows(IllegalStateException.class, w2::endObject);

        // Array empty & non-empty in promoted char[] mode
        JsonWriter wa = JsonWriter.forString(JsonOptions.DEFAULT, 64);
        wa.beginArray();
        wa.writeString("中");
        long sa = (long) stateBitsField.get(wa);
        assertEncodeError(() -> wa.writeString("bad\uD83D"));
        assertEquals(sa, (long) stateBitsField.get(wa));
    }

    private static void assertForStringExactLimit(String expected, java.util.function.Consumer<JsonWriter> writeAction) {
        int exact = utf8(expected).length;
        JsonWriter ok = JsonWriter.forString(JsonOptions.builder().limits(exact, 10).build(), 64);
        writeAction.accept(ok);
        assertEquals(expected, ok.toJsonString(), "exact=" + exact + " for " + expected);
        assertEquals(exact, ok.size(), "size for " + expected);
        assertUtf8Parity(ok, expected);

        assertLimitExceeded(() -> {
            JsonWriter tooSmall = JsonWriter.forString(JsonOptions.builder().limits(exact - 1, 10).build(), 64);
            writeAction.accept(tooSmall);
        });
    }

    private static void assertUtf8Parity(JsonWriter writer, String label) {
        assertEquals(
            new String(writer.toUtf8Bytes(), StandardCharsets.UTF_8),
            writer.toJsonString(),
            label);
    }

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

    @Test
    void toJsonStringByteModeFallbackHandlesAsciiLatin1CjkAndEmoji() throws Exception {
        Field stringTargetField = JsonWriter.class.getDeclaredField("stringTarget");
        stringTargetField.setAccessible(true);
        Field cbufField = JsonWriter.class.getDeclaredField("cbuf");
        cbufField.setAccessible(true);

        JsonWriter writer = JsonWriter.of(JsonOptions.DEFAULT);
        assertEquals(Boolean.FALSE, stringTargetField.get(writer));

        writer.beginObject();
        writer.writeFieldName("ascii");
        writer.writeString("hello world");
        writer.writeFieldName("latin1");
        writer.writeString("café ñ ü ß");
        writer.writeFieldName("cjk");
        writer.writeString("中文日本語한국어");
        writer.writeFieldName("emoji");
        writer.writeString("😀🚀");
        writer.endObject();

        assertNull(cbufField.get(writer));
        String expected = "{\"ascii\":\"hello world\",\"latin1\":\"café ñ ü ß\","
            + "\"cjk\":\"中文日本語한국어\",\"emoji\":\"😀🚀\"}";
        assertEquals(expected, writer.toJsonString());
        assertArrayEquals(utf8(expected), writer.toUtf8Bytes());
    }

    @Test
    void compactWriteRawQuotedAsciiFastPathBoundariesAndGuards() throws Exception {
        byte[] enumA = utf8("\"ENUM_A\"");
        byte[] enumB = utf8("\"ENUM_B\"");

        // 1. Compact byte[], Latin-1 forString, and promoted char[] forString parity across
        // STATE_OBJECT_VALUE, STATE_ARRAY_EMPTY, STATE_ARRAY_NONEMPTY, and depth > 16 overflowStack.
        Field cbufField = JsonWriter.class.getDeclaredField("cbuf");
        cbufField.setAccessible(true);

        for (int mode = 0; mode < 3; mode++) {
            JsonWriter w = mode == 0
                ? JsonWriter.of()
                : JsonWriter.forString(JsonOptions.DEFAULT, 128);
            w.beginObject();
            if (mode == 2) {
                w.writeFieldName("中");
                w.writeRawQuotedAscii(enumA);
                assertNotNull(cbufField.get(w), "mode 2 must be in promoted char[] mode");
            } else {
                w.writeFieldName("k");
                w.writeRawQuotedAscii(enumA);
            }
            w.writeFieldName("arr");
            w.beginArray();
            w.writeRawQuotedAscii(enumA);
            w.writeRawQuotedAscii(enumB);
            w.endArray();
            // Deep nesting (> 16) to exercise overflowStack topState/setTopState in fast path.
            w.writeFieldName("deep");
            for (int d = 0; d < 18; d++) {
                w.beginArray();
            }
            w.writeRawQuotedAscii(enumA);
            w.writeRawQuotedAscii(enumB);
            for (int d = 0; d < 18; d++) {
                w.endArray();
            }
            w.endObject();

            String prefix = mode == 2 ? "{\"中\":\"ENUM_A\"" : "{\"k\":\"ENUM_A\"";
            String expected = prefix
                + ",\"arr\":[\"ENUM_A\",\"ENUM_B\"],\"deep\":"
                + "[".repeat(18) + "\"ENUM_A\",\"ENUM_B\"" + "]".repeat(18) + "}";
            assertEquals(expected, w.toJsonString(), "mode=" + mode);
            assertUtf8Parity(w, "mode=" + mode);
        }

        // 2. Root value, null check, pending Any guard, and protocol misuse guards (byte[] & char[]).
        JsonWriter rootW = JsonWriter.of();
        rootW.writeRawQuotedAscii(enumA);
        assertEquals("\"ENUM_A\"", rootW.toJsonString());
        assertThrows(IllegalStateException.class, () -> rootW.writeRawQuotedAscii(enumB));

        assertThrows(NullPointerException.class, () -> JsonWriter.of().writeRawQuotedAscii(null));
        assertThrows(IllegalStateException.class, () -> {
            JsonWriter w = JsonWriter.of();
            w.beginObject();
            w.writeRawQuotedAscii(enumA);
        });
        assertThrows(IllegalStateException.class, () -> {
            JsonWriter w = JsonWriter.of();
            w.beginObject();
            w.writeFieldName("a");
            w.writeRawQuotedAscii(enumA);
            w.writeRawQuotedAscii(enumB);
        });
        assertThrows(IllegalStateException.class, () -> {
            JsonWriter w = JsonWriter.forString(JsonOptions.DEFAULT, 64);
            w.beginObject();
            w.writeFieldName("中");
            w.writeRawQuotedAscii(enumA);
            w.writeRawQuotedAscii(enumB);
        });
        assertEncodeError(() -> {
            JsonWriter w = JsonWriter.of();
            w.beginAnyObject("type.googleapis.com/Test");
            w.writeRawQuotedAscii(enumA);
        });

        // 3. Exact maxMessageSize boundaries (triggers slow fallback when len == bufLimit - pos).
        // {"a":"ENUM_A"} -> value-exact 13, full 14.
        JsonWriter wExactObj = JsonWriter.of(JsonOptions.builder().limits(13, 10).build(), 13);
        wExactObj.beginObject();
        wExactObj.writeFieldName("a");
        wExactObj.writeRawQuotedAscii(enumA);
        assertEquals(13, wExactObj.size());
        assertLimitExceeded(wExactObj::endObject);
        assertLimitExceeded(() -> {
            JsonWriter w = JsonWriter.of(JsonOptions.builder().limits(12, 10).build(), 12);
            w.beginObject();
            w.writeFieldName("a");
            w.writeRawQuotedAscii(enumA);
        });

        // ["ENUM_A","ENUM_B"] -> 19 bytes exact vs 18 bytes limit exceeded.
        JsonWriter wExactArr = JsonWriter.of(JsonOptions.builder().limits(19, 10).build(), 19);
        wExactArr.beginArray();
        wExactArr.writeRawQuotedAscii(enumA);
        wExactArr.writeRawQuotedAscii(enumB);
        wExactArr.endArray();
        assertEquals("[\"ENUM_A\",\"ENUM_B\"]", wExactArr.toJsonString());
        assertLimitExceeded(() -> {
            JsonWriter w = JsonWriter.of(JsonOptions.builder().limits(18, 10).build(), 18);
            w.beginArray();
            w.writeRawQuotedAscii(enumA);
            w.writeRawQuotedAscii(enumB);
            w.endArray();
        });

        // Promoted char[] exact UTF-8 limit for object & array enum writes.
        assertForStringExactLimit("{\"中\":\"ENUM_A\"}", w -> {
            w.beginObject();
            w.writeFieldName("中");
            w.writeRawQuotedAscii(enumA);
            w.endObject();
        });
        assertForStringExactLimit("[\"中\",\"ENUM_A\",\"ENUM_B\"]", w -> {
            w.beginArray();
            w.writeString("中");
            w.writeRawQuotedAscii(enumA);
            w.writeRawQuotedAscii(enumB);
            w.endArray();
        });
    }

    @Test
    void writeQuotedStringCharEscapeAndExactBudgetSlowTail() throws Exception {
        Field cbufField = JsonWriter.class.getDeclaredField("cbuf");
        cbufField.setAccessible(true);

        // Short (< 24) and long (>= 24) plain & escaped keys/values in promoted char[] mode,
        // both within safeCharLimit and under tight maxMessageSize (writeQuotedStringCharExactSlow).
        String longPlain = "plain_key_over_24_chars_日本語😀";
        String longEscaped = "escaped_key_over_24_chars_\"\\\n\u0000_中";
        for (boolean pretty : new boolean[]{false, true}) {
            JsonOptions opts = JsonOptions.builder().prettyPrint(pretty).build();
            JsonWriter w = JsonWriter.forString(opts, 64);
            w.beginObject();
            w.writeFieldName("中");
            assertNotNull(cbufField.get(w));
            w.writeString("short\"esc\u0001");
            w.writeFieldName(longPlain);
            w.writeString(longPlain);
            w.writeFieldName(longEscaped);
            w.writeString(longEscaped);
            w.endObject();

            JsonWriter ref = JsonWriter.of(opts);
            ref.beginObject();
            ref.writeFieldName("中");
            ref.writeString("short\"esc\u0001");
            ref.writeFieldName(longPlain);
            ref.writeString(longPlain);
            ref.writeFieldName(longEscaped);
            ref.writeString(longEscaped);
            ref.endObject();
            assertEquals(ref.toJsonString(), w.toJsonString(), "pretty=" + pretty);
            assertArrayEquals(ref.toUtf8Bytes(), w.toUtf8Bytes(), "pretty=" + pretty);
        }

        // Exact UTF-8 budget slow tail on field name (suffixLen == 2) and pretty field name (suffixLen == 3).
        assertForStringExactLimit("{\"中\":1,\"a\\nb\":2}", w -> {
            w.beginObject();
            w.writeFieldName("中");
            w.writeInt32(1);
            w.writeFieldName("a\nb");
            w.writeInt32(2);
            w.endObject();
        });
        String expectedPretty = "{\n  \"中\": 1,\n  \"k\\\"\\u0000\": 2\n}";
        int exactPretty = utf8(expectedPretty).length;
        JsonWriter wPrettyOk = JsonWriter.forString(
            JsonOptions.builder().prettyPrint(true).limits(exactPretty, 10).build(), 32);
        wPrettyOk.beginObject();
        wPrettyOk.writeFieldName("中");
        wPrettyOk.writeInt32(1);
        wPrettyOk.writeFieldName("k\"\u0000");
        wPrettyOk.writeInt32(2);
        wPrettyOk.endObject();
        assertEquals(expectedPretty, wPrettyOk.toJsonString());
        assertLimitExceeded(() -> {
            JsonWriter wFail = JsonWriter.forString(
                JsonOptions.builder().prettyPrint(true).limits(exactPretty - 1, 10).build(), 32);
            wFail.beginObject();
            wFail.writeFieldName("中");
            wFail.writeInt32(1);
            wFail.writeFieldName("k\"\u0000");
            wFail.writeInt32(2);
            wFail.endObject();
        });
    }

    @Test
    void stateAndSlowMaskInvariantsAcrossPrettyPrintAnyExitsWktAndPromotion() {
        // 1. All 4 Any exit points across compact, pretty, and UTF-16 promoted modes.
        for (boolean pretty : new boolean[]{false, true}) {
            for (boolean promoted : new boolean[]{false, true}) {
                JsonOptions opts = JsonOptions.builder().prettyPrint(pretty).build();
                byte expectedMask = (pretty || promoted) ? (byte) 0x80 : 0;

                // Exit 1: beginObject consumes pendingAnyTypeUrl.
                JsonWriter w1 = promoted ? JsonWriter.forString(opts, 128) : JsonWriter.of(opts);
                w1.beginObject();
                if (promoted) {
                    w1.writeFieldName("pre");
                    w1.writeString("中文");
                    assertNotNull(w1.cbuf);
                }
                w1.writeFieldName("any");
                w1.beginAnyObject("type.googleapis.com/demo.Msg");
                assertEquals((byte) 0x80, w1.slowMask);
                assertTrue(w1.state < 0);
                w1.beginObject();
                assertEquals(expectedMask, w1.slowMask);
                assertEquals(expectedMask, (byte) (w1.state & 0x80));
                w1.writeRawAsciiFieldName(utf8("\"n\":"));
                w1.writeInt32(42);
                w1.writeRawAsciiFieldName(utf8("\"ts\":"));
                w1.writeTimestamp(2026, 4, 15, 12, 30, 45, 500, 3);
                w1.endObject();
                w1.endAnyObject();
                w1.writeRawAsciiFieldName(utf8("\"after\":"));
                w1.writeBool(true);
                w1.endObject();
                assertEquals(expectedMask, w1.slowMask);
                assertEquals((byte) (JsonWriter.STATE_ROOT_AFTER | expectedMask), w1.state);
                assertUtf8Parity(w1, "any exit 1 pretty=" + pretty + " promoted=" + promoted);

                // Exit 2: endAnyObject when delegate did not write an object.
                JsonWriter w2 = promoted ? JsonWriter.forString(opts, 128) : JsonWriter.of(opts);
                w2.beginObject();
                if (promoted) {
                    w2.writeFieldName("pre");
                    w2.writeString("中文");
                }
                w2.writeFieldName("any");
                w2.beginAnyObject("type.googleapis.com/demo.Empty");
                assertEncodeError(w2::endAnyObject);
                assertEquals(expectedMask, w2.slowMask);
                assertEquals(expectedMask, (byte) (w2.state & 0x80));
                w2.writeInt32(7);
                w2.endObject();
                assertUtf8Parity(w2, "any exit 2 pretty=" + pretty + " promoted=" + promoted);

                // Exit 3: abortAnyObject restores slowMask & state.
                JsonWriter w3 = promoted ? JsonWriter.forString(opts, 128) : JsonWriter.of(opts);
                w3.beginObject();
                if (promoted) {
                    w3.writeFieldName("pre");
                    w3.writeString("中文");
                }
                w3.writeFieldName("any");
                w3.beginAnyObject("type.googleapis.com/demo.Aborted");
                w3.abortAnyObject();
                assertEquals(expectedMask, w3.slowMask);
                assertEquals(expectedMask, (byte) (w3.state & 0x80));
                w3.writeString("recovered");
                w3.endObject();
                assertUtf8Parity(w3, "any exit 3 pretty=" + pretty + " promoted=" + promoted);

                // Exit 4: checkNoPendingAnyForNonObject (via beginArray / scalar / WKT).
                JsonWriter w4 = promoted ? JsonWriter.forString(opts, 128) : JsonWriter.of(opts);
                w4.beginObject();
                if (promoted) {
                    w4.writeFieldName("pre");
                    w4.writeString("中文");
                }
                w4.writeFieldName("any");
                w4.beginAnyObject("type.googleapis.com/demo.Bad");
                assertEncodeError(w4::beginArray);
                assertEquals(expectedMask, w4.slowMask);
                assertEquals(expectedMask, (byte) (w4.state & 0x80));
                w4.beginAnyObject("type.googleapis.com/demo.Bad2");
                assertEncodeError(() -> w4.writeDuration(false, 5L, 0, 0));
                assertEquals(expectedMask, w4.slowMask);
                assertEquals(expectedMask, (byte) (w4.state & 0x80));
                w4.writeDuration(true, 10L, 250, 3);
                w4.endObject();
                assertUtf8Parity(w4, "any exit 4 pretty=" + pretty + " promoted=" + promoted);
            }
        }

        // Promotion triggered by non-ASCII @type URL itself during beginObjectSlow.
        JsonWriter wAnyPromote = JsonWriter.forString(JsonOptions.DEFAULT, 128);
        wAnyPromote.beginAnyObject("type.googleapis.com/demo.中文");
        wAnyPromote.beginObject();
        assertNotNull(wAnyPromote.cbuf);
        assertEquals((byte) 0x80, wAnyPromote.slowMask);
        assertTrue(wAnyPromote.state < 0);
        wAnyPromote.writeRawAsciiFieldName(utf8("\"x\":"));
        wAnyPromote.writeInt32(99);
        wAnyPromote.endObject();
        wAnyPromote.endAnyObject();
        assertEquals("{\"@type\":\"type.googleapis.com/demo.中文\",\"x\":99}", wAnyPromote.toJsonString());
        assertUtf8Parity(wAnyPromote, "any typeUrl promotion");
    }

    @Test
    void utf16PromotionMidWritePreservesSlowMaskAcrossAllHotMethods() {
        // Promotion inside writeString fast path on OBJECT_VALUE, ARRAY_EMPTY, and ARRAY_NONEMPTY.
        for (int trigger : new int[]{0, 1, 2}) {
            JsonWriter w = JsonWriter.forString(JsonOptions.DEFAULT, 256);
            w.beginObject();
            if (trigger == 0) {
                w.writeRawAsciiFieldName(utf8("\"s\":"));
                w.writeString("ascii_then_中文");
            } else if (trigger == 1) {
                w.writeRawAsciiFieldName(utf8("\"a\":"));
                w.beginArray();
                w.writeString("first_中文");
                w.writeInt32(1);
                w.endArray();
            } else {
                w.writeRawAsciiFieldName(utf8("\"a\":"));
                w.beginArray();
                w.writeString("first_ascii");
                w.writeString("second_中文");
                w.writeInt32(2);
                w.endArray();
            }
            assertNull(w.buf);
            assertNotNull(w.cbuf);
            assertEquals((byte) 0x80, w.slowMask);
            assertTrue(w.state < 0);

            // Follow immediately with every hot write method; none may enter byte[] fast path (no NPE).
            w.writeRawAsciiFieldName(utf8("\"i32\":"));
            w.writeInt32(-123456);
            w.writeRawAsciiFieldName(utf8("\"u32\":"));
            w.writeUInt32(-1);
            w.writeRawAsciiFieldName(utf8("\"i64\":"));
            w.writeInt64(-9876543210L);
            w.writeRawAsciiFieldName(utf8("\"u64\":"));
            w.writeUInt64(-1L);
            w.writeRawAsciiFieldName(utf8("\"f32\":"));
            w.writeFloat(1.5f);
            w.writeRawAsciiFieldName(utf8("\"f64\":"));
            w.writeDouble(2.75d);
            w.writeRawAsciiFieldName(utf8("\"b\":"));
            w.writeBool(false);
            w.writeRawAsciiFieldName(utf8("\"str\":"));
            w.writeString("plain_after_promote");
            w.writeRawAsciiFieldName(utf8("\"en\":"));
            w.writeRawQuotedAscii(utf8("\"ENUM_OK\""));
            w.writeRawAsciiFieldName(utf8("\"ts\":"));
            w.writeTimestamp(2026, 1, 2, 3, 4, 5, 0, 0);
            w.writeRawAsciiFieldName(utf8("\"dur\":"));
            w.writeDuration(false, 60L, 0, 0);
            w.writeRawAsciiFieldName(utf8("\"arr\":"));
            JsonSpi.writeInt32Array(w, new int[]{10, 20, 30});
            w.writeRawAsciiFieldName(utf8("\"sub\":"));
            w.beginObject();
            w.writeRawAsciiFieldName(utf8("\"k\":"));
            w.writeInt32(7);
            w.endObject();
            w.endObject();

            assertUtf8Parity(w, "post-promotion trigger=" + trigger);
            assertTrue(w.toJsonString().contains("\"sub\":{\"k\":7}"));
            assertTrue(w.toJsonString().contains("\"arr\":[10,20,30]"));
            assertTrue(w.toJsonString().contains("\"ts\":\"2026-01-02T03:04:05Z\""));
            assertTrue(w.toJsonString().contains("\"dur\":\"60s\""));
        }
    }

    @Test
    void protoLimitsMaxDepthEnforcedBelowAndAboveFastStackLimit() {
        int[] maxDepths = {1, 2, 7, 15, 16, 17, 18, 32};
        for (int maxDepth : maxDepths) {
            for (boolean pretty : new boolean[]{false, true}) {
                JsonOptions opts = JsonOptions.builder().limits(64 * 1024, maxDepth).prettyPrint(pretty).build();

                // Objects: exactly maxDepth succeeds, maxDepth + 1 throws LIMIT_EXCEEDED.
                JsonWriter okObj = JsonWriter.of(opts);
                for (int d = 0; d < maxDepth; d++) {
                    okObj.beginObject();
                    if (d + 1 < maxDepth) {
                        okObj.writeRawAsciiFieldName(utf8("\"n\":"));
                    }
                }
                for (int d = 0; d < maxDepth; d++) {
                    okObj.endObject();
                }
                assertEquals(0, okObj.depth());
                assertThrows(IllegalStateException.class, okObj::beginObject);

                JsonWriter failObj = JsonWriter.of(opts);
                for (int d = 0; d < maxDepth; d++) {
                    failObj.beginObject();
                    failObj.writeRawAsciiFieldName(utf8("\"n\":"));
                }
                assertLimitExceeded(failObj::beginObject);

                // Arrays: exactly maxDepth succeeds, maxDepth + 1 throws LIMIT_EXCEEDED.
                JsonWriter okArr = JsonWriter.forString(opts, 64);
                for (int d = 0; d < maxDepth; d++) {
                    okArr.beginArray();
                }
                for (int d = 0; d < maxDepth; d++) {
                    okArr.endArray();
                }
                assertEquals(0, okArr.depth());
                assertThrows(IllegalStateException.class, okArr::beginArray);

                JsonWriter failArr = JsonWriter.forString(opts, 64);
                for (int d = 0; d < maxDepth; d++) {
                    failArr.beginArray();
                }
                assertLimitExceeded(failArr::beginArray);
            }
        }
    }

    @Test
    void rootValueSecondWriteAlwaysRejectedAcrossModesAndTypes() {
        for (boolean pretty : new boolean[]{false, true}) {
            for (boolean stringTarget : new boolean[]{false, true}) {
                JsonOptions opts = JsonOptions.builder().prettyPrint(pretty).build();

                // Root object -> second root rejected.
                JsonWriter wObj = stringTarget ? JsonWriter.forString(opts, 64) : JsonWriter.of(opts);
                wObj.beginObject();
                wObj.writeFieldName("a");
                wObj.writeString(stringTarget ? "中文" : "v");
                wObj.endObject();
                assertRootAlreadyWritten(wObj);

                // Root array -> second root rejected.
                JsonWriter wArr = stringTarget ? JsonWriter.forString(opts, 64) : JsonWriter.of(opts);
                wArr.beginArray();
                wArr.writeInt32(1);
                wArr.endArray();
                assertRootAlreadyWritten(wArr);

                // Root WKT Timestamp -> second root rejected.
                JsonWriter wTs = stringTarget ? JsonWriter.forString(opts, 64) : JsonWriter.of(opts);
                wTs.writeTimestamp(2026, 6, 1, 0, 0, 0, 0, 0);
                assertRootAlreadyWritten(wTs);

                // Root WKT Duration -> second root rejected.
                JsonWriter wDur = stringTarget ? JsonWriter.forString(opts, 64) : JsonWriter.of(opts);
                wDur.writeDuration(false, 1L, 0, 0);
                assertRootAlreadyWritten(wDur);
            }
        }
    }

    private static void assertRootAlreadyWritten(JsonWriter w) {
        assertThrows(IllegalStateException.class, w::beginObject);
        assertThrows(IllegalStateException.class, w::beginArray);
        assertThrows(IllegalStateException.class, () -> w.writeInt32(1));
        assertThrows(IllegalStateException.class, () -> w.writeString("x"));
        assertThrows(IllegalStateException.class, () -> w.writeBool(true));
        assertThrows(IllegalStateException.class, () -> w.writeDouble(1.0));
        assertThrows(IllegalStateException.class, w::writeNull);
        assertThrows(IllegalStateException.class, () -> w.writeTimestamp(2026, 1, 1, 0, 0, 0, 0, 0));
        assertThrows(IllegalStateException.class, () -> w.writeDuration(false, 1L, 0, 0));
        assertThrows(IllegalStateException.class, () -> w.beginAnyObject("type.googleapis.com/demo.X"));
    }

    @Test
    void utf16StagedDelayedExpansionAcrossAllEntryPaths() throws Exception {
        // 1. First character immediately non-ASCII (expectUtf16 = true and dynamic promotion):
        //    hint < 512 uses direct char[] mode (no StringBuilder); hint >= 512 uses staged StringBuilder.
        for (boolean expectUtf16 : new boolean[]{false, true}) {
            for (int hint : new int[]{64, 300, 1024}) {
                JsonWriter w = JsonWriter.forString(JsonOptions.DEFAULT, hint, expectUtf16);
                boolean expectDirect = hint < 512;
                if (expectUtf16) {
                    assertNull(w.buf);
                    assertNotNull(w.cbuf);
                    assertNull(w.sb);
                    assertFalse(w.sbExpanded);
                    assertEquals(expectDirect, w.directCharMode);
                }
                w.writeString("你好世界");
                assertEquals("\"你好世界\"", w.toJsonString());
                if (expectDirect) {
                    assertTrue(w.directCharMode);
                    assertNull(w.sb);
                    assertFalse(w.sbExpanded);
                } else {
                    assertFalse(w.directCharMode);
                    assertTrue(w.sbExpanded);
                    assertNotNull(w.sb);
                    assertTrue(w.sb.capacity() >= hint, "sb capacity should expand to hint=" + hint);
                }
                assertUtf8Parity(w, "root non-ASCII expectUtf16=" + expectUtf16 + " hint=" + hint);
            }
        }

        // 2. Leading pure ASCII > 256 chars flushes to Latin-1 sb with sbExpanded == false,
        //    then expands to sizeHint on first >0xFF char via short string, long string (>=24),
        //    escaped string, or non-ASCII raw field name.
        String ascii300 = "a".repeat(300);
        int bigHint = 2048;

        // 2a. Trigger via short string (< 24).
        JsonWriter wShort = JsonWriter.forString(JsonOptions.DEFAULT, bigHint, true);
        wShort.beginObject();
        wShort.writeFieldName("p");
        wShort.writeString(ascii300);
        assertNotNull(wShort.sb);
        assertFalse(wShort.sbExpanded, "pure ASCII prefix >256 must keep sbExpanded=false");
        assertTrue(wShort.sb.capacity() < bigHint, "Latin-1 sb must not pre-allocate bigHint");
        wShort.writeFieldName("u");
        wShort.writeString("中文");
        assertTrue(wShort.sbExpanded);
        assertTrue(wShort.sb.capacity() >= bigHint);
        wShort.endObject();
        assertEquals("{\"p\":\"" + ascii300 + "\",\"u\":\"中文\"}", wShort.toJsonString());
        assertUtf8Parity(wShort, "leading >256 ASCII then short UTF-16");

        // 2b. Trigger via long string (>= 24) with mid-string >0xFF.
        String longMidUtf16 = "prefix-ascii-0123456789-".repeat(2) + "中文🚀" + "-tail-ascii-0123456789";
        JsonWriter wLong = JsonWriter.forString(JsonOptions.DEFAULT, bigHint, true);
        wLong.beginObject();
        wLong.writeFieldName("p");
        wLong.writeString(ascii300);
        assertFalse(wLong.sbExpanded);
        wLong.writeFieldName("u");
        wLong.writeString(longMidUtf16);
        assertTrue(wLong.sbExpanded);
        assertTrue(wLong.sb.capacity() >= bigHint);
        wLong.endObject();
        assertEquals("{\"p\":\"" + ascii300 + "\",\"u\":\"" + longMidUtf16 + "\"}", wLong.toJsonString());
        assertUtf8Parity(wLong, "leading >256 ASCII then long UTF-16");

        // 2c. Trigger via long string (>= 24) BEFORE any flush (sb == null -> insert fast-path).
        JsonWriter wLongDirect = JsonWriter.forString(JsonOptions.DEFAULT, bigHint, true);
        wLongDirect.beginObject();
        wLongDirect.writeFieldName("head");
        wLongDirect.writeString("ascii");
        assertNull(wLongDirect.sb);
        assertFalse(wLongDirect.sbExpanded);
        wLongDirect.writeFieldName("body");
        wLongDirect.writeString(longMidUtf16);
        assertTrue(wLongDirect.sbExpanded);
        assertTrue(wLongDirect.sb.capacity() >= bigHint);
        wLongDirect.endObject();
        assertEquals("{\"head\":\"ascii\",\"body\":\"" + longMidUtf16 + "\"}", wLongDirect.toJsonString());
        assertUtf8Parity(wLongDirect, "sb==null long mid UTF-16 insert path");

        // 2d. Trigger via escaped string containing >0xFF.
        JsonWriter wEsc = JsonWriter.forString(JsonOptions.DEFAULT, bigHint, true);
        wEsc.beginObject();
        wEsc.writeFieldName("p");
        wEsc.writeString(ascii300);
        assertFalse(wEsc.sbExpanded);
        wEsc.writeFieldName("e");
        wEsc.writeString("line1\n中\t文\u0001");
        assertTrue(wEsc.sbExpanded);
        assertTrue(wEsc.sb.capacity() >= bigHint);
        wEsc.endObject();
        assertEquals("{\"p\":\"" + ascii300 + "\",\"e\":\"line1\\n中\\t文\\u0001\"}", wEsc.toJsonString());
        assertUtf8Parity(wEsc, "leading >256 ASCII then escaped UTF-16");

        // 2e. Trigger via non-ASCII UTF-8 raw field name (>0xFF).
        JsonWriter wRawKey = JsonWriter.forString(JsonOptions.DEFAULT, bigHint, true);
        wRawKey.beginObject();
        wRawKey.writeFieldName("p");
        wRawKey.writeString(ascii300);
        assertFalse(wRawKey.sbExpanded);
        wRawKey.writeRawFieldName(utf8("\"名称\":"));
        assertTrue(wRawKey.sbExpanded);
        assertTrue(wRawKey.sb.capacity() >= bigHint);
        wRawKey.writeInt32(7);
        wRawKey.endObject();
        assertEquals("{\"p\":\"" + ascii300 + "\",\"名称\":7}", wRawKey.toJsonString());
        assertUtf8Parity(wRawKey, "leading >256 ASCII then raw UTF-16 key");

        // 2f. Dynamic promotion after >256 Latin-1 bytes in byte[] buf.
        JsonWriter wDyn = JsonWriter.forString(JsonOptions.DEFAULT, bigHint, false);
        wDyn.beginObject();
        wDyn.writeFieldName("p");
        wDyn.writeString("café-".repeat(80)); // 400 Latin-1 chars -> stays in byte[] buf
        assertNotNull(wDyn.buf);
        assertNull(wDyn.cbuf);
        wDyn.writeFieldName("u");
        wDyn.writeString("你好");
        assertNull(wDyn.buf);
        assertNotNull(wDyn.cbuf);
        assertTrue(wDyn.sbExpanded);
        wDyn.endObject();
        assertEquals("{\"p\":\"" + "café-".repeat(80) + "\",\"u\":\"你好\"}", wDyn.toJsonString());
        assertUtf8Parity(wDyn, "dynamic promotion after >256 Latin-1 bytes");
    }

    @Test
    void utf16ExpectedButPureLatin1ReturnsExactStringAndUtf8() throws Exception {
        // Short (<= staging block, sb stays null).
        for (int hint : new int[]{64, 300, 1024}) {
            JsonWriter w = JsonWriter.forString(JsonOptions.DEFAULT, hint, true);
            w.beginObject();
            w.writeFieldName("k");
            w.writeString("café");
            w.endObject();
            assertNull(w.sb);
            assertFalse(w.sbExpanded);
            String expected = "{\"k\":\"café\"}";
            assertEquals(expected, w.toJsonString());
            assertEquals(expected.getBytes(StandardCharsets.UTF_8).length, w.size());
            assertUtf8Parity(w, "expectUtf16 short pure Latin-1 hint=" + hint);
        }

        // Long (> 256 chars, sb stays Latin-1 and sbExpanded remains false).
        String longLatin1 = "hello-café-résumé-0123456789-".repeat(15);
        JsonWriter wLong = JsonWriter.forString(JsonOptions.DEFAULT, 2048, true);
        wLong.beginObject();
        wLong.writeFieldName("a");
        wLong.writeString(longLatin1);
        wLong.writeFieldName("n");
        wLong.writeInt32(42);
        wLong.endObject();
        assertNotNull(wLong.sb);
        assertFalse(wLong.sbExpanded);
        String expectedLong = "{\"a\":\"" + longLatin1 + "\",\"n\":42}";
        assertEquals(expectedLong, wLong.toJsonString());
        assertEquals(expectedLong.getBytes(StandardCharsets.UTF_8).length, wLong.size());
        assertUtf8Parity(wLong, "expectUtf16 long pure Latin-1");
    }

    @Test
    void utf16StagingBoundariesEscapesSurrogatesAndChunkedOperations() throws Exception {
        // Test both small direct-write mode (hint < 512 -> UTF16_MIN_DIRECT_CAPACITY = 64) and standard staging block (hint >= 512 -> 256).
        for (int hint : new int[]{128, 1024}) {
            // Exact chunk boundary lengths: 31/32/33 and 255/256/257.
            for (int len : new int[]{0, 1, 23, 24, 31, 32, 33, 63, 64, 65, 255, 256, 257, 513}) {
                String payload = "中".repeat(len);
                JsonWriter w = JsonWriter.forString(JsonOptions.DEFAULT, hint, true);
                w.beginObject();
                w.writeFieldName("v");
                w.writeString(payload);
                w.endObject();
                assertEquals("{\"v\":\"" + payload + "\"}", w.toJsonString());
                assertUtf8Parity(w, "boundary len=" + len + " hint=" + hint);
            }

            // Surrogate pairs straddling staging boundaries (32 and 256).
            for (int prefixLen : new int[]{29, 30, 31, 32, 253, 254, 255, 256}) {
                String str = "a".repeat(prefixLen) + "🚀😀" + "b".repeat(10);
                JsonWriter w = JsonWriter.forString(JsonOptions.DEFAULT, hint, true);
                w.beginObject();
                w.writeFieldName("lead");
                w.writeString("中"); // force sbExpanded == true to exercise chunked getChars validator
                w.writeFieldName("s");
                w.writeString(str);
                w.endObject();
                assertEquals("{\"lead\":\"中\",\"s\":\"" + str + "\"}", w.toJsonString());
                assertUtf8Parity(w, "surrogate straddle prefix=" + prefixLen + " hint=" + hint);
            }

            // Unpaired surrogates straddling boundary must still throw ENCODE_ERROR.
            for (int prefixLen : new int[]{31, 255}) {
                String badHigh = "a".repeat(prefixLen) + "\uD83D" + "b".repeat(10);
                String badLow = "a".repeat(prefixLen) + "\uDE80" + "b".repeat(10);
                for (String bad : List.of(badHigh, badLow)) {
                    JsonWriter w = JsonWriter.forString(JsonOptions.DEFAULT, hint, true);
                    w.beginObject();
                    w.writeFieldName("lead");
                    w.writeString("中");
                    w.writeFieldName("bad");
                    ProtoException ex = assertThrows(ProtoException.class, () -> w.writeString(bad));
                    assertEquals(ProtoException.Kind.ENCODE_ERROR, ex.kind());
                }
            }

            // Escapes across staging boundary.
            String escapedInput = "x".repeat(30) + "\"\\\b\f\n\r\t\u0000\u001F中🚀" + "y".repeat(260) + "\n\"";
            String escapedExpected = "x".repeat(30)
                + "\\\"\\\\\\b\\f\\n\\r\\t\\u0000\\u001f中🚀"
                + "y".repeat(260)
                + "\\n\\\"";
            JsonWriter wEsc = JsonWriter.forString(JsonOptions.DEFAULT, hint, true);
            wEsc.writeString(escapedInput);
            assertEquals("\"" + escapedExpected + "\"", wEsc.toJsonString());
            assertUtf8Parity(wEsc, "escapes across staging boundary hint=" + hint);

            // Chunked Base64 (byte[], heap ByteBuffer, direct ByteBuffer) > 256 chars + WKT Timestamp/Duration.
            byte[] rawBytes = new byte[257];
            for (int i = 0; i < rawBytes.length; i++) {
                rawBytes[i] = (byte) (i * 13 + 5);
            }
            ByteBuffer directBuf = ByteBuffer.allocateDirect(rawBytes.length);
            directBuf.put(rawBytes).flip();
            ByteBuffer heapBuf = ByteBuffer.wrap(rawBytes.clone());

            JsonWriter wChunked = JsonWriter.forString(JsonOptions.DEFAULT, hint, true);
            JsonWriter wRef = JsonWriter.of();
            for (JsonWriter w : List.of(wChunked, wRef)) {
                w.beginObject();
                w.writeFieldName("cjk");
                w.writeString("中文");
                w.writeFieldName("arr");
                w.writeBytes(rawBytes);
                w.writeFieldName("heap");
                w.writeBytes(heapBuf);
                w.writeFieldName("direct");
                w.writeBytes(directBuf);
                w.writeFieldName("ts");
                w.writeTimestamp(9999, 12, 31, 23, 59, 59, 999_999_999, 9);
                w.writeFieldName("dur");
                w.writeDuration(true, 315_576_000_000L, 999_999_999, 9);
                w.writeFieldName("arrTs");
                w.beginArray();
                w.writeTimestamp(2026, 1, 2, 3, 4, 5, 123_456_789, 9);
                w.writeTimestamp(9999, 12, 31, 23, 59, 59, 999_999_999, 9);
                w.endArray();
                w.writeRawAsciiFieldName(utf8("\"" + "k".repeat(300) + "\":"));
                w.writeRawQuotedAscii(utf8("\"" + "E".repeat(300) + "\""));
                w.endObject();
            }
            assertEquals(0, directBuf.position());
            assertEquals(rawBytes.length, directBuf.limit());
            assertEquals(wRef.toJsonString(), wChunked.toJsonString());
            assertUtf8Parity(wChunked, "chunked base64/wkt/long-key hint=" + hint);
        }

        // Deep prettyPrint indentation (> 64 spaces) in UTF-16 mode.
        JsonOptions deepPretty = JsonOptions.builder().prettyPrint(true).limits(65_536, 64).build();
        JsonWriter wPretty = JsonWriter.forString(deepPretty, 128, true);
        JsonWriter wPrettyRef = JsonWriter.of(deepPretty);
        for (JsonWriter w : List.of(wPretty, wPrettyRef)) {
            for (int d = 0; d < 40; d++) {
                w.beginObject();
                w.writeFieldName("n");
            }
            w.writeString("深层中文🚀");
            for (int d = 0; d < 40; d++) {
                w.endObject();
            }
        }
        assertEquals(wPrettyRef.toJsonString(), wPretty.toJsonString());
        assertUtf8Parity(wPretty, "deep prettyPrint UTF-16");
    }

    @Test
    void utf16PromotedSizeToUtf8BytesWriteToAndExactMaxMessageSize() throws Exception {
        // Test exact UTF-8 byte maxMessageSize across expectUtf16=true and dynamic promotion,
        // including outputs spanning sb + cbuf[0..pos).
        String longCjk = "中文测试".repeat(80); // 320 chars = 960 UTF-8 bytes
        String expectedJson = "{\"a\":\"cafe\u00e9\",\"b\":\"" + longCjk + "\",\"c\":\"🚀\"}";
        byte[] expectedUtf8 = expectedJson.getBytes(StandardCharsets.UTF_8);

        for (boolean expectUtf16 : new boolean[]{false, true}) {
            for (int hint : new int[]{64, 1024}) {
                // Exact maxMessageSize succeeds.
                JsonOptions exactOpts = JsonOptions.builder().limits(expectedUtf8.length, 16).build();
                JsonWriter ok = JsonWriter.forString(exactOpts, hint, expectUtf16);
                ok.beginObject();
                ok.writeFieldName("a");
                ok.writeString("cafe\u00e9");
                ok.writeFieldName("b");
                ok.writeString(longCjk);
                ok.writeFieldName("c");
                ok.writeString("🚀");
                ok.endObject();

                // Verify idempotency of size(), toUtf8Bytes(), writeTo(OutputStream), toJsonString()
                // both before and after toJsonString() flushes cbuf into sb.
                assertEquals(expectedUtf8.length, ok.size());
                assertArrayEquals(expectedUtf8, ok.toUtf8Bytes());
                ByteArrayOutputStream out1 = new ByteArrayOutputStream();
                ok.writeTo(out1);
                assertArrayEquals(expectedUtf8, out1.toByteArray());
                assertEquals(expectedJson, ok.toJsonString());
                assertEquals(expectedUtf8.length, ok.size());
                assertArrayEquals(expectedUtf8, ok.toUtf8Bytes());
                ByteArrayOutputStream out2 = new ByteArrayOutputStream();
                ok.writeTo(out2);
                assertArrayEquals(expectedUtf8, out2.toByteArray());
                assertEquals(expectedJson, ok.toJsonString());

                // maxMessageSize - 1 throws LIMIT_EXCEEDED.
                JsonOptions tooTight = JsonOptions.builder().limits(expectedUtf8.length - 1, 16).build();
                assertLimitExceeded(() -> {
                    JsonWriter fail = JsonWriter.forString(tooTight, hint, expectUtf16);
                    fail.beginObject();
                    fail.writeFieldName("a");
                    fail.writeString("cafe\u00e9");
                    fail.writeFieldName("b");
                    fail.writeString(longCjk);
                    fail.writeFieldName("c");
                    fail.writeString("🚀");
                    fail.endObject();
                });
            }
        }
    }

    @Test
    void utf16SmallDirectModeNormalOverflowEscapesSurrogatesFloatsAndExactLimits() throws Exception {
        // 1. Normal small UTF-16 payload (hint < 512): short strings (<24), long CJK (>=24),
        //    escapes, surrogate pairs, ints, floats, doubles -> stays in directCharMode with sb == null.
        String longCjk = "中文内容测试数据".repeat(16); // 128 chars
        for (boolean expectUtf16 : new boolean[]{false, true}) {
            JsonWriter w = JsonWriter.forString(JsonOptions.DEFAULT, 320, expectUtf16);
            JsonWriter ref = JsonWriter.of();
            for (JsonWriter cur : List.of(w, ref)) {
                cur.beginObject();
                cur.writeRawAsciiFieldName(utf8("\"id\":"));
                cur.writeInt32(7);
                cur.writeRawAsciiFieldName(utf8("\"neg\":"));
                cur.writeInt32(-42);
                cur.writeRawAsciiFieldName(utf8("\"score\":"));
                cur.writeDouble(-0.0d);
                cur.writeRawAsciiFieldName(utf8("\"ratio\":"));
                cur.writeFloat(1.25e-5f);
                cur.writeRawAsciiFieldName(utf8("\"short\":"));
                cur.writeString("你好🚀");
                cur.writeRawAsciiFieldName(utf8("\"escaped\":"));
                cur.writeString("a\"b\\c\n中\u0001😀");
                cur.writeRawAsciiFieldName(utf8("\"bio\":"));
                cur.writeString(longCjk);
                cur.endObject();
            }
            assertTrue(w.directCharMode, "normal small UTF-16 must remain in directCharMode");
            assertNull(w.sb, "normal small UTF-16 must not allocate StringBuilder");
            String expected = ref.toJsonString();
            assertEquals(expected, w.toJsonString());
            assertEquals(expected.getBytes(StandardCharsets.UTF_8).length, w.size());
            assertUtf8Parity(w, "small direct mode expectUtf16=" + expectUtf16);
        }

        // 2. Underestimated small UTF-16 (hint = 64) overflowing via long string, short strings,
        //    escapes, and scalars -> safely transitions to StringBuilder (directCharMode == false).
        for (int trigger = 0; trigger < 4; trigger++) {
            JsonWriter w = JsonWriter.forString(JsonOptions.DEFAULT, 64, true);
            JsonWriter ref = JsonWriter.of();
            assertTrue(w.directCharMode);
            for (JsonWriter cur : List.of(w, ref)) {
                cur.beginObject();
                cur.writeRawAsciiFieldName(utf8("\"lead\":"));
                cur.writeString("中文");
                if (trigger == 0) {
                    // Overflow via long plain string (>= 24).
                    cur.writeRawAsciiFieldName(utf8("\"long\":"));
                    cur.writeString("测试🚀".repeat(40));
                } else if (trigger == 1) {
                    // Overflow via repeated short strings (< 24) and floats/doubles across cbuf boundary.
                    cur.writeRawAsciiFieldName(utf8("\"arr\":"));
                    cur.beginArray();
                    for (int i = 0; i < 12; i++) {
                        cur.writeString("项" + i);
                        cur.writeDouble(i == 0 ? Double.MIN_VALUE : (i == 1 ? Double.MAX_VALUE : i * 0.1d));
                        cur.writeFloat(i == 0 ? Float.MIN_VALUE : (i == 1 ? Float.MAX_VALUE : i * 0.5f));
                    }
                    cur.endArray();
                } else if (trigger == 2) {
                    // Overflow via escaped string + surrogate pairs.
                    cur.writeRawAsciiFieldName(utf8("\"esc\":"));
                    cur.writeString("line\n\t\"\\中🚀\u0007".repeat(15));
                } else {
                    // Overflow via non-ASCII raw field name.
                    cur.writeRawFieldName(utf8("\"" + "键".repeat(30) + "\":"));
                    cur.writeString("值".repeat(30));
                }
                cur.endObject();
            }
            assertFalse(w.directCharMode, "overflowed small UTF-16 must transition out of directCharMode, trigger=" + trigger);
            assertNotNull(w.sb, "overflowed small UTF-16 must spill to StringBuilder, trigger=" + trigger);
            String expected = ref.toJsonString();
            assertEquals(expected, w.toJsonString());
            assertEquals(expected.getBytes(StandardCharsets.UTF_8).length, w.size());
            assertUtf8Parity(w, "small direct overflow trigger=" + trigger);
        }

        // 3. Exact maxMessageSize in directCharMode (no overflow into sb).
        String smallDirectExpected = "{\"k\":\"你好世界🚀\"}";
        byte[] smallDirectUtf8 = smallDirectExpected.getBytes(StandardCharsets.UTF_8);
        JsonOptions exactDirectOpts = JsonOptions.builder().limits(smallDirectUtf8.length, 16).build();
        JsonWriter okDirect = JsonWriter.forString(exactDirectOpts, 128, true);
        okDirect.beginObject();
        okDirect.writeFieldName("k");
        okDirect.writeString("你好世界🚀");
        okDirect.endObject();
        assertTrue(okDirect.directCharMode);
        assertNull(okDirect.sb);
        assertEquals(smallDirectUtf8.length, okDirect.size());
        assertArrayEquals(smallDirectUtf8, okDirect.toUtf8Bytes());
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        okDirect.writeTo(baos);
        assertArrayEquals(smallDirectUtf8, baos.toByteArray());
        assertEquals(smallDirectExpected, okDirect.toJsonString());

        JsonOptions tightDirectOpts = JsonOptions.builder().limits(smallDirectUtf8.length - 1, 16).build();
        assertLimitExceeded(() -> {
            JsonWriter fail = JsonWriter.forString(tightDirectOpts, 128, true);
            fail.beginObject();
            fail.writeFieldName("k");
            fail.writeString("你好世界🚀");
            fail.endObject();
        });

        // 4. Unpaired surrogates rejected in directCharMode for both < 24 and >= 24 strings.
        for (String bad : List.of("a\uD83Db", "a\uDE80b", "x".repeat(30) + "\uD83D" + "y".repeat(5))) {
            JsonWriter w = JsonWriter.forString(JsonOptions.DEFAULT, 256, true);
            w.beginObject();
            w.writeFieldName("bad");
            ProtoException ex = assertThrows(ProtoException.class, () -> w.writeString(bad));
            assertEquals(ProtoException.Kind.ENCODE_ERROR, ex.kind());
        }
    }

    @Test
    void compactWriteFieldNameFastPathEscapesPromotionAndBoundaries() {
        // 1. Compact ASCII, empty key, escaped key, Latin-1 key, and UTF-16 promotion mid-object.
        for (boolean stringTarget : new boolean[] {false, true}) {
            JsonWriter w = stringTarget
                ? JsonWriter.forString(JsonOptions.DEFAULT, 256, false)
                : JsonWriter.of(JsonOptions.DEFAULT, 256);
            w.beginObject();
            w.writeFieldName("");
            w.writeInt32(0);
            w.writeFieldName("plainKey");
            w.writeInt32(1);
            w.writeFieldName("esc\"\\\n\tkey");
            w.writeInt32(2);
            w.writeFieldName("caf\u00e9");
            w.writeInt32(3);
            w.writeFieldName("中键🚀");
            w.writeInt32(4);
            w.writeFieldName("afterPromo");
            w.writeString("ok");
            w.endObject();
            String expected =
                "{\"\":0,\"plainKey\":1,\"esc\\\"\\\\\\n\\tkey\":2,\"caf\u00e9\":3,\"中键🚀\":4,\"afterPromo\":\"ok\"}";
            assertEquals(expected, w.toJsonString());
            assertUtf8Parity(w, "writeFieldName stringTarget=" + stringTarget);
        }

        // 2. Exact maxMessageSize boundary on both first and second field names.
        String exact = "{\"ab\":1,\"cd\":2}";
        byte[] exactUtf8 = exact.getBytes(StandardCharsets.UTF_8);
        JsonOptions exactOpts = JsonOptions.builder().limits(exactUtf8.length, 16).build();
        JsonWriter ok = JsonWriter.of(exactOpts, exactUtf8.length);
        ok.beginObject();
        ok.writeFieldName("ab");
        ok.writeInt32(1);
        ok.writeFieldName("cd");
        ok.writeInt32(2);
        ok.endObject();
        assertArrayEquals(exactUtf8, ok.toUtf8Bytes());

        JsonOptions tightOpts = JsonOptions.builder().limits(exactUtf8.length - 1, 16).build();
        assertLimitExceeded(() -> {
            JsonWriter fail = JsonWriter.of(tightOpts, exactUtf8.length - 1);
            fail.beginObject();
            fail.writeFieldName("ab");
            fail.writeInt32(1);
            fail.writeFieldName("cd");
            fail.writeInt32(2);
            fail.endObject();
        });

        // 3. Invalid states (root, after key, inside array) and unpaired surrogates still rejected.
        JsonWriter root = JsonWriter.of();
        assertThrows(IllegalStateException.class, () -> root.writeFieldName("k"));
        JsonWriter arr = JsonWriter.of();
        arr.beginArray();
        assertThrows(IllegalStateException.class, () -> arr.writeFieldName("k"));
        JsonWriter dupKey = JsonWriter.of();
        dupKey.beginObject();
        dupKey.writeFieldName("k");
        assertThrows(IllegalStateException.class, () -> dupKey.writeFieldName("k2"));
        JsonWriter badKey = JsonWriter.forString(JsonOptions.DEFAULT, 128, false);
        badKey.beginObject();
        assertEncodeError(() -> badKey.writeFieldName("bad\uD83Dkey"));
    }

    @Test
    void nullStringAndFieldNameAlwaysThrowNpe() {
        // Valid positions.
        assertThrows(NullPointerException.class, () -> JsonWriter.of().writeString(null));
        assertThrows(NullPointerException.class, () -> JsonWriter.forString(JsonOptions.DEFAULT, 128, false).writeString(null));
        JsonWriter objForNullKey = JsonWriter.of();
        objForNullKey.beginObject();
        assertThrows(NullPointerException.class, () -> objForNullKey.writeFieldName(null));

        // Illegal positions still reject null with NullPointerException.
        assertThrows(NullPointerException.class, () -> JsonWriter.of().writeFieldName(null));
        assertThrows(NullPointerException.class, () -> JsonWriter.forString(JsonOptions.DEFAULT, 128, false).writeFieldName(null));

        JsonWriter objMissingKey = JsonWriter.of();
        objMissingKey.beginObject();
        assertThrows(NullPointerException.class, () -> objMissingKey.writeString(null));

        JsonWriter strObjMissingKey = JsonWriter.forString(JsonOptions.DEFAULT, 128, false);
        strObjMissingKey.beginObject();
        assertThrows(NullPointerException.class, () -> strObjMissingKey.writeString(null));
    }

    @Test
    void directCharModeArrayNonEmptyLongStringEscapeFallback() {
        JsonWriter w = JsonWriter.forString(JsonOptions.DEFAULT, 512, false);
        w.beginArray();
        w.writeString("first");
        String longWithQuote = "abcdefghijklmnopqrstuvwxyz\"0123456789";
        String longWithControl = "abcdefghijklmnopqrstuvwxyz\n0123456789";
        String longWithBackslash = "abcdefghijklmnopqrstuvwxyz\\0123456789";
        String longPlain = "abcdefghijklmnopqrstuvwxyz0123456789";
        w.writeString(longWithQuote);
        w.writeString(longWithControl);
        w.writeString(longWithBackslash);
        w.writeString(longPlain);
        w.endArray();
        String expected = "[\"first\","
            + "\"abcdefghijklmnopqrstuvwxyz\\\"0123456789\","
            + "\"abcdefghijklmnopqrstuvwxyz\\n0123456789\","
            + "\"abcdefghijklmnopqrstuvwxyz\\\\0123456789\","
            + "\"abcdefghijklmnopqrstuvwxyz0123456789\"]";
        assertEquals(expected, w.toJsonString());
        assertUtf8Parity(w, "directCharMode STATE_ARRAY_NONEMPTY long escape fallback");
    }

    @Test
    void prettyCharObjectValueFastPathsFusedFieldNamesAndDeepFallback() throws Exception {
        JsonOptions prettyOpts = JsonOptions.builder().prettyPrint(true).limits(1_048_576, 64).build();

        // 1. Pretty UTF-16 object values (int32/uint32/int64/uint64/float/double/bool/enum/WKT/string)
        //    across directCharMode (hint=300), large staging (hint=4096 -> cbuf.length=2048),
        //    and dynamic Latin-1 -> UTF-16 promotion (expectUtf16=false), including staging wraparound.
        for (int mode = 0; mode < 3; mode++) {
            boolean expectUtf16 = mode != 2;
            int hint = mode == 0 ? 300 : 4096;
            JsonWriter w = JsonWriter.forString(prettyOpts, hint, expectUtf16);
            JsonWriter ref = JsonWriter.of(prettyOpts);
            if (mode == 1) {
                assertEquals(2048, w.cbuf.length, "pretty large UTF-16 staging must be 2048 chars");
            }
            for (JsonWriter cur : List.of(w, ref)) {
                cur.beginObject();
                cur.writeRawAsciiFieldName(utf8("\"lead\":"));
                cur.writeString("你好🚀"); // short (<24) CJK + surrogate in STATE_OBJECT_VALUE
                cur.writeRawAsciiFieldName(utf8("\"empty\":"));
                cur.writeString("");
                cur.writeRawAsciiFieldName(utf8("\"shortEsc\":"));
                cur.writeString("a\"b\\c\n\u0001中"); // <24 with escapes
                cur.writeRawAsciiFieldName(utf8("\"longPlain\":"));
                cur.writeString("长文本内容测试0123456789abcdefghijklmnopqrstuvwxyz"); // >=24 plain
                cur.writeRawAsciiFieldName(utf8("\"longEsc\":"));
                cur.writeString("01234567890123456789012345\"\\\t中🚀"); // >=24 escaped
                cur.writeRawAsciiFieldName(utf8("\"i32Min\":"));
                cur.writeInt32(Integer.MIN_VALUE);
                cur.writeRawAsciiFieldName(utf8("\"i32Neg\":"));
                cur.writeInt32(-99);
                cur.writeRawAsciiFieldName(utf8("\"i32Zero\":"));
                cur.writeInt32(0);
                cur.writeRawAsciiFieldName(utf8("\"i32Max\":"));
                cur.writeInt32(Integer.MAX_VALUE);
                cur.writeRawAsciiFieldName(utf8("\"u32Max\":"));
                cur.writeUInt32(-1);
                cur.writeRawAsciiFieldName(utf8("\"i64Min\":"));
                cur.writeInt64(Long.MIN_VALUE);
                cur.writeRawAsciiFieldName(utf8("\"u64Max\":"));
                cur.writeUInt64(-1L);
                cur.writeRawAsciiFieldName(utf8("\"fVal\":"));
                cur.writeFloat(-0.0f);
                cur.writeRawAsciiFieldName(utf8("\"fNaN\":"));
                cur.writeFloat(Float.NaN);
                cur.writeRawAsciiFieldName(utf8("\"dVal\":"));
                cur.writeDouble(3.141592653589793d);
                cur.writeRawAsciiFieldName(utf8("\"dInf\":"));
                cur.writeDouble(Double.NEGATIVE_INFINITY);
                cur.writeRawAsciiFieldName(utf8("\"bTrue\":"));
                cur.writeBool(true);
                cur.writeRawAsciiFieldName(utf8("\"bFalse\":"));
                cur.writeBool(false);
                cur.writeRawAsciiFieldName(utf8("\"enumVal\":"));
                cur.writeRawQuotedAscii(utf8("\"STATUS_ACTIVE\""));
                cur.writeRawAsciiFieldName(utf8("\"ts\":"));
                cur.writeTimestamp(2026, 12, 30, 17, 30, 0, 123_000_000, 3);
                cur.writeRawAsciiFieldName(utf8("\"dur\":"));
                cur.writeDuration(true, 42L, 500_000_000, 3);
                // Pretty array elements MUST still emit newline+indent (never bypass prettyPrint in array states).
                cur.writeRawAsciiFieldName(utf8("\"arr\":"));
                cur.beginArray();
                cur.writeString("短项");
                cur.writeString("第二项");
                cur.writeInt32(-10);
                cur.writeDouble(1.5d);
                cur.writeFloat(2.5f);
                cur.writeBool(false);
                cur.writeRawQuotedAscii(utf8("\"E_ONE\""));
                cur.writeTimestamp(2026, 1, 2, 3, 4, 5, 0, 0);
                cur.writeDuration(false, 9L, 0, 0);
                cur.endArray();
                // Loop enough fields to force multiple cbuf wraparounds across field names, short strings, floats, doubles.
                cur.writeRawAsciiFieldName(utf8("\"batch\":"));
                cur.beginArray();
                for (int i = 0; i < 60; i++) {
                    cur.beginObject();
                    cur.writeRawAsciiFieldName(utf8("\"k\":"));
                    cur.writeString("标签" + i);
                    cur.writeRawAsciiFieldName(utf8("\"d\":"));
                    cur.writeDouble(i * 1.125d);
                    cur.writeRawAsciiFieldName(utf8("\"f\":"));
                    cur.writeFloat(i * 0.25f);
                    cur.writeRawAsciiFieldName(utf8("\"n\":"));
                    cur.writeInt32(i - 30);
                    cur.writeRawAsciiFieldName(utf8("\"ok\":"));
                    cur.writeBool((i & 1) == 0);
                    cur.endObject();
                }
                cur.endArray();
                cur.endObject();
            }
            String expected = ref.toJsonString();
            assertEquals(expected, w.toJsonString(), "pretty UTF-16 mode=" + mode);
            assertEquals(expected.getBytes(StandardCharsets.UTF_8).length, w.size(), "pretty size mode=" + mode);
            assertUtf8Parity(w, "pretty UTF-16 object values mode=" + mode);
        }

        // Verify Pretty UTF-16 object-value doubles/floats stay off numScratch() even across staging flushes.
        java.lang.reflect.Field numScratchField = JsonWriter.class.getDeclaredField("numScratch");
        numScratchField.setAccessible(true);
        JsonWriter wNoScratch = JsonWriter.forString(prettyOpts, 600, true);
        wNoScratch.beginObject();
        wNoScratch.writeRawAsciiFieldName(utf8("\"cjk\":"));
        wNoScratch.writeString("中文");
        for (int i = 0; i < 80; i++) {
            wNoScratch.writeRawAsciiFieldName(utf8("\"d" + i + "\":"));
            wNoScratch.writeDouble(i + 0.125d);
            wNoScratch.writeRawAsciiFieldName(utf8("\"f" + i + "\":"));
            wNoScratch.writeFloat(i + 0.5f);
        }
        wNoScratch.endObject();
        assertNull(numScratchField.get(wNoScratch), "Pretty object-value finite double/float must not allocate numScratch");
        assertUtf8Parity(wNoScratch, "pretty no-scratch double/float");

        // 2. Small directCharMode Pretty object fits without allocating StringBuilder (directCharMode => sb == null).
        JsonWriter wDirect = JsonWriter.forString(prettyOpts, 300, true);
        JsonWriter refDirect = JsonWriter.of(prettyOpts);
        for (JsonWriter cur : List.of(wDirect, refDirect)) {
            cur.beginObject();
            cur.writeRawAsciiFieldName(utf8("\"title\":"));
            cur.writeString("标题");
            cur.writeRawAsciiFieldName(utf8("\"longDesc\":"));
            cur.writeString("这是一个超过二十四个字符的直接写入测试字符串🚀");
            cur.writeRawAsciiFieldName(utf8("\"score\":"));
            cur.writeDouble(99.5d);
            cur.writeRawAsciiFieldName(utf8("\"active\":"));
            cur.writeBool(true);
            cur.endObject();
        }
        assertTrue(wDirect.directCharMode);
        assertNull(wDirect.sb);
        assertEquals(refDirect.toJsonString(), wDirect.toJsonString());
        assertUtf8Parity(wDirect, "small directCharMode pretty");

        // 3. Fused Pretty field-name boundary at depth == 32 (64 spaces) and fallback at depth == 33..40,
        //    plus oversized raw ASCII field name (> cbuf.length).
        JsonWriter wDeep = JsonWriter.forString(prettyOpts, 1024, true);
        JsonWriter refDeep = JsonWriter.of(prettyOpts);
        byte[] hugeKey = utf8("\"" + "k".repeat(2200) + "\":");
        for (JsonWriter cur : List.of(wDeep, refDeep)) {
            for (int d = 1; d <= 40; d++) {
                cur.beginObject();
                if (d == 32 || d == 33) {
                    cur.writeRawAsciiFieldName(utf8("\"first\":"));
                    cur.writeInt32(d);
                }
                cur.writeRawAsciiFieldName(utf8("\"n\":"));
            }
            cur.beginObject();
            cur.writeRawAsciiFieldName(hugeKey);
            cur.writeString("深层中文");
            cur.endObject();
            for (int d = 1; d <= 40; d++) {
                cur.endObject();
            }
        }
        assertEquals(refDeep.toJsonString(), wDeep.toJsonString());
        assertUtf8Parity(wDeep, "deep pretty fused field name depth=32/33..40 + huge key");

        // 4. Pretty UTF-16 writeRawAsciiFieldName rejects pendingAny and invalid states.
        JsonWriter pending = JsonWriter.forString(prettyOpts, 1024, true);
        pending.beginAnyObject("type.googleapis.com/demo.Test");
        assertThrows(IllegalStateException.class, () -> pending.writeRawAsciiFieldName(utf8("\"a\":")));

        JsonWriter atRoot = JsonWriter.forString(prettyOpts, 1024, true);
        assertThrows(IllegalStateException.class, () -> atRoot.writeRawAsciiFieldName(utf8("\"a\":")));

        JsonWriter inArr = JsonWriter.forString(prettyOpts, 1024, true);
        inArr.beginArray();
        assertThrows(IllegalStateException.class, () -> inArr.writeRawAsciiFieldName(utf8("\"a\":")));
    }

    @Test
    void prettyCharExactMaxMessageSizeAndOutputParity() throws Exception {
        JsonOptions refOpts = JsonOptions.builder().prettyPrint(true).limits(65_536, 16).build();
        JsonWriter ref = JsonWriter.of(refOpts);
        writePrettySamplePayload(ref);
        String expectedJson = ref.toJsonString();
        byte[] expectedUtf8 = expectedJson.getBytes(StandardCharsets.UTF_8);

        for (boolean expectUtf16 : new boolean[]{false, true}) {
            for (int hint : new int[]{128, 4096}) {
                JsonOptions exactOpts = JsonOptions.builder()
                    .prettyPrint(true)
                    .limits(expectedUtf8.length, 16)
                    .build();
                JsonWriter ok = JsonWriter.forString(exactOpts, hint, expectUtf16);
                writePrettySamplePayload(ok);

                // Verify size(), toUtf8Bytes(), writeTo(OutputStream), toJsonString() before and after flush.
                assertEquals(expectedUtf8.length, ok.size(), "size before toJsonString");
                assertArrayEquals(expectedUtf8, ok.toUtf8Bytes(), "toUtf8Bytes before toJsonString");
                ByteArrayOutputStream out1 = new ByteArrayOutputStream();
                ok.writeTo(out1);
                assertArrayEquals(expectedUtf8, out1.toByteArray(), "writeTo before toJsonString");
                assertEquals(expectedJson, ok.toJsonString(), "toJsonString");
                assertEquals(expectedUtf8.length, ok.size(), "size after toJsonString");
                assertArrayEquals(expectedUtf8, ok.toUtf8Bytes(), "toUtf8Bytes after toJsonString");
                ByteArrayOutputStream out2 = new ByteArrayOutputStream();
                ok.writeTo(out2);
                assertArrayEquals(expectedUtf8, out2.toByteArray(), "writeTo after toJsonString");
                assertEquals(expectedJson, ok.toJsonString(), "toJsonString idempotent");

                // maxMessageSize - 1 must fail with LIMIT_EXCEEDED.
                JsonOptions tooTight = JsonOptions.builder()
                    .prettyPrint(true)
                    .limits(expectedUtf8.length - 1, 16)
                    .build();
                assertLimitExceeded(() -> {
                    JsonWriter fail = JsonWriter.forString(tooTight, hint, expectUtf16);
                    writePrettySamplePayload(fail);
                });
            }
        }
    }

    private static void writePrettySamplePayload(JsonWriter w) {
        w.beginObject();
        w.writeRawAsciiFieldName(utf8("\"title\":"));
        w.writeString("中文标题🚀");
        w.writeRawAsciiFieldName(utf8("\"num\":"));
        w.writeInt32(-99);
        w.writeRawAsciiFieldName(utf8("\"price\":"));
        w.writeDouble(123.45d);
        w.writeRawAsciiFieldName(utf8("\"ratio\":"));
        w.writeFloat(0.25f);
        w.writeRawAsciiFieldName(utf8("\"flag\":"));
        w.writeBool(true);
        w.writeRawAsciiFieldName(utf8("\"items\":"));
        w.beginArray();
        w.writeString("短词");
        w.writeString("第二项🚀");
        w.endArray();
        w.writeRawAsciiFieldName(utf8("\"tail\":"));
        w.writeString("end");
        w.endObject();
    }
}

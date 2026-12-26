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
 * Comprehensive tests for {@link JsonReader}, {@link JsonWriter}, and their supporting
 * RFC 8259 grammar, UTF-8, number, and Base64 rules.
 *
 * @author Rawvoid
 */
class JsonReaderWriterTest {

    // ---- 1. RFC 8259 grammar ----

    @Test
    void whitespaceAndEmptyContainers() {
        JsonReader r1 = JsonReader.of(" \t\r\n { \t\r\n } \t\r\n ");
        assertEquals(JsonToken.BEGIN_OBJECT, r1.peek());
        r1.beginObject();
        assertEquals(1, r1.depth());
        assertFalse(r1.nextField());
        assertFalse(r1.nextField());
        r1.endObject();
        assertEquals(0, r1.depth());
        assertEquals(JsonToken.EOF, r1.peek());
        r1.ensureEnd();

        JsonReader r2 = JsonReader.of("\r\n[\t ]\n");
        assertEquals(JsonToken.BEGIN_ARRAY, r2.peek());
        r2.beginArray();
        assertEquals(1, r2.depth());
        assertFalse(r2.nextElement());
        assertFalse(r2.nextElement());
        r2.endArray();
        assertEquals(0, r2.depth());
        r2.ensureEnd();

        JsonReader r3 = JsonReader.of(" \t\r\n {\n  \"a\" \t:\r\n [ 1 , true , null ] \n } \r ");
        r3.skipValue();
        r3.ensureEnd();
    }

    @Test
    void rejectsNonRfc8259Whitespace() {
        char[] nonRfcWs = {'\u000B', '\u000C', '\u00A0', '\u0000'};
        for (char ws : nonRfcWs) {
            String label = "U+" + String.format("%04X", (int) ws);
            assertWireFormat(() -> JsonReader.of(ws + "{}").peek(), "leading peek " + label);
            assertWireFormat(() -> JsonReader.of(ws + "{}").beginObject(), "leading obj " + label);
            assertWireFormat(() -> JsonReader.of(ws + "{}").skipValue(), "leading skip " + label);
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of("{" + ws + "}");
                r.beginObject();
                r.nextField();
            }, "inside obj " + label);
            assertWireFormat(() -> JsonReader.of("{" + ws + "}").skipValue(), "skip obj " + label);
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of("[" + ws + "]");
                r.beginArray();
                assertTrue(r.nextElement());
                r.readInt32();
            }, "inside arr " + label);
            assertWireFormat(() -> consumeAny("[" + ws + "]"), "consumeAny arr " + label);
            assertWireFormat(() -> JsonReader.of("[" + ws + "]").skipValue(), "skip arr " + label);
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of("{}" + ws);
                r.beginObject();
                r.endObject();
                r.ensureEnd();
            }, "trailing obj " + label);
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of("{}" + ws);
                r.skipValue();
                r.ensureEnd();
            }, "trailing skip " + label);
            assertWireFormat(() -> JsonReader.of("1" + ws).readInt32(), "trailing num " + label);
            assertWireFormat(() -> JsonReader.of("1" + ws).skipValue(), "trailing num skip " + label);
        }
    }

    @Test
    void rejectsLeadingDoubleCommasAndMissingValues() {
        String[] invalid = {"[,]", "[1,,2]", "{,}", "{\"a\":1,,\"b\":2}", "{\"a\":}"};
        for (String json : invalid) {
            assertWireFormat(() -> consumeAny(json), "consumeAny: " + json);
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of(json);
                r.skipValue();
                r.ensureEnd();
            }, "skipValue: " + json);
        }

        // Explicit streaming checks.
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("[,]");
            r.beginArray();
            assertTrue(r.nextElement());
            r.readInt32();
        }, "stream [,]");
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("[1,,2]");
            r.beginArray();
            assertTrue(r.nextElement());
            assertEquals(1, r.readInt32());
            assertTrue(r.nextElement());
            r.readInt32();
        }, "stream [1,,2]");
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{,}");
            r.beginObject();
            r.nextField();
        }, "stream {,}");
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{\"a\":1,,\"b\":2}");
            r.beginObject();
            assertTrue(r.nextField());
            assertEquals(1, r.readInt32());
            r.nextField();
        }, "stream {\"a\":1,,\"b\":2}");
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{\"a\":}");
            r.beginObject();
            assertTrue(r.nextField());
            r.readInt32();
        }, "stream {\"a\":}");
    }

    @Test
    void rejectsUtf8Bom() {
        byte[] bomObject = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, '{', '}'};
        assertWireFormat(() -> JsonReader.of(bomObject).beginObject());
        assertWireFormat(() -> JsonReader.of(bomObject).peek());
        assertWireFormat(() -> JsonReader.of(bomObject).skipValue());
    }

    @Test
    void rejectsCommentsSingleQuotesBareKeys() {
        String[] invalid = {
            "// comment\n{}",
            "/* comment */ {}",
            "{/* c */\"a\":1}",
            "{\"a\":1}// trailing",
            "'hello'",
            "{'a':1}",
            "{a:1}",
            "{a:\"b\"}"
        };
        for (String json : invalid) {
            assertWireFormat(() -> consumeAny(json), json);
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of(json);
                r.skipValue();
                r.ensureEnd();
            }, "skipValue: " + json);
        }
    }

    @Test
    void rejectsTrailingCommasInObjectArrayAndAfterSkippedAtType() {
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{\"a\":1,}");
            r.beginObject();
            assertTrue(r.nextField());
            assertEquals(1, r.readInt32());
            r.nextField();
        });
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("[1,]");
            r.beginArray();
            assertTrue(r.nextElement());
            assertEquals(1, r.readInt32());
            r.nextElement();
        });
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{\"a\":1,}");
            r.skipValue();
        });
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("[1,]");
            r.skipValue();
        });
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{\"@type\":\"type.googleapis.com/Foo\",}");
            int token = r.pushIgnoreAtTypeForNextObject();
            try {
                r.beginObject();
                r.nextField();
            } finally {
                r.popIgnoreAtType(token);
            }
        });
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{\"@type\":\"type.googleapis.com/Foo\",\"x\":1,}");
            int token = r.pushIgnoreAtTypeForNextObject();
            try {
                r.beginObject();
                assertTrue(r.nextField());
                assertEquals("x", r.fieldName());
                assertEquals(1, r.readInt32());
                r.nextField();
            } finally {
                r.popIgnoreAtType(token);
            }
        });
    }

    @Test
    void rejectsTrailingTokensAndUnclosedContainers() {
        String[] trailing = {"{} {}", "[] 0", "1 2", "true false", "null null", "\"a\" \"b\"", "{},"};
        for (String json : trailing) {
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of(json);
                r.skipValue();
                r.ensureEnd();
            }, json);
        }

        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{");
            r.beginObject();
            r.ensureEnd();
        });
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("[1");
            r.beginArray();
            assertTrue(r.nextElement());
            assertEquals(1, r.readInt32());
            r.ensureEnd();
        });
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{\"a\"");
            r.beginObject();
            r.nextField();
        });
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{\"a\" 1}");
            r.beginObject();
            r.nextField();
        });
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{\"a\":1 \"b\":2}");
            r.beginObject();
            assertTrue(r.nextField());
            assertEquals(1, r.readInt32());
            r.nextField();
        });
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("[1 2]");
            r.beginArray();
            assertTrue(r.nextElement());
            assertEquals(1, r.readInt32());
            r.nextElement();
        });
        assertWireFormat(() -> JsonReader.of("\"unterminated").readString());
        assertWireFormat(() -> JsonReader.of("{\"k\":1").skipValue());
        assertWireFormat(() -> JsonReader.of("[1,2").skipValue());
    }

    @Test
    void rejectsLeadingZerosAndMalformedNumbers() {
        String[] bad = {
            "01", "-01", "00", "-00", "-", "+1", ".5", "1.", "1.e2", "1e", "1e+", "1e-", "0.1.2", "1a"
        };
        for (String num : bad) {
            assertWireFormat(() -> JsonReader.of(num).readInt32(), "int32: " + num);
            assertWireFormat(() -> JsonReader.of(num).readDouble(), "double: " + num);
            assertWireFormat(() -> JsonReader.of(num).skipValue(), "skipValue: " + num);
        }
    }

    @Test
    void rejectsMalformedLiteralsAndEscapes() {
        String[] badLiterals = {"tru", "truex", "fals", "falsex", "nul", "nullx", "True", "NULL"};
        for (String lit : badLiterals) {
            assertWireFormat(() -> JsonReader.of(lit).skipValue(), lit);
        }
        assertWireFormat(() -> JsonReader.of("nul").tryConsumeNull());
        assertWireFormat(() -> JsonReader.of("nullx").tryConsumeNull());

        String[] badEscapes = {
            "\"\\a\"",
            "\"\\x20\"",
            "\"\\'",
            "\"\\",
            "\"\\u123\"",
            "\"\\u123g\"",
            "\"\\u123G\""
        };
        for (String s : badEscapes) {
            assertWireFormat(() -> JsonReader.of(s).readString(), "readString: " + s);
            assertWireFormat(() -> JsonReader.of(s).skipValue(), "skipValue: " + s);
            String obj = "{" + s + ":1}";
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of(obj);
                r.beginObject();
                r.nextField();
            }, "fieldName: " + obj);
        }
    }

    @Test
    void rejectsUnescapedControlCharsInStringsKeysAndSkip() {
        for (int c = 0; c <= 0x1F; c++) {
            byte[] strBytes = {'"', (byte) c, '"'};
            assertWireFormat(() -> JsonReader.of(strBytes).readString(), "string 0x" + Integer.toHexString(c));
            assertWireFormat(() -> JsonReader.of(strBytes).skipValue(), "skip string 0x" + Integer.toHexString(c));

            byte[] keyBytes = {'{', '"', (byte) c, '"', ':', '1', '}'};
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of(keyBytes);
                r.beginObject();
                r.nextField();
            }, "key 0x" + Integer.toHexString(c));
            assertWireFormat(() -> JsonReader.of(keyBytes).skipValue(), "skip key 0x" + Integer.toHexString(c));
        }
    }

    @Test
    void allowsUnescapedDel0x7fInStringsAndKeys() {
        byte[] strBytes = {'"', 'a', 0x7F, 'b', '"'};
        assertEquals("a\u007Fb", JsonReader.of(strBytes).readString());
        JsonReader skipStr = JsonReader.of(strBytes);
        skipStr.skipValue();
        skipStr.ensureEnd();

        byte[] objBytes = {'{', '"', 'k', 0x7F, '"', ':', '1', '}'};
        JsonReader r = JsonReader.of(objBytes);
        r.beginObject();
        assertTrue(r.nextField());
        assertEquals("k\u007F", r.fieldName());
        assertTrue(r.fieldNameEquals(new byte[]{'k', 0x7F}));
        assertEquals(JsonReader.hashFieldName("k\u007F"), r.fieldNameHash());
        assertEquals(1, r.readInt32());
        assertFalse(r.nextField());
        r.endObject();
        r.ensureEnd();

        JsonReader skipObj = JsonReader.of(objBytes);
        skipObj.skipValue();
        skipObj.ensureEnd();

        JsonWriter w = JsonWriter.of();
        w.beginObject();
        w.writeFieldName("k\u007F");
        w.writeString("a\u007Fb");
        w.endObject();
        assertArrayEquals(
            new byte[]{'{', '"', 'k', 0x7F, '"', ':', '"', 'a', 0x7F, 'b', '"', '}'},
            w.toUtf8Bytes());
    }

    @Test
    void readerArraySliceRespectsOffsetAndLength() {
        byte[] backing = utf8("GARBAGE  [1, \"hi\"]  GARBAGE");
        int offset = 9;
        int length = 9;
        JsonReader r = JsonReader.of(backing, offset, length);
        r.beginArray();
        assertTrue(r.nextElement());
        assertEquals(1, r.readInt32());
        assertTrue(r.nextElement());
        assertEquals("hi", r.readString());
        assertFalse(r.nextElement());
        r.endArray();
        r.ensureEnd();

        // Trailing garbage inside slice reports byte offset relative to slice start.
        byte[] bad = utf8("XXX{} trailing");
        assertWireFormat(() -> {
            JsonReader r2 = JsonReader.of(bad, 3, 11);
            r2.beginObject();
            r2.endObject();
            r2.ensureEnd();
        });
    }

    // ---- 2. UTF-8 & Surrogates ----

    @Test
    void validUtf8RoundTripAndStandardEscapes() {
        String[] samples = {
            "",
            "hello",
            "é",
            "中",
            "😀",
            "a\u00E9\u4E2D\uD83D\uDE00",
            "\u0080\u07FF\u0800\uD7FF\uE000\uFFFD\uFFFF\uD800\uDC00\uDBFF\uDFFF",
            "quote\"slash\\ctrl\b\f\n\r\t\u0000\u0001\u001f/ok"
        };
        for (String s : samples) {
            JsonWriter w = JsonWriter.of();
            w.beginObject();
            w.writeFieldName(s);
            w.writeString(s);
            w.endObject();

            byte[] encoded = w.toUtf8Bytes();
            JsonReader r = JsonReader.of(encoded);
            r.beginObject();
            assertTrue(r.nextField());
            assertEquals(s, r.fieldName(), s);
            assertTrue(r.fieldNameEquals(utf8(s)), s);
            assertEquals(JsonReader.hashFieldName(s), r.fieldNameHash(), s);
            assertEquals(s, r.readString(), s);
            assertFalse(r.nextField());
            r.endObject();
            r.ensureEnd();

            JsonReader sr = JsonReader.of(encoded);
            sr.skipValue();
            sr.ensureEnd();
        }
    }

    @Test
    void unicodeEscapesAndSurrogatePairsInValuesAndKeys() {
        // String value with surrogate pair (uppercase and lowercase hex) and escaped slash.
        JsonReader r1 = JsonReader.of("\"\\uD83D\\uDE00-\\ud83d\\ude00-\\/\"");
        assertEquals("😀-😀-/", r1.readString());
        r1.ensureEnd();

        // Field key with surrogate pair must decode to 4-byte UTF-8 (F0 9F 98 80), NOT 6-byte CESU-8.
        byte[] expectedEmojiUtf8 = {(byte) 0xF0, (byte) 0x9F, (byte) 0x98, (byte) 0x80};
        assertArrayEquals(expectedEmojiUtf8, utf8("😀"));

        byte[] json = utf8("{\"\\uD83D\\uDE00\":\"\\uD83D\\uDE00\"}");
        JsonReader r2 = JsonReader.of(json);
        r2.beginObject();
        assertTrue(r2.nextField());
        assertTrue(r2.fieldNameEquals(expectedEmojiUtf8));
        assertEquals(JsonReader.hashFieldName(expectedEmojiUtf8), r2.fieldNameHash());
        assertEquals(JsonReader.hashFieldName("😀"), r2.fieldNameHash());
        assertEquals("😀", r2.fieldName());
        assertEquals("😀", r2.readString());
        assertFalse(r2.nextField());
        r2.endObject();
        r2.ensureEnd();

        // Surrogate pair preceded by ASCII prefix in key (exercises scratch prefix copy).
        String keyWithPrefix = "p😀";
        JsonReader r3 = JsonReader.of("{\"p\\uD83D\\uDE00\":1}");
        r3.beginObject();
        assertTrue(r3.nextField());
        assertTrue(r3.fieldNameEquals(utf8(keyWithPrefix)));
        assertEquals(JsonReader.hashFieldName(keyWithPrefix), r3.fieldNameHash());
        assertEquals(keyWithPrefix, r3.fieldName());
        assertEquals(1, r3.readInt32());
        r3.endObject();
        r3.ensureEnd();

        // Direct string factory with valid surrogate pair.
        JsonReader r4 = JsonReader.of("\"😀\"");
        assertEquals("😀", r4.readString());
        r4.ensureEnd();
    }

    @Test
    void rejectsInvalidUtf8InStringKeyAndSkip() {
        byte[][] invalid = {
            // Overlong 2-byte, 3-byte, 4-byte
            {(byte) 0xC0, (byte) 0x80},
            {(byte) 0xC1, (byte) 0xBF},
            {(byte) 0xE0, (byte) 0x80, (byte) 0x80},
            {(byte) 0xE0, (byte) 0x9F, (byte) 0xBF},
            {(byte) 0xF0, (byte) 0x80, (byte) 0x80, (byte) 0x80},
            {(byte) 0xF0, (byte) 0x8F, (byte) 0xBF, (byte) 0xBF},
            // Truncated sequences
            {(byte) 0xC2},
            {(byte) 0xE2},
            {(byte) 0xE2, (byte) 0x82},
            {(byte) 0xF0},
            {(byte) 0xF0, (byte) 0x9F},
            {(byte) 0xF0, (byte) 0x9F, (byte) 0x98},
            // Invalid continuation / stray bytes
            {(byte) 0xC3, 0x28},
            {(byte) 0xE2, 0x28, (byte) 0x82},
            {(byte) 0xE2, (byte) 0x82, 0x28},
            {(byte) 0xF0, 0x28, (byte) 0x9F, (byte) 0x98},
            {(byte) 0xF0, (byte) 0x9F, 0x28, (byte) 0x98},
            {(byte) 0xF0, (byte) 0x9F, (byte) 0x98, 0x28},
            {(byte) 0x80},
            {(byte) 0xBF},
            {(byte) 0xFF},
            // UTF-8-encoded UTF-16 surrogates (U+D800, U+DBFF, U+DC00, U+DFFF)
            {(byte) 0xED, (byte) 0xA0, (byte) 0x80},
            {(byte) 0xED, (byte) 0xAF, (byte) 0xBF},
            {(byte) 0xED, (byte) 0xB0, (byte) 0x80},
            {(byte) 0xED, (byte) 0xBF, (byte) 0xBF},
            // Code points > U+10FFFF
            {(byte) 0xF4, (byte) 0x90, (byte) 0x80, (byte) 0x80},
            {(byte) 0xF5, (byte) 0x80, (byte) 0x80, (byte) 0x80}
        };

        for (byte[] seq : invalid) {
            String hex = toHex(seq);

            // In readString()
            byte[] strJson = wrap(new byte[]{'"'}, seq, new byte[]{'"'});
            assertWireFormat(() -> JsonReader.of(strJson).readString(), "readString: " + hex);

            // In unescaped nextField() key
            byte[] keyJson = wrap(new byte[]{'{', '"'}, seq, new byte[]{'"', ':', '1', '}'});
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of(keyJson);
                r.beginObject();
                r.nextField();
            }, "nextField: " + hex);

            // In skipValue() as string value and as object key
            assertWireFormat(() -> JsonReader.of(strJson).skipValue(), "skipValue string: " + hex);
            assertWireFormat(() -> JsonReader.of(keyJson).skipValue(), "skipValue key: " + hex);

            // Also after an escape sequence (exercises unescapeToScratch UTF-8 path)
            byte[] escStrJson = wrap(new byte[]{'"', '\\', 'n'}, seq, new byte[]{'"'});
            assertWireFormat(() -> JsonReader.of(escStrJson).readString(), "readString after esc: " + hex);
            assertWireFormat(() -> JsonReader.of(escStrJson).skipValue(), "skipValue after esc: " + hex);
        }
    }

    @Test
    void rejectsLoneSurrogatesInStringFactoryEscapesAndWriter() {
        String[] rawSurrogates = {
            "\uD800",
            "\uDC00",
            "\uDC00\uD800",
            "prefix\uD83D",
            "\uD83Da"
        };
        for (String s : rawSurrogates) {
            assertWireFormat(() -> JsonReader.of("\"" + s + "\""), "JsonReader.of(String)");
            assertEncodeError(() -> JsonWriter.of().writeString(s), "writeString");
            assertEncodeError(() -> {
                JsonWriter w = JsonWriter.of();
                w.beginObject();
                w.writeFieldName(s);
            }, "writeFieldName");
        }

        String[] escapedSurrogates = {
            "\"\\uD800\"",
            "\"\\uDC00\"",
            "\"\\uDC00\\uD800\"",
            "\"\\uD83D\"",
            "\"\\uD83D\\u0041\"",
            "\"\\uD83Da\""
        };
        for (String json : escapedSurrogates) {
            byte[] bytes = utf8(json);
            assertWireFormat(() -> JsonReader.of(bytes).readString(), "readString: " + json);
            assertWireFormat(() -> JsonReader.of(bytes).skipValue(), "skipValue: " + json);

            byte[] objBytes = utf8("{" + json + ":1}");
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of(objBytes);
                r.beginObject();
                r.nextField();
            }, "nextField: " + json);
            assertWireFormat(() -> JsonReader.of(objBytes).skipValue(), "skipValue key: " + json);
        }
    }

    // ---- 3. Numbers ----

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
            assertWireFormat(() -> JsonReader.of(json).readInt32(), json);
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
            assertWireFormat(() -> JsonReader.of(json).readUInt32(), json);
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

    // ---- 4. Base64 ----

    @Test
    void base64StandardUrlSafeUnpaddedEscapedSlashAndEmpty() {
        // RFC 4648 Section 10 test vectors.
        String[][] vectors = {
            {"", ""},
            {"f", "Zg=="},
            {"fo", "Zm8="},
            {"foo", "Zm9v"},
            {"foob", "Zm9vYg=="},
            {"fooba", "Zm9vYmE="},
            {"foobar", "Zm9vYmFy"}
        };
        for (String[] v : vectors) {
            byte[] raw = utf8(v[0]);
            JsonWriter w = JsonWriter.of();
            w.writeBytes(raw);
            assertEquals("\"" + v[1] + "\"", w.toJsonString());
            assertArrayEquals(raw, JsonReader.of(w.toUtf8Bytes()).readBytes());
        }

        // Bytes producing '+' and '/' in standard Base64 and '-' and '_' in URL-safe Base64.
        byte[] plusSlash = {(byte) 0xFB, (byte) 0xFF, (byte) 0xBE};
        JsonWriter w = JsonWriter.of();
        w.writeBytes(plusSlash);
        assertEquals("\"+/++\"", w.toJsonString());
        assertArrayEquals(plusSlash, JsonReader.of("\"+/++\"").readBytes());
        assertArrayEquals(plusSlash, JsonReader.of("\"-_--\"").readBytes());

        // Escaped forward slash inside JSON string.
        assertArrayEquals(plusSlash, JsonReader.of("\"+\\/++\"").readBytes());
        assertArrayEquals(new byte[]{(byte) 0xFF}, JsonReader.of("\"\\/w==\"").readBytes());

        // Unpadded URL-safe and standard variants.
        assertArrayEquals(utf8("f"), JsonReader.of("\"Zg\"").readBytes());
        assertArrayEquals(utf8("fo"), JsonReader.of("\"Zm8\"").readBytes());
        assertArrayEquals(new byte[]{(byte) 0xFB, (byte) 0xEF}, JsonReader.of("\"--8\"").readBytes());
        assertArrayEquals(new byte[]{(byte) 0xFB, (byte) 0xFF}, JsonReader.of("\"-_8\"").readBytes());

        // Sub-slice writeBytes(byte[], offset, length).
        byte[] padded = {0, 0, 'f', 'o', 'o', 9, 9};
        JsonWriter wSlice = JsonWriter.of();
        wSlice.writeBytes(padded, 2, 3);
        assertEquals("\"Zm9v\"", wSlice.toJsonString());
    }

    @Test
    void base64ByteBufferDoesNotMutatePositionOrLimit() {
        byte[] backing = {9, 9, 'f', 'o', 'o', 'b', 'a', 'r', 8, 8};
        ByteBuffer heapSlice = ByteBuffer.wrap(backing, 2, 6).slice();
        heapSlice.position(1);
        heapSlice.limit(4); // "oob"

        JsonWriter wHeap = JsonWriter.of();
        wHeap.writeBytes(heapSlice);
        assertEquals("\"b29i\"", wHeap.toJsonString());
        assertEquals(1, heapSlice.position());
        assertEquals(4, heapSlice.limit());

        ByteBuffer direct = ByteBuffer.allocateDirect(8);
        direct.put(new byte[]{1, (byte) 0xFB, (byte) 0xFF, (byte) 0xBE, 'f', 2, 3, 4});
        direct.position(1);
        direct.limit(5); // FB FF BE 'f' -> "+/++Zg=="

        JsonWriter wDirect = JsonWriter.of();
        wDirect.writeBytes(direct);
        assertEquals("\"+/++Zg==\"", wDirect.toJsonString());
        assertEquals(1, direct.position());
        assertEquals(5, direct.limit());

        ByteBuffer decoded = JsonReader.of(wDirect.toUtf8Bytes()).readByteBuffer();
        byte[] out = new byte[decoded.remaining()];
        decoded.get(out);
        assertArrayEquals(new byte[]{(byte) 0xFB, (byte) 0xFF, (byte) 0xBE, 'f'}, out);

        // Read-only heap ByteBuffer (hasArray() == false) across tail lengths 0, 1, 2.
        ByteBuffer roBase = ByteBuffer.wrap(
            new byte[]{7, 'f', 'o', 'o', 'b', 'a', 'r', 7}).asReadOnlyBuffer();
        assertFalse(roBase.hasArray());

        roBase.position(1).limit(4); // "foo" (tail 0)
        JsonWriter wRo0 = JsonWriter.of();
        wRo0.writeBytes(roBase);
        assertEquals("\"Zm9v\"", wRo0.toJsonString());
        assertEquals(1, roBase.position());
        assertEquals(4, roBase.limit());

        roBase.position(1).limit(5); // "foob" (tail 1)
        JsonWriter wRo1 = JsonWriter.of();
        wRo1.writeBytes(roBase);
        assertEquals("\"Zm9vYg==\"", wRo1.toJsonString());
        assertEquals(1, roBase.position());
        assertEquals(5, roBase.limit());

        roBase.position(1).limit(6); // "fooba" (tail 2)
        JsonWriter wRo2 = JsonWriter.of();
        wRo2.writeBytes(roBase);
        assertEquals("\"Zm9vYmE=\"", wRo2.toJsonString());
        assertEquals(1, roBase.position());
        assertEquals(6, roBase.limit());
    }

    @Test
    void base64RejectsInvalidInputs() {
        String[] invalid = {
            "\"+-\"", "\"+_\"", "\"/-\"", "\"/_\"",           // mixed alphabets
            "\"+AAA_A==\"", "\"-AAA+A==\"", "\"+AAA_AA=\"", "\"-AAA/AA=\"", // mixed across block + tail
            "\"AA=\"", "\"Zg=\"", "\"===\"", "\"====\"",      // partial / invalid padding
            "\"A===\"", "\"Zg=A\"", "\"A\"", "\"ABCDE\"",     // invalid length / mid-padding
            "\"AB==\"", "\"AAB=\"", "\"AB\"", "\"AAB\"",      // non-zero trailing pad bits
            "\"Zm 9v\"", "\"Zm\\n9v\"", "\" Zg==\"", "\"Zg== \"", // whitespace
            "\"Zm$v\"", "\"Zm*v\"", "\"é===\"",               // invalid chars
            "123", "null"                                     // non-string
        };
        for (String json : invalid) {
            assertWireFormat(() -> JsonReader.of(json).readBytes(), json);
        }
    }

    // ---- 5. Pretty print & raw writers ----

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

    // ---- 6. Field key matching ----

    @Test
    void fieldNameHashMatchesUtf8Bytes() {
        String[] names = {"", "name", "@type", "é", "café", "中", "€", "😀", "aé中😀", "x\uD800y"};
        for (String name : names) {
            byte[] utf8 = utf8(name);
            assertEquals(JsonReader.hashFieldName(utf8), JsonReader.hashFieldName(name), name);
        }
    }

    @Test
    void escapedKeyMatchesLiteralKey() {
        JsonReader r = JsonReader.of("{\"\\u006eame\":\"alice\"}");
        r.beginObject();
        assertTrue(r.nextField());
        assertTrue(r.fieldNameEquals(utf8("name")));
        assertEquals(JsonReader.hashFieldName("name"), r.fieldNameHash());
        assertEquals("name", r.fieldName());
        assertEquals("alice", r.readString());
        assertFalse(r.nextField());
        r.endObject();
        r.ensureEnd();
    }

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

    // ---- 7. Limits, security & Any SPI ----

    @Test
    void maxMessageSizeEnforcedOnWriterAndReader() {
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

        // JsonReader.of(String, options) checks char length AND multi-byte UTF-8 expansion.
        assertLimitExceeded(() -> JsonReader.of("123456", limit5));
        assertEquals("中", JsonReader.of("\"中\"", limit5).readString());
        assertLimitExceeded(() -> JsonReader.of("\"中中\"", limit5)); // 4 chars, 8 UTF-8 bytes > 5
        assertLimitExceeded(() -> JsonReader.of("\"😀\"", limit5));   // 4 chars, 6 UTF-8 bytes > 5

        // JsonReader.of(byte[], offset, length, options) checks slice length, not backing length.
        byte[] largeBacking = utf8("PADDING\"abc\"PADDING");
        assertEquals("abc", JsonReader.of(largeBacking, 7, 5, limit5).readString());
        assertLimitExceeded(() -> JsonReader.of(largeBacking, 7, 6, limit5));
    }

    @Test
    void maxDepthAndDeepIterativeSkipValue() {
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

        JsonReader rOk = JsonReader.of("[{\"a\":[]}]", depth3);
        rOk.beginArray();
        assertTrue(rOk.nextElement());
        rOk.beginObject();
        assertTrue(rOk.nextField());
        assertEquals("a", rOk.fieldName());
        rOk.beginArray();
        assertFalse(rOk.nextElement());
        rOk.endArray();
        assertFalse(rOk.nextField());
        rOk.endObject();
        assertFalse(rOk.nextElement());
        rOk.endArray();
        rOk.ensureEnd();

        assertLimitExceeded(() -> {
            JsonReader r = JsonReader.of("[[[[]]]]", depth3);
            r.beginArray();
            assertTrue(r.nextElement());
            r.beginArray();
            assertTrue(r.nextElement());
            r.beginArray();
            assertTrue(r.nextElement());
            r.beginArray();
        });
        assertLimitExceeded(() -> JsonReader.of("[[[[]]]]", depth3).skipValue());
        assertLimitExceeded(() -> JsonReader.of("{\"a\":{\"b\":{\"c\":{}}}}", depth3).skipValue());

        // Depth inside an already-open container adds up against maxDepth.
        assertLimitExceeded(() -> {
            JsonReader r = JsonReader.of("[[[[]]]]", depth3);
            r.beginArray();
            assertTrue(r.nextElement());
            r.skipValue();
        });

        // 5000-deep array and object skipped iteratively with zero StackOverflowError.
        int deep = 5000;
        String deepArray = "[".repeat(deep) + "1" + "]".repeat(deep);
        String deepObject = "{\"k\":".repeat(deep) + "null" + "}".repeat(deep);
        JsonOptions deepOpts = JsonOptions.builder().limits(128 * 1024, 10_000).build();

        JsonReader ra = JsonReader.of(deepArray, deepOpts);
        ra.skipValue();
        ra.ensureEnd();

        JsonReader ro = JsonReader.of(deepObject, deepOpts);
        ro.skipValue();
        ro.ensureEnd();

        JsonOptions tooShallow = JsonOptions.builder().limits(128 * 1024, deep - 1).build();
        assertLimitExceeded(() -> JsonReader.of(deepArray, tooShallow).skipValue());
        assertLimitExceeded(() -> JsonReader.of(deepObject, tooShallow).skipValue());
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

        JsonReader r = JsonReader.of(w.toUtf8Bytes(), opts);
        r.skipValue();
        r.ensureEnd();
    }

    @Test
    void writerAnyObjectSpi() {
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
    void readerMarkRewindAndIgnoreAtTypeScoping() {
        // Mid-object mark and rewind.
        JsonReader r = JsonReader.of("{\"a\":1,\"@type\":\"type.googleapis.com/Outer\",\"b\":{\"@type\":\"inner\"}}");
        r.beginObject();
        JsonReader.Mark midObject = r.mark();
        assertTrue(r.nextField());
        assertEquals("a", r.fieldName());
        assertEquals(1, r.readInt32());
        assertTrue(r.nextField());
        assertEquals("@type", r.fieldName());
        assertEquals("type.googleapis.com/Outer", r.readString());

        r.rewindTo(midObject);
        assertThrows(IllegalStateException.class, r::fieldName);
        assertTrue(r.nextField());
        assertEquals("a", r.fieldName());
        assertEquals(1, r.readInt32());
        assertTrue(r.nextField());
        assertEquals("@type", r.fieldName());
        assertEquals("type.googleapis.com/Outer", r.readString());
        assertTrue(r.nextField());
        assertEquals("b", r.fieldName());
        r.beginObject();
        assertTrue(r.nextField());
        assertEquals("@type", r.fieldName());
        assertEquals("inner", r.readString());
        assertFalse(r.nextField());
        r.endObject();
        assertFalse(r.nextField());
        r.endObject();
        r.ensureEnd();

        // Mark from another JsonReader is rejected.
        JsonReader other = JsonReader.of("{}");
        assertThrows(IllegalArgumentException.class, () -> r.rewindTo(other.mark()));

        // Escaped "\u0040type" ignored in outer object; nested object's "@type" is NOT ignored.
        JsonReader scoped = JsonReader.of(
            "{\"\\u0040type\":\"type.googleapis.com/Outer\",\"nested\":{\"@type\":\"keep\"},\"v\":2}");
        int token = scoped.pushIgnoreAtTypeForNextObject();
        try {
            scoped.beginObject();
            assertTrue(scoped.nextField());
            assertEquals("nested", scoped.fieldName());
            scoped.beginObject();
            assertTrue(scoped.nextField());
            assertEquals("@type", scoped.fieldName());
            assertEquals("keep", scoped.readString());
            assertFalse(scoped.nextField());
            scoped.endObject();

            assertTrue(scoped.nextField());
            assertEquals("v", scoped.fieldName());
            assertEquals(2, scoped.readInt32());
            assertFalse(scoped.nextField());
            scoped.endObject();
            scoped.ensureEnd();
        } finally {
            scoped.popIgnoreAtType(token);
        }

        // Duplicate @type (literal + escaped) rejected.
        assertWireFormat(() -> {
            JsonReader dup = JsonReader.of(
                "{\"@type\":\"type.googleapis.com/A\",\"\\u0040type\":\"type.googleapis.com/B\"}");
            int t = dup.pushIgnoreAtTypeForNextObject();
            try {
                dup.beginObject();
                dup.nextField();
            } finally {
                dup.popIgnoreAtType(t);
            }
        });

        // Non-string @type rejected.
        assertWireFormat(() -> {
            JsonReader bad = JsonReader.of("{\"@type\":123}");
            int t = bad.pushIgnoreAtTypeForNextObject();
            try {
                bad.beginObject();
                bad.nextField();
            } finally {
                bad.popIgnoreAtType(t);
            }
        });

        // Nested pushIgnoreAtTypeForNextObject (Any inside Any) scopes independently.
        JsonReader nestedAny = JsonReader.of(
            "{\"@type\":\"type.googleapis.com/Outer\",\"inner\":{\"@type\":\"type.googleapis.com/Inner\",\"z\":9}}");
        int outerTok = nestedAny.pushIgnoreAtTypeForNextObject();
        try {
            nestedAny.beginObject();
            assertTrue(nestedAny.nextField());
            assertEquals("inner", nestedAny.fieldName());
            int innerTok = nestedAny.pushIgnoreAtTypeForNextObject();
            try {
                nestedAny.beginObject();
                assertTrue(nestedAny.nextField());
                assertEquals("z", nestedAny.fieldName());
                assertEquals(9, nestedAny.readInt32());
                assertFalse(nestedAny.nextField());
                nestedAny.endObject();
            } finally {
                nestedAny.popIgnoreAtType(innerTok);
            }
            assertFalse(nestedAny.nextField());
            nestedAny.endObject();
            nestedAny.ensureEnd();
        } finally {
            nestedAny.popIgnoreAtType(outerTok);
        }

        // Mismatched pop token rejected.
        JsonReader popTest = JsonReader.of("{}");
        int t = popTest.pushIgnoreAtTypeForNextObject();
        assertThrows(IllegalStateException.class, () -> popTest.popIgnoreAtType(t + 1));
        popTest.popIgnoreAtType(t);

        // Non-first @type in object is skipped cleanly between regular fields.
        JsonReader nonFirst = JsonReader.of("{\"a\":1,\"@type\":\"type.googleapis.com/Foo\",\"b\":2}");
        int nfTok = nonFirst.pushIgnoreAtTypeForNextObject();
        try {
            nonFirst.beginObject();
            assertTrue(nonFirst.nextField());
            assertEquals("a", nonFirst.fieldName());
            assertEquals(1, nonFirst.readInt32());
            assertTrue(nonFirst.nextField());
            assertEquals("b", nonFirst.fieldName());
            assertEquals(2, nonFirst.readInt32());
            assertFalse(nonFirst.nextField());
            nonFirst.endObject();
            nonFirst.ensureEnd();
        } finally {
            nonFirst.popIgnoreAtType(nfTok);
        }

        // Sole @type in object leaves zero fields for caller.
        JsonReader soleAtType = JsonReader.of("{\"@type\":\"type.googleapis.com/Empty\"}");
        int soleTok = soleAtType.pushIgnoreAtTypeForNextObject();
        try {
            soleAtType.beginObject();
            assertFalse(soleAtType.nextField());
            soleAtType.endObject();
            soleAtType.ensureEnd();
        } finally {
            soleAtType.popIgnoreAtType(soleTok);
        }

        // Missing comma after skipped @type is rejected.
        assertWireFormat(() -> {
            JsonReader noComma = JsonReader.of("{\"@type\":\"type.googleapis.com/Foo\"\"a\":1}");
            int ncTok = noComma.pushIgnoreAtTypeForNextObject();
            try {
                noComma.beginObject();
                noComma.nextField();
            } finally {
                noComma.popIgnoreAtType(ncTok);
            }
        });

        // Invalid escape, unpaired surrogate, control char, and invalid UTF-8 in skipped @type value.
        byte[][] badAtTypeValues = {
            utf8("{\"@type\":\"bad\\x20escape\"}"),
            utf8("{\"@type\":\"\\uD800\"}"),
            new byte[]{'{', '"', '@', 't', 'y', 'p', 'e', '"', ':', '"', 0x01, '"', '}'},
            new byte[]{'{', '"', '@', 't', 'y', 'p', 'e', '"', ':', '"', (byte) 0xC0, (byte) 0x80, '"', '}'}
        };
        for (byte[] badBytes : badAtTypeValues) {
            assertWireFormat(() -> {
                JsonReader bad = JsonReader.of(badBytes);
                int bt = bad.pushIgnoreAtTypeForNextObject();
                try {
                    bad.beginObject();
                    bad.nextField();
                } finally {
                    bad.popIgnoreAtType(bt);
                }
            });
        }
    }

    @Test
    void markRewindRestoresAncestorContainersAndIgnoreAtTypeState() {
        // Bug #1: mark inside nested object (depth > 1), exit and mutate enclosing object frame
        // to STATE_OBJECT_VALUE and STATE_OBJECT_END, then rewind and re-read completely.
        JsonReader objNested = JsonReader.of("{\"outer\":{\"inner\":1},\"after\":2}");
        objNested.beginObject();
        assertTrue(objNested.nextField());
        assertEquals("outer", objNested.fieldName());
        objNested.beginObject();
        JsonReader.Mark innerMark = objNested.mark();

        // Advance out of inner object and mutate enclosing frame to STATE_OBJECT_VALUE.
        assertTrue(objNested.nextField());
        assertEquals("inner", objNested.fieldName());
        assertEquals(1, objNested.readInt32());
        assertFalse(objNested.nextField());
        objNested.endObject();
        assertTrue(objNested.nextField());
        assertEquals("after", objNested.fieldName());

        objNested.rewindTo(innerMark);
        assertEquals(2, objNested.depth());
        assertTrue(objNested.nextField());
        assertEquals("inner", objNested.fieldName());
        assertEquals(1, objNested.readInt32());
        assertFalse(objNested.nextField());
        objNested.endObject();
        assertTrue(objNested.nextField());
        assertEquals("after", objNested.fieldName());
        assertEquals(2, objNested.readInt32());
        // Mutate enclosing frame all the way to STATE_OBJECT_END, then rewind again.
        assertFalse(objNested.nextField());

        objNested.rewindTo(innerMark);
        assertEquals(2, objNested.depth());
        assertTrue(objNested.nextField());
        assertEquals("inner", objNested.fieldName());
        assertEquals(1, objNested.readInt32());
        assertFalse(objNested.nextField());
        objNested.endObject();
        assertTrue(objNested.nextField());
        assertEquals("after", objNested.fieldName());
        assertEquals(2, objNested.readInt32());
        assertFalse(objNested.nextField());
        objNested.endObject();
        objNested.ensureEnd();

        // Enclosing array frame mutated to STATE_ARRAY_END and restored on rewind.
        JsonReader arrNested = JsonReader.of("[{\"inner\":1},2]");
        arrNested.beginArray();
        assertTrue(arrNested.nextElement());
        arrNested.beginObject();
        JsonReader.Mark arrInnerMark = arrNested.mark();

        assertTrue(arrNested.nextField());
        assertEquals(1, arrNested.readInt32());
        assertFalse(arrNested.nextField());
        arrNested.endObject();
        assertTrue(arrNested.nextElement());
        assertEquals(2, arrNested.readInt32());
        assertFalse(arrNested.nextElement());

        arrNested.rewindTo(arrInnerMark);
        assertEquals(2, arrNested.depth());
        assertTrue(arrNested.nextField());
        assertEquals("inner", arrNested.fieldName());
        assertEquals(1, arrNested.readInt32());
        assertFalse(arrNested.nextField());
        arrNested.endObject();
        assertTrue(arrNested.nextElement());
        assertEquals(2, arrNested.readInt32());
        assertFalse(arrNested.nextElement());
        arrNested.endArray();
        arrNested.ensureEnd();

        // Bug #2: mark/rewind inside active pushIgnoreAtTypeForNextObject() before @type is consumed.
        JsonReader ignoreBeforeObj = JsonReader.of("{\"@type\":\"type.googleapis.com/Foo\",\"x\":7}");
        int tok1 = ignoreBeforeObj.pushIgnoreAtTypeForNextObject();
        try {
            JsonReader.Mark mBeforeBegin = ignoreBeforeObj.mark();
            ignoreBeforeObj.beginObject();
            assertTrue(ignoreBeforeObj.nextField());
            assertEquals("x", ignoreBeforeObj.fieldName());
            assertEquals(7, ignoreBeforeObj.readInt32());

            ignoreBeforeObj.rewindTo(mBeforeBegin);
            ignoreBeforeObj.beginObject();
            assertTrue(ignoreBeforeObj.nextField());
            assertEquals("x", ignoreBeforeObj.fieldName());
            assertEquals(7, ignoreBeforeObj.readInt32());
            assertFalse(ignoreBeforeObj.nextField());
            ignoreBeforeObj.endObject();
            ignoreBeforeObj.ensureEnd();
        } finally {
            ignoreBeforeObj.popIgnoreAtType(tok1);
        }

        // Mark after beginObject() but before nextField() consumes @type.
        JsonReader ignoreInsideObj = JsonReader.of("{\"@type\":\"type.googleapis.com/Foo\",\"x\":7}");
        int tok2 = ignoreInsideObj.pushIgnoreAtTypeForNextObject();
        try {
            ignoreInsideObj.beginObject();
            JsonReader.Mark mInside = ignoreInsideObj.mark();
            assertTrue(ignoreInsideObj.nextField());
            assertEquals("x", ignoreInsideObj.fieldName());
            assertEquals(7, ignoreInsideObj.readInt32());

            ignoreInsideObj.rewindTo(mInside);
            assertTrue(ignoreInsideObj.nextField());
            assertEquals("x", ignoreInsideObj.fieldName());
            assertEquals(7, ignoreInsideObj.readInt32());
            assertFalse(ignoreInsideObj.nextField());
            ignoreInsideObj.endObject();
            ignoreInsideObj.ensureEnd();
        } finally {
            ignoreInsideObj.popIgnoreAtType(tok2);
        }

        // Mark taken AFTER @type was already consumed still rejects a subsequent duplicate @type.
        JsonReader ignoreAfterSeen = JsonReader.of(
            "{\"@type\":\"type.googleapis.com/Foo\",\"x\":7,\"@type\":\"type.googleapis.com/Dup\"}");
        int tok3 = ignoreAfterSeen.pushIgnoreAtTypeForNextObject();
        try {
            ignoreAfterSeen.beginObject();
            assertTrue(ignoreAfterSeen.nextField());
            assertEquals("x", ignoreAfterSeen.fieldName());
            assertEquals(7, ignoreAfterSeen.readInt32());
            JsonReader.Mark mAfterSeen = ignoreAfterSeen.mark();
            assertWireFormat(ignoreAfterSeen::nextField);
            ignoreAfterSeen.rewindTo(mAfterSeen);
            assertWireFormat(ignoreAfterSeen::nextField);
        } finally {
            ignoreAfterSeen.popIgnoreAtType(tok3);
        }

        // Mark taken when ignoreAtTypeSize == 0, then push and consume @type, rewind, and re-read
        // cleanly without throwing duplicate @type.
        JsonReader ignorePushedAfterMark = JsonReader.of(
            "{\"@type\":\"type.googleapis.com/Foo\",\"x\":7}");
        JsonReader.Mark mBeforePush = ignorePushedAfterMark.mark();
        int pushedTok = ignorePushedAfterMark.pushIgnoreAtTypeForNextObject();
        try {
            ignorePushedAfterMark.beginObject();
            assertTrue(ignorePushedAfterMark.nextField());
            assertEquals("x", ignorePushedAfterMark.fieldName());
            assertEquals(7, ignorePushedAfterMark.readInt32());

            ignorePushedAfterMark.rewindTo(mBeforePush);
            ignorePushedAfterMark.beginObject();
            assertTrue(ignorePushedAfterMark.nextField());
            assertEquals("x", ignorePushedAfterMark.fieldName());
            assertEquals(7, ignorePushedAfterMark.readInt32());
            assertFalse(ignorePushedAfterMark.nextField());
            ignorePushedAfterMark.endObject();
            ignorePushedAfterMark.ensureEnd();
        } finally {
            ignorePushedAfterMark.popIgnoreAtType(pushedTok);
        }

        // Mark taken at ignoreAtTypeSize == 1, then nested push and consume inner @type, rewind,
        // and re-read inner object cleanly without throwing duplicate @type.
        JsonReader ignoreNestedAfterMark = JsonReader.of(
            "{\"@type\":\"type.googleapis.com/Outer\",\"inner\":"
                + "{\"@type\":\"type.googleapis.com/Inner\",\"z\":9}}");
        int outerTok = ignoreNestedAfterMark.pushIgnoreAtTypeForNextObject();
        try {
            ignoreNestedAfterMark.beginObject();
            assertTrue(ignoreNestedAfterMark.nextField());
            assertEquals("inner", ignoreNestedAfterMark.fieldName());
            JsonReader.Mark mBeforeInnerPush = ignoreNestedAfterMark.mark();
            int innerTok = ignoreNestedAfterMark.pushIgnoreAtTypeForNextObject();
            try {
                ignoreNestedAfterMark.beginObject();
                assertTrue(ignoreNestedAfterMark.nextField());
                assertEquals("z", ignoreNestedAfterMark.fieldName());
                assertEquals(9, ignoreNestedAfterMark.readInt32());

                ignoreNestedAfterMark.rewindTo(mBeforeInnerPush);
                ignoreNestedAfterMark.beginObject();
                assertTrue(ignoreNestedAfterMark.nextField());
                assertEquals("z", ignoreNestedAfterMark.fieldName());
                assertEquals(9, ignoreNestedAfterMark.readInt32());
                assertFalse(ignoreNestedAfterMark.nextField());
                ignoreNestedAfterMark.endObject();
            } finally {
                ignoreNestedAfterMark.popIgnoreAtType(innerTok);
            }
            assertFalse(ignoreNestedAfterMark.nextField());
            ignoreNestedAfterMark.endObject();
            ignoreNestedAfterMark.ensureEnd();
        } finally {
            ignoreNestedAfterMark.popIgnoreAtType(outerTok);
        }
    }

    @Test
    void tryConsumeNullAndPeekDoNotAdvanceOnNonMatch() {
        JsonReader r = JsonReader.of("  [ null , 42 , \"hi\" , true ]");
        assertEquals(JsonToken.BEGIN_ARRAY, r.peek());
        assertFalse(r.tryConsumeNull());
        r.beginArray();

        assertTrue(r.nextElement());
        assertEquals(JsonToken.NULL, r.peek());
        assertTrue(r.tryConsumeNull());

        assertTrue(r.nextElement());
        assertEquals(JsonToken.NUMBER, r.peek());
        assertFalse(r.tryConsumeNull());
        assertEquals(JsonToken.NUMBER, r.peek());
        assertEquals(42, r.readInt32());

        assertTrue(r.nextElement());
        assertEquals(JsonToken.STRING, r.peek());
        assertFalse(r.tryConsumeNull());
        assertEquals("hi", r.readString());

        assertTrue(r.nextElement());
        assertEquals(JsonToken.BOOLEAN, r.peek());
        assertFalse(r.tryConsumeNull());
        assertTrue(r.readBool());

        assertFalse(r.nextElement());
        assertEquals(JsonToken.END_ARRAY, r.peek());
        r.endArray();
        assertEquals(JsonToken.EOF, r.peek());
        r.ensureEnd();
    }

    @Test
    void protocolMisuseThrowsIllegalStateException() {
        // JsonWriter misuse.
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

        // JsonReader misuse.
        assertThrows(IllegalStateException.class, () -> {
            JsonReader r = JsonReader.of("1");
            assertEquals(1, r.readInt32());
            r.readInt32();
        });
        assertThrows(IllegalStateException.class, () -> JsonReader.of("{}").nextField());
        assertThrows(IllegalStateException.class, () -> JsonReader.of("[]").nextElement());
        assertThrows(IllegalStateException.class, () -> JsonReader.of("{}").endObject());
        assertThrows(IllegalStateException.class, () -> JsonReader.of("[]").endArray());
        assertThrows(IllegalStateException.class, () -> JsonReader.of("{}").fieldName());
        assertThrows(IllegalStateException.class, () -> JsonReader.of("{}").fieldNameHash());
        assertThrows(IllegalStateException.class, () -> JsonReader.of("{}").fieldNameEquals(utf8("a")));
        assertThrows(IllegalStateException.class, () -> {
            JsonReader r = JsonReader.of("{\"a\":1}");
            r.beginObject();
            assertTrue(r.nextField());
            r.nextField();
        });
        assertThrows(IllegalStateException.class, () -> {
            JsonReader r = JsonReader.of("{\"a\":1}");
            r.beginObject();
            assertTrue(r.nextField());
            r.endObject();
        });
        assertThrows(IllegalStateException.class, () -> {
            JsonReader r = JsonReader.of("{\"a\":1}");
            r.beginObject();
            assertTrue(r.nextField());
            assertEquals(1, r.readInt32());
            r.fieldName();
        });
        assertThrows(IllegalStateException.class, () -> {
            JsonReader r = JsonReader.of("{\"a\":1}");
            r.beginObject();
            r.endArray();
        });
        assertThrows(IllegalStateException.class, () -> {
            JsonReader r = JsonReader.of("[1]");
            r.beginArray();
            r.endObject();
        });
    }

    // ---- Helpers ----

    @FunctionalInterface
    private interface KeyParser {
        Object parse(JsonReader reader);
    }

    private static void assertKeyError(String key, KeyParser parser) {
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{\"" + key + "\":1}");
            r.beginObject();
            assertTrue(r.nextField());
            parser.parse(r);
        }, "key: " + key);
    }

    private static void consumeAny(String json) {
        JsonReader r = JsonReader.of(json);
        switch (r.peek()) {
            case BEGIN_OBJECT -> {
                r.beginObject();
                while (r.nextField()) {
                    r.skipValue();
                }
                r.endObject();
            }
            case BEGIN_ARRAY -> {
                r.beginArray();
                while (r.nextElement()) {
                    r.skipValue();
                }
                r.endArray();
            }
            case STRING -> r.readString();
            case NUMBER -> r.readDouble();
            case BOOLEAN -> r.readBool();
            case NULL -> assertTrue(r.tryConsumeNull());
            case END_OBJECT, END_ARRAY, EOF -> throw ProtoException.wireFormat("unexpected token");
        }
        r.ensureEnd();
    }

    private static void assertWireFormat(Executable action) {
        ProtoException ex = assertThrows(ProtoException.class, action);
        assertEquals(ProtoException.Kind.WIRE_FORMAT, ex.kind(), ex.getMessage());
    }

    private static void assertWireFormat(Executable action, String label) {
        ProtoException ex = assertThrows(ProtoException.class, action, label);
        assertEquals(ProtoException.Kind.WIRE_FORMAT, ex.kind(), label + ": " + ex.getMessage());
    }

    private static void assertLimitExceeded(Executable action) {
        ProtoException ex = assertThrows(ProtoException.class, action);
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED, ex.kind(), ex.getMessage());
    }

    private static void assertEncodeError(Executable action) {
        ProtoException ex = assertThrows(ProtoException.class, action);
        assertEquals(ProtoException.Kind.ENCODE_ERROR, ex.kind(), ex.getMessage());
    }

    private static void assertEncodeError(Executable action, String label) {
        ProtoException ex = assertThrows(ProtoException.class, action, label);
        assertEquals(ProtoException.Kind.ENCODE_ERROR, ex.kind(), label + ": " + ex.getMessage());
    }

    private static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] wrap(byte[] prefix, byte[] middle, byte[] suffix) {
        byte[] out = new byte[prefix.length + middle.length + suffix.length];
        System.arraycopy(prefix, 0, out, 0, prefix.length);
        System.arraycopy(middle, 0, out, prefix.length, middle.length);
        System.arraycopy(suffix, 0, out, prefix.length + middle.length, suffix.length);
        return out;
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 3);
        for (int i = 0; i < bytes.length; i++) {
            if (i > 0) {
                sb.append(' ');
            }
            sb.append(String.format("%02X", bytes[i] & 0xFF));
        }
        return sb.toString();
    }
}

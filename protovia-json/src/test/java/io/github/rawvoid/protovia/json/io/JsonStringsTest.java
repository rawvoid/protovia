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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for JSON string handling, RFC 3629 UTF-8 validation, escape sequences,
 * surrogate pairs, control characters, and field-name hashing/matching in
 * {@link JsonReader} and {@link JsonWriter}.
 *
 * @author Rawvoid
 */
class JsonStringsTest {

    // ---- Control characters ----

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

    // ---- UTF-8 & Surrogates ----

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

    // ---- Field key matching ----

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

    // ---- Direct JsonStrings unit tests ----

    @Test
    void encodeUtf8StrictAsciiPrefixAndLoopLimitBoundaries() {
        // 4-char unrolled ASCII prefix boundaries: lengths 0..12, non-ASCII at every index 0..11.
        String[] nonAscii = {"é", "中", "😀"};
        for (int len = 0; len <= 12; len++) {
            String ascii = "a".repeat(len);
            assertArrayEquals(
                utf8(ascii),
                JsonStrings.encodeUtf8Strict(ascii, 1024),
                "ascii len=" + len);
            for (String ch : nonAscii) {
                for (int idx = 0; idx < len; idx++) {
                    String s = "a".repeat(idx) + ch + "b".repeat(len - idx - 1);
                    assertArrayEquals(
                        utf8(s),
                        JsonStrings.encodeUtf8Strict(s, 1024),
                        "len=" + len + " idx=" + idx + " ch=" + ch);
                }
            }
        }

        // checkLimitInLoop boundary: (long) len * 3L <= maxMessageSize vs > maxMessageSize.
        String cjk10 = "中".repeat(10); // len=10, utf8Len=30, len*3=30
        assertArrayEquals(utf8(cjk10), JsonStrings.encodeUtf8Strict(cjk10, 30));
        assertLimitExceeded(() -> JsonStrings.encodeUtf8Strict(cjk10, 29), "cjk10 max=29");

        String cjk9a = "中".repeat(9) + "a"; // len=10, utf8Len=28, len*3=30 > 29
        assertArrayEquals(utf8(cjk9a), JsonStrings.encodeUtf8Strict(cjk9a, 29));
        assertArrayEquals(utf8(cjk9a), JsonStrings.encodeUtf8Strict(cjk9a, 28));
        assertLimitExceeded(() -> JsonStrings.encodeUtf8Strict(cjk9a, 27), "cjk9a max=27");

        String emoji5 = "😀".repeat(5); // len=10, utf8Len=20, len*3=30
        assertArrayEquals(utf8(emoji5), JsonStrings.encodeUtf8Strict(emoji5, 30));
        assertArrayEquals(utf8(emoji5), JsonStrings.encodeUtf8Strict(emoji5, 20));
        assertLimitExceeded(() -> JsonStrings.encodeUtf8Strict(emoji5, 19), "emoji5 max=19");

        // Unpaired high/low surrogates in Pass 1 and after mixed ASCII/2/3/4-byte prefix.
        String[] badSurrogates = {
            "\uD800",
            "\uDC00",
            "\uDC00\uD800",
            "\uD800a",
            "abc\uD83D",
            "abcé中😀\uD83D",
            "abcé中😀\uDC00",
            "abcé中😀\uD83D\uD83D",
            "abcé中😀\uD83Dx"
        };
        int[] expectedCharPositions = {0, 0, 0, 0, 3, 7, 7, 7, 7};
        for (int i = 0; i < badSurrogates.length; i++) {
            String bad = badSurrogates[i];
            int expectedChar = expectedCharPositions[i];
            ProtoException ex = assertThrows(
                ProtoException.class,
                () -> JsonStrings.encodeUtf8Strict(bad, 1024),
                "bad index " + i);
            assertEquals(ProtoException.Kind.WIRE_FORMAT, ex.kind());
            assertTrue(
                ex.getMessage().contains("at char " + expectedChar),
                "expected 'at char " + expectedChar + "' in '" + ex.getMessage() + "'");
        }
    }

    @Test
    void encodeUtf8StrictLongAsciiSpansWithSingleNonAsciiChar() {
        int totalLen = 1024;
        String pureAscii = "a".repeat(totalLen);
        assertArrayEquals(utf8(pureAscii), JsonStrings.encodeUtf8Strict(pureAscii, 4096));

        int[] positions = {
            0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12,
            510, 511, 512, 513, 514,
            1012, 1015, 1019, 1020, 1021, 1022, 1023
        };
        for (String ch : new String[]{"中", "😀"}) {
            for (int pos : positions) {
                String s = "a".repeat(pos) + ch + "b".repeat(totalLen - pos - 1);
                assertArrayEquals(
                    utf8(s),
                    JsonStrings.encodeUtf8Strict(s, 4096),
                    "ch=" + ch + " pos=" + pos);
            }
        }
    }

    @Test
    void encodeUtf8StrictLimitExceededVsWireFormatPrecedenceAtAsciiRunBoundary() {
        // '中' (3B) + 4-char ASCII run "abcd" (4B) + unpaired high surrogate '\uD800' (at char 5).
        // len == 6, utf8Len == 7 after the 4-char ASCII run (passes initial len <= max check at max=6).
        String oneRun = "中" + "abcd" + "\uD800";
        assertLimitExceeded(() -> JsonStrings.encodeUtf8Strict(oneRun, 6), "oneRun max=6");
        ProtoException oneRunWire = assertThrows(
            ProtoException.class,
            () -> JsonStrings.encodeUtf8Strict(oneRun, 7),
            "oneRun max=7");
        assertEquals(ProtoException.Kind.WIRE_FORMAT, oneRunWire.kind());
        assertTrue(oneRunWire.getMessage().contains("at char 5"), oneRunWire.getMessage());

        // Two 4-char ASCII runs before unpaired low surrogate: len == 10, utf8Len == 11 after "abcdefgh".
        String twoRuns = "中" + "abcdefgh" + "\uDC00";
        assertLimitExceeded(() -> JsonStrings.encodeUtf8Strict(twoRuns, 10), "twoRuns max=10");
        ProtoException twoRunsWire = assertThrows(
            ProtoException.class,
            () -> JsonStrings.encodeUtf8Strict(twoRuns, 11),
            "twoRuns max=11");
        assertEquals(ProtoException.Kind.WIRE_FORMAT, twoRunsWire.kind());
        assertTrue(twoRunsWire.getMessage().contains("at char 9"), twoRunsWire.getMessage());

        // Non-4-aligned ASCII tail ('e') after 4-char run: len == 7, utf8Len == 7 after "abcd", 8 after 'e'.
        String tailRun = "中" + "abcde" + "\uD800";
        assertLimitExceeded(() -> JsonStrings.encodeUtf8Strict(tailRun, 7), "tailRun max=7");
        ProtoException tailRunWire = assertThrows(
            ProtoException.class,
            () -> JsonStrings.encodeUtf8Strict(tailRun, 8),
            "tailRun max=8");
        assertEquals(ProtoException.Kind.WIRE_FORMAT, tailRunWire.kind());
        assertTrue(tailRunWire.getMessage().contains("at char 6"), tailRunWire.getMessage());

        // Exact end of string after 4-char ASCII run: len == 5, utf8Len == 7 at i == len.
        // Proves checkLimitInLoop runs before `if (i >= len) break;`.
        String exactEndRun = "中" + "abcd";
        assertLimitExceeded(() -> JsonStrings.encodeUtf8Strict(exactEndRun, 6), "exactEndRun max=6");
        assertArrayEquals(utf8(exactEndRun), JsonStrings.encodeUtf8Strict(exactEndRun, 7), "exactEndRun max=7");
    }

    @Test
    void decodeUtf8CharAndTrustedParityAndRejections() {
        int[] boundaryCodePoints = {
            0x0080, 0x00E9, 0x07FF,
            0x0800, 0x4E2D, 0xD7FF, 0xE000, 0xFFFD, 0xFFFF,
            0x10000, 0x1F600, 0x10FFFF
        };
        for (int cp : boundaryCodePoints) {
            String s = new String(Character.toChars(cp));
            byte[] encoded = utf8(s);
            int strict = JsonStrings.decodeUtf8Char(encoded, 0, encoded.length, 0);
            int trusted = JsonStrings.decodeTrustedUtf8Char(encoded, 0);
            assertEquals(strict, trusted, "U+" + Integer.toHexString(cp));
            assertEquals(encoded.length, strict >>> 24, "seqLen U+" + Integer.toHexString(cp));
            assertEquals(cp, strict & 0x00FF_FFFF, "cp U+" + Integer.toHexString(cp));

            // Also test non-zero offset and baseOffset.
            byte[] padded = wrap(new byte[]{'x', 'y', 'z'}, encoded, new byte[]{'!'});
            assertEquals(strict, JsonStrings.decodeUtf8Char(padded, 3, padded.length, 1));
            assertEquals(strict, JsonStrings.decodeTrustedUtf8Char(padded, 3));
            assertEquals(3 + encoded.length, JsonStrings.validateUtf8Char(padded, 3, padded.length, 1));
        }

        byte[][] invalid = {
            // Overlongs
            {(byte) 0xC0, (byte) 0x80},
            {(byte) 0xC1, (byte) 0xBF},
            {(byte) 0xE0, (byte) 0x80, (byte) 0x80},
            {(byte) 0xE0, (byte) 0x9F, (byte) 0xBF},
            {(byte) 0xF0, (byte) 0x80, (byte) 0x80, (byte) 0x80},
            {(byte) 0xF0, (byte) 0x8F, (byte) 0xBF, (byte) 0xBF},
            // UTF-16 surrogates
            {(byte) 0xED, (byte) 0xA0, (byte) 0x80},
            {(byte) 0xED, (byte) 0xAF, (byte) 0xBF},
            {(byte) 0xED, (byte) 0xB0, (byte) 0x80},
            {(byte) 0xED, (byte) 0xBF, (byte) 0xBF},
            // > U+10FFFF
            {(byte) 0xF4, (byte) 0x90, (byte) 0x80, (byte) 0x80},
            {(byte) 0xF5, (byte) 0x80, (byte) 0x80, (byte) 0x80},
            // Truncated sequences
            {(byte) 0xC2},
            {(byte) 0xE0},
            {(byte) 0xE0, (byte) 0xA0},
            {(byte) 0xE2, (byte) 0x82},
            {(byte) 0xF0},
            {(byte) 0xF0, (byte) 0x90},
            {(byte) 0xF0, (byte) 0x90, (byte) 0x80},
            {(byte) 0xF4, (byte) 0x8F, (byte) 0x80},
            // Bad continuations / stray bytes
            {(byte) 0xC2, 0x7F},
            {(byte) 0xC2, (byte) 0xC0},
            {(byte) 0xE0, (byte) 0xA0, 0x7F},
            {(byte) 0xE1, 0x7F, (byte) 0x80},
            {(byte) 0xE1, (byte) 0x80, (byte) 0xC0},
            {(byte) 0xF0, (byte) 0x90, (byte) 0x80, 0x7F},
            {(byte) 0xF1, 0x7F, (byte) 0x80, (byte) 0x80},
            {(byte) 0xF1, (byte) 0x80, 0x7F, (byte) 0x80},
            {(byte) 0x80},
            {(byte) 0xBF},
            {(byte) 0xFE},
            {(byte) 0xFF}
        };
        for (byte[] seq : invalid) {
            byte[] padded = wrap(new byte[]{'a', 'b', 'c'}, seq, new byte[0]);
            String label = toHex(seq);
            ProtoException ex = assertThrows(
                ProtoException.class,
                () -> JsonStrings.decodeUtf8Char(padded, 3, padded.length, 1),
                label);
            assertEquals(ProtoException.Kind.WIRE_FORMAT, ex.kind(), label);
            assertTrue(
                ex.getMessage().contains("at byte 2"),
                label + ": " + ex.getMessage());
            assertWireFormat(
                () -> JsonStrings.validateUtf8Char(padded, 3, padded.length, 1),
                "validate " + label);
        }
    }

    // ---- Helpers ----

    private static void assertLimitExceeded(Executable action, String label) {
        ProtoException ex = assertThrows(ProtoException.class, action, label);
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED, ex.kind(), label + ": " + ex.getMessage());
    }

    private static void assertWireFormat(Executable action, String label) {
        ProtoException ex = assertThrows(ProtoException.class, action, label);
        assertEquals(ProtoException.Kind.WIRE_FORMAT, ex.kind(), label + ": " + ex.getMessage());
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

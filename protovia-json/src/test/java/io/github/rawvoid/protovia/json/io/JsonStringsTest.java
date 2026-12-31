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
import io.github.rawvoid.protovia.json.JsonOptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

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
        assertEquals(JsonSpi.hashFieldName("k\u007F"), r.fieldNameHash());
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
            assertEquals(JsonSpi.hashFieldName(s), r.fieldNameHash(), s);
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
        assertEquals(JsonSpi.hashFieldName(expectedEmojiUtf8), r2.fieldNameHash());
        assertEquals(JsonSpi.hashFieldName("😀"), r2.fieldNameHash());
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
        assertEquals(JsonSpi.hashFieldName(keyWithPrefix), r3.fieldNameHash());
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
            String strJson = "\"" + s + "\"";
            // String-mode JsonReader validates UTF-16 surrogates lazily per token (symmetric with byte[] mode).
            assertWireFormat(() -> JsonReader.of(strJson).readString(), "readString raw surrogate");
            assertWireFormat(() -> JsonReader.of(strJson).skipValue(), "skipValue raw surrogate");
            String keyJson = "{" + strJson + ":1}";
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of(keyJson);
                r.beginObject();
                r.nextField();
            }, "nextField raw surrogate");
            assertWireFormat(() -> JsonReader.of(keyJson).skipValue(), "skipValue key raw surrogate");

            assertEncodeError(() -> JsonWriter.of().writeString(s), "writeString utf8");
            assertEncodeError(() -> JsonWriter.forString(JsonOptions.DEFAULT, 64).writeString(s), "writeString str");
            assertEncodeError(() -> {
                JsonWriter w = JsonWriter.of();
                w.beginObject();
                w.writeFieldName(s);
            }, "writeFieldName utf8");
            assertEncodeError(() -> {
                JsonWriter w = JsonWriter.forString(JsonOptions.DEFAULT, 64);
                w.beginObject();
                w.writeFieldName(s);
            }, "writeFieldName str");
            // Also after promoting forString writer to char[] mode via CJK prefix.
            assertEncodeError(() -> {
                JsonWriter w = JsonWriter.forString(JsonOptions.DEFAULT, 64);
                w.beginArray();
                w.writeString("中");
                w.writeString(s);
            }, "writeString str promoted");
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
            assertWireFormat(() -> JsonReader.of(bytes).readString(), "readString utf8: " + json);
            assertWireFormat(() -> JsonReader.of(bytes).skipValue(), "skipValue utf8: " + json);
            assertWireFormat(() -> JsonReader.of(json).readString(), "readString str: " + json);
            assertWireFormat(() -> JsonReader.of(json).skipValue(), "skipValue str: " + json);

            String objJson = "{" + json + ":1}";
            byte[] objBytes = utf8(objJson);
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of(objBytes);
                r.beginObject();
                r.nextField();
            }, "nextField utf8: " + json);
            assertWireFormat(() -> JsonReader.of(objBytes).skipValue(), "skipValue key utf8: " + json);
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of(objJson);
                r.beginObject();
                r.nextField();
            }, "nextField str: " + json);
            assertWireFormat(() -> JsonReader.of(objJson).skipValue(), "skipValue key str: " + json);
        }

        // Mixed raw + escaped surrogate halves must NEVER pair across escape boundaries.
        String[] mixedSurrogates = {
            "\"" + '\uD83D' + "\\uDE00\"",
            "\"\\uD83D" + '\uDE00' + "\"",
            "\"" + '\uD83D' + "\\n\"",
            "\"\\n" + '\uDC00' + "\""
        };
        for (String json : mixedSurrogates) {
            assertWireFormat(() -> JsonReader.of(json).readString(), "mixed readString: " + json);
            assertWireFormat(() -> JsonReader.of(json).skipValue(), "mixed skipValue: " + json);
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of("{" + json + ":1}");
                r.beginObject();
                r.nextField();
            }, "mixed nextField: " + json);
        }
    }

    // ---- Field key matching ----

    @Test
    void fieldNameHashMatchesUtf8Bytes() {
        String[] names = {"", "name", "@type", "é", "café", "中", "€", "😀", "aé中😀", "x\uD800y"};
        for (String name : names) {
            byte[] utf8 = utf8(name);
            assertEquals(JsonSpi.hashFieldName(utf8), JsonSpi.hashFieldName(name), name);
        }
    }

    @Test
    void escapedKeyMatchesLiteralKey() {
        JsonReader r = JsonReader.of("{\"\\u006eame\":\"alice\"}");
        r.beginObject();
        assertTrue(r.nextField());
        assertTrue(r.fieldNameEquals(utf8("name")));
        assertEquals(JsonSpi.hashFieldName("name"), r.fieldNameHash());
        assertEquals("name", r.fieldName());
        assertEquals("alice", r.readString());
        assertFalse(r.nextField());
        r.endObject();
        r.ensureEnd();
    }

    // ---- Direct JsonCharStrings & JsonStrings unit tests ----

    @Test
    void jsonCharStringsValidationAndOffsets() {
        // Empty / inverted slice guards
        assertEquals(0, JsonCharStrings.validatePlainJsonChars(new char[0], 0, 0));
        assertEquals(0, JsonCharStrings.validateNoBackslashCtrlSurrogate(new char[0], 0, 0));
        assertEquals(0, JsonCharStrings.validateNoBackslashCtrlSurrogate(new char[]{'a'}, 1, 1));
        assertEquals(0, JsonCharStrings.validateNoBackslashCtrlSurrogate(new char[]{'a'}, 1, 0));

        // Valid plain JSON chars: ASCII, Latin-1, CJK, surrogate pairs (non-negative means valid)
        String valid = "abcé中€😀hello😀";
        char[] validChars = valid.toCharArray();
        assertTrue(JsonCharStrings.validatePlainJsonChars(validChars, 0, validChars.length) >= 0);
        assertTrue(JsonCharStrings.validateNoBackslashCtrlSurrogate(validChars, 0, validChars.length) >= 0);

        // Rejects quote, backslash, control chars, lone surrogates (< 0 means invalid)
        String[] invalidPlain = {
            "a\"b", "a\\b", "a\nb", "a\u0000b", "a\u001Fb",
            "\uD800", "\uDC00", "\uDC00\uD800", "a\uD83D", "\uD83Da", "😀\uD83D"
        };
        for (String s : invalidPlain) {
            char[] cs = s.toCharArray();
            assertTrue(JsonCharStrings.validatePlainJsonChars(cs, 0, cs.length) < 0, "plain: " + s);
        }

        // validateNoBackslashCtrlSurrogate allows '"' (caller already excluded it via indexOf('"'))
        // while still rejecting backslash, control chars, and lone surrogates.
        assertTrue(JsonCharStrings.validateNoBackslashCtrlSurrogate("ab\"cd".toCharArray(), 0, 5) >= 0);
        String[] invalidNoBackslash = {
            "a\\b", "a\u0000b", "a\u001Fb", "\uD800", "\uDC00", "\uDC00\uD800", "a\uD83D", "\uD83Da"
        };
        for (String s : invalidNoBackslash) {
            char[] cs = s.toCharArray();
            assertTrue(JsonCharStrings.validateNoBackslashCtrlSurrogate(cs, 0, cs.length) < 0, "noback: " + s);
        }

        // countUtf8ExtraBytes parity across char[]
        String[] samples = {"", "abc", "é", "café", "中", "日本語", "😀", "aé中😀b", "😀😀😀"};
        for (String s : samples) {
            int expectedExtra = utf8(s).length - s.length();
            assertEquals(expectedExtra, JsonCharStrings.countUtf8ExtraBytes(s.toCharArray(), 0, s.length()), "char[]: " + s);
        }

        // utf8ByteOffset accuracy
        String mixed = "aé中😀z"; // lengths: 1, 2, 3, 4 (2 chars), 1
        assertEquals(0L, JsonCharStrings.utf8ByteOffset(mixed, 0));
        assertEquals(1L, JsonCharStrings.utf8ByteOffset(mixed, 1));
        assertEquals(3L, JsonCharStrings.utf8ByteOffset(mixed, 2));
        assertEquals(6L, JsonCharStrings.utf8ByteOffset(mixed, 3));
        assertEquals(10L, JsonCharStrings.utf8ByteOffset(mixed, 5));
        assertEquals(11L, JsonCharStrings.utf8ByteOffset(mixed, 6));
    }

    @Test
    void validatePlainJsonCharsExhaustiveSingleCharOracle() {
        char[] single = new char[1];
        for (int code = 0; code <= 0xFFFF; code++) {
            char c = (char) code;
            String s = String.valueOf(c);
            single[0] = c;

            int expectedString;
            if (code < 0x20 || code == '"' || code == '\\'
                || (code >= 0xD800 && code <= 0xDFFF)) {
                expectedString = -1;
            } else if (code <= 0xFF) {
                expectedString = 0;
            } else {
                expectedString = 1;
            }
            int expectedChars = expectedString < 0 ? -1 : 0;

            assertEquals(
                expectedString,
                JsonCharStrings.validatePlainJsonChars(s),
                () -> String.format("String overload U+%04X", (int) c));
            assertEquals(
                expectedChars,
                JsonCharStrings.validatePlainJsonChars(single, 0, 1),
                () -> String.format("char[] overload U+%04X", (int) c));
        }
    }

    @Test
    void validatePlainJsonCharsAlignmentAndBoundaryOracle() {
        // Empty string
        assertValidatePlainMatchesOracle("");

        // Uniform backgrounds across lengths 0..16 (all mod-4 main loop & 0..3 tail offsets)
        char[] bases = {'a', '\u0080', '\u00E9', '\u00FF', '\u0100', '中', '\uD7FF', '\uE000', '\uFFFF'};
        for (char base : bases) {
            for (int len = 0; len <= 16; len++) {
                assertValidatePlainMatchesOracle(String.valueOf(base).repeat(len));
            }
        }

        // Single probe character injected at every position for lengths 1..12 on each background class
        char[] bgClasses = {'a', '\u00E9', '中', '\uE000'};
        char[] probes = {
            '\u0000', '\u0008', '\u001F', '\u0020', '"', '\\', '\u007F',
            '\u0080', '\u00FF', '\u0100', '\uD7FF',
            '\uD800', '\uDBFF', '\uDC00', '\uDFFF',
            '\uE000', '\uFFFD', '\uFFFF'
        };
        for (char bg : bgClasses) {
            for (int len = 1; len <= 12; len++) {
                char[] buf = new char[len];
                for (char probe : probes) {
                    for (int pos = 0; pos < len; pos++) {
                        Arrays.fill(buf, bg);
                        buf[pos] = probe;
                        assertValidatePlainMatchesOracle(new String(buf));
                    }
                }
            }
        }

        // Valid and invalid surrogate pairs at every alignment offset (including i+3/i+4 main-loop straddle)
        String[] pairUnits = {
            "\uD800\uDC00", // min supplementary U+10000
            "\uD83D\uDE00", // emoji U+1F600
            "\uDBFF\uDFFF", // max supplementary U+10FFFF
            "\uDC00\uD800", // reversed (invalid)
            "\uD800\uD800", // high + high (invalid)
            "\uDC00\uDC00", // low + low (invalid)
            "\uD800a",      // high + ASCII (invalid)
            "a\uDC00"       // ASCII + low (invalid)
        };
        for (char bg : bgClasses) {
            for (int len = 2; len <= 12; len++) {
                char[] buf = new char[len];
                for (String unit : pairUnits) {
                    for (int pos = 0; pos <= len - 2; pos++) {
                        Arrays.fill(buf, bg);
                        buf[pos] = unit.charAt(0);
                        buf[pos + 1] = unit.charAt(1);
                        assertValidatePlainMatchesOracle(new String(buf));
                    }
                }
            }
        }

        // Repeated surrogate pairs and mixed ASCII + Latin-1 + CJK + surrogates + E000..FFFF
        for (int pairs = 1; pairs <= 6; pairs++) {
            String rep = "\uD83D\uDE00".repeat(pairs);
            assertValidatePlainMatchesOracle(rep);
            assertValidatePlainMatchesOracle(rep + "\uD800");
            assertValidatePlainMatchesOracle("\uDC00" + rep);
            assertValidatePlainMatchesOracle("a" + rep + "b");
            assertValidatePlainMatchesOracle("中" + rep + "\uE000");
        }

        String[] mixedPrefixes = {"", "a", "ab", "abc", "abcd", "中", "中中", "中中中", "éé"};
        String mixedCore = "abc\u0080\u00E9\u00FF\u0100中文\uD7FF\uD800\uDC00😀\uDBFF\uDFFF\uE000\uFFFFxyz";
        for (String prefix : mixedPrefixes) {
            String valid = prefix + mixedCore;
            assertValidatePlainMatchesOracle(valid);
            assertValidatePlainMatchesOracle(valid + "\"");
            assertValidatePlainMatchesOracle(valid + "\\");
            assertValidatePlainMatchesOracle(valid + "\u001F");
            assertValidatePlainMatchesOracle(valid + "\uD83D");
            assertValidatePlainMatchesOracle(valid + "\uDE00");
        }
    }

    @Test
    void validatePlainJsonCharsLongCjkEmojiAndAsciiReturnOracle() {
        String cjkBlock16 = "中文基准测试数据，索引、吞吐。"; // 15 chars -> pad to 16
        String cjkUnit16 = cjkBlock16 + "快"; // exact 16 CJK/fullwidth chars including U+FF0C (> 0xD7FF)
        assertEquals(16, cjkUnit16.length());

        // 1. Long pure CJK (64 / 256 / 512 chars): valid and invalid probes at head / mid / tail
        int[] cjkLengths = {64, 256, 512};
        String[] badProbes = {"\"", "\\", "\u0000", "\n", "\u001F", "\uD83D", "\uDE00", "\uDC00\uD800"};
        for (int len : cjkLengths) {
            String pureCjk = cjkUnit16.repeat(len / 16);
            assertEquals(len, pureCjk.length());
            assertValidatePlainMatchesOracle(pureCjk);
            int mid = len / 2;
            for (String probe : badProbes) {
                assertValidatePlainMatchesOracle(probe + pureCjk);
                assertValidatePlainMatchesOracle(pureCjk.substring(0, mid) + probe + pureCjk.substring(mid));
                assertValidatePlainMatchesOracle(pureCjk + probe);
            }
        }

        // 2. Long pure CJK + Emoji surrogate pairs (valid pairs + malformed surrogate injections)
        String cjkEmojiUnit = "中文段落缓冲复用🚀✨😀吞吐测量，全角标点。";
        for (int repeats : new int[]{3, 11, 22}) {
            String cjkEmoji = cjkEmojiUnit.repeat(repeats);
            assertValidatePlainMatchesOracle(cjkEmoji);
            int mid = cjkEmoji.length() / 2;
            // Ensure mid does not split an existing surrogate pair when constructing valid/invalid variants
            if (Character.isLowSurrogate(cjkEmoji.charAt(mid))) {
                mid++;
            }
            for (String probe : badProbes) {
                assertValidatePlainMatchesOracle(cjkEmoji.substring(0, mid) + probe + cjkEmoji.substring(mid));
                assertValidatePlainMatchesOracle(cjkEmoji + probe);
            }
        }

        // 3. ASCII prefix -> long CJK -> returning ASCII (exercises break from 4-way ASCII loop into Tail)
        String longCjk64 = cjkUnit16.repeat(4);
        String longCjk128 = cjkUnit16.repeat(8);
        String[] asciiPrefixes = {"", "a", "ab", "abc", "abcd", "abcde", "prefix-012345678", "prefix-0123456789abc"};
        String asciiTailSafe = "returning-ascii-segment-0123456789-ok";
        for (String prefix : asciiPrefixes) {
            for (String middle : new String[]{longCjk64, longCjk128, longCjk64 + "🚀✨😀" + longCjk64}) {
                String valid = prefix + middle + asciiTailSafe;
                assertValidatePlainMatchesOracle(valid);

                // Verify Tail accurately rejects escapes, control chars, and lone surrogates in returning ASCII
                for (String probe : badProbes) {
                    assertValidatePlainMatchesOracle(prefix + middle + probe + asciiTailSafe);
                    assertValidatePlainMatchesOracle(prefix + middle + "ascii-mid-" + probe + "-end");
                    assertValidatePlainMatchesOracle(prefix + middle + asciiTailSafe + probe);
                }
            }

            // ASCII prefix -> Latin-1 (0x80..0xFF) -> returning ASCII must still return 0 unless invalid
            String latin1Valid = prefix + "café résumé \u0080\u00FF" + asciiTailSafe;
            assertValidatePlainMatchesOracle(latin1Valid);
            for (String probe : badProbes) {
                assertValidatePlainMatchesOracle(prefix + "café résumé" + asciiTailSafe + probe);
            }
        }
    }

    @Test
    void validatePlainJsonCharsSliceBoundariesDoNotReadOutsideRange() {
        // Poison characters placed immediately before start and at end must never leak into slice validation.
        char[] poisons = {'\u0000', '"', '\\', '\uD800', '\uDC00'};
        String[] slices = {
            "",
            "a",
            "ab",
            "abc",
            "abcd",
            "abcde",
            "abcdefg",
            "abcdefgh",
            "ééééé",
            "中文测试字",
            "\uE000\uFFFD\uFFFF\uE001\uE002",
            "a😀b",
            "abc😀def",
            "中中中😀中",
            "abc\"def",
            "中中中\\中",
            "中中中\u0001中",
            "\uD800",        // lone high at slice end even when a[end] is low surrogate
            "\uDC00",        // lone low at slice start even when a[start-1] is high surrogate
            "abc\uD800",     // lone high at slice end after ASCII
            "\uDC00abc",     // lone low at slice start before ASCII
            "中中中\uD800",  // lone high at slice end after BMP
            "\uDC00中中中"   // lone low at slice start before BMP
        };

        int[] starts = {1, 2, 3, 4, 5, 7};
        int[] trailing = {1, 2, 3, 4};

        for (String slice : slices) {
            int expected = referenceValidatePlainJsonString(slice) < 0 ? -1 : 0;
            for (int start : starts) {
                for (int tail : trailing) {
                    int total = start + slice.length() + tail;
                    char[] buf = new char[total];
                    for (char leftPoison : poisons) {
                        for (char rightPoison : poisons) {
                            Arrays.fill(buf, 0, start, leftPoison);
                            slice.getChars(0, slice.length(), buf, start);
                            Arrays.fill(buf, start + slice.length(), total, rightPoison);
                            int actual = JsonCharStrings.validatePlainJsonChars(buf, start, start + slice.length());
                            assertEquals(
                                expected,
                                actual,
                                () -> String.format(
                                    "slice len=%d start=%d tail=%d left=U+%04X right=U+%04X",
                                    slice.length(), start, tail, (int) leftPoison, (int) rightPoison));
                        }
                    }
                }
            }
        }

        // Empty and inverted slices with non-zero offsets surrounded by poison chars
        char[] poisoned = {'"', '\\', '\u0000', '\uD800', '\uDC00'};
        assertEquals(0, JsonCharStrings.validatePlainJsonChars(poisoned, 2, 2));
        assertEquals(0, JsonCharStrings.validatePlainJsonChars(poisoned, 4, 2));
    }

    private static void assertValidatePlainMatchesOracle(String s) {
        int expectedString = referenceValidatePlainJsonString(s);
        int expectedChars = expectedString < 0 ? -1 : 0;
        assertEquals(expectedString, JsonCharStrings.validatePlainJsonChars(s), () -> "String: " + describe(s));
        char[] chars = s.toCharArray();
        assertEquals(
            expectedChars,
            JsonCharStrings.validatePlainJsonChars(chars, 0, chars.length),
            () -> "char[]: " + describe(s));
    }

    private static int referenceValidatePlainJsonString(String s) {
        boolean nonLatin1 = false;
        int len = s.length();
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if (c < 0x20 || c == '"' || c == '\\') {
                return -1;
            }
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= len || !Character.isLowSurrogate(s.charAt(i + 1))) {
                    return -1;
                }
                nonLatin1 = true;
                i++;
            } else if (Character.isLowSurrogate(c)) {
                return -1;
            } else if (c > 0xFF) {
                nonLatin1 = true;
            }
        }
        return nonLatin1 ? 1 : 0;
    }

    private static String describe(String s) {
        StringBuilder sb = new StringBuilder();
        sb.append("len=").append(s.length()).append(" [");
        for (int i = 0; i < s.length(); i++) {
            if (i > 0) {
                sb.append(' ');
            }
            sb.append(String.format("%04X", (int) s.charAt(i)));
        }
        return sb.append(']').toString();
    }

    @Test
    void jsonCharStringsCheckUtf8ByteLimitAndHex4() {
        String cjk10 = "中".repeat(10); // 30 UTF-8 bytes
        JsonCharStrings.checkUtf8ByteLimit(cjk10, 30);
        assertLimitExceeded(() -> JsonCharStrings.checkUtf8ByteLimit(cjk10, 29), "cjk10 max=29");

        String cjk9a = "中".repeat(9) + "a"; // 28 UTF-8 bytes
        JsonCharStrings.checkUtf8ByteLimit(cjk9a, 28);
        assertLimitExceeded(() -> JsonCharStrings.checkUtf8ByteLimit(cjk9a, 27), "cjk9a max=27");

        String emoji5 = "😀".repeat(5); // 20 UTF-8 bytes
        JsonCharStrings.checkUtf8ByteLimit(emoji5, 20);
        assertLimitExceeded(() -> JsonCharStrings.checkUtf8ByteLimit(emoji5, 19), "emoji5 max=19");

        // Lone surrogates must NOT throw WIRE_FORMAT in checkUtf8ByteLimit; counted conservatively as 3 bytes.
        JsonCharStrings.checkUtf8ByteLimit("\uD800", 3);
        assertLimitExceeded(() -> JsonCharStrings.checkUtf8ByteLimit("\uD800", 2), "lone high max=2");
        JsonCharStrings.checkUtf8ByteLimit("\uDC00", 3);
        assertLimitExceeded(() -> JsonCharStrings.checkUtf8ByteLimit("\uDC00", 2), "lone low max=2");

        // parseHex4
        assertEquals(0x0000, JsonCharStrings.parseHex4("0000", 0, 4));
        assertEquals(0xAbCd, JsonCharStrings.parseHex4("xxAbCd", 2, 6));
        assertEquals(0xFFFF, JsonCharStrings.parseHex4("fFfF", 0, 4));
        assertWireFormat(() -> JsonCharStrings.parseHex4("123", 0, 3), "truncated hex");
        assertWireFormat(() -> JsonCharStrings.parseHex4("123G", 0, 4), "invalid ascii hex");
        // High-Unicode chars whose low byte looks like ASCII '0' (0x30) or 'A' (0x41)
        assertWireFormat(() -> JsonCharStrings.parseHex4("012\u0130", 0, 4), "non-ascii U+0130");
        assertWireFormat(() -> JsonCharStrings.parseHex4("012\u0141", 0, 4), "non-ascii U+0141");
    }

    @Test
    void decodeUtf8CharParityAndRejections() {
        int[] boundaryCodePoints = {
            0x0080, 0x00E9, 0x07FF,
            0x0800, 0x4E2D, 0xD7FF, 0xE000, 0xFFFD, 0xFFFF,
            0x10000, 0x1F600, 0x10FFFF
        };
        for (int cp : boundaryCodePoints) {
            String s = new String(Character.toChars(cp));
            byte[] encoded = utf8(s);
            int strict = JsonStrings.decodeUtf8Char(encoded, 0, encoded.length, 0);
            assertEquals(encoded.length, strict >>> 24, "seqLen U+" + Integer.toHexString(cp));
            assertEquals(cp, strict & 0x00FF_FFFF, "cp U+" + Integer.toHexString(cp));

            // Also test non-zero offset and baseOffset.
            byte[] padded = wrap(new byte[]{'x', 'y', 'z'}, encoded, new byte[]{'!'});
            assertEquals(strict, JsonStrings.decodeUtf8Char(padded, 3, padded.length, 1));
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
            assertEquals(ProtoException.Kind.DECODE_ERROR, ex.kind(), label);
            assertTrue(
                ex.getMessage().contains("at byte 2"),
                label + ": " + ex.getMessage());
            assertWireFormat(
                () -> JsonStrings.validateUtf8Char(padded, 3, padded.length, 1),
                "validate " + label);
        }
    }

    @Test
    void decodeUtf8CharSignedByteBoundaryCases() {
        // Positive ASCII bytes must be rejected by decodeUtf8Char (not misclassified as >= 0xE0).
        for (byte ascii : new byte[]{0x00, 0x20, 0x41, 0x7F}) {
            byte[] buf = {ascii, (byte) 0x80, (byte) 0x80, (byte) 0x80};
            assertWireFormat(() -> JsonStrings.decodeUtf8Char(buf, 0, buf.length, 0), "ascii 0x" + Integer.toHexString(ascii));
        }

        // Exact valid boundary sequences across 2-, 3-, and 4-byte RFC 3629 ranges.
        byte[][] validSeqs = {
            {(byte) 0xC2, (byte) 0x80},                                     // U+0080 (min 2-byte)
            {(byte) 0xDF, (byte) 0xBF},                                     // U+07FF (max 2-byte)
            {(byte) 0xE0, (byte) 0xA0, (byte) 0x80},                        // U+0800 (min 3-byte)
            {(byte) 0xE0, (byte) 0xBF, (byte) 0xBF},                        // U+0FFF
            {(byte) 0xED, (byte) 0x9F, (byte) 0xBF},                        // U+D7FF (pre-surrogate)
            {(byte) 0xEE, (byte) 0x80, (byte) 0x80},                        // U+E000 (post-surrogate)
            {(byte) 0xEF, (byte) 0xBF, (byte) 0xBF},                        // U+FFFF (max 3-byte)
            {(byte) 0xF0, (byte) 0x90, (byte) 0x80, (byte) 0x80},           // U+10000 (min 4-byte)
            {(byte) 0xF0, (byte) 0xBF, (byte) 0xBF, (byte) 0xBF},           // U+3FFFF
            {(byte) 0xF4, (byte) 0x8F, (byte) 0xBF, (byte) 0xBF}            // U+10FFFF (max Unicode)
        };
        int[] expectedCps = {
            0x0080, 0x07FF, 0x0800, 0x0FFF, 0xD7FF, 0xE000, 0xFFFF, 0x10000, 0x3FFFF, 0x10FFFF
        };
        for (int i = 0; i < validSeqs.length; i++) {
            int packed = JsonStrings.decodeUtf8Char(validSeqs[i], 0, validSeqs[i].length, 0);
            assertEquals(validSeqs[i].length, packed >>> 24, "len idx=" + i);
            assertEquals(expectedCps[i], packed & 0x00FF_FFFF, "cp idx=" + i);
        }

        // Exact continuation boundary failures (0x7F and 0xC0) in every byte position.
        byte[][] invalidBoundaries = {
            {(byte) 0xC1, (byte) 0xBF},
            {(byte) 0xC2, (byte) 0x7F},
            {(byte) 0xC2, (byte) 0xC0},
            {(byte) 0xE0, (byte) 0x9F, (byte) 0xBF},
            {(byte) 0xE0, (byte) 0xC0, (byte) 0x80},
            {(byte) 0xE0, (byte) 0xA0, (byte) 0xC0},
            {(byte) 0xED, (byte) 0xA0, (byte) 0x80},
            {(byte) 0xF0, (byte) 0x8F, (byte) 0xBF, (byte) 0xBF},
            {(byte) 0xF0, (byte) 0xC0, (byte) 0x80, (byte) 0x80},
            {(byte) 0xF0, (byte) 0x90, (byte) 0xC0, (byte) 0x80},
            {(byte) 0xF0, (byte) 0x90, (byte) 0x80, (byte) 0xC0},
            {(byte) 0xF4, (byte) 0x90, (byte) 0x80, (byte) 0x80},
            {(byte) 0xF5, (byte) 0x80, (byte) 0x80, (byte) 0x80}
        };
        for (byte[] seq : invalidBoundaries) {
            assertWireFormat(() -> JsonStrings.decodeUtf8Char(seq, 0, seq.length, 0), toHex(seq));
        }
    }

    // ---- Helpers ----

    private static void assertLimitExceeded(Executable action, String label) {
        ProtoException ex = assertThrows(ProtoException.class, action, label);
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED, ex.kind(), label + ": " + ex.getMessage());
    }

    private static void assertWireFormat(Executable action, String label) {
        ProtoException ex = assertThrows(ProtoException.class, action, label);
        assertEquals(ProtoException.Kind.DECODE_ERROR, ex.kind(), label + ": " + ex.getMessage());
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

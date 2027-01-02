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
        assertTrue(JsonCharStrings.validateNoBackslashCtrlSurrogate("", 0, 0));
        assertTrue(JsonCharStrings.validateNoBackslashCtrlSurrogate("a", 1, 1));
        assertTrue(JsonCharStrings.validateNoBackslashCtrlSurrogate("a", 1, 0));

        // Valid plain JSON chars: ASCII, Latin-1, CJK, fullwidth/BMP >= 0xE000, surrogate pairs
        String valid = "abcé中，€\uE000\uFFFD\uFFFF🚀✨😀hello🚀中😀";
        char[] validChars = valid.toCharArray();
        assertTrue(JsonCharStrings.validatePlainJsonChars(validChars, 0, validChars.length) >= 0);
        assertTrue(JsonCharStrings.validateNoBackslashCtrlSurrogate(valid, 0, valid.length()));

        // Rejects quote, backslash, control chars, lone/reversed/trailing surrogates
        String[] invalidPlain = {
            "a\"b", "a\\b", "a\nb", "a\u0000b", "a\u001Fb",
            "\uD800", "\uDC00", "\uDC00\uD800", "a\uD83D", "\uD83Da", "\uD83D\uD800", "😀\uD83D"
        };
        for (String s : invalidPlain) {
            char[] cs = s.toCharArray();
            assertTrue(JsonCharStrings.validatePlainJsonChars(cs, 0, cs.length) < 0, "plain: " + s);
        }

        // validateNoBackslashCtrlSurrogate allows '"' (caller already excluded it via indexOf('"'))
        // while still rejecting backslash, control chars, and lone/reversed/trailing surrogates.
        assertTrue(JsonCharStrings.validateNoBackslashCtrlSurrogate("ab\"cd", 0, 5));
        String[] invalidNoBackslash = {
            "a\\b", "a\nb", "a\u0000b", "a\u001Fb",
            "\uD800", "\uDC00", "\uDC00\uD800", "a\uD83D", "\uD83Da", "\uD83D\uD800", "😀\uD83D"
        };
        for (String s : invalidNoBackslash) {
            assertFalse(JsonCharStrings.validateNoBackslashCtrlSurrogate(s, 0, s.length()), "noback: " + s);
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

    @Test
    void validateNoBackslashCtrlSurrogateStringOracleAndSliceBoundaries() {
        // 1. Exhaustive single-char oracle over all 65,536 UTF-16 code units (full & embedded slice).
        //    Contract: caller has already excluded '"' (via indexOf('"')); validator checks
        //    c >= 0x20, c != '\\', and valid UTF-16 surrogate pairing within [start, end).
        for (int code = 0; code <= 0xFFFF; code++) {
            char c = (char) code;
            boolean expected = code >= 0x20
                && code != '\\'
                && (code < 0xD800 || code > 0xDFFF);
            String single = String.valueOf(c);
            assertEquals(
                expected,
                JsonCharStrings.validateNoBackslashCtrlSurrogate(single, 0, 1),
                () -> String.format("single U+%04X", (int) c));
            // Embedded between poison high/low surrogates so out-of-range reads would corrupt pairing
            String framed = "\uD800" + c + "\uDC00";
            assertEquals(
                expected,
                JsonCharStrings.validateNoBackslashCtrlSurrogate(framed, 1, 2),
                () -> String.format("framed U+%04X", (int) c));
        }

        // 2. Empty and inverted slices surrounded by poison characters must return true
        String poisoned = "\"\\\u0000\uD800\uDC00";
        assertTrue(JsonCharStrings.validateNoBackslashCtrlSurrogate(poisoned, 0, 0));
        assertTrue(JsonCharStrings.validateNoBackslashCtrlSurrogate(poisoned, 2, 2));
        assertTrue(JsonCharStrings.validateNoBackslashCtrlSurrogate(poisoned, 5, 5));
        assertTrue(JsonCharStrings.validateNoBackslashCtrlSurrogate(poisoned, 4, 2));
        assertTrue(JsonCharStrings.validateNoBackslashCtrlSurrogate(poisoned, 5, 0));

        // 3. Slice boundary isolation across fullwidth punctuation (U+FF0C etc.), consecutive &
        //    interleaved surrogate pairs (re-entering inner CountedLoop), and lone surrogates.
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
            "a\u0020\u007Fb",
            "\u0080\u00E9\u00FF\u00A2\u00F1",
            "中文测试，全角标点：！（结束）",
            "\uE000\uFF0C\uFFFD\uFFFF\uE001",
            "\uD800\uDC00",
            "\uDBFF\uDFFF",
            "🚀✨😀",
            "🚀a✨中，😀end",
            "abc🚀def，中文✨ghi😀jkl",
            "a😀b",
            "abc😀def",
            "abcd😀efgh",
            "中中中😀中",
            "abcd中文returning-ascii-0123",
            "abc\"def",       // allowed by contract (caller excludes '"' via indexOf('"'))
            "abcd\"efgh",
            "abc\\def",
            "abcd\\efgh",
            "中中中\\中",
            "🚀abc\\def",
            "🚀中，\u001F✨",
            "abc\u0000def",
            "abcd\ndef",
            "中中中\u001F中",
            "\uD800",        // lone high at slice end even when s.charAt(end) == '\uDC00'
            "\uDC00",        // lone low at slice start even when s.charAt(start - 1) == '\uD800'
            "abc\uD800",
            "abcd\uD83D",
            "\uDC00abc",
            "\uDC00abcd",
            "中中中\uD800",
            "\uDC00中中中",
            "\uDC00\uD800",
            "🚀\uD83D",
            "🚀\uDC00",
            "🚀中，✨\uD800",
            "🚀中，✨\uDC00abc",
            "🚀abc\uDC00\uD800xyz",
            "abcd\uDC00\uD800ef",
            "abcd\uD83D\uD800ef",
            "abcd\uD83Daef"
        };
        int[] starts = {0, 1, 2, 3, 4, 5, 7};
        int[] trailing = {0, 1, 2, 3, 4};

        for (String slice : slices) {
            boolean expected = referenceValidateNoBackslashCtrlSurrogate(slice);
            for (int start : starts) {
                for (int tail : trailing) {
                    for (char leftPoison : poisons) {
                        for (char rightPoison : poisons) {
                            String full = String.valueOf(leftPoison).repeat(start)
                                + slice
                                + String.valueOf(rightPoison).repeat(tail);
                            boolean actual = JsonCharStrings.validateNoBackslashCtrlSurrogate(
                                full, start, start + slice.length());
                            assertEquals(
                                expected,
                                actual,
                                () -> String.format(
                                    "slice=%s start=%d tail=%d left=U+%04X right=U+%04X",
                                    describe(slice), start, tail, (int) leftPoison, (int) rightPoison));
                        }
                    }
                }
            }
        }
    }

    private static boolean referenceValidateNoBackslashCtrlSurrogate(String s) {
        int len = s.length();
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if (c < 0x20 || c == '\\') {
                return false;
            }
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= len || !Character.isLowSurrogate(s.charAt(i + 1))) {
                    return false;
                }
                i++;
            } else if (Character.isLowSurrogate(c)) {
                return false;
            }
        }
        return true;
    }

    @Test
    void stringModeLongStringsReadSkipAndZeroCharScratch() {
        int[] lengthBoundaries = {23, 24, 25, 256, 511, 512, 513, 1025};

        // 1. Valid strings across all character classes and length boundaries: read, skip, and charScratch == null
        for (int len : lengthBoundaries) {
            String[] validPayloads = {
                buildPattern("abcdef0123456789 \u007F", len),                      // pure ASCII incl. 0x20 & 0x7F
                buildPattern("\u0080é\u00FFcafé", len),                              // Latin-1
                buildPattern("中文测试数据吞吐", len),                                // CJK
                buildPattern("\uE000\uFF0C\uFFFD\uFFFF", len),                       // BMP 0xE000..0xFFFF
                "a".repeat(len - 2) + "\uD83D\uDE00",                                // surrogate pair at end-2
                "\uD800\uDC00" + "a".repeat(len - 4) + "\uDBFF\uDFFF"                // surrogate pairs at 0 & end-2
            };
            for (String payload : validPayloads) {
                assertEquals(len, payload.length());
                String json = "\"" + payload + "\"";

                JsonReader readR = JsonReader.of(json);
                assertEquals(payload, readR.readString(), "read len=" + len);
                readR.ensureEnd();
                assertNull(readR.charScratch, "readString must not allocate charScratch len=" + len);

                JsonReader skipR = JsonReader.of(json);
                skipR.skipValue();
                skipR.ensureEnd();
                assertNull(skipR.charScratch, "skipValue must not allocate charScratch len=" + len);

                // Object unknown-field skip + subsequent read on same reader
                String objJson = "{\"skip\":" + json + ",\"keep\":" + json + ",\"n\":42}";
                JsonReader objR = JsonReader.of(objJson);
                objR.beginObject();
                assertTrue(objR.nextField());
                assertEquals("skip", objR.fieldName());
                objR.skipValue();
                assertTrue(objR.nextField());
                assertEquals("keep", objR.fieldName());
                assertEquals(payload, objR.readString(), "obj read len=" + len);
                assertTrue(objR.nextField());
                assertEquals("n", objR.fieldName());
                assertEquals(42, objR.readInt32());
                assertFalse(objR.nextField());
                objR.endObject();
                objR.ensureEnd();
                assertNull(objR.charScratch, "object skip+read must not allocate charScratch len=" + len);
            }
        }

        // 2. Valid surrogate pairs placed explicitly at p=0, 23, 24, 25, 255, 256, 511, 512, and end-2
        int[] pairOffsets = {0, 23, 24, 25, 255, 256, 511, 512};
        for (int off : pairOffsets) {
            for (int tailLen : new int[]{0, 1, 2, 17, 513}) {
                String payload = "a".repeat(off) + "😀" + "b".repeat(tailLen);
                String json = "\"" + payload + "\"";

                JsonReader readR = JsonReader.of(json);
                assertEquals(payload, readR.readString(), "surrogate off=" + off + " tail=" + tailLen);
                readR.ensureEnd();
                assertNull(readR.charScratch, "surrogate read charScratch off=" + off);

                JsonReader skipR = JsonReader.of(json);
                skipR.skipValue();
                skipR.ensureEnd();
                assertNull(skipR.charScratch, "surrogate skip charScratch off=" + off);
            }
        }

        // 2b. Interleaved/consecutive surrogate pairs with CJK, fullwidth punctuation U+FF0C, and ASCII
        //     (verifies repeated re-entry into inner CountedLoop and zero charScratch allocation)
        String[] interleavedPayloads = {
            "中文全角逗号，继续扫描🚀✨再接ASCII-0123456789，再接中文🚀最后结束！",
            "🚀✨😀".repeat(20),
            "prefix-24-chars-01234567" + "中文，ASCII，🚀✨café，".repeat(16) + "tail-ascii-ok",
            "a".repeat(20) + "，中文🚀" + "b".repeat(100) + "✨中，" + "c".repeat(200) + "😀"
        };
        for (String payload : interleavedPayloads) {
            String json = "\"" + payload + "\"";
            JsonReader readR = JsonReader.of(json);
            assertEquals(payload, readR.readString());
            readR.ensureEnd();
            assertNull(readR.charScratch);

            JsonReader skipR = JsonReader.of(json);
            skipR.skipValue();
            skipR.ensureEnd();
            assertNull(skipR.charScratch);

            // Inject invalid char after multiple valid surrogate re-entries
            for (String badTail : new String[]{"\uD83D", "\uDC00", "\uDC00\uD800", "\u001F"}) {
                String badJson = "\"" + payload + badTail + "tail\"";
                assertWireFormat(() -> JsonReader.of(badJson).readString(), "reentry bad read");
                assertWireFormat(() -> JsonReader.of(badJson).skipValue(), "reentry bad skip");
            }
        }

        // 3. Invalid characters (control chars, lone high/low surrogates, reversed pairs) at critical positions
        int[] probePositions = {0, 23, 24, 25, 256, 511, 512, 1024};
        record InvalidCase(String label, String badSeq) {
        }
        InvalidCase[] invalidCases = {
            new InvalidCase("ctrl-0x00", "\u0000"),
            new InvalidCase("ctrl-LF", "\n"),
            new InvalidCase("ctrl-0x1F", "\u001F"),
            new InvalidCase("lone-high-D800", "\uD800"),
            new InvalidCase("lone-high-D83D-ascii", "\uD83Da"),
            new InvalidCase("lone-high-D83D-cjk", "\uD83D中"),
            new InvalidCase("high-high", "\uD83D\uD800"),
            new InvalidCase("lone-low-DC00", "\uDC00"),
            new InvalidCase("reversed-pair", "\uDC00\uD800")
        };
        for (int pos : probePositions) {
            String prefix = "a".repeat(pos);
            for (InvalidCase tc : invalidCases) {
                for (String suffix : new String[]{"", "z", "b".repeat(32)}) {
                    String json = "\"" + prefix + tc.badSeq + suffix + "\"";
                    String label = tc.label + " @" + pos + " suf=" + suffix.length();
                    assertWireFormat(() -> JsonReader.of(json).readString(), "read " + label);
                    assertWireFormat(() -> JsonReader.of(json).skipValue(), "skip " + label);
                    String objJson = "{\"skip\":" + json + ",\"ok\":1}";
                    assertWireFormat(() -> {
                        JsonReader r = JsonReader.of(objJson);
                        r.beginObject();
                        assertTrue(r.nextField());
                        r.skipValue();
                    }, "obj skip " + label);
                }
            }
        }

        // 4. Long escaped strings (> 24 and > 512): valid escapes & invalid escapes + unterminated
        int[] escapeOffsets = {24, 25, 256, 511, 512, 513, 1025};
        for (int off : escapeOffsets) {
            String prefix = "a".repeat(off);
            String escapedJson = "\"" + prefix + "\\\"\\\\\\n\\u0041\\u4E2D\\uD83D\\uDE00" + "end\"";
            String expected = prefix + "\"\\\nA中😀end";

            JsonReader readEsc = JsonReader.of(escapedJson);
            assertEquals(expected, readEsc.readString(), "esc read @" + off);
            readEsc.ensureEnd();

            JsonReader skipEsc = JsonReader.of(escapedJson);
            skipEsc.skipValue();
            skipEsc.ensureEnd();
            assertNull(skipEsc.charScratch, "skipStringStrSlow must not allocate charScratch @" + off);

            String objEsc = "{\"skip\":" + escapedJson + ",\"ok\":true}";
            JsonReader objEscR = JsonReader.of(objEsc);
            objEscR.beginObject();
            assertTrue(objEscR.nextField());
            objEscR.skipValue();
            assertTrue(objEscR.nextField());
            assertTrue(objEscR.readBool());
            assertFalse(objEscR.nextField());
            objEscR.endObject();
            objEscR.ensureEnd();
            assertNull(objEscR.charScratch);

            // Invalid escapes & unterminated long strings
            String[] badEscapes = {
                "\"" + prefix + "\\uD83D\"",
                "\"" + prefix + "\\uDC00\"",
                "\"" + prefix + "\\uD83D\\u0041\"",
                "\"" + prefix + '\uD83D' + "\\uDE00\"",
                "\"" + prefix + "\\uD83D" + '\uDE00' + "\"",
                "\"" + prefix + "\\x\"",
                "\"" + prefix + "\\u12\"",
                "\"" + prefix + "unterminated"
            };
            for (String bad : badEscapes) {
                assertWireFormat(() -> JsonReader.of(bad).readString(), "bad esc read @" + off);
                assertWireFormat(() -> JsonReader.of(bad).skipValue(), "bad esc skip @" + off);
            }
        }
    }

    private static String buildPattern(String unit, int exactLen) {
        StringBuilder sb = new StringBuilder(exactLen);
        while (sb.length() + unit.length() <= exactLen) {
            sb.append(unit);
        }
        if (sb.length() < exactLen) {
            sb.append(unit, 0, exactLen - sb.length());
        }
        return sb.toString();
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

    @Test
    void utf8FastPathValidRfc3629BoundariesAndAllLeadClasses() {
        record ValidUtf8Case(String label, byte[] rawUtf8, String expected) {
        }
        ValidUtf8Case[] cases = {
            // Smallest non-ASCII input ("中")
            new ValidUtf8Case("small CJK U+4E2D", new byte[]{(byte) 0xE4, (byte) 0xB8, (byte) 0xAD}, "\u4E2D"),
            // 2-byte fast branch [0xC2..0xDF]
            new ValidUtf8Case("min 2B U+0080", new byte[]{(byte) 0xC2, (byte) 0x80}, "\u0080"),
            new ValidUtf8Case("2B latin U+00E9", new byte[]{(byte) 0xC3, (byte) 0xA9}, "\u00E9"),
            new ValidUtf8Case("max 2B U+07FF", new byte[]{(byte) 0xDF, (byte) 0xBF}, "\u07FF"),
            // 3-byte 0xE0 delegated branch
            new ValidUtf8Case("min 3B U+0800", new byte[]{(byte) 0xE0, (byte) 0xA0, (byte) 0x80}, "\u0800"),
            new ValidUtf8Case("3B 0xE0 max U+0FFF", new byte[]{(byte) 0xE0, (byte) 0xBF, (byte) 0xBF}, "\u0FFF"),
            // 3-byte [0xE1..0xEC] fast branch
            new ValidUtf8Case("3B 0xE1 min U+1000", new byte[]{(byte) 0xE1, (byte) 0x80, (byte) 0x80}, "\u1000"),
            new ValidUtf8Case("3B 0xEC max U+CFFF", new byte[]{(byte) 0xEC, (byte) 0xBF, (byte) 0xBF}, "\uCFFF"),
            // 3-byte 0xED delegated branch (valid pre-surrogate)
            new ValidUtf8Case("3B 0xED min U+D000", new byte[]{(byte) 0xED, (byte) 0x80, (byte) 0x80}, "\uD000"),
            new ValidUtf8Case("3B 0xED max U+D7FF", new byte[]{(byte) 0xED, (byte) 0x9F, (byte) 0xBF}, "\uD7FF"),
            // 3-byte [0xEE..0xEF] fast branch (post-surrogate)
            new ValidUtf8Case("3B 0xEE min U+E000", new byte[]{(byte) 0xEE, (byte) 0x80, (byte) 0x80}, "\uE000"),
            new ValidUtf8Case("3B 0xEF U+FFFD", new byte[]{(byte) 0xEF, (byte) 0xBF, (byte) 0xBD}, "\uFFFD"),
            new ValidUtf8Case("max 3B U+FFFF", new byte[]{(byte) 0xEF, (byte) 0xBF, (byte) 0xBF}, "\uFFFF"),
            // 4-byte [0xF0..0xF4] delegated branch (surrogate pairs)
            new ValidUtf8Case("min 4B U+10000", new byte[]{(byte) 0xF0, (byte) 0x90, (byte) 0x80, (byte) 0x80}, "\uD800\uDC00"),
            new ValidUtf8Case("4B emoji U+1F600", new byte[]{(byte) 0xF0, (byte) 0x9F, (byte) 0x98, (byte) 0x80}, "\uD83D\uDE00"),
            new ValidUtf8Case("4B 0xF1 U+40000", new byte[]{(byte) 0xF1, (byte) 0x80, (byte) 0x80, (byte) 0x80}, "\uD8C0\uDC00"),
            new ValidUtf8Case("4B 0xF3 U+FFFFF", new byte[]{(byte) 0xF3, (byte) 0xBF, (byte) 0xBF, (byte) 0xBF}, "\uDBBF\uDFFF"),
            new ValidUtf8Case("max 4B U+10FFFF", new byte[]{(byte) 0xF4, (byte) 0x8F, (byte) 0xBF, (byte) 0xBF}, "\uDBFF\uDFFF")
        };

        for (ValidUtf8Case tc : cases) {
            byte[] json = wrap(new byte[]{'"'}, tc.rawUtf8, new byte[]{'"'});
            JsonReader r = JsonReader.of(json);
            assertEquals(tc.expected, r.readString(), tc.label);
            r.ensureEnd();
        }

        // Small input ("中") must allocate floor capacity INITIAL_SCRATCH_CAPACITY (64), not over-allocate 1024.
        JsonReader small = JsonReader.of(new byte[]{'"', (byte) 0xE4, (byte) 0xB8, (byte) 0xAD, '"'});
        assertEquals("\u4E2D", small.readString());
        small.ensureEnd();
        assertNotNull(small.charScratch);
        assertEquals(64, small.charScratch.length);

        // Interleave ASCII (including space and 0x7F DEL) with every UTF-8 lead class in one readUtf8StringFast call.
        byte[] interleaved = {
            '"',
            ' ', (byte) 0xC2, (byte) 0x80,
            'a', (byte) 0xDF, (byte) 0xBF,
            0x7F, (byte) 0xE0, (byte) 0xA0, (byte) 0x80,
            'b', (byte) 0xE4, (byte) 0xB8, (byte) 0xAD,
            'c', (byte) 0xED, (byte) 0x9F, (byte) 0xBF,
            'd', (byte) 0xEE, (byte) 0x80, (byte) 0x80,
            'e', (byte) 0xF0, (byte) 0x90, (byte) 0x80, (byte) 0x80,
            'f', (byte) 0xF4, (byte) 0x8F, (byte) 0xBF, (byte) 0xBF,
            'z',
            '"'
        };
        String expectedInterleaved = " \u0080a\u07FF\u007F\u0800b\u4E2Dc\uD7FFd\uE000e\uD800\uDC00f\uDBFF\uDFFFz";
        JsonReader ri = JsonReader.of(interleaved);
        assertEquals(expectedInterleaved, ri.readString());
        ri.ensureEnd();
    }

    @Test
    void utf8ReadStringRejectsMalformedRfc3629WithExactByteOffsets() {
        byte[][] malformed = {
            // Overlong 2-byte, 3-byte, 4-byte
            {(byte) 0xC0, (byte) 0x80},
            {(byte) 0xC1, (byte) 0xBF},
            {(byte) 0xE0, (byte) 0x80, (byte) 0x80},
            {(byte) 0xE0, (byte) 0x9F, (byte) 0xBF},
            {(byte) 0xF0, (byte) 0x80, (byte) 0x80, (byte) 0x80},
            {(byte) 0xF0, (byte) 0x8F, (byte) 0xBF, (byte) 0xBF},
            // UTF-8 encoded lone surrogates (U+D800, U+DB7F, U+DBFF, U+DC00, U+DFFF)
            {(byte) 0xED, (byte) 0xA0, (byte) 0x80},
            {(byte) 0xED, (byte) 0xAD, (byte) 0xBF},
            {(byte) 0xED, (byte) 0xAF, (byte) 0xBF},
            {(byte) 0xED, (byte) 0xB0, (byte) 0x80},
            {(byte) 0xED, (byte) 0xBF, (byte) 0xBF},
            // Above U+10FFFF and invalid lead bytes
            {(byte) 0xF4, (byte) 0x90, (byte) 0x80, (byte) 0x80},
            {(byte) 0xF5, (byte) 0x80, (byte) 0x80, (byte) 0x80},
            {(byte) 0xFE},
            {(byte) 0xFF},
            // Stray continuation bytes
            {(byte) 0x80},
            {(byte) 0xBF},
            // Truncated 2-byte / 3-byte / 4-byte sequences
            {(byte) 0xC2},
            {(byte) 0xDF},
            {(byte) 0xE0},
            {(byte) 0xE0, (byte) 0xA0},
            {(byte) 0xE1},
            {(byte) 0xE1, (byte) 0x80},
            {(byte) 0xE4},
            {(byte) 0xE4, (byte) 0xB8},
            {(byte) 0xED},
            {(byte) 0xED, (byte) 0x80},
            {(byte) 0xEF},
            {(byte) 0xEF, (byte) 0xBF},
            {(byte) 0xF0},
            {(byte) 0xF0, (byte) 0x90},
            {(byte) 0xF0, (byte) 0x90, (byte) 0x80},
            {(byte) 0xF4},
            {(byte) 0xF4, (byte) 0x8F},
            {(byte) 0xF4, (byte) 0x8F, (byte) 0xBF},
            // Invalid continuation bytes (ASCII, 0x00, 0x7F, 0xC0) across 2B/3B/4B
            {(byte) 0xC2, 0x20},
            {(byte) 0xC2, 0x00},
            {(byte) 0xC2, 0x7F},
            {(byte) 0xC2, (byte) 0xC0},
            {(byte) 0xE4, 0x20, (byte) 0x80},
            {(byte) 0xE4, (byte) 0xB8, 0x20},
            {(byte) 0xE4, 0x7F, (byte) 0x80},
            {(byte) 0xE4, (byte) 0xB8, 0x7F},
            {(byte) 0xE4, (byte) 0xC0, (byte) 0x80},
            {(byte) 0xE4, (byte) 0xB8, (byte) 0xC0},
            {(byte) 0xE0, (byte) 0xA0, 0x20},
            {(byte) 0xE0, (byte) 0xC0, (byte) 0x80},
            {(byte) 0xED, 0x20, (byte) 0x80},
            {(byte) 0xED, (byte) 0x9F, 0x20},
            {(byte) 0xED, (byte) 0x9F, (byte) 0xC0},
            {(byte) 0xF0, 0x20, (byte) 0x80, (byte) 0x80},
            {(byte) 0xF0, (byte) 0x90, 0x20, (byte) 0x80},
            {(byte) 0xF0, (byte) 0x90, (byte) 0x80, 0x20},
            {(byte) 0xF0, (byte) 0x90, (byte) 0x80, (byte) 0xC0},
            {(byte) 0xF4, 0x20, (byte) 0x80, (byte) 0x80},
            {(byte) 0xF4, (byte) 0x8F, 0x20, (byte) 0x80},
            {(byte) 0xF4, (byte) 0x8F, (byte) 0x80, 0x20}
        };

        byte[] fastPrefix = {'"', 'a', (byte) 0xE4, (byte) 0xB8, (byte) 0xAD}; // 5 bytes: '"' + 'a' + "中"
        byte[] escPrefix = {'"', '\\', 'n', (byte) 0xE4, (byte) 0xB8, (byte) 0xAD}; // 6 bytes: '"' + "\n" + "中"

        for (byte[] seq : malformed) {
            String hex = toHex(seq);

            // 1. Directly at byte 1 in readUtf8StringFast (quoted)
            byte[] directQuoted = wrap(new byte[]{'"'}, seq, new byte[]{'"'});
            assertDecodeErrorMessage(
                () -> JsonReader.of(directQuoted).readString(),
                "invalid UTF-8 sequence at byte 1",
                "direct quoted " + hex);

            // 2. Directly at EOF without closing quote (exercises limit - p < 2 / < 3 / < 4 truncation)
            byte[] directEof = wrap(new byte[]{'"'}, seq, new byte[0]);
            assertDecodeErrorMessage(
                () -> JsonReader.of(directEof).readString(),
                "invalid UTF-8 sequence at byte 1",
                "direct eof " + hex);

            // 3. Inside readUtf8StringFast loop after ASCII + CJK prefix, with non-zero baseOffset
            byte[] afterPrefix = wrap(fastPrefix, seq, new byte[]{'"'});
            byte[] padded = wrap(new byte[]{'X', 'X', 'X', 'X', 'X', 'X', 'X'}, afterPrefix, new byte[]{'Y', 'Y'});
            assertDecodeErrorMessage(
                () -> JsonReader.of(padded, 7, afterPrefix.length).readString(),
                "invalid UTF-8 sequence at byte 5",
                "fast sliced " + hex);

            // 4. Inside unescapeUtf8StringSlow after escape + CJK, with non-zero baseOffset
            byte[] afterEsc = wrap(escPrefix, seq, new byte[]{'"'});
            byte[] escPadded = wrap(new byte[]{'P', 'P', 'P', 'P', 'P'}, afterEsc, new byte[]{'Q'});
            assertDecodeErrorMessage(
                () -> JsonReader.of(escPadded, 5, afterEsc.length).readString(),
                "invalid UTF-8 sequence at byte 6",
                "escape sliced " + hex);
        }
    }

    @Test
    void utf8ReadStringRejectsUnescapedControlCharsAndUnterminatedInFastAndEscapePaths() {
        for (int c = 0; c <= 0x1F; c++) {
            String hex = String.format("0x%02X", c);

            // 1. At byte 1 in readUtf8StringFast (zero prefix)
            byte[] direct = {'"', (byte) c, '"'};
            assertDecodeErrorMessage(
                () -> JsonReader.of(direct).readString(),
                "unescaped control character in JSON string at byte 1",
                "direct ctrl " + hex);

            // 2. Inside readUtf8StringFast after CJK char (offset 4), with non-zero baseOffset=3
            byte[] fastAfterCjk = {'"', (byte) 0xE4, (byte) 0xB8, (byte) 0xAD, (byte) c, '"'};
            byte[] fastPadded = wrap(new byte[]{'Z', 'Z', 'Z'}, fastAfterCjk, new byte[]{'W'});
            assertDecodeErrorMessage(
                () -> JsonReader.of(fastPadded, 3, fastAfterCjk.length).readString(),
                "unescaped control character in JSON string at byte 4",
                "fast ctrl " + hex);

            // 3. Inside unescapeUtf8StringSlow right after \n (offset 3)
            byte[] afterEsc = {'"', '\\', 'n', (byte) c, '"'};
            assertDecodeErrorMessage(
                () -> JsonReader.of(afterEsc).readString(),
                "unescaped control character in JSON string at byte 3",
                "escape ctrl " + hex);

            // 4. Inside unescapeUtf8StringSlow after \n + CJK (offset 6), with non-zero baseOffset=4
            byte[] afterEscCjk = {'"', '\\', 'n', (byte) 0xE4, (byte) 0xB8, (byte) 0xAD, (byte) c, '"'};
            byte[] escPadded = wrap(new byte[]{'Z', 'Z', 'Z', 'Z'}, afterEscCjk, new byte[]{'W'});
            assertDecodeErrorMessage(
                () -> JsonReader.of(escPadded, 4, afterEscCjk.length).readString(),
                "unescaped control character in JSON string at byte 6",
                "escape+cjk ctrl " + hex);
        }

        // Unterminated strings in fast and escape paths with exact offsets.
        byte[] unterminatedAscii = {'"', 'a', 'b', 'c'};
        assertDecodeErrorMessage(
            () -> JsonReader.of(unterminatedAscii).readString(),
            "unterminated JSON string at byte 4",
            "unterminated ascii");

        byte[] unterminatedUtf8 = {'"', (byte) 0xE4, (byte) 0xB8, (byte) 0xAD};
        assertDecodeErrorMessage(
            () -> JsonReader.of(unterminatedUtf8).readString(),
            "unterminated JSON string at byte 4",
            "unterminated utf8");

        byte[] unterminatedAfterEsc = {'"', '\\', 't', (byte) 0xE4, (byte) 0xB8, (byte) 0xAD};
        assertDecodeErrorMessage(
            () -> JsonReader.of(unterminatedAfterEsc).readString(),
            "unterminated JSON string at byte 6",
            "unterminated after escape");

        byte[] unterminatedEscAfterUtf8 = {'"', (byte) 0xE4, (byte) 0xB8, (byte) 0xAD, '\\'};
        assertDecodeErrorMessage(
            () -> JsonReader.of(unterminatedEscAfterUtf8).readString(),
            "unterminated escape sequence at byte 5",
            "unterminated escape after utf8");
    }

    @Test
    void utf8ReadStringPrefixOver1024SurrogateGrowBoundaryAndMixedEscapes() {
        // 1. prefixLen > 1024 followed by CJK, by 4B Emoji, and by escape + CJK + surrogate escape
        byte[] ascii1200 = new byte[1200];
        Arrays.fill(ascii1200, (byte) 'a');
        String expectedPrefix = "a".repeat(1200);

        byte[] prefixThenCjk = wrap(new byte[]{'"'}, wrap(ascii1200, new byte[]{(byte) 0xE4, (byte) 0xB8, (byte) 0xAD}, new byte[0]), new byte[]{'"'});
        JsonReader r1 = JsonReader.of(prefixThenCjk);
        assertEquals(expectedPrefix + "\u4E2D", r1.readString());
        r1.ensureEnd();
        assertEquals(1202, r1.charScratch.length);

        byte[] prefixThenEmoji = wrap(new byte[]{'"'}, wrap(ascii1200, new byte[]{(byte) 0xF0, (byte) 0x9F, (byte) 0x98, (byte) 0x80}, new byte[0]), new byte[]{'"'});
        JsonReader r2 = JsonReader.of(prefixThenEmoji);
        assertEquals(expectedPrefix + "\uD83D\uDE00", r2.readString());
        r2.ensureEnd();
        assertEquals(1202, r2.charScratch.length);

        byte[] escTail = {
            '\\', 'n',
            (byte) 0xE4, (byte) 0xB8, (byte) 0xAD,
            '\\', 'u', 'D', '8', '3', 'D', '\\', 'u', 'D', 'E', '0', '0'
        };
        byte[] prefixThenEsc = wrap(new byte[]{'"'}, wrap(ascii1200, escTail, new byte[0]), new byte[]{'"'});
        JsonReader r3 = JsonReader.of(prefixThenEsc);
        assertEquals(expectedPrefix + "\n\u4E2D\uD83D\uDE00", r3.readString());
        r3.ensureEnd();

        // 2. Exact outLen == out.length - 1 boundary before a 4B Emoji surrogate pair across
        //    geometric scratch capacities: 64 (63), 128 (127), 256 (255), 1024 (1023), 2048 (2047).
        //    First char is 3B CJK so prefixLen == 0 and initial charScratch.length == 64.
        int[] capacities = {64, 128, 256, 1024, 2048};
        for (int cap : capacities) {
            byte[] ascii = new byte[cap - 2];
            Arrays.fill(ascii, (byte) 'x');
            // 1 CJK + (cap - 2) ASCII => outLen == cap - 1 right before 4B Emoji.
            byte[] boundary = wrap(
                new byte[]{'"', (byte) 0xE4, (byte) 0xB8, (byte) 0xAD},
                ascii,
                new byte[]{(byte) 0xF0, (byte) 0x9F, (byte) 0x98, (byte) 0x80, '"'});
            JsonReader rb = JsonReader.of(boundary);
            assertEquals("\u4E2D" + "x".repeat(cap - 2) + "\uD83D\uDE00", rb.readString(), "cap=" + cap);
            rb.ensureEnd();
            assertEquals(cap << 1, rb.charScratch.length, "grown cap=" + cap);
        }

        //    Exact outLen == out.length - 2 (62) before 4B Emoji fills char[64] with zero grow.
        byte[] ascii61 = new byte[61];
        Arrays.fill(ascii61, (byte) 'y');
        byte[] exact64Emoji = wrap(
            new byte[]{'"', (byte) 0xE4, (byte) 0xB8, (byte) 0xAD},
            ascii61,
            new byte[]{(byte) 0xF0, (byte) 0x9F, (byte) 0x98, (byte) 0x80, '"'});
        JsonReader r64Emoji = JsonReader.of(exact64Emoji);
        assertEquals("\u4E2D" + "y".repeat(61) + "\uD83D\uDE00", r64Emoji.readString());
        r64Emoji.ensureEnd();
        assertEquals(64, r64Emoji.charScratch.length);

        //    Exact outLen == out.length (64) via ASCII drain loop followed by '"', by 4B Emoji, and by ASCII.
        byte[] ascii63 = new byte[63];
        Arrays.fill(ascii63, (byte) 'a');
        byte[] exact64AsciiEnd = wrap(
            new byte[]{'"', (byte) 0xE4, (byte) 0xB8, (byte) 0xAD},
            ascii63,
            new byte[]{'"'});
        JsonReader r64End = JsonReader.of(exact64AsciiEnd);
        assertEquals("\u4E2D" + "a".repeat(63), r64End.readString());
        r64End.ensureEnd();
        assertEquals(64, r64End.charScratch.length);

        byte[] exact64ThenEmoji = wrap(
            new byte[]{'"', (byte) 0xE4, (byte) 0xB8, (byte) 0xAD},
            ascii63,
            new byte[]{(byte) 0xF4, (byte) 0x8F, (byte) 0xBF, (byte) 0xBF, '"'});
        JsonReader r64ThenEmoji = JsonReader.of(exact64ThenEmoji);
        assertEquals("\u4E2D" + "a".repeat(63) + "\uDBFF\uDFFF", r64ThenEmoji.readString());
        r64ThenEmoji.ensureEnd();
        assertEquals(128, r64ThenEmoji.charScratch.length);

        byte[] exact64ThenAscii = wrap(
            new byte[]{'"', (byte) 0xE4, (byte) 0xB8, (byte) 0xAD},
            ascii63,
            new byte[]{'!', '"'});
        JsonReader r64ThenAscii = JsonReader.of(exact64ThenAscii);
        assertEquals("\u4E2D" + "a".repeat(63) + "!", r64ThenAscii.readString());
        r64ThenAscii.ensureEnd();
        assertEquals(128, r64ThenAscii.charScratch.length);

        //    Exact outLen == 63 and outLen == 1023 boundaries before 4B Emoji inside unescapeUtf8StringSlow.
        for (int cap : new int[]{64, 1024}) {
            byte[] ascii = new byte[cap - 2];
            Arrays.fill(ascii, (byte) 'x');
            byte[] escBoundary = wrap(
                new byte[]{'"', '\\', 'n'},
                ascii,
                new byte[]{(byte) 0xF0, (byte) 0x9F, (byte) 0x98, (byte) 0x80, '"'});
            JsonReader rEsc = JsonReader.of(escBoundary);
            assertEquals("\n" + "x".repeat(cap - 2) + "\uD83D\uDE00", rEsc.readString(), "esc cap=" + cap);
            rEsc.ensureEnd();
        }

        // 3. Mixed ASCII + 2B + 3B + 4B + escapes (including \uD83D\uDE00 -> CJK -> more escapes -> 4B -> ASCII)
        byte[] mixed = {
            '"',
            'A', '1', ' ',
            (byte) 0xC3, (byte) 0xA9,                                       // é (2B)
            (byte) 0xE4, (byte) 0xB8, (byte) 0xAD,                          // 中 (3B fast)
            (byte) 0xE0, (byte) 0xA0, (byte) 0x80,                          // U+0800 (3B 0xE0)
            (byte) 0xED, (byte) 0x9F, (byte) 0xBF,                          // U+D7FF (3B 0xED)
            (byte) 0xF0, (byte) 0x9F, (byte) 0x9A, (byte) 0x80,             // 🚀 U+1F680 (4B)
            '\\', 'u', 'D', '8', '3', 'D', '\\', 'u', 'D', 'E', '0', '0',   // \uD83D\uDE00 (😀)
            (byte) 0xE6, (byte) 0x97, (byte) 0xA5,                          // 日 (3B after escape)
            (byte) 0xE6, (byte) 0x9C, (byte) 0xAC,                          // 本 (3B after escape)
            ' ', 'o', 'k',
            '\\', '"', '\\', '\\', '\\', '/', '\\', 'b', '\\', 'f', '\\', 'n', '\\', 'r', '\\', 't',
            (byte) 0xC2, (byte) 0xA2,                                       // ¢ (2B after second escape)
            (byte) 0xF0, (byte) 0x90, (byte) 0x80, (byte) 0x80,             // U+10000 (4B after escape)
            '\\', 'u', '0', '0', '4', '1',                                  // \u0041 ('A')
            '!',
            '"'
        };
        String expectedMixed =
            "A1 \u00E9\u4E2D\u0800\uD7FF\uD83D\uDE80\uD83D\uDE00\u65E5\u672C ok\"\\/\b\f\n\r\t\u00A2\uD800\uDC00A!";
        JsonReader rm = JsonReader.of(mixed);
        assertEquals(expectedMixed, rm.readString());
        rm.ensureEnd();
    }

    @Test
    void utf8ReaderReuseEnsureCharScratchFreshNoStaleDataLeak() {
        // Build a raw UTF-8 JSON array (> 4 KB total) without calling JsonWriter:
        // [ short non-ASCII ("€" / "中文"), medium CJK (160 chars), >1024 ASCII prefix + CJK (1201 chars),
        //   >1024 pure CJK (1300 chars), very short CJK (1 char), short escape ("a\nb"), short 2B ("é!") ]
        byte[] item0 = {'"', (byte) 0xE2, (byte) 0x82, (byte) 0xAC, '"'}; // "€"
        byte[] item1 = {'"', (byte) 0xE4, (byte) 0xB8, (byte) 0xAD, (byte) 0xE6, (byte) 0x96, (byte) 0x87, '"'}; // "中文"
        byte[] cjk160 = repeatBytes(new byte[]{(byte) 0xE6, (byte) 0xB1, (byte) 0x89}, 160); // "汉" * 160
        byte[] item2 = wrap(new byte[]{'"'}, cjk160, new byte[]{'"'});

        byte[] p1200 = new byte[1200];
        Arrays.fill(p1200, (byte) 'p');
        byte[] item3 = wrap(new byte[]{'"'}, wrap(p1200, new byte[]{(byte) 0xE4, (byte) 0xB8, (byte) 0xAD}, new byte[0]), new byte[]{'"'});

        byte[] cjk1300 = repeatBytes(new byte[]{(byte) 0xE5, (byte) 0xAD, (byte) 0x97}, 1300); // "字" * 1300
        byte[] item4 = wrap(new byte[]{'"'}, cjk1300, new byte[]{'"'});

        byte[] item5 = {'"', (byte) 0xE6, (byte) 0x97, (byte) 0xA5, '"'}; // "日"
        byte[] item6 = {'"', 'a', '\\', 'n', 'b', '"'};                   // "a\nb"
        byte[] item7 = {'"', (byte) 0xC3, (byte) 0xA9, '!', '"'};         // "é!"

        byte[] json = joinJsonArray(item0, item1, item2, item3, item4, item5, item6, item7);
        assertTrue(json.length > 4096);
        JsonReader r = JsonReader.of(json);
        r.beginArray();

        // Short non-ASCII string inside a >4 KB document must only allocate floor capacity 64 (never 1024).
        assertTrue(r.nextElement());
        assertEquals("\u20AC", r.readString());
        char[] scratchAfterItem0 = r.charScratch;
        assertNotNull(scratchAfterItem0);
        assertEquals(64, scratchAfterItem0.length);

        assertTrue(r.nextElement());
        assertEquals("\u4E2D\u6587", r.readString());
        assertSame(scratchAfterItem0, r.charScratch);

        // Item 2 (160 CJK chars) grows 64 -> 128 -> 256 via ensureCharScratch.
        assertTrue(r.nextElement());
        assertEquals("\u6C49".repeat(160), r.readString());
        char[] scratchAfterItem2 = r.charScratch;
        assertNotSame(scratchAfterItem0, scratchAfterItem2);
        assertEquals(256, scratchAfterItem2.length);

        // Item 3 requires initCap == 1202 > 256: ensureCharScratchFresh allocates fresh array (no stale copy).
        assertTrue(r.nextElement());
        assertEquals("p".repeat(1200) + "\u4E2D", r.readString());
        char[] scratchAfterItem3 = r.charScratch;
        assertNotSame(scratchAfterItem2, scratchAfterItem3);
        assertEquals(1202, scratchAfterItem3.length);

        // Item 4 (1300 CJK chars) doubles 1202 -> 2404.
        assertTrue(r.nextElement());
        assertEquals("\u5B57".repeat(1300), r.readString());
        char[] scratchAfterItem4 = r.charScratch;
        assertEquals(2404, scratchAfterItem4.length);

        // Subsequent short strings reuse the large charScratch with zero stale trailing characters.
        assertTrue(r.nextElement());
        assertEquals("\u65E5", r.readString());
        assertSame(scratchAfterItem4, r.charScratch);

        assertTrue(r.nextElement());
        assertEquals("a\nb", r.readString());

        assertTrue(r.nextElement());
        assertEquals("\u00E9!", r.readString());

        assertFalse(r.nextElement());
        r.endArray();
        r.ensureEnd();
    }

    // ---- Helpers ----

    private static void assertDecodeErrorMessage(Executable action, String expectedMessage, String label) {
        ProtoException ex = assertThrows(ProtoException.class, action, label);
        assertEquals(ProtoException.Kind.DECODE_ERROR, ex.kind(), label + ": " + ex.getMessage());
        assertEquals(expectedMessage, ex.getMessage(), label);
    }

    private static byte[] repeatBytes(byte[] unit, int count) {
        byte[] out = new byte[unit.length * count];
        for (int i = 0; i < count; i++) {
            System.arraycopy(unit, 0, out, i * unit.length, unit.length);
        }
        return out;
    }

    private static byte[] joinJsonArray(byte[]... items) {
        int total = 2 + Math.max(0, items.length - 1);
        for (byte[] item : items) {
            total += item.length;
        }
        byte[] out = new byte[total];
        int p = 0;
        out[p++] = '[';
        for (int i = 0; i < items.length; i++) {
            if (i > 0) {
                out[p++] = ',';
            }
            System.arraycopy(items[i], 0, out, p, items[i].length);
            p += items[i].length;
        }
        out[p] = ']';
        return out;
    }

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

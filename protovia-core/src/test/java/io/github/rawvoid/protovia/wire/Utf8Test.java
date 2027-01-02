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

package io.github.rawvoid.protovia.wire;

import io.github.rawvoid.protovia.ProtoException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Rawvoid
 */
class Utf8Test {

    @Test
    void encodedLengthMatchesGetBytes() {
        String[] samples = {
            "",
            "ascii",
            "héllo 世界",
            "𝄞",
            "a\uD800b",
            "\uD800",
            "\uDFFF",
            "\uD800\uDFFF"
        };
        for (String s : samples) {
            assertEquals(s.getBytes(StandardCharsets.UTF_8).length, Utf8.encodedLength(s), s);
        }
    }

    @Test
    void encodeMatchesGetBytes() {
        String[] samples = {
            "",
            "ascii only",
            "héllo 世界 café",
            "𝄞 music",
            "unpaired \uD800 surrogate",
            "trailing \uDFFF"
        };
        for (String s : samples) {
            byte[] expected = s.getBytes(StandardCharsets.UTF_8);
            byte[] out = new byte[expected.length];
            int end = Utf8.encode(s, out, 0, out.length);
            assertEquals(expected.length, end, s);
            assertArrayEquals(expected, out, s);
        }
    }

    @Test
    void decodeRoundTrip() {
        String[] samples = {"", "ascii", "héllo 世界", "𝄞", "mix ASCII and 中文 and 𝄞"};
        for (String s : samples) {
            byte[] utf8 = s.getBytes(StandardCharsets.UTF_8);
            assertEquals(s, Utf8.decode(utf8, 0, utf8.length));
        }
    }

    @Test
    void decodeRejectsInvalidSequences() {
        byte[][] invalid = {
            // Invalid continuation
            {(byte) 0xC3, 0x28},
            // Stray continuation bytes
            {(byte) 0x80},
            {(byte) 0xBF},
            {0x61, (byte) 0x80, 0x62},
            // Overlong encodings (2, 3, 4 bytes)
            {(byte) 0xC0, (byte) 0x80},
            {(byte) 0xC1, (byte) 0xBF},
            {(byte) 0xE0, (byte) 0x80, (byte) 0x80},
            {(byte) 0xE0, (byte) 0x9F, (byte) 0xBF},
            {(byte) 0xF0, (byte) 0x80, (byte) 0x80, (byte) 0x80},
            {(byte) 0xF0, (byte) 0x8F, (byte) 0xBF, (byte) 0xBF},
            // UTF-16 surrogates (U+D800..U+DFFF)
            {(byte) 0xED, (byte) 0xA0, (byte) 0x80},
            {(byte) 0xED, (byte) 0xB0, (byte) 0x80},
            {(byte) 0xED, (byte) 0xBF, (byte) 0xBF},
            // Out-of-range (> U+10FFFF)
            {(byte) 0xF4, (byte) 0x90, (byte) 0x80, (byte) 0x80},
            {(byte) 0xF5, (byte) 0x80, (byte) 0x80, (byte) 0x80},
            {(byte) 0xFF},
            // Truncated sequences
            {(byte) 0xC2},
            {(byte) 0xE2},
            {(byte) 0xE2, (byte) 0x82},
            {(byte) 0xF0},
            {(byte) 0xF0, (byte) 0x9F},
            {(byte) 0xF0, (byte) 0x9F, (byte) 0x98},
            // Valid literal U+FFFD mixed with invalid byte
            {(byte) 0xEF, (byte) 0xBF, (byte) 0xBD, (byte) 0x80},
            {(byte) 0x80, (byte) 0xEF, (byte) 0xBF, (byte) 0xBD}
        };
        for (byte[] seq : invalid) {
            assertThrows(ProtoException.class, () -> Utf8.decode(seq, 0, seq.length));
        }
    }

    @Test
    void decodePreservesValidReplacementCharacter() {
        byte[] literalFffd = {(byte) 0xEF, (byte) 0xBF, (byte) 0xBD};
        assertEquals("\uFFFD", Utf8.decode(literalFffd, 0, literalFffd.length));

        // Sub-slice with non-zero offset
        byte[] padded = {0x78, (byte) 0xEF, (byte) 0xBF, (byte) 0xBD, 0x79};
        assertEquals("\uFFFD", Utf8.decode(padded, 1, 3));

        // Mixed ASCII + literal U+FFFD + multibyte
        String mixed = "abc\uFFFDxyz\uFFFD世界\uFFFD𝄞";
        byte[] utf8 = mixed.getBytes(StandardCharsets.UTF_8);
        assertEquals(mixed, Utf8.decode(utf8, 0, utf8.length));
    }

    @Test
    void decodeRejectsInvalidSliceBounds() {
        byte[] buf = new byte[4];
        assertThrows(IndexOutOfBoundsException.class, () -> Utf8.decode(buf, -1, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> Utf8.decode(buf, 0, -1));
        assertThrows(IndexOutOfBoundsException.class, () -> Utf8.decode(buf, 3, 2));
        assertThrows(IndexOutOfBoundsException.class, () -> Utf8.decode(buf, Integer.MAX_VALUE, Integer.MAX_VALUE));
        assertThrows(NullPointerException.class, () -> Utf8.decode(null, 0, 0));

        assertThrows(IndexOutOfBoundsException.class, () -> Utf8.encode("a", buf, -1, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> Utf8.encode("", buf, 0, -1));
        assertThrows(IndexOutOfBoundsException.class, () -> Utf8.encode("a", buf, 3, 2));
        assertThrows(NullPointerException.class, () -> Utf8.encode(null, buf, 0, 1));
        assertThrows(NullPointerException.class, () -> Utf8.encode("a", null, 0, 1));

        ProtoException encodeErr = assertThrows(ProtoException.class, () -> Utf8.encode("hello", buf, 0, 2));
        assertEquals(ProtoException.Kind.ENCODE_ERROR, encodeErr.kind());

        byte[] invalid = {(byte) 0xFF};
        ProtoException wireErr = assertThrows(ProtoException.class, () -> Utf8.decode(invalid, 0, 1));
        assertEquals(ProtoException.Kind.DECODE_ERROR, wireErr.kind());
    }

    @Test
    void unpairedSurrogateEncodesAsAsciiQuestionMark() {
        assertEquals(1, Utf8.encodedLength("\uD800"));
        assertEquals(1, Utf8.encodedLength("\uDFFF"));
        assertEquals(3, Utf8.encodedLength("a\uD800b"));

        byte[] out1 = new byte[1];
        assertEquals(1, Utf8.encode("\uD800", out1, 0, out1.length));
        assertArrayEquals(new byte[]{0x3F}, out1);

        byte[] out3 = new byte[3];
        assertEquals(3, Utf8.encode("a\uDFFFb", out3, 0, out3.length));
        assertArrayEquals(new byte[]{'a', 0x3F, 'b'}, out3);
    }

    @Test
    void writeStringSizeMatchesUnpairedSurrogate() {
        String s = "x\uD800y";
        int size = CodedSize.string(1, s);
        ProtoWriter w = ProtoWriter.of(size);
        w.writeString(1, s);
        byte[] actual = w.finish();
        assertEquals(size, actual.length);

        ProtoReader r = ProtoReader.of(actual);
        assertEquals(WireType.tag(1, WireType.LEN), r.readTag());
        assertEquals("x?y", r.readString());
    }

    @Test
    void writeStringNoTagLengthAndBufferBoundaries() {
        String mixed43Cross128 = "a".repeat(20) + "é".repeat(10) + "中".repeat(13); // 20 + 20 + 39 = 79B
        String mixed43Over128 = "中".repeat(43); // 43 chars -> 129B (crosses 127->128 shift)
        String exact126AsciiPlus2B = "a".repeat(126) + "é"; // 127 chars -> 128B (shift!)
        String cjk127 = "中".repeat(127); // 127 chars -> 381B (shift!)
        String mixed320 = ("hello世界é😀" + "0123456789").repeat(16); // >300 chars, mixed 1/2/3/4B
        String boundary5461 = "a".repeat(5460) + "中"; // max utf16Len where minVarInt == maxVarInt == 2
        String boundary5462 = "a".repeat(5461) + "é"; // minVarInt (2) != maxVarInt (3) fallback
        String[] samples = {
            "",
            "a",
            "é",
            "中",
            "a".repeat(42),
            "中".repeat(42),
            "a".repeat(43),
            mixed43Cross128,
            mixed43Over128,
            "a".repeat(127),
            exact126AsciiPlus2B,
            cjk127,
            "a".repeat(128),
            mixed320,
            boundary5461,
            boundary5462
        };
        for (String s : samples) {
            byte[] expectedUtf8 = s.getBytes(StandardCharsets.UTF_8);
            int prefixLen = CodedSize.uint32NoTag(expectedUtf8.length);
            int exactSize = prefixLen + expectedUtf8.length;

            // Exact-size buffer succeeds and matches getBytes byte-for-byte
            ProtoWriter exact = ProtoWriter.of(exactSize);
            exact.writeStringNoTag(s);
            byte[] encoded = exact.finish();
            assertEquals(exactSize, encoded.length, "len=" + s.length());
            assertArrayEquals(expectedUtf8, java.util.Arrays.copyOfRange(encoded, prefixLen, encoded.length));
            ProtoReader r = ProtoReader.of(encoded);
            assertEquals(s, r.readString());
            assertEquals(0, r.remaining());

            // 1-byte-too-small buffer throws ProtoException(ENCODE_ERROR), never raw IOOBE
            ProtoWriter oneShort = ProtoWriter.of(exactSize - 1);
            ProtoException ex = assertThrows(ProtoException.class, () -> oneShort.writeStringNoTag(s),
                "utf16Len=" + s.length() + ", utf8Len=" + expectedUtf8.length);
            assertEquals(ProtoException.Kind.ENCODE_ERROR, ex.kind());

            // Writing after a prefix in an exact-size buffer preserves leading bytes and encodes identically
            for (int pad : new int[]{0, 17, 50, 63}) {
                ProtoWriter padded = ProtoWriter.of(pad + exactSize);
                for (int i = 0; i < pad; i++) {
                    padded.writeRawByte(0x5A);
                }
                padded.writeStringNoTag(s);
                byte[] out = padded.finish();
                assertEquals(pad + exactSize, out.length);
                for (int i = 0; i < pad; i++) {
                    assertEquals((byte) 0x5A, out[i]);
                }
                assertArrayEquals(encoded, java.util.Arrays.copyOfRange(out, pad, out.length));
            }
        }
    }

    @Test
    void writeStringNoTagMediumShiftOneByteShortThrowsEncodeError() {
        // Explicit check for [43..127] when actualLen >= 128: ProtoWriter.of(actualLen + 1)
        // fits the UTF-8 payload after the 1-byte placeholder, then fails shifting to 2-byte prefix.
        String[] shiftSamples = {
            "a".repeat(42) + "中".repeat(43), // 85 chars -> 171B
            "中".repeat(43),                  // 43 chars -> 129B
            "a".repeat(126) + "é",            // 127 chars -> 128B
            "中".repeat(127),                 // 127 chars -> 381B
            "a".repeat(60) + "😀".repeat(20)  // 100 chars -> 140B
        };
        for (String s : shiftSamples) {
            byte[] utf8 = s.getBytes(StandardCharsets.UTF_8);
            assertTrue(s.length() >= 43 && s.length() <= 127);
            assertTrue(utf8.length >= 128);

            ProtoWriter tooShort = ProtoWriter.of(utf8.length + 1);
            ProtoException ex = assertThrows(ProtoException.class, () -> tooShort.writeStringNoTag(s));
            assertEquals(ProtoException.Kind.ENCODE_ERROR, ex.kind());

            ProtoWriter exact = ProtoWriter.of(utf8.length + 2);
            exact.writeStringNoTag(s);
            byte[] out = exact.finish();
            assertEquals(s, ProtoReader.of(out).readString());
            assertArrayEquals(utf8, java.util.Arrays.copyOfRange(out, 2, out.length));
        }
    }

    @Test
    void encodeSurrogatesAndExactEndBoundaries() {
        String[] surrogateSamples = {
            "\uD800",                 // unpaired high
            "\uDC00",                 // unpaired low
            "\uDFFF",                 // unpaired low max
            "\uDC00\uD800",           // reversed surrogate pair
            "abc\uD800",              // trailing high surrogate
            "a\uD83D\uDE00\uD800b",   // valid pair followed by unpaired high
            "a\uD83D\uDE00\uDC00b"    // valid pair followed by unpaired low
        };
        for (String s : surrogateSamples) {
            byte[] expected = s.getBytes(StandardCharsets.UTF_8);
            assertEquals(expected.length, Utf8.encodedLength(s));

            byte[] out = new byte[expected.length];
            assertEquals(expected.length, Utf8.encode(s, out, 0, out.length));
            assertArrayEquals(expected, out);

            ProtoWriter w = ProtoWriter.of(CodedSize.uint32NoTag(expected.length) + expected.length);
            w.writeStringNoTag(s);
            byte[] wire = w.finish();
            assertArrayEquals(expected, java.util.Arrays.copyOfRange(wire, 1, wire.length));
        }

        // Valid surrogate pair at limit - 4 succeeds; at limit - 3 throws ENCODE_ERROR
        String pair = "\uD83D\uDE00"; // 😀 (4 bytes)
        byte[] pairBytes = pair.getBytes(StandardCharsets.UTF_8);
        assertEquals(4, pairBytes.length);
        byte[] ok4 = new byte[4];
        assertEquals(4, Utf8.encode(pair, ok4, 0, 4));
        assertArrayEquals(pairBytes, ok4);
        ProtoException short3 = assertThrows(ProtoException.class, () -> Utf8.encode(pair, new byte[3], 0, 3));
        assertEquals(ProtoException.Kind.ENCODE_ERROR, short3.kind());

        // 2-, 3-, and 4-byte chars at exact buffer end vs 1 byte short (with non-ASCII prefix to enter tail loop)
        String[] tailCases = {"éé", "中中", "é\uD83D\uDE00", "中\uD83D\uDE00", "中é"};
        for (String s : tailCases) {
            byte[] expected = s.getBytes(StandardCharsets.UTF_8);
            byte[] exact = new byte[expected.length];
            assertEquals(expected.length, Utf8.encode(s, exact, 0, exact.length));
            assertArrayEquals(expected, exact);

            ProtoException ex = assertThrows(ProtoException.class,
                () -> Utf8.encode(s, new byte[expected.length - 1], 0, expected.length - 1));
            assertEquals(ProtoException.Kind.ENCODE_ERROR, ex.kind());
        }

        // Trailing unpaired high surrogate at limit - 1 fits as 1-byte '?'
        byte[] trailOut = new byte[3];
        assertEquals(3, Utf8.encode("é\uD800", trailOut, 0, 3));
        assertArrayEquals("é\uD800".getBytes(StandardCharsets.UTF_8), trailOut);
    }

    @Test
    void readerReadStringReusesAndGrowsCharScratchAndValidatesBoundaries() {
        String shortAscii = "hello";
        String smallCjk = "你好世界";
        String longMixed = ("ascii-0123456789-" + "éñü-" + "汉字测试-" + "😀𝄞-").repeat(8); // > 256 bytes
        assertTrue(longMixed.getBytes(StandardCharsets.UTF_8).length > 256);
        String tailAscii = "back-to-ascii-again!";
        String boundaryCodepoints = "\u0080\u07FF\u0800\uD7FF\uE000\uFFFD\uFFFF\uD800\uDC00\uDBFF\uDFFF";

        int totalSize = CodedSize.stringNoTag(shortAscii)
            + CodedSize.stringNoTag(smallCjk)
            + CodedSize.stringNoTag("")
            + CodedSize.stringNoTag(longMixed)
            + CodedSize.stringNoTag(boundaryCodepoints)
            + CodedSize.stringNoTag(tailAscii);
        ProtoWriter w = ProtoWriter.of(totalSize);
        w.writeStringNoTag(shortAscii);
        w.writeStringNoTag(smallCjk);
        w.writeStringNoTag("");
        w.writeStringNoTag(longMixed);
        w.writeStringNoTag(boundaryCodepoints);
        w.writeStringNoTag(tailAscii);
        byte[] stream = w.finish();

        ProtoReader r = ProtoReader.of(stream);
        assertEquals(shortAscii, r.readString());
        assertEquals(smallCjk, r.readString());
        assertEquals("", r.readString());
        assertEquals(longMixed, r.readString());
        assertEquals(boundaryCodepoints, r.readString());
        assertEquals(tailAscii, r.readString());
        assertEquals(0, r.remaining());
    }

    @Test
    void readerReadStringStrictRfc3629AtOffsetZeroAndAfterAsciiPrefix() {
        byte[][] invalidSequences = {
            // Overlong 2-, 3-, 4-byte
            {(byte) 0xC0, (byte) 0x80},
            {(byte) 0xC1, (byte) 0xBF},
            {(byte) 0xE0, (byte) 0x80, (byte) 0x80},
            {(byte) 0xE0, (byte) 0x9F, (byte) 0xBF},
            {(byte) 0xF0, (byte) 0x80, (byte) 0x80, (byte) 0x80},
            {(byte) 0xF0, (byte) 0x8F, (byte) 0xBF, (byte) 0xBF},
            // UTF-16 surrogates
            {(byte) 0xED, (byte) 0xA0, (byte) 0x80},
            {(byte) 0xED, (byte) 0xBF, (byte) 0xBF},
            // > U+10FFFF
            {(byte) 0xF4, (byte) 0x90, (byte) 0x80, (byte) 0x80},
            // Lone continuation bytes
            {(byte) 0x80},
            {(byte) 0xBF},
            // Invalid leading bytes C0, C1, F5..FF
            {(byte) 0xC0},
            {(byte) 0xC1},
            {(byte) 0xF5, (byte) 0x80, (byte) 0x80, (byte) 0x80},
            {(byte) 0xF6},
            {(byte) 0xF7},
            {(byte) 0xF8},
            {(byte) 0xFC},
            {(byte) 0xFE},
            {(byte) 0xFF},
            // Truncated 2-, 3-, 4-byte tails
            {(byte) 0xC2},
            {(byte) 0xE2},
            {(byte) 0xE2, (byte) 0x82},
            {(byte) 0xF0},
            {(byte) 0xF0, (byte) 0x9F},
            {(byte) 0xF0, (byte) 0x9F, (byte) 0x98},
            // Bad continuation byte mid-sequence (both < 0x80 and > 0xBF)
            {(byte) 0xC2, 0x7F},
            {(byte) 0xC2, (byte) 0xC0},
            {(byte) 0xE2, 0x28, (byte) 0x80},
            {(byte) 0xE2, (byte) 0x82, 0x28},
            {(byte) 0xE2, (byte) 0x82, (byte) 0xC0},
            {(byte) 0xF0, (byte) 0x9F, 0x28, (byte) 0x80},
            {(byte) 0xF0, (byte) 0x9F, (byte) 0x98, 0x28},
            {(byte) 0xF0, (byte) 0x9F, (byte) 0x98, (byte) 0xC0}
        };
        byte[] asciiPrefix12 = "0123456789ab".getBytes(StandardCharsets.US_ASCII); // 12B (< 32B JDK path)
        byte[] asciiPrefix40 = "0123456789abcdef0123456789abcdef01234567".getBytes(StandardCharsets.US_ASCII); // 40B
        byte[][] prefixes = {new byte[0], asciiPrefix12, asciiPrefix40};
        byte[] fffd = {(byte) 0xEF, (byte) 0xBF, (byte) 0xBD};

        // Valid literal U+FFFD on both < 32B and >= 32B paths
        for (byte[] prefix : prefixes) {
            byte[] valid = new byte[prefix.length + fffd.length];
            System.arraycopy(prefix, 0, valid, 0, prefix.length);
            System.arraycopy(fffd, 0, valid, prefix.length, fffd.length);
            String expected = new String(prefix, StandardCharsets.US_ASCII) + "\uFFFD";

            ProtoWriter w = ProtoWriter.of(CodedSize.uint32NoTag(valid.length) + valid.length);
            w.writeUInt32NoTag(valid.length);
            w.writeRawBytes(valid, 0, valid.length);
            ProtoReader r = ProtoReader.of(w.finish());
            assertEquals(expected, r.readString());
            assertEquals(0, r.remaining());
            assertEquals(expected, Utf8.decode(valid, 0, valid.length));
        }

        for (byte[] seq : invalidSequences) {
            for (byte[] prefix : prefixes) {
                byte[] input = new byte[prefix.length + seq.length];
                System.arraycopy(prefix, 0, input, 0, prefix.length);
                System.arraycopy(seq, 0, input, prefix.length, seq.length);

                int lenPrefixSize = CodedSize.uint32NoTag(input.length);
                ProtoWriter w = ProtoWriter.of(lenPrefixSize + input.length);
                w.writeUInt32NoTag(input.length);
                w.writeRawBytes(input, 0, input.length);
                ProtoReader r = ProtoReader.of(w.finish());
                ProtoException ex = assertThrows(ProtoException.class, r::readString);
                assertEquals(ProtoException.Kind.DECODE_ERROR, ex.kind());
                assertEquals(lenPrefixSize, r.position());

                // Direct Utf8.decode rejects both < 32B and >= 32B invalid sequences
                ProtoException exDirect = assertThrows(ProtoException.class, () -> Utf8.decode(input, 0, input.length));
                assertEquals(ProtoException.Kind.DECODE_ERROR, exDirect.kind());
            }
        }
    }

    @Test
    void encodedLengthAndWriteStringNoTagSwarAndSplitThresholdsMatrix() {
        int[] lengths = {0, 1, 30, 31, 32, 33, 39, 40, 64, 127, 128, 129};
        for (int len : lengths) {
            verifyStringBoundaryCase("len=" + len + "/pureAscii", asciiOfLength(len));
            if (len >= 1) {
                verifyStringBoundaryCase("len=" + len + "/idx0-2B", withCharAt(len, 0, '\u00E9'));
                verifyStringBoundaryCase("len=" + len + "/idx0-3B", withCharAt(len, 0, '\u4E2D'));
                verifyStringBoundaryCase("len=" + len + "/tail-2B", withCharAt(len, len - 1, '\u00E9'));
                verifyStringBoundaryCase("len=" + len + "/tail-3B", withCharAt(len, len - 1, '\u4E2D'));
                verifyStringBoundaryCase("len=" + len + "/all-3B", "\u4E2D".repeat(len));
                verifyStringBoundaryCase("len=" + len + "/unpairedHigh-idx0", withCharAt(len, 0, '\uD800'));
                verifyStringBoundaryCase("len=" + len + "/unpairedLow-idx0", withCharAt(len, 0, '\uDFFF'));
                verifyStringBoundaryCase("len=" + len + "/unpairedHigh-tail", withCharAt(len, len - 1, '\uD800'));
                verifyStringBoundaryCase("len=" + len + "/unpairedLow-tail", withCharAt(len, len - 1, '\uDFFF'));
            }
            if (len >= 2) {
                verifyStringBoundaryCase("len=" + len + "/surrogatePair-tail",
                    withCharsAt(len, len - 2, '\uD83D', '\uDE00'));
            }
            if (len >= 32) {
                verifyStringBoundaryCase("len=" + len + "/idx31-2B", withCharAt(len, 31, '\u00E9'));
                verifyStringBoundaryCase("len=" + len + "/idx31-3B", withCharAt(len, 31, '\u4E2D'));
                verifyStringBoundaryCase("len=" + len + "/unpairedHigh-idx31", withCharAt(len, 31, '\uD800'));
                verifyStringBoundaryCase("len=" + len + "/unpairedLow-idx31", withCharAt(len, 31, '\uDFFF'));
                verifyStringBoundaryCase("len=" + len + "/surrogatePair-30-31",
                    withCharsAt(len, 30, '\uD83D', '\uDE00'));
            }
            if (len >= 33) {
                verifyStringBoundaryCase("len=" + len + "/idx32-2B", withCharAt(len, 32, '\u00E9'));
                verifyStringBoundaryCase("len=" + len + "/idx32-3B", withCharAt(len, 32, '\u4E2D'));
                verifyStringBoundaryCase("len=" + len + "/unpairedHigh-idx32", withCharAt(len, 32, '\uD800'));
                verifyStringBoundaryCase("len=" + len + "/unpairedLow-idx32", withCharAt(len, 32, '\uDFFF'));
                verifyStringBoundaryCase("len=" + len + "/surrogatePair-cross-31-32",
                    withCharsAt(len, 31, '\uD83D', '\uDE00'));
                verifyStringBoundaryCase("len=" + len + "/reversedSurrogates-cross-31-32",
                    withCharsAt(len, 31, '\uDE00', '\uD83D'));
                verifyStringBoundaryCase("len=" + len + "/unpairedHighBeforePair-30-31-32",
                    withThreeCharsAt(len, 30, '\uD800', '\uD83D', '\uDE00'));
            }
        }
    }

    private static String asciiOfLength(int len) {
        char[] chars = new char[len];
        for (int i = 0; i < len; i++) {
            chars[i] = (char) ('a' + (i % 26));
        }
        return new String(chars);
    }

    private static String withCharAt(int len, int index, char c) {
        char[] chars = asciiOfLength(len).toCharArray();
        chars[index] = c;
        return new String(chars);
    }

    private static String withCharsAt(int len, int index, char c0, char c1) {
        char[] chars = asciiOfLength(len).toCharArray();
        chars[index] = c0;
        chars[index + 1] = c1;
        return new String(chars);
    }

    private static String withThreeCharsAt(int len, int index, char c0, char c1, char c2) {
        char[] chars = asciiOfLength(len).toCharArray();
        chars[index] = c0;
        chars[index + 1] = c1;
        chars[index + 2] = c2;
        return new String(chars);
    }

    private static void verifyStringBoundaryCase(String label, String sample) {
        byte[] expectedUtf8 = sample.getBytes(StandardCharsets.UTF_8);
        assertEquals(expectedUtf8.length, Utf8.encodedLength(sample), label + " encodedLength");

        int prefixLen = CodedSize.uint32NoTag(expectedUtf8.length);
        int exactSize = prefixLen + expectedUtf8.length;
        assertEquals(exactSize, CodedSize.stringNoTag(sample), label + " codedSize");

        byte[] expectedWire = new byte[exactSize];
        ProtoWriter prefixWriter = ProtoWriter.of(prefixLen);
        prefixWriter.writeUInt32NoTag(expectedUtf8.length);
        System.arraycopy(prefixWriter.finish(), 0, expectedWire, 0, prefixLen);
        System.arraycopy(expectedUtf8, 0, expectedWire, prefixLen, expectedUtf8.length);

        // Exact capacity
        ProtoWriter exact = ProtoWriter.of(exactSize);
        exact.writeStringNoTag(sample);
        byte[] actual = exact.finish();
        assertArrayEquals(expectedWire, actual, label + " exact");

        ProtoReader reader = ProtoReader.of(actual);
        assertEquals(new String(expectedUtf8, StandardCharsets.UTF_8), reader.readString(), label + " roundTrip");
        assertEquals(0, reader.remaining(), label + " remaining");

        // Exact - 1 capacity must fail with ENCODE_ERROR
        ProtoWriter oneShort = ProtoWriter.of(exactSize - 1);
        ProtoException ex = assertThrows(ProtoException.class, () -> oneShort.writeStringNoTag(sample),
            label + " exact-1");
        assertEquals(ProtoException.Kind.ENCODE_ERROR, ex.kind(), label + " exact-1 kind");

        // Non-zero start position: exact succeeds with intact prefix, exact - 1 fails with ENCODE_ERROR
        int pad = 5;
        ProtoWriter paddedExact = ProtoWriter.of(pad + exactSize);
        for (int i = 0; i < pad; i++) {
            paddedExact.writeRawByte(0x5A);
        }
        paddedExact.writeStringNoTag(sample);
        byte[] paddedOut = paddedExact.finish();
        for (int i = 0; i < pad; i++) {
            assertEquals((byte) 0x5A, paddedOut[i], label + " pad intact");
        }
        assertArrayEquals(expectedWire, java.util.Arrays.copyOfRange(paddedOut, pad, paddedOut.length),
            label + " padded exact");

        ProtoWriter paddedShort = ProtoWriter.of(pad + exactSize - 1);
        for (int i = 0; i < pad; i++) {
            paddedShort.writeRawByte(0x5A);
        }
        ProtoException padEx = assertThrows(ProtoException.class, () -> paddedShort.writeStringNoTag(sample),
            label + " padded exact-1");
        assertEquals(ProtoException.Kind.ENCODE_ERROR, padEx.kind(), label + " padded exact-1 kind");
    }

    @Test
    void encodedLengthLongScansEverySwarLaneIn40CharString() {
        final int len = 40;
        char[] nonAsciiSamples = {'\u0080', '\u00E9', '\u4E2D', '\uD800', '\uDFFF'};
        for (int idx = 0; idx < len; idx++) {
            for (char c : nonAsciiSamples) {
                String sample = withCharAt(len, idx, c);
                verifyStringBoundaryCase("len40/idx=" + idx + "/u+" + Integer.toHexString(c), sample);
            }
        }
    }

    @Test
    void longAsciiSwar8AndNonAsciiPrefixMatrix() {
        int[] lengths = {0, 1, 15, 31, 32, 33, 64, 127, 128, 4096, 5461, 5462};
        int[] probeIndices = {0, 6, 7, 8, 9, 31, 32};
        for (int len : lengths) {
            verifyEncodeAndWire("len=" + len + "/pureAscii", asciiOfLength(len));
            if (len >= 2) {
                // ASCII boundary code points U+0000 (NUL) and U+007F (DEL) must stay on pure-ASCII path
                String asciiEdges = withCharsAt(len, 0, '\u0000', '\u007F');
                if (len >= 4) {
                    char[] arr = asciiEdges.toCharArray();
                    arr[len - 2] = '\u0000';
                    arr[len - 1] = '\u007F';
                    asciiEdges = new String(arr);
                }
                verifyEncodeAndWire("len=" + len + "/asciiEdges", asciiEdges);
            }
            if (len >= 1) {
                verifyEncodeAndWire("len=" + len + "/allCjk", "\u4E2D".repeat(len));
                verifyEncodeAndWire("len=" + len + "/tail-2B", withCharAt(len, len - 1, '\u00E9'));
                verifyEncodeAndWire("len=" + len + "/tail-3B", withCharAt(len, len - 1, '\u4E2D'));
                verifyEncodeAndWire("len=" + len + "/tail-lowByteZero-U0100", withCharAt(len, len - 1, '\u0100'));
            }
            if (len >= 2) {
                verifyEncodeAndWire("len=" + len + "/idx0-4B", withCharsAt(len, 0, '\uD83D', '\uDE00'));
                verifyEncodeAndWire("len=" + len + "/tail-4B", withCharsAt(len, len - 2, '\uD83D', '\uDE00'));
            }
            for (int idx : probeIndices) {
                if (idx < len) {
                    verifyEncodeAndWire("len=" + len + "/idx" + idx + "-2B", withCharAt(len, idx, '\u0080'));
                    verifyEncodeAndWire("len=" + len + "/idx" + idx + "-3B", withCharAt(len, idx, '\u4E2D'));
                    verifyEncodeAndWire("len=" + len + "/idx" + idx + "-U0100", withCharAt(len, idx, '\u0100'));
                    verifyEncodeAndWire("len=" + len + "/idx" + idx + "-UFF41", withCharAt(len, idx, '\uFF41'));
                }
                if (idx + 1 < len) {
                    verifyEncodeAndWire("len=" + len + "/idx" + idx + "-4B",
                        withCharsAt(len, idx, '\uD83D', '\uDE00'));
                }
            }
            if (len >= 32) {
                // Multi-byte 1B/2B/3B/4B mix with ASCII prefixes of 0, 7, 8, 9, and 32 chars
                String unit = "a\u00E9\u4E2D\uD83D\uDE00"; // 5 UTF-16 chars -> 1+2+3+4 = 10 UTF-8 bytes
                int[] prefixLens = {0, 7, 8, 9, 32};
                for (int prefixLen : prefixLens) {
                    if (prefixLen <= len) {
                        StringBuilder sb = new StringBuilder(len);
                        sb.append(asciiOfLength(prefixLen));
                        while (sb.length() + unit.length() <= len) {
                            sb.append(unit);
                        }
                        while (sb.length() < len) {
                            sb.append('\u4E2D');
                        }
                        verifyEncodeAndWire("len=" + len + "/mixedPrefix" + prefixLen, sb.toString());
                    }
                }
            }
        }
    }

    @Test
    void unpairedSurrogatesWithUtf8LenEqualUtf16LenTrap() {
        // Trap: strings >= 32 chars containing unpaired surrogates have utf8Len == utf16Len.
        // Calling String.getBytes without explicit SWAR8 proof would emit (byte) surrogate (e.g.
        // 0x00, 0x61='a', 0x62='b', 0xFF) instead of ASCII '?' (0x3F).
        int[] lengths = {32, 33, 64, 127, 128, 4096, 5462};
        char[] traps = {'\uD800', '\uD861', '\uDC62', '\uDFFF'};
        int[] positions = {0, 6, 7, 8, 9, 31, 32};

        for (int len : lengths) {
            for (char trap : traps) {
                for (int pos : positions) {
                    if (pos < len) {
                        String s = withCharAt(len, pos, trap);
                        verifyUnpairedTrapCase("len=" + len + "/pos=" + pos + "/u+" + Integer.toHexString(trap), s);
                    }
                }
                verifyUnpairedTrapCase("len=" + len + "/tail/u+" + Integer.toHexString(trap),
                    withCharAt(len, len - 1, trap));
            }
            // Reversed surrogate pair (low followed by high) -> both become '?' (utf8Len == utf16Len)
            verifyUnpairedTrapCase("len=" + len + "/reversed-7-8", withCharsAt(len, 7, '\uDC00', '\uD800'));
            verifyUnpairedTrapCase("len=" + len + "/reversed-31-32",
                withCharsAt(len, len >= 33 ? 31 : 30, '\uDC62', '\uD861'));

            // Multiple unpaired surrogates spread across start, middle, and end
            char[] multi = asciiOfLength(len).toCharArray();
            multi[8] = '\uD861';
            multi[len / 2] = '\uDC62';
            multi[len - 1] = '\uD800';
            verifyUnpairedTrapCase("len=" + len + "/multi", new String(multi));
        }
    }

    private static void verifyUnpairedTrapCase(String label, String sample) {
        byte[] expectedUtf8 = sample.getBytes(StandardCharsets.UTF_8);
        assertTrue(sample.length() >= 32, label + " must hit >= 32 path");
        assertEquals(sample.length(), expectedUtf8.length, label + " trap precondition utf8Len == utf16Len");
        verifyEncodeAndWire(label, sample);
    }

    private static void verifyEncodeAndWire(String label, String sample) {
        byte[] expectedUtf8 = sample.getBytes(StandardCharsets.UTF_8);
        assertEquals(expectedUtf8.length, Utf8.encodedLength(sample), label + " encodedLength");

        // Direct Utf8.encode at offset 0 and non-zero offset with guard sentinels
        byte[] direct = new byte[expectedUtf8.length];
        assertEquals(expectedUtf8.length, Utf8.encode(sample, direct, 0, direct.length), label + " encode end");
        assertArrayEquals(expectedUtf8, direct, label + " encode bytes");

        int guardBefore = 7;
        int guardAfter = 9;
        byte sentinel = (byte) 0xA5;
        byte[] guarded = new byte[guardBefore + expectedUtf8.length + guardAfter];
        java.util.Arrays.fill(guarded, sentinel);
        int end = Utf8.encodeUnchecked(sample, guarded, guardBefore, expectedUtf8.length);
        assertEquals(guardBefore + expectedUtf8.length, end, label + " encodeUnchecked end");
        for (int i = 0; i < guardBefore; i++) {
            assertEquals(sentinel, guarded[i], label + " guardBefore intact at " + i);
        }
        assertArrayEquals(expectedUtf8,
            java.util.Arrays.copyOfRange(guarded, guardBefore, guardBefore + expectedUtf8.length),
            label + " encodeUnchecked bytes");
        for (int i = guardBefore + expectedUtf8.length; i < guarded.length; i++) {
            assertEquals(sentinel, guarded[i], label + " guardAfter intact at " + i);
        }

        // ProtoWriter.writeStringNoTag exact / exact-1 / padded
        verifyStringBoundaryCase(label, sample);
    }

    @Test
    void encodeAndEncodeUncheckedTruncatedBufferBoundaries() {
        String[] samples = {
            asciiOfLength(32),
            asciiOfLength(33),
            asciiOfLength(40),
            asciiOfLength(64),
            asciiOfLength(128),
            asciiOfLength(4096),
            withCharAt(40, 0, '\u4E2D'),
            withCharAt(40, 7, '\u4E2D'),
            withCharAt(40, 8, '\u4E2D'),
            withCharAt(40, 9, '\u4E2D'),
            withCharAt(32, 31, '\u00E9'),       // utf16=32, utf8=33
            withCharAt(32, 31, '\uD800'),       // utf16=32, utf8=32 (unpaired surrogate at 31)
            withCharAt(33, 32, '\u4E2D'),       // utf16=33, utf8=35
            withCharsAt(33, 31, '\uD83D', '\uDE00'), // utf16=33, utf8=35 (surrogate pair crossing 31..32)
            withCharAt(64, 31, '\uD861')        // utf16=64, utf8=64 (unpaired trap)
        };
        int[] candidateTruncLengths = {0, 1, 7, 8, 30, 31, 32, 33, 34, 63};
        byte sentinel = (byte) 0xCC;

        for (String sample : samples) {
            byte[] expected = sample.getBytes(StandardCharsets.UTF_8);
            int utf8Len = expected.length;

            // Collect all distinct truncated lengths < utf8Len (including utf8Len - 1)
            java.util.LinkedHashSet<Integer> truncLengths = new java.util.LinkedHashSet<>();
            for (int len : candidateTruncLengths) {
                if (len < utf8Len) {
                    truncLengths.add(len);
                }
            }
            if (utf8Len > 0) {
                truncLengths.add(utf8Len - 1);
            }

            for (int truncLen : truncLengths) {
                // offset == 0 via Utf8.encode
                byte[] exactTrunc = new byte[truncLen];
                ProtoException ex0 = assertThrows(ProtoException.class,
                    () -> Utf8.encode(sample, exactTrunc, 0, truncLen),
                    "encode offset=0 utf16=" + sample.length() + " utf8=" + utf8Len + " trunc=" + truncLen);
                assertEquals(ProtoException.Kind.ENCODE_ERROR, ex0.kind());

                // Non-zero offset with guard bytes via Utf8.encodeUnchecked
                int offset = 7;
                int tailGuard = 9;
                byte[] guarded = new byte[offset + truncLen + tailGuard];
                java.util.Arrays.fill(guarded, sentinel);
                ProtoException ex1 = assertThrows(ProtoException.class,
                    () -> Utf8.encodeUnchecked(sample, guarded, offset, truncLen),
                    "encodeUnchecked offset=7 utf16=" + sample.length() + " utf8=" + utf8Len + " trunc=" + truncLen);
                assertEquals(ProtoException.Kind.ENCODE_ERROR, ex1.kind());
                for (int i = 0; i < offset; i++) {
                    assertEquals(sentinel, guarded[i], "leading guard overwritten");
                }
                for (int i = offset + truncLen; i < guarded.length; i++) {
                    assertEquals(sentinel, guarded[i], "trailing guard overwritten");
                }
            }

            // Exact utf8Len succeeds cleanly
            byte[] exact = new byte[utf8Len];
            assertEquals(utf8Len, Utf8.encode(sample, exact, 0, utf8Len));
            assertArrayEquals(expected, exact);
        }
    }

    @Test
    void scanAsciiPrefixSwar8AndEncodeAsciiPrefixLongSlices() {
        // Non-ASCII bookends (UTF-16 coder) and pure-ASCII bookends (Compact Strings Latin-1 coder)
        // before srcBegin and at srcEnd ensure slice bounds are strictly obeyed.
        String prefixNoise = "\u4E2D\uD83D\uDE00\u00E9";
        String suffixNoise = "\u4E2D\uD800\u0080";
        String asciiPad = "zzzz";
        int[] sliceLengths = {0, 1, 6, 7, 8, 9, 15, 16, 31, 32, 33, 64, 128};
        char[] nonAsciiChars = {'\u0080', '\u0100', '\u00E9', '\u4E2D', '\uD800', '\uD861', '\uDC62', '\uDFFF', '\uFF41'};
        byte sentinel = (byte) 0x5A;

        for (int sliceLen : sliceLengths) {
            String pureSlice = asciiOfLength(sliceLen);
            verifySlice(prefixNoise + pureSlice + suffixNoise, prefixNoise.length(),
                prefixNoise.length() + sliceLen, sentinel);
            verifySlice(asciiPad + pureSlice + asciiPad, asciiPad.length(),
                asciiPad.length() + sliceLen, sentinel);

            if (sliceLen >= 2) {
                // Include U+0000 and U+007F inside slice
                String edgeSlice = withCharsAt(sliceLen, 0, '\u0000', '\u007F');
                verifySlice(prefixNoise + edgeSlice + suffixNoise, prefixNoise.length(),
                    prefixNoise.length() + sliceLen, sentinel);
                verifySlice(asciiPad + edgeSlice + asciiPad, asciiPad.length(),
                    asciiPad.length() + sliceLen, sentinel);
            }

            int[] offsets = {0, 1, 6, 7, 8, 9, 15, 31, 32, sliceLen - 1};
            for (int rel : offsets) {
                if (rel >= 0 && rel < sliceLen) {
                    for (char c : nonAsciiChars) {
                        String slice = withCharAt(sliceLen, rel, c);
                        verifySlice(prefixNoise + slice + suffixNoise, prefixNoise.length(),
                            prefixNoise.length() + sliceLen, sentinel);
                    }
                }
            }
        }

        // Defensive from > limit guard: returns from without reading or throwing
        assertEquals(5, Utf8.scanAsciiPrefixSwar8("abcdefgh", 5, 2));
        assertEquals(8, Utf8.scanAsciiPrefixSwar8("abcdefgh", 8, 0));
        assertEquals(3, Utf8.scanAsciiPrefixSwar8("\u4E2D\u4E2D\u4E2D", 3, 1));
        assertEquals(1, Utf8.scanAsciiPrefixSwar8("", 1, 0));
    }

    @Test
    void encodedLengthLongNonAsciiAndAsciiReentryRunsMatrix() {
        // Exercises encodedLengthLong (>= 32 chars) across non-ASCII-leading and ASCII-leading
        // strings with subsequent ASCII runs of lengths spanning scalar and 8-char SWAR re-entry
        // boundaries, interleaved with 2B, 3B, valid 4B surrogate pairs, and unpaired surrogates.
        int[] asciiRunLengths = {1, 2, 3, 7, 8, 9, 10, 15, 16, 17, 32};
        String[] markers = {
            "\u0080",             // 2B min
            "\u07FF",             // 2B max
            "\u0800",             // 3B min
            "\u4E2D",             // 3B CJK
            "\uD7FF",             // 3B pre-surrogate
            "\uE000",             // 3B post-surrogate
            "\uFFFD",             // 3B replacement char
            "\uFFFF",             // 3B max
            "\uD83D\uDE00",       // 4B valid surrogate pair
            "\uD800",             // 1B unpaired high surrogate
            "\uDFFF",             // 1B unpaired low surrogate
            "\uDC00\uD800",       // 2B reversed surrogates
            "\uD800\uD83D\uDE00"  // 1B unpaired high immediately followed by 4B valid pair
        };

        for (int run : asciiRunLengths) {
            String asciiRun = asciiOfLength(run);
            for (String m : markers) {
                // Non-ASCII leading + ASCII run + marker + trailing ASCII padded to >= 32 chars
                String nonAsciiLead = m + asciiRun + m + asciiOfLength(Math.max(1, 32 - run));
                verifyEncodeAndWire("reentry/nonAsciiLead/run=" + run, nonAsciiLead);

                // ASCII leading (< 8 and >= 8) + marker + ASCII run + marker at tail
                String shortAsciiLead = asciiOfLength(5) + m + asciiRun + asciiOfLength(28) + m;
                verifyEncodeAndWire("reentry/shortAsciiLead/run=" + run, shortAsciiLead);

                String swarAsciiLead = asciiOfLength(16) + m + asciiRun + m + asciiRun;
                if (swarAsciiLead.length() < 32) {
                    swarAsciiLead = swarAsciiLead + asciiOfLength(32 - swarAsciiLead.length());
                }
                verifyEncodeAndWire("reentry/swarAsciiLead/run=" + run, swarAsciiLead);
            }
        }

        // Alternating single ASCII / non-ASCII (must not miscount on 1-char ASCII runs)
        StringBuilder alt = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            alt.append('\u4E2D').append((char) ('a' + (i % 26)));
        }
        verifyEncodeAndWire("reentry/alternatingCjkAscii", alt.toString());
        verifyEncodeAndWire("reentry/alternatingAsciiCjk", "a" + alt);

        // Trailing 1- and 2-char ASCII after non-ASCII right at the 32-char threshold
        verifyEncodeAndWire("reentry/len32/nonAscii30-ascii31", asciiOfLength(30) + "\u4E2Da");
        verifyEncodeAndWire("reentry/len32/nonAscii29-ascii30-31", asciiOfLength(29) + "\u4E2Dab");
        verifyEncodeAndWire("reentry/len32/nonAscii0-ascii31", "\u4E2D" + asciiOfLength(31));
        verifyEncodeAndWire("reentry/len32/unpairedHigh31", asciiOfLength(31) + "\uD800");
        verifyEncodeAndWire("reentry/len32/pair30-31", asciiOfLength(30) + "\uD83D\uDE00");
    }

    @Test
    void writeStringNoTagShort31AndMedium32To127NonAsciiShiftBoundaries() {
        String[] samples = {
            // <= 31 inline non-ASCII path (always 1-byte varint, max 31 * 3 = 93 bytes)
            "\u4E2D".repeat(31),                                 // 31 chars -> 93B
            asciiOfLength(30) + "\u4E2D",                        // 31 chars -> 33B
            "\u00E9".repeat(31),                                 // 31 chars -> 62B
            "\uD83D\uDE00".repeat(15) + "\u4E2D",                // 31 chars -> 63B
            asciiOfLength(15) + "\uD800" + asciiOfLength(15),    // 31 chars -> 31B (unpaired '?')
            // 32..127 writeLongStringNoTag non-ASCII without 2B shift (actualLen <= 127)
            "\u4E2D".repeat(32),                                 // 32 chars -> 96B (1B varint)
            "\u4E2D".repeat(42),                                 // 42 chars -> 126B (1B varint)
            "\u4E2D".repeat(42) + "a",                           // 43 chars -> 127B (1B varint max!)
            asciiOfLength(125) + "\u00E9",                       // 126 chars -> 127B (1B varint max!)
            // 32..127 writeLongStringNoTag non-ASCII crossing 127->128 2B shift
            "\u4E2D".repeat(42) + "ab",                          // 44 chars -> 128B (2B shift min!)
            "\u4E2D".repeat(43),                                 // 43 chars -> 129B (2B shift)
            asciiOfLength(126) + "\u00E9",                       // 127 chars -> 128B (2B shift)
            asciiOfLength(40) + "\u4E2D".repeat(40),             // 80 chars -> 160B (SWAR8 prefix + 2B shift)
            "\u4E2D".repeat(127)                                 // 127 chars -> 381B (2B shift max!)
        };
        for (int i = 0; i < samples.length; i++) {
            verifyStringBoundaryCase("shortMedBoundary[" + i + "]/len=" + samples[i].length(), samples[i]);
        }
    }

    private static void verifySlice(String full, int srcBegin, int srcEnd, byte sentinel) {
        // Independent scalar reference for maximal ASCII prefix end index
        int expectedAsciiEnd = srcBegin;
        while (expectedAsciiEnd < srcEnd && full.charAt(expectedAsciiEnd) <= 0x7F) {
            expectedAsciiEnd++;
        }

        assertEquals(expectedAsciiEnd, Utf8.scanAsciiPrefixSwar8(full, srcBegin, srcEnd));

        int dstBegin = 5;
        int sliceCapacity = srcEnd - srcBegin;
        byte[] out = new byte[dstBegin + sliceCapacity + 6];
        java.util.Arrays.fill(out, sentinel);
        int actualAsciiEnd = Utf8.encodeAsciiPrefixLong(full, srcBegin, srcEnd, out, dstBegin);
        assertEquals(expectedAsciiEnd, actualAsciiEnd);

        byte[] expectedBytes = full.substring(srcBegin, expectedAsciiEnd).getBytes(StandardCharsets.UTF_8);
        assertEquals(expectedAsciiEnd - srcBegin, expectedBytes.length);
        for (int i = 0; i < dstBegin; i++) {
            assertEquals(sentinel, out[i]);
        }
        assertArrayEquals(expectedBytes,
            java.util.Arrays.copyOfRange(out, dstBegin, dstBegin + expectedBytes.length));
        for (int i = dstBegin + expectedBytes.length; i < out.length; i++) {
            assertEquals(sentinel, out[i]);
        }
    }
}

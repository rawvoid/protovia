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

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for Base64 encoding/decoding and {@link ByteBuffer} handling in
 * {@link JsonReader} and {@link JsonWriter}.
 *
 * @author Rawvoid
 */
class JsonBase64Test {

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
            assertWireFormat(() -> JsonReader.of(json).readBytes(), "str: " + json);
            assertWireFormat(
                () -> JsonReader.of(json.getBytes(StandardCharsets.UTF_8)).readBytes(),
                "utf8: " + json);
        }
    }

    // ---- Helpers ----

    private static void assertWireFormat(Executable action, String label) {
        ProtoException ex = assertThrows(ProtoException.class, action, label);
        assertEquals(ProtoException.Kind.DECODE_ERROR, ex.kind(), label + ": " + ex.getMessage());
    }

    private static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }
}

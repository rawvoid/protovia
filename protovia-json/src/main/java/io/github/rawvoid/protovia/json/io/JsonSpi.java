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

import io.github.rawvoid.protovia.json.JsonOptions;

import java.nio.charset.StandardCharsets;
import java.util.Comparator;

/**
 * Generated-code and well-known-type JSON SPI gateway colocated in
 * {@code io.github.rawvoid.protovia.json.io} so {@link JsonReader} and {@link JsonWriter} expose
 * only clean, stable user APIs.
 *
 * @implNote Generated-code runtime SPI; not a stable user API. Generated codecs and
 *     {@code protovia-json} must come from matching versions.
 * @author Rawvoid
 */
public final class JsonSpi {

    /**
     * UTF-8 / Unicode code-point string comparator for canonical Proto3 JSON map key sorting
     * (surrogate-adjusted UTF-16 order so supplementary characters {@code U+10000+} sort after
     * {@code U+E000..U+FFFF}).
     */
    public static final Comparator<String> UTF8_COMPARATOR = JsonSpi::compareUtf8;

    private JsonSpi() {
    }

    // ---- Constant & comparator SPI ----

    /**
     * Encodes an ASCII-only literal to US-ASCII bytes for generated codec constants.
     *
     * @param literal non-null ASCII literal
     * @return US-ASCII encoded bytes
     */
    public static byte[] ascii(String literal) {
        return literal.getBytes(StandardCharsets.US_ASCII);
    }

    /**
     * Encodes a UTF-8 literal to UTF-8 bytes for generated codec constants.
     *
     * @param literal non-null UTF-8 literal
     * @return UTF-8 encoded bytes
     */
    public static byte[] utf8(String literal) {
        return literal.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Compares two strings in unsigned UTF-8 byte / Unicode code-point order without allocating
     * byte arrays (surrogate-adjusted UTF-16 order).
     *
     * @param a non-null first string
     * @param b non-null second string
     * @return negative, zero, or positive integer as {@code a} is less than, equal to, or
     *     greater than {@code b}
     */
    public static int compareUtf8(String a, String b) {
        int lenA = a.length();
        int lenB = b.length();
        int limit = Math.min(lenA, lenB);
        for (int i = 0; i < limit; i++) {
            char c1 = a.charAt(i);
            char c2 = b.charAt(i);
            if (c1 != c2) {
                if (c1 >= 0xD800 || c2 >= 0xD800) {
                    int k1 = c1 >= 0xE000 ? c1 - 0x0800 : (c1 >= 0xD800 ? c1 + 0x2000 : c1);
                    int k2 = c2 >= 0xE000 ? c2 - 0x0800 : (c2 >= 0xD800 ? c2 + 0x2000 : c2);
                    return k1 - k2;
                }
                return c1 - c2;
            }
        }
        return lenA - lenB;
    }

    // ---- Any mark / rewind SPI ----

    /**
     * Opaque snapshot of {@link JsonReader} position and container state returned by
     * {@link #mark(JsonReader)} and restored by {@link #rewindTo(JsonReader, Mark)}.
     *
     * @implNote SPI for {@code AnyJsonCodec} two-pass {@code "@type"} discovery.
     */
    public static final class Mark {
        final JsonReader owner;
        final int pos;
        final int depth;
        final byte rootState;
        final long stateBits;
        final byte[] overflowSnapshot;
        final int[] ignoreAtTypeDepthsSnapshot;
        final boolean[] ignoreAtTypeSeenSnapshot;

        Mark(
            JsonReader owner,
            int pos,
            int depth,
            byte rootState,
            long stateBits,
            byte[] overflowSnapshot,
            int[] ignoreAtTypeDepthsSnapshot,
            boolean[] ignoreAtTypeSeenSnapshot) {
            this.owner = owner;
            this.pos = pos;
            this.depth = depth;
            this.rootState = rootState;
            this.stateBits = stateBits;
            this.overflowSnapshot = overflowSnapshot;
            this.ignoreAtTypeDepthsSnapshot = ignoreAtTypeDepthsSnapshot;
            this.ignoreAtTypeSeenSnapshot = ignoreAtTypeSeenSnapshot;
        }
    }

    // ---- Reader SPI ----

    /**
     * Speculatively matches the next compact JSON object field against a pre-encoded
     * {@code "\"name\":"} UTF-8 literal and checks for a JSON {@code null} value in one step.
     *
     * @param reader  source reader
     * @param keyUtf8 non-null pre-encoded UTF-8 bytes of {@code "\"name\":"}
     * @return {@code 1} (matched, non-null), {@code 0} (matched, null consumed), or {@code -1} (miss)
     */
    public static int tryMatchField(JsonReader reader, byte[] keyUtf8) {
        return reader.tryMatchField(keyUtf8);
    }

    /**
     * Speculatively consumes the closing {@code '}'} of the current JSON object when immediately
     * present without leading whitespace.
     *
     * @param reader source reader
     * @return {@code true} if {@code '}'} was consumed and the object frame popped
     */
    public static boolean tryEndObject(JsonReader reader) {
        return reader.tryEndObject();
    }

    /**
     * Consumes and validates a JSON string token into {@code reader}'s active slice without
     * allocating a {@link String}.
     *
     * @param reader source reader
     * @return {@code true} if a JSON string value was consumed into the active slice
     */
    public static boolean tryReadStringSlice(JsonReader reader) {
        return reader.tryReadStringSlice();
    }

    /**
     * @param reader source reader with an active string slice
     * @return FNV-1a 32-bit hash of the active string slice's unescaped UTF-8 bytes
     */
    public static int stringSliceHash(JsonReader reader) {
        return reader.stringSliceHash();
    }

    /**
     * Checks whether {@code reader}'s active string slice equals the unquoted interior of
     * {@code quotedUtf8} ({@code quotedUtf8[1 .. quotedUtf8.length - 1)}).
     *
     * @param reader     source reader with an active string slice
     * @param quotedUtf8 non-null pre-encoded quoted UTF-8 literal ({@code "\"value\""})
     * @return {@code true} if equal
     */
    public static boolean stringSliceEqualsQuoted(JsonReader reader, byte[] quotedUtf8) {
        return reader.stringSliceEqualsQuoted(quotedUtf8);
    }

    /**
     * Materializes {@code reader}'s active string slice as a {@link String}.
     *
     * @param reader source reader with an active string slice
     * @return decoded string slice
     */
    public static String stringSlice(JsonReader reader) {
        return reader.stringSlice();
    }

    /**
     * Captures {@code reader}'s current position and container frame state so decoding can rewind
     * via {@link #rewindTo(JsonReader, Mark)}.
     *
     * @param reader source reader
     * @return opaque reader mark
     */
    public static Mark mark(JsonReader reader) {
        return reader.mark();
    }

    /**
     * Restores {@code reader}'s position and container frame state captured by {@code mark}.
     *
     * @param reader source reader
     * @param mark   non-null mark previously obtained from {@code reader}
     */
    public static void rewindTo(JsonReader reader, Mark mark) {
        reader.rewindTo(mark);
    }

    /**
     * Arms ignoring (and validating) one {@code "@type"} string field for the JSON object entered
     * at {@code reader.depth() + 1}.
     *
     * @param reader source reader
     * @return opaque stack token to pass to {@link #popIgnoreAtType(JsonReader, int)}
     */
    public static int pushIgnoreAtTypeForNextObject(JsonReader reader) {
        return reader.pushIgnoreAtTypeForNextObject();
    }

    /**
     * Restores the {@code "@type"}-ignore stack to the state before the matching
     * {@link #pushIgnoreAtTypeForNextObject(JsonReader)} call.
     *
     * @param reader source reader
     * @param token  token returned by {@link #pushIgnoreAtTypeForNextObject(JsonReader)}
     */
    public static void popIgnoreAtType(JsonReader reader, int token) {
        reader.popIgnoreAtType(token);
    }

    // ---- Writer SPI ----

    /**
     * Writes a pre-encoded ASCII-only ({@code 0x00..0x7F}) field name and colon ({@code "\"name\":"})
     * without trailing space, appending a space when pretty-printing.
     *
     * @param writer          destination writer
     * @param encodedKeyColon pre-encoded ASCII-only {@code "\"name\":"} bytes
     */
    public static void writeRawAsciiFieldName(JsonWriter writer, byte[] encodedKeyColon) {
        writer.writeRawAsciiFieldName(encodedKeyColon);
    }

    /**
     * Writes a pre-encoded UTF-8 field name and colon ({@code "\"name\":"}) without trailing space,
     * appending a space when pretty-printing.
     *
     * @param writer          destination writer
     * @param encodedKeyColon pre-encoded UTF-8 {@code "\"name\":"} bytes
     */
    public static void writeRawFieldName(JsonWriter writer, byte[] encodedKeyColon) {
        writer.writeRawFieldName(encodedKeyColon);
    }

    /**
     * Writes a pre-encoded quoted ASCII JSON string token verbatim.
     *
     * @param writer      destination writer
     * @param quotedBytes non-null pre-encoded quoted ASCII bytes
     */
    public static void writeRawQuotedAscii(JsonWriter writer, byte[] quotedBytes) {
        writer.writeRawQuotedAscii(quotedBytes);
    }

    /**
     * Creates a String-optimized {@link JsonWriter} with explicit {@code options} and initial size hint.
     *
     * @param options         non-null JSON options
     * @param initialCapacity non-negative output size hint
     * @return new String-targeted writer
     */
    public static JsonWriter newStringWriter(JsonOptions options, int initialCapacity) {
        return JsonWriter.forString(options, initialCapacity);
    }

    /**
     * Arms one-shot injection of {@code "@type":"<typeUrl>"} as the first field of the immediate
     * next {@link JsonWriter#beginObject()} call.
     *
     * @param writer  destination writer
     * @param typeUrl non-null {@code google.protobuf.Any} type URL
     */
    public static void beginAnyObject(JsonWriter writer, String typeUrl) {
        writer.beginAnyObject(typeUrl);
    }

    /**
     * Verifies that the preceding {@link #beginAnyObject(JsonWriter, String)} was consumed by a
     * delegate codec's {@link JsonWriter#beginObject()} call.
     *
     * @param writer destination writer
     */
    public static void endAnyObject(JsonWriter writer) {
        writer.endAnyObject();
    }
}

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

import java.util.Objects;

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

    private JsonSpi() {
    }

    // ---- Field-name hash & match SPI ----

    /**
     * Computes the canonical FNV-1a 32-bit hash over UTF-8 field-name bytes.
     *
     * @param utf8 non-null UTF-8 field-name bytes
     * @return FNV-1a 32-bit hash
     */
    public static int hashFieldName(byte[] utf8) {
        return JsonReader.hashFieldName(utf8);
    }

    /**
     * Computes the canonical FNV-1a 32-bit hash over the UTF-8 byte sequence of {@code name}
     * without allocating a {@code byte[]}.
     *
     * @param name non-null field name
     * @return FNV-1a 32-bit hash
     */
    public static int hashFieldName(String name) {
        return JsonReader.hashFieldName(name);
    }

    /**
     * @param reader source reader positioned on an active JSON object field
     * @return FNV-1a 32-bit hash of the current active field name's unescaped UTF-8 bytes
     */
    public static int fieldNameHash(JsonReader reader) {
        return reader.fieldNameHash();
    }

    /**
     * Checks whether {@code reader}'s active field name equals {@code expectedUtf8} byte-for-byte.
     *
     * @param reader       source reader positioned on an active JSON object field
     * @param expectedUtf8 non-null expected UTF-8 field name bytes
     * @return {@code true} if equal
     */
    public static boolean fieldNameEquals(JsonReader reader, byte[] expectedUtf8) {
        return reader.fieldNameEquals(expectedUtf8);
    }

    /**
     * Parser receiving a validated UTF-8 byte slice of a JSON string token without intermediate
     * {@link String} allocation.
     *
     * @param <T> parsed value type
     * @implNote Internal runtime SPI used by well-known-type JSON codecs.
     */
    @FunctionalInterface
    public interface ByteSliceParser<T> {

        /**
         * Parses {@code buf[start..end)} as a value of type {@code T}.
         *
         * @param buf   backing UTF-8 byte buffer (input or reader scratch)
         * @param start inclusive start index
         * @param end   exclusive end index
         * @return parsed value
         */
        T parse(byte[] buf, int start, int end);
    }

    /**
     * Parser receiving a validated ASCII {@link String} slice of a JSON string token without
     * intermediate substring allocation.
     *
     * @param <T> parsed value type
     * @implNote Internal runtime SPI used by well-known-type JSON codecs.
     */
    @FunctionalInterface
    public interface CharSliceParser<T> {

        /**
         * Parses {@code str.substring(start, end)} without allocating a substring.
         *
         * @param str   source JSON string
         * @param start inclusive start index
         * @param end   exclusive end index
         * @return parsed value
         */
        T parse(String str, int start, int end);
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
     * Consumes and validates a JSON string token without computing FNV-1a hashes or allocating a
     * {@link String}, invoking {@code byteParser} for UTF-8 / unescaped-scratch slices or
     * {@code charParser} for plain ASCII slices in {@link String}-backed readers.
     *
     * @param reader     source reader
     * @param byteParser non-null UTF-8 byte-slice parser
     * @param charParser non-null ASCII char-slice parser
     * @param <T>        parsed value type
     * @return parsed value
     */
    public static <T> T readStringSlice(
        JsonReader reader,
        ByteSliceParser<T> byteParser,
        CharSliceParser<T> charParser) {
        Objects.requireNonNull(reader, "reader");
        Objects.requireNonNull(byteParser, "byteParser");
        Objects.requireNonNull(charParser, "charParser");
        return reader.readStringSlice(byteParser, charParser);
    }

    /**
     * Fast-path entry for {@code google.protobuf.Any}: consumes an empty JSON object {@code {}}
     * (returning {@code ""}) or opens a JSON object whose first field is literal {@code "@type"}
     * and returns its non-empty type URL string while leaving {@code reader} inside the open
     * object. Returns {@code null} without mutating object state when the first field is not
     * literal {@code "@type"} (so the caller falls back to {@link #mark(JsonReader)} two-pass
     * scanning).
     *
     * @param reader source reader positioned at an {@code Any} JSON object value
     * @return {@code ""} for empty {@code {}}, non-empty type URL when {@code "@type"} is first,
     *         or {@code null} to fall back to two-pass scanning
     */
    public static String tryBeginAnyAtType(JsonReader reader) {
        return reader.tryBeginAnyAtType();
    }

    /**
     * Arms one-shot resumption of an already-opened {@code Any} JSON object (entered via
     * {@link #tryBeginAnyAtType(JsonReader)}) so the delegate regular-message codec's initial
     * {@link JsonReader#beginObject()} continues reading remaining fields without rewinding,
     * while rejecting any duplicate {@code "@type"} at the current object depth.
     *
     * @param reader source reader inside the already-opened {@code Any} object
     * @return opaque stack token to pass to {@link #endOpenedAnyObject(JsonReader, int, boolean)}
     */
    public static int beginOpenedAnyObject(JsonReader reader) {
        return reader.beginOpenedAnyObject();
    }

    /**
     * Restores {@code "@type"}-ignore state after {@link #beginOpenedAnyObject(JsonReader)} and,
     * when {@code completed} is {@code true}, verifies that the delegate codec consumed the
     * pending opened object via {@link JsonReader#beginObject()}.
     *
     * @param reader    source reader
     * @param token     token returned by {@link #beginOpenedAnyObject(JsonReader)}
     * @param completed {@code true} if the delegate codec returned normally
     */
    public static void endOpenedAnyObject(JsonReader reader, int token, boolean completed) {
        reader.endOpenedAnyObject(token, completed);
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

    /**
     * Clears any unconsumed {@link #beginAnyObject(JsonWriter, String)} state when a delegate
     * codec throws before completing its object write.
     *
     * @param writer destination writer
     */
    public static void abortAnyObject(JsonWriter writer) {
        writer.abortAnyObject();
    }

    /**
     * Formats and writes a validated canonical RFC 3339 UTC timestamp string directly into
     * {@code writer}'s active buffer without intermediate allocations.
     *
     * @param writer     destination writer
     * @param year       calendar year ({@code 1..9999})
     * @param month      calendar month ({@code 1..12})
     * @param day        calendar day ({@code 1..31})
     * @param hour       hour of day ({@code 0..23})
     * @param minute     minute of hour ({@code 0..59})
     * @param second     second of minute ({@code 0..59})
     * @param fracValue  scaled fractional value matching {@code fracDigits}
     * @param fracDigits fractional digit count ({@code 0}, {@code 3}, {@code 6}, or {@code 9})
     */
    public static void writeTimestamp(
        JsonWriter writer,
        int year, int month, int day,
        int hour, int minute, int second,
        int fracValue, int fracDigits) {
        writer.writeTimestamp(year, month, day, hour, minute, second, fracValue, fracDigits);
    }

    /**
     * Formats and writes a validated canonical Proto3 JSON duration string directly into
     * {@code writer}'s active buffer without intermediate allocations.
     *
     * @param writer     destination writer
     * @param negative   {@code true} if the duration is negative
     * @param absSeconds non-negative whole seconds ({@code 0..315576000000})
     * @param fracValue  scaled fractional value matching {@code fracDigits}
     * @param fracDigits fractional digit count ({@code 0}, {@code 3}, {@code 6}, or {@code 9})
     */
    public static void writeDuration(
        JsonWriter writer,
        boolean negative, long absSeconds,
        int fracValue, int fracDigits) {
        writer.writeDuration(negative, absSeconds, fracValue, fracDigits);
    }
}

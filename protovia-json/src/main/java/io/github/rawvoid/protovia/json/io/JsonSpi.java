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

import io.github.rawvoid.protovia.collect.BooleanArrayList;
import io.github.rawvoid.protovia.collect.CollectSpi;
import io.github.rawvoid.protovia.collect.DoubleArrayList;
import io.github.rawvoid.protovia.collect.FloatArrayList;
import io.github.rawvoid.protovia.collect.IntArrayList;
import io.github.rawvoid.protovia.collect.LongArrayList;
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
     * Checks whether {@code reader}'s active field name equals the expected field name, using
     * {@code expectedUtf8} for UTF-8 or scratch-backed field names and {@code expectedStr} for
     * plain ASCII {@link String}-backed field names.
     *
     * @param reader       source reader positioned on an active JSON object field
     * @param expectedUtf8 non-null expected UTF-8 field name bytes
     * @param expectedStr  non-null expected field name string
     * @return {@code true} if equal
     */
    public static boolean fieldNameEquals(JsonReader reader, byte[] expectedUtf8, String expectedStr) {
        return reader.fieldNameEquals(expectedUtf8, expectedStr);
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
     * Parser receiving a validated {@link String} slice of a JSON string token. Plain unescaped
     * ASCII tokens are passed directly as a zero-copy slice of the source JSON string, while
     * escaped or non-ASCII tokens in {@link #readStringSliceStr(JsonReader, CharSliceParser)} are
     * unescaped via the cold path and passed as a decoded {@link String}.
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
        final byte topState;
        final long stateBits;
        final byte[] overflowSnapshot;
        final int[] ignoreAtTypeDepthsSnapshot;
        final boolean[] ignoreAtTypeSeenSnapshot;

        Mark(
            JsonReader owner,
            int pos,
            int depth,
            byte topState,
            long stateBits,
            byte[] overflowSnapshot,
            int[] ignoreAtTypeDepthsSnapshot,
            boolean[] ignoreAtTypeSeenSnapshot) {
            this.owner = owner;
            this.pos = pos;
            this.depth = depth;
            this.topState = topState;
            this.stateBits = stateBits;
            this.overflowSnapshot = overflowSnapshot;
            this.ignoreAtTypeDepthsSnapshot = ignoreAtTypeDepthsSnapshot;
            this.ignoreAtTypeSeenSnapshot = ignoreAtTypeSeenSnapshot;
        }
    }

    // ---- Reader SPI ----

    /**
     * Returns whether {@code reader} is backed by UTF-8 {@code byte[]} input ({@code true}) or a
     * UTF-16 {@link String} ({@code false}).
     *
     * <p>Generated codecs and well-known-type codecs use this discriminator once at entry to route
     * into mode-specialized {@code *Utf8} or {@code *Str} SPI calls.
     *
     * @param reader source reader
     * @return {@code true} for UTF-8 {@code byte[]}-backed readers, {@code false} for
     *         {@link String}-backed readers
     */
    public static boolean isUtf8(JsonReader reader) {
        return reader.buf != null;
    }

    /** Return value of {@link #tryMatchField(JsonReader, byte[])}: matched a non-null value. */
    public static final int MATCH_VALUE = 1;

    /** Return value of {@link #tryMatchField(JsonReader, byte[])}: matched and consumed {@code null}. */
    public static final int MATCH_NULL = 0;

    /**
     * Return value of {@link #tryMatchField(JsonReader, byte[])}: current JSON object key did not
     * match {@code keyUtf8}, while {@code reader} remains safely positioned at a valid compact
     * object field key so callers may skip this expected field and continue speculating.
     */
    public static final int MATCH_MISS = -1;

    /**
     * Return value of {@link #tryMatchField(JsonReader, byte[])}: {@code reader} encountered
     * {@code '}'}, EOF, non-compact whitespace, an escaped key prefix, active {@code @type}
     * handling, or non-speculatable state; callers must exit speculation and fall back to
     * {@link JsonReader#nextField()}.
     */
    public static final int MATCH_EXIT = -2;

    /**
     * Speculatively matches the next compact JSON object field against a pre-encoded
     * {@code "\"name\":"} UTF-8 literal and checks for a JSON {@code null} value in one step.
     *
     * @param reader  source reader
     * @param keyUtf8 non-null pre-encoded UTF-8 bytes of {@code "\"name\":"}
     * @return {@link #MATCH_VALUE} ({@code 1}), {@link #MATCH_NULL} ({@code 0}),
     *         {@link #MATCH_MISS} ({@code -1}, safe to skip expected field), or
     *         {@link #MATCH_EXIT} ({@code -2}, must exit speculative matching)
     */
    public static int tryMatchField(JsonReader reader, byte[] keyUtf8) {
        return reader.tryMatchField(keyUtf8);
    }

    /**
     * Speculatively matches the next compact JSON object field against a pre-encoded
     * {@code "\"name\":"} literal (using {@code keyUtf8} in UTF-8 mode and {@code keyStr} in
     * {@link String} mode) and checks for a JSON {@code null} value in one step.
     *
     * @param reader  source reader
     * @param keyUtf8 non-null pre-encoded UTF-8 bytes of {@code "\"name\":"}
     * @param keyStr  non-null pre-encoded JSON literal {@code "\"name\":"}
     * @return {@link #MATCH_VALUE} ({@code 1}), {@link #MATCH_NULL} ({@code 0}),
     *         {@link #MATCH_MISS} ({@code -1}, safe to skip expected field), or
     *         {@link #MATCH_EXIT} ({@code -2}, must exit speculative matching)
     */
    public static int tryMatchField(JsonReader reader, byte[] keyUtf8, String keyStr) {
        return reader.tryMatchField(keyUtf8, keyStr);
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
     * Checks whether {@code reader}'s active string slice equals the expected value, comparing
     * against the unquoted interior of {@code quotedUtf8}
     * ({@code quotedUtf8[1 .. quotedUtf8.length - 1)}) for UTF-8 or scratch-backed slices and
     * against unquoted {@code expectedStr} for plain ASCII {@link String}-backed slices.
     *
     * @param reader      source reader with an active string slice
     * @param quotedUtf8  non-null pre-encoded quoted UTF-8 literal ({@code "\"value\""})
     * @param expectedStr non-null unquoted expected value string ({@code "value"})
     * @return {@code true} if equal
     */
    public static boolean stringSliceEquals(JsonReader reader, byte[] quotedUtf8, String expectedStr) {
        return reader.stringSliceEquals(quotedUtf8, expectedStr);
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

    // ---- Mode-specialized Reader SPI (UTF-8 / String) ----

    /**
     * UTF-8 single-mode equivalent of {@link JsonReader#peek()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader UTF-8-backed source reader
     * @return next token kind, or {@link JsonToken#EOF} at end of input
     */
    public static JsonToken peekUtf8(JsonReader reader) {
        return reader.peekUtf8();
    }

    /**
     * {@link String} single-mode equivalent of {@link JsonReader#peek()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader
     * @return next token kind, or {@link JsonToken#EOF} at end of input
     */
    public static JsonToken peekStr(JsonReader reader) {
        return JsonStringReaderOps.peekStr(reader);
    }

    /**
     * UTF-8 single-mode equivalent of {@link JsonReader#beginObject()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader UTF-8-backed source reader
     */
    public static void beginObjectUtf8(JsonReader reader) {
        reader.beginObjectUtf8();
    }

    /**
     * {@link String} single-mode equivalent of {@link JsonReader#beginObject()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader
     */
    public static void beginObjectStr(JsonReader reader) {
        JsonStringReaderOps.beginObjectStr(reader);
    }

    /**
     * UTF-8 single-mode equivalent of {@link JsonReader#endObject()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader UTF-8-backed source reader
     */
    public static void endObjectUtf8(JsonReader reader) {
        reader.endObjectUtf8();
    }

    /**
     * {@link String} single-mode equivalent of {@link JsonReader#endObject()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader
     */
    public static void endObjectStr(JsonReader reader) {
        JsonStringReaderOps.endObjectStr(reader);
    }

    /**
     * UTF-8 single-mode equivalent of {@link JsonReader#nextField()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader UTF-8-backed source reader
     * @return {@code true} if another field is present, {@code false} at closing object brace
     */
    public static boolean nextFieldUtf8(JsonReader reader) {
        return reader.nextFieldUtf8();
    }

    /**
     * {@link String} single-mode equivalent of {@link JsonReader#nextField()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader
     * @return {@code true} if another field is present, {@code false} at closing object brace
     */
    public static boolean nextFieldStr(JsonReader reader) {
        return reader.nextFieldStr();
    }

    /**
     * UTF-8 single-mode equivalent of {@link JsonReader#beginArray()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader UTF-8-backed source reader
     */
    public static void beginArrayUtf8(JsonReader reader) {
        reader.beginArrayUtf8();
    }

    /**
     * {@link String} single-mode equivalent of {@link JsonReader#beginArray()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader
     */
    public static void beginArrayStr(JsonReader reader) {
        JsonStringReaderOps.beginArrayStr(reader);
    }

    /**
     * UTF-8 single-mode equivalent of {@link JsonReader#nextElement()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader UTF-8-backed source reader
     * @return {@code true} if another element is present, {@code false} at {@code ']'}
     */
    public static boolean nextElementUtf8(JsonReader reader) {
        return reader.nextElementUtf8();
    }

    /**
     * {@link String} single-mode equivalent of {@link JsonReader#nextElement()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader
     * @return {@code true} if another element is present, {@code false} at {@code ']'}
     */
    public static boolean nextElementStr(JsonReader reader) {
        return JsonStringReaderOps.nextElementStr(reader);
    }

    /**
     * UTF-8 single-mode equivalent of {@link JsonReader#endArray()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader UTF-8-backed source reader
     */
    public static void endArrayUtf8(JsonReader reader) {
        reader.endArrayUtf8();
    }

    /**
     * {@link String} single-mode equivalent of {@link JsonReader#endArray()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader
     */
    public static void endArrayStr(JsonReader reader) {
        JsonStringReaderOps.endArrayStr(reader);
    }

    /**
     * UTF-8 single-mode equivalent of {@link JsonReader#tryConsumeNull()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader UTF-8-backed source reader
     * @return {@code true} if {@code null} was consumed
     */
    public static boolean tryConsumeNullUtf8(JsonReader reader) {
        return reader.tryConsumeNullUtf8();
    }

    /**
     * {@link String} single-mode equivalent of {@link JsonReader#tryConsumeNull()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader
     * @return {@code true} if {@code null} was consumed
     */
    public static boolean tryConsumeNullStr(JsonReader reader) {
        return reader.tryConsumeNullStr();
    }

    /**
     * UTF-8 single-mode equivalent of {@link #tryEndObject(JsonReader)}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader UTF-8-backed source reader
     * @return {@code true} if the closing object brace was consumed and the frame popped
     */
    public static boolean tryEndObjectUtf8(JsonReader reader) {
        return reader.tryEndObjectUtf8();
    }

    /**
     * {@link String} single-mode equivalent of {@link #tryEndObject(JsonReader)}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader
     * @return {@code true} if the closing object brace was consumed and the frame popped
     */
    public static boolean tryEndObjectStr(JsonReader reader) {
        return reader.tryEndObjectStr();
    }

    /**
     * UTF-8 single-mode equivalent of {@link #tryMatchField(JsonReader, byte[])}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader  UTF-8-backed source reader
     * @param keyUtf8 non-null pre-encoded UTF-8 bytes of {@code "\"name\":"}
     * @return {@link #MATCH_VALUE}, {@link #MATCH_NULL}, {@link #MATCH_MISS}, or {@link #MATCH_EXIT}
     */
    public static int tryMatchFieldUtf8(JsonReader reader, byte[] keyUtf8) {
        return reader.tryMatchFieldUtf8(keyUtf8);
    }

    /**
     * {@link String} single-mode equivalent of {@link #tryMatchField(JsonReader, byte[], String)}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader
     * @param keyStr non-null pre-encoded JSON literal {@code "\"name\":"}
     * @return {@link #MATCH_VALUE}, {@link #MATCH_NULL}, {@link #MATCH_MISS}, or {@link #MATCH_EXIT}
     */
    public static int tryMatchFieldStr(JsonReader reader, String keyStr) {
        return reader.tryMatchFieldStr(keyStr);
    }

    /**
     * UTF-8 single-mode equivalent of {@link #tryReadStringSlice(JsonReader)}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader UTF-8-backed source reader
     * @return {@code true} if a JSON string value was consumed into the active slice
     */
    public static boolean tryReadStringSliceUtf8(JsonReader reader) {
        return reader.tryReadStringSliceUtf8();
    }

    /**
     * {@link String} single-mode equivalent of {@link #tryReadStringSlice(JsonReader)}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader
     * @return {@code true} if a JSON string value was consumed into the active slice
     */
    public static boolean tryReadStringSliceStr(JsonReader reader) {
        return reader.tryReadStringSliceStr();
    }

    /**
     * UTF-8 single-mode equivalent of {@link JsonReader#readInt32()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader UTF-8-backed source reader
     * @return parsed int32 value
     */
    public static int readInt32Utf8(JsonReader reader) {
        return reader.readInt32Utf8();
    }

    /**
     * {@link String} single-mode equivalent of {@link JsonReader#readInt32()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader
     * @return parsed int32 value
     */
    public static int readInt32Str(JsonReader reader) {
        return reader.readInt32Str();
    }

    /**
     * UTF-8 single-mode equivalent of {@link JsonReader#readUInt32()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader UTF-8-backed source reader
     * @return parsed uint32 value
     */
    public static int readUInt32Utf8(JsonReader reader) {
        return reader.readUInt32Utf8();
    }

    /**
     * {@link String} single-mode equivalent of {@link JsonReader#readUInt32()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader
     * @return parsed uint32 value
     */
    public static int readUInt32Str(JsonReader reader) {
        return reader.readUInt32Str();
    }

    /**
     * UTF-8 single-mode equivalent of {@link JsonReader#readInt64()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader UTF-8-backed source reader
     * @return parsed int64 value
     */
    public static long readInt64Utf8(JsonReader reader) {
        return reader.readInt64Utf8();
    }

    /**
     * {@link String} single-mode equivalent of {@link JsonReader#readInt64()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader
     * @return parsed int64 value
     */
    public static long readInt64Str(JsonReader reader) {
        return reader.readInt64Str();
    }

    /**
     * UTF-8 single-mode equivalent of {@link JsonReader#readUInt64()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader UTF-8-backed source reader
     * @return parsed uint64 value
     */
    public static long readUInt64Utf8(JsonReader reader) {
        return reader.readUInt64Utf8();
    }

    /**
     * {@link String} single-mode equivalent of {@link JsonReader#readUInt64()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader
     * @return parsed uint64 value
     */
    public static long readUInt64Str(JsonReader reader) {
        return reader.readUInt64Str();
    }

    /**
     * UTF-8 single-mode equivalent of {@link JsonReader#readFloat()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader UTF-8-backed source reader
     * @return parsed float value
     */
    public static float readFloatUtf8(JsonReader reader) {
        return reader.readFloatUtf8();
    }

    /**
     * {@link String} single-mode equivalent of {@link JsonReader#readFloat()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader
     * @return parsed float value
     */
    public static float readFloatStr(JsonReader reader) {
        return reader.readFloatStr();
    }

    /**
     * UTF-8 single-mode equivalent of {@link JsonReader#readDouble()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader UTF-8-backed source reader
     * @return parsed double value
     */
    public static double readDoubleUtf8(JsonReader reader) {
        return reader.readDoubleUtf8();
    }

    /**
     * {@link String} single-mode equivalent of {@link JsonReader#readDouble()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader
     * @return parsed double value
     */
    public static double readDoubleStr(JsonReader reader) {
        return reader.readDoubleStr();
    }

    /**
     * UTF-8 single-mode equivalent of {@link JsonReader#readBool()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader UTF-8-backed source reader
     * @return parsed boolean value
     */
    public static boolean readBoolUtf8(JsonReader reader) {
        return reader.readBoolUtf8();
    }

    /**
     * {@link String} single-mode equivalent of {@link JsonReader#readBool()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader
     * @return parsed boolean value
     */
    public static boolean readBoolStr(JsonReader reader) {
        return reader.readBoolStr();
    }

    /**
     * UTF-8 single-mode equivalent of {@link JsonReader#readString()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader UTF-8-backed source reader
     * @return decoded string
     */
    public static String readStringUtf8(JsonReader reader) {
        return reader.readStringUtf8();
    }

    /**
     * {@link String} single-mode equivalent of {@link JsonReader#readString()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader
     * @return decoded string
     */
    public static String readStringStr(JsonReader reader) {
        return reader.readStringStr();
    }

    /**
     * UTF-8 single-mode equivalent of {@link JsonReader#readBytes()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader UTF-8-backed source reader
     * @return decoded bytes
     */
    public static byte[] readBytesUtf8(JsonReader reader) {
        return reader.readBytesUtf8();
    }

    /**
     * {@link String} single-mode equivalent of {@link JsonReader#readBytes()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader
     * @return decoded bytes
     */
    public static byte[] readBytesStr(JsonReader reader) {
        return JsonStringReaderOps.readBytesStr(reader);
    }

    /**
     * UTF-8 single-mode equivalent of {@link JsonReader#ensureEnd()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader UTF-8-backed source reader
     */
    public static void ensureEndUtf8(JsonReader reader) {
        reader.ensureEndUtf8();
    }

    /**
     * {@link String} single-mode equivalent of {@link JsonReader#ensureEnd()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader
     */
    public static void ensureEndStr(JsonReader reader) {
        JsonStringReaderOps.ensureEndStr(reader);
    }

    /**
     * UTF-8 single-mode equivalent of {@link #tryBeginAnyAtType(JsonReader)}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader UTF-8-backed source reader positioned at an {@code Any} JSON object value
     * @return {@code ""} for empty object, non-empty type URL when {@code "@type"} is first, or
     *         {@code null} to fall back to two-pass scanning
     */
    public static String tryBeginAnyAtTypeUtf8(JsonReader reader) {
        return reader.tryBeginAnyAtTypeUtf8();
    }

    /**
     * {@link String} single-mode equivalent of {@link #tryBeginAnyAtType(JsonReader)}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader positioned at an {@code Any} JSON object
     *               value
     * @return {@code ""} for empty object, non-empty type URL when {@code "@type"} is first, or
     *         {@code null} to fall back to two-pass scanning
     */
    public static String tryBeginAnyAtTypeStr(JsonReader reader) {
        return reader.tryBeginAnyAtTypeStr();
    }

    /**
     * UTF-8 single-mode equivalent of
     * {@link #readStringSlice(JsonReader, ByteSliceParser, CharSliceParser)}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader     UTF-8-backed source reader
     * @param byteParser non-null UTF-8 byte-slice parser
     * @param <T>        parsed value type
     * @return parsed value
     */
    public static <T> T readStringSliceUtf8(JsonReader reader, ByteSliceParser<T> byteParser) {
        return reader.readStringSliceUtf8(byteParser);
    }

    /**
     * {@link String} single-mode equivalent of
     * {@link #readStringSlice(JsonReader, ByteSliceParser, CharSliceParser)}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader     {@link String}-backed source reader
     * @param charParser non-null char-slice parser
     * @param <T>        parsed value type
     * @return parsed value
     */
    public static <T> T readStringSliceStr(JsonReader reader, CharSliceParser<T> charParser) {
        return JsonStringReaderOps.readStringSliceStr(reader, charParser);
    }

    /**
     * UTF-8 single-mode equivalent of {@link JsonReader#fieldName()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader UTF-8-backed source reader positioned on an active JSON object field
     * @return materialized field name string
     */
    public static String fieldNameUtf8(JsonReader reader) {
        return reader.fieldNameUtf8();
    }

    /**
     * {@link String} single-mode equivalent of {@link JsonReader#fieldName()}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader {@link String}-backed source reader positioned on an active JSON object field
     * @return materialized field name string
     */
    public static String fieldNameStr(JsonReader reader) {
        return reader.fieldNameStr();
    }

    /**
     * UTF-8 single-mode equivalent of {@link #fieldNameEquals(JsonReader, byte[])}.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code true}.
     *
     * @param reader       UTF-8-backed source reader positioned on an active JSON object field
     * @param expectedUtf8 non-null expected UTF-8 field name bytes
     * @return {@code true} if equal
     */
    public static boolean fieldNameEqualsUtf8(JsonReader reader, byte[] expectedUtf8) {
        return reader.fieldNameEqualsUtf8(expectedUtf8);
    }

    /**
     * {@link String} single-mode equivalent of
     * {@link #fieldNameEquals(JsonReader, byte[], String)}. Compares against {@code expectedStr}
     * for plain ASCII {@link String}-backed keys and against {@code expectedUtf8} when an escaped
     * or non-ASCII key was decoded into {@code reader}'s UTF-8 scratch buffer.
     *
     * <p>Precondition: {@link #isUtf8(JsonReader) isUtf8(reader)} must be {@code false}.
     *
     * @param reader       {@link String}-backed source reader positioned on an active JSON object
     *                     field
     * @param expectedUtf8 non-null expected UTF-8 field name bytes
     * @param expectedStr  non-null expected field name string
     * @return {@code true} if equal
     */
    public static boolean fieldNameEqualsStr(
        JsonReader reader, byte[] expectedUtf8, String expectedStr) {
        return reader.fieldNameEqualsStr(expectedUtf8, expectedStr);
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
     * @throws IllegalArgumentException if {@code initialCapacity < 0}
     */
    public static JsonWriter newStringWriter(JsonOptions options, int initialCapacity) {
        return JsonWriter.forString(options, initialCapacity, false);
    }

    /**
     * Creates a String-optimized {@link JsonWriter} with explicit {@code options}, initial
     * character capacity hint, and an optional UTF-16 mode hint.
     *
     * <p>When {@code expectUtf16} is {@code true}, the writer skips allocating an initial Latin-1
     * {@code byte[]} buffer and starts directly in staged UTF-16 mode with delayed expansion.
     *
     * @param options         non-null JSON options
     * @param initialCapacity non-negative output size hint
     * @param expectUtf16     {@code true} if non-Latin-1 ({@code > 0xFF}) characters are expected
     * @return new String-targeted writer
     * @throws IllegalArgumentException if {@code initialCapacity < 0}
     */
    public static JsonWriter newStringWriter(
        JsonOptions options, int initialCapacity, boolean expectUtf16) {
        return JsonWriter.forString(options, initialCapacity, expectUtf16);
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

    // ---- Batch Primitive List Write SPI ----

    /**
     * Writes a complete JSON array of signed 32-bit integers ({@code int32}/{@code sint32}/
     * {@code sfixed32}) directly from {@code values}' backing array.
     *
     * @param writer destination writer
     * @param values non-null primitive list
     */
    public static void writeInt32Array(JsonWriter writer, IntArrayList values) {
        Objects.requireNonNull(writer, "writer");
        Objects.requireNonNull(values, "values");
        JsonPrimitiveListWriterOps.writeInt32Array(writer, CollectSpi.rawArray(values), values.size());
    }

    /**
     * Writes a complete JSON array of signed 32-bit integers ({@code int32}/{@code sint32}/
     * {@code sfixed32}) directly from {@code values}.
     *
     * @param writer destination writer
     * @param values non-null primitive array
     */
    public static void writeInt32Array(JsonWriter writer, int[] values) {
        Objects.requireNonNull(writer, "writer");
        Objects.requireNonNull(values, "values");
        JsonPrimitiveListWriterOps.writeInt32Array(writer, values, values.length);
    }

    /**
     * Writes a complete JSON array of unsigned 32-bit integers ({@code uint32}/{@code fixed32})
     * directly from {@code values}' backing array.
     *
     * @param writer destination writer
     * @param values non-null primitive list
     */
    public static void writeUInt32Array(JsonWriter writer, IntArrayList values) {
        Objects.requireNonNull(writer, "writer");
        Objects.requireNonNull(values, "values");
        JsonPrimitiveListWriterOps.writeUInt32Array(writer, CollectSpi.rawArray(values), values.size());
    }

    /**
     * Writes a complete JSON array of unsigned 32-bit integers ({@code uint32}/{@code fixed32})
     * directly from {@code values}.
     *
     * @param writer destination writer
     * @param values non-null primitive array
     */
    public static void writeUInt32Array(JsonWriter writer, int[] values) {
        Objects.requireNonNull(writer, "writer");
        Objects.requireNonNull(values, "values");
        JsonPrimitiveListWriterOps.writeUInt32Array(writer, values, values.length);
    }

    /**
     * Writes a complete JSON array of quoted signed 64-bit integers ({@code int64}/{@code sint64}/
     * {@code sfixed64}) directly from {@code values}' backing array.
     *
     * @param writer destination writer
     * @param values non-null primitive list
     */
    public static void writeInt64Array(JsonWriter writer, LongArrayList values) {
        Objects.requireNonNull(writer, "writer");
        Objects.requireNonNull(values, "values");
        JsonPrimitiveListWriterOps.writeInt64Array(writer, CollectSpi.rawArray(values), values.size());
    }

    /**
     * Writes a complete JSON array of quoted signed 64-bit integers ({@code int64}/{@code sint64}/
     * {@code sfixed64}) directly from {@code values}.
     *
     * @param writer destination writer
     * @param values non-null primitive array
     */
    public static void writeInt64Array(JsonWriter writer, long[] values) {
        Objects.requireNonNull(writer, "writer");
        Objects.requireNonNull(values, "values");
        JsonPrimitiveListWriterOps.writeInt64Array(writer, values, values.length);
    }

    /**
     * Writes a complete JSON array of quoted unsigned 64-bit integers ({@code uint64}/
     * {@code fixed64}) directly from {@code values}' backing array.
     *
     * @param writer destination writer
     * @param values non-null primitive list
     */
    public static void writeUInt64Array(JsonWriter writer, LongArrayList values) {
        Objects.requireNonNull(writer, "writer");
        Objects.requireNonNull(values, "values");
        JsonPrimitiveListWriterOps.writeUInt64Array(writer, CollectSpi.rawArray(values), values.size());
    }

    /**
     * Writes a complete JSON array of quoted unsigned 64-bit integers ({@code uint64}/
     * {@code fixed64}) directly from {@code values}.
     *
     * @param writer destination writer
     * @param values non-null primitive array
     */
    public static void writeUInt64Array(JsonWriter writer, long[] values) {
        Objects.requireNonNull(writer, "writer");
        Objects.requireNonNull(values, "values");
        JsonPrimitiveListWriterOps.writeUInt64Array(writer, values, values.length);
    }

    /**
     * Writes a complete JSON array of 32-bit floating-point values (including {@code "NaN"},
     * {@code "Infinity"}, {@code "-Infinity"}, and {@code -0.0f}) directly from {@code values}'
     * backing array.
     *
     * @param writer destination writer
     * @param values non-null primitive list
     */
    public static void writeFloatArray(JsonWriter writer, FloatArrayList values) {
        Objects.requireNonNull(writer, "writer");
        Objects.requireNonNull(values, "values");
        JsonPrimitiveListWriterOps.writeFloatArray(writer, CollectSpi.rawArray(values), values.size());
    }

    /**
     * Writes a complete JSON array of 32-bit floating-point values directly from {@code values}.
     *
     * @param writer destination writer
     * @param values non-null primitive array
     */
    public static void writeFloatArray(JsonWriter writer, float[] values) {
        Objects.requireNonNull(writer, "writer");
        Objects.requireNonNull(values, "values");
        JsonPrimitiveListWriterOps.writeFloatArray(writer, values, values.length);
    }

    /**
     * Writes a complete JSON array of 64-bit floating-point values (including {@code "NaN"},
     * {@code "Infinity"}, {@code "-Infinity"}, and {@code -0.0d}) directly from {@code values}'
     * backing array.
     *
     * @param writer destination writer
     * @param values non-null primitive list
     */
    public static void writeDoubleArray(JsonWriter writer, DoubleArrayList values) {
        Objects.requireNonNull(writer, "writer");
        Objects.requireNonNull(values, "values");
        JsonPrimitiveListWriterOps.writeDoubleArray(writer, CollectSpi.rawArray(values), values.size());
    }

    /**
     * Writes a complete JSON array of 64-bit floating-point values directly from {@code values}.
     *
     * @param writer destination writer
     * @param values non-null primitive array
     */
    public static void writeDoubleArray(JsonWriter writer, double[] values) {
        Objects.requireNonNull(writer, "writer");
        Objects.requireNonNull(values, "values");
        JsonPrimitiveListWriterOps.writeDoubleArray(writer, values, values.length);
    }

    /**
     * Writes a complete JSON array of booleans directly from {@code values}' backing array.
     *
     * @param writer destination writer
     * @param values non-null primitive list
     */
    public static void writeBoolArray(JsonWriter writer, BooleanArrayList values) {
        Objects.requireNonNull(writer, "writer");
        Objects.requireNonNull(values, "values");
        JsonPrimitiveListWriterOps.writeBoolArray(writer, CollectSpi.rawArray(values), values.size());
    }

    /**
     * Writes a complete JSON array of booleans directly from {@code values}.
     *
     * @param writer destination writer
     * @param values non-null primitive array
     */
    public static void writeBoolArray(JsonWriter writer, boolean[] values) {
        Objects.requireNonNull(writer, "writer");
        Objects.requireNonNull(values, "values");
        JsonPrimitiveListWriterOps.writeBoolArray(writer, values, values.length);
    }

    // ---- Batch Primitive List Read SPI ----

    /**
     * Reads a JSON array of signed 32-bit integers into a newly allocated {@link IntArrayList}.
     * Callers must handle JSON {@code null} before invoking this method (matching
     * {@link JsonReader#beginArray()}).
     *
     * @param reader source reader positioned at {@code '['}
     * @return newly populated {@link IntArrayList}
     */
    public static IntArrayList readInt32List(JsonReader reader) {
        return readInt32List(reader, null);
    }

    /**
     * Reads a JSON array of signed 32-bit integers directly into {@code target} (allocating a
     * fresh {@link IntArrayList} when {@code target} is {@code null}) and returns the populated
     * list. Callers must handle JSON {@code null} before invoking this method.
     *
     * @param reader source reader positioned at {@code '['}
     * @param target optional destination list to append into (reused when non-null)
     * @return {@code target} if non-null, otherwise a newly allocated {@link IntArrayList}
     */
    public static IntArrayList readInt32List(JsonReader reader, IntArrayList target) {
        Objects.requireNonNull(reader, "reader");
        return JsonPrimitiveListReaderOps.readInt32List(reader, target);
    }

    /**
     * Reads a JSON array of unsigned 32-bit integers into a newly allocated {@link IntArrayList}.
     *
     * @param reader source reader positioned at {@code '['}
     * @return newly populated {@link IntArrayList}
     */
    public static IntArrayList readUInt32List(JsonReader reader) {
        return readUInt32List(reader, null);
    }

    /**
     * Reads a JSON array of unsigned 32-bit integers directly into {@code target} (allocating a
     * fresh {@link IntArrayList} when {@code target} is {@code null}).
     *
     * @param reader source reader positioned at {@code '['}
     * @param target optional destination list to append into
     * @return {@code target} if non-null, otherwise a newly allocated {@link IntArrayList}
     */
    public static IntArrayList readUInt32List(JsonReader reader, IntArrayList target) {
        Objects.requireNonNull(reader, "reader");
        return JsonPrimitiveListReaderOps.readUInt32List(reader, target);
    }

    /**
     * Reads a JSON array of signed 64-bit integers (quoted or unquoted) into a newly allocated
     * {@link LongArrayList}.
     *
     * @param reader source reader positioned at {@code '['}
     * @return newly populated {@link LongArrayList}
     */
    public static LongArrayList readInt64List(JsonReader reader) {
        return readInt64List(reader, null);
    }

    /**
     * Reads a JSON array of signed 64-bit integers (quoted or unquoted) directly into
     * {@code target} (allocating a fresh {@link LongArrayList} when {@code target} is {@code null}).
     *
     * @param reader source reader positioned at {@code '['}
     * @param target optional destination list to append into
     * @return {@code target} if non-null, otherwise a newly allocated {@link LongArrayList}
     */
    public static LongArrayList readInt64List(JsonReader reader, LongArrayList target) {
        Objects.requireNonNull(reader, "reader");
        return JsonPrimitiveListReaderOps.readInt64List(reader, target);
    }

    /**
     * Reads a JSON array of unsigned 64-bit integers (quoted or unquoted) into a newly allocated
     * {@link LongArrayList}.
     *
     * @param reader source reader positioned at {@code '['}
     * @return newly populated {@link LongArrayList}
     */
    public static LongArrayList readUInt64List(JsonReader reader) {
        return readUInt64List(reader, null);
    }

    /**
     * Reads a JSON array of unsigned 64-bit integers (quoted or unquoted) directly into
     * {@code target} (allocating a fresh {@link LongArrayList} when {@code target} is {@code null}).
     *
     * @param reader source reader positioned at {@code '['}
     * @param target optional destination list to append into
     * @return {@code target} if non-null, otherwise a newly allocated {@link LongArrayList}
     */
    public static LongArrayList readUInt64List(JsonReader reader, LongArrayList target) {
        Objects.requireNonNull(reader, "reader");
        return JsonPrimitiveListReaderOps.readUInt64List(reader, target);
    }

    /**
     * Reads a JSON array of 32-bit floats (numbers or quoted strings including {@code "NaN"},
     * {@code "Infinity"}, {@code "-Infinity"}) into a newly allocated {@link FloatArrayList}.
     *
     * @param reader source reader positioned at {@code '['}
     * @return newly populated {@link FloatArrayList}
     */
    public static FloatArrayList readFloatList(JsonReader reader) {
        return readFloatList(reader, null);
    }

    /**
     * Reads a JSON array of 32-bit floats directly into {@code target} (allocating a fresh
     * {@link FloatArrayList} when {@code target} is {@code null}).
     *
     * @param reader source reader positioned at {@code '['}
     * @param target optional destination list to append into
     * @return {@code target} if non-null, otherwise a newly allocated {@link FloatArrayList}
     */
    public static FloatArrayList readFloatList(JsonReader reader, FloatArrayList target) {
        Objects.requireNonNull(reader, "reader");
        return JsonPrimitiveListReaderOps.readFloatList(reader, target);
    }

    /**
     * Reads a JSON array of 64-bit doubles (numbers or quoted strings including {@code "NaN"},
     * {@code "Infinity"}, {@code "-Infinity"}) into a newly allocated {@link DoubleArrayList}.
     *
     * @param reader source reader positioned at {@code '['}
     * @return newly populated {@link DoubleArrayList}
     */
    public static DoubleArrayList readDoubleList(JsonReader reader) {
        return readDoubleList(reader, null);
    }

    /**
     * Reads a JSON array of 64-bit doubles directly into {@code target} (allocating a fresh
     * {@link DoubleArrayList} when {@code target} is {@code null}).
     *
     * @param reader source reader positioned at {@code '['}
     * @param target optional destination list to append into
     * @return {@code target} if non-null, otherwise a newly allocated {@link DoubleArrayList}
     */
    public static DoubleArrayList readDoubleList(JsonReader reader, DoubleArrayList target) {
        Objects.requireNonNull(reader, "reader");
        return JsonPrimitiveListReaderOps.readDoubleList(reader, target);
    }

    /**
     * Reads a JSON array of strict booleans into a newly allocated {@link BooleanArrayList}.
     *
     * @param reader source reader positioned at {@code '['}
     * @return newly populated {@link BooleanArrayList}
     */
    public static BooleanArrayList readBoolList(JsonReader reader) {
        return readBoolList(reader, null);
    }

    /**
     * Reads a JSON array of strict booleans directly into {@code target} (allocating a fresh
     * {@link BooleanArrayList} when {@code target} is {@code null}).
     *
     * @param reader source reader positioned at {@code '['}
     * @param target optional destination list to append into
     * @return {@code target} if non-null, otherwise a newly allocated {@link BooleanArrayList}
     */
    public static BooleanArrayList readBoolList(JsonReader reader, BooleanArrayList target) {
        Objects.requireNonNull(reader, "reader");
        return JsonPrimitiveListReaderOps.readBoolList(reader, target);
    }
}

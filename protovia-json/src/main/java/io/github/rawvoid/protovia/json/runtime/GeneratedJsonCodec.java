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

package io.github.rawvoid.protovia.json.runtime;

import io.github.rawvoid.protovia.json.JsonCodec;
import io.github.rawvoid.protovia.json.io.JsonReader;

/**
 * Base class for compile-time generated JSON codecs that participate in bounded initial buffer
 * size estimation during top-level serialization.
 *
 * @param <T> entity type this codec reads and writes
 * @implNote Generated-code SPI; not a stable user API. Generated codecs and {@code protovia-json}
 *     must come from matching versions. Hand-written codecs should extend {@link JsonCodec}
 *     directly.
 * @author Rawvoid
 */
public abstract class GeneratedJsonCodec<T> extends JsonCodec<T> {

    /**
     * Constructs a generated codec using {@link io.github.rawvoid.protovia.json.JsonOptions#DEFAULT}.
     */
    protected GeneratedJsonCodec() {
    }

    /**
     * Returns an initial UTF-8 buffer capacity hint for encoding {@code value} at nesting
     * {@code depth}.
     *
     * <p>The default implementation returns {@code 256}. Compile-time generated codecs override
     * this method with a bounded estimate based on field lengths, collection sizes, and nested
     * messages.
     *
     * @implNote Generated-code SPI; not a stable user API.
     * @param value message to encode; must not be {@code null}
     * @param depth current nesting depth ({@code 0} at top level)
     * @return estimated encoded UTF-8 byte length (hint only; need not be exact)
     */
    public int estimateJsonSize(T value, int depth) {
        return 256;
    }

    /**
     * Returns an initial character-buffer capacity hint for encoding {@code value} as a
     * {@link String} at nesting {@code depth}.
     *
     * <p>A non-negative return value represents an estimated pure-Latin-1 character length. A
     * negative return value {@code ~est} indicates that at least one non-Latin-1 ({@code > 0xFF})
     * character was observed and {@code est} ({@code >= 0}) is the estimated UTF-16 character
     * length.
     *
     * <p>The default implementation delegates to {@link #estimateJsonSize(Object, int)} clamped to
     * non-negative values so subclasses overriding only {@code estimateJsonSize} remain compatible.
     * Compile-time generated codecs override this method to compute character-based estimates and
     * propagate non-Latin-1 signals across nested messages.
     *
     * @implNote Generated-code SPI; not a stable user API.
     * @param value message to encode; must not be {@code null}
     * @param depth current nesting depth ({@code 0} at top level)
     * @return non-negative Latin-1 character hint, or bitwise-inverted {@code ~est} ({@code < 0})
     *     when non-Latin-1 characters are expected
     */
    public int estimateJsonCharSize(T value, int depth) {
        return Math.max(0, estimateJsonSize(value, depth));
    }

    /**
     * Reads a message from a UTF-8 {@code byte[]}-backed {@link JsonReader}.
     *
     * <p>The default implementation delegates to {@link #readFrom(JsonReader)}. Compile-time
     * generated codecs override this method with a UTF-8-specialized read path so HotSpot C2
     * compiles UTF-8 and {@link String} deserialization independently without mixed-mode
     * dispatcher bloat.
     *
     * @implNote Generated-code SPI; not a stable user API. Callers must ensure
     *     {@link io.github.rawvoid.protovia.json.io.JsonSpi#isUtf8(JsonReader)} is {@code true}.
     * @param reader UTF-8-backed source reader positioned at a JSON object value
     * @return decoded message instance
     */
    public T readFromUtf8(JsonReader reader) {
        return readFrom(reader);
    }

    /**
     * Reads a message from a {@link String}-backed {@link JsonReader}.
     *
     * <p>The default implementation delegates to {@link #readFrom(JsonReader)}. Compile-time
     * generated codecs override this method with a {@link String}-specialized read path so
     * HotSpot C2 compiles UTF-8 and {@link String} deserialization independently without
     * mixed-mode dispatcher bloat.
     *
     * @implNote Generated-code SPI; not a stable user API. Callers must ensure
     *     {@link io.github.rawvoid.protovia.json.io.JsonSpi#isUtf8(JsonReader)} is {@code false}.
     * @param reader {@link String}-backed source reader positioned at a JSON object value
     * @return decoded message instance
     */
    public T readFromStr(JsonReader reader) {
        return readFrom(reader);
    }
}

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

package io.github.rawvoid.protovia.json;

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
     * Constructs a generated codec using {@link JsonOptions#DEFAULT}.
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
     * @param value message to encode; must not be {@code null}
     * @param depth current nesting depth ({@code 0} at top level)
     * @return estimated encoded UTF-8 byte length (hint only; need not be exact)
     */
    protected int estimateJsonSize(T value, int depth) {
        return 256;
    }

    /**
     * Delegates to {@link #estimateJsonSize(Object, int)} when {@code codec} (or its unwrapped
     * delegate) is a {@link GeneratedJsonCodec}, or returns {@code 256} otherwise.
     *
     * @param codec target message codec
     * @param value non-null message instance
     * @param depth current nesting depth
     * @param <U>   message type
     * @return estimated encoded UTF-8 byte length
     */
    protected static <U> int estimateNestedJsonSize(JsonCodec<U> codec, U value, int depth) {
        JsonCodec<U> raw = codec instanceof ConfiguredJsonCodec<U> c ? c.delegate() : codec;
        return raw instanceof GeneratedJsonCodec<U> gen ? gen.estimateJsonSize(value, depth) : 256;
    }
}

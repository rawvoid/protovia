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
}

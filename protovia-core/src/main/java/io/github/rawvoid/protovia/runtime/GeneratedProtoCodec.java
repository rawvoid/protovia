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

package io.github.rawvoid.protovia.runtime;

import io.github.rawvoid.protovia.ProtoCodec;
import io.github.rawvoid.protovia.wire.SizeCache;

/**
 * Base class for compile-time generated codecs that participate in pre-order {@link SizeCache}
 * sizing during top-level serialization.
 *
 * @param <T> entity type this codec reads and writes
 * @implNote Generated-code SPI; not a stable user API. Generated codecs and {@code protovia-core}
 *     must come from matching versions. Hand-written codecs should extend {@link ProtoCodec} directly.
 * @author Rawvoid
 */
public abstract class GeneratedProtoCodec<T> extends ProtoCodec<T> {

    /**
     * Constructs a generated codec enforcing {@link io.github.rawvoid.protovia.ProtoLimits#DEFAULT}.
     */
    protected GeneratedProtoCodec() {
    }

    /**
     * Whether top-level serialization should allocate a {@link SizeCache} when encoding this type.
     * Generated codecs for structured messages (nested messages, maps, packed repeated fields, or
     * non-empty-message oneofs) override this method to return {@code true}.
     *
     * @implNote Generated-code SPI; not a stable user API.
     * @return {@code true} if top-level encoding should allocate a {@link SizeCache}
     */
    public boolean needsSizeCache() {
        return false;
    }

    /**
     * Computes the serialized size and records nested / packed / map-entry lengths in {@code cache}.
     * Flat generated codecs inherit this delegation to {@link #computeSize(Object)}.
     *
     * @implNote Generated-code SPI; not a stable user API.
     * @param value message to measure
     * @param cache pre-order size table filled by generated codecs
     * @return encoded size in bytes
     */
    public int computeSize(T value, SizeCache cache) {
        return computeSize(value);
    }
}

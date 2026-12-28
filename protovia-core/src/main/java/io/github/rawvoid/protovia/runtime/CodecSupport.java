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

import java.lang.invoke.MethodHandles;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runtime SPI bridge exposing internal {@link ProtoCodec} helpers across modules without
 * polluting the public API of {@link ProtoCodec}.
 *
 * @implNote Internal runtime SPI; not a stable user API. Generated codecs and runtime modules
 *     must come from matching versions.
 * @author Rawvoid
 */
public final class CodecSupport {

    private static final AtomicReference<Access> BOOTSTRAP = new AtomicReference<>();

    private CodecSupport() {
    }

    /**
     * One-time bootstrap hook implemented solely by {@link ProtoCodec}'s static initializer.
     *
     * @implNote Internal bootstrap hook; external callers cannot replace the registered accessor.
     */
    public interface Access {
        <T> ProtoCodec<T> unwrap(ProtoCodec<T> codec);
    }

    /**
     * Registers the {@link ProtoCodec} accessor once. Calling this externally before or after
     * {@link ProtoCodec} initialization always fails with {@link IllegalStateException}.
     *
     * @param impl accessor implementation
     * @implNote Internal bootstrap hook; called solely from {@link ProtoCodec}'s static initializer.
     */
    public static void register(Access impl) {
        Objects.requireNonNull(impl, "impl");
        ensureProtoCodecInitialized();
        if (!BOOTSTRAP.compareAndSet(null, impl)) {
            throw new IllegalStateException("CodecSupport already initialized");
        }
    }

    /**
     * Unwraps a {@link ProtoCodec#withLimits(io.github.rawvoid.protovia.ProtoLimits)} view back
     * to its underlying root codec.
     *
     * @param codec codec to unwrap
     * @param <T>   entity type
     * @return underlying root codec
     */
    public static <T> ProtoCodec<T> unwrap(ProtoCodec<T> codec) {
        Objects.requireNonNull(codec, "codec");
        return Holder.ACCESS.unwrap(codec);
    }

    private static void ensureProtoCodecInitialized() {
        try {
            MethodHandles.lookup().ensureInitialized(ProtoCodec.class);
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
    }

    private static final class Holder {
        static final Access ACCESS = init();

        private static Access init() {
            ensureProtoCodecInitialized();
            Access access = BOOTSTRAP.get();
            if (access == null) {
                throw new IllegalStateException("CodecSupport not initialized");
            }
            return access;
        }
    }
}

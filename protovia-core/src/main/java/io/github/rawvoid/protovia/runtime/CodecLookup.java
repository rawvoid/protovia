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

import io.github.rawvoid.protovia.ProtoAny;
import io.github.rawvoid.protovia.ProtoCodec;
import io.github.rawvoid.protovia.wkt.AnyCodec;
import io.github.rawvoid.protovia.wkt.BoolValue;
import io.github.rawvoid.protovia.wkt.BytesValue;
import io.github.rawvoid.protovia.wkt.DoubleValue;
import io.github.rawvoid.protovia.wkt.DurationCodec;
import io.github.rawvoid.protovia.wkt.FloatValue;
import io.github.rawvoid.protovia.wkt.Int32Value;
import io.github.rawvoid.protovia.wkt.Int64Value;
import io.github.rawvoid.protovia.wkt.StringValue;
import io.github.rawvoid.protovia.wkt.TimestampCodec;
import io.github.rawvoid.protovia.wkt.UInt32Value;
import io.github.rawvoid.protovia.wkt.UInt64Value;
import io.github.rawvoid.protovia.wkt.WrapperCodecs;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * Resolves a {@link ProtoCodec} from built-in well-known types, compile-time generated
 * {@code <TypeName>ProtoCodec.INSTANCE} classes in the same package, or optional custom fallback
 * codecs registered via {@link #register(Class, ProtoCodec)} for unannotated third-party types.
 *
 * <p>Built-in and generated codecs are cached per-class via {@link ClassValue} so dynamically
 * loaded classes can be unloaded cleanly, and cannot be overridden by {@link #register}.
 *
 * @implNote Runtime SPI supporting {@code Protovia}; prefer
 *     {@code Protovia.codec/register/unregister} in application code.
 * @author Rawvoid
 */
public final class CodecLookup {

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static final CodecLookupSupport<ProtoCodec<?>> SUPPORT = new CodecLookupSupport<>(
        (Class<ProtoCodec<?>>) (Class) ProtoCodec.class,
        "ProtoCodec",
        "Protovia.register",
        ProtoCodec::type,
        Map.ofEntries(
            Map.entry(Instant.class, TimestampCodec.INSTANCE),
            Map.entry(Duration.class, DurationCodec.INSTANCE),
            Map.entry(ProtoAny.class, AnyCodec.INSTANCE),
            Map.entry(DoubleValue.class, WrapperCodecs.DOUBLE),
            Map.entry(FloatValue.class, WrapperCodecs.FLOAT),
            Map.entry(Int64Value.class, WrapperCodecs.INT64),
            Map.entry(UInt64Value.class, WrapperCodecs.UINT64),
            Map.entry(Int32Value.class, WrapperCodecs.INT32),
            Map.entry(UInt32Value.class, WrapperCodecs.UINT32),
            Map.entry(BoolValue.class, WrapperCodecs.BOOL),
            Map.entry(StringValue.class, WrapperCodecs.STRING),
            Map.entry(BytesValue.class, WrapperCodecs.BYTES)));

    private CodecLookup() {
    }

    /**
     * @param type entity class
     * @param <T>  entity type
     * @return built-in, generated, or registered fallback codec
     */
    @SuppressWarnings("unchecked")
    public static <T> ProtoCodec<T> get(Class<T> type) {
        return (ProtoCodec<T>) SUPPORT.get(type);
    }

    /**
     * Registers a fallback codec for an unannotated third-party {@code type}.
     * Refuses to override any built-in well-known or compile-time generated codec so top-level
     * lookup and statically dispatched nested codec calls stay consistent.
     *
     * @param type  entity class
     * @param codec codec to register
     * @param <T>   entity type
     * @throws IllegalArgumentException if {@code codec.type()} does not match {@code type}, or if
     *                                  {@code type} already has a built-in or generated codec
     */
    public static <T> void register(Class<T> type, ProtoCodec<T> codec) {
        SUPPORT.register(type, codec);
    }

    /**
     * Removes a custom fallback codec registered for {@code type}.
     *
     * @param type entity class
     * @return {@code true} if a custom codec was present and removed
     */
    public static boolean unregister(Class<?> type) {
        return SUPPORT.unregister(type);
    }

    /**
     * Drops custom fallback registrations while keeping built-in and generated codecs intact.
     *
     * @implNote Intended for test cleanup and lifecycle teardown.
     */
    public static void clear() {
        SUPPORT.clear();
    }
}

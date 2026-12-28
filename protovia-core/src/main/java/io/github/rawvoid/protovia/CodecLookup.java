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

package io.github.rawvoid.protovia;

import io.github.rawvoid.protovia.internal.CodecLookupSupport;
import io.github.rawvoid.protovia.wkt.AnyProtoCodec;
import io.github.rawvoid.protovia.wkt.BoolValue;
import io.github.rawvoid.protovia.wkt.BytesValue;
import io.github.rawvoid.protovia.wkt.DoubleValue;
import io.github.rawvoid.protovia.wkt.DurationProtoCodec;
import io.github.rawvoid.protovia.wkt.FloatValue;
import io.github.rawvoid.protovia.wkt.Int32Value;
import io.github.rawvoid.protovia.wkt.Int64Value;
import io.github.rawvoid.protovia.wkt.StringValue;
import io.github.rawvoid.protovia.wkt.TimestampProtoCodec;
import io.github.rawvoid.protovia.wkt.UInt32Value;
import io.github.rawvoid.protovia.wkt.UInt64Value;
import io.github.rawvoid.protovia.wkt.WrapperProtoCodecs;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * Package-private resolver backing {@link Protovia}. Resolves a {@link ProtoCodec} from built-in
 * well-known types, compile-time generated {@code <TypeName>ProtoCodec.INSTANCE} classes in the
 * same package, or optional custom fallback codecs registered via {@link #register(Class, ProtoCodec)}.
 *
 * @author Rawvoid
 */
final class CodecLookup {

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static final CodecLookupSupport<ProtoCodec<?>> SUPPORT = new CodecLookupSupport<>(
        (Class<ProtoCodec<?>>) (Class) ProtoCodec.class,
        "ProtoCodec",
        "Protovia.register",
        ProtoCodec::type,
        Map.ofEntries(
            Map.entry(Instant.class, TimestampProtoCodec.INSTANCE),
            Map.entry(Duration.class, DurationProtoCodec.INSTANCE),
            Map.entry(ProtoAny.class, AnyProtoCodec.INSTANCE),
            Map.entry(DoubleValue.class, WrapperProtoCodecs.DOUBLE),
            Map.entry(FloatValue.class, WrapperProtoCodecs.FLOAT),
            Map.entry(Int64Value.class, WrapperProtoCodecs.INT64),
            Map.entry(UInt64Value.class, WrapperProtoCodecs.UINT64),
            Map.entry(Int32Value.class, WrapperProtoCodecs.INT32),
            Map.entry(UInt32Value.class, WrapperProtoCodecs.UINT32),
            Map.entry(BoolValue.class, WrapperProtoCodecs.BOOL),
            Map.entry(StringValue.class, WrapperProtoCodecs.STRING),
            Map.entry(BytesValue.class, WrapperProtoCodecs.BYTES)));

    private CodecLookup() {
    }

    @SuppressWarnings("unchecked")
    static <T> ProtoCodec<T> get(Class<T> type) {
        return (ProtoCodec<T>) SUPPORT.get(type);
    }

    static <T> void register(Class<T> type, ProtoCodec<T> codec) {
        SUPPORT.register(type, codec);
    }

    static boolean unregister(Class<?> type) {
        return SUPPORT.unregister(type);
    }

    static void clear() {
        SUPPORT.clear();
    }
}

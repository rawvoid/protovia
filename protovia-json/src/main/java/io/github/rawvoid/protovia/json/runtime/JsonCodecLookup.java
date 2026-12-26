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

import io.github.rawvoid.protovia.ProtoAny;
import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.json.JsonCodec;
import io.github.rawvoid.protovia.json.wkt.AnyJsonCodec;
import io.github.rawvoid.protovia.json.wkt.DurationJsonCodec;
import io.github.rawvoid.protovia.json.wkt.TimestampJsonCodec;
import io.github.rawvoid.protovia.json.wkt.WrapperJsonCodecs;
import io.github.rawvoid.protovia.wkt.BoolValue;
import io.github.rawvoid.protovia.wkt.BytesValue;
import io.github.rawvoid.protovia.wkt.DoubleValue;
import io.github.rawvoid.protovia.wkt.FloatValue;
import io.github.rawvoid.protovia.wkt.Int32Value;
import io.github.rawvoid.protovia.wkt.Int64Value;
import io.github.rawvoid.protovia.wkt.StringValue;
import io.github.rawvoid.protovia.wkt.UInt32Value;
import io.github.rawvoid.protovia.wkt.UInt64Value;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolves a {@link JsonCodec} from built-in well-known types, compile-time generated
 * {@code <TypeName>JsonCodec.INSTANCE} classes in the same package, or optional custom fallback
 * codecs registered via {@link #register(Class, JsonCodec)} for unannotated third-party types.
 *
 * <p>Built-in and generated codecs are cached per-class via {@link ClassValue} so dynamically
 * loaded classes can be unloaded cleanly, and cannot be overridden by {@link #register}.
 *
 * @implNote Runtime SPI supporting {@code ProtoviaJson}; prefer {@code ProtoviaJson.codec/register/unregister}
 *     in application code.
 * @author Rawvoid
 */
public final class JsonCodecLookup {

    private static final Object NONE = new Object();

    private static final Map<Class<?>, JsonCodec<?>> BUILTINS = Map.ofEntries(
        Map.entry(Instant.class, TimestampJsonCodec.INSTANCE),
        Map.entry(Duration.class, DurationJsonCodec.INSTANCE),
        Map.entry(ProtoAny.class, AnyJsonCodec.INSTANCE),
        Map.entry(DoubleValue.class, WrapperJsonCodecs.DOUBLE),
        Map.entry(FloatValue.class, WrapperJsonCodecs.FLOAT),
        Map.entry(Int64Value.class, WrapperJsonCodecs.INT64),
        Map.entry(UInt64Value.class, WrapperJsonCodecs.UINT64),
        Map.entry(Int32Value.class, WrapperJsonCodecs.INT32),
        Map.entry(UInt32Value.class, WrapperJsonCodecs.UINT32),
        Map.entry(BoolValue.class, WrapperJsonCodecs.BOOL),
        Map.entry(StringValue.class, WrapperJsonCodecs.STRING),
        Map.entry(BytesValue.class, WrapperJsonCodecs.BYTES)
    );

    private static final ClassValue<Object> GENERATED = new ClassValue<>() {
        @Override
        protected Object computeValue(Class<?> type) {
            JsonCodec<?> builtin = BUILTINS.get(type);
            return builtin != null ? builtin : loadGenerated(type);
        }
    };

    private static final ConcurrentHashMap<Class<?>, JsonCodec<?>> CUSTOM = new ConcurrentHashMap<>();

    private JsonCodecLookup() {
    }

    /**
     * @param type entity class
     * @param <T>  entity type
     * @return built-in, generated, or registered fallback codec
     */
    @SuppressWarnings("unchecked")
    public static <T> JsonCodec<T> get(Class<T> type) {
        Objects.requireNonNull(type, "type");
        Object resolved = GENERATED.get(type);
        if (resolved != NONE) {
            return (JsonCodec<T>) resolved;
        }
        JsonCodec<?> custom = CUSTOM.get(type);
        if (custom != null) {
            return (JsonCodec<T>) custom;
        }
        throw ProtoException.codecNotFound(
            "No JsonCodec for " + type.getName()
                + ". Annotate the type with @ProtoMessage and enable protovia-processor,"
                + " or register a custom codec via ProtoviaJson.register.");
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
    public static <T> void register(Class<T> type, JsonCodec<T> codec) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(codec, "codec");
        Class<?> codecType = Objects.requireNonNull(codec.type(), "codec.type()");
        if (!type.equals(codecType)) {
            throw new IllegalArgumentException(
                "codec for " + codecType.getName() + " cannot be registered for " + type.getName());
        }
        if (GENERATED.get(type) != NONE) {
            throw new IllegalArgumentException(
                "Cannot override built-in or generated codec for " + type.getName());
        }
        CUSTOM.put(type, codec);
    }

    /**
     * Removes a custom fallback codec registered for {@code type}.
     *
     * @param type entity class
     * @return {@code true} if a custom codec was present and removed
     */
    public static boolean unregister(Class<?> type) {
        Objects.requireNonNull(type, "type");
        return CUSTOM.remove(type) != null;
    }

    /**
     * Drops custom fallback registrations while keeping built-in and generated codecs intact.
     *
     * @implNote Intended for test cleanup and lifecycle teardown.
     */
    public static void clear() {
        CUSTOM.clear();
    }

    private static Object loadGenerated(Class<?> type) {
        String codecName = type.getName() + "JsonCodec";
        try {
            Class<?> codecClass = Class.forName(codecName, true, type.getClassLoader());
            Field instance = codecClass.getField("INSTANCE");
            if (!Modifier.isStatic(instance.getModifiers())) {
                throw ProtoException.codecNotFound(codecName + ".INSTANCE must be static");
            }
            Object value = instance.get(null);
            if (!(value instanceof JsonCodec<?> codec)) {
                throw ProtoException.codecNotFound(codecName + ".INSTANCE is not a JsonCodec");
            }
            Class<?> codecType = codec.type();
            if (!type.equals(codecType)) {
                throw ProtoException.codecNotFound(
                    codecName + ".INSTANCE handles " + (codecType == null ? "null" : codecType.getName())
                        + ", expected " + type.getName());
            }
            return codec;
        } catch (ClassNotFoundException e) {
            return NONE;
        } catch (ReflectiveOperationException e) {
            throw ProtoException.codecNotFound("Failed to load " + codecName, e);
        }
    }
}

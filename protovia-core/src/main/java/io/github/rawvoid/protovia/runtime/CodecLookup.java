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
import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.codec.ProtoCodec;
import io.github.rawvoid.protovia.wkt.*;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolves a {@link ProtoCodec} from built-in well-known types, compile-time generated
 * {@code <TypeName>ProtoCodec.INSTANCE} classes in the same package, or optional custom fallback
 * codecs registered via {@link #register(Class, ProtoCodec)} for unannotated third-party types.
 *
 * <p>Built-in and generated codecs are cached per-class via {@link ClassValue} so dynamically
 * loaded classes can be unloaded cleanly, and cannot be overridden by {@link #register}.
 *
 * @implNote Runtime SPI supporting {@code Protovia}; prefer {@code Protovia.codec/register/unregister}
 *     in application code.
 * @author Rawvoid
 */
public final class CodecLookup {

    private static final Object NONE = new Object();

    private static final Map<Class<?>, ProtoCodec<?>> BUILTINS = Map.ofEntries(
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
        Map.entry(BytesValue.class, WrapperCodecs.BYTES)
    );

    private static final ClassValue<Object> GENERATED = new ClassValue<>() {
        @Override
        protected Object computeValue(Class<?> type) {
            ProtoCodec<?> builtin = BUILTINS.get(type);
            return builtin != null ? builtin : loadGenerated(type);
        }
    };

    private static final ConcurrentHashMap<Class<?>, ProtoCodec<?>> CUSTOM = new ConcurrentHashMap<>();

    private CodecLookup() {
    }

    /**
     * @param type entity class
     * @return built-in, generated, or registered fallback codec
     */
    @SuppressWarnings("unchecked")
    public static <T> ProtoCodec<T> get(Class<T> type) {
        Objects.requireNonNull(type, "type");
        Object resolved = GENERATED.get(type);
        if (resolved != NONE) {
            return (ProtoCodec<T>) resolved;
        }
        ProtoCodec<?> custom = CUSTOM.get(type);
        if (custom != null) {
            return (ProtoCodec<T>) custom;
        }
        throw ProtoException.codecNotFound(
            "No ProtoCodec for " + type.getName()
                + ". Annotate the type with @ProtoMessage and enable protovia-processor,"
                + " or register a custom codec via Protovia.register.");
    }

    /**
     * Registers a fallback codec for an unannotated third-party {@code type}.
     * Refuses to override any built-in well-known or compile-time generated codec so top-level
     * lookup and statically dispatched nested codec calls stay consistent.
     *
     * @param type  entity class
     * @param codec codec to register
     * @throws IllegalArgumentException if {@code codec.type()} does not match {@code type}, or if
     *                                  {@code type} already has a built-in or generated codec
     */
    public static <T> void register(Class<T> type, ProtoCodec<T> codec) {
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
        String codecName = type.getName() + "ProtoCodec";
        try {
            Class<?> codecClass = Class.forName(codecName, true, type.getClassLoader());
            Field instance = codecClass.getField("INSTANCE");
            if (!Modifier.isStatic(instance.getModifiers())) {
                throw ProtoException.codecNotFound(codecName + ".INSTANCE must be static");
            }
            Object value = instance.get(null);
            if (!(value instanceof ProtoCodec<?> codec)) {
                throw ProtoException.codecNotFound(codecName + ".INSTANCE is not a ProtoCodec");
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

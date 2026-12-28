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

package io.github.rawvoid.protovia.internal;

import io.github.rawvoid.protovia.ProtoException;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Shared codec resolution engine backing {@code io.github.rawvoid.protovia.CodecLookup} and
 * {@code io.github.rawvoid.protovia.json.JsonCodecLookup}.
 *
 * <p>Resolves codecs from built-in well-known entries, compile-time generated
 * {@code <TypeName><Suffix>.INSTANCE} classes cached per class via {@link ClassValue}, or optional
 * custom fallback codecs registered via {@link #register(Class, Object)}.
 *
 * @param <C> codec base type (for example {@code ProtoCodec<?>} or {@code JsonCodec<?>})
 * @implNote Internal cross-module runtime support; not a stable user API. Prefer {@code Protovia} /
 *     {@code ProtoviaJson} in application code.
 * @author Rawvoid
 */
public final class CodecLookupSupport<C> {

    private static final Object NONE = new Object();

    private final Class<C> codecBaseType;
    private final String codecTypeName;
    private final String codecSuffix;
    private final String registerHint;
    private final Function<C, Class<?>> typeExtractor;
    private final Map<Class<?>, C> builtins;
    private final ClassValue<Object> generated;
    private final ConcurrentHashMap<Class<?>, C> custom = new ConcurrentHashMap<>();

    /**
     * Creates a new codec lookup instance.
     *
     * @param codecBaseType codec base class (e.g. {@code ProtoCodec.class})
     * @param codecSuffix   generated class name suffix (e.g. {@code "ProtoCodec"})
     * @param registerHint  user-facing registration method hint for error messages
     * @param typeExtractor extracts the handled Java class from a codec instance
     * @param builtins      immutable map of built-in well-known codecs
     */
    public CodecLookupSupport(
        Class<C> codecBaseType,
        String codecSuffix,
        String registerHint,
        Function<C, Class<?>> typeExtractor,
        Map<Class<?>, C> builtins) {
        this.codecBaseType = Objects.requireNonNull(codecBaseType, "codecBaseType");
        this.codecTypeName = codecBaseType.getSimpleName();
        this.codecSuffix = Objects.requireNonNull(codecSuffix, "codecSuffix");
        this.registerHint = Objects.requireNonNull(registerHint, "registerHint");
        this.typeExtractor = Objects.requireNonNull(typeExtractor, "typeExtractor");
        this.builtins = Map.copyOf(Objects.requireNonNull(builtins, "builtins"));
        this.generated = new ClassValue<>() {
            @Override
            protected Object computeValue(Class<?> type) {
                C builtin = CodecLookupSupport.this.builtins.get(type);
                return builtin != null ? builtin : loadGenerated(type);
            }
        };
    }

    /**
     * Resolves a built-in, generated, or registered fallback codec for {@code type}.
     *
     * @param type entity class
     * @return resolved codec
     */
    @SuppressWarnings("unchecked")
    public C get(Class<?> type) {
        Objects.requireNonNull(type, "type");
        Object resolved = generated.get(type);
        if (resolved != NONE) {
            return (C) resolved;
        }
        return getSlow(type);
    }

    private C getSlow(Class<?> type) {
        C fallback = custom.get(type);
        if (fallback != null) {
            return fallback;
        }
        throw ProtoException.codecNotFound(
            "No " + codecTypeName + " for " + type.getName()
                + ". Annotate the type with @ProtoMessage and enable protovia-processor,"
                + " or register a custom codec via " + registerHint + ".");
    }

    /**
     * Registers a fallback codec for an unannotated third-party {@code type}.
     *
     * @param type  entity class
     * @param codec codec to register
     * @throws IllegalArgumentException if {@code codec.type()} does not match {@code type}, or if
     *                                  {@code type} already has a built-in or generated codec
     */
    public void register(Class<?> type, C codec) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(codec, "codec");
        Class<?> codecType = Objects.requireNonNull(typeExtractor.apply(codec), "codec.type()");
        if (!type.equals(codecType)) {
            throw new IllegalArgumentException(
                "codec for " + codecType.getName() + " cannot be registered for " + type.getName());
        }
        if (generated.get(type) != NONE) {
            throw new IllegalArgumentException(
                "Cannot override built-in or generated codec for " + type.getName());
        }
        custom.put(type, codec);
    }

    /**
     * Removes a custom fallback codec registered for {@code type}.
     *
     * @param type entity class
     * @return {@code true} if a custom codec was present and removed
     */
    public boolean unregister(Class<?> type) {
        Objects.requireNonNull(type, "type");
        return custom.remove(type) != null;
    }

    /**
     * Drops custom fallback registrations while keeping built-in and generated codecs intact.
     */
    public void clear() {
        custom.clear();
    }

    private Object loadGenerated(Class<?> type) {
        String codecName = type.getName() + codecSuffix;
        try {
            Class<?> codecClass = Class.forName(codecName, true, type.getClassLoader());
            Field instance = codecClass.getField("INSTANCE");
            if (!Modifier.isStatic(instance.getModifiers())) {
                throw ProtoException.codecNotFound(codecName + ".INSTANCE must be static");
            }
            Object value = instance.get(null);
            if (!codecBaseType.isInstance(value)) {
                throw ProtoException.codecNotFound(codecName + ".INSTANCE is not a " + codecTypeName);
            }
            C codec = codecBaseType.cast(value);
            Class<?> codecType = typeExtractor.apply(codec);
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

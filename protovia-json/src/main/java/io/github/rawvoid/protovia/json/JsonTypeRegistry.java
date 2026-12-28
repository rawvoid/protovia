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

import io.github.rawvoid.protovia.ProtoCodec;
import io.github.rawvoid.protovia.ProtoLimits;
import io.github.rawvoid.protovia.Protovia;
import io.github.rawvoid.protovia.json.wkt.AnyJsonCodec;
import io.github.rawvoid.protovia.json.wkt.DurationJsonCodec;
import io.github.rawvoid.protovia.json.wkt.TimestampJsonCodec;
import io.github.rawvoid.protovia.json.wkt.WrapperJsonCodecs;
import io.github.rawvoid.protovia.wkt.AnyProtoCodec;
import io.github.rawvoid.protovia.wkt.DurationProtoCodec;
import io.github.rawvoid.protovia.wkt.TimestampProtoCodec;
import io.github.rawvoid.protovia.wkt.WrapperProtoCodecs;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable, thread-safe registry mapping protobuf full names ({@code package.Message}) to
 * paired {@link ProtoCodec} and {@link JsonCodec} instances for {@code google.protobuf.Any}
 * JSON serialization and deserialization.
 *
 * <p>All 12 built-in well-known types ({@code Timestamp}, {@code Duration}, {@code Any}, and the
 * 9 wrapper types) are always available and cannot be overridden by name or Java class.
 *
 * @author Rawvoid
 */
public final class JsonTypeRegistry {

    /** Empty registry containing only the built-in well-known types. */
    public static final JsonTypeRegistry EMPTY = new JsonTypeRegistry(Map.of());

    private final Map<String, Entry<?>> entries;

    private JsonTypeRegistry(Map<String, Entry<?>> entries) {
        this.entries = entries;
    }

    /**
     * @return a new builder for constructing a {@link JsonTypeRegistry}
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * @return a new builder initialized with this registry's custom entries
     */
    public Builder toBuilder() {
        return new Builder(entries);
    }

    /**
     * Looks up a registered binary/JSON codec pair by protobuf full name.
     * Built-in well-known types are checked first, followed by custom entries.
     *
     * @param protoFullName protobuf full name ({@code package.Message})
     * @return matching entry, or {@code null} if not registered
     */
    public Entry<?> find(String protoFullName) {
        Objects.requireNonNull(protoFullName, "protoFullName");
        Entry<?> builtin = Builtins.BY_NAME.get(protoFullName);
        if (builtin != null) {
            return builtin;
        }
        return entries.get(protoFullName);
    }

    /**
     * @param protoFullName protobuf full name ({@code package.Message})
     * @return {@code true} if {@code protoFullName} is built-in or registered in this registry
     */
    public boolean contains(String protoFullName) {
        return find(protoFullName) != null;
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof JsonTypeRegistry other && entries.equals(other.entries);
    }

    @Override
    public int hashCode() {
        return entries.hashCode();
    }

    @Override
    public String toString() {
        return "JsonTypeRegistry{customTypes=" + entries.keySet() + "}";
    }

    /**
     * Paired binary and JSON codecs for a single message type.
     *
     * @param <T>        entity type handled by both codecs
     * @param protoCodec binary codec for {@code T}
     * @param jsonCodec  JSON codec for {@code T}
     */
    public record Entry<T>(ProtoCodec<T> protoCodec, JsonCodec<T> jsonCodec) {

        /**
         * Validates that both codecs are non-null.
         *
         * @param protoCodec binary codec for {@code T}
         * @param jsonCodec  JSON codec for {@code T}
         */
        public Entry {
            Objects.requireNonNull(protoCodec, "protoCodec");
            Objects.requireNonNull(jsonCodec, "jsonCodec");
        }
    }

    /**
     * Mutable builder for {@link JsonTypeRegistry}.
     */
    public static final class Builder {

        private final Map<String, Entry<?>> entries = new HashMap<>();

        private Builder() {
        }

        private Builder(Map<String, Entry<?>> existing) {
            this.entries.putAll(existing);
        }

        /**
         * Registers a paired binary and JSON codec for a message type. Configured codec views
         * created via {@link ProtoCodec#withLimits(io.github.rawvoid.protovia.ProtoLimits)} or
         * {@link JsonCodec#withOptions(JsonOptions)} are unwrapped to their underlying root codecs;
         * active {@link JsonOptions} and safety limits are applied dynamically during
         * {@code google.protobuf.Any} encoding and decoding.
         *
         * @param protoCodec binary codec for {@code T}
         * @param jsonCodec  JSON codec for {@code T}
         * @param <T>        entity type
         * @return this builder
         * @throws IllegalArgumentException if codec types or protobuf full names are blank or
         *                                  mismatched, if the entry attempts to override a built-in
         *                                  type, or if a conflicting registration already exists
         */
        public <T> Builder add(ProtoCodec<T> protoCodec, JsonCodec<T> jsonCodec) {
            Objects.requireNonNull(protoCodec, "protoCodec");
            Objects.requireNonNull(jsonCodec, "jsonCodec");
            ProtoCodec<T> rootProto = protoCodec.withLimits(ProtoLimits.DEFAULT);
            JsonCodec<T> rootJson = jsonCodec.withOptions(JsonOptions.DEFAULT);

            Class<?> protoType = Objects.requireNonNull(rootProto.type(), "protoCodec.type()");
            Class<?> jsonType = Objects.requireNonNull(rootJson.type(), "jsonCodec.type()");
            if (!protoType.equals(jsonType)) {
                throw new IllegalArgumentException(
                    "type mismatch: protoCodec=" + protoType.getName()
                        + ", jsonCodec=" + jsonType.getName());
            }

            String protoFullName = rootProto.protoFullName();
            if (protoFullName == null || protoFullName.isBlank()) {
                throw new IllegalArgumentException("protoCodec.protoFullName() must not be null or blank");
            }
            String jsonFullName = rootJson.protoFullName();
            if (jsonFullName == null || jsonFullName.isBlank()) {
                throw new IllegalArgumentException("jsonCodec.protoFullName() must not be null or blank");
            }
            if (!protoFullName.equals(jsonFullName)) {
                throw new IllegalArgumentException(
                    "protoFullName mismatch: protoCodec=" + protoFullName
                        + ", jsonCodec=" + jsonFullName);
            }

            Entry<?> builtin = Builtins.BY_NAME.get(protoFullName);
            if (builtin != null) {
                if (builtin.protoCodec() == rootProto && builtin.jsonCodec() == rootJson) {
                    return this;
                }
                throw new IllegalArgumentException("Cannot override built-in type: " + protoFullName);
            }
            if (Builtins.TYPES.contains(protoType)) {
                throw new IllegalArgumentException("Cannot override built-in type: " + protoType.getName());
            }

            Entry<?> existing = entries.get(protoFullName);
            if (existing != null) {
                if ((existing.protoCodec() == rootProto || existing.protoCodec().equals(rootProto))
                    && (existing.jsonCodec() == rootJson || existing.jsonCodec().equals(rootJson))) {
                    return this;
                }
                throw new IllegalArgumentException("Duplicate type registration for: " + protoFullName);
            }

            entries.put(protoFullName, new Entry<>(rootProto, rootJson));
            return this;
        }

        /**
         * Resolves and registers {@code type} via {@link Protovia#codec(Class)} and
         * {@link ProtoviaJson#codec(Class)}.
         *
         * @param type entity class
         * @param <T>  entity type
         * @return this builder
         */
        public <T> Builder add(Class<T> type) {
            Objects.requireNonNull(type, "type");
            return add(Protovia.codec(type), JsonCodecLookup.get(type));
        }

        /**
         * Adds all custom registrations from {@code other}, preserving duplicate checks.
         *
         * @param other registry whose custom entries should be copied
         * @return this builder
         */
        public Builder addAll(JsonTypeRegistry other) {
            Objects.requireNonNull(other, "other");
            for (Entry<?> entry : other.entries.values()) {
                addEntry(entry);
            }
            return this;
        }

        private <T> void addEntry(Entry<T> entry) {
            add(entry.protoCodec(), entry.jsonCodec());
        }

        /**
         * Builds an immutable {@link JsonTypeRegistry}, returning {@link JsonTypeRegistry#EMPTY}
         * if no custom entries were registered.
         *
         * @return type registry instance
         */
        public JsonTypeRegistry build() {
            if (entries.isEmpty()) {
                return EMPTY;
            }
            return new JsonTypeRegistry(Map.copyOf(entries));
        }
    }

    // Lazy holder avoids <clinit> cycle: JsonOptions.DEFAULT -> JsonTypeRegistry.EMPTY
    // while WKT JsonCodecs extend JsonCodec() -> JsonOptions.DEFAULT.
    private static final class Builtins {
        static final Map<String, Entry<?>> BY_NAME = createByName();
        static final Set<Class<?>> TYPES = createTypes(BY_NAME);

        private Builtins() {
        }

        private static Map<String, Entry<?>> createByName() {
            return Map.ofEntries(
                entry(TimestampProtoCodec.INSTANCE, TimestampJsonCodec.INSTANCE),
                entry(DurationProtoCodec.INSTANCE, DurationJsonCodec.INSTANCE),
                entry(AnyProtoCodec.INSTANCE, AnyJsonCodec.INSTANCE),
                entry(WrapperProtoCodecs.DOUBLE, WrapperJsonCodecs.DOUBLE),
                entry(WrapperProtoCodecs.FLOAT, WrapperJsonCodecs.FLOAT),
                entry(WrapperProtoCodecs.INT64, WrapperJsonCodecs.INT64),
                entry(WrapperProtoCodecs.UINT64, WrapperJsonCodecs.UINT64),
                entry(WrapperProtoCodecs.INT32, WrapperJsonCodecs.INT32),
                entry(WrapperProtoCodecs.UINT32, WrapperJsonCodecs.UINT32),
                entry(WrapperProtoCodecs.BOOL, WrapperJsonCodecs.BOOL),
                entry(WrapperProtoCodecs.STRING, WrapperJsonCodecs.STRING),
                entry(WrapperProtoCodecs.BYTES, WrapperJsonCodecs.BYTES));
        }

        private static <T> Map.Entry<String, Entry<?>> entry(
            ProtoCodec<T> protoCodec, JsonCodec<T> jsonCodec) {
            return Map.entry(protoCodec.protoFullName(), new Entry<>(protoCodec, jsonCodec));
        }

        private static Set<Class<?>> createTypes(Map<String, Entry<?>> byName) {
            Set<Class<?>> types = new HashSet<>(byName.size() * 2);
            for (Entry<?> entry : byName.values()) {
                types.add(entry.protoCodec().type());
            }
            return Set.copyOf(types);
        }
    }
}

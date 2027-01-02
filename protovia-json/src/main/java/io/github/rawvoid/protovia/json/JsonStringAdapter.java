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

import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.json.io.JsonReader;
import io.github.rawvoid.protovia.json.io.JsonSpi;
import io.github.rawvoid.protovia.json.io.JsonWriter;

import java.util.Objects;

/**
 * Lightweight string-based {@link JsonAdapter} for types such as {@link java.time.LocalDate},
 * {@link java.util.UUID}, or {@link java.math.BigDecimal}, and the sole legal contract for JSON
 * map key adapters.
 *
 * <p>When used as a JSON map key adapter, {@link #toJsonString(Object)} must be injective so
 * distinct keys cannot collide in JSON object property names, and generated codecs invoke
 * {@link #toJsonString(Object)} and {@link #fromJsonString(String)} directly (not any overridden
 * {@link #writeTo(JsonWriter, Object)} or {@link #readFrom(JsonReader)}).
 *
 * @param <T> Java value type
 * @author Rawvoid
 */
public interface JsonStringAdapter<T> extends JsonAdapter<T> {

    /**
     * Encodes {@code value} into its JSON string representation.
     * Must be injective when this adapter is used for JSON map keys.
     *
     * @param value Java value to encode; never {@code null} on generated paths
     * @return non-null string representation
     */
    String toJsonString(T value);

    /**
     * Decodes a JSON string into a Java value.
     *
     * @param value non-null decoded JSON string
     * @return non-null Java value
     * @throws ProtoException with kind {@code DECODE_ERROR} on invalid input (via
     *     {@link ProtoException#decodeError(String)})
     */
    T fromJsonString(String value);

    /**
     * {@inheritDoc}
     *
     * @throws ProtoException with kind {@code ENCODE_ERROR} if {@link #toJsonString(Object)}
     *     returns {@code null}
     */
    @Override
    default void writeTo(JsonWriter writer, T value) {
        Objects.requireNonNull(writer, "writer");
        Objects.requireNonNull(value, "value");
        String encoded = toJsonString(value);
        if (encoded == null) {
            throw ProtoException.encodeError(getClass().getName() + ".toJsonString returned null");
        }
        writer.writeString(encoded);
    }

    /**
     * {@inheritDoc}
     *
     * @throws ProtoException with kind {@code DECODE_ERROR} if the next token is not a JSON string
     *     or if {@link #fromJsonString(String)} returns {@code null}
     */
    @Override
    default T readFrom(JsonReader reader) {
        Objects.requireNonNull(reader, "reader");
        String raw = JsonSpi.isUtf8(reader)
            ? JsonSpi.readStringUtf8(reader)
            : JsonSpi.readStringStr(reader);
        T decoded = fromJsonString(raw);
        if (decoded == null) {
            throw ProtoException.decodeError(getClass().getName() + ".fromJsonString returned null");
        }
        return decoded;
    }

    /**
     * Annotation default sentinel for {@code @JsonField.keyAdapter}. Not a real adapter.
     */
    interface Unset extends JsonStringAdapter<Void> {
    }
}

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

import io.github.rawvoid.protovia.json.io.JsonReader;
import io.github.rawvoid.protovia.json.io.JsonWriter;

/**
 * Stateless, thread-safe conversion between a Java value and any single non-null JSON value.
 * Implementations expose {@code public static final INSTANCE} (same convention as {@link JsonCodec}
 * and {@link io.github.rawvoid.protovia.codec.ProtoAdapter}).
 *
 * <p>Messages using custom JSON adapters produce custom JSON rather than canonical Proto3 JSON for
 * those fields, which may break interoperability with official {@code JsonFormat} or cross-language
 * {@code google.protobuf.Any} consumers.
 *
 * <p>Adapted implicit reference fields use null-based presence on write: non-null values are always
 * written (even if the value is a proto default and {@link JsonOptions#includingDefaultValues()} is
 * {@code false}), and {@code null} (or {@code Optional.empty()}) values are omitted even if
 * {@link JsonOptions#includingDefaultValues()} is {@code true}.
 *
 * <p>Binding a {@code JsonAdapter} completely bypasses
 * {@link io.github.rawvoid.protovia.codec.ProtoAdapter}, well-known type codecs,
 * {@link io.github.rawvoid.protovia.annotation.ProtoEnum} encoding/decoding (ignoring
 * {@link JsonOptions#printingEnumsAsInts()}), and nested {@code XxxJsonCodec}.
 *
 * <p>On read, field-level JSON {@code null} is handled as absent by generated codecs before
 * calling {@link #readFrom(JsonReader)}, whereas JSON {@code null} inside repeated elements or map
 * values is passed to {@link #readFrom(JsonReader)} (returning {@code null} throws
 * {@link io.github.rawvoid.protovia.ProtoException} with kind {@code WIRE_FORMAT}).
 *
 * @param <T> Java value type
 * @author Rawvoid
 */
public interface JsonAdapter<T> {

    /**
     * Writes {@code value} as exactly one non-null JSON value to {@code writer}.
     * Implementations must never call {@link JsonWriter#writeNull()}.
     *
     * @param writer destination writer
     * @param value  Java value to encode; never {@code null} on generated paths
     * @throws io.github.rawvoid.protovia.ProtoException with kind {@code ENCODE_ERROR} on invalid
     *     values or encoding failures
     */
    void writeTo(JsonWriter writer, T value);

    /**
     * Reads and consumes exactly one non-null JSON value from {@code reader}.
     *
     * @param reader source reader positioned at the value to decode
     * @return decoded value; must not be {@code null}
     * @throws io.github.rawvoid.protovia.ProtoException with kind {@code WIRE_FORMAT} on invalid
     *     input (via {@link io.github.rawvoid.protovia.ProtoException#wireFormat(String)})
     */
    T readFrom(JsonReader reader);

    /**
     * Annotation default sentinel for {@code @JsonField.adapter} and
     * {@code @JsonField.valueAdapter}. Not a real adapter.
     */
    interface Unset extends JsonAdapter<Void> {
    }
}

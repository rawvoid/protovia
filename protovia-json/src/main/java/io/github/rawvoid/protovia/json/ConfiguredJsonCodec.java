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

import java.util.Objects;

/**
 * {@link JsonCodec} wrapper that applies custom {@link JsonOptions} on top-level operations
 * while forwarding core codec metadata and JSON hooks directly to {@code delegate}.
 *
 * @param <T> entity type handled by {@code delegate}
 * @author Rawvoid
 */
final class ConfiguredJsonCodec<T> extends JsonCodec<T> {

    private final JsonCodec<T> delegate;

    ConfiguredJsonCodec(JsonCodec<T> delegate, JsonOptions options) {
        super(options);
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    JsonCodec<T> delegate() {
        return delegate;
    }

    @Override
    public Class<T> type() {
        return delegate.type();
    }

    @Override
    public String protoFullName() {
        return delegate.protoFullName();
    }

    @Override
    public boolean hasSpecialJsonMapping() {
        return delegate.hasSpecialJsonMapping();
    }

    @Override
    public void writeTo(JsonWriter writer, T value) {
        delegate.writeTo(writer, value);
    }

    @Override
    public T readFrom(JsonReader reader) {
        return delegate.readFrom(reader);
    }

    @Override
    protected int estimateJsonSize(T value) {
        return delegate.estimateJsonSize(value);
    }

    @Override
    protected int estimateJsonSize(T value, int depth) {
        return delegate.estimateJsonSize(value, depth);
    }

    @Override
    public String toString() {
        return "ConfiguredJsonCodec{delegate=" + delegate + ", options=" + options() + "}";
    }
}

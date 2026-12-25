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

package io.github.rawvoid.protovia.codec;

import io.github.rawvoid.protovia.ProtoLimits;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;

import java.util.Objects;

/**
 * {@link ProtoCodec} wrapper that applies custom {@link ProtoLimits} on top-level operations
 * while forwarding the core codec metadata, sizing, and wire hooks directly to {@code delegate}.
 *
 * @param <T> entity type handled by {@code delegate}
 * @author Rawvoid
 */
final class BoundedProtoCodec<T> extends ProtoCodec<T> {

    private final ProtoCodec<T> delegate;

    BoundedProtoCodec(ProtoCodec<T> delegate, ProtoLimits limits) {
        super(limits);
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    ProtoCodec<T> delegate() {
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
    public int computeSize(T value) {
        return delegate.computeSize(value);
    }

    @Override
    public void writeTo(ProtoWriter writer, T value) {
        delegate.writeTo(writer, value);
    }

    @Override
    public T readFrom(ProtoReader reader) {
        return delegate.readFrom(reader);
    }

    @Override
    public T mergeFrom(ProtoReader reader, T existing) {
        return delegate.mergeFrom(reader, existing);
    }

    @Override
    public String toString() {
        return "BoundedProtoCodec{delegate=" + delegate + ", limits=" + limits() + "}";
    }
}

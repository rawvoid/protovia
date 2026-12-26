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

package io.github.rawvoid.protovia.json.wkt;

import io.github.rawvoid.protovia.json.JsonCodec;
import io.github.rawvoid.protovia.json.io.JsonReader;
import io.github.rawvoid.protovia.json.io.JsonWriter;
import io.github.rawvoid.protovia.wkt.BoolValue;
import io.github.rawvoid.protovia.wkt.BytesValue;
import io.github.rawvoid.protovia.wkt.DoubleValue;
import io.github.rawvoid.protovia.wkt.FloatValue;
import io.github.rawvoid.protovia.wkt.Int32Value;
import io.github.rawvoid.protovia.wkt.Int64Value;
import io.github.rawvoid.protovia.wkt.StringValue;
import io.github.rawvoid.protovia.wkt.UInt32Value;
import io.github.rawvoid.protovia.wkt.UInt64Value;

import java.util.Objects;
import java.util.function.Function;

/**
 * Proto3 JSON codec for a wrapper well-known type ({@code google.protobuf.*Value}),
 * encoded directly as its unwrapped JSON scalar value.
 *
 * @param <T> wrapper record type
 * @author Rawvoid
 */
final class WrapperJsonCodec<T> extends JsonCodec<T> {

    private final Class<T> type;
    private final String protoFullName;
    private final Write<T> write;
    private final Function<JsonReader, T> read;

    private WrapperJsonCodec(
        Class<T> type,
        String protoFullName,
        Write<T> write,
        Function<JsonReader, T> read) {
        this.type = type;
        this.protoFullName = protoFullName;
        this.write = write;
        this.read = read;
    }

    @Override
    public Class<T> type() {
        return type;
    }

    @Override
    public String protoFullName() {
        return protoFullName;
    }

    @Override
    public boolean hasSpecialJsonMapping() {
        return true;
    }

    @Override
    public void writeTo(JsonWriter writer, T value) {
        Objects.requireNonNull(value, "value");
        write.write(writer, value);
    }

    @Override
    public T readFrom(JsonReader reader) {
        return read.apply(reader);
    }

    static JsonCodec<DoubleValue> doubleValue() {
        return new WrapperJsonCodec<>(
            DoubleValue.class,
            "google.protobuf.DoubleValue",
            (w, v) -> w.writeDouble(v.value()),
            r -> new DoubleValue(r.readDouble()));
    }

    static JsonCodec<FloatValue> floatValue() {
        return new WrapperJsonCodec<>(
            FloatValue.class,
            "google.protobuf.FloatValue",
            (w, v) -> w.writeFloat(v.value()),
            r -> new FloatValue(r.readFloat()));
    }

    static JsonCodec<Int64Value> int64() {
        return new WrapperJsonCodec<>(
            Int64Value.class,
            "google.protobuf.Int64Value",
            (w, v) -> w.writeInt64(v.value()),
            r -> new Int64Value(r.readInt64()));
    }

    static JsonCodec<UInt64Value> uint64() {
        return new WrapperJsonCodec<>(
            UInt64Value.class,
            "google.protobuf.UInt64Value",
            (w, v) -> w.writeUInt64(v.value()),
            r -> new UInt64Value(r.readUInt64()));
    }

    static JsonCodec<Int32Value> int32() {
        return new WrapperJsonCodec<>(
            Int32Value.class,
            "google.protobuf.Int32Value",
            (w, v) -> w.writeInt32(v.value()),
            r -> new Int32Value(r.readInt32()));
    }

    static JsonCodec<UInt32Value> uint32() {
        return new WrapperJsonCodec<>(
            UInt32Value.class,
            "google.protobuf.UInt32Value",
            (w, v) -> w.writeUInt32(v.value()),
            r -> new UInt32Value(r.readUInt32()));
    }

    static JsonCodec<BoolValue> bool() {
        return new WrapperJsonCodec<>(
            BoolValue.class,
            "google.protobuf.BoolValue",
            (w, v) -> w.writeBool(v.value()),
            r -> new BoolValue(r.readBool()));
    }

    static JsonCodec<StringValue> string() {
        return new WrapperJsonCodec<>(
            StringValue.class,
            "google.protobuf.StringValue",
            (w, v) -> w.writeString(v.value()),
            r -> new StringValue(r.readString()));
    }

    static JsonCodec<BytesValue> bytes() {
        return new WrapperJsonCodec<>(
            BytesValue.class,
            "google.protobuf.BytesValue",
            (w, v) -> w.writeBytes(v.value()),
            r -> new BytesValue(r.readBytes()));
    }

    @FunctionalInterface
    interface Write<T> {
        void write(JsonWriter writer, T value);
    }
}

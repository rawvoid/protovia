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

import io.github.rawvoid.protovia.json.GeneratedJsonCodec;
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

/**
 * Built-in concrete monomorphic {@link JsonCodec} singletons for the nine proto3 wrapper
 * well-known types ({@code google.protobuf.*Value}), each encoded directly as its unwrapped
 * JSON scalar value.
 *
 * @author Rawvoid
 */
public final class WrapperJsonCodecs {

    public static final JsonCodec<DoubleValue> DOUBLE = DoubleValueJsonCodec.INSTANCE;
    public static final JsonCodec<FloatValue> FLOAT = FloatValueJsonCodec.INSTANCE;
    public static final JsonCodec<Int64Value> INT64 = Int64ValueJsonCodec.INSTANCE;
    public static final JsonCodec<UInt64Value> UINT64 = UInt64ValueJsonCodec.INSTANCE;
    public static final JsonCodec<Int32Value> INT32 = Int32ValueJsonCodec.INSTANCE;
    public static final JsonCodec<UInt32Value> UINT32 = UInt32ValueJsonCodec.INSTANCE;
    public static final JsonCodec<BoolValue> BOOL = BoolValueJsonCodec.INSTANCE;
    public static final JsonCodec<StringValue> STRING = StringValueJsonCodec.INSTANCE;
    public static final JsonCodec<BytesValue> BYTES = BytesValueJsonCodec.INSTANCE;

    private WrapperJsonCodecs() {
    }

    private static final class DoubleValueJsonCodec extends GeneratedJsonCodec<DoubleValue> {
        static final DoubleValueJsonCodec INSTANCE = new DoubleValueJsonCodec();

        @Override
        public Class<DoubleValue> type() {
            return DoubleValue.class;
        }

        @Override
        public String protoFullName() {
            return "google.protobuf.DoubleValue";
        }

        @Override
        public boolean hasSpecialJsonMapping() {
            return true;
        }

        @Override
        protected int estimateJsonSize(DoubleValue value, int depth) {
            return 24;
        }

        @Override
        public void writeTo(JsonWriter writer, DoubleValue value) {
            Objects.requireNonNull(value, "value");
            writer.writeDouble(value.value());
        }

        @Override
        public DoubleValue readFrom(JsonReader reader) {
            return new DoubleValue(reader.readDouble());
        }
    }

    private static final class FloatValueJsonCodec extends GeneratedJsonCodec<FloatValue> {
        static final FloatValueJsonCodec INSTANCE = new FloatValueJsonCodec();

        @Override
        public Class<FloatValue> type() {
            return FloatValue.class;
        }

        @Override
        public String protoFullName() {
            return "google.protobuf.FloatValue";
        }

        @Override
        public boolean hasSpecialJsonMapping() {
            return true;
        }

        @Override
        protected int estimateJsonSize(FloatValue value, int depth) {
            return 16;
        }

        @Override
        public void writeTo(JsonWriter writer, FloatValue value) {
            Objects.requireNonNull(value, "value");
            writer.writeFloat(value.value());
        }

        @Override
        public FloatValue readFrom(JsonReader reader) {
            return new FloatValue(reader.readFloat());
        }
    }

    private static final class Int64ValueJsonCodec extends GeneratedJsonCodec<Int64Value> {
        static final Int64ValueJsonCodec INSTANCE = new Int64ValueJsonCodec();

        @Override
        public Class<Int64Value> type() {
            return Int64Value.class;
        }

        @Override
        public String protoFullName() {
            return "google.protobuf.Int64Value";
        }

        @Override
        public boolean hasSpecialJsonMapping() {
            return true;
        }

        @Override
        protected int estimateJsonSize(Int64Value value, int depth) {
            return 24;
        }

        @Override
        public void writeTo(JsonWriter writer, Int64Value value) {
            Objects.requireNonNull(value, "value");
            writer.writeInt64(value.value());
        }

        @Override
        public Int64Value readFrom(JsonReader reader) {
            return new Int64Value(reader.readInt64());
        }
    }

    private static final class UInt64ValueJsonCodec extends GeneratedJsonCodec<UInt64Value> {
        static final UInt64ValueJsonCodec INSTANCE = new UInt64ValueJsonCodec();

        @Override
        public Class<UInt64Value> type() {
            return UInt64Value.class;
        }

        @Override
        public String protoFullName() {
            return "google.protobuf.UInt64Value";
        }

        @Override
        public boolean hasSpecialJsonMapping() {
            return true;
        }

        @Override
        protected int estimateJsonSize(UInt64Value value, int depth) {
            return 24;
        }

        @Override
        public void writeTo(JsonWriter writer, UInt64Value value) {
            Objects.requireNonNull(value, "value");
            writer.writeUInt64(value.value());
        }

        @Override
        public UInt64Value readFrom(JsonReader reader) {
            return new UInt64Value(reader.readUInt64());
        }
    }

    private static final class Int32ValueJsonCodec extends GeneratedJsonCodec<Int32Value> {
        static final Int32ValueJsonCodec INSTANCE = new Int32ValueJsonCodec();

        @Override
        public Class<Int32Value> type() {
            return Int32Value.class;
        }

        @Override
        public String protoFullName() {
            return "google.protobuf.Int32Value";
        }

        @Override
        public boolean hasSpecialJsonMapping() {
            return true;
        }

        @Override
        protected int estimateJsonSize(Int32Value value, int depth) {
            return 12;
        }

        @Override
        public void writeTo(JsonWriter writer, Int32Value value) {
            Objects.requireNonNull(value, "value");
            writer.writeInt32(value.value());
        }

        @Override
        public Int32Value readFrom(JsonReader reader) {
            return new Int32Value(reader.readInt32());
        }
    }

    private static final class UInt32ValueJsonCodec extends GeneratedJsonCodec<UInt32Value> {
        static final UInt32ValueJsonCodec INSTANCE = new UInt32ValueJsonCodec();

        @Override
        public Class<UInt32Value> type() {
            return UInt32Value.class;
        }

        @Override
        public String protoFullName() {
            return "google.protobuf.UInt32Value";
        }

        @Override
        public boolean hasSpecialJsonMapping() {
            return true;
        }

        @Override
        protected int estimateJsonSize(UInt32Value value, int depth) {
            return 12;
        }

        @Override
        public void writeTo(JsonWriter writer, UInt32Value value) {
            Objects.requireNonNull(value, "value");
            writer.writeUInt32(value.value());
        }

        @Override
        public UInt32Value readFrom(JsonReader reader) {
            return new UInt32Value(reader.readUInt32());
        }
    }

    private static final class BoolValueJsonCodec extends GeneratedJsonCodec<BoolValue> {
        static final BoolValueJsonCodec INSTANCE = new BoolValueJsonCodec();
        private static final BoolValue FALSE = new BoolValue(false);
        private static final BoolValue TRUE = new BoolValue(true);

        @Override
        public Class<BoolValue> type() {
            return BoolValue.class;
        }

        @Override
        public String protoFullName() {
            return "google.protobuf.BoolValue";
        }

        @Override
        public boolean hasSpecialJsonMapping() {
            return true;
        }

        @Override
        protected int estimateJsonSize(BoolValue value, int depth) {
            return 8;
        }

        @Override
        public void writeTo(JsonWriter writer, BoolValue value) {
            Objects.requireNonNull(value, "value");
            writer.writeBool(value.value());
        }

        @Override
        public BoolValue readFrom(JsonReader reader) {
            return reader.readBool() ? TRUE : FALSE;
        }
    }

    private static final class StringValueJsonCodec extends GeneratedJsonCodec<StringValue> {
        static final StringValueJsonCodec INSTANCE = new StringValueJsonCodec();
        private static final StringValue EMPTY = new StringValue("");

        @Override
        public Class<StringValue> type() {
            return StringValue.class;
        }

        @Override
        public String protoFullName() {
            return "google.protobuf.StringValue";
        }

        @Override
        public boolean hasSpecialJsonMapping() {
            return true;
        }

        @Override
        protected int estimateJsonSize(StringValue value, int depth) {
            String v = value.value();
            int len = v.length();
            if (len == 0) {
                return 2;
            }
            return (int) Math.min(2L + (v.charAt(0) >= 0x80 ? len * 3L : len), 262_144L);
        }

        @Override
        public void writeTo(JsonWriter writer, StringValue value) {
            Objects.requireNonNull(value, "value");
            writer.writeString(value.value());
        }

        @Override
        public StringValue readFrom(JsonReader reader) {
            String s = reader.readString();
            return s.isEmpty() ? EMPTY : new StringValue(s);
        }
    }

    private static final class BytesValueJsonCodec extends GeneratedJsonCodec<BytesValue> {
        static final BytesValueJsonCodec INSTANCE = new BytesValueJsonCodec();
        private static final BytesValue EMPTY = new BytesValue(new byte[0]);

        @Override
        public Class<BytesValue> type() {
            return BytesValue.class;
        }

        @Override
        public String protoFullName() {
            return "google.protobuf.BytesValue";
        }

        @Override
        public boolean hasSpecialJsonMapping() {
            return true;
        }

        @Override
        protected int estimateJsonSize(BytesValue value, int depth) {
            int len = value.value().length;
            return (int) Math.min(2L + len + (len >>> 1), 262_144L);
        }

        @Override
        public void writeTo(JsonWriter writer, BytesValue value) {
            Objects.requireNonNull(value, "value");
            writer.writeBytes(value.value());
        }

        @Override
        public BytesValue readFrom(JsonReader reader) {
            byte[] b = reader.readBytes();
            return b.length == 0 ? EMPTY : new BytesValue(b);
        }
    }
}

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

package io.github.rawvoid.protovia.wkt;

import io.github.rawvoid.protovia.codec.ProtoCodec;
import io.github.rawvoid.protovia.wire.CodedSize;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import io.github.rawvoid.protovia.wire.Utf8;

/**
 * Concrete monomorphic {@link ProtoCodec} implementations for the nine proto3 wrapper well-known
 * types (one scalar field {@code value = 1}, default omitted).
 *
 * @author Rawvoid
 */
final class WrapperCodec {

    private WrapperCodec() {
    }

    static ProtoCodec<DoubleValue> doubleValue() {
        return DoubleValueCodec.INSTANCE;
    }

    static ProtoCodec<FloatValue> floatValue() {
        return FloatValueCodec.INSTANCE;
    }

    static ProtoCodec<Int64Value> int64() {
        return Int64ValueCodec.INSTANCE;
    }

    static ProtoCodec<UInt64Value> uint64() {
        return UInt64ValueCodec.INSTANCE;
    }

    static ProtoCodec<Int32Value> int32() {
        return Int32ValueCodec.INSTANCE;
    }

    static ProtoCodec<UInt32Value> uint32() {
        return UInt32ValueCodec.INSTANCE;
    }

    static ProtoCodec<BoolValue> bool() {
        return BoolValueCodec.INSTANCE;
    }

    static ProtoCodec<StringValue> string() {
        return StringValueCodec.INSTANCE;
    }

    static ProtoCodec<BytesValue> bytes() {
        return BytesValueCodec.INSTANCE;
    }

    private static final class DoubleValueCodec extends ProtoCodec<DoubleValue> {
        static final DoubleValueCodec INSTANCE = new DoubleValueCodec();
        private static final DoubleValue ZERO = new DoubleValue(0D);

        @Override
        public Class<DoubleValue> type() {
            return DoubleValue.class;
        }

        @Override
        public String protoFullName() {
            return "google.protobuf.DoubleValue";
        }

        @Override
        public int computeSize(DoubleValue value) {
            return Double.doubleToRawLongBits(value.value()) == 0L ? 0 : 9;
        }

        @Override
        public void writeTo(ProtoWriter writer, DoubleValue value) {
            double v = value.value();
            if (Double.doubleToRawLongBits(v) != 0L) {
                writer.writeRawByte(9);
                writer.writeDoubleNoTag(v);
            }
        }

        @Override
        public DoubleValue readFrom(ProtoReader reader) {
            return mergeFrom(reader, null);
        }

        @Override
        public DoubleValue mergeFrom(ProtoReader reader, DoubleValue existing) {
            DoubleValue result = existing != null ? existing : ZERO;
            if (reader.matchTag1(9)) {
                result = new DoubleValue(reader.readDouble());
            }
            if (reader.remaining() > 0) {
                int tag;
                while ((tag = reader.readTag()) != 0) {
                    if (tag == 9) {
                        result = new DoubleValue(reader.readDouble());
                    } else {
                        reader.skipField();
                    }
                }
            }
            return result;
        }
    }

    private static final class FloatValueCodec extends ProtoCodec<FloatValue> {
        static final FloatValueCodec INSTANCE = new FloatValueCodec();
        private static final FloatValue ZERO = new FloatValue(0F);

        @Override
        public Class<FloatValue> type() {
            return FloatValue.class;
        }

        @Override
        public String protoFullName() {
            return "google.protobuf.FloatValue";
        }

        @Override
        public int computeSize(FloatValue value) {
            return Float.floatToRawIntBits(value.value()) == 0 ? 0 : 5;
        }

        @Override
        public void writeTo(ProtoWriter writer, FloatValue value) {
            float v = value.value();
            if (Float.floatToRawIntBits(v) != 0) {
                writer.writeRawByte(13);
                writer.writeFloatNoTag(v);
            }
        }

        @Override
        public FloatValue readFrom(ProtoReader reader) {
            return mergeFrom(reader, null);
        }

        @Override
        public FloatValue mergeFrom(ProtoReader reader, FloatValue existing) {
            FloatValue result = existing != null ? existing : ZERO;
            if (reader.matchTag1(13)) {
                result = new FloatValue(reader.readFloat());
            }
            if (reader.remaining() > 0) {
                int tag;
                while ((tag = reader.readTag()) != 0) {
                    if (tag == 13) {
                        result = new FloatValue(reader.readFloat());
                    } else {
                        reader.skipField();
                    }
                }
            }
            return result;
        }
    }

    private static final class Int64ValueCodec extends ProtoCodec<Int64Value> {
        static final Int64ValueCodec INSTANCE = new Int64ValueCodec();
        private static final Int64Value ZERO = new Int64Value(0L);

        @Override
        public Class<Int64Value> type() {
            return Int64Value.class;
        }

        @Override
        public String protoFullName() {
            return "google.protobuf.Int64Value";
        }

        @Override
        public int computeSize(Int64Value value) {
            long v = value.value();
            return v == 0L ? 0 : 1 + CodedSize.int64(v);
        }

        @Override
        public void writeTo(ProtoWriter writer, Int64Value value) {
            long v = value.value();
            if (v != 0L) {
                writer.writeRawByte(8);
                writer.writeUInt64NoTag(v);
            }
        }

        @Override
        public Int64Value readFrom(ProtoReader reader) {
            return mergeFrom(reader, null);
        }

        @Override
        public Int64Value mergeFrom(ProtoReader reader, Int64Value existing) {
            Int64Value result = existing != null ? existing : ZERO;
            if (reader.matchTag1(8)) {
                result = new Int64Value(reader.readInt64());
            }
            if (reader.remaining() > 0) {
                int tag;
                while ((tag = reader.readTag()) != 0) {
                    if (tag == 8) {
                        result = new Int64Value(reader.readInt64());
                    } else {
                        reader.skipField();
                    }
                }
            }
            return result;
        }
    }

    private static final class UInt64ValueCodec extends ProtoCodec<UInt64Value> {
        static final UInt64ValueCodec INSTANCE = new UInt64ValueCodec();
        private static final UInt64Value ZERO = new UInt64Value(0L);

        @Override
        public Class<UInt64Value> type() {
            return UInt64Value.class;
        }

        @Override
        public String protoFullName() {
            return "google.protobuf.UInt64Value";
        }

        @Override
        public int computeSize(UInt64Value value) {
            long v = value.value();
            return v == 0L ? 0 : 1 + CodedSize.uint64(v);
        }

        @Override
        public void writeTo(ProtoWriter writer, UInt64Value value) {
            long v = value.value();
            if (v != 0L) {
                writer.writeRawByte(8);
                writer.writeUInt64NoTag(v);
            }
        }

        @Override
        public UInt64Value readFrom(ProtoReader reader) {
            return mergeFrom(reader, null);
        }

        @Override
        public UInt64Value mergeFrom(ProtoReader reader, UInt64Value existing) {
            UInt64Value result = existing != null ? existing : ZERO;
            if (reader.matchTag1(8)) {
                result = new UInt64Value(reader.readUInt64());
            }
            if (reader.remaining() > 0) {
                int tag;
                while ((tag = reader.readTag()) != 0) {
                    if (tag == 8) {
                        result = new UInt64Value(reader.readUInt64());
                    } else {
                        reader.skipField();
                    }
                }
            }
            return result;
        }
    }

    private static final class Int32ValueCodec extends ProtoCodec<Int32Value> {
        static final Int32ValueCodec INSTANCE = new Int32ValueCodec();
        private static final Int32Value ZERO = new Int32Value(0);

        @Override
        public Class<Int32Value> type() {
            return Int32Value.class;
        }

        @Override
        public String protoFullName() {
            return "google.protobuf.Int32Value";
        }

        @Override
        public int computeSize(Int32Value value) {
            int v = value.value();
            return v == 0 ? 0 : 1 + CodedSize.int32(v);
        }

        @Override
        public void writeTo(ProtoWriter writer, Int32Value value) {
            int v = value.value();
            if (v != 0) {
                writer.writeRawByte(8);
                writer.writeInt32NoTag(v);
            }
        }

        @Override
        public Int32Value readFrom(ProtoReader reader) {
            return mergeFrom(reader, null);
        }

        @Override
        public Int32Value mergeFrom(ProtoReader reader, Int32Value existing) {
            Int32Value result = existing != null ? existing : ZERO;
            if (reader.matchTag1(8)) {
                result = new Int32Value(reader.readInt32());
            }
            if (reader.remaining() > 0) {
                int tag;
                while ((tag = reader.readTag()) != 0) {
                    if (tag == 8) {
                        result = new Int32Value(reader.readInt32());
                    } else {
                        reader.skipField();
                    }
                }
            }
            return result;
        }
    }

    private static final class UInt32ValueCodec extends ProtoCodec<UInt32Value> {
        static final UInt32ValueCodec INSTANCE = new UInt32ValueCodec();
        private static final UInt32Value ZERO = new UInt32Value(0);

        @Override
        public Class<UInt32Value> type() {
            return UInt32Value.class;
        }

        @Override
        public String protoFullName() {
            return "google.protobuf.UInt32Value";
        }

        @Override
        public int computeSize(UInt32Value value) {
            int v = value.value();
            return v == 0 ? 0 : 1 + CodedSize.uint32(v);
        }

        @Override
        public void writeTo(ProtoWriter writer, UInt32Value value) {
            int v = value.value();
            if (v != 0) {
                writer.writeRawByte(8);
                writer.writeUInt32NoTag(v);
            }
        }

        @Override
        public UInt32Value readFrom(ProtoReader reader) {
            return mergeFrom(reader, null);
        }

        @Override
        public UInt32Value mergeFrom(ProtoReader reader, UInt32Value existing) {
            UInt32Value result = existing != null ? existing : ZERO;
            if (reader.matchTag1(8)) {
                result = new UInt32Value(reader.readUInt32());
            }
            if (reader.remaining() > 0) {
                int tag;
                while ((tag = reader.readTag()) != 0) {
                    if (tag == 8) {
                        result = new UInt32Value(reader.readUInt32());
                    } else {
                        reader.skipField();
                    }
                }
            }
            return result;
        }
    }

    private static final class BoolValueCodec extends ProtoCodec<BoolValue> {
        static final BoolValueCodec INSTANCE = new BoolValueCodec();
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
        public int computeSize(BoolValue value) {
            return value.value() ? 2 : 0;
        }

        @Override
        public void writeTo(ProtoWriter writer, BoolValue value) {
            if (value.value()) {
                writer.writeRawByte(8);
                writer.writeRawByte(1);
            }
        }

        @Override
        public BoolValue readFrom(ProtoReader reader) {
            return mergeFrom(reader, null);
        }

        @Override
        public BoolValue mergeFrom(ProtoReader reader, BoolValue existing) {
            BoolValue result = existing != null ? existing : FALSE;
            if (reader.matchTag1(8)) {
                result = reader.readBool() ? TRUE : FALSE;
            }
            if (reader.remaining() > 0) {
                int tag;
                while ((tag = reader.readTag()) != 0) {
                    if (tag == 8) {
                        result = reader.readBool() ? TRUE : FALSE;
                    } else {
                        reader.skipField();
                    }
                }
            }
            return result;
        }
    }

    private static final class StringValueCodec extends ProtoCodec<StringValue> {
        static final StringValueCodec INSTANCE = new StringValueCodec();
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
        public int computeSize(StringValue value) {
            String v = value.value();
            if (v.isEmpty()) {
                return 0;
            }
            int utf8 = Utf8.encodedLength(v);
            return 1 + CodedSize.uint32(utf8) + utf8;
        }

        @Override
        public void writeTo(ProtoWriter writer, StringValue value) {
            String v = value.value();
            if (!v.isEmpty()) {
                writer.writeRawByte(10);
                writer.writeStringNoTag(v);
            }
        }

        @Override
        public StringValue readFrom(ProtoReader reader) {
            return mergeFrom(reader, null);
        }

        @Override
        public StringValue mergeFrom(ProtoReader reader, StringValue existing) {
            StringValue result = existing != null ? existing : EMPTY;
            if (reader.matchTag1(10)) {
                result = new StringValue(reader.readString());
            }
            if (reader.remaining() > 0) {
                int tag;
                while ((tag = reader.readTag()) != 0) {
                    if (tag == 10) {
                        result = new StringValue(reader.readString());
                    } else {
                        reader.skipField();
                    }
                }
            }
            return result;
        }
    }

    private static final class BytesValueCodec extends ProtoCodec<BytesValue> {
        static final BytesValueCodec INSTANCE = new BytesValueCodec();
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
        public int computeSize(BytesValue value) {
            byte[] v = value.value();
            return v.length == 0 ? 0 : 1 + CodedSize.uint32(v.length) + v.length;
        }

        @Override
        public void writeTo(ProtoWriter writer, BytesValue value) {
            byte[] v = value.value();
            if (v.length != 0) {
                writer.writeRawByte(10);
                writer.writeBytesNoTag(v);
            }
        }

        @Override
        public BytesValue readFrom(ProtoReader reader) {
            return mergeFrom(reader, null);
        }

        @Override
        public BytesValue mergeFrom(ProtoReader reader, BytesValue existing) {
            BytesValue result = existing != null ? existing : EMPTY;
            if (reader.matchTag1(10)) {
                result = new BytesValue(reader.readBytes());
            }
            if (reader.remaining() > 0) {
                int tag;
                while ((tag = reader.readTag()) != 0) {
                    if (tag == 10) {
                        result = new BytesValue(reader.readBytes());
                    } else {
                        reader.skipField();
                    }
                }
            }
            return result;
        }
    }
}

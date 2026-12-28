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

package io.github.rawvoid.protovia.wire;

import io.github.rawvoid.protovia.ProtoCodec;

import java.nio.ByteBuffer;

/**
 * Serialized-size helpers matching official proto3 encoding.
 *
 * @author Rawvoid
 */
public final class CodedSize {

    private CodedSize() {
    }

    /**
     * Varint size via leading-zero count. Same formula as protobuf-java 4.36.2
     * {@code CodedOutputStream.computeUInt32SizeNoTag}.
     */
    public static int uint32NoTag(int value) {
        int clz = Integer.numberOfLeadingZeros(value);
        return ((Integer.SIZE * 9 + (1 << 6)) - (clz * 9)) >>> 6;
    }

    /**
     * Varint size via leading-zero count. Same formula as protobuf-java 4.36.2
     * {@code CodedOutputStream.computeUInt64SizeNoTag}.
     */
    public static int uint64NoTag(long value) {
        int clz = Long.numberOfLeadingZeros(value);
        return ((Long.SIZE * 9 + (1 << 6)) - (clz * 9)) >>> 6;
    }

    public static int int32NoTag(int value) {
        return value >= 0 ? uint32NoTag(value) : 10;
    }

    public static int int64NoTag(long value) {
        return uint64NoTag(value);
    }

    public static int sint32NoTag(int value) {
        return uint32NoTag(ZigZag.encode32(value));
    }

    public static int sint64NoTag(long value) {
        return uint64NoTag(ZigZag.encode64(value));
    }

    public static int boolNoTag(boolean value) {
        return 1;
    }

    public static int enumValueNoTag(int number) {
        return int32NoTag(number);
    }

    public static int tag(int fieldNumber) {
        return uint32NoTag(WireType.tag(fieldNumber, 0));
    }

    public static int tag(int fieldNumber, int wireType) {
        return uint32NoTag(WireType.tag(fieldNumber, wireType));
    }

    public static int int32(int fieldNumber, int value) {
        return tag(fieldNumber) + int32NoTag(value);
    }

    public static int uint32(int fieldNumber, int value) {
        return tag(fieldNumber) + uint32NoTag(value);
    }

    public static int sint32(int fieldNumber, int value) {
        return tag(fieldNumber) + sint32NoTag(value);
    }

    public static int int64(int fieldNumber, long value) {
        return tag(fieldNumber) + int64NoTag(value);
    }

    public static int uint64(int fieldNumber, long value) {
        return tag(fieldNumber) + uint64NoTag(value);
    }

    public static int sint64(int fieldNumber, long value) {
        return tag(fieldNumber) + sint64NoTag(value);
    }

    public static int bool(int fieldNumber, boolean value) {
        return tag(fieldNumber) + 1;
    }

    public static int enumValue(int fieldNumber, int number) {
        return tag(fieldNumber) + enumValueNoTag(number);
    }

    public static int fixed32(int fieldNumber) {
        return tag(fieldNumber) + 4;
    }

    public static int sfixed32(int fieldNumber) {
        return fixed32(fieldNumber);
    }

    public static int fixed64(int fieldNumber) {
        return tag(fieldNumber) + 8;
    }

    public static int sfixed64(int fieldNumber) {
        return fixed64(fieldNumber);
    }

    public static int float32(int fieldNumber) {
        return fixed32(fieldNumber);
    }

    public static int float64(int fieldNumber) {
        return fixed64(fieldNumber);
    }

    public static int lengthDelimitedNoTag(int dataSize) {
        return uint32NoTag(dataSize) + dataSize;
    }

    public static int stringNoTag(String value) {
        int utf8 = Utf8.encodedLength(value);
        return uint32NoTag(utf8) + utf8;
    }

    public static int bytesNoTag(byte[] value) {
        return lengthDelimitedNoTag(value.length);
    }

    public static int bytesNoTag(ByteBuffer value) {
        return lengthDelimitedNoTag(value.remaining());
    }

    public static int lengthDelimited(int fieldNumber, int dataSize) {
        return tag(fieldNumber, WireType.LEN) + uint32NoTag(dataSize) + dataSize;
    }

    public static int string(int fieldNumber, String value) {
        int utf8 = Utf8.encodedLength(value);
        return lengthDelimited(fieldNumber, utf8);
    }

    public static int bytes(int fieldNumber, byte[] value) {
        return lengthDelimited(fieldNumber, value.length);
    }

    public static int bytes(int fieldNumber, byte[] value, int offset, int length) {
        return lengthDelimited(fieldNumber, length);
    }

    public static int bytes(int fieldNumber, ByteBuffer value) {
        return lengthDelimited(fieldNumber, value.remaining());
    }

    public static int message(int fieldNumber, int messageSize) {
        return lengthDelimited(fieldNumber, messageSize);
    }

    public static <T> int message(int fieldNumber, ProtoCodec<T> codec, T value) {
        return message(fieldNumber, codec.computeSize(value));
    }
}

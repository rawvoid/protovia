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

import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.collect.BooleanArrayList;
import io.github.rawvoid.protovia.collect.DoubleArrayList;
import io.github.rawvoid.protovia.collect.FloatArrayList;
import io.github.rawvoid.protovia.collect.IntArrayList;
import io.github.rawvoid.protovia.collect.LongArrayList;
import io.github.rawvoid.protovia.collect.PrimitiveListAccess;

import java.util.Collection;

/**
 * Thin SPI facade for canonical bulk packed-repeated scalar decode, size, and encode kernels
 * operating directly on {@link ProtoReader}, {@link ProtoWriter}, and primitive list backing
 * arrays. Wire-identical aliases ({@code uint32} reads, {@code uint64}, {@code sfixed32},
 * {@code sfixed64}) are canonicalized by code generation onto their underlying wire operations.
 *
 * @implNote Generated-code runtime SPI; not a stable user API. Generated codecs and
 *     {@code protovia-core} must come from matching versions.
 * @author Rawvoid
 */
public final class PackedWire {

    /**
     * Private capability token granting {@link PackedWire} exclusive access to
     * {@link PrimitiveListAccess}. External callers cannot instantiate this token.
     *
     * @implNote Internal capability token; not a user API.
     */
    public static final class AccessToken {
        private AccessToken() {
        }
    }

    static final PrimitiveListAccess COLLECT = PrimitiveListAccess.create(new AccessToken());

    private PackedWire() {
    }

    static ProtoException nullElement(String fieldName) {
        return ProtoException.encodeError("null element in field " + fieldName);
    }

    // ---- Bulk packed read ----

    public static void readInt32(ProtoReader reader, IntArrayList target) {
        PackedWireReader.readInt32(reader, target);
    }

    public static void readInt32(ProtoReader reader, Collection<Integer> target) {
        PackedWireReader.readInt32(reader, target);
    }

    public static void readSInt32(ProtoReader reader, IntArrayList target) {
        PackedWireReader.readSInt32(reader, target);
    }

    public static void readSInt32(ProtoReader reader, Collection<Integer> target) {
        PackedWireReader.readSInt32(reader, target);
    }

    public static void readFixed32(ProtoReader reader, IntArrayList target) {
        PackedWireReader.readFixed32(reader, target);
    }

    public static void readFixed32(ProtoReader reader, Collection<Integer> target) {
        PackedWireReader.readFixed32(reader, target);
    }

    public static void readFloat(ProtoReader reader, FloatArrayList target) {
        PackedWireReader.readFloat(reader, target);
    }

    public static void readFloat(ProtoReader reader, Collection<Float> target) {
        PackedWireReader.readFloat(reader, target);
    }

    public static void readInt64(ProtoReader reader, LongArrayList target) {
        PackedWireReader.readInt64(reader, target);
    }

    public static void readInt64(ProtoReader reader, Collection<Long> target) {
        PackedWireReader.readInt64(reader, target);
    }

    public static void readSInt64(ProtoReader reader, LongArrayList target) {
        PackedWireReader.readSInt64(reader, target);
    }

    public static void readSInt64(ProtoReader reader, Collection<Long> target) {
        PackedWireReader.readSInt64(reader, target);
    }

    public static void readFixed64(ProtoReader reader, LongArrayList target) {
        PackedWireReader.readFixed64(reader, target);
    }

    public static void readFixed64(ProtoReader reader, Collection<Long> target) {
        PackedWireReader.readFixed64(reader, target);
    }

    public static void readDouble(ProtoReader reader, DoubleArrayList target) {
        PackedWireReader.readDouble(reader, target);
    }

    public static void readDouble(ProtoReader reader, Collection<Double> target) {
        PackedWireReader.readDouble(reader, target);
    }

    public static void readBool(ProtoReader reader, BooleanArrayList target) {
        PackedWireReader.readBool(reader, target);
    }

    public static void readBool(ProtoReader reader, Collection<Boolean> target) {
        PackedWireReader.readBool(reader, target);
    }

    // ---- Bulk packed size ----

    public static int sizeInt32(int[] values) {
        return PackedWireSize.sizeInt32(values);
    }

    public static int sizeInt32(IntArrayList values) {
        return PackedWireSize.sizeInt32(values);
    }

    public static int sizeInt32(Collection<Integer> values, String fieldName) {
        return PackedWireSize.sizeInt32(values, fieldName);
    }

    public static int sizeUInt32(int[] values) {
        return PackedWireSize.sizeUInt32(values);
    }

    public static int sizeUInt32(IntArrayList values) {
        return PackedWireSize.sizeUInt32(values);
    }

    public static int sizeUInt32(Collection<Integer> values, String fieldName) {
        return PackedWireSize.sizeUInt32(values, fieldName);
    }

    public static int sizeSInt32(int[] values) {
        return PackedWireSize.sizeSInt32(values);
    }

    public static int sizeSInt32(IntArrayList values) {
        return PackedWireSize.sizeSInt32(values);
    }

    public static int sizeSInt32(Collection<Integer> values, String fieldName) {
        return PackedWireSize.sizeSInt32(values, fieldName);
    }

    public static int sizeInt64(long[] values) {
        return PackedWireSize.sizeInt64(values);
    }

    public static int sizeInt64(LongArrayList values) {
        return PackedWireSize.sizeInt64(values);
    }

    public static int sizeInt64(Collection<Long> values, String fieldName) {
        return PackedWireSize.sizeInt64(values, fieldName);
    }

    public static int sizeSInt64(long[] values) {
        return PackedWireSize.sizeSInt64(values);
    }

    public static int sizeSInt64(LongArrayList values) {
        return PackedWireSize.sizeSInt64(values);
    }

    public static int sizeSInt64(Collection<Long> values, String fieldName) {
        return PackedWireSize.sizeSInt64(values, fieldName);
    }

    public static int sizeFixed32(Collection<Integer> values, String fieldName) {
        return PackedWireSize.sizeFixed32(values, fieldName);
    }

    public static int sizeFloat(Collection<Float> values, String fieldName) {
        return PackedWireSize.sizeFloat(values, fieldName);
    }

    public static int sizeFixed64(Collection<Long> values, String fieldName) {
        return PackedWireSize.sizeFixed64(values, fieldName);
    }

    public static int sizeDouble(Collection<Double> values, String fieldName) {
        return PackedWireSize.sizeDouble(values, fieldName);
    }

    public static int sizeBool(Collection<Boolean> values, String fieldName) {
        return PackedWireSize.sizeBool(values, fieldName);
    }

    // ---- Bulk packed write ----

    public static void writeInt32(ProtoWriter writer, int[] values) {
        PackedWireWriter.writeInt32(writer, values);
    }

    public static void writeInt32(ProtoWriter writer, IntArrayList values) {
        PackedWireWriter.writeInt32(writer, values);
    }

    public static void writeInt32(ProtoWriter writer, Collection<Integer> values, String fieldName) {
        PackedWireWriter.writeInt32(writer, values, fieldName);
    }

    public static void writeUInt32(ProtoWriter writer, int[] values) {
        PackedWireWriter.writeUInt32(writer, values);
    }

    public static void writeUInt32(ProtoWriter writer, IntArrayList values) {
        PackedWireWriter.writeUInt32(writer, values);
    }

    public static void writeUInt32(ProtoWriter writer, Collection<Integer> values, String fieldName) {
        PackedWireWriter.writeUInt32(writer, values, fieldName);
    }

    public static void writeSInt32(ProtoWriter writer, int[] values) {
        PackedWireWriter.writeSInt32(writer, values);
    }

    public static void writeSInt32(ProtoWriter writer, IntArrayList values) {
        PackedWireWriter.writeSInt32(writer, values);
    }

    public static void writeSInt32(ProtoWriter writer, Collection<Integer> values, String fieldName) {
        PackedWireWriter.writeSInt32(writer, values, fieldName);
    }

    public static void writeFixed32(ProtoWriter writer, int[] values) {
        PackedWireWriter.writeFixed32(writer, values);
    }

    public static void writeFixed32(ProtoWriter writer, IntArrayList values) {
        PackedWireWriter.writeFixed32(writer, values);
    }

    public static void writeFixed32(ProtoWriter writer, Collection<Integer> values, String fieldName) {
        PackedWireWriter.writeFixed32(writer, values, fieldName);
    }

    public static void writeFloat(ProtoWriter writer, float[] values) {
        PackedWireWriter.writeFloat(writer, values);
    }

    public static void writeFloat(ProtoWriter writer, FloatArrayList values) {
        PackedWireWriter.writeFloat(writer, values);
    }

    public static void writeFloat(ProtoWriter writer, Collection<Float> values, String fieldName) {
        PackedWireWriter.writeFloat(writer, values, fieldName);
    }

    public static void writeInt64(ProtoWriter writer, long[] values) {
        PackedWireWriter.writeInt64(writer, values);
    }

    public static void writeInt64(ProtoWriter writer, LongArrayList values) {
        PackedWireWriter.writeInt64(writer, values);
    }

    public static void writeInt64(ProtoWriter writer, Collection<Long> values, String fieldName) {
        PackedWireWriter.writeInt64(writer, values, fieldName);
    }

    public static void writeSInt64(ProtoWriter writer, long[] values) {
        PackedWireWriter.writeSInt64(writer, values);
    }

    public static void writeSInt64(ProtoWriter writer, LongArrayList values) {
        PackedWireWriter.writeSInt64(writer, values);
    }

    public static void writeSInt64(ProtoWriter writer, Collection<Long> values, String fieldName) {
        PackedWireWriter.writeSInt64(writer, values, fieldName);
    }

    public static void writeFixed64(ProtoWriter writer, long[] values) {
        PackedWireWriter.writeFixed64(writer, values);
    }

    public static void writeFixed64(ProtoWriter writer, LongArrayList values) {
        PackedWireWriter.writeFixed64(writer, values);
    }

    public static void writeFixed64(ProtoWriter writer, Collection<Long> values, String fieldName) {
        PackedWireWriter.writeFixed64(writer, values, fieldName);
    }

    public static void writeDouble(ProtoWriter writer, double[] values) {
        PackedWireWriter.writeDouble(writer, values);
    }

    public static void writeDouble(ProtoWriter writer, DoubleArrayList values) {
        PackedWireWriter.writeDouble(writer, values);
    }

    public static void writeDouble(ProtoWriter writer, Collection<Double> values, String fieldName) {
        PackedWireWriter.writeDouble(writer, values, fieldName);
    }

    public static void writeBool(ProtoWriter writer, boolean[] values) {
        PackedWireWriter.writeBool(writer, values);
    }

    public static void writeBool(ProtoWriter writer, BooleanArrayList values) {
        PackedWireWriter.writeBool(writer, values);
    }

    public static void writeBool(ProtoWriter writer, Collection<Boolean> values, String fieldName) {
        PackedWireWriter.writeBool(writer, values, fieldName);
    }
}

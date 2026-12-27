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

import java.util.Collection;
import java.util.List;
import java.util.RandomAccess;

import static io.github.rawvoid.protovia.wire.ProtoReader.INT_LE;
import static io.github.rawvoid.protovia.wire.ProtoReader.LONG_LE;
import static io.github.rawvoid.protovia.wire.ProtoWriter.SHORT_LE;

/**
 * Bulk packed-repeated scalar decode, size, and encode kernels operating directly on
 * {@link ProtoReader}, {@link ProtoWriter}, and primitive list backing arrays.
 *
 * @implNote
 * <p>Generated-code runtime SPI; not a stable user API. Generated codecs and {@code protovia-core}
 * must come from matching versions.
 *
 * @author Rawvoid
 */
public final class PackedWire {

    private PackedWire() {
    }

    /**
     * Counts exact varint terminators ({@code (b & 0x80) == 0}) in {@code buf[pos..limit)} using
     * 8-byte SWAR chunks so packed varint pre-allocation never over-allocates on multi-byte values.
     */
    static int countPackedVarints(byte[] buf, int pos, int limit) {
        int count = 0;
        int p = pos;
        int swarLimit = limit - 7;
        while (p < swarLimit) {
            long word = (long) LONG_LE.get(buf, p);
            count += Long.bitCount(~word & 0x8080_8080_8080_8080L);
            p += 8;
        }
        while (p < limit) {
            if (buf[p++] >= 0) {
                count++;
            }
        }
        return count;
    }

    // ---- Bulk packed read ----

    public static void readInt32(ProtoReader reader, IntArrayList target) {
        int oldLimit = reader.pushLengthDelimited();
        int p = reader.pos;
        int limit = reader.currentLimit;
        if (p == limit) {
            reader.popLimit(oldLimit);
            return;
        }
        byte[] buf = reader.buffer;
        int count = countPackedVarints(buf, p, limit);
        try {
            target.ensureCapacityForAppend(count);
        } catch (Throwable t) {
            reader.currentLimit = oldLimit;
            throw t;
        }
        int[] dst = target.rawArray();
        int dstIdx = target.size();
        while (p < limit) {
            byte b = buf[p];
            if (b >= 0) {
                dst[dstIdx++] = b;
                p++;
            } else if (limit - p >= 2) {
                byte b1 = buf[p + 1];
                if (b1 >= 0) {
                    dst[dstIdx++] = (b & 0x7F) | (b1 << 7);
                    p += 2;
                } else {
                    reader.pos = p;
                    dst[dstIdx++] = readVarint32Slow(reader, oldLimit);
                    p = reader.pos;
                }
            } else {
                reader.pos = p;
                dst[dstIdx++] = readVarint32Slow(reader, oldLimit);
                p = reader.pos;
            }
        }
        reader.pos = p;
        target.setSizeAfterAppend(dstIdx);
        reader.popLimit(oldLimit);
    }

    public static void readInt32(ProtoReader reader, Collection<Integer> target) {
        if (target instanceof IntArrayList list) {
            readInt32(reader, list);
            return;
        }
        int oldLimit = reader.pushLengthDelimited();
        try {
            int limit = reader.currentLimit;
            while (reader.pos < limit) {
                target.add(reader.readInt32());
            }
        } catch (Throwable t) {
            reader.currentLimit = oldLimit;
            throw t;
        }
        reader.popLimit(oldLimit);
    }

    public static void readUInt32(ProtoReader reader, IntArrayList target) {
        readInt32(reader, target);
    }

    public static void readUInt32(ProtoReader reader, Collection<Integer> target) {
        readInt32(reader, target);
    }

    public static void readSInt32(ProtoReader reader, IntArrayList target) {
        int oldLimit = reader.pushLengthDelimited();
        int p = reader.pos;
        int limit = reader.currentLimit;
        if (p == limit) {
            reader.popLimit(oldLimit);
            return;
        }
        byte[] buf = reader.buffer;
        int count = countPackedVarints(buf, p, limit);
        try {
            target.ensureCapacityForAppend(count);
        } catch (Throwable t) {
            reader.currentLimit = oldLimit;
            throw t;
        }
        int[] dst = target.rawArray();
        int dstIdx = target.size();
        while (p < limit) {
            byte b = buf[p];
            if (b >= 0) {
                dst[dstIdx++] = ZigZag.decode32(b);
                p++;
            } else if (limit - p >= 2) {
                byte b1 = buf[p + 1];
                if (b1 >= 0) {
                    dst[dstIdx++] = ZigZag.decode32((b & 0x7F) | (b1 << 7));
                    p += 2;
                } else {
                    reader.pos = p;
                    dst[dstIdx++] = ZigZag.decode32(readVarint32Slow(reader, oldLimit));
                    p = reader.pos;
                }
            } else {
                reader.pos = p;
                dst[dstIdx++] = ZigZag.decode32(readVarint32Slow(reader, oldLimit));
                p = reader.pos;
            }
        }
        reader.pos = p;
        target.setSizeAfterAppend(dstIdx);
        reader.popLimit(oldLimit);
    }

    public static void readSInt32(ProtoReader reader, Collection<Integer> target) {
        if (target instanceof IntArrayList list) {
            readSInt32(reader, list);
            return;
        }
        int oldLimit = reader.pushLengthDelimited();
        try {
            int limit = reader.currentLimit;
            while (reader.pos < limit) {
                target.add(reader.readSInt32());
            }
        } catch (Throwable t) {
            reader.currentLimit = oldLimit;
            throw t;
        }
        reader.popLimit(oldLimit);
    }

    public static void readFixed32(ProtoReader reader, IntArrayList target) {
        int oldLimit = reader.pushLengthDelimited();
        int p = reader.pos;
        int limit = reader.currentLimit;
        int rem = limit - p;
        if ((rem & 3) != 0) {
            reader.currentLimit = oldLimit;
            throw fixed32Alignment(rem);
        }
        if (rem == 0) {
            reader.popLimit(oldLimit);
            return;
        }
        int count = rem >>> 2;
        try {
            target.ensureCapacityForAppend(count);
        } catch (Throwable t) {
            reader.currentLimit = oldLimit;
            throw t;
        }
        int[] dst = target.rawArray();
        int dstIdx = target.size();
        byte[] buf = reader.buffer;
        for (int i = 0; i < count; i++) {
            dst[dstIdx + i] = (int) INT_LE.get(buf, p + (i << 2));
        }
        reader.pos = limit;
        target.setSizeAfterAppend(dstIdx + count);
        reader.popLimit(oldLimit);
    }

    public static void readFixed32(ProtoReader reader, Collection<Integer> target) {
        if (target instanceof IntArrayList list) {
            readFixed32(reader, list);
            return;
        }
        int oldLimit = reader.pushLengthDelimited();
        int p = reader.pos;
        int limit = reader.currentLimit;
        int rem = limit - p;
        if ((rem & 3) != 0) {
            reader.currentLimit = oldLimit;
            throw fixed32Alignment(rem);
        }
        if (rem > 0) {
            byte[] buf = reader.buffer;
            try {
                while (p < limit) {
                    target.add((int) INT_LE.get(buf, p));
                    p += 4;
                }
            } catch (Throwable t) {
                reader.currentLimit = oldLimit;
                throw t;
            }
            reader.pos = limit;
        }
        reader.popLimit(oldLimit);
    }

    public static void readSFixed32(ProtoReader reader, IntArrayList target) {
        readFixed32(reader, target);
    }

    public static void readSFixed32(ProtoReader reader, Collection<Integer> target) {
        readFixed32(reader, target);
    }

    public static void readFloat(ProtoReader reader, FloatArrayList target) {
        int oldLimit = reader.pushLengthDelimited();
        int p = reader.pos;
        int limit = reader.currentLimit;
        int rem = limit - p;
        if ((rem & 3) != 0) {
            reader.currentLimit = oldLimit;
            throw fixed32Alignment(rem);
        }
        if (rem == 0) {
            reader.popLimit(oldLimit);
            return;
        }
        int count = rem >>> 2;
        try {
            target.ensureCapacityForAppend(count);
        } catch (Throwable t) {
            reader.currentLimit = oldLimit;
            throw t;
        }
        float[] dst = target.rawArray();
        int dstIdx = target.size();
        byte[] buf = reader.buffer;
        for (int i = 0; i < count; i++) {
            dst[dstIdx + i] = Float.intBitsToFloat((int) INT_LE.get(buf, p + (i << 2)));
        }
        reader.pos = limit;
        target.setSizeAfterAppend(dstIdx + count);
        reader.popLimit(oldLimit);
    }

    public static void readFloat(ProtoReader reader, Collection<Float> target) {
        if (target instanceof FloatArrayList list) {
            readFloat(reader, list);
            return;
        }
        int oldLimit = reader.pushLengthDelimited();
        int p = reader.pos;
        int limit = reader.currentLimit;
        int rem = limit - p;
        if ((rem & 3) != 0) {
            reader.currentLimit = oldLimit;
            throw fixed32Alignment(rem);
        }
        if (rem > 0) {
            byte[] buf = reader.buffer;
            try {
                while (p < limit) {
                    target.add(Float.intBitsToFloat((int) INT_LE.get(buf, p)));
                    p += 4;
                }
            } catch (Throwable t) {
                reader.currentLimit = oldLimit;
                throw t;
            }
            reader.pos = limit;
        }
        reader.popLimit(oldLimit);
    }

    public static void readInt64(ProtoReader reader, LongArrayList target) {
        int oldLimit = reader.pushLengthDelimited();
        int p = reader.pos;
        int limit = reader.currentLimit;
        if (p == limit) {
            reader.popLimit(oldLimit);
            return;
        }
        byte[] buf = reader.buffer;
        int count = countPackedVarints(buf, p, limit);
        try {
            target.ensureCapacityForAppend(count);
        } catch (Throwable t) {
            reader.currentLimit = oldLimit;
            throw t;
        }
        long[] dst = target.rawArray();
        int dstIdx = target.size();
        while (p < limit) {
            byte b = buf[p];
            if (b >= 0) {
                dst[dstIdx++] = b;
                p++;
            } else if (limit - p >= 2) {
                byte b1 = buf[p + 1];
                if (b1 >= 0) {
                    dst[dstIdx++] = (b & 0x7F) | (b1 << 7);
                    p += 2;
                } else {
                    reader.pos = p;
                    dst[dstIdx++] = readVarint64Slow(reader, oldLimit);
                    p = reader.pos;
                }
            } else {
                reader.pos = p;
                dst[dstIdx++] = readVarint64Slow(reader, oldLimit);
                p = reader.pos;
            }
        }
        reader.pos = p;
        target.setSizeAfterAppend(dstIdx);
        reader.popLimit(oldLimit);
    }

    public static void readInt64(ProtoReader reader, Collection<Long> target) {
        if (target instanceof LongArrayList list) {
            readInt64(reader, list);
            return;
        }
        int oldLimit = reader.pushLengthDelimited();
        try {
            int limit = reader.currentLimit;
            while (reader.pos < limit) {
                target.add(reader.readInt64());
            }
        } catch (Throwable t) {
            reader.currentLimit = oldLimit;
            throw t;
        }
        reader.popLimit(oldLimit);
    }

    public static void readUInt64(ProtoReader reader, LongArrayList target) {
        readInt64(reader, target);
    }

    public static void readUInt64(ProtoReader reader, Collection<Long> target) {
        readInt64(reader, target);
    }

    public static void readSInt64(ProtoReader reader, LongArrayList target) {
        int oldLimit = reader.pushLengthDelimited();
        int p = reader.pos;
        int limit = reader.currentLimit;
        if (p == limit) {
            reader.popLimit(oldLimit);
            return;
        }
        byte[] buf = reader.buffer;
        int count = countPackedVarints(buf, p, limit);
        try {
            target.ensureCapacityForAppend(count);
        } catch (Throwable t) {
            reader.currentLimit = oldLimit;
            throw t;
        }
        long[] dst = target.rawArray();
        int dstIdx = target.size();
        while (p < limit) {
            byte b = buf[p];
            if (b >= 0) {
                dst[dstIdx++] = ZigZag.decode64(b);
                p++;
            } else if (limit - p >= 2) {
                byte b1 = buf[p + 1];
                if (b1 >= 0) {
                    dst[dstIdx++] = ZigZag.decode64((b & 0x7F) | (b1 << 7));
                    p += 2;
                } else {
                    reader.pos = p;
                    dst[dstIdx++] = ZigZag.decode64(readVarint64Slow(reader, oldLimit));
                    p = reader.pos;
                }
            } else {
                reader.pos = p;
                dst[dstIdx++] = ZigZag.decode64(readVarint64Slow(reader, oldLimit));
                p = reader.pos;
            }
        }
        reader.pos = p;
        target.setSizeAfterAppend(dstIdx);
        reader.popLimit(oldLimit);
    }

    public static void readSInt64(ProtoReader reader, Collection<Long> target) {
        if (target instanceof LongArrayList list) {
            readSInt64(reader, list);
            return;
        }
        int oldLimit = reader.pushLengthDelimited();
        try {
            int limit = reader.currentLimit;
            while (reader.pos < limit) {
                target.add(reader.readSInt64());
            }
        } catch (Throwable t) {
            reader.currentLimit = oldLimit;
            throw t;
        }
        reader.popLimit(oldLimit);
    }

    public static void readFixed64(ProtoReader reader, LongArrayList target) {
        int oldLimit = reader.pushLengthDelimited();
        int p = reader.pos;
        int limit = reader.currentLimit;
        int rem = limit - p;
        if ((rem & 7) != 0) {
            reader.currentLimit = oldLimit;
            throw fixed64Alignment(rem);
        }
        if (rem == 0) {
            reader.popLimit(oldLimit);
            return;
        }
        int count = rem >>> 3;
        try {
            target.ensureCapacityForAppend(count);
        } catch (Throwable t) {
            reader.currentLimit = oldLimit;
            throw t;
        }
        long[] dst = target.rawArray();
        int dstIdx = target.size();
        byte[] buf = reader.buffer;
        for (int i = 0; i < count; i++) {
            dst[dstIdx + i] = (long) LONG_LE.get(buf, p + (i << 3));
        }
        reader.pos = limit;
        target.setSizeAfterAppend(dstIdx + count);
        reader.popLimit(oldLimit);
    }

    public static void readFixed64(ProtoReader reader, Collection<Long> target) {
        if (target instanceof LongArrayList list) {
            readFixed64(reader, list);
            return;
        }
        int oldLimit = reader.pushLengthDelimited();
        int p = reader.pos;
        int limit = reader.currentLimit;
        int rem = limit - p;
        if ((rem & 7) != 0) {
            reader.currentLimit = oldLimit;
            throw fixed64Alignment(rem);
        }
        if (rem > 0) {
            byte[] buf = reader.buffer;
            try {
                while (p < limit) {
                    target.add((long) LONG_LE.get(buf, p));
                    p += 8;
                }
            } catch (Throwable t) {
                reader.currentLimit = oldLimit;
                throw t;
            }
            reader.pos = limit;
        }
        reader.popLimit(oldLimit);
    }

    public static void readSFixed64(ProtoReader reader, LongArrayList target) {
        readFixed64(reader, target);
    }

    public static void readSFixed64(ProtoReader reader, Collection<Long> target) {
        readFixed64(reader, target);
    }

    public static void readDouble(ProtoReader reader, DoubleArrayList target) {
        int oldLimit = reader.pushLengthDelimited();
        int p = reader.pos;
        int limit = reader.currentLimit;
        int rem = limit - p;
        if ((rem & 7) != 0) {
            reader.currentLimit = oldLimit;
            throw fixed64Alignment(rem);
        }
        if (rem == 0) {
            reader.popLimit(oldLimit);
            return;
        }
        int count = rem >>> 3;
        try {
            target.ensureCapacityForAppend(count);
        } catch (Throwable t) {
            reader.currentLimit = oldLimit;
            throw t;
        }
        double[] dst = target.rawArray();
        int dstIdx = target.size();
        byte[] buf = reader.buffer;
        for (int i = 0; i < count; i++) {
            dst[dstIdx + i] = Double.longBitsToDouble((long) LONG_LE.get(buf, p + (i << 3)));
        }
        reader.pos = limit;
        target.setSizeAfterAppend(dstIdx + count);
        reader.popLimit(oldLimit);
    }

    public static void readDouble(ProtoReader reader, Collection<Double> target) {
        if (target instanceof DoubleArrayList list) {
            readDouble(reader, list);
            return;
        }
        int oldLimit = reader.pushLengthDelimited();
        int p = reader.pos;
        int limit = reader.currentLimit;
        int rem = limit - p;
        if ((rem & 7) != 0) {
            reader.currentLimit = oldLimit;
            throw fixed64Alignment(rem);
        }
        if (rem > 0) {
            byte[] buf = reader.buffer;
            try {
                while (p < limit) {
                    target.add(Double.longBitsToDouble((long) LONG_LE.get(buf, p)));
                    p += 8;
                }
            } catch (Throwable t) {
                reader.currentLimit = oldLimit;
                throw t;
            }
            reader.pos = limit;
        }
        reader.popLimit(oldLimit);
    }

    public static void readBool(ProtoReader reader, BooleanArrayList target) {
        int oldLimit = reader.pushLengthDelimited();
        int p = reader.pos;
        int limit = reader.currentLimit;
        if (p == limit) {
            reader.popLimit(oldLimit);
            return;
        }
        byte[] buf = reader.buffer;
        int count = countPackedVarints(buf, p, limit);
        try {
            target.ensureCapacityForAppend(count);
        } catch (Throwable t) {
            reader.currentLimit = oldLimit;
            throw t;
        }
        boolean[] dst = target.rawArray();
        int dstIdx = target.size();
        while (p < limit) {
            byte b = buf[p];
            if (b >= 0) {
                dst[dstIdx++] = b != 0;
                p++;
            } else {
                reader.pos = p;
                dst[dstIdx++] = readVarint64Slow(reader, oldLimit) != 0L;
                p = reader.pos;
            }
        }
        reader.pos = p;
        target.setSizeAfterAppend(dstIdx);
        reader.popLimit(oldLimit);
    }

    public static void readBool(ProtoReader reader, Collection<Boolean> target) {
        if (target instanceof BooleanArrayList list) {
            readBool(reader, list);
            return;
        }
        int oldLimit = reader.pushLengthDelimited();
        try {
            int limit = reader.currentLimit;
            while (reader.pos < limit) {
                target.add(reader.readBool());
            }
        } catch (Throwable t) {
            reader.currentLimit = oldLimit;
            throw t;
        }
        reader.popLimit(oldLimit);
    }

    // ---- Bulk packed size ----

    public static int sizeInt32(int[] values) {
        return sizeInt32(values, values.length);
    }

    public static int sizeInt32(IntArrayList values) {
        return sizeInt32(values.rawArray(), values.size());
    }

    public static int sizeInt32(Collection<Integer> values, String fieldName) {
        if (values instanceof IntArrayList list) {
            return sizeInt32(list.rawArray(), list.size());
        }
        return sizeInt32Boxed(values, fieldName);
    }

    private static int sizeInt32(int[] src, int n) {
        int packed = 0;
        for (int i = 0; i < n; i++) {
            packed += CodedSize.int32(src[i]);
        }
        return packed;
    }

    private static int sizeInt32Boxed(Collection<Integer> values, String fieldName) {
        int packed = 0;
        if (values instanceof List<Integer> list && list instanceof RandomAccess) {
            for (int i = 0, n = list.size(); i < n; i++) {
                Integer item = list.get(i);
                if (item == null) {
                    throw nullElement(fieldName);
                }
                packed += CodedSize.int32(item);
            }
        } else {
            for (Integer item : values) {
                if (item == null) {
                    throw nullElement(fieldName);
                }
                packed += CodedSize.int32(item);
            }
        }
        return packed;
    }

    public static int sizeUInt32(int[] values) {
        return sizeUInt32(values, values.length);
    }

    public static int sizeUInt32(IntArrayList values) {
        return sizeUInt32(values.rawArray(), values.size());
    }

    public static int sizeUInt32(Collection<Integer> values, String fieldName) {
        if (values instanceof IntArrayList list) {
            return sizeUInt32(list.rawArray(), list.size());
        }
        return sizeUInt32Boxed(values, fieldName);
    }

    private static int sizeUInt32(int[] src, int n) {
        int packed = 0;
        for (int i = 0; i < n; i++) {
            packed += CodedSize.uint32(src[i]);
        }
        return packed;
    }

    private static int sizeUInt32Boxed(Collection<Integer> values, String fieldName) {
        int packed = 0;
        if (values instanceof List<Integer> list && list instanceof RandomAccess) {
            for (int i = 0, n = list.size(); i < n; i++) {
                Integer item = list.get(i);
                if (item == null) {
                    throw nullElement(fieldName);
                }
                packed += CodedSize.uint32(item);
            }
        } else {
            for (Integer item : values) {
                if (item == null) {
                    throw nullElement(fieldName);
                }
                packed += CodedSize.uint32(item);
            }
        }
        return packed;
    }

    public static int sizeSInt32(int[] values) {
        return sizeSInt32(values, values.length);
    }

    public static int sizeSInt32(IntArrayList values) {
        return sizeSInt32(values.rawArray(), values.size());
    }

    public static int sizeSInt32(Collection<Integer> values, String fieldName) {
        if (values instanceof IntArrayList list) {
            return sizeSInt32(list.rawArray(), list.size());
        }
        return sizeSInt32Boxed(values, fieldName);
    }

    private static int sizeSInt32(int[] src, int n) {
        int packed = 0;
        for (int i = 0; i < n; i++) {
            packed += CodedSize.sint32(src[i]);
        }
        return packed;
    }

    private static int sizeSInt32Boxed(Collection<Integer> values, String fieldName) {
        int packed = 0;
        if (values instanceof List<Integer> list && list instanceof RandomAccess) {
            for (int i = 0, n = list.size(); i < n; i++) {
                Integer item = list.get(i);
                if (item == null) {
                    throw nullElement(fieldName);
                }
                packed += CodedSize.sint32(item);
            }
        } else {
            for (Integer item : values) {
                if (item == null) {
                    throw nullElement(fieldName);
                }
                packed += CodedSize.sint32(item);
            }
        }
        return packed;
    }

    public static int sizeInt64(long[] values) {
        return sizeInt64(values, values.length);
    }

    public static int sizeInt64(LongArrayList values) {
        return sizeInt64(values.rawArray(), values.size());
    }

    public static int sizeInt64(Collection<Long> values, String fieldName) {
        if (values instanceof LongArrayList list) {
            return sizeInt64(list.rawArray(), list.size());
        }
        return sizeInt64Boxed(values, fieldName);
    }

    private static int sizeInt64(long[] src, int n) {
        int packed = 0;
        for (int i = 0; i < n; i++) {
            packed += CodedSize.uint64(src[i]);
        }
        return packed;
    }

    private static int sizeInt64Boxed(Collection<Long> values, String fieldName) {
        int packed = 0;
        if (values instanceof List<Long> list && list instanceof RandomAccess) {
            for (int i = 0, n = list.size(); i < n; i++) {
                Long item = list.get(i);
                if (item == null) {
                    throw nullElement(fieldName);
                }
                packed += CodedSize.uint64(item);
            }
        } else {
            for (Long item : values) {
                if (item == null) {
                    throw nullElement(fieldName);
                }
                packed += CodedSize.uint64(item);
            }
        }
        return packed;
    }

    public static int sizeUInt64(long[] values) {
        return sizeInt64(values);
    }

    public static int sizeUInt64(LongArrayList values) {
        return sizeInt64(values);
    }

    public static int sizeUInt64(Collection<Long> values, String fieldName) {
        return sizeInt64(values, fieldName);
    }

    public static int sizeSInt64(long[] values) {
        return sizeSInt64(values, values.length);
    }

    public static int sizeSInt64(LongArrayList values) {
        return sizeSInt64(values.rawArray(), values.size());
    }

    public static int sizeSInt64(Collection<Long> values, String fieldName) {
        if (values instanceof LongArrayList list) {
            return sizeSInt64(list.rawArray(), list.size());
        }
        return sizeSInt64Boxed(values, fieldName);
    }

    private static int sizeSInt64(long[] src, int n) {
        int packed = 0;
        for (int i = 0; i < n; i++) {
            packed += CodedSize.sint64(src[i]);
        }
        return packed;
    }

    private static int sizeSInt64Boxed(Collection<Long> values, String fieldName) {
        int packed = 0;
        if (values instanceof List<Long> list && list instanceof RandomAccess) {
            for (int i = 0, n = list.size(); i < n; i++) {
                Long item = list.get(i);
                if (item == null) {
                    throw nullElement(fieldName);
                }
                packed += CodedSize.sint64(item);
            }
        } else {
            for (Long item : values) {
                if (item == null) {
                    throw nullElement(fieldName);
                }
                packed += CodedSize.sint64(item);
            }
        }
        return packed;
    }

    public static int sizeFixed32(int[] values) {
        return values.length << 2;
    }

    public static int sizeFixed32(IntArrayList values) {
        return values.size() << 2;
    }

    public static int sizeFixed32(Collection<Integer> values, String fieldName) {
        if (!(values instanceof IntArrayList)) {
            checkNoNulls(values, fieldName);
        }
        return values.size() << 2;
    }

    public static int sizeSFixed32(int[] values) {
        return values.length << 2;
    }

    public static int sizeSFixed32(IntArrayList values) {
        return values.size() << 2;
    }

    public static int sizeSFixed32(Collection<Integer> values, String fieldName) {
        return sizeFixed32(values, fieldName);
    }

    public static int sizeFloat(float[] values) {
        return values.length << 2;
    }

    public static int sizeFloat(FloatArrayList values) {
        return values.size() << 2;
    }

    public static int sizeFloat(Collection<Float> values, String fieldName) {
        if (!(values instanceof FloatArrayList)) {
            checkNoNulls(values, fieldName);
        }
        return values.size() << 2;
    }

    public static int sizeFixed64(long[] values) {
        return values.length << 3;
    }

    public static int sizeFixed64(LongArrayList values) {
        return values.size() << 3;
    }

    public static int sizeFixed64(Collection<Long> values, String fieldName) {
        if (!(values instanceof LongArrayList)) {
            checkNoNulls(values, fieldName);
        }
        return values.size() << 3;
    }

    public static int sizeSFixed64(long[] values) {
        return values.length << 3;
    }

    public static int sizeSFixed64(LongArrayList values) {
        return values.size() << 3;
    }

    public static int sizeSFixed64(Collection<Long> values, String fieldName) {
        return sizeFixed64(values, fieldName);
    }

    public static int sizeDouble(double[] values) {
        return values.length << 3;
    }

    public static int sizeDouble(DoubleArrayList values) {
        return values.size() << 3;
    }

    public static int sizeDouble(Collection<Double> values, String fieldName) {
        if (!(values instanceof DoubleArrayList)) {
            checkNoNulls(values, fieldName);
        }
        return values.size() << 3;
    }

    public static int sizeBool(boolean[] values) {
        return values.length;
    }

    public static int sizeBool(BooleanArrayList values) {
        return values.size();
    }

    public static int sizeBool(Collection<Boolean> values, String fieldName) {
        if (!(values instanceof BooleanArrayList)) {
            checkNoNulls(values, fieldName);
        }
        return values.size();
    }

    // ---- Bulk packed write ----

    public static void writeInt32(ProtoWriter writer, int[] values) {
        writeInt32(writer, values, values.length);
    }

    public static void writeInt32(ProtoWriter writer, IntArrayList values) {
        writeInt32(writer, values.rawArray(), values.size());
    }

    public static void writeInt32(ProtoWriter writer, Collection<Integer> values, String fieldName) {
        if (values instanceof IntArrayList list) {
            writeInt32(writer, list.rawArray(), list.size());
            return;
        }
        writeInt32Boxed(writer, values, fieldName);
    }

    private static void writeInt32(ProtoWriter writer, int[] src, int n) {
        byte[] buf = writer.buffer;
        int p = writer.pos;
        int limit = buf.length;
        for (int i = 0; i < n; i++) {
            int v = src[i];
            if ((v & ~0x7F) == 0 && p < limit) {
                buf[p++] = (byte) v;
            } else if ((v & ~0x3FFF) == 0 && limit - p >= 2) {
                SHORT_LE.set(buf, p, (short) (((v & 0x7F) | 0x80) | ((v >>> 7) << 8)));
                p += 2;
            } else {
                writer.pos = p;
                if (v >= 0) {
                    writer.writeUInt32NoTagSlow(v);
                } else {
                    writer.writeUInt64NoTagSlow(v);
                }
                buf = writer.buffer;
                p = writer.pos;
                limit = buf.length;
            }
        }
        writer.pos = p;
    }

    private static void writeInt32Boxed(ProtoWriter writer, Collection<Integer> values, String fieldName) {
        if (values instanceof List<Integer> list && list instanceof RandomAccess) {
            for (int i = 0, n = list.size(); i < n; i++) {
                Integer item = list.get(i);
                if (item == null) {
                    throw nullElement(fieldName);
                }
                writer.writeInt32NoTag(item);
            }
        } else {
            for (Integer item : values) {
                if (item == null) {
                    throw nullElement(fieldName);
                }
                writer.writeInt32NoTag(item);
            }
        }
    }

    public static void writeUInt32(ProtoWriter writer, int[] values) {
        writeUInt32(writer, values, values.length);
    }

    public static void writeUInt32(ProtoWriter writer, IntArrayList values) {
        writeUInt32(writer, values.rawArray(), values.size());
    }

    public static void writeUInt32(ProtoWriter writer, Collection<Integer> values, String fieldName) {
        if (values instanceof IntArrayList list) {
            writeUInt32(writer, list.rawArray(), list.size());
            return;
        }
        writeUInt32Boxed(writer, values, fieldName);
    }

    private static void writeUInt32(ProtoWriter writer, int[] src, int n) {
        byte[] buf = writer.buffer;
        int p = writer.pos;
        int limit = buf.length;
        for (int i = 0; i < n; i++) {
            int v = src[i];
            if ((v & ~0x7F) == 0 && p < limit) {
                buf[p++] = (byte) v;
            } else if ((v & ~0x3FFF) == 0 && limit - p >= 2) {
                SHORT_LE.set(buf, p, (short) (((v & 0x7F) | 0x80) | ((v >>> 7) << 8)));
                p += 2;
            } else {
                writer.pos = p;
                writer.writeUInt32NoTagSlow(v);
                buf = writer.buffer;
                p = writer.pos;
                limit = buf.length;
            }
        }
        writer.pos = p;
    }

    private static void writeUInt32Boxed(ProtoWriter writer, Collection<Integer> values, String fieldName) {
        if (values instanceof List<Integer> list && list instanceof RandomAccess) {
            for (int i = 0, n = list.size(); i < n; i++) {
                Integer item = list.get(i);
                if (item == null) {
                    throw nullElement(fieldName);
                }
                writer.writeUInt32NoTag(item);
            }
        } else {
            for (Integer item : values) {
                if (item == null) {
                    throw nullElement(fieldName);
                }
                writer.writeUInt32NoTag(item);
            }
        }
    }

    public static void writeSInt32(ProtoWriter writer, int[] values) {
        writeSInt32(writer, values, values.length);
    }

    public static void writeSInt32(ProtoWriter writer, IntArrayList values) {
        writeSInt32(writer, values.rawArray(), values.size());
    }

    public static void writeSInt32(ProtoWriter writer, Collection<Integer> values, String fieldName) {
        if (values instanceof IntArrayList list) {
            writeSInt32(writer, list.rawArray(), list.size());
            return;
        }
        writeSInt32Boxed(writer, values, fieldName);
    }

    private static void writeSInt32(ProtoWriter writer, int[] src, int n) {
        byte[] buf = writer.buffer;
        int p = writer.pos;
        int limit = buf.length;
        for (int i = 0; i < n; i++) {
            int v = ZigZag.encode32(src[i]);
            if ((v & ~0x7F) == 0 && p < limit) {
                buf[p++] = (byte) v;
            } else if ((v & ~0x3FFF) == 0 && limit - p >= 2) {
                SHORT_LE.set(buf, p, (short) (((v & 0x7F) | 0x80) | ((v >>> 7) << 8)));
                p += 2;
            } else {
                writer.pos = p;
                writer.writeUInt32NoTagSlow(v);
                buf = writer.buffer;
                p = writer.pos;
                limit = buf.length;
            }
        }
        writer.pos = p;
    }

    private static void writeSInt32Boxed(ProtoWriter writer, Collection<Integer> values, String fieldName) {
        if (values instanceof List<Integer> list && list instanceof RandomAccess) {
            for (int i = 0, n = list.size(); i < n; i++) {
                Integer item = list.get(i);
                if (item == null) {
                    throw nullElement(fieldName);
                }
                writer.writeSInt32NoTag(item);
            }
        } else {
            for (Integer item : values) {
                if (item == null) {
                    throw nullElement(fieldName);
                }
                writer.writeSInt32NoTag(item);
            }
        }
    }

    public static void writeFixed32(ProtoWriter writer, int[] values) {
        writeFixed32(writer, values, values.length);
    }

    public static void writeFixed32(ProtoWriter writer, IntArrayList values) {
        writeFixed32(writer, values.rawArray(), values.size());
    }

    public static void writeFixed32(ProtoWriter writer, Collection<Integer> values, String fieldName) {
        if (values instanceof IntArrayList list) {
            writeFixed32(writer, list.rawArray(), list.size());
            return;
        }
        writeFixed32Boxed(writer, values, fieldName);
    }

    private static void writeFixed32(ProtoWriter writer, int[] src, int n) {
        if (n == 0) {
            return;
        }
        int byteLen = checkedFixed32Bytes(n);
        byte[] buf = ensureWritable(writer, byteLen);
        int p = writer.pos;
        for (int i = 0; i < n; i++) {
            INT_LE.set(buf, p + (i << 2), src[i]);
        }
        writer.pos = p + byteLen;
    }

    private static void writeFixed32Boxed(ProtoWriter writer, Collection<Integer> values, String fieldName) {
        int n = values.size();
        if (n == 0) {
            return;
        }
        int byteLen = checkedFixed32Bytes(n);
        byte[] buf = ensureWritable(writer, byteLen);
        int p = writer.pos;
        if (values instanceof List<Integer> list && list instanceof RandomAccess) {
            for (int i = 0; i < n; i++) {
                Integer item = list.get(i);
                if (item == null) {
                    throw nullElement(fieldName);
                }
                INT_LE.set(buf, p + (i << 2), item);
            }
            writer.pos = p + byteLen;
        } else {
            int cur = p;
            for (Integer item : values) {
                if (item == null) {
                    throw nullElement(fieldName);
                }
                INT_LE.set(buf, cur, item);
                cur += 4;
            }
            writer.pos = cur;
        }
    }

    public static void writeSFixed32(ProtoWriter writer, int[] values) {
        writeFixed32(writer, values);
    }

    public static void writeSFixed32(ProtoWriter writer, IntArrayList values) {
        writeFixed32(writer, values);
    }

    public static void writeSFixed32(ProtoWriter writer, Collection<Integer> values, String fieldName) {
        writeFixed32(writer, values, fieldName);
    }

    public static void writeFloat(ProtoWriter writer, float[] values) {
        writeFloat(writer, values, values.length);
    }

    public static void writeFloat(ProtoWriter writer, FloatArrayList values) {
        writeFloat(writer, values.rawArray(), values.size());
    }

    public static void writeFloat(ProtoWriter writer, Collection<Float> values, String fieldName) {
        if (values instanceof FloatArrayList list) {
            writeFloat(writer, list.rawArray(), list.size());
            return;
        }
        writeFloatBoxed(writer, values, fieldName);
    }

    private static void writeFloat(ProtoWriter writer, float[] src, int n) {
        if (n == 0) {
            return;
        }
        int byteLen = checkedFixed32Bytes(n);
        byte[] buf = ensureWritable(writer, byteLen);
        int p = writer.pos;
        for (int i = 0; i < n; i++) {
            INT_LE.set(buf, p + (i << 2), Float.floatToRawIntBits(src[i]));
        }
        writer.pos = p + byteLen;
    }

    private static void writeFloatBoxed(ProtoWriter writer, Collection<Float> values, String fieldName) {
        int n = values.size();
        if (n == 0) {
            return;
        }
        int byteLen = checkedFixed32Bytes(n);
        byte[] buf = ensureWritable(writer, byteLen);
        int p = writer.pos;
        if (values instanceof List<Float> list && list instanceof RandomAccess) {
            for (int i = 0; i < n; i++) {
                Float item = list.get(i);
                if (item == null) {
                    throw nullElement(fieldName);
                }
                INT_LE.set(buf, p + (i << 2), Float.floatToRawIntBits(item));
            }
            writer.pos = p + byteLen;
        } else {
            int cur = p;
            for (Float item : values) {
                if (item == null) {
                    throw nullElement(fieldName);
                }
                INT_LE.set(buf, cur, Float.floatToRawIntBits(item));
                cur += 4;
            }
            writer.pos = cur;
        }
    }

    public static void writeInt64(ProtoWriter writer, long[] values) {
        writeInt64(writer, values, values.length);
    }

    public static void writeInt64(ProtoWriter writer, LongArrayList values) {
        writeInt64(writer, values.rawArray(), values.size());
    }

    public static void writeInt64(ProtoWriter writer, Collection<Long> values, String fieldName) {
        if (values instanceof LongArrayList list) {
            writeInt64(writer, list.rawArray(), list.size());
            return;
        }
        writeInt64Boxed(writer, values, fieldName);
    }

    private static void writeInt64(ProtoWriter writer, long[] src, int n) {
        byte[] buf = writer.buffer;
        int p = writer.pos;
        int limit = buf.length;
        for (int i = 0; i < n; i++) {
            long v = src[i];
            if ((v & ~0x7FL) == 0L && p < limit) {
                buf[p++] = (byte) v;
            } else if ((v & ~0x3FFFL) == 0L && limit - p >= 2) {
                int iv = (int) v;
                SHORT_LE.set(buf, p, (short) (((iv & 0x7F) | 0x80) | ((iv >>> 7) << 8)));
                p += 2;
            } else {
                writer.pos = p;
                writer.writeUInt64NoTagSlow(v);
                buf = writer.buffer;
                p = writer.pos;
                limit = buf.length;
            }
        }
        writer.pos = p;
    }

    private static void writeInt64Boxed(ProtoWriter writer, Collection<Long> values, String fieldName) {
        if (values instanceof List<Long> list && list instanceof RandomAccess) {
            for (int i = 0, n = list.size(); i < n; i++) {
                Long item = list.get(i);
                if (item == null) {
                    throw nullElement(fieldName);
                }
                writer.writeUInt64NoTag(item);
            }
        } else {
            for (Long item : values) {
                if (item == null) {
                    throw nullElement(fieldName);
                }
                writer.writeUInt64NoTag(item);
            }
        }
    }

    public static void writeUInt64(ProtoWriter writer, long[] values) {
        writeInt64(writer, values);
    }

    public static void writeUInt64(ProtoWriter writer, LongArrayList values) {
        writeInt64(writer, values);
    }

    public static void writeUInt64(ProtoWriter writer, Collection<Long> values, String fieldName) {
        writeInt64(writer, values, fieldName);
    }

    public static void writeSInt64(ProtoWriter writer, long[] values) {
        writeSInt64(writer, values, values.length);
    }

    public static void writeSInt64(ProtoWriter writer, LongArrayList values) {
        writeSInt64(writer, values.rawArray(), values.size());
    }

    public static void writeSInt64(ProtoWriter writer, Collection<Long> values, String fieldName) {
        if (values instanceof LongArrayList list) {
            writeSInt64(writer, list.rawArray(), list.size());
            return;
        }
        writeSInt64Boxed(writer, values, fieldName);
    }

    private static void writeSInt64(ProtoWriter writer, long[] src, int n) {
        byte[] buf = writer.buffer;
        int p = writer.pos;
        int limit = buf.length;
        for (int i = 0; i < n; i++) {
            long v = ZigZag.encode64(src[i]);
            if ((v & ~0x7FL) == 0L && p < limit) {
                buf[p++] = (byte) v;
            } else if ((v & ~0x3FFFL) == 0L && limit - p >= 2) {
                int iv = (int) v;
                SHORT_LE.set(buf, p, (short) (((iv & 0x7F) | 0x80) | ((iv >>> 7) << 8)));
                p += 2;
            } else {
                writer.pos = p;
                writer.writeUInt64NoTagSlow(v);
                buf = writer.buffer;
                p = writer.pos;
                limit = buf.length;
            }
        }
        writer.pos = p;
    }

    private static void writeSInt64Boxed(ProtoWriter writer, Collection<Long> values, String fieldName) {
        if (values instanceof List<Long> list && list instanceof RandomAccess) {
            for (int i = 0, n = list.size(); i < n; i++) {
                Long item = list.get(i);
                if (item == null) {
                    throw nullElement(fieldName);
                }
                writer.writeSInt64NoTag(item);
            }
        } else {
            for (Long item : values) {
                if (item == null) {
                    throw nullElement(fieldName);
                }
                writer.writeSInt64NoTag(item);
            }
        }
    }

    public static void writeFixed64(ProtoWriter writer, long[] values) {
        writeFixed64(writer, values, values.length);
    }

    public static void writeFixed64(ProtoWriter writer, LongArrayList values) {
        writeFixed64(writer, values.rawArray(), values.size());
    }

    public static void writeFixed64(ProtoWriter writer, Collection<Long> values, String fieldName) {
        if (values instanceof LongArrayList list) {
            writeFixed64(writer, list.rawArray(), list.size());
            return;
        }
        writeFixed64Boxed(writer, values, fieldName);
    }

    private static void writeFixed64(ProtoWriter writer, long[] src, int n) {
        if (n == 0) {
            return;
        }
        int byteLen = checkedFixed64Bytes(n);
        byte[] buf = ensureWritable(writer, byteLen);
        int p = writer.pos;
        for (int i = 0; i < n; i++) {
            LONG_LE.set(buf, p + (i << 3), src[i]);
        }
        writer.pos = p + byteLen;
    }

    private static void writeFixed64Boxed(ProtoWriter writer, Collection<Long> values, String fieldName) {
        int n = values.size();
        if (n == 0) {
            return;
        }
        int byteLen = checkedFixed64Bytes(n);
        byte[] buf = ensureWritable(writer, byteLen);
        int p = writer.pos;
        if (values instanceof List<Long> list && list instanceof RandomAccess) {
            for (int i = 0; i < n; i++) {
                Long item = list.get(i);
                if (item == null) {
                    throw nullElement(fieldName);
                }
                LONG_LE.set(buf, p + (i << 3), item);
            }
            writer.pos = p + byteLen;
        } else {
            int cur = p;
            for (Long item : values) {
                if (item == null) {
                    throw nullElement(fieldName);
                }
                LONG_LE.set(buf, cur, item);
                cur += 8;
            }
            writer.pos = cur;
        }
    }

    public static void writeSFixed64(ProtoWriter writer, long[] values) {
        writeFixed64(writer, values);
    }

    public static void writeSFixed64(ProtoWriter writer, LongArrayList values) {
        writeFixed64(writer, values);
    }

    public static void writeSFixed64(ProtoWriter writer, Collection<Long> values, String fieldName) {
        writeFixed64(writer, values, fieldName);
    }

    public static void writeDouble(ProtoWriter writer, double[] values) {
        writeDouble(writer, values, values.length);
    }

    public static void writeDouble(ProtoWriter writer, DoubleArrayList values) {
        writeDouble(writer, values.rawArray(), values.size());
    }

    public static void writeDouble(ProtoWriter writer, Collection<Double> values, String fieldName) {
        if (values instanceof DoubleArrayList list) {
            writeDouble(writer, list.rawArray(), list.size());
            return;
        }
        writeDoubleBoxed(writer, values, fieldName);
    }

    private static void writeDouble(ProtoWriter writer, double[] src, int n) {
        if (n == 0) {
            return;
        }
        int byteLen = checkedFixed64Bytes(n);
        byte[] buf = ensureWritable(writer, byteLen);
        int p = writer.pos;
        for (int i = 0; i < n; i++) {
            LONG_LE.set(buf, p + (i << 3), Double.doubleToRawLongBits(src[i]));
        }
        writer.pos = p + byteLen;
    }

    private static void writeDoubleBoxed(ProtoWriter writer, Collection<Double> values, String fieldName) {
        int n = values.size();
        if (n == 0) {
            return;
        }
        int byteLen = checkedFixed64Bytes(n);
        byte[] buf = ensureWritable(writer, byteLen);
        int p = writer.pos;
        if (values instanceof List<Double> list && list instanceof RandomAccess) {
            for (int i = 0; i < n; i++) {
                Double item = list.get(i);
                if (item == null) {
                    throw nullElement(fieldName);
                }
                LONG_LE.set(buf, p + (i << 3), Double.doubleToRawLongBits(item));
            }
            writer.pos = p + byteLen;
        } else {
            int cur = p;
            for (Double item : values) {
                if (item == null) {
                    throw nullElement(fieldName);
                }
                LONG_LE.set(buf, cur, Double.doubleToRawLongBits(item));
                cur += 8;
            }
            writer.pos = cur;
        }
    }

    public static void writeBool(ProtoWriter writer, boolean[] values) {
        writeBool(writer, values, values.length);
    }

    public static void writeBool(ProtoWriter writer, BooleanArrayList values) {
        writeBool(writer, values.rawArray(), values.size());
    }

    public static void writeBool(ProtoWriter writer, Collection<Boolean> values, String fieldName) {
        if (values instanceof BooleanArrayList list) {
            writeBool(writer, list.rawArray(), list.size());
            return;
        }
        writeBoolBoxed(writer, values, fieldName);
    }

    private static void writeBool(ProtoWriter writer, boolean[] src, int n) {
        if (n == 0) {
            return;
        }
        byte[] buf = ensureWritable(writer, n);
        int p = writer.pos;
        for (int i = 0; i < n; i++) {
            buf[p + i] = (byte) (src[i] ? 1 : 0);
        }
        writer.pos = p + n;
    }

    private static void writeBoolBoxed(ProtoWriter writer, Collection<Boolean> values, String fieldName) {
        int n = values.size();
        if (n == 0) {
            return;
        }
        byte[] buf = ensureWritable(writer, n);
        int p = writer.pos;
        if (values instanceof List<Boolean> list && list instanceof RandomAccess) {
            for (int i = 0; i < n; i++) {
                Boolean item = list.get(i);
                if (item == null) {
                    throw nullElement(fieldName);
                }
                buf[p + i] = (byte) (item ? 1 : 0);
            }
            writer.pos = p + n;
        } else {
            int cur = p;
            for (Boolean item : values) {
                if (item == null) {
                    throw nullElement(fieldName);
                }
                buf[cur++] = (byte) (item ? 1 : 0);
            }
            writer.pos = cur;
        }
    }

    // ---- Shared helpers ----

    private static int readVarint32Slow(ProtoReader reader, int oldLimit) {
        try {
            return reader.readRawVarint32Slow();
        } catch (Throwable t) {
            reader.currentLimit = oldLimit;
            throw t;
        }
    }

    private static long readVarint64Slow(ProtoReader reader, int oldLimit) {
        try {
            return reader.readRawVarint64Slow();
        } catch (Throwable t) {
            reader.currentLimit = oldLimit;
            throw t;
        }
    }

    private static byte[] ensureWritable(ProtoWriter writer, int byteLen) {
        byte[] buf = writer.buffer;
        if (byteLen > buf.length - writer.pos) {
            writer.require(byteLen);
            buf = writer.buffer;
        }
        return buf;
    }

    private static void checkNoNulls(Collection<?> values, String fieldName) {
        if (values instanceof List<?> list && list instanceof RandomAccess) {
            for (int i = 0, n = list.size(); i < n; i++) {
                if (list.get(i) == null) {
                    throw nullElement(fieldName);
                }
            }
        } else {
            for (Object item : values) {
                if (item == null) {
                    throw nullElement(fieldName);
                }
            }
        }
    }

    private static int checkedFixed32Bytes(int count) {
        if (count > (Integer.MAX_VALUE >>> 2)) {
            throw ProtoException.encodeError("packed fixed32 size overflow: " + count);
        }
        return count << 2;
    }

    private static int checkedFixed64Bytes(int count) {
        if (count > (Integer.MAX_VALUE >>> 3)) {
            throw ProtoException.encodeError("packed fixed64 size overflow: " + count);
        }
        return count << 3;
    }

    private static ProtoException fixed32Alignment(int rem) {
        return ProtoException.truncated("packed fixed32 length " + rem + " is not a multiple of 4");
    }

    private static ProtoException fixed64Alignment(int rem) {
        return ProtoException.truncated("packed fixed64 length " + rem + " is not a multiple of 8");
    }

    private static ProtoException nullElement(String fieldName) {
        return ProtoException.encodeError("null element in field " + fieldName);
    }
}

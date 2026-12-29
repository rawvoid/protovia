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
import io.github.rawvoid.protovia.collect.CollectSpi;
import io.github.rawvoid.protovia.collect.DoubleArrayList;
import io.github.rawvoid.protovia.collect.FloatArrayList;
import io.github.rawvoid.protovia.collect.IntArrayList;
import io.github.rawvoid.protovia.collect.LongArrayList;

import java.util.Collection;
import java.util.List;
import java.util.RandomAccess;

import static io.github.rawvoid.protovia.wire.PackedWire.nullElement;
import static io.github.rawvoid.protovia.wire.WireVarHandles.INT_LE;
import static io.github.rawvoid.protovia.wire.WireVarHandles.LONG_LE;
import static io.github.rawvoid.protovia.wire.WireVarHandles.SHORT_LE;

/**
 * Bulk packed-repeated scalar encode kernels backing {@link PackedWire}.
 *
 * @author Rawvoid
 */
final class PackedWireWriter {

    private PackedWireWriter() {
    }

    static void writeInt32(ProtoWriter writer, int[] values) {
        writeInt32(writer, values, values.length);
    }

    static void writeInt32(ProtoWriter writer, IntArrayList values) {
        writeInt32(writer, CollectSpi.rawArray(values), values.size());
    }

    static void writeInt32(ProtoWriter writer, Collection<Integer> values, String fieldName) {
        if (values instanceof IntArrayList list) {
            writeInt32(writer, CollectSpi.rawArray(list), list.size());
            return;
        }
        writeInt32Boxed(writer, values, fieldName);
    }

    private static void writeInt32(ProtoWriter writer, int[] src, int n) {
        byte[] buf = writer.buffer;
        int p = writer.pos;
        int safeLimit = buf.length - 10;
        int i = 0;
        while (i < n && p <= safeLimit) {
            int v = src[i++];
            if ((v & ~0x7F) == 0) {
                buf[p++] = (byte) v;
            } else if ((v & ~0x3FFF) == 0) {
                SHORT_LE.set(buf, p, (short) (((v & 0x7F) | 0x80) | ((v >>> 7) << 8)));
                p += 2;
            } else {
                p = writeInt32Multi(buf, p, v);
            }
        }
        writer.pos = p;
        while (i < n) {
            writer.writeInt32NoTag(src[i++]);
        }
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

    static void writeUInt32(ProtoWriter writer, int[] values) {
        writeUInt32(writer, values, values.length);
    }

    static void writeUInt32(ProtoWriter writer, IntArrayList values) {
        writeUInt32(writer, CollectSpi.rawArray(values), values.size());
    }

    static void writeUInt32(ProtoWriter writer, Collection<Integer> values, String fieldName) {
        if (values instanceof IntArrayList list) {
            writeUInt32(writer, CollectSpi.rawArray(list), list.size());
            return;
        }
        writeUInt32Boxed(writer, values, fieldName);
    }

    private static void writeUInt32(ProtoWriter writer, int[] src, int n) {
        byte[] buf = writer.buffer;
        int p = writer.pos;
        int safeLimit = buf.length - 5;
        int i = 0;
        while (i < n && p <= safeLimit) {
            int v = src[i++];
            if ((v & ~0x7F) == 0) {
                buf[p++] = (byte) v;
            } else if ((v & ~0x3FFF) == 0) {
                SHORT_LE.set(buf, p, (short) (((v & 0x7F) | 0x80) | ((v >>> 7) << 8)));
                p += 2;
            } else {
                p = writeUInt32Multi(buf, p, v);
            }
        }
        writer.pos = p;
        while (i < n) {
            writer.writeUInt32NoTag(src[i++]);
        }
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

    static void writeSInt32(ProtoWriter writer, int[] values) {
        writeSInt32(writer, values, values.length);
    }

    static void writeSInt32(ProtoWriter writer, IntArrayList values) {
        writeSInt32(writer, CollectSpi.rawArray(values), values.size());
    }

    static void writeSInt32(ProtoWriter writer, Collection<Integer> values, String fieldName) {
        if (values instanceof IntArrayList list) {
            writeSInt32(writer, CollectSpi.rawArray(list), list.size());
            return;
        }
        writeSInt32Boxed(writer, values, fieldName);
    }

    private static void writeSInt32(ProtoWriter writer, int[] src, int n) {
        byte[] buf = writer.buffer;
        int p = writer.pos;
        int safeLimit = buf.length - 5;
        int i = 0;
        while (i < n && p <= safeLimit) {
            int v = ZigZag.encode32(src[i++]);
            if ((v & ~0x7F) == 0) {
                buf[p++] = (byte) v;
            } else if ((v & ~0x3FFF) == 0) {
                SHORT_LE.set(buf, p, (short) (((v & 0x7F) | 0x80) | ((v >>> 7) << 8)));
                p += 2;
            } else {
                p = writeUInt32Multi(buf, p, v);
            }
        }
        writer.pos = p;
        while (i < n) {
            writer.writeSInt32NoTag(src[i++]);
        }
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

    static void writeFixed32(ProtoWriter writer, int[] values) {
        writeFixed32(writer, values, values.length);
    }

    static void writeFixed32(ProtoWriter writer, IntArrayList values) {
        writeFixed32(writer, CollectSpi.rawArray(values), values.size());
    }

    static void writeFixed32(ProtoWriter writer, Collection<Integer> values, String fieldName) {
        if (values instanceof IntArrayList list) {
            writeFixed32(writer, CollectSpi.rawArray(list), list.size());
            return;
        }
        writeFixed32Boxed(writer, values, fieldName);
    }

    private static void writeFixed32(ProtoWriter writer, int[] src, int n) {
        if (n == 0) {
            return;
        }
        int byteLen = PackedWire.checkedFixed32Bytes(n);
        byte[] buf = checkWritable(writer, byteLen);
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
        int byteLen = PackedWire.checkedFixed32Bytes(n);
        byte[] buf = checkWritable(writer, byteLen);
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

    static void writeFloat(ProtoWriter writer, float[] values) {
        writeFloat(writer, values, values.length);
    }

    static void writeFloat(ProtoWriter writer, FloatArrayList values) {
        writeFloat(writer, CollectSpi.rawArray(values), values.size());
    }

    static void writeFloat(ProtoWriter writer, Collection<Float> values, String fieldName) {
        if (values instanceof FloatArrayList list) {
            writeFloat(writer, CollectSpi.rawArray(list), list.size());
            return;
        }
        writeFloatBoxed(writer, values, fieldName);
    }

    private static void writeFloat(ProtoWriter writer, float[] src, int n) {
        if (n == 0) {
            return;
        }
        int byteLen = PackedWire.checkedFixed32Bytes(n);
        byte[] buf = checkWritable(writer, byteLen);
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
        int byteLen = PackedWire.checkedFixed32Bytes(n);
        byte[] buf = checkWritable(writer, byteLen);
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

    static void writeInt64(ProtoWriter writer, long[] values) {
        writeInt64(writer, values, values.length);
    }

    static void writeInt64(ProtoWriter writer, LongArrayList values) {
        writeInt64(writer, CollectSpi.rawArray(values), values.size());
    }

    static void writeInt64(ProtoWriter writer, Collection<Long> values, String fieldName) {
        if (values instanceof LongArrayList list) {
            writeInt64(writer, CollectSpi.rawArray(list), list.size());
            return;
        }
        writeInt64Boxed(writer, values, fieldName);
    }

    private static void writeInt64(ProtoWriter writer, long[] src, int n) {
        byte[] buf = writer.buffer;
        int p = writer.pos;
        int safeLimit = buf.length - 10;
        int i = 0;
        while (i < n && p <= safeLimit) {
            long v = src[i++];
            if ((v & ~0x7FL) == 0L) {
                buf[p++] = (byte) v;
            } else if ((v & ~0x3FFFL) == 0L) {
                int iv = (int) v;
                SHORT_LE.set(buf, p, (short) (((iv & 0x7F) | 0x80) | ((iv >>> 7) << 8)));
                p += 2;
            } else {
                p = writeVarint64Multi(buf, p, v);
            }
        }
        writer.pos = p;
        while (i < n) {
            writer.writeUInt64NoTag(src[i++]);
        }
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

    static void writeSInt64(ProtoWriter writer, long[] values) {
        writeSInt64(writer, values, values.length);
    }

    static void writeSInt64(ProtoWriter writer, LongArrayList values) {
        writeSInt64(writer, CollectSpi.rawArray(values), values.size());
    }

    static void writeSInt64(ProtoWriter writer, Collection<Long> values, String fieldName) {
        if (values instanceof LongArrayList list) {
            writeSInt64(writer, CollectSpi.rawArray(list), list.size());
            return;
        }
        writeSInt64Boxed(writer, values, fieldName);
    }

    private static void writeSInt64(ProtoWriter writer, long[] src, int n) {
        byte[] buf = writer.buffer;
        int p = writer.pos;
        int safeLimit = buf.length - 10;
        int i = 0;
        while (i < n && p <= safeLimit) {
            long v = ZigZag.encode64(src[i++]);
            if ((v & ~0x7FL) == 0L) {
                buf[p++] = (byte) v;
            } else if ((v & ~0x3FFFL) == 0L) {
                int iv = (int) v;
                SHORT_LE.set(buf, p, (short) (((iv & 0x7F) | 0x80) | ((iv >>> 7) << 8)));
                p += 2;
            } else {
                p = writeVarint64Multi(buf, p, v);
            }
        }
        writer.pos = p;
        while (i < n) {
            writer.writeUInt64NoTag(ZigZag.encode64(src[i++]));
        }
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

    static void writeFixed64(ProtoWriter writer, long[] values) {
        writeFixed64(writer, values, values.length);
    }

    static void writeFixed64(ProtoWriter writer, LongArrayList values) {
        writeFixed64(writer, CollectSpi.rawArray(values), values.size());
    }

    static void writeFixed64(ProtoWriter writer, Collection<Long> values, String fieldName) {
        if (values instanceof LongArrayList list) {
            writeFixed64(writer, CollectSpi.rawArray(list), list.size());
            return;
        }
        writeFixed64Boxed(writer, values, fieldName);
    }

    private static void writeFixed64(ProtoWriter writer, long[] src, int n) {
        if (n == 0) {
            return;
        }
        int byteLen = PackedWire.checkedFixed64Bytes(n);
        byte[] buf = checkWritable(writer, byteLen);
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
        int byteLen = PackedWire.checkedFixed64Bytes(n);
        byte[] buf = checkWritable(writer, byteLen);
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

    static void writeDouble(ProtoWriter writer, double[] values) {
        writeDouble(writer, values, values.length);
    }

    static void writeDouble(ProtoWriter writer, DoubleArrayList values) {
        writeDouble(writer, CollectSpi.rawArray(values), values.size());
    }

    static void writeDouble(ProtoWriter writer, Collection<Double> values, String fieldName) {
        if (values instanceof DoubleArrayList list) {
            writeDouble(writer, CollectSpi.rawArray(list), list.size());
            return;
        }
        writeDoubleBoxed(writer, values, fieldName);
    }

    private static void writeDouble(ProtoWriter writer, double[] src, int n) {
        if (n == 0) {
            return;
        }
        int byteLen = PackedWire.checkedFixed64Bytes(n);
        byte[] buf = checkWritable(writer, byteLen);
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
        int byteLen = PackedWire.checkedFixed64Bytes(n);
        byte[] buf = checkWritable(writer, byteLen);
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

    static void writeBool(ProtoWriter writer, boolean[] values) {
        writeBool(writer, values, values.length);
    }

    static void writeBool(ProtoWriter writer, BooleanArrayList values) {
        writeBool(writer, CollectSpi.rawArray(values), values.size());
    }

    static void writeBool(ProtoWriter writer, Collection<Boolean> values, String fieldName) {
        if (values instanceof BooleanArrayList list) {
            writeBool(writer, CollectSpi.rawArray(list), list.size());
            return;
        }
        writeBoolBoxed(writer, values, fieldName);
    }

    private static void writeBool(ProtoWriter writer, boolean[] src, int n) {
        if (n == 0) {
            return;
        }
        byte[] buf = checkWritable(writer, n);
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
        byte[] buf = checkWritable(writer, n);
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

    private static int writeInt32Multi(byte[] buf, int p, int v) {
        if (v < 0) {
            ProtoWriter.writeNegativeInt32Fast(buf, p, v);
            return p + 10;
        }
        return writeUInt32Multi(buf, p, v);
    }

    private static int writeUInt32Multi(byte[] buf, int p, int v) {
        if ((v & ~0x1F_FFFF) == 0) {
            SHORT_LE.set(buf, p,
                (short) (((v & 0x7F) | 0x80) | ((((v >>> 7) & 0x7F) | 0x80) << 8)));
            buf[p + 2] = (byte) (v >>> 14);
            return p + 3;
        }
        if ((v & ~0x0FFF_FFFF) == 0) {
            INT_LE.set(buf, p,
                ((v & 0x7F) | 0x80)
                    | ((((v >>> 7) & 0x7F) | 0x80) << 8)
                    | ((((v >>> 14) & 0x7F) | 0x80) << 16)
                    | ((v >>> 21) << 24));
            return p + 4;
        }
        INT_LE.set(buf, p,
            ((v & 0x7F) | 0x80)
                | ((((v >>> 7) & 0x7F) | 0x80) << 8)
                | ((((v >>> 14) & 0x7F) | 0x80) << 16)
                | ((((v >>> 21) & 0x7F) | 0x80) << 24));
        buf[p + 4] = (byte) (v >>> 28);
        return p + 5;
    }

    private static int writeVarint64Multi(byte[] buf, int p, long v) {
        if ((v & ~0x0FFF_FFFFL) == 0L) {
            return writeUInt32Multi(buf, p, (int) v);
        }
        return writeVarint64Wide(buf, p, v);
    }

    private static int writeVarint64Wide(byte[] buf, int p, long v) {
        int lo = (int) v;
        INT_LE.set(buf, p,
            ((lo & 0x7F) | 0x80)
                | ((((lo >>> 7) & 0x7F) | 0x80) << 8)
                | ((((lo >>> 14) & 0x7F) | 0x80) << 16)
                | ((((lo >>> 21) & 0x7F) | 0x80) << 24));
        long hi = v >>> 28;
        if ((hi & ~0x7FL) == 0L) {
            buf[p + 4] = (byte) hi;
            return p + 5;
        }
        if ((hi & ~0x3FFFL) == 0L) {
            int h = (int) hi;
            SHORT_LE.set(buf, p + 4, (short) (((h & 0x7F) | 0x80) | ((h >>> 7) << 8)));
            return p + 6;
        }
        if ((hi & ~0x0FFF_FFFFL) == 0L) {
            return writeUInt32Multi(buf, p + 4, (int) hi);
        }
        int h = (int) hi;
        INT_LE.set(buf, p + 4,
            ((h & 0x7F) | 0x80)
                | ((((h >>> 7) & 0x7F) | 0x80) << 8)
                | ((((h >>> 14) & 0x7F) | 0x80) << 16)
                | ((((h >>> 21) & 0x7F) | 0x80) << 24));
        if (v >= 0L) {
            buf[p + 8] = (byte) (hi >>> 28);
            return p + 9;
        }
        SHORT_LE.set(buf, p + 8, (short) ((((int) (hi >>> 28) & 0x7F) | 0x80) | (1 << 8)));
        return p + 10;
    }

    private static byte[] checkWritable(ProtoWriter writer, int byteLen) {
        byte[] buf = writer.buffer;
        if (byteLen > buf.length - writer.pos) {
            throw writer.overflow(byteLen);
        }
        return buf;
    }
}

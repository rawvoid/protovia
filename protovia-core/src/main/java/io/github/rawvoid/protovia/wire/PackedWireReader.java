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

import static io.github.rawvoid.protovia.wire.ProtoReader.INT_LE;
import static io.github.rawvoid.protovia.wire.ProtoReader.LONG_LE;

/**
 * Bulk packed-repeated scalar decode kernels backing {@link PackedWire}.
 *
 * @author Rawvoid
 */
final class PackedWireReader {

    private PackedWireReader() {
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

    static void readInt32(ProtoReader reader, IntArrayList target) {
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
            CollectSpi.ensureCapacityForAppend(target, count);
        } catch (Throwable t) {
            restoreLimit(reader, oldLimit);
            throw t;
        }
        int[] dst = CollectSpi.rawArray(target);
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
        CollectSpi.setSizeAfterAppend(target, dstIdx);
        reader.popLimit(oldLimit);
    }

    static void readInt32(ProtoReader reader, Collection<Integer> target) {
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
            restoreLimit(reader, oldLimit);
            throw t;
        }
        reader.popLimit(oldLimit);
    }

    static void readSInt32(ProtoReader reader, IntArrayList target) {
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
            CollectSpi.ensureCapacityForAppend(target, count);
        } catch (Throwable t) {
            restoreLimit(reader, oldLimit);
            throw t;
        }
        int[] dst = CollectSpi.rawArray(target);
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
        CollectSpi.setSizeAfterAppend(target, dstIdx);
        reader.popLimit(oldLimit);
    }

    static void readSInt32(ProtoReader reader, Collection<Integer> target) {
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
            restoreLimit(reader, oldLimit);
            throw t;
        }
        reader.popLimit(oldLimit);
    }

    static void readFixed32(ProtoReader reader, IntArrayList target) {
        int oldLimit = reader.pushLengthDelimited();
        int p = reader.pos;
        int limit = reader.currentLimit;
        int rem = limit - p;
        if ((rem & 3) != 0) {
            restoreLimit(reader, oldLimit);
            throw fixed32Alignment(rem);
        }
        if (rem == 0) {
            reader.popLimit(oldLimit);
            return;
        }
        int count = rem >>> 2;
        try {
            CollectSpi.ensureCapacityForAppend(target, count);
        } catch (Throwable t) {
            restoreLimit(reader, oldLimit);
            throw t;
        }
        int[] dst = CollectSpi.rawArray(target);
        int dstIdx = target.size();
        byte[] buf = reader.buffer;
        for (int i = 0; i < count; i++) {
            dst[dstIdx + i] = (int) INT_LE.get(buf, p + (i << 2));
        }
        reader.pos = limit;
        CollectSpi.setSizeAfterAppend(target, dstIdx + count);
        reader.popLimit(oldLimit);
    }

    static void readFixed32(ProtoReader reader, Collection<Integer> target) {
        if (target instanceof IntArrayList list) {
            readFixed32(reader, list);
            return;
        }
        int oldLimit = reader.pushLengthDelimited();
        int p = reader.pos;
        int limit = reader.currentLimit;
        int rem = limit - p;
        if ((rem & 3) != 0) {
            restoreLimit(reader, oldLimit);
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
                restoreLimit(reader, oldLimit);
                throw t;
            }
            reader.pos = limit;
        }
        reader.popLimit(oldLimit);
    }

    static void readFloat(ProtoReader reader, FloatArrayList target) {
        int oldLimit = reader.pushLengthDelimited();
        int p = reader.pos;
        int limit = reader.currentLimit;
        int rem = limit - p;
        if ((rem & 3) != 0) {
            restoreLimit(reader, oldLimit);
            throw fixed32Alignment(rem);
        }
        if (rem == 0) {
            reader.popLimit(oldLimit);
            return;
        }
        int count = rem >>> 2;
        try {
            CollectSpi.ensureCapacityForAppend(target, count);
        } catch (Throwable t) {
            restoreLimit(reader, oldLimit);
            throw t;
        }
        float[] dst = CollectSpi.rawArray(target);
        int dstIdx = target.size();
        byte[] buf = reader.buffer;
        for (int i = 0; i < count; i++) {
            dst[dstIdx + i] = Float.intBitsToFloat((int) INT_LE.get(buf, p + (i << 2)));
        }
        reader.pos = limit;
        CollectSpi.setSizeAfterAppend(target, dstIdx + count);
        reader.popLimit(oldLimit);
    }

    static void readFloat(ProtoReader reader, Collection<Float> target) {
        if (target instanceof FloatArrayList list) {
            readFloat(reader, list);
            return;
        }
        int oldLimit = reader.pushLengthDelimited();
        int p = reader.pos;
        int limit = reader.currentLimit;
        int rem = limit - p;
        if ((rem & 3) != 0) {
            restoreLimit(reader, oldLimit);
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
                restoreLimit(reader, oldLimit);
                throw t;
            }
            reader.pos = limit;
        }
        reader.popLimit(oldLimit);
    }

    static void readInt64(ProtoReader reader, LongArrayList target) {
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
            CollectSpi.ensureCapacityForAppend(target, count);
        } catch (Throwable t) {
            restoreLimit(reader, oldLimit);
            throw t;
        }
        long[] dst = CollectSpi.rawArray(target);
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
        CollectSpi.setSizeAfterAppend(target, dstIdx);
        reader.popLimit(oldLimit);
    }

    static void readInt64(ProtoReader reader, Collection<Long> target) {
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
            restoreLimit(reader, oldLimit);
            throw t;
        }
        reader.popLimit(oldLimit);
    }

    static void readSInt64(ProtoReader reader, LongArrayList target) {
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
            CollectSpi.ensureCapacityForAppend(target, count);
        } catch (Throwable t) {
            restoreLimit(reader, oldLimit);
            throw t;
        }
        long[] dst = CollectSpi.rawArray(target);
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
        CollectSpi.setSizeAfterAppend(target, dstIdx);
        reader.popLimit(oldLimit);
    }

    static void readSInt64(ProtoReader reader, Collection<Long> target) {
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
            restoreLimit(reader, oldLimit);
            throw t;
        }
        reader.popLimit(oldLimit);
    }

    static void readFixed64(ProtoReader reader, LongArrayList target) {
        int oldLimit = reader.pushLengthDelimited();
        int p = reader.pos;
        int limit = reader.currentLimit;
        int rem = limit - p;
        if ((rem & 7) != 0) {
            restoreLimit(reader, oldLimit);
            throw fixed64Alignment(rem);
        }
        if (rem == 0) {
            reader.popLimit(oldLimit);
            return;
        }
        int count = rem >>> 3;
        try {
            CollectSpi.ensureCapacityForAppend(target, count);
        } catch (Throwable t) {
            restoreLimit(reader, oldLimit);
            throw t;
        }
        long[] dst = CollectSpi.rawArray(target);
        int dstIdx = target.size();
        byte[] buf = reader.buffer;
        for (int i = 0; i < count; i++) {
            dst[dstIdx + i] = (long) LONG_LE.get(buf, p + (i << 3));
        }
        reader.pos = limit;
        CollectSpi.setSizeAfterAppend(target, dstIdx + count);
        reader.popLimit(oldLimit);
    }

    static void readFixed64(ProtoReader reader, Collection<Long> target) {
        if (target instanceof LongArrayList list) {
            readFixed64(reader, list);
            return;
        }
        int oldLimit = reader.pushLengthDelimited();
        int p = reader.pos;
        int limit = reader.currentLimit;
        int rem = limit - p;
        if ((rem & 7) != 0) {
            restoreLimit(reader, oldLimit);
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
                restoreLimit(reader, oldLimit);
                throw t;
            }
            reader.pos = limit;
        }
        reader.popLimit(oldLimit);
    }

    static void readDouble(ProtoReader reader, DoubleArrayList target) {
        int oldLimit = reader.pushLengthDelimited();
        int p = reader.pos;
        int limit = reader.currentLimit;
        int rem = limit - p;
        if ((rem & 7) != 0) {
            restoreLimit(reader, oldLimit);
            throw fixed64Alignment(rem);
        }
        if (rem == 0) {
            reader.popLimit(oldLimit);
            return;
        }
        int count = rem >>> 3;
        try {
            CollectSpi.ensureCapacityForAppend(target, count);
        } catch (Throwable t) {
            restoreLimit(reader, oldLimit);
            throw t;
        }
        double[] dst = CollectSpi.rawArray(target);
        int dstIdx = target.size();
        byte[] buf = reader.buffer;
        for (int i = 0; i < count; i++) {
            dst[dstIdx + i] = Double.longBitsToDouble((long) LONG_LE.get(buf, p + (i << 3)));
        }
        reader.pos = limit;
        CollectSpi.setSizeAfterAppend(target, dstIdx + count);
        reader.popLimit(oldLimit);
    }

    static void readDouble(ProtoReader reader, Collection<Double> target) {
        if (target instanceof DoubleArrayList list) {
            readDouble(reader, list);
            return;
        }
        int oldLimit = reader.pushLengthDelimited();
        int p = reader.pos;
        int limit = reader.currentLimit;
        int rem = limit - p;
        if ((rem & 7) != 0) {
            restoreLimit(reader, oldLimit);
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
                restoreLimit(reader, oldLimit);
                throw t;
            }
            reader.pos = limit;
        }
        reader.popLimit(oldLimit);
    }

    static void readBool(ProtoReader reader, BooleanArrayList target) {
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
            CollectSpi.ensureCapacityForAppend(target, count);
        } catch (Throwable t) {
            restoreLimit(reader, oldLimit);
            throw t;
        }
        boolean[] dst = CollectSpi.rawArray(target);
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
        CollectSpi.setSizeAfterAppend(target, dstIdx);
        reader.popLimit(oldLimit);
    }

    static void readBool(ProtoReader reader, Collection<Boolean> target) {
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
            restoreLimit(reader, oldLimit);
            throw t;
        }
        reader.popLimit(oldLimit);
    }

    private static void restoreLimit(ProtoReader reader, int oldLimit) {
        reader.currentLimit = oldLimit;
    }

    private static int readVarint32Slow(ProtoReader reader, int oldLimit) {
        try {
            return reader.readRawVarint32Slow();
        } catch (Throwable t) {
            restoreLimit(reader, oldLimit);
            throw t;
        }
    }

    private static long readVarint64Slow(ProtoReader reader, int oldLimit) {
        try {
            return reader.readRawVarint64Slow();
        } catch (Throwable t) {
            restoreLimit(reader, oldLimit);
            throw t;
        }
    }

    private static ProtoException fixed32Alignment(int rem) {
        return WireExceptions.truncated("packed fixed32 length " + rem + " is not a multiple of 4");
    }

    private static ProtoException fixed64Alignment(int rem) {
        return WireExceptions.truncated("packed fixed64 length " + rem + " is not a multiple of 8");
    }
}

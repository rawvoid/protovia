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

import static io.github.rawvoid.protovia.wire.WireVarHandles.INT_LE;
import static io.github.rawvoid.protovia.wire.WireVarHandles.LONG_LE;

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
        int safeLimit = limit - 10;
        while (p <= safeLimit) {
            int x = buf[p++];
            if (x >= 0) {
                dst[dstIdx++] = x;
            } else if ((x ^= (buf[p++] << 7)) < 0) {
                dst[dstIdx++] = x ^ (~0 << 7);
            } else if ((x ^= (buf[p++] << 14)) >= 0) {
                dst[dstIdx++] = x ^ ((~0 << 7) ^ (~0 << 14));
            } else if ((x ^= (buf[p++] << 21)) < 0) {
                dst[dstIdx++] = x ^ ((~0 << 7) ^ (~0 << 14) ^ (~0 << 21));
            } else {
                p = readVarint32Wide(reader, oldLimit, buf, p, x, dst, dstIdx++, false);
            }
        }
        if (p < limit) {
            dstIdx = readVarint32Tail(reader, oldLimit, buf, p, limit, dst, dstIdx, false);
        }
        reader.pos = limit;
        CollectSpi.setSizeAfterAppend(target, dstIdx);
        reader.popLimit(oldLimit);
    }

    private static int readVarint32Wide(
        ProtoReader reader, int oldLimit, byte[] buf, int p, int x, int[] dst, int dstIdx, boolean zigzag) {
        int y = buf[p++];
        x ^= y << 28;
        x ^= (~0 << 7) ^ (~0 << 14) ^ (~0 << 21) ^ (~0 << 28);
        if (y < 0
            && buf[p++] < 0
            && buf[p++] < 0
            && buf[p++] < 0
            && buf[p++] < 0
            && buf[p++] < 0) {
            throw malformedVarint(reader, oldLimit);
        }
        dst[dstIdx] = zigzag ? ZigZag.decode32(x) : x;
        return p;
    }

    private static int readVarint32Tail(
        ProtoReader reader, int oldLimit, byte[] buf, int p, int limit, int[] dst, int dstIdx, boolean zigzag) {
        while (p < limit) {
            byte b0 = buf[p++];
            if (b0 >= 0) {
                dst[dstIdx++] = zigzag ? ZigZag.decode32(b0) : b0;
                continue;
            }
            int result = b0 & 0x7F;
            int shift = 7;
            while (true) {
                if (p >= limit) {
                    throw truncatedVarint(reader, oldLimit);
                }
                byte b = buf[p++];
                if (shift < 32) {
                    result |= (b & 0x7F) << shift;
                }
                if (b >= 0) {
                    break;
                }
                shift += 7;
                if (shift >= 70) {
                    throw malformedVarint(reader, oldLimit);
                }
            }
            dst[dstIdx++] = zigzag ? ZigZag.decode32(result) : result;
        }
        return dstIdx;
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
        int safeLimit = limit - 10;
        while (p <= safeLimit) {
            int x = buf[p++];
            if (x >= 0) {
                dst[dstIdx++] = ZigZag.decode32(x);
            } else if ((x ^= (buf[p++] << 7)) < 0) {
                dst[dstIdx++] = ZigZag.decode32(x ^ (~0 << 7));
            } else if ((x ^= (buf[p++] << 14)) >= 0) {
                dst[dstIdx++] = ZigZag.decode32(x ^ ((~0 << 7) ^ (~0 << 14)));
            } else if ((x ^= (buf[p++] << 21)) < 0) {
                dst[dstIdx++] = ZigZag.decode32(x ^ ((~0 << 7) ^ (~0 << 14) ^ (~0 << 21)));
            } else {
                p = readVarint32Wide(reader, oldLimit, buf, p, x, dst, dstIdx++, true);
            }
        }
        if (p < limit) {
            dstIdx = readVarint32Tail(reader, oldLimit, buf, p, limit, dst, dstIdx, true);
        }
        reader.pos = limit;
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
        int safeLimit = limit - 10;
        while (p <= safeLimit) {
            long x;
            int y = buf[p++];
            if (y >= 0) {
                x = y;
            } else if ((y ^= (buf[p++] << 7)) < 0) {
                x = y ^ (~0 << 7);
            } else if ((y ^= (buf[p++] << 14)) >= 0) {
                x = y ^ ((~0 << 7) ^ (~0 << 14));
            } else if ((y ^= (buf[p++] << 21)) < 0) {
                x = y ^ ((~0 << 7) ^ (~0 << 14) ^ (~0 << 21));
            } else if ((x = y ^ ((long) buf[p++] << 28)) >= 0L) {
                x ^= (~0L << 7) ^ (~0L << 14) ^ (~0L << 21) ^ (~0L << 28);
            } else if ((x ^= ((long) buf[p++] << 35)) < 0L) {
                x ^= (~0L << 7) ^ (~0L << 14) ^ (~0L << 21) ^ (~0L << 28) ^ (~0L << 35);
            } else if ((x ^= ((long) buf[p++] << 42)) >= 0L) {
                x ^= (~0L << 7) ^ (~0L << 14) ^ (~0L << 21) ^ (~0L << 28) ^ (~0L << 35) ^ (~0L << 42);
            } else if ((x ^= ((long) buf[p++] << 49)) < 0L) {
                x ^= (~0L << 7)
                    ^ (~0L << 14)
                    ^ (~0L << 21)
                    ^ (~0L << 28)
                    ^ (~0L << 35)
                    ^ (~0L << 42)
                    ^ (~0L << 49);
            } else if ((x ^= ((long) buf[p++] << 56)) >= 0L) {
                x ^= (~0L << 7)
                    ^ (~0L << 14)
                    ^ (~0L << 21)
                    ^ (~0L << 28)
                    ^ (~0L << 35)
                    ^ (~0L << 42)
                    ^ (~0L << 49)
                    ^ (~0L << 56);
            } else {
                byte b9 = buf[p++];
                if (b9 < 0) {
                    throw malformedVarint(reader, oldLimit);
                }
                x ^= ((long) b9 << 63)
                    ^ ((~0L << 7)
                    ^ (~0L << 14)
                    ^ (~0L << 21)
                    ^ (~0L << 28)
                    ^ (~0L << 35)
                    ^ (~0L << 42)
                    ^ (~0L << 49)
                    ^ (~0L << 56)
                    ^ (~0L << 63));
            }
            dst[dstIdx++] = x;
        }
        if (p < limit) {
            dstIdx = readVarint64Tail(reader, oldLimit, buf, p, limit, dst, dstIdx, false);
        }
        reader.pos = limit;
        CollectSpi.setSizeAfterAppend(target, dstIdx);
        reader.popLimit(oldLimit);
    }

    private static int readVarint64Tail(
        ProtoReader reader, int oldLimit, byte[] buf, int p, int limit, long[] dst, int dstIdx, boolean zigzag) {
        while (p < limit) {
            long result = 0L;
            int shift = 0;
            while (true) {
                if (p >= limit) {
                    throw truncatedVarint(reader, oldLimit);
                }
                byte b = buf[p++];
                result |= (long) (b & 0x7F) << shift;
                if (b >= 0) {
                    break;
                }
                shift += 7;
                if (shift >= 70) {
                    throw malformedVarint(reader, oldLimit);
                }
            }
            dst[dstIdx++] = zigzag ? ZigZag.decode64(result) : result;
        }
        return dstIdx;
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
        int safeLimit = limit - 10;
        while (p <= safeLimit) {
            long x;
            int y = buf[p++];
            if (y >= 0) {
                x = y;
            } else if ((y ^= (buf[p++] << 7)) < 0) {
                x = y ^ (~0 << 7);
            } else if ((y ^= (buf[p++] << 14)) >= 0) {
                x = y ^ ((~0 << 7) ^ (~0 << 14));
            } else if ((y ^= (buf[p++] << 21)) < 0) {
                x = y ^ ((~0 << 7) ^ (~0 << 14) ^ (~0 << 21));
            } else if ((x = y ^ ((long) buf[p++] << 28)) >= 0L) {
                x ^= (~0L << 7) ^ (~0L << 14) ^ (~0L << 21) ^ (~0L << 28);
            } else if ((x ^= ((long) buf[p++] << 35)) < 0L) {
                x ^= (~0L << 7) ^ (~0L << 14) ^ (~0L << 21) ^ (~0L << 28) ^ (~0L << 35);
            } else if ((x ^= ((long) buf[p++] << 42)) >= 0L) {
                x ^= (~0L << 7) ^ (~0L << 14) ^ (~0L << 21) ^ (~0L << 28) ^ (~0L << 35) ^ (~0L << 42);
            } else if ((x ^= ((long) buf[p++] << 49)) < 0L) {
                x ^= (~0L << 7)
                    ^ (~0L << 14)
                    ^ (~0L << 21)
                    ^ (~0L << 28)
                    ^ (~0L << 35)
                    ^ (~0L << 42)
                    ^ (~0L << 49);
            } else if ((x ^= ((long) buf[p++] << 56)) >= 0L) {
                x ^= (~0L << 7)
                    ^ (~0L << 14)
                    ^ (~0L << 21)
                    ^ (~0L << 28)
                    ^ (~0L << 35)
                    ^ (~0L << 42)
                    ^ (~0L << 49)
                    ^ (~0L << 56);
            } else {
                byte b9 = buf[p++];
                if (b9 < 0) {
                    throw malformedVarint(reader, oldLimit);
                }
                x ^= ((long) b9 << 63)
                    ^ ((~0L << 7)
                    ^ (~0L << 14)
                    ^ (~0L << 21)
                    ^ (~0L << 28)
                    ^ (~0L << 35)
                    ^ (~0L << 42)
                    ^ (~0L << 49)
                    ^ (~0L << 56)
                    ^ (~0L << 63));
            }
            dst[dstIdx++] = ZigZag.decode64(x);
        }
        if (p < limit) {
            dstIdx = readVarint64Tail(reader, oldLimit, buf, p, limit, dst, dstIdx, true);
        }
        reader.pos = limit;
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

    private static ProtoException malformedVarint(ProtoReader reader, int oldLimit) {
        restoreLimit(reader, oldLimit);
        return WireExceptions.malformedVarint();
    }

    private static ProtoException truncatedVarint(ProtoReader reader, int oldLimit) {
        restoreLimit(reader, oldLimit);
        return WireExceptions.truncatedVarint();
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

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
import org.junit.jupiter.api.Test;

import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Exhaustive boundary, exact-capacity tail-field, and two-step parity tests for fused
 * {@link WireSpi} tag-scalar writes.
 *
 * @author Rawvoid
 */
class WireSpiFusedWriteTest {

    private static final int[] INT_BOUNDARIES = {
        0, 1, 127, 128, 16383, 16384,
        0x1F_FFFF, 0x20_0000, 0x0FFF_FFFF, 0x1000_0000,
        -1, -128, Integer.MIN_VALUE, Integer.MAX_VALUE
    };

    private static final long[] LONG_BOUNDARIES = {
        0L, 1L, 127L, 128L, 16383L, 16384L,
        0x1F_FFFFL, 0x20_0000L, 0x0FFF_FFFFL, 0x1000_0000L,
        (1L << 35) - 1, 1L << 35,
        (1L << 42) - 1, 1L << 42,
        (1L << 49) - 1, 1L << 49,
        (1L << 56) - 1, 1L << 56,
        -1L, -128L, Integer.MIN_VALUE, Integer.MIN_VALUE - 1L,
        Integer.MAX_VALUE, Long.MIN_VALUE, Long.MAX_VALUE
    };

    private static final float[] FLOAT_BOUNDARIES = {
        0.0f, -0.0f, 1.0f, -1.0f, Float.MIN_VALUE, Float.MAX_VALUE,
        Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY
    };

    private static final double[] DOUBLE_BOUNDARIES = {
        0.0d, -0.0d, 1.0d, -1.0d, Double.MIN_VALUE, Double.MAX_VALUE,
        Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY
    };

    private static final int[] ONE_BYTE_FIELDS = {1, 2, 15};
    private static final int[] TWO_BYTE_FIELDS = {16, 100, 2047};

    private static int encodeTag2Le(int tag) {
        return ((tag & 0x7F) | 0x80) | ((tag >>> 7) << 8);
    }

    private static void verifyExactAndOverflow(
        String label,
        int expectedSize,
        Consumer<ProtoWriter> referenceWrite,
        Consumer<ProtoWriter> fusedWrite) {
        // 1. Reference two-step write at exact capacity
        ProtoWriter ref = ProtoWriter.of(expectedSize);
        referenceWrite.accept(ref);
        byte[] expected = ref.finish();

        // 2. Fused write at exact capacity (tail field: zero trailing slack)
        ProtoWriter exact = ProtoWriter.of(expectedSize);
        fusedWrite.accept(exact);
        byte[] actualExact = exact.finish();
        assertArrayEquals(expected, actualExact, label + " exact");

        // 3. Fused write with prefix bytes + exact tail capacity
        int prefix = 7;
        ProtoWriter prefixed = ProtoWriter.of(prefix + expectedSize);
        for (int i = 0; i < prefix; i++) {
            prefixed.writeRawByte(0x5A);
        }
        fusedWrite.accept(prefixed);
        byte[] actualPrefixed = prefixed.finish();
        for (int i = 0; i < prefix; i++) {
            assertEquals((byte) 0x5A, actualPrefixed[i], label + " prefix intact");
        }
        byte[] tail = new byte[expectedSize];
        System.arraycopy(actualPrefixed, prefix, tail, 0, expectedSize);
        assertArrayEquals(expected, tail, label + " prefixed exact");

        // 4. Fused write with generous slack (fast path)
        ProtoWriter slack = ProtoWriter.of(expectedSize + 32);
        fusedWrite.accept(slack);
        assertEquals(expectedSize, slack.position(), label + " slack pos");
        assertArrayEquals(expected, slack.toByteArray(), label + " slack");

        // 5. Fused write at exact - 1 must throw ProtoException(ENCODE_ERROR), never AIOOBE
        ProtoWriter shortWriter = ProtoWriter.of(expectedSize - 1);
        ProtoException ex = assertThrows(ProtoException.class, () -> fusedWrite.accept(shortWriter),
            label + " exact-1 overflow");
        assertEquals(ProtoException.Kind.ENCODE_ERROR, ex.kind(), label + " exact-1 kind");

        // 6. Fused write at 0 capacity must throw ProtoException(ENCODE_ERROR)
        ProtoWriter zeroWriter = ProtoWriter.of(0);
        ProtoException zeroEx = assertThrows(ProtoException.class, () -> fusedWrite.accept(zeroWriter),
            label + " zero overflow");
        assertEquals(ProtoException.Kind.ENCODE_ERROR, zeroEx.kind(), label + " zero kind");
    }

    @Test
    void writeTag1Int32AllBoundariesAndExactTail() {
        for (int field : ONE_BYTE_FIELDS) {
            int tag = WireType.tag(field, WireType.VARINT);
            for (int v : INT_BOUNDARIES) {
                int size = 1 + CodedSize.int32NoTag(v);
                verifyExactAndOverflow("tag1Int32 f=" + field + " v=" + v, size,
                    w -> {
                        w.writeRawByte(tag);
                        w.writeInt32NoTag(v);
                    },
                    w -> WireSpi.writeTag1Int32(w, tag, v));
            }
        }
    }

    @Test
    void writeTag1UInt32AndSInt32AllBoundariesAndExactTail() {
        for (int field : ONE_BYTE_FIELDS) {
            int tag = WireType.tag(field, WireType.VARINT);
            for (int v : INT_BOUNDARIES) {
                int uSize = 1 + CodedSize.uint32NoTag(v);
                verifyExactAndOverflow("tag1UInt32 f=" + field + " v=" + v, uSize,
                    w -> {
                        w.writeRawByte(tag);
                        w.writeUInt32NoTag(v);
                    },
                    w -> WireSpi.writeTag1UInt32(w, tag, v));

                int sSize = 1 + CodedSize.sint32NoTag(v);
                verifyExactAndOverflow("tag1SInt32 f=" + field + " v=" + v, sSize,
                    w -> {
                        w.writeRawByte(tag);
                        w.writeSInt32NoTag(v);
                    },
                    w -> WireSpi.writeTag1SInt32(w, tag, v));
            }
        }
    }

    @Test
    void writeTag1Int64AndSInt64AllBoundariesAndExactTail() {
        for (int field : ONE_BYTE_FIELDS) {
            int tag = WireType.tag(field, WireType.VARINT);
            for (long v : LONG_BOUNDARIES) {
                int size = 1 + CodedSize.uint64NoTag(v);
                verifyExactAndOverflow("tag1Int64 f=" + field + " v=" + v, size,
                    w -> {
                        w.writeRawByte(tag);
                        w.writeUInt64NoTag(v);
                    },
                    w -> WireSpi.writeTag1Int64(w, tag, v));

                int sSize = 1 + CodedSize.sint64NoTag(v);
                verifyExactAndOverflow("tag1SInt64 f=" + field + " v=" + v, sSize,
                    w -> {
                        w.writeRawByte(tag);
                        w.writeSInt64NoTag(v);
                    },
                    w -> WireSpi.writeTag1SInt64(w, tag, v));
            }
        }
    }

    @Test
    void writeTag1Fixed32AndFloatAllBoundariesAndExactTail() {
        for (int field : ONE_BYTE_FIELDS) {
            int tag = WireType.tag(field, WireType.I32);
            for (int v : INT_BOUNDARIES) {
                verifyExactAndOverflow("tag1Fixed32 f=" + field + " v=" + v, 5,
                    w -> {
                        w.writeRawByte(tag);
                        w.writeFixed32NoTag(v);
                    },
                    w -> WireSpi.writeTag1Fixed32(w, tag, v));
            }
            for (float f : FLOAT_BOUNDARIES) {
                verifyExactAndOverflow("tag1Float f=" + field + " f=" + f, 5,
                    w -> {
                        w.writeRawByte(tag);
                        w.writeFloatNoTag(f);
                    },
                    w -> WireSpi.writeTag1Float(w, tag, f));
            }
        }
    }

    @Test
    void writeTag1Fixed64AndDoubleAllBoundariesAndExactTail() {
        for (int field : ONE_BYTE_FIELDS) {
            int tag = WireType.tag(field, WireType.I64);
            for (long v : LONG_BOUNDARIES) {
                verifyExactAndOverflow("tag1Fixed64 f=" + field + " v=" + v, 9,
                    w -> {
                        w.writeRawByte(tag);
                        w.writeFixed64NoTag(v);
                    },
                    w -> WireSpi.writeTag1Fixed64(w, tag, v));
            }
            for (double d : DOUBLE_BOUNDARIES) {
                verifyExactAndOverflow("tag1Double f=" + field + " d=" + d, 9,
                    w -> {
                        w.writeRawByte(tag);
                        w.writeDoubleNoTag(d);
                    },
                    w -> WireSpi.writeTag1Double(w, tag, d));
            }
        }
    }

    @Test
    void writeTag1BoolTrueViaWriteRawShortAndExactTail() {
        for (int field : ONE_BYTE_FIELDS) {
            int tag = WireType.tag(field, WireType.VARINT);
            verifyExactAndOverflow("tag1BoolTrue f=" + field, 2,
                w -> {
                    w.writeRawByte(tag);
                    w.writeBoolNoTag(true);
                },
                w -> WireSpi.writeRawShort(w, tag | 0x0100));
        }
    }

    @Test
    void writeTag2BoolTrueExactThreeBytesAndOverflow() {
        for (int field : TWO_BYTE_FIELDS) {
            int tag = WireType.tag(field, WireType.VARINT);
            int tagLe = encodeTag2Le(tag);
            verifyExactAndOverflow("tag2BoolTrue f=" + field, 3,
                w -> {
                    WireSpi.writeRawShort(w, tagLe);
                    w.writeBoolNoTag(true);
                },
                w -> WireSpi.writeTag2BoolTrue(w, tagLe));
        }
    }

    @Test
    void writeTag2Int32AllBoundariesAndExactTail() {
        for (int field : TWO_BYTE_FIELDS) {
            int tag = WireType.tag(field, WireType.VARINT);
            int tagLe = encodeTag2Le(tag);
            for (int v : INT_BOUNDARIES) {
                int size = 2 + CodedSize.int32NoTag(v);
                verifyExactAndOverflow("tag2Int32 f=" + field + " v=" + v, size,
                    w -> {
                        WireSpi.writeRawShort(w, tagLe);
                        w.writeInt32NoTag(v);
                    },
                    w -> WireSpi.writeTag2Int32(w, tagLe, v));
            }
        }
    }

    @Test
    void writeTag2Fixed64AndDoubleAllBoundariesAndExactTail() {
        for (int field : TWO_BYTE_FIELDS) {
            int tag = WireType.tag(field, WireType.I64);
            int tagLe = encodeTag2Le(tag);
            for (long v : LONG_BOUNDARIES) {
                verifyExactAndOverflow("tag2Fixed64 f=" + field + " v=" + v, 10,
                    w -> {
                        WireSpi.writeRawShort(w, tagLe);
                        w.writeFixed64NoTag(v);
                    },
                    w -> WireSpi.writeTag2Fixed64(w, tagLe, v));
            }
            for (double d : DOUBLE_BOUNDARIES) {
                verifyExactAndOverflow("tag2Double f=" + field + " d=" + d, 10,
                    w -> {
                        WireSpi.writeRawShort(w, tagLe);
                        w.writeDoubleNoTag(d);
                    },
                    w -> WireSpi.writeTag2Double(w, tagLe, d));
            }
        }
    }
}

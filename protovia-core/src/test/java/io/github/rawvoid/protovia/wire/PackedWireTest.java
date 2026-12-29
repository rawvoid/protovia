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
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link PackedWire} SWAR varint counting and all 13 packable scalar kernels.
 *
 * @author Rawvoid
 */
class PackedWireTest {

    @Test
    void countPackedVarintsCoversBoundariesMixedWidthsAndAllContinuationBytes() {
        assertEquals(0, PackedWireReader.countPackedVarints(new byte[0], 0, 0));

        // Sub-8-byte lengths 1..7 (all terminators and all continuations)
        for (int len = 1; len <= 7; len++) {
            byte[] zeros = new byte[len];
            assertEquals(len, PackedWireReader.countPackedVarints(zeros, 0, len), "zeros len=" + len);

            byte[] cont = new byte[len];
            Arrays.fill(cont, (byte) 0x80);
            assertEquals(0, PackedWireReader.countPackedVarints(cont, 0, len), "cont len=" + len);
        }

        // Exact 8B / 16B / 24B SWAR boundaries (including non-zero offset)
        for (int len : new int[]{8, 16, 24}) {
            byte[] allTerm = new byte[len + 3];
            Arrays.fill(allTerm, (byte) 0x7F);
            allTerm[0] = (byte) 0x80;
            allTerm[1] = (byte) 0xFF;
            allTerm[len + 2] = (byte) 0x80;
            assertEquals(len, PackedWireReader.countPackedVarints(allTerm, 2, 2 + len), "term len=" + len);

            byte[] allCont = new byte[len];
            Arrays.fill(allCont, (byte) 0x80);
            assertEquals(0, PackedWireReader.countPackedVarints(allCont, 0, len), "all 0x80 len=" + len);
        }

        // Large all-0x80 payload yields 0 (zero pre-allocation DoS amplification).
        byte[] dosPayload = new byte[1024];
        Arrays.fill(dosPayload, (byte) 0x80);
        assertEquals(0, PackedWireReader.countPackedVarints(dosPayload, 0, dosPayload.length));

        // Mixed 1..10-byte varints including negative int32 (10 bytes).
        long[] mixed = {
            0L,
            127L,
            128L,
            16_384L,
            2_097_152L,
            268_435_456L,
            1L << 35,
            1L << 42,
            1L << 49,
            1L << 56,
            -1L,
            Integer.MIN_VALUE
        };
        ProtoWriter w = ProtoWriter.of(mixed.length * 10);
        for (long v : mixed) {
            w.writeUInt64NoTag(v);
        }
        byte[] mixedBytes = w.toByteArray();
        assertEquals(mixed.length, PackedWireReader.countPackedVarints(mixedBytes, 0, mixedBytes.length));
        // Slice starting after first 1-byte varint excludes 1 element.
        assertEquals(mixed.length - 1, PackedWireReader.countPackedVarints(mixedBytes, 1, mixedBytes.length));
    }

    @Test
    void truncatedAndMalformedVarintsThrowWireFormatAndLeaveTargetUnchanged() {
        byte[][] badPayloads = {
            // Single truncated continuation byte
            bytes(0x80),
            // Two truncated bytes
            bytes(0x81, 0x82),
            // Valid element followed by truncated tail (tests pre-allocation + rollback of setSizeAfterAppend)
            bytes(0x05, 0x85),
            // Valid 2-byte element followed by truncated tail
            bytes(0x80, 0x01, 0xFF),
            // 10 continuation bytes (all 0x80)
            bytes(0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80),
            // 11-byte malformed varint (>10B)
            bytes(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x01),
            // Valid element followed by 11-byte malformed varint
            bytes(0x07, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x00),
            // 64 bytes of 0x80 (SWAR returns 0, must fail cleanly without OOB)
            filled(64, (byte) 0x80)
        };

        for (byte[] payload : badPayloads) {
            byte[] framed = frame(payload);
            assertIntReadRejects(framed, PackedWire::readInt32, PackedWire::readInt32);
            assertIntReadRejects(framed, PackedWire::readSInt32, PackedWire::readSInt32);
            assertLongReadRejects(framed, PackedWire::readInt64, PackedWire::readInt64);
            assertLongReadRejects(framed, PackedWire::readSInt64, PackedWire::readSInt64);
            assertBoolReadRejects(framed);
        }
    }

    @Test
    void fixedWidthAlignmentRejectionsThrowWireFormat() {
        int[] bad32 = {1, 2, 3, 5, 7, 11};
        for (int len : bad32) {
            byte[] framed = frame(new byte[len]);
            assertIntReadRejects(framed, PackedWire::readFixed32, PackedWire::readFixed32);
            assertFloatReadRejects(framed);
        }

        int[] bad64 = {1, 2, 3, 4, 5, 6, 7, 9, 12, 15};
        for (int len : bad64) {
            byte[] framed = frame(new byte[len]);
            assertLongReadRejects(framed, PackedWire::readFixed64, PackedWire::readFixed64);
            assertDoubleReadRejects(framed);
        }
    }

    @Test
    void roundTripIntPackedTypesAcrossArrayPrimitiveListAndBoxedLists() {
        int[] base = {
            0, 1, -1, 127, 128, 16_383, 16_384, 2_097_151, 2_097_152,
            268_435_455, 268_435_456, Integer.MIN_VALUE, Integer.MAX_VALUE, -42
        };
        int[] large = new int[300];
        for (int i = 0; i < large.length; i++) {
            large[i] = (i % 5 == 0) ? -i - 1 : i * 131;
        }
        int[][] samples = {new int[0], new int[]{42}, base, large};

        for (int[] sample : samples) {
            verifyIntType("int32", sample,
                PackedWire::sizeInt32, PackedWire::sizeInt32, PackedWire::sizeInt32,
                PackedWire::writeInt32, PackedWire::writeInt32, PackedWire::writeInt32,
                PackedWire::readInt32, PackedWire::readInt32,
                ProtoWriter::writeInt32NoTag);
            verifyIntType("uint32", sample,
                PackedWire::sizeUInt32, PackedWire::sizeUInt32, PackedWire::sizeUInt32,
                PackedWire::writeUInt32, PackedWire::writeUInt32, PackedWire::writeUInt32,
                PackedWire::readInt32, PackedWire::readInt32,
                ProtoWriter::writeUInt32NoTag);
            verifyIntType("sint32", sample,
                PackedWire::sizeSInt32, PackedWire::sizeSInt32, PackedWire::sizeSInt32,
                PackedWire::writeSInt32, PackedWire::writeSInt32, PackedWire::writeSInt32,
                PackedWire::readSInt32, PackedWire::readSInt32,
                ProtoWriter::writeSInt32NoTag);
            verifyIntType("fixed32", sample,
                arr -> arr.length * 4, list -> list.size() * 4, PackedWire::sizeFixed32,
                PackedWire::writeFixed32, PackedWire::writeFixed32, PackedWire::writeFixed32,
                PackedWire::readFixed32, PackedWire::readFixed32,
                ProtoWriter::writeFixed32NoTag);
        }
    }

    @Test
    void roundTripLongPackedTypesAcrossArrayPrimitiveListAndBoxedLists() {
        long[] base = {
            0L, 1L, -1L, 127L, 128L, 16_383L, 16_384L, 1L << 21, 1L << 28,
            1L << 35, 1L << 42, 1L << 49, 1L << 56, Long.MIN_VALUE, Long.MAX_VALUE, -99_999L
        };
        long[] large = new long[300];
        for (int i = 0; i < large.length; i++) {
            large[i] = (i % 4 == 0) ? -(1L << (i % 50)) : (i * 1_000_003L);
        }
        long[][] samples = {new long[0], new long[]{-7L}, base, large};

        for (long[] sample : samples) {
            verifyLongType("int64", sample,
                PackedWire::sizeInt64, PackedWire::sizeInt64, PackedWire::sizeInt64,
                PackedWire::writeInt64, PackedWire::writeInt64, PackedWire::writeInt64,
                PackedWire::readInt64, PackedWire::readInt64,
                ProtoWriter::writeUInt64NoTag);
            verifyLongType("sint64", sample,
                PackedWire::sizeSInt64, PackedWire::sizeSInt64, PackedWire::sizeSInt64,
                PackedWire::writeSInt64, PackedWire::writeSInt64, PackedWire::writeSInt64,
                PackedWire::readSInt64, PackedWire::readSInt64,
                ProtoWriter::writeSInt64NoTag);
            verifyLongType("fixed64", sample,
                arr -> arr.length * 8, list -> list.size() * 8, PackedWire::sizeFixed64,
                PackedWire::writeFixed64, PackedWire::writeFixed64, PackedWire::writeFixed64,
                PackedWire::readFixed64, PackedWire::readFixed64,
                ProtoWriter::writeFixed64NoTag);
        }
    }

    @Test
    void roundTripFloatDoubleAndBoolIncludingNegativeZeroNanAndNonCanonicalBool() {
        float[] largeFloats = new float[280];
        for (int i = 0; i < largeFloats.length; i++) {
            largeFloats[i] = i == 0 ? -0.0f : (i == 1 ? Float.NaN : (i * -1.25f));
        }
        float[][] floatSamples = {
            new float[0],
            new float[]{-0.0f},
            new float[]{
                0.0f, -0.0f, 1.5f, -3.25f, Float.MIN_VALUE, Float.MAX_VALUE,
                Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY,
                Float.intBitsToFloat(0x7FC0_0001)
            },
            largeFloats
        };
        for (float[] sample : floatSamples) {
            verifyFloatSample(sample);
        }

        double[] largeDoubles = new double[280];
        for (int i = 0; i < largeDoubles.length; i++) {
            largeDoubles[i] = i == 0 ? -0.0d : (i == 1 ? Double.NaN : (i * 2.5d));
        }
        double[][] doubleSamples = {
            new double[0],
            new double[]{-0.0d},
            new double[]{
                0.0d, -0.0d, Math.PI, -Math.E, Double.MIN_VALUE, Double.MAX_VALUE,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
                Double.longBitsToDouble(0x7FF8_0000_0000_0001L)
            },
            largeDoubles
        };
        for (double[] sample : doubleSamples) {
            verifyDoubleSample(sample);
        }

        boolean[] largeBools = new boolean[300];
        for (int i = 0; i < largeBools.length; i++) {
            largeBools[i] = (i % 3) != 0;
        }
        boolean[][] boolSamples = {
            new boolean[0],
            new boolean[]{true},
            new boolean[]{false, true, true, false, false, true},
            largeBools
        };
        for (boolean[] sample : boolSamples) {
            verifyBoolSample(sample);
        }

        // Non-canonical packed bool varints: 0x80 0x01 (true), 0x80 0x00 (false),
        // 0x80*9 0x00 (false), 0xFF*9 0x01 (true).
        byte[] nonCanonical = frame(bytes(
            0x80, 0x01,
            0x80, 0x00,
            0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x00,
            0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x01,
            0x00,
            0x7F));
        List<Boolean> expected = List.of(true, false, false, true, false, true);

        BooleanArrayList prim = new BooleanArrayList();
        prim.addBoolean(false);
        PackedWire.readBool(ProtoReader.of(nonCanonical), prim);
        assertEquals(List.of(false, true, false, false, true, false, true), prim);

        List<Boolean> linked = new LinkedList<>(List.of(true));
        PackedWire.readBool(ProtoReader.of(nonCanonical), linked);
        List<Boolean> expectedLinked = new LinkedList<>();
        expectedLinked.add(true);
        expectedLinked.addAll(expected);
        assertEquals(expectedLinked, linked);
    }

    @Test
    void boxedCollectionsRejectNullElementsWithEncodeError() {
        List<Integer> intNullArray = new ArrayList<>(Arrays.asList(1, null, 2));
        List<Integer> intNullLinked = new LinkedList<>(Arrays.asList(1, null, 2));
        for (List<Integer> bad : List.of(intNullArray, intNullLinked)) {
            assertEncodeError(() -> PackedWire.sizeInt32(bad, "f"));
            assertEncodeError(() -> PackedWire.sizeUInt32(bad, "f"));
            assertEncodeError(() -> PackedWire.sizeSInt32(bad, "f"));
            assertEncodeError(() -> PackedWire.sizeFixed32(bad, "f"));
            assertEncodeError(() -> PackedWire.writeInt32(ProtoWriter.of(64), bad, "f"));
            assertEncodeError(() -> PackedWire.writeUInt32(ProtoWriter.of(64), bad, "f"));
            assertEncodeError(() -> PackedWire.writeSInt32(ProtoWriter.of(64), bad, "f"));
            assertEncodeError(() -> PackedWire.writeFixed32(ProtoWriter.of(64), bad, "f"));
        }

        List<Long> longNullArray = new ArrayList<>(Arrays.asList(1L, null));
        List<Long> longNullLinked = new LinkedList<>(Arrays.asList(1L, null));
        for (List<Long> bad : List.of(longNullArray, longNullLinked)) {
            assertEncodeError(() -> PackedWire.sizeInt64(bad, "f"));
            assertEncodeError(() -> PackedWire.sizeSInt64(bad, "f"));
            assertEncodeError(() -> PackedWire.sizeFixed64(bad, "f"));
            assertEncodeError(() -> PackedWire.writeInt64(ProtoWriter.of(64), bad, "f"));
            assertEncodeError(() -> PackedWire.writeSInt64(ProtoWriter.of(64), bad, "f"));
            assertEncodeError(() -> PackedWire.writeFixed64(ProtoWriter.of(64), bad, "f"));
        }

        for (List<Float> bad : List.of(
            new ArrayList<>(Arrays.asList(1.0f, null)),
            new LinkedList<>(Arrays.asList(1.0f, null)))) {
            assertEncodeError(() -> PackedWire.sizeFloat(bad, "f"));
            assertEncodeError(() -> PackedWire.writeFloat(ProtoWriter.of(64), bad, "f"));
        }

        for (List<Double> bad : List.of(
            new ArrayList<>(Arrays.asList(1.0d, null)),
            new LinkedList<>(Arrays.asList(1.0d, null)))) {
            assertEncodeError(() -> PackedWire.sizeDouble(bad, "f"));
            assertEncodeError(() -> PackedWire.writeDouble(ProtoWriter.of(64), bad, "f"));
        }

        for (List<Boolean> bad : List.of(
            new ArrayList<>(Arrays.asList(true, null)),
            new LinkedList<>(Arrays.asList(true, null)))) {
            assertEncodeError(() -> PackedWire.sizeBool(bad, "f"));
            assertEncodeError(() -> PackedWire.writeBool(ProtoWriter.of(64), bad, "f"));
        }
    }

    @Test
    void exactWriterMatchesExactSizeAndRejectsOverflowMidPackedWrite() {
        int[] varints = new int[40];
        for (int i = 0; i < varints.length; i++) {
            varints[i] = switch (i % 4) {
                case 0 -> 1;
                case 1 -> 300;
                case 2 -> 1 << 22;
                default -> -1;
            };
        }
        assertExactAndOverflow("int32", w -> PackedWire.writeInt32(w, varints), PackedWire.sizeInt32(varints),
            r -> {
                IntArrayList out = new IntArrayList();
                PackedWire.readInt32(r, out);
                assertArrayEquals(varints, out.toIntArray());
            });

        assertExactAndOverflow("uint32", w -> PackedWire.writeUInt32(w, varints), PackedWire.sizeUInt32(varints),
            r -> {
                IntArrayList out = new IntArrayList();
                PackedWire.readInt32(r, out);
                assertArrayEquals(varints, out.toIntArray());
            });

        assertExactAndOverflow("sint32", w -> PackedWire.writeSInt32(w, varints), PackedWire.sizeSInt32(varints),
            r -> {
                IntArrayList out = new IntArrayList();
                PackedWire.readSInt32(r, out);
                assertArrayEquals(varints, out.toIntArray());
            });

        long[] varintLongs = new long[30];
        for (int i = 0; i < varintLongs.length; i++) {
            varintLongs[i] = (i % 3 == 0) ? -1L : ((i % 3 == 1) ? 300L : 5L);
        }
        assertExactAndOverflow("int64", w -> PackedWire.writeInt64(w, varintLongs), PackedWire.sizeInt64(varintLongs),
            r -> {
                LongArrayList out = new LongArrayList();
                PackedWire.readInt64(r, out);
                assertArrayEquals(varintLongs, out.toLongArray());
            });
        assertExactAndOverflow("sint64", w -> PackedWire.writeSInt64(w, varintLongs),
            PackedWire.sizeSInt64(varintLongs),
            r -> {
                LongArrayList out = new LongArrayList();
                PackedWire.readSInt64(r, out);
                assertArrayEquals(varintLongs, out.toLongArray());
            });

        int[] fixed32s = new int[20];
        Arrays.setAll(fixed32s, i -> 0x10203040 + i);
        assertExactAndOverflow("fixed32", w -> PackedWire.writeFixed32(w, fixed32s), fixed32s.length * 4,
            r -> {
                IntArrayList out = new IntArrayList();
                PackedWire.readFixed32(r, out);
                assertArrayEquals(fixed32s, out.toIntArray());
            });

        float[] floats = new float[20];
        for (int i = 0; i < floats.length; i++) {
            floats[i] = i + 0.5f;
        }
        assertExactAndOverflow("float", w -> PackedWire.writeFloat(w, floats), floats.length * 4,
            r -> {
                FloatArrayList out = new FloatArrayList();
                PackedWire.readFloat(r, out);
                assertArrayEquals(floats, out.toFloatArray());
            });

        long[] fixed64s = new long[16];
        Arrays.setAll(fixed64s, i -> 0x0102030405060708L + i);
        assertExactAndOverflow("fixed64", w -> PackedWire.writeFixed64(w, fixed64s), fixed64s.length * 8,
            r -> {
                LongArrayList out = new LongArrayList();
                PackedWire.readFixed64(r, out);
                assertArrayEquals(fixed64s, out.toLongArray());
            });

        double[] doubles = new double[16];
        for (int i = 0; i < doubles.length; i++) {
            doubles[i] = i * 3.14159;
        }
        assertExactAndOverflow("double", w -> PackedWire.writeDouble(w, doubles), doubles.length * 8,
            r -> {
                DoubleArrayList out = new DoubleArrayList();
                PackedWire.readDouble(r, out);
                assertArrayEquals(doubles, out.toDoubleArray());
            });

        boolean[] bools = new boolean[80];
        for (int i = 0; i < bools.length; i++) {
            bools[i] = (i & 1) == 0;
        }
        assertExactAndOverflow("bool", w -> PackedWire.writeBool(w, bools), bools.length,
            r -> {
                BooleanArrayList out = new BooleanArrayList();
                PackedWire.readBool(r, out);
                assertArrayEquals(bools, out.toBooleanArray());
            });
    }

    private static void assertExactAndOverflow(
        String label,
        java.util.function.Consumer<ProtoWriter> writeOp,
        int payloadLen,
        java.util.function.Consumer<ProtoReader> readAndAssert) {
        int lenSize = CodedSize.uint32NoTag(payloadLen);
        ProtoWriter w = ProtoWriter.of(63 + lenSize + payloadLen);
        for (int i = 0; i < 63; i++) {
            w.writeRawByte(0x5A);
        }
        w.writeUInt32NoTag(payloadLen);
        writeOp.accept(w);
        byte[] all = w.finish();
        for (int i = 0; i < 63; i++) {
            assertEquals((byte) 0x5A, all[i], label);
        }
        ProtoReader r = ProtoReader.of(all, 63, all.length - 63);
        readAndAssert.accept(r);
        assertEquals(0, r.remaining(), label);

        ProtoWriter shortW = ProtoWriter.of(payloadLen - 1);
        ProtoException ex = assertThrows(ProtoException.class, () -> writeOp.accept(shortW), label);
        assertEquals(ProtoException.Kind.ENCODE_ERROR, ex.kind(), label);
    }

    private static void verifyIntType(
        String name,
        int[] sample,
        ToIntFunction<int[]> sizeArr,
        ToIntFunction<IntArrayList> sizePrim,
        java.util.function.ToIntBiFunction<Collection<Integer>, String> sizeBoxed,
        BiConsumer<ProtoWriter, int[]> writeArr,
        BiConsumer<ProtoWriter, IntArrayList> writePrim,
        TriConsumer<ProtoWriter, Collection<Integer>, String> writeBoxed,
        BiConsumer<ProtoReader, IntArrayList> readPrim,
        BiConsumer<ProtoReader, Collection<Integer>> readBoxed,
        BiConsumer<ProtoWriter, Integer> refWrite) {
        IntArrayList prim = new IntArrayList();
        ArrayList<Integer> arrList = new ArrayList<>();
        LinkedList<Integer> linked = new LinkedList<>();
        for (int v : sample) {
            prim.addInt(v);
            arrList.add(v);
            linked.add(v);
        }

        ProtoWriter refW = ProtoWriter.of(sample.length * 10);
        for (int v : sample) {
            refWrite.accept(refW, v);
        }
        byte[] expectedPayload = refW.toByteArray();

        int sArr = sizeArr.applyAsInt(sample);
        int sPrim = sizePrim.applyAsInt(prim);
        int sArrList = sizeBoxed.applyAsInt(arrList, name);
        int sLinked = sizeBoxed.applyAsInt(linked, name);
        assertEquals(expectedPayload.length, sArr, name);
        assertEquals(expectedPayload.length, sPrim, name);
        assertEquals(expectedPayload.length, sArrList, name);
        assertEquals(expectedPayload.length, sLinked, name);

        ProtoWriter wArr = ProtoWriter.of(sArr);
        writeArr.accept(wArr, sample);
        assertArrayEquals(expectedPayload, wArr.finish(), name + " arr");

        ProtoWriter wPrim = ProtoWriter.of(sPrim);
        writePrim.accept(wPrim, prim);
        assertArrayEquals(expectedPayload, wPrim.finish(), name + " prim");

        ProtoWriter wArrList = ProtoWriter.of(sArrList);
        writeBoxed.accept(wArrList, arrList, name);
        assertArrayEquals(expectedPayload, wArrList.finish(), name + " arrayList");

        ProtoWriter wLinked = ProtoWriter.of(sLinked);
        writeBoxed.accept(wLinked, linked, name);
        assertArrayEquals(expectedPayload, wLinked.finish(), name + " linkedList");

        byte[] framed = frame(expectedPayload);
        IntArrayList outPrim = new IntArrayList();
        readPrim.accept(ProtoReader.of(framed), outPrim);
        assertArrayEquals(sample, outPrim.toIntArray(), name + " readPrim");

        // Append/merge onto pre-populated primitive list.
        IntArrayList merged = new IntArrayList();
        merged.addInt(999);
        readPrim.accept(ProtoReader.of(framed), merged);
        assertEquals(sample.length + 1, merged.size(), name + " merge size");
        assertEquals(999, merged.getInt(0), name + " merge head");
        for (int i = 0; i < sample.length; i++) {
            assertEquals(sample[i], merged.getInt(i + 1), name + " merge i=" + i);
        }

        // Collection overload dispatches to IntArrayList when given one, and boxed fallback otherwise.
        IntArrayList outDispatch = new IntArrayList();
        readBoxed.accept(ProtoReader.of(framed), outDispatch);
        assertArrayEquals(sample, outDispatch.toIntArray(), name + " dispatch");

        ArrayList<Integer> outArrList = new ArrayList<>();
        readBoxed.accept(ProtoReader.of(framed), outArrList);
        assertEquals(arrList, outArrList, name + " readArrayList");

        LinkedList<Integer> outLinked = new LinkedList<>();
        readBoxed.accept(ProtoReader.of(framed), outLinked);
        assertEquals(linked, outLinked, name + " readLinkedList");
    }

    private static void verifyLongType(
        String name,
        long[] sample,
        ToIntFunction<long[]> sizeArr,
        ToIntFunction<LongArrayList> sizePrim,
        java.util.function.ToIntBiFunction<Collection<Long>, String> sizeBoxed,
        BiConsumer<ProtoWriter, long[]> writeArr,
        BiConsumer<ProtoWriter, LongArrayList> writePrim,
        TriConsumer<ProtoWriter, Collection<Long>, String> writeBoxed,
        BiConsumer<ProtoReader, LongArrayList> readPrim,
        BiConsumer<ProtoReader, Collection<Long>> readBoxed,
        BiConsumer<ProtoWriter, Long> refWrite) {
        LongArrayList prim = new LongArrayList();
        ArrayList<Long> arrList = new ArrayList<>();
        LinkedList<Long> linked = new LinkedList<>();
        for (long v : sample) {
            prim.addLong(v);
            arrList.add(v);
            linked.add(v);
        }

        ProtoWriter refW = ProtoWriter.of(sample.length * 10);
        for (long v : sample) {
            refWrite.accept(refW, v);
        }
        byte[] expectedPayload = refW.toByteArray();

        int sArr = sizeArr.applyAsInt(sample);
        assertEquals(expectedPayload.length, sArr, name);
        assertEquals(expectedPayload.length, sizePrim.applyAsInt(prim), name);
        assertEquals(expectedPayload.length, sizeBoxed.applyAsInt(arrList, name), name);
        assertEquals(expectedPayload.length, sizeBoxed.applyAsInt(linked, name), name);

        ProtoWriter wArr = ProtoWriter.of(sArr);
        writeArr.accept(wArr, sample);
        assertArrayEquals(expectedPayload, wArr.finish(), name + " arr");

        ProtoWriter wPrim = ProtoWriter.of(sArr);
        writePrim.accept(wPrim, prim);
        assertArrayEquals(expectedPayload, wPrim.finish(), name + " prim");

        ProtoWriter wArrList = ProtoWriter.of(sArr);
        writeBoxed.accept(wArrList, arrList, name);
        assertArrayEquals(expectedPayload, wArrList.finish(), name + " arrayList");

        ProtoWriter wLinked = ProtoWriter.of(sArr);
        writeBoxed.accept(wLinked, linked, name);
        assertArrayEquals(expectedPayload, wLinked.finish(), name + " linkedList");

        byte[] framed = frame(expectedPayload);
        LongArrayList outPrim = new LongArrayList();
        readPrim.accept(ProtoReader.of(framed), outPrim);
        assertArrayEquals(sample, outPrim.toLongArray(), name + " readPrim");

        LongArrayList merged = new LongArrayList();
        merged.addLong(-12345L);
        readPrim.accept(ProtoReader.of(framed), merged);
        assertEquals(sample.length + 1, merged.size(), name + " merge size");
        assertEquals(-12345L, merged.getLong(0), name + " merge head");

        LongArrayList outDispatch = new LongArrayList();
        readBoxed.accept(ProtoReader.of(framed), outDispatch);
        assertArrayEquals(sample, outDispatch.toLongArray(), name + " dispatch");

        ArrayList<Long> outArrList = new ArrayList<>();
        readBoxed.accept(ProtoReader.of(framed), outArrList);
        assertEquals(arrList, outArrList, name + " readArrayList");

        LinkedList<Long> outLinked = new LinkedList<>();
        readBoxed.accept(ProtoReader.of(framed), outLinked);
        assertEquals(linked, outLinked, name + " readLinkedList");
    }

    private static void verifyFloatSample(float[] sample) {
        FloatArrayList prim = new FloatArrayList();
        ArrayList<Float> arrList = new ArrayList<>();
        LinkedList<Float> linked = new LinkedList<>();
        ProtoWriter refW = ProtoWriter.of(sample.length * 4);
        for (float v : sample) {
            prim.addFloat(v);
            arrList.add(v);
            linked.add(v);
            refW.writeFloatNoTag(v);
        }
        byte[] expected = refW.finish();
        int size = sample.length * 4;
        assertEquals(expected.length, size);
        assertEquals(expected.length, PackedWire.sizeFloat(arrList, "f"));
        assertEquals(expected.length, PackedWire.sizeFloat(linked, "f"));

        ProtoWriter wArr = ProtoWriter.of(size);
        PackedWire.writeFloat(wArr, sample);
        assertArrayEquals(expected, wArr.finish());

        ProtoWriter wPrim = ProtoWriter.of(size);
        PackedWire.writeFloat(wPrim, prim);
        assertArrayEquals(expected, wPrim.finish());

        ProtoWriter wArrList = ProtoWriter.of(size);
        PackedWire.writeFloat(wArrList, arrList, "f");
        assertArrayEquals(expected, wArrList.finish());

        ProtoWriter wLinked = ProtoWriter.of(size);
        PackedWire.writeFloat(wLinked, linked, "f");
        assertArrayEquals(expected, wLinked.finish());

        byte[] framed = frame(expected);
        FloatArrayList outPrim = new FloatArrayList();
        PackedWire.readFloat(ProtoReader.of(framed), outPrim);
        assertFloatBitsEqual(sample, outPrim.toFloatArray());

        FloatArrayList merged = new FloatArrayList();
        merged.addFloat(-0.0f);
        PackedWire.readFloat(ProtoReader.of(framed), merged);
        assertEquals(sample.length + 1, merged.size());
        assertEquals(Float.floatToRawIntBits(-0.0f), Float.floatToRawIntBits(merged.getFloat(0)));

        ArrayList<Float> outArr = new ArrayList<>();
        PackedWire.readFloat(ProtoReader.of(framed), outArr);
        assertEquals(arrList.size(), outArr.size());
        for (int i = 0; i < sample.length; i++) {
            assertEquals(Float.floatToRawIntBits(sample[i]), Float.floatToRawIntBits(outArr.get(i)));
        }

        LinkedList<Float> outLinked = new LinkedList<>();
        PackedWire.readFloat(ProtoReader.of(framed), outLinked);
        assertEquals(linked.size(), outLinked.size());
    }

    private static void verifyDoubleSample(double[] sample) {
        DoubleArrayList prim = new DoubleArrayList();
        ArrayList<Double> arrList = new ArrayList<>();
        LinkedList<Double> linked = new LinkedList<>();
        ProtoWriter refW = ProtoWriter.of(sample.length * 8);
        for (double v : sample) {
            prim.addDouble(v);
            arrList.add(v);
            linked.add(v);
            refW.writeDoubleNoTag(v);
        }
        byte[] expected = refW.finish();
        int size = sample.length * 8;
        assertEquals(expected.length, size);
        assertEquals(expected.length, PackedWire.sizeDouble(arrList, "d"));
        assertEquals(expected.length, PackedWire.sizeDouble(linked, "d"));

        ProtoWriter wArr = ProtoWriter.of(size);
        PackedWire.writeDouble(wArr, sample);
        assertArrayEquals(expected, wArr.finish());

        ProtoWriter wPrim = ProtoWriter.of(size);
        PackedWire.writeDouble(wPrim, prim);
        assertArrayEquals(expected, wPrim.finish());

        ProtoWriter wArrList = ProtoWriter.of(size);
        PackedWire.writeDouble(wArrList, arrList, "d");
        assertArrayEquals(expected, wArrList.finish());

        ProtoWriter wLinked = ProtoWriter.of(size);
        PackedWire.writeDouble(wLinked, linked, "d");
        assertArrayEquals(expected, wLinked.finish());

        byte[] framed = frame(expected);
        DoubleArrayList outPrim = new DoubleArrayList();
        PackedWire.readDouble(ProtoReader.of(framed), outPrim);
        assertDoubleBitsEqual(sample, outPrim.toDoubleArray());

        DoubleArrayList merged = new DoubleArrayList();
        merged.addDouble(-0.0d);
        PackedWire.readDouble(ProtoReader.of(framed), merged);
        assertEquals(sample.length + 1, merged.size());
        assertEquals(Double.doubleToRawLongBits(-0.0d), Double.doubleToRawLongBits(merged.getDouble(0)));

        ArrayList<Double> outArr = new ArrayList<>();
        PackedWire.readDouble(ProtoReader.of(framed), outArr);
        assertEquals(arrList.size(), outArr.size());
        for (int i = 0; i < sample.length; i++) {
            assertEquals(Double.doubleToRawLongBits(sample[i]), Double.doubleToRawLongBits(outArr.get(i)));
        }

        LinkedList<Double> outLinked = new LinkedList<>();
        PackedWire.readDouble(ProtoReader.of(framed), outLinked);
        assertEquals(linked.size(), outLinked.size());
    }

    private static void verifyBoolSample(boolean[] sample) {
        BooleanArrayList prim = new BooleanArrayList();
        ArrayList<Boolean> arrList = new ArrayList<>();
        LinkedList<Boolean> linked = new LinkedList<>();
        ProtoWriter refW = ProtoWriter.of(sample.length);
        for (boolean v : sample) {
            prim.addBoolean(v);
            arrList.add(v);
            linked.add(v);
            refW.writeBoolNoTag(v);
        }
        byte[] expected = refW.finish();
        int size = sample.length;
        assertEquals(expected.length, size);
        assertEquals(expected.length, PackedWire.sizeBool(arrList, "b"));
        assertEquals(expected.length, PackedWire.sizeBool(linked, "b"));

        ProtoWriter wArr = ProtoWriter.of(size);
        PackedWire.writeBool(wArr, sample);
        assertArrayEquals(expected, wArr.finish());

        ProtoWriter wPrim = ProtoWriter.of(size);
        PackedWire.writeBool(wPrim, prim);
        assertArrayEquals(expected, wPrim.finish());

        ProtoWriter wArrList = ProtoWriter.of(size);
        PackedWire.writeBool(wArrList, arrList, "b");
        assertArrayEquals(expected, wArrList.finish());

        ProtoWriter wLinked = ProtoWriter.of(size);
        PackedWire.writeBool(wLinked, linked, "b");
        assertArrayEquals(expected, wLinked.finish());

        byte[] framed = frame(expected);
        BooleanArrayList outPrim = new BooleanArrayList();
        PackedWire.readBool(ProtoReader.of(framed), outPrim);
        assertArrayEquals(sample, outPrim.toBooleanArray());

        ArrayList<Boolean> outArr = new ArrayList<>();
        PackedWire.readBool(ProtoReader.of(framed), outArr);
        assertEquals(arrList, outArr);

        LinkedList<Boolean> outLinked = new LinkedList<>();
        PackedWire.readBool(ProtoReader.of(framed), outLinked);
        assertEquals(linked, outLinked);
    }

    private static void assertIntReadRejects(
        byte[] framed,
        BiConsumer<ProtoReader, IntArrayList> readPrim,
        BiConsumer<ProtoReader, Collection<Integer>> readBoxed) {
        byte[] withTrailer = appendTrailer(framed);

        IntArrayList prim = new IntArrayList();
        prim.addInt(123);
        ProtoReader r1 = ProtoReader.of(withTrailer);
        ProtoException ex1 = assertThrows(ProtoException.class, () -> readPrim.accept(r1, prim));
        assertEquals(ProtoException.Kind.DECODE_ERROR, ex1.kind());
        assertEquals(List.of(123), prim);
        assertOuterLimitRestored(r1, withTrailer.length);

        List<Integer> boxed = new ArrayList<>();
        ProtoReader r2 = ProtoReader.of(withTrailer);
        ProtoException ex2 = assertThrows(ProtoException.class, () -> readBoxed.accept(r2, boxed));
        assertEquals(ProtoException.Kind.DECODE_ERROR, ex2.kind());
        assertOuterLimitRestored(r2, withTrailer.length);
    }

    private static void assertLongReadRejects(
        byte[] framed,
        BiConsumer<ProtoReader, LongArrayList> readPrim,
        BiConsumer<ProtoReader, Collection<Long>> readBoxed) {
        byte[] withTrailer = appendTrailer(framed);

        LongArrayList prim = new LongArrayList();
        prim.addLong(456L);
        ProtoReader r1 = ProtoReader.of(withTrailer);
        ProtoException ex1 = assertThrows(ProtoException.class, () -> readPrim.accept(r1, prim));
        assertEquals(ProtoException.Kind.DECODE_ERROR, ex1.kind());
        assertEquals(List.of(456L), prim);
        assertOuterLimitRestored(r1, withTrailer.length);

        List<Long> boxed = new ArrayList<>();
        ProtoReader r2 = ProtoReader.of(withTrailer);
        ProtoException ex2 = assertThrows(ProtoException.class, () -> readBoxed.accept(r2, boxed));
        assertEquals(ProtoException.Kind.DECODE_ERROR, ex2.kind());
        assertOuterLimitRestored(r2, withTrailer.length);
    }

    private static void assertFloatReadRejects(byte[] framed) {
        byte[] withTrailer = appendTrailer(framed);

        FloatArrayList prim = new FloatArrayList();
        prim.addFloat(1.5f);
        ProtoReader r1 = ProtoReader.of(withTrailer);
        ProtoException ex1 = assertThrows(ProtoException.class, () -> PackedWire.readFloat(r1, prim));
        assertEquals(ProtoException.Kind.DECODE_ERROR, ex1.kind());
        assertEquals(List.of(1.5f), prim);
        assertOuterLimitRestored(r1, withTrailer.length);

        ProtoReader r2 = ProtoReader.of(withTrailer);
        ProtoException ex2 = assertThrows(ProtoException.class, () -> PackedWire.readFloat(r2, new LinkedList<>()));
        assertEquals(ProtoException.Kind.DECODE_ERROR, ex2.kind());
        assertOuterLimitRestored(r2, withTrailer.length);
    }

    private static void assertDoubleReadRejects(byte[] framed) {
        byte[] withTrailer = appendTrailer(framed);

        DoubleArrayList prim = new DoubleArrayList();
        prim.addDouble(2.5d);
        ProtoReader r1 = ProtoReader.of(withTrailer);
        ProtoException ex1 = assertThrows(ProtoException.class, () -> PackedWire.readDouble(r1, prim));
        assertEquals(ProtoException.Kind.DECODE_ERROR, ex1.kind());
        assertEquals(List.of(2.5d), prim);
        assertOuterLimitRestored(r1, withTrailer.length);

        ProtoReader r2 = ProtoReader.of(withTrailer);
        ProtoException ex2 = assertThrows(ProtoException.class, () -> PackedWire.readDouble(r2, new LinkedList<>()));
        assertEquals(ProtoException.Kind.DECODE_ERROR, ex2.kind());
        assertOuterLimitRestored(r2, withTrailer.length);
    }

    private static void assertBoolReadRejects(byte[] framed) {
        byte[] withTrailer = appendTrailer(framed);

        BooleanArrayList prim = new BooleanArrayList();
        prim.addBoolean(true);
        ProtoReader r1 = ProtoReader.of(withTrailer);
        ProtoException ex1 = assertThrows(ProtoException.class, () -> PackedWire.readBool(r1, prim));
        assertEquals(ProtoException.Kind.DECODE_ERROR, ex1.kind());
        assertEquals(List.of(true), prim);
        assertOuterLimitRestored(r1, withTrailer.length);

        ProtoReader r2 = ProtoReader.of(withTrailer);
        ProtoException ex2 = assertThrows(ProtoException.class, () -> PackedWire.readBool(r2, new ArrayList<>()));
        assertEquals(ProtoException.Kind.DECODE_ERROR, ex2.kind());
        assertOuterLimitRestored(r2, withTrailer.length);
    }

    private static final int TRAILER_BYTES = 5;

    private static byte[] appendTrailer(byte[] framed) {
        byte[] out = Arrays.copyOf(framed, framed.length + TRAILER_BYTES);
        for (int i = 0; i < TRAILER_BYTES; i++) {
            out[framed.length + i] = (byte) (0x11 * (i + 1));
        }
        return out;
    }

    private static void assertOuterLimitRestored(ProtoReader reader, int totalLength) {
        assertEquals(totalLength - reader.position(), reader.remaining());
        assertTrue(reader.remaining() >= TRAILER_BYTES);
    }

    @Test
    void fixedWidthSizeRejectsShiftOverflowWithEncodeError() {
        List<Integer> tooMany32 = new java.util.AbstractList<>() {
            @Override
            public Integer get(int index) {
                throw new AssertionError("must fail before element access");
            }

            @Override
            public int size() {
                return (Integer.MAX_VALUE >>> 2) + 1;
            }
        };
        List<Float> tooManyFloat = new java.util.AbstractList<>() {
            @Override
            public Float get(int index) {
                throw new AssertionError("must fail before element access");
            }

            @Override
            public int size() {
                return (Integer.MAX_VALUE >>> 2) + 1;
            }
        };
        List<Long> tooMany64 = new java.util.AbstractList<>() {
            @Override
            public Long get(int index) {
                throw new AssertionError("must fail before element access");
            }

            @Override
            public int size() {
                return (Integer.MAX_VALUE >>> 3) + 1;
            }
        };
        List<Double> tooManyDouble = new java.util.AbstractList<>() {
            @Override
            public Double get(int index) {
                throw new AssertionError("must fail before element access");
            }

            @Override
            public int size() {
                return (Integer.MAX_VALUE >>> 3) + 1;
            }
        };

        assertEncodeError(() -> PackedWire.sizeFixed32(tooMany32, "f32"));
        assertEncodeError(() -> PackedWire.sizeFloat(tooManyFloat, "fl"));
        assertEncodeError(() -> PackedWire.sizeFixed64(tooMany64, "f64"));
        assertEncodeError(() -> PackedWire.sizeDouble(tooManyDouble, "db"));
    }

    @Test
    void fullWidthVarintsAndSafeLimitTenBoundaryRoundTrip() {
        int[] intBoundaries = {
            0, 1, -1, 127, 128, -128, 16_383, 16_384, -16_384,
            (1 << 21) - 1, 1 << 21, -(1 << 21),
            (1 << 28) - 1, 1 << 28, -(1 << 28),
            Integer.MIN_VALUE, Integer.MAX_VALUE, -2, 0x8000_0001, 0xABCD_EF01
        };
        // Test each boundary value as the final element after varying 1B prefix counts (0..12),
        // exercising both safe-zone (<= limit - 10) and tail (> limit - 10) for write & read.
        for (int prefixCount = 0; prefixCount <= 12; prefixCount++) {
            for (int tailVal : intBoundaries) {
                int[] arr = new int[prefixCount + 1];
                for (int i = 0; i < prefixCount; i++) {
                    arr[i] = i;
                }
                arr[prefixCount] = tailVal;
                verifyIntType("int32-p" + prefixCount, arr,
                    PackedWire::sizeInt32, PackedWire::sizeInt32, PackedWire::sizeInt32,
                    PackedWire::writeInt32, PackedWire::writeInt32, PackedWire::writeInt32,
                    PackedWire::readInt32, PackedWire::readInt32,
                    ProtoWriter::writeInt32NoTag);
                verifyIntType("uint32-p" + prefixCount, arr,
                    PackedWire::sizeUInt32, PackedWire::sizeUInt32, PackedWire::sizeUInt32,
                    PackedWire::writeUInt32, PackedWire::writeUInt32, PackedWire::writeUInt32,
                    PackedWire::readInt32, PackedWire::readInt32,
                    ProtoWriter::writeUInt32NoTag);
                verifyIntType("sint32-p" + prefixCount, arr,
                    PackedWire::sizeSInt32, PackedWire::sizeSInt32, PackedWire::sizeSInt32,
                    PackedWire::writeSInt32, PackedWire::writeSInt32, PackedWire::writeSInt32,
                    PackedWire::readSInt32, PackedWire::readSInt32,
                    ProtoWriter::writeSInt32NoTag);
            }
        }

        // Exact 9 / 10 / 11 byte remaining boundary layouts: prefix + target + trailing 1B elements.
        int[][] intTailLayouts = {
            // Remaining 10B at negative int32 (hits safe-zone exactly)
            {1, 2, -1},
            // Remaining 11B at negative int32 (hits safe-zone + 1B tail)
            {1, 2, Integer.MIN_VALUE, 7},
            // Remaining 9B at 5B uint32 + 4B uint32 (hits tail loop)
            {1, 2, 3, Integer.MAX_VALUE, (1 << 21) + 5},
            // Full mixed widths followed by 1..5B and 10B elements
            intBoundaries
        };
        for (int[] layout : intTailLayouts) {
            verifyIntType("int32-layout", layout,
                PackedWire::sizeInt32, PackedWire::sizeInt32, PackedWire::sizeInt32,
                PackedWire::writeInt32, PackedWire::writeInt32, PackedWire::writeInt32,
                PackedWire::readInt32, PackedWire::readInt32,
                ProtoWriter::writeInt32NoTag);
            verifyIntType("uint32-layout", layout,
                PackedWire::sizeUInt32, PackedWire::sizeUInt32, PackedWire::sizeUInt32,
                PackedWire::writeUInt32, PackedWire::writeUInt32, PackedWire::writeUInt32,
                PackedWire::readInt32, PackedWire::readInt32,
                ProtoWriter::writeUInt32NoTag);
            verifyIntType("sint32-layout", layout,
                PackedWire::sizeSInt32, PackedWire::sizeSInt32, PackedWire::sizeSInt32,
                PackedWire::writeSInt32, PackedWire::writeSInt32, PackedWire::writeSInt32,
                PackedWire::readSInt32, PackedWire::readSInt32,
                ProtoWriter::writeSInt32NoTag);
        }

        // Tail 1B/2B fast path & exact overflow boundary (matches WireBench.Packed 0..255 + small tail cases).
        int[][] tailFastCases = {
            java.util.stream.IntStream.range(0, 256).toArray(),
            {1, 2, 127, 128, 255},
            {200, 201, 202, 203},
            {1, 2, 3, 4, 5},
            {128, 129, -1, 130, 5}
        };
        for (int[] sample : tailFastCases) {
            assertExactAndOverflow("int32-tail", w -> PackedWire.writeInt32(w, sample), PackedWire.sizeInt32(sample),
                r -> {
                    IntArrayList out = new IntArrayList();
                    PackedWire.readInt32(r, out);
                    assertArrayEquals(sample, out.toIntArray());
                });
            assertExactAndOverflow("uint32-tail", w -> PackedWire.writeUInt32(w, sample), PackedWire.sizeUInt32(sample),
                r -> {
                    IntArrayList out = new IntArrayList();
                    PackedWire.readInt32(r, out);
                    assertArrayEquals(sample, out.toIntArray());
                });
            assertExactAndOverflow("sint32-tail", w -> PackedWire.writeSInt32(w, sample), PackedWire.sizeSInt32(sample),
                r -> {
                    IntArrayList out = new IntArrayList();
                    PackedWire.readSInt32(r, out);
                    assertArrayEquals(sample, out.toIntArray());
                });
        }

        long[] longBoundaries = {
            0L, 1L, -1L, 127L, 128L, -128L, 16_383L, 16_384L, -16_384L,
            (1L << 21) - 1, 1L << 21,
            (1L << 28) - 1, 1L << 28,
            (1L << 35) - 1, 1L << 35,
            (1L << 42) - 1, 1L << 42,
            (1L << 49) - 1, 1L << 49,
            (1L << 56) - 1, 1L << 56,
            Long.MAX_VALUE, Long.MIN_VALUE, -2L, 0xC100_0000_0000_0000L, 0x8123_4567_89AB_CDEFL
        };
        for (int suffixOnes : new int[]{0, 1, 2}) {
            for (long val : longBoundaries) {
                long[] arr = new long[3 + suffixOnes];
                arr[0] = 1L;
                arr[1] = 2L;
                arr[2] = val;
                for (int k = 0; k < suffixOnes; k++) {
                    arr[3 + k] = 42L + k;
                }
                verifyLongType("int64-s" + suffixOnes, arr,
                    PackedWire::sizeInt64, PackedWire::sizeInt64, PackedWire::sizeInt64,
                    PackedWire::writeInt64, PackedWire::writeInt64, PackedWire::writeInt64,
                    PackedWire::readInt64, PackedWire::readInt64,
                    ProtoWriter::writeUInt64NoTag);
                verifyLongType("sint64-s" + suffixOnes, arr,
                    PackedWire::sizeSInt64, PackedWire::sizeSInt64, PackedWire::sizeSInt64,
                    PackedWire::writeSInt64, PackedWire::writeSInt64, PackedWire::writeSInt64,
                    PackedWire::readSInt64, PackedWire::readSInt64,
                    ProtoWriter::writeSInt64NoTag);
            }
        }
        verifyLongType("int64-all", longBoundaries,
            PackedWire::sizeInt64, PackedWire::sizeInt64, PackedWire::sizeInt64,
            PackedWire::writeInt64, PackedWire::writeInt64, PackedWire::writeInt64,
            PackedWire::readInt64, PackedWire::readInt64,
            ProtoWriter::writeUInt64NoTag);
        verifyLongType("sint64-all", longBoundaries,
            PackedWire::sizeSInt64, PackedWire::sizeSInt64, PackedWire::sizeSInt64,
            PackedWire::writeSInt64, PackedWire::writeSInt64, PackedWire::writeSInt64,
            PackedWire::readSInt64, PackedWire::readSInt64,
            ProtoWriter::writeSInt64NoTag);
    }

    @Test
    void limitTenBoundaryTruncatedAndMalformedErrorsMatchProtoReader() {
        // 9B all-continuation (tail loop -> truncated varint)
        byte[] trunc9 = filled(9, (byte) 0x80);
        // 1B valid + 9B all-continuation (total 10B -> 1B read in main loop, 9B in tail loop -> truncated varint)
        byte[] validThenTrunc9 = new byte[10];
        validThenTrunc9[0] = 0x05;
        Arrays.fill(validThenTrunc9, 1, 10, (byte) 0x80);
        // 10B all-continuation (exact safe-zone limit - 10 -> malformed varint)
        byte[] malformed10 = filled(10, (byte) 0x80);
        // 1B valid + 10B all-continuation (total 11B -> exact safe-zone on 2nd element -> malformed varint)
        byte[] validThenMalformed10 = new byte[11];
        validThenMalformed10[0] = 0x05;
        Arrays.fill(validThenMalformed10, 1, 11, (byte) 0x80);
        // 11B malformed varint (10 continuations + terminator -> malformed varint)
        byte[] malformed11 = bytes(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x01);

        for (byte[] trunc : new byte[][]{trunc9, validThenTrunc9}) {
            assertVarintDecodeErrorMessage(frame(trunc), "truncated varint");
        }
        for (byte[] bad : new byte[][]{malformed10, validThenMalformed10, malformed11}) {
            assertVarintDecodeErrorMessage(frame(bad), "malformed varint");
        }
    }

    private static void assertVarintDecodeErrorMessage(byte[] framed, String expectedMessage) {
        byte[] withTrailer = appendTrailer(framed);

        IntArrayList i1 = new IntArrayList();
        i1.addInt(99);
        ProtoReader ri1 = ProtoReader.of(withTrailer);
        ProtoException exi1 = assertThrows(ProtoException.class, () -> PackedWire.readInt32(ri1, i1));
        assertEquals(ProtoException.Kind.DECODE_ERROR, exi1.kind());
        assertEquals(expectedMessage, exi1.getMessage());
        assertEquals(List.of(99), i1);
        assertOuterLimitRestored(ri1, withTrailer.length);

        IntArrayList i2 = new IntArrayList();
        i2.addInt(99);
        ProtoReader ri2 = ProtoReader.of(withTrailer);
        ProtoException exi2 = assertThrows(ProtoException.class, () -> PackedWire.readSInt32(ri2, i2));
        assertEquals(ProtoException.Kind.DECODE_ERROR, exi2.kind());
        assertEquals(expectedMessage, exi2.getMessage());
        assertEquals(List.of(99), i2);
        assertOuterLimitRestored(ri2, withTrailer.length);

        LongArrayList l1 = new LongArrayList();
        l1.addLong(99L);
        ProtoReader rl1 = ProtoReader.of(withTrailer);
        ProtoException exl1 = assertThrows(ProtoException.class, () -> PackedWire.readInt64(rl1, l1));
        assertEquals(ProtoException.Kind.DECODE_ERROR, exl1.kind());
        assertEquals(expectedMessage, exl1.getMessage());
        assertEquals(List.of(99L), l1);
        assertOuterLimitRestored(rl1, withTrailer.length);

        LongArrayList l2 = new LongArrayList();
        l2.addLong(99L);
        ProtoReader rl2 = ProtoReader.of(withTrailer);
        ProtoException exl2 = assertThrows(ProtoException.class, () -> PackedWire.readSInt64(rl2, l2));
        assertEquals(ProtoException.Kind.DECODE_ERROR, exl2.kind());
        assertEquals(expectedMessage, exl2.getMessage());
        assertEquals(List.of(99L), l2);
        assertOuterLimitRestored(rl2, withTrailer.length);
    }

    private static void assertEncodeError(Runnable action) {
        ProtoException ex = assertThrows(ProtoException.class, action::run);
        assertEquals(ProtoException.Kind.ENCODE_ERROR, ex.kind());
    }

    private static void assertFloatBitsEqual(float[] expected, float[] actual) {
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals(Float.floatToRawIntBits(expected[i]), Float.floatToRawIntBits(actual[i]), "i=" + i);
        }
    }

    private static void assertDoubleBitsEqual(double[] expected, double[] actual) {
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals(Double.doubleToRawLongBits(expected[i]), Double.doubleToRawLongBits(actual[i]), "i=" + i);
        }
    }

    private static byte[] frame(byte[] payload) {
        ProtoWriter w = ProtoWriter.of(CodedSize.uint32NoTag(payload.length) + payload.length);
        w.writeUInt32NoTag(payload.length);
        w.writeRawBytes(payload, 0, payload.length);
        return w.finish();
    }

    private static byte[] bytes(int... values) {
        byte[] out = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            out[i] = (byte) values[i];
        }
        return out;
    }

    private static byte[] filled(int length, byte value) {
        byte[] out = new byte[length];
        Arrays.fill(out, value);
        return out;
    }

    @FunctionalInterface
    private interface TriConsumer<A, B, C> {
        void accept(A a, B b, C c);
    }
}

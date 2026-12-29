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

package io.github.rawvoid.protovia.collect;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link CollectSpi} backing-array SPI contracts and encapsulation boundaries.
 *
 * @author Rawvoid
 */
class CollectSpiTest {

    @Test
    void ensureRawArrayGrowsAndPreservesUncommittedElementsAcrossAllPrimitiveLists() {
        IntArrayList ints = new IntArrayList();
        int[] iArr = CollectSpi.rawArray(ints);
        int n = 0;
        for (int i = 0; i < 64; i++) {
            if (n == iArr.length) {
                iArr = CollectSpi.ensureRawArray(ints, n + 1);
            }
            iArr[n++] = i * 7 - 50;
        }
        CollectSpi.setSizeAfterAppend(ints, n);
        assertEquals(64, ints.size());
        assertSame(iArr, CollectSpi.rawArray(ints));
        for (int i = 0; i < 64; i++) {
            assertEquals(i * 7 - 50, ints.getInt(i));
        }

        LongArrayList longs = new LongArrayList();
        longs.addLong(99L);
        long[] lArr = CollectSpi.ensureRawArray(longs, 32);
        assertTrue(lArr.length >= 32);
        assertEquals(99L, lArr[0]);
        for (int i = 1; i < 32; i++) {
            lArr[i] = 1_000_000_000_000L * i;
        }
        CollectSpi.setSizeAfterAppend(longs, 32);
        assertEquals(32, longs.size());
        assertEquals(99L, longs.getLong(0));
        assertEquals(31_000_000_000_000L, longs.getLong(31));

        FloatArrayList floats = new FloatArrayList();
        float[] fArr = CollectSpi.ensureRawArray(floats, 16);
        fArr[0] = -0.0f;
        fArr[1] = Float.NaN;
        fArr[2] = 3.5f;
        CollectSpi.setSizeAfterAppend(floats, 3);
        assertEquals(Float.floatToRawIntBits(-0.0f), Float.floatToRawIntBits(floats.getFloat(0)));
        assertTrue(Float.isNaN(floats.getFloat(1)));
        assertEquals(3.5f, floats.getFloat(2));

        DoubleArrayList doubles = new DoubleArrayList();
        double[] dArr = CollectSpi.ensureRawArray(doubles, 20);
        for (int i = 0; i < 20; i++) {
            dArr[i] = i * 0.25d;
        }
        CollectSpi.setSizeAfterAppend(doubles, 20);
        assertEquals(20, doubles.size());
        assertEquals(4.75d, doubles.getDouble(19));

        BooleanArrayList bools = new BooleanArrayList();
        boolean[] bArr = CollectSpi.rawArray(bools);
        int bn = 0;
        for (int i = 0; i < 35; i++) {
            if (bn == bArr.length) {
                bArr = CollectSpi.ensureRawArray(bools, bn + 1);
            }
            bArr[bn++] = (i & 1) == 0;
        }
        CollectSpi.setSizeAfterAppend(bools, bn);
        assertEquals(35, bools.size());
        assertArrayEquals(
            new boolean[]{true, false, true, false},
            new boolean[]{bools.getBoolean(0), bools.getBoolean(1), bools.getBoolean(2), bools.getBoolean(3)});
    }

    @Test
    void negativeCapacityAndInvalidCommitSizeThrow() {
        IntArrayList ints = new IntArrayList();
        assertThrows(OutOfMemoryError.class, () -> CollectSpi.ensureRawArray(ints, -1));
        assertThrows(OutOfMemoryError.class, () -> CollectSpi.ensureRawArray(new LongArrayList(), -1));
        assertThrows(OutOfMemoryError.class, () -> CollectSpi.ensureRawArray(new FloatArrayList(), -1));
        assertThrows(OutOfMemoryError.class, () -> CollectSpi.ensureRawArray(new DoubleArrayList(), -1));
        assertThrows(OutOfMemoryError.class, () -> CollectSpi.ensureRawArray(new BooleanArrayList(), -1));

        ints.addInt(1);
        ints.addInt(2);
        assertThrows(IndexOutOfBoundsException.class, () -> CollectSpi.setSizeAfterAppend(ints, 1));
        assertThrows(IndexOutOfBoundsException.class,
            () -> CollectSpi.setSizeAfterAppend(ints, CollectSpi.rawArray(ints).length + 1));
    }

    @Test
    void primitiveListsDoNotLeakInternalSpiMethodsPublicly() {
        Set<String> forbidden = Set.of(
            "rawArray",
            "ensureRawArray",
            "ensureCapacityForAppend",
            "setSizeAfterAppend",
            "capacity");
        List<Class<?>> types = List.of(
            IntArrayList.class,
            LongArrayList.class,
            FloatArrayList.class,
            DoubleArrayList.class,
            BooleanArrayList.class);
        for (Class<?> type : types) {
            for (Method m : type.getMethods()) {
                assertFalse(forbidden.contains(m.getName()),
                    type.getSimpleName() + " must not publicly expose " + m.getName());
            }
        }
    }
}

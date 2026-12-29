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

/**
 * Pure static SPI gateway exposing bulk backing-array operations on primitive lists to internal
 * runtime kernels (binary wire and JSON) without introducing dependencies from {@code collect}.
 *
 * @implNote Internal runtime SPI; not a stable user API.
 * @author Rawvoid
 */
public final class CollectSpi {

    private CollectSpi() {
    }

    public static void ensureCapacityForAppend(IntArrayList list, int additional) {
        list.ensureCapacityForAppend(additional);
    }

    public static int[] rawArray(IntArrayList list) {
        return list.rawArray();
    }

    public static int[] ensureRawArray(IntArrayList list, int minCapacity) {
        return list.ensureRawArray(minCapacity);
    }

    public static void setSizeAfterAppend(IntArrayList list, int newSize) {
        list.setSizeAfterAppend(newSize);
    }

    public static void ensureCapacityForAppend(LongArrayList list, int additional) {
        list.ensureCapacityForAppend(additional);
    }

    public static long[] rawArray(LongArrayList list) {
        return list.rawArray();
    }

    public static long[] ensureRawArray(LongArrayList list, int minCapacity) {
        return list.ensureRawArray(minCapacity);
    }

    public static void setSizeAfterAppend(LongArrayList list, int newSize) {
        list.setSizeAfterAppend(newSize);
    }

    public static void ensureCapacityForAppend(FloatArrayList list, int additional) {
        list.ensureCapacityForAppend(additional);
    }

    public static float[] rawArray(FloatArrayList list) {
        return list.rawArray();
    }

    public static float[] ensureRawArray(FloatArrayList list, int minCapacity) {
        return list.ensureRawArray(minCapacity);
    }

    public static void setSizeAfterAppend(FloatArrayList list, int newSize) {
        list.setSizeAfterAppend(newSize);
    }

    public static void ensureCapacityForAppend(DoubleArrayList list, int additional) {
        list.ensureCapacityForAppend(additional);
    }

    public static double[] rawArray(DoubleArrayList list) {
        return list.rawArray();
    }

    public static double[] ensureRawArray(DoubleArrayList list, int minCapacity) {
        return list.ensureRawArray(minCapacity);
    }

    public static void setSizeAfterAppend(DoubleArrayList list, int newSize) {
        list.setSizeAfterAppend(newSize);
    }

    public static void ensureCapacityForAppend(BooleanArrayList list, int additional) {
        list.ensureCapacityForAppend(additional);
    }

    public static boolean[] rawArray(BooleanArrayList list) {
        return list.rawArray();
    }

    public static boolean[] ensureRawArray(BooleanArrayList list, int minCapacity) {
        return list.ensureRawArray(minCapacity);
    }

    public static void setSizeAfterAppend(BooleanArrayList list, int newSize) {
        list.setSizeAfterAppend(newSize);
    }
}

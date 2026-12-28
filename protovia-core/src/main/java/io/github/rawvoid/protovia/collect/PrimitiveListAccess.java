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

import io.github.rawvoid.protovia.wire.PackedWire;

import java.util.Objects;

/**
 * Capability-gated runtime bridge exposing bulk backing-array access on primitive lists solely to
 * {@link PackedWire}. External callers cannot obtain a {@link PackedWire.AccessToken}.
 *
 * @implNote Internal runtime SPI; not a stable user API.
 * @author Rawvoid
 */
public final class PrimitiveListAccess {

    private static final PrimitiveListAccess INSTANCE = new PrimitiveListAccess();

    private PrimitiveListAccess() {
    }

    /**
     * Returns the singleton accessor when presented with {@link PackedWire}'s private capability token.
     *
     * @param token non-null capability token instantiated exclusively by {@link PackedWire}
     * @return bulk primitive-list accessor
     */
    public static PrimitiveListAccess create(PackedWire.AccessToken token) {
        Objects.requireNonNull(token, "token");
        return INSTANCE;
    }

    public void ensureCapacityForAppend(IntArrayList list, int additional) {
        list.ensureCapacityForAppend(additional);
    }

    public int[] rawArray(IntArrayList list) {
        return list.rawArray();
    }

    public void setSizeAfterAppend(IntArrayList list, int newSize) {
        list.setSizeAfterAppend(newSize);
    }

    public void ensureCapacityForAppend(LongArrayList list, int additional) {
        list.ensureCapacityForAppend(additional);
    }

    public long[] rawArray(LongArrayList list) {
        return list.rawArray();
    }

    public void setSizeAfterAppend(LongArrayList list, int newSize) {
        list.setSizeAfterAppend(newSize);
    }

    public void ensureCapacityForAppend(FloatArrayList list, int additional) {
        list.ensureCapacityForAppend(additional);
    }

    public float[] rawArray(FloatArrayList list) {
        return list.rawArray();
    }

    public void setSizeAfterAppend(FloatArrayList list, int newSize) {
        list.setSizeAfterAppend(newSize);
    }

    public void ensureCapacityForAppend(DoubleArrayList list, int additional) {
        list.ensureCapacityForAppend(additional);
    }

    public double[] rawArray(DoubleArrayList list) {
        return list.rawArray();
    }

    public void setSizeAfterAppend(DoubleArrayList list, int newSize) {
        list.setSizeAfterAppend(newSize);
    }

    public void ensureCapacityForAppend(BooleanArrayList list, int additional) {
        list.ensureCapacityForAppend(additional);
    }

    public boolean[] rawArray(BooleanArrayList list) {
        return list.rawArray();
    }

    public void setSizeAfterAppend(BooleanArrayList list, int newSize) {
        list.setSizeAfterAppend(newSize);
    }
}

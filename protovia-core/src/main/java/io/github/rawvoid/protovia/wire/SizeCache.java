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

import java.util.Arrays;

/**
 * Per-serialization table of length-delimited sizes (nested messages, packed blobs, map entries)
 * and auxiliary cached objects (such as sorted deterministic map entries).
 *
 * <p>Slots are reserved in pre-order before recursing, then filled with the computed size. Writers
 * consume the same slots in pre-order via {@link #takeOrNegative()} and {@link #takeObjectOrNull()},
 * so a nested {@code computeSize} never runs twice. Backing arrays start as shared empty singletons
 * so flat messages allocate neither array.
 *
 * <p>{@link #NOOP} discards reservations and cached objects; {@link #takeOrNegative()} returns
 * {@code -1} and {@link #takeObjectOrNull()} returns {@code null}.
 *
 * @implNote Generated-code runtime SPI; not a stable user API. Generated codecs and
 *     {@code protovia-core} must come from matching versions.
 * @author Rawvoid
 */
public final class SizeCache {

    private static final int[] EMPTY_INTS = new int[0];
    private static final Object[] EMPTY_OBJECTS = new Object[0];
    private static final int INITIAL_CAPACITY = 8;
    private static final int MAX_ARRAY_SIZE = Integer.MAX_VALUE - 8;

    public static final SizeCache NOOP = new SizeCache(true);

    private final boolean noop;
    private int[] slots = EMPTY_INTS;
    private int writePos;
    private int readPos;
    private Object[] objects = EMPTY_OBJECTS;
    private int objWritePos;
    private int objReadPos;

    public SizeCache() {
        this(false);
    }

    private SizeCache(boolean noop) {
        this.noop = noop;
    }

    /**
     * Ensures the int-size backing array can accept at least {@code n} additional reservations
     * without further resizing.
     *
     * @param n number of additional int-size slots to preallocate; non-positive values are ignored
     * @throws IllegalStateException if the required capacity exceeds the maximum array size
     */
    public void ensureAdditional(int n) {
        if (noop || n <= 0) {
            return;
        }
        int p = writePos;
        int[] s = slots;
        if (n <= s.length - p) {
            return;
        }
        int newCap = nextCapacity(p, n);
        slots = s.length == 0 ? new int[newCap] : Arrays.copyOf(s, newCap);
    }

    static int nextCapacity(int currentPos, int additional) {
        if (additional > MAX_ARRAY_SIZE - currentPos) {
            throw new IllegalStateException("SizeCache capacity overflow");
        }
        int needed = currentPos + additional;
        return needed > (1 << 30)
            ? MAX_ARRAY_SIZE
            : Math.max(INITIAL_CAPACITY, Integer.highestOneBit(needed - 1) << 1);
    }

    public int reserve() {
        int[] s = slots;
        int p = writePos;
        if (p == s.length) {
            return growAndReserve();
        }
        writePos = p + 1;
        return p;
    }

    private int growAndReserve() {
        if (noop) {
            return -1;
        }
        int[] s = slots;
        slots = s.length == 0
            ? new int[INITIAL_CAPACITY]
            : Arrays.copyOf(s, growCapacity(s.length));
        return writePos++;
    }

    public void set(int index, int size) {
        if (index >= 0) {
            slots[index] = size;
        }
    }

    public void push(int size) {
        set(reserve(), size);
    }

    /**
     * Returns the next cached size, or {@code -1} if no cached size is queued.
     *
     * @return next cached size, or {@code -1} when exhausted
     */
    public int takeOrNegative() {
        int r = readPos;
        if (r < writePos) {
            readPos = r + 1;
            return slots[r];
        }
        return -1;
    }

    public void pushObject(Object value) {
        Object[] objs = objects;
        int p = objWritePos;
        if (p == objs.length) {
            growAndPushObject(value);
            return;
        }
        objs[p] = value;
        objWritePos = p + 1;
    }

    private void growAndPushObject(Object value) {
        if (noop) {
            return;
        }
        Object[] objs = objects;
        objs = objs.length == 0
            ? new Object[INITIAL_CAPACITY]
            : Arrays.copyOf(objs, growCapacity(objs.length));
        objects = objs;
        objs[objWritePos++] = value;
    }

    /**
     * Returns the next cached auxiliary object, or {@code null} if none is queued.
     *
     * @return next cached auxiliary object, or {@code null} when exhausted
     */
    public Object takeObjectOrNull() {
        int r = objReadPos;
        if (r < objWritePos) {
            objReadPos = r + 1;
            Object[] objs = objects;
            Object value = objs[r];
            objs[r] = null;
            return value;
        }
        return null;
    }

    private static int growCapacity(int currentLength) {
        if (currentLength >= MAX_ARRAY_SIZE) {
            throw new IllegalStateException("SizeCache capacity overflow");
        }
        return currentLength > (MAX_ARRAY_SIZE >>> 1) ? MAX_ARRAY_SIZE : currentLength << 1;
    }
}

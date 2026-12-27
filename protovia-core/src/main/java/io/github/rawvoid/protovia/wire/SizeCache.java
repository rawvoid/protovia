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
 * consume the same slots in pre-order, so a nested {@code computeSize} never runs twice. Backing
 * arrays are allocated lazily so flat messages allocate neither array.
 *
 * <p>{@link #NOOP} discards reservations and cached objects; callers check {@link #hasNext()} and
 * {@link #hasNextObject()} before taking.
 *
 * @implNote
 * <p>Generated-code runtime SPI; not a stable user API. Generated codecs and {@code protovia-core}
 * must come from matching versions.
 *
 * @author Rawvoid
 */
public final class SizeCache {

    public static final SizeCache NOOP = new SizeCache(true);
    private static final int INITIAL_CAPACITY = 8;
    private static final int MAX_ARRAY_SIZE = Integer.MAX_VALUE - 8;

    private final boolean noop;
    private int[] slots;
    private int writePos;
    private int readPos;
    private Object[] objects;
    private int objWritePos;
    private int objReadPos;

    public SizeCache() {
        this(false);
    }

    private SizeCache(boolean noop) {
        this.noop = noop;
    }

    public int reserve() {
        int[] s = slots;
        int p = writePos;
        if (s == null || p == s.length) {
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
        slots = s == null ? new int[INITIAL_CAPACITY] : Arrays.copyOf(s, growCapacity(s.length));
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

    public boolean hasNext() {
        return readPos < writePos;
    }

    public int take() {
        if (!hasNext()) {
            throw new IllegalStateException("SizeCache is empty");
        }
        return slots[readPos++];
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
        pushObject(value, objects, objWritePos);
    }

    private void pushObject(Object value, Object[] objs, int p) {
        if (objs == null || p == objs.length) {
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
        objs = objs == null ? new Object[INITIAL_CAPACITY] : Arrays.copyOf(objs, growCapacity(objs.length));
        objects = objs;
        objs[objWritePos++] = value;
    }

    public boolean hasNextObject() {
        return objReadPos < objWritePos;
    }

    public Object takeObject() {
        if (!hasNextObject()) {
            throw new IllegalStateException("SizeCache object cache is empty");
        }
        Object value = objects[objReadPos];
        objects[objReadPos++] = null;
        return value;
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

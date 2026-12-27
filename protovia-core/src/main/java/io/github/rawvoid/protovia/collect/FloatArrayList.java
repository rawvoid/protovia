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

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.RandomAccess;

/**
 * {@code List<Float>} backed by {@code float[]}.
 *
 * @author Rawvoid
 */
public final class FloatArrayList extends AbstractPrimitiveList<Float> {

    private static final float[] EMPTY = new float[0];

    private float[] values;

    public FloatArrayList() {
        this.values = EMPTY;
    }

    public FloatArrayList(int capacity) {
        if (capacity < 0) {
            throw new IllegalArgumentException("Illegal capacity: " + capacity);
        }
        this.values = capacity == 0 ? EMPTY : new float[capacity];
    }

    public FloatArrayList(Collection<? extends Float> values) {
        Objects.requireNonNull(values, "values");
        if (values instanceof FloatArrayList other) {
            this.size = other.size;
            this.values = other.size == 0 ? EMPTY : Arrays.copyOf(other.values, other.size);
            return;
        }
        if (values.isEmpty()) {
            this.values = EMPTY;
            return;
        }
        int n = values.size();
        this.values = n > 0 ? new float[n] : EMPTY;
        for (Float value : values) {
            addFloat(value);
        }
    }

    public void addFloat(float value) {
        modCount++;
        addFloat(value, values, size);
    }

    private void addFloat(float value, float[] arr, int s) {
        if (s == arr.length) {
            arr = growAndGet();
        }
        arr[s] = value;
        size = s + 1;
    }

    private float[] growAndGet() {
        return values = Arrays.copyOf(values, grow(values.length, size + 1));
    }

    public float getFloat(int index) {
        checkElementIndex(index);
        return values[index];
    }

    public float[] toFloatArray() {
        return size == 0 ? EMPTY : Arrays.copyOf(values, size);
    }

    public void ensureCapacity(int minCapacity) {
        if (minCapacity > values.length) {
            values = Arrays.copyOf(values, grow(values.length, minCapacity));
        }
    }

    /**
     * Ensures capacity for {@code additional} more elements beyond {@link #size()}.
     *
     * @param additional number of elements to append
     * @implNote Generated-code runtime SPI; not a stable user API. Generated codecs and
     *     {@code protovia-core} must come from matching versions.
     */
    public void ensureCapacityForAppend(int additional) {
        if (additional > 0) {
            ensureCapacity(checkedCapacity(size, additional));
        }
    }

    /**
     * Returns the backing primitive array for bulk wire access over {@code [0, size())}.
     *
     * @return backing {@code float[]} array
     * @implNote Generated-code runtime SPI; not a stable user API. Generated codecs and
     *     {@code protovia-core} must come from matching versions.
     */
    public float[] rawArray() {
        return values;
    }

    /**
     * Updates the logical size after bulk appending directly into {@link #rawArray()}.
     *
     * @param newSize new size in {@code [size(), rawArray().length]}
     * @implNote Generated-code runtime SPI; not a stable user API. Generated codecs and
     *     {@code protovia-core} must come from matching versions.
     */
    public void setSizeAfterAppend(int newSize) {
        if (newSize < size || newSize > values.length) {
            throw new IndexOutOfBoundsException(
                "newSize=" + newSize + " size=" + size + " capacity=" + values.length);
        }
        this.size = newSize;
        this.modCount++;
    }

    int capacity() {
        return values.length;
    }

    @Override
    public boolean add(Float value) {
        addFloat(value);
        return true;
    }

    @Override
    public Float get(int index) {
        return getFloat(index);
    }

    @Override
    public Float set(int index, Float value) {
        checkElementIndex(index);
        float unboxed = value;
        float old = values[index];
        values[index] = unboxed;
        return old;
    }

    @Override
    public void add(int index, Float value) {
        checkPositionIndex(index);
        float unboxed = value;
        if (size == values.length) {
            values = Arrays.copyOf(values, grow(values.length, size + 1));
        }
        System.arraycopy(values, index, values, index + 1, size - index);
        values[index] = unboxed;
        size++;
        modCount++;
    }

    @Override
    public boolean addAll(Collection<? extends Float> c) {
        if (c instanceof FloatArrayList other) {
            int n = other.size;
            if (n == 0) {
                return false;
            }
            ensureCapacity(checkedCapacity(size, n));
            System.arraycopy(other.values, 0, values, size, n);
            size += n;
            modCount++;
            return true;
        }
        int n = c.size();
        if (n > 0) {
            ensureCapacity(checkedCapacity(size, n));
        }
        boolean modified = false;
        for (Float value : c) {
            addFloat(value);
            modified = true;
        }
        return modified;
    }

    @Override
    public Float remove(int index) {
        checkElementIndex(index);
        float old = values[index];
        int moved = size - index - 1;
        if (moved > 0) {
            System.arraycopy(values, index + 1, values, index, moved);
        }
        size--;
        modCount++;
        return old;
    }

    @Override
    protected void removeRange(int fromIndex, int toIndex) {
        checkRange(fromIndex, toIndex);
        modCount++;
        int removed = toIndex - fromIndex;
        if (removed > 0) {
            int moved = size - toIndex;
            if (moved > 0) {
                System.arraycopy(values, toIndex, values, fromIndex, moved);
            }
            size -= removed;
        }
    }

    @Override
    public int indexOf(Object o) {
        if (!(o instanceof Float v)) {
            return -1;
        }
        int targetBits = Float.floatToIntBits(v);
        for (int i = 0; i < size; i++) {
            if (Float.floatToIntBits(values[i]) == targetBits) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public int lastIndexOf(Object o) {
        if (!(o instanceof Float v)) {
            return -1;
        }
        int targetBits = Float.floatToIntBits(v);
        for (int i = size - 1; i >= 0; i--) {
            if (Float.floatToIntBits(values[i]) == targetBits) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public boolean contains(Object o) {
        return indexOf(o) >= 0;
    }

    @Override
    public boolean equals(Object o) {
        if (o == this) {
            return true;
        }
        if (o instanceof FloatArrayList other) {
            return size == other.size && Arrays.equals(values, 0, size, other.values, 0, other.size);
        }
        if (!(o instanceof List<?> other) || size != other.size()) {
            return false;
        }
        if (other instanceof RandomAccess) {
            for (int i = 0; i < size; i++) {
                if (!(other.get(i) instanceof Float v)
                    || Float.floatToIntBits(v) != Float.floatToIntBits(values[i])) {
                    return false;
                }
            }
            return true;
        }
        int i = 0;
        for (Object elem : other) {
            if (i >= size
                || !(elem instanceof Float v)
                || Float.floatToIntBits(v) != Float.floatToIntBits(values[i++])) {
                return false;
            }
        }
        return i == size;
    }

    @Override
    public int hashCode() {
        int h = 1;
        for (int i = 0; i < size; i++) {
            h = 31 * h + Float.hashCode(values[i]);
        }
        return h;
    }
}

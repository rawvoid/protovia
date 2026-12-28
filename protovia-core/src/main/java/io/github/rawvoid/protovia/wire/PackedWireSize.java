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

import io.github.rawvoid.protovia.collect.BooleanArrayList;
import io.github.rawvoid.protovia.collect.CollectSpi;
import io.github.rawvoid.protovia.collect.DoubleArrayList;
import io.github.rawvoid.protovia.collect.FloatArrayList;
import io.github.rawvoid.protovia.collect.IntArrayList;
import io.github.rawvoid.protovia.collect.LongArrayList;

import java.util.Collection;
import java.util.List;
import java.util.RandomAccess;

import static io.github.rawvoid.protovia.wire.PackedWire.nullElement;

/**
 * Bulk packed-repeated scalar size kernels backing {@link PackedWire}.
 *
 * @author Rawvoid
 */
final class PackedWireSize {

    private PackedWireSize() {
    }

    static int sizeInt32(int[] values) {
        return sizeInt32(values, values.length);
    }

    static int sizeInt32(IntArrayList values) {
        return sizeInt32(CollectSpi.rawArray(values), values.size());
    }

    static int sizeInt32(Collection<Integer> values, String fieldName) {
        if (values instanceof IntArrayList list) {
            return sizeInt32(CollectSpi.rawArray(list), list.size());
        }
        return sizeInt32Boxed(values, fieldName);
    }

    private static int sizeInt32(int[] src, int n) {
        int packed = 0;
        for (int i = 0; i < n; i++) {
            packed += CodedSize.int32NoTag(src[i]);
        }
        return packed;
    }

    private static int sizeInt32Boxed(Collection<Integer> values, String fieldName) {
        int packed = 0;
        if (values instanceof List<Integer> list && list instanceof RandomAccess) {
            for (int i = 0, n = list.size(); i < n; i++) {
                Integer item = list.get(i);
                if (item == null) {
                    throw nullElement(fieldName);
                }
                packed += CodedSize.int32NoTag(item);
            }
        } else {
            for (Integer item : values) {
                if (item == null) {
                    throw nullElement(fieldName);
                }
                packed += CodedSize.int32NoTag(item);
            }
        }
        return packed;
    }

    static int sizeUInt32(int[] values) {
        return sizeUInt32(values, values.length);
    }

    static int sizeUInt32(IntArrayList values) {
        return sizeUInt32(CollectSpi.rawArray(values), values.size());
    }

    static int sizeUInt32(Collection<Integer> values, String fieldName) {
        if (values instanceof IntArrayList list) {
            return sizeUInt32(CollectSpi.rawArray(list), list.size());
        }
        return sizeUInt32Boxed(values, fieldName);
    }

    private static int sizeUInt32(int[] src, int n) {
        int packed = 0;
        for (int i = 0; i < n; i++) {
            packed += CodedSize.uint32NoTag(src[i]);
        }
        return packed;
    }

    private static int sizeUInt32Boxed(Collection<Integer> values, String fieldName) {
        int packed = 0;
        if (values instanceof List<Integer> list && list instanceof RandomAccess) {
            for (int i = 0, n = list.size(); i < n; i++) {
                Integer item = list.get(i);
                if (item == null) {
                    throw nullElement(fieldName);
                }
                packed += CodedSize.uint32NoTag(item);
            }
        } else {
            for (Integer item : values) {
                if (item == null) {
                    throw nullElement(fieldName);
                }
                packed += CodedSize.uint32NoTag(item);
            }
        }
        return packed;
    }

    static int sizeSInt32(int[] values) {
        return sizeSInt32(values, values.length);
    }

    static int sizeSInt32(IntArrayList values) {
        return sizeSInt32(CollectSpi.rawArray(values), values.size());
    }

    static int sizeSInt32(Collection<Integer> values, String fieldName) {
        if (values instanceof IntArrayList list) {
            return sizeSInt32(CollectSpi.rawArray(list), list.size());
        }
        return sizeSInt32Boxed(values, fieldName);
    }

    private static int sizeSInt32(int[] src, int n) {
        int packed = 0;
        for (int i = 0; i < n; i++) {
            packed += CodedSize.sint32NoTag(src[i]);
        }
        return packed;
    }

    private static int sizeSInt32Boxed(Collection<Integer> values, String fieldName) {
        int packed = 0;
        if (values instanceof List<Integer> list && list instanceof RandomAccess) {
            for (int i = 0, n = list.size(); i < n; i++) {
                Integer item = list.get(i);
                if (item == null) {
                    throw nullElement(fieldName);
                }
                packed += CodedSize.sint32NoTag(item);
            }
        } else {
            for (Integer item : values) {
                if (item == null) {
                    throw nullElement(fieldName);
                }
                packed += CodedSize.sint32NoTag(item);
            }
        }
        return packed;
    }

    static int sizeInt64(long[] values) {
        return sizeInt64(values, values.length);
    }

    static int sizeInt64(LongArrayList values) {
        return sizeInt64(CollectSpi.rawArray(values), values.size());
    }

    static int sizeInt64(Collection<Long> values, String fieldName) {
        if (values instanceof LongArrayList list) {
            return sizeInt64(CollectSpi.rawArray(list), list.size());
        }
        return sizeInt64Boxed(values, fieldName);
    }

    private static int sizeInt64(long[] src, int n) {
        int packed = 0;
        for (int i = 0; i < n; i++) {
            packed += CodedSize.uint64NoTag(src[i]);
        }
        return packed;
    }

    private static int sizeInt64Boxed(Collection<Long> values, String fieldName) {
        int packed = 0;
        if (values instanceof List<Long> list && list instanceof RandomAccess) {
            for (int i = 0, n = list.size(); i < n; i++) {
                Long item = list.get(i);
                if (item == null) {
                    throw nullElement(fieldName);
                }
                packed += CodedSize.uint64NoTag(item);
            }
        } else {
            for (Long item : values) {
                if (item == null) {
                    throw nullElement(fieldName);
                }
                packed += CodedSize.uint64NoTag(item);
            }
        }
        return packed;
    }

    static int sizeSInt64(long[] values) {
        return sizeSInt64(values, values.length);
    }

    static int sizeSInt64(LongArrayList values) {
        return sizeSInt64(CollectSpi.rawArray(values), values.size());
    }

    static int sizeSInt64(Collection<Long> values, String fieldName) {
        if (values instanceof LongArrayList list) {
            return sizeSInt64(CollectSpi.rawArray(list), list.size());
        }
        return sizeSInt64Boxed(values, fieldName);
    }

    private static int sizeSInt64(long[] src, int n) {
        int packed = 0;
        for (int i = 0; i < n; i++) {
            packed += CodedSize.sint64NoTag(src[i]);
        }
        return packed;
    }

    private static int sizeSInt64Boxed(Collection<Long> values, String fieldName) {
        int packed = 0;
        if (values instanceof List<Long> list && list instanceof RandomAccess) {
            for (int i = 0, n = list.size(); i < n; i++) {
                Long item = list.get(i);
                if (item == null) {
                    throw nullElement(fieldName);
                }
                packed += CodedSize.sint64NoTag(item);
            }
        } else {
            for (Long item : values) {
                if (item == null) {
                    throw nullElement(fieldName);
                }
                packed += CodedSize.sint64NoTag(item);
            }
        }
        return packed;
    }

    static int sizeFixed32(Collection<Integer> values, String fieldName) {
        int bytes = PackedWire.checkedFixed32Bytes(values.size());
        if (!(values instanceof IntArrayList)) {
            checkNoNulls(values, fieldName);
        }
        return bytes;
    }

    static int sizeFloat(Collection<Float> values, String fieldName) {
        int bytes = PackedWire.checkedFixed32Bytes(values.size());
        if (!(values instanceof FloatArrayList)) {
            checkNoNulls(values, fieldName);
        }
        return bytes;
    }

    static int sizeFixed64(Collection<Long> values, String fieldName) {
        int bytes = PackedWire.checkedFixed64Bytes(values.size());
        if (!(values instanceof LongArrayList)) {
            checkNoNulls(values, fieldName);
        }
        return bytes;
    }

    static int sizeDouble(Collection<Double> values, String fieldName) {
        int bytes = PackedWire.checkedFixed64Bytes(values.size());
        if (!(values instanceof DoubleArrayList)) {
            checkNoNulls(values, fieldName);
        }
        return bytes;
    }

    static int sizeBool(Collection<Boolean> values, String fieldName) {
        if (!(values instanceof BooleanArrayList)) {
            checkNoNulls(values, fieldName);
        }
        return values.size();
    }

    private static void checkNoNulls(Collection<?> values, String fieldName) {
        if (values instanceof List<?> list && list instanceof RandomAccess) {
            for (int i = 0, n = list.size(); i < n; i++) {
                if (list.get(i) == null) {
                    throw nullElement(fieldName);
                }
            }
        } else {
            for (Object item : values) {
                if (item == null) {
                    throw nullElement(fieldName);
                }
            }
        }
    }
}

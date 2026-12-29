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

package io.github.rawvoid.protovia.json.io;

import java.nio.charset.StandardCharsets;

/**
 * Package-private batch JSON array writers for primitive backing arrays exposed through
 * {@link JsonSpi}. Eliminates boxing, per-element container state transitions, and per-element
 * buffer bounds checks on the compact {@code byte[]} hot path while preserving full compliance
 * for {@code char[]} promoted mode, {@code prettyPrint}, {@code maxMessageSize}, {@code maxDepth},
 * and {@code pendingAnyTypeUrl}.
 *
 * @author Rawvoid
 */
final class JsonPrimitiveListWriterOps {

    private static final int MAX_INT32_ELEM = 12;
    private static final int MAX_UINT32_ELEM = 11;
    private static final int MAX_INT64_ELEM = 23;
    private static final int MAX_UINT64_ELEM = 23;
    private static final int MAX_FLOAT_ELEM = JsonDoubles.MAX_FLOAT_BYTES + 1;
    private static final int MAX_DOUBLE_ELEM = JsonDoubles.MAX_DOUBLE_BYTES + 1;
    private static final int MAX_BOOL_ELEM = 6;

    private static final byte[] QUOTED_NAN = "\"NaN\"".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] QUOTED_INFINITY = "\"Infinity\"".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] QUOTED_NEG_INFINITY = "\"-Infinity\"".getBytes(StandardCharsets.US_ASCII);

    private JsonPrimitiveListWriterOps() {
    }

    // ---- Shared compact-bytes framing & growth helpers ----

    private static byte tryBeginCompactBytes(JsonWriter w) {
        if (w.cbuf != null || w.prettyPrint || w.hasPendingAny()
            || w.depth <= 0 || w.depth >= w.maxDepth) {
            return 0;
        }
        byte state = w.currentTopState();
        if (state != JsonWriter.STATE_OBJECT_VALUE
            && state != JsonWriter.STATE_ARRAY_EMPTY
            && state != JsonWriter.STATE_ARRAY_NONEMPTY) {
            return 0;
        }
        return state;
    }

    private static int openCompactArray(JsonWriter w, byte state) {
        int comma = state == JsonWriter.STATE_ARRAY_NONEMPTY ? 1 : 0;
        w.ensureCapacity(comma + 1);
        int p = w.pos;
        if (comma != 0) {
            w.buf[p++] = ',';
        }
        w.buf[p++] = '[';
        w.pos = p;
        return p;
    }

    private static void closeCompactArray(JsonWriter w, int p, byte state) {
        w.pos = p;
        w.ensureCapacity(1);
        w.buf[w.pos++] = ']';
        if (state != JsonWriter.STATE_ARRAY_NONEMPTY) {
            w.setTopState(state == JsonWriter.STATE_OBJECT_VALUE
                ? JsonWriter.STATE_OBJECT_NONEMPTY
                : JsonWriter.STATE_ARRAY_NONEMPTY);
        }
    }

    private static boolean tryGrowBatch(JsonWriter w, int p, int maxElemBytes) {
        w.pos = p;
        if (w.latin1MaxPos - p < maxElemBytes) {
            return false;
        }
        w.ensureCapacity(maxElemBytes);
        return true;
    }

    // ---- Int32 ----

    static void writeInt32Array(JsonWriter w, int[] values, int size) {
        byte state = tryBeginCompactBytes(w);
        if (state == 0) {
            writeInt32ArraySlow(w, values, size);
            return;
        }
        int p = openCompactArray(w, state);
        int i = 0;
        while (i < size) {
            int batch = Math.min(size - i, (w.bufLimit - p) / MAX_INT32_ELEM);
            if (batch > 0) {
                byte[] dst = w.buf;
                int end = i + batch;
                if (i == 0) {
                    p = JsonNumbers.writeInt32(values[0], dst, p);
                    i = 1;
                }
                for (; i < end; i++) {
                    dst[p++] = ',';
                    p = JsonNumbers.writeInt32(values[i], dst, p);
                }
            } else if (!tryGrowBatch(w, p, MAX_INT32_ELEM)) {
                p = writeInt32Exact(w, values[i], i > 0);
                i++;
            }
        }
        closeCompactArray(w, p, state);
    }

    private static int writeInt32Exact(JsonWriter w, int v, boolean comma) {
        int len = JsonNumbers.int32Length(v);
        w.ensureCapacity(len + (comma ? 1 : 0));
        int p = w.pos;
        if (comma) {
            w.buf[p++] = ',';
        }
        p = JsonNumbers.writeInt32WithLength(v, len, w.buf, p);
        w.pos = p;
        return p;
    }

    private static void writeInt32ArraySlow(JsonWriter w, int[] values, int size) {
        w.beginArray();
        for (int i = 0; i < size; i++) {
            w.writeInt32(values[i]);
        }
        w.endArray();
    }

    // ---- UInt32 ----

    static void writeUInt32Array(JsonWriter w, int[] values, int size) {
        byte state = tryBeginCompactBytes(w);
        if (state == 0) {
            writeUInt32ArraySlow(w, values, size);
            return;
        }
        int p = openCompactArray(w, state);
        int i = 0;
        while (i < size) {
            int batch = Math.min(size - i, (w.bufLimit - p) / MAX_UINT32_ELEM);
            if (batch > 0) {
                byte[] dst = w.buf;
                int end = i + batch;
                if (i == 0) {
                    p = JsonNumbers.writeUInt32(values[0], dst, p);
                    i = 1;
                }
                for (; i < end; i++) {
                    dst[p++] = ',';
                    p = JsonNumbers.writeUInt32(values[i], dst, p);
                }
            } else if (!tryGrowBatch(w, p, MAX_UINT32_ELEM)) {
                p = writeUInt32Exact(w, values[i], i > 0);
                i++;
            }
        }
        closeCompactArray(w, p, state);
    }

    private static int writeUInt32Exact(JsonWriter w, int v, boolean comma) {
        int len = JsonNumbers.uint32Length(v);
        w.ensureCapacity(len + (comma ? 1 : 0));
        int p = w.pos;
        if (comma) {
            w.buf[p++] = ',';
        }
        p = JsonNumbers.writeUInt32WithLength(v, len, w.buf, p);
        w.pos = p;
        return p;
    }

    private static void writeUInt32ArraySlow(JsonWriter w, int[] values, int size) {
        w.beginArray();
        for (int i = 0; i < size; i++) {
            w.writeUInt32(values[i]);
        }
        w.endArray();
    }

    // ---- Int64 (quoted) ----

    static void writeInt64Array(JsonWriter w, long[] values, int size) {
        byte state = tryBeginCompactBytes(w);
        if (state == 0) {
            writeInt64ArraySlow(w, values, size);
            return;
        }
        int p = openCompactArray(w, state);
        int i = 0;
        while (i < size) {
            int batch = Math.min(size - i, (w.bufLimit - p) / MAX_INT64_ELEM);
            if (batch > 0) {
                byte[] dst = w.buf;
                int end = i + batch;
                if (i == 0) {
                    dst[p++] = '"';
                    p = JsonNumbers.writeInt64(values[0], dst, p);
                    dst[p++] = '"';
                    i = 1;
                }
                for (; i < end; i++) {
                    dst[p++] = ',';
                    dst[p++] = '"';
                    p = JsonNumbers.writeInt64(values[i], dst, p);
                    dst[p++] = '"';
                }
            } else if (!tryGrowBatch(w, p, MAX_INT64_ELEM)) {
                p = writeInt64Exact(w, values[i], i > 0);
                i++;
            }
        }
        closeCompactArray(w, p, state);
    }

    private static int writeInt64Exact(JsonWriter w, long v, boolean comma) {
        int len = JsonNumbers.int64Length(v);
        w.ensureCapacity(len + (comma ? 3 : 2));
        byte[] dst = w.buf;
        int p = w.pos;
        if (comma) {
            dst[p++] = ',';
        }
        dst[p++] = '"';
        p = JsonNumbers.writeInt64WithLength(v, len, dst, p);
        dst[p++] = '"';
        w.pos = p;
        return p;
    }

    private static void writeInt64ArraySlow(JsonWriter w, long[] values, int size) {
        w.beginArray();
        for (int i = 0; i < size; i++) {
            w.writeInt64(values[i]);
        }
        w.endArray();
    }

    // ---- UInt64 (quoted) ----

    static void writeUInt64Array(JsonWriter w, long[] values, int size) {
        byte state = tryBeginCompactBytes(w);
        if (state == 0) {
            writeUInt64ArraySlow(w, values, size);
            return;
        }
        int p = openCompactArray(w, state);
        int i = 0;
        while (i < size) {
            int batch = Math.min(size - i, (w.bufLimit - p) / MAX_UINT64_ELEM);
            if (batch > 0) {
                byte[] dst = w.buf;
                int end = i + batch;
                if (i == 0) {
                    dst[p++] = '"';
                    p = JsonNumbers.writeUInt64(values[0], dst, p);
                    dst[p++] = '"';
                    i = 1;
                }
                for (; i < end; i++) {
                    dst[p++] = ',';
                    dst[p++] = '"';
                    p = JsonNumbers.writeUInt64(values[i], dst, p);
                    dst[p++] = '"';
                }
            } else if (!tryGrowBatch(w, p, MAX_UINT64_ELEM)) {
                p = writeUInt64Exact(w, values[i], i > 0);
                i++;
            }
        }
        closeCompactArray(w, p, state);
    }

    private static int writeUInt64Exact(JsonWriter w, long v, boolean comma) {
        int len = JsonNumbers.uint64Length(v);
        w.ensureCapacity(len + (comma ? 3 : 2));
        byte[] dst = w.buf;
        int p = w.pos;
        if (comma) {
            dst[p++] = ',';
        }
        dst[p++] = '"';
        p = JsonNumbers.writeUInt64WithLength(v, len, dst, p);
        dst[p++] = '"';
        w.pos = p;
        return p;
    }

    private static void writeUInt64ArraySlow(JsonWriter w, long[] values, int size) {
        w.beginArray();
        for (int i = 0; i < size; i++) {
            w.writeUInt64(values[i]);
        }
        w.endArray();
    }

    // ---- Float ----

    static void writeFloatArray(JsonWriter w, float[] values, int size) {
        byte state = tryBeginCompactBytes(w);
        if (state == 0) {
            writeFloatArraySlow(w, values, size);
            return;
        }
        int p = openCompactArray(w, state);
        int i = 0;
        while (i < size) {
            int batch = Math.min(size - i, (w.bufLimit - p) / MAX_FLOAT_ELEM);
            if (batch > 0) {
                byte[] dst = w.buf;
                int end = i + batch;
                if (i == 0) {
                    p = writeFloatElem(values[0], dst, p);
                    i = 1;
                }
                for (; i < end; i++) {
                    dst[p++] = ',';
                    p = writeFloatElem(values[i], dst, p);
                }
            } else if (!tryGrowBatch(w, p, MAX_FLOAT_ELEM)) {
                p = writeFloatExact(w, values[i], i > 0);
                i++;
            }
        }
        closeCompactArray(w, p, state);
    }

    private static int writeFloatElem(float v, byte[] dst, int p) {
        if (Float.isFinite(v)) {
            return JsonDoubles.writeFloat(v, dst, p);
        }
        return writeNonFinite(Float.isNaN(v), v > 0.0f, dst, p);
    }

    private static int writeFloatExact(JsonWriter w, float v, boolean comma) {
        byte[] tmp = w.numScratch();
        int len = writeFloatElem(v, tmp, 0);
        w.ensureCapacity(len + (comma ? 1 : 0));
        int p = w.pos;
        if (comma) {
            w.buf[p++] = ',';
        }
        System.arraycopy(tmp, 0, w.buf, p, len);
        p += len;
        w.pos = p;
        return p;
    }

    private static void writeFloatArraySlow(JsonWriter w, float[] values, int size) {
        w.beginArray();
        for (int i = 0; i < size; i++) {
            w.writeFloat(values[i]);
        }
        w.endArray();
    }

    // ---- Double ----

    static void writeDoubleArray(JsonWriter w, double[] values, int size) {
        byte state = tryBeginCompactBytes(w);
        if (state == 0) {
            writeDoubleArraySlow(w, values, size);
            return;
        }
        int p = openCompactArray(w, state);
        int i = 0;
        while (i < size) {
            int batch = Math.min(size - i, (w.bufLimit - p) / MAX_DOUBLE_ELEM);
            if (batch > 0) {
                byte[] dst = w.buf;
                int end = i + batch;
                if (i == 0) {
                    p = writeDoubleElem(values[0], dst, p);
                    i = 1;
                }
                for (; i < end; i++) {
                    dst[p++] = ',';
                    p = writeDoubleElem(values[i], dst, p);
                }
            } else if (!tryGrowBatch(w, p, MAX_DOUBLE_ELEM)) {
                p = writeDoubleExact(w, values[i], i > 0);
                i++;
            }
        }
        closeCompactArray(w, p, state);
    }

    private static int writeDoubleElem(double v, byte[] dst, int p) {
        if (Double.isFinite(v)) {
            return JsonDoubles.writeDouble(v, dst, p);
        }
        return writeNonFinite(Double.isNaN(v), v > 0.0d, dst, p);
    }

    private static int writeDoubleExact(JsonWriter w, double v, boolean comma) {
        byte[] tmp = w.numScratch();
        int len = writeDoubleElem(v, tmp, 0);
        w.ensureCapacity(len + (comma ? 1 : 0));
        int p = w.pos;
        if (comma) {
            w.buf[p++] = ',';
        }
        System.arraycopy(tmp, 0, w.buf, p, len);
        p += len;
        w.pos = p;
        return p;
    }

    private static void writeDoubleArraySlow(JsonWriter w, double[] values, int size) {
        w.beginArray();
        for (int i = 0; i < size; i++) {
            w.writeDouble(values[i]);
        }
        w.endArray();
    }

    private static int writeNonFinite(boolean nan, boolean posInf, byte[] dst, int p) {
        byte[] lit = nan ? QUOTED_NAN : (posInf ? QUOTED_INFINITY : QUOTED_NEG_INFINITY);
        System.arraycopy(lit, 0, dst, p, lit.length);
        return p + lit.length;
    }

    // ---- Bool ----

    static void writeBoolArray(JsonWriter w, boolean[] values, int size) {
        byte state = tryBeginCompactBytes(w);
        if (state == 0) {
            writeBoolArraySlow(w, values, size);
            return;
        }
        int p = openCompactArray(w, state);
        int i = 0;
        while (i < size) {
            int batch = Math.min(size - i, (w.bufLimit - p) / MAX_BOOL_ELEM);
            if (batch > 0) {
                byte[] dst = w.buf;
                int end = i + batch;
                if (i == 0) {
                    p = writeBoolElem(values[0], dst, p);
                    i = 1;
                }
                for (; i < end; i++) {
                    dst[p++] = ',';
                    p = writeBoolElem(values[i], dst, p);
                }
            } else if (!tryGrowBatch(w, p, MAX_BOOL_ELEM)) {
                p = writeBoolExact(w, values[i], i > 0);
                i++;
            }
        }
        closeCompactArray(w, p, state);
    }

    private static int writeBoolElem(boolean v, byte[] dst, int p) {
        if (v) {
            dst[p++] = 't';
            dst[p++] = 'r';
            dst[p++] = 'u';
            dst[p++] = 'e';
        } else {
            dst[p++] = 'f';
            dst[p++] = 'a';
            dst[p++] = 'l';
            dst[p++] = 's';
            dst[p++] = 'e';
        }
        return p;
    }

    private static int writeBoolExact(JsonWriter w, boolean v, boolean comma) {
        int len = (v ? 4 : 5) + (comma ? 1 : 0);
        w.ensureCapacity(len);
        int p = w.pos;
        if (comma) {
            w.buf[p++] = ',';
        }
        p = writeBoolElem(v, w.buf, p);
        w.pos = p;
        return p;
    }

    private static void writeBoolArraySlow(JsonWriter w, boolean[] values, int size) {
        w.beginArray();
        for (int i = 0; i < size; i++) {
            w.writeBool(values[i]);
        }
        w.endArray();
    }
}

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

/**
 * Package-private zero-allocation formatting helpers for well-known types
 * ({@code google.protobuf.Timestamp} and {@code google.protobuf.Duration}) writing directly into
 * {@link JsonWriter}'s active {@code byte[]} or {@code char[]} buffer.
 *
 * @author Rawvoid
 */
final class JsonWktWriterOps {

    // Maximum encoded Timestamp length: "\"9999-12-31T23:59:59.999999999Z\"" (32) + ',' (1).
    private static final int MAX_TIMESTAMP_WITH_COMMA = 33;

    // Maximum encoded Duration length: "\"-315576000000.999999999s\"" (26) + ',' (1).
    private static final int MAX_DURATION_WITH_COMMA = 27;

    private JsonWktWriterOps() {
    }

    // ---- Timestamp ----

    static void writeTimestamp(
        JsonWriter w,
        int year, int month, int day,
        int hour, int minute, int second,
        int fracValue, int fracDigits) {
        if (w.cbuf != null) {
            writeTimestampChar(w, year, month, day, hour, minute, second, fracValue, fracDigits);
            return;
        }
        int p = w.pos;
        if (!w.prettyPrint
            && !w.hasPendingAny()
            && w.depth > 0
            && w.bufLimit - p >= MAX_TIMESTAMP_WITH_COMMA) {
            byte state = w.currentTopState();
            if (state == JsonWriter.STATE_OBJECT_VALUE
                || state == JsonWriter.STATE_ARRAY_EMPTY
                || state == JsonWriter.STATE_ARRAY_NONEMPTY) {
                byte[] dst = w.buf;
                if (state == JsonWriter.STATE_ARRAY_NONEMPTY) {
                    dst[p++] = ',';
                } else {
                    w.setTopState(state == JsonWriter.STATE_OBJECT_VALUE
                        ? JsonWriter.STATE_OBJECT_NONEMPTY
                        : JsonWriter.STATE_ARRAY_NONEMPTY);
                }
                w.pos = formatTimestampBytes(
                    dst, p, year, month, day, hour, minute, second, fracValue, fracDigits);
                return;
            }
        }
        writeTimestampSlow(w, year, month, day, hour, minute, second, fracValue, fracDigits);
    }

    private static void writeTimestampSlow(
        JsonWriter w,
        int year, int month, int day,
        int hour, int minute, int second,
        int fracValue, int fracDigits) {
        int len = fracDigits == 0 ? 22 : 23 + fracDigits;
        w.prepareScalarBytes(len);
        w.pos = formatTimestampBytes(
            w.buf, w.pos, year, month, day, hour, minute, second, fracValue, fracDigits);
        w.finishValue();
    }

    private static void writeTimestampChar(
        JsonWriter w,
        int year, int month, int day,
        int hour, int minute, int second,
        int fracValue, int fracDigits) {
        int p = w.pos;
        char[] dst = w.cbuf;
        if (!w.prettyPrint
            && !w.hasPendingAny()
            && w.depth > 0
            && dst.length - p >= MAX_TIMESTAMP_WITH_COMMA
            && p <= w.safeCharLimit
            && w.safeCharLimit - p >= MAX_TIMESTAMP_WITH_COMMA) {
            byte state = w.currentTopState();
            if (state == JsonWriter.STATE_OBJECT_VALUE
                || state == JsonWriter.STATE_ARRAY_EMPTY
                || state == JsonWriter.STATE_ARRAY_NONEMPTY) {
                if (state == JsonWriter.STATE_ARRAY_NONEMPTY) {
                    dst[p++] = ',';
                } else {
                    w.setTopState(state == JsonWriter.STATE_OBJECT_VALUE
                        ? JsonWriter.STATE_OBJECT_NONEMPTY
                        : JsonWriter.STATE_ARRAY_NONEMPTY);
                }
                w.pos = formatTimestampChars(
                    dst, p, year, month, day, hour, minute, second, fracValue, fracDigits);
                return;
            }
        }
        writeTimestampCharSlow(w, year, month, day, hour, minute, second, fracValue, fracDigits);
    }

    private static void writeTimestampCharSlow(
        JsonWriter w,
        int year, int month, int day,
        int hour, int minute, int second,
        int fracValue, int fracDigits) {
        int len = fracDigits == 0 ? 22 : 23 + fracDigits;
        w.beforeScalarValueWithCharAsciiCapacity(len);
        w.pos = formatTimestampChars(
            w.cbuf, w.pos, year, month, day, hour, minute, second, fracValue, fracDigits);
        w.finishValue();
    }

    private static int formatTimestampBytes(
        byte[] dst, int p,
        int year, int month, int day,
        int hour, int minute, int second,
        int fracValue, int fracDigits) {
        dst[p] = '"';
        int yHi = year / 100;
        put2Digits(dst, p + 1, yHi);
        put2Digits(dst, p + 3, year - yHi * 100);
        dst[p + 5] = '-';
        put2Digits(dst, p + 6, month);
        dst[p + 8] = '-';
        put2Digits(dst, p + 9, day);
        dst[p + 11] = 'T';
        put2Digits(dst, p + 12, hour);
        dst[p + 14] = ':';
        put2Digits(dst, p + 15, minute);
        dst[p + 17] = ':';
        put2Digits(dst, p + 18, second);
        if (fracDigits == 0) {
            dst[p + 20] = 'Z';
            dst[p + 21] = '"';
            return p + 22;
        }
        dst[p + 20] = '.';
        putDigits(dst, p + 21, fracValue, fracDigits);
        dst[p + 21 + fracDigits] = 'Z';
        dst[p + 22 + fracDigits] = '"';
        return p + 23 + fracDigits;
    }

    private static int formatTimestampChars(
        char[] dst, int p,
        int year, int month, int day,
        int hour, int minute, int second,
        int fracValue, int fracDigits) {
        dst[p] = '"';
        int yHi = year / 100;
        put2Digits(dst, p + 1, yHi);
        put2Digits(dst, p + 3, year - yHi * 100);
        dst[p + 5] = '-';
        put2Digits(dst, p + 6, month);
        dst[p + 8] = '-';
        put2Digits(dst, p + 9, day);
        dst[p + 11] = 'T';
        put2Digits(dst, p + 12, hour);
        dst[p + 14] = ':';
        put2Digits(dst, p + 15, minute);
        dst[p + 17] = ':';
        put2Digits(dst, p + 18, second);
        if (fracDigits == 0) {
            dst[p + 20] = 'Z';
            dst[p + 21] = '"';
            return p + 22;
        }
        dst[p + 20] = '.';
        putDigits(dst, p + 21, fracValue, fracDigits);
        dst[p + 21 + fracDigits] = 'Z';
        dst[p + 22 + fracDigits] = '"';
        return p + 23 + fracDigits;
    }

    // ---- Duration ----

    static void writeDuration(
        JsonWriter w,
        boolean negative, long absSeconds,
        int fracValue, int fracDigits) {
        if (w.cbuf != null) {
            writeDurationChar(w, negative, absSeconds, fracValue, fracDigits);
            return;
        }
        int p = w.pos;
        if (!w.prettyPrint
            && !w.hasPendingAny()
            && w.depth > 0
            && w.bufLimit - p >= MAX_DURATION_WITH_COMMA) {
            byte state = w.currentTopState();
            if (state == JsonWriter.STATE_OBJECT_VALUE
                || state == JsonWriter.STATE_ARRAY_EMPTY
                || state == JsonWriter.STATE_ARRAY_NONEMPTY) {
                byte[] dst = w.buf;
                if (state == JsonWriter.STATE_ARRAY_NONEMPTY) {
                    dst[p++] = ',';
                } else {
                    w.setTopState(state == JsonWriter.STATE_OBJECT_VALUE
                        ? JsonWriter.STATE_OBJECT_NONEMPTY
                        : JsonWriter.STATE_ARRAY_NONEMPTY);
                }
                w.pos = formatDurationBytes(dst, p, negative, absSeconds, fracValue, fracDigits);
                return;
            }
        }
        writeDurationSlow(w, negative, absSeconds, fracValue, fracDigits);
    }

    private static void writeDurationSlow(
        JsonWriter w,
        boolean negative, long absSeconds,
        int fracValue, int fracDigits) {
        int secDigits = JsonNumbers.positiveLongLength(absSeconds);
        int len = 3 + (negative ? 1 : 0) + secDigits + (fracDigits == 0 ? 0 : 1 + fracDigits);
        w.prepareScalarBytes(len);
        byte[] dst = w.buf;
        int p = w.pos;
        dst[p++] = '"';
        if (negative) {
            dst[p++] = '-';
        }
        p = JsonNumbers.writeUInt64WithLength(absSeconds, secDigits, dst, p);
        if (fracDigits > 0) {
            dst[p++] = '.';
            putDigits(dst, p, fracValue, fracDigits);
            p += fracDigits;
        }
        dst[p++] = 's';
        dst[p++] = '"';
        w.pos = p;
        w.finishValue();
    }

    private static void writeDurationChar(
        JsonWriter w,
        boolean negative, long absSeconds,
        int fracValue, int fracDigits) {
        int p = w.pos;
        char[] dst = w.cbuf;
        if (!w.prettyPrint
            && !w.hasPendingAny()
            && w.depth > 0
            && dst.length - p >= MAX_DURATION_WITH_COMMA
            && p <= w.safeCharLimit
            && w.safeCharLimit - p >= MAX_DURATION_WITH_COMMA) {
            byte state = w.currentTopState();
            if (state == JsonWriter.STATE_OBJECT_VALUE
                || state == JsonWriter.STATE_ARRAY_EMPTY
                || state == JsonWriter.STATE_ARRAY_NONEMPTY) {
                if (state == JsonWriter.STATE_ARRAY_NONEMPTY) {
                    dst[p++] = ',';
                } else {
                    w.setTopState(state == JsonWriter.STATE_OBJECT_VALUE
                        ? JsonWriter.STATE_OBJECT_NONEMPTY
                        : JsonWriter.STATE_ARRAY_NONEMPTY);
                }
                w.pos = formatDurationChars(dst, p, negative, absSeconds, fracValue, fracDigits);
                return;
            }
        }
        writeDurationCharSlow(w, negative, absSeconds, fracValue, fracDigits);
    }

    private static void writeDurationCharSlow(
        JsonWriter w,
        boolean negative, long absSeconds,
        int fracValue, int fracDigits) {
        int secDigits = JsonNumbers.positiveLongLength(absSeconds);
        int len = 3 + (negative ? 1 : 0) + secDigits + (fracDigits == 0 ? 0 : 1 + fracDigits);
        w.beforeScalarValueWithCharAsciiCapacity(len);
        char[] dst = w.cbuf;
        int p = w.pos;
        dst[p++] = '"';
        if (negative) {
            dst[p++] = '-';
        }
        p = JsonNumbers.writeUInt64WithLength(absSeconds, secDigits, dst, p);
        if (fracDigits > 0) {
            dst[p++] = '.';
            putDigits(dst, p, fracValue, fracDigits);
            p += fracDigits;
        }
        dst[p++] = 's';
        dst[p++] = '"';
        w.pos = p;
        w.finishValue();
    }

    private static int formatDurationBytes(
        byte[] dst, int p,
        boolean negative, long absSeconds,
        int fracValue, int fracDigits) {
        dst[p++] = '"';
        if (negative) {
            dst[p++] = '-';
        }
        p = JsonNumbers.writeUInt64(absSeconds, dst, p);
        if (fracDigits > 0) {
            dst[p++] = '.';
            putDigits(dst, p, fracValue, fracDigits);
            p += fracDigits;
        }
        dst[p++] = 's';
        dst[p++] = '"';
        return p;
    }

    private static int formatDurationChars(
        char[] dst, int p,
        boolean negative, long absSeconds,
        int fracValue, int fracDigits) {
        dst[p++] = '"';
        if (negative) {
            dst[p++] = '-';
        }
        p = JsonNumbers.writeUInt64(absSeconds, dst, p);
        if (fracDigits > 0) {
            dst[p++] = '.';
            putDigits(dst, p, fracValue, fracDigits);
            p += fracDigits;
        }
        dst[p++] = 's';
        dst[p++] = '"';
        return p;
    }

    // ---- Digit helpers ----

    private static void put2Digits(byte[] buf, int offset, int value) {
        int tens = value / 10;
        buf[offset] = (byte) ('0' + tens);
        buf[offset + 1] = (byte) ('0' + (value - tens * 10));
    }

    private static void put2Digits(char[] buf, int offset, int value) {
        int tens = value / 10;
        buf[offset] = (char) ('0' + tens);
        buf[offset + 1] = (char) ('0' + (value - tens * 10));
    }

    private static void putDigits(byte[] buf, int offset, int value, int width) {
        int v = value;
        for (int i = offset + width - 1; i >= offset; i--) {
            int q = v / 10;
            buf[i] = (byte) ('0' + (v - q * 10));
            v = q;
        }
    }

    private static void putDigits(char[] buf, int offset, int value, int width) {
        int v = value;
        for (int i = offset + width - 1; i >= offset; i--) {
            int q = v / 10;
            buf[i] = (char) ('0' + (v - q * 10));
            v = q;
        }
    }
}

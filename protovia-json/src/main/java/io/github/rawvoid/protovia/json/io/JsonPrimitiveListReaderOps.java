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

import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.collect.BooleanArrayList;
import io.github.rawvoid.protovia.collect.CollectSpi;
import io.github.rawvoid.protovia.collect.DoubleArrayList;
import io.github.rawvoid.protovia.collect.FloatArrayList;
import io.github.rawvoid.protovia.collect.IntArrayList;
import io.github.rawvoid.protovia.collect.LongArrayList;

/**
 * Package-private batch JSON array readers populating {@code *ArrayList} backing arrays directly
 * via {@link CollectSpi}. Supports both UTF-8 {@code byte[]} and {@link String} {@link JsonReader}
 * modes with full Proto3 JSON spec fallback for quoted/unquoted numbers, non-finite floats,
 * scientific notation, escapes, and strict malformed-input diagnostics.
 *
 * @author Rawvoid
 */
final class JsonPrimitiveListReaderOps {

    private JsonPrimitiveListReaderOps() {
    }

    // ---- Shared framing, separator & fallback helpers ----

    private static int beginArrayFastUtf8(JsonReader r) {
        r.ensureValuePosition();
        r.hasActiveField = false;
        r.hasActiveSlice = false;
        byte[] b = r.buf;
        int lim = r.limit;
        int p = skipWsUtf8(b, r.pos, lim);
        if (p >= lim || b[p] != '[') {
            r.pos = p;
            throw ProtoException.decodeError("expected '[' at byte " + (p - r.baseOffset));
        }
        if (r.depth >= r.maxDepth) {
            r.pos = p;
            throw ProtoException.limitExceeded(
                "JSON nesting depth exceeds max depth " + r.maxDepth
                    + " at byte " + (p - r.baseOffset));
        }
        p = skipWsUtf8(b, p + 1, lim);
        if (p < lim && b[p] == ']') {
            r.pos = p + 1;
            r.finishValue();
            return -1;
        }
        r.pos = p;
        return p;
    }

    private static int beginArrayFastStr(JsonReader r) {
        r.ensureValuePosition();
        r.hasActiveField = false;
        r.hasActiveSlice = false;
        String s = r.str;
        final int lim = Math.min(r.limit, s.length());
        int p = skipWsStr(s, r.pos, lim);
        if (p >= lim || s.charAt(p) != '[') {
            r.pos = p;
            throw ProtoException.decodeError(
                "expected '[' at byte " + JsonStringReaderOps.errByte(r, p));
        }
        if (r.depth >= r.maxDepth) {
            r.pos = p;
            throw ProtoException.limitExceeded(
                "JSON nesting depth exceeds max depth " + r.maxDepth
                    + " at byte " + JsonStringReaderOps.errByte(r, p));
        }
        p = skipWsStr(s, p + 1, lim);
        if (p < lim && s.charAt(p) == ']') {
            r.pos = p + 1;
            r.finishValue();
            return -1;
        }
        r.pos = p;
        return p;
    }

    private static void enterSlowArray(JsonReader r, int resumePos, boolean hasPrev) {
        r.pos = resumePos;
        r.finishValue();
        r.pushContainer(hasPrev ? JsonReader.STATE_ARRAY_AFTER_VALUE : JsonReader.STATE_ARRAY_START);
    }

    private static int skipWsUtf8(byte[] b, int p, int lim) {
        while (p < lim && JsonNumbers.isWhitespace(b[p])) {
            p++;
        }
        return p;
    }

    private static int skipWsStr(String s, int p, int lim) {
        while (p < lim && JsonNumbers.isWhitespace(s.charAt(p))) {
            p++;
        }
        return p;
    }

    private static int skipWsToSepUtf8(byte[] b, byte c, int p, int lim) {
        if (!JsonNumbers.isWhitespace(c)) {
            return -1;
        }
        p = skipWsUtf8(b, p + 1, lim);
        if (p >= lim) {
            return -1;
        }
        byte sep = b[p];
        return (sep == ',' || sep == ']') ? p : -1;
    }

    private static int skipWsToSepStr(String s, char c, int p, int lim) {
        if (!JsonNumbers.isWhitespace(c)) {
            return -1;
        }
        p = skipWsStr(s, p + 1, lim);
        if (p >= lim) {
            return -1;
        }
        char sep = s.charAt(p);
        return (sep == ',' || sep == ']') ? p : -1;
    }

    private static long parseExpUtf8(byte[] b, int p, int lim) {
        if (++p >= lim) {
            return -1L;
        }
        boolean expNeg = false;
        byte c = b[p];
        if (c == '-' || c == '+') {
            expNeg = (c == '-');
            if (++p >= lim) {
                return -1L;
            }
            c = b[p];
        }
        int d = (char) (c - '0');
        if (d > 9) {
            return -1L;
        }
        int exp = d;
        p++;
        int expEnd = (lim - p > 3) ? (p + 3) : lim;
        while (p < expEnd && (d = (char) (b[p] - '0')) <= 9) {
            exp = exp * 10 + d;
            p++;
        }
        int signedExp = expNeg ? -exp : exp;
        return ((long) p << 32) | (signedExp & 0xFFFF_FFFFL);
    }

    private static long parseExpStr(String s, int p, int lim) {
        if (++p >= lim) {
            return -1L;
        }
        boolean expNeg = false;
        char c = s.charAt(p);
        if (c == '-' || c == '+') {
            expNeg = (c == '-');
            if (++p >= lim) {
                return -1L;
            }
            c = s.charAt(p);
        }
        int d = (char) (c - '0');
        if (d > 9) {
            return -1L;
        }
        int exp = d;
        p++;
        int expEnd = (lim - p > 3) ? (p + 3) : lim;
        while (p < expEnd && (d = (char) (s.charAt(p) - '0')) <= 9) {
            exp = exp * 10 + d;
            p++;
        }
        int signedExp = expNeg ? -exp : exp;
        return ((long) p << 32) | (signedExp & 0xFFFF_FFFFL);
    }

    // ---- Int32 ----

    static IntArrayList readInt32List(JsonReader r, IntArrayList target) {
        return r.buf != null
            ? readInt32ListUtf8(r, target)
            : readInt32ListStr(r, target);
    }

    private static IntArrayList readInt32ListUtf8(JsonReader r, IntArrayList target) {
        int p = beginArrayFastUtf8(r);
        IntArrayList list = target != null ? target : new IntArrayList();
        if (p < 0) {
            return list;
        }
        byte[] b = r.buf;
        int lim = r.limit;
        int origSize = list.size();
        int n = origSize;
        int[] arr = CollectSpi.rawArray(list);
        int resumePos = p;
        while (p < lim) {
            byte c = b[p];
            if ((c & 0xFF) <= ' ') {
                p = skipWsUtf8(b, p, lim);
                if (p >= lim) {
                    break;
                }
                c = b[p];
            }
            boolean neg = false;
            if (c == '-') {
                neg = true;
                if (++p >= lim) {
                    break;
                }
                c = b[p];
            }
            long val;
            if (c == '0') {
                val = 0L;
                if (++p >= lim) {
                    break;
                }
                c = b[p];
            } else if (c >= '1' && c <= '9') {
                val = c - '0';
                p++;
                int maxEnd = (lim - p > 9) ? (p + 9) : lim;
                while (p < maxEnd) {
                    c = b[p];
                    int d = (char) (c - '0');
                    if (d > 9) {
                        break;
                    }
                    val = val * 10L + d;
                    p++;
                }
                if ((neg ? val > 0x8000_0000L : val > 0x7FFF_FFFFL) || p >= lim) {
                    break;
                }
                if (p == maxEnd) {
                    c = b[p];
                }
            } else {
                break;
            }
            if (c != ',' && c != ']') {
                p = skipWsToSepUtf8(b, c, p, lim);
                if (p < 0) {
                    break;
                }
                c = b[p];
            }
            if (n == arr.length) {
                arr = CollectSpi.ensureRawArray(list, n + 1);
            }
            arr[n++] = (int) (neg ? -val : val);
            if (c == ']') {
                CollectSpi.setSizeAfterAppend(list, n);
                r.pos = p + 1;
                r.finishValue();
                return list;
            }
            resumePos = p;
            p++;
        }
        return finishInt32Slow(r, list, origSize, n, resumePos);
    }

    private static IntArrayList readInt32ListStr(JsonReader r, IntArrayList target) {
        int p = beginArrayFastStr(r);
        IntArrayList list = target != null ? target : new IntArrayList();
        if (p < 0) {
            return list;
        }
        String s = r.str;
        final int lim = Math.min(r.limit, s.length());
        int origSize = list.size();
        int n = origSize;
        int[] arr = CollectSpi.rawArray(list);
        int resumePos = p;
        while (p < lim) {
            char c = s.charAt(p);
            if (c <= ' ') {
                p = skipWsStr(s, p, lim);
                if (p >= lim) {
                    break;
                }
                c = s.charAt(p);
            }
            boolean neg = false;
            if (c == '-') {
                neg = true;
                if (++p >= lim) {
                    break;
                }
                c = s.charAt(p);
            }
            long val;
            if (c == '0') {
                val = 0L;
                if (++p >= lim) {
                    break;
                }
                c = s.charAt(p);
            } else if (c >= '1' && c <= '9') {
                val = c - '0';
                p++;
                int maxEnd = (lim - p > 9) ? (p + 9) : lim;
                while (p < maxEnd) {
                    c = s.charAt(p);
                    int d = (char) (c - '0');
                    if (d > 9) {
                        break;
                    }
                    val = val * 10L + d;
                    p++;
                }
                if ((neg ? val > 0x8000_0000L : val > 0x7FFF_FFFFL) || p >= lim) {
                    break;
                }
                if (p == maxEnd) {
                    c = s.charAt(p);
                }
            } else {
                break;
            }
            if (c != ',' && c != ']') {
                p = skipWsToSepStr(s, c, p, lim);
                if (p < 0) {
                    break;
                }
                c = s.charAt(p);
            }
            if (n == arr.length) {
                arr = CollectSpi.ensureRawArray(list, n + 1);
            }
            arr[n++] = (int) (neg ? -val : val);
            if (c == ']') {
                CollectSpi.setSizeAfterAppend(list, n);
                r.pos = p + 1;
                r.finishValue();
                return list;
            }
            resumePos = p;
            p++;
        }
        return finishInt32Slow(r, list, origSize, n, resumePos);
    }

    private static IntArrayList finishInt32Slow(
        JsonReader r, IntArrayList list, int origSize, int n, int resumePos) {
        if (n > origSize) {
            CollectSpi.setSizeAfterAppend(list, n);
        }
        enterSlowArray(r, resumePos, n > origSize);
        while (r.nextElement()) {
            list.addInt(r.readInt32());
        }
        r.endArray();
        return list;
    }

    // ---- UInt32 ----

    static IntArrayList readUInt32List(JsonReader r, IntArrayList target) {
        return r.buf != null
            ? readUInt32ListUtf8(r, target)
            : readUInt32ListStr(r, target);
    }

    private static IntArrayList readUInt32ListUtf8(JsonReader r, IntArrayList target) {
        int p = beginArrayFastUtf8(r);
        IntArrayList list = target != null ? target : new IntArrayList();
        if (p < 0) {
            return list;
        }
        byte[] b = r.buf;
        int lim = r.limit;
        int origSize = list.size();
        int n = origSize;
        int[] arr = CollectSpi.rawArray(list);
        int resumePos = p;
        while (p < lim) {
            byte c = b[p];
            if ((c & 0xFF) <= ' ') {
                p = skipWsUtf8(b, p, lim);
                if (p >= lim) {
                    break;
                }
                c = b[p];
            }
            long val;
            if (c == '0') {
                val = 0L;
                if (++p >= lim) {
                    break;
                }
                c = b[p];
            } else if (c >= '1' && c <= '9') {
                val = c - '0';
                p++;
                int maxEnd = (lim - p > 9) ? (p + 9) : lim;
                while (p < maxEnd) {
                    c = b[p];
                    int d = (char) (c - '0');
                    if (d > 9) {
                        break;
                    }
                    val = val * 10L + d;
                    p++;
                }
                if (val > 0xFFFF_FFFFL || p >= lim) {
                    break;
                }
                if (p == maxEnd) {
                    c = b[p];
                }
            } else {
                break;
            }
            if (c != ',' && c != ']') {
                p = skipWsToSepUtf8(b, c, p, lim);
                if (p < 0) {
                    break;
                }
                c = b[p];
            }
            if (n == arr.length) {
                arr = CollectSpi.ensureRawArray(list, n + 1);
            }
            arr[n++] = (int) val;
            if (c == ']') {
                CollectSpi.setSizeAfterAppend(list, n);
                r.pos = p + 1;
                r.finishValue();
                return list;
            }
            resumePos = p;
            p++;
        }
        return finishUInt32Slow(r, list, origSize, n, resumePos);
    }

    private static IntArrayList readUInt32ListStr(JsonReader r, IntArrayList target) {
        int p = beginArrayFastStr(r);
        IntArrayList list = target != null ? target : new IntArrayList();
        if (p < 0) {
            return list;
        }
        String s = r.str;
        final int lim = Math.min(r.limit, s.length());
        int origSize = list.size();
        int n = origSize;
        int[] arr = CollectSpi.rawArray(list);
        int resumePos = p;
        while (p < lim) {
            char c = s.charAt(p);
            if (c <= ' ') {
                p = skipWsStr(s, p, lim);
                if (p >= lim) {
                    break;
                }
                c = s.charAt(p);
            }
            long val;
            if (c == '0') {
                val = 0L;
                if (++p >= lim) {
                    break;
                }
                c = s.charAt(p);
            } else if (c >= '1' && c <= '9') {
                val = c - '0';
                p++;
                int maxEnd = (lim - p > 9) ? (p + 9) : lim;
                while (p < maxEnd) {
                    c = s.charAt(p);
                    int d = (char) (c - '0');
                    if (d > 9) {
                        break;
                    }
                    val = val * 10L + d;
                    p++;
                }
                if (val > 0xFFFF_FFFFL || p >= lim) {
                    break;
                }
                if (p == maxEnd) {
                    c = s.charAt(p);
                }
            } else {
                break;
            }
            if (c != ',' && c != ']') {
                p = skipWsToSepStr(s, c, p, lim);
                if (p < 0) {
                    break;
                }
                c = s.charAt(p);
            }
            if (n == arr.length) {
                arr = CollectSpi.ensureRawArray(list, n + 1);
            }
            arr[n++] = (int) val;
            if (c == ']') {
                CollectSpi.setSizeAfterAppend(list, n);
                r.pos = p + 1;
                r.finishValue();
                return list;
            }
            resumePos = p;
            p++;
        }
        return finishUInt32Slow(r, list, origSize, n, resumePos);
    }

    private static IntArrayList finishUInt32Slow(
        JsonReader r, IntArrayList list, int origSize, int n, int resumePos) {
        if (n > origSize) {
            CollectSpi.setSizeAfterAppend(list, n);
        }
        enterSlowArray(r, resumePos, n > origSize);
        while (r.nextElement()) {
            list.addInt(r.readUInt32());
        }
        r.endArray();
        return list;
    }

    // ---- Int64 ----

    static LongArrayList readInt64List(JsonReader r, LongArrayList target) {
        return r.buf != null
            ? readInt64ListUtf8(r, target)
            : readInt64ListStr(r, target);
    }

    private static LongArrayList readInt64ListUtf8(JsonReader r, LongArrayList target) {
        int p = beginArrayFastUtf8(r);
        LongArrayList list = target != null ? target : new LongArrayList();
        if (p < 0) {
            return list;
        }
        byte[] b = r.buf;
        int lim = r.limit;
        int origSize = list.size();
        int n = origSize;
        long[] arr = CollectSpi.rawArray(list);
        int resumePos = p;
        while (p < lim) {
            byte c = b[p];
            if ((c & 0xFF) <= ' ') {
                p = skipWsUtf8(b, p, lim);
                if (p >= lim) {
                    break;
                }
                c = b[p];
            }
            boolean quoted = false;
            if (c == '"') {
                quoted = true;
                if (++p >= lim) {
                    break;
                }
                c = b[p];
            }
            boolean neg = false;
            if (c == '-') {
                neg = true;
                if (++p >= lim) {
                    break;
                }
                c = b[p];
            }
            long val;
            if (c == '0') {
                val = 0L;
                if (++p >= lim) {
                    break;
                }
                c = b[p];
            } else if (c >= '1' && c <= '9') {
                val = c - '0';
                p++;
                int maxEnd = (lim - p > 17) ? (p + 17) : lim;
                while (p < maxEnd) {
                    c = b[p];
                    int d = (char) (c - '0');
                    if (d > 9) {
                        break;
                    }
                    val = val * 10L + d;
                    p++;
                }
                if (p >= lim) {
                    break;
                }
                if (p == maxEnd) {
                    c = b[p];
                }
            } else {
                break;
            }
            if (quoted) {
                if (c != '"' || ++p >= lim) {
                    break;
                }
                c = b[p];
            }
            if (c != ',' && c != ']') {
                p = skipWsToSepUtf8(b, c, p, lim);
                if (p < 0) {
                    break;
                }
                c = b[p];
            }
            if (n == arr.length) {
                arr = CollectSpi.ensureRawArray(list, n + 1);
            }
            arr[n++] = neg ? -val : val;
            if (c == ']') {
                CollectSpi.setSizeAfterAppend(list, n);
                r.pos = p + 1;
                r.finishValue();
                return list;
            }
            resumePos = p;
            p++;
        }
        return finishInt64Slow(r, list, origSize, n, resumePos);
    }

    private static LongArrayList readInt64ListStr(JsonReader r, LongArrayList target) {
        int p = beginArrayFastStr(r);
        LongArrayList list = target != null ? target : new LongArrayList();
        if (p < 0) {
            return list;
        }
        String s = r.str;
        final int lim = Math.min(r.limit, s.length());
        int origSize = list.size();
        int n = origSize;
        long[] arr = CollectSpi.rawArray(list);
        int resumePos = p;
        while (p < lim) {
            char c = s.charAt(p);
            if (c <= ' ') {
                p = skipWsStr(s, p, lim);
                if (p >= lim) {
                    break;
                }
                c = s.charAt(p);
            }
            boolean quoted = false;
            if (c == '"') {
                quoted = true;
                if (++p >= lim) {
                    break;
                }
                c = s.charAt(p);
            }
            boolean neg = false;
            if (c == '-') {
                neg = true;
                if (++p >= lim) {
                    break;
                }
                c = s.charAt(p);
            }
            long val;
            if (c == '0') {
                val = 0L;
                if (++p >= lim) {
                    break;
                }
                c = s.charAt(p);
            } else if (c >= '1' && c <= '9') {
                val = c - '0';
                p++;
                int maxEnd = (lim - p > 17) ? (p + 17) : lim;
                while (p < maxEnd) {
                    c = s.charAt(p);
                    int d = (char) (c - '0');
                    if (d > 9) {
                        break;
                    }
                    val = val * 10L + d;
                    p++;
                }
                if (p >= lim) {
                    break;
                }
                if (p == maxEnd) {
                    c = s.charAt(p);
                }
            } else {
                break;
            }
            if (quoted) {
                if (c != '"' || ++p >= lim) {
                    break;
                }
                c = s.charAt(p);
            }
            if (c != ',' && c != ']') {
                p = skipWsToSepStr(s, c, p, lim);
                if (p < 0) {
                    break;
                }
                c = s.charAt(p);
            }
            if (n == arr.length) {
                arr = CollectSpi.ensureRawArray(list, n + 1);
            }
            arr[n++] = neg ? -val : val;
            if (c == ']') {
                CollectSpi.setSizeAfterAppend(list, n);
                r.pos = p + 1;
                r.finishValue();
                return list;
            }
            resumePos = p;
            p++;
        }
        return finishInt64Slow(r, list, origSize, n, resumePos);
    }

    private static LongArrayList finishInt64Slow(
        JsonReader r, LongArrayList list, int origSize, int n, int resumePos) {
        if (n > origSize) {
            CollectSpi.setSizeAfterAppend(list, n);
        }
        enterSlowArray(r, resumePos, n > origSize);
        while (r.nextElement()) {
            list.addLong(r.readInt64());
        }
        r.endArray();
        return list;
    }

    // ---- UInt64 ----

    static LongArrayList readUInt64List(JsonReader r, LongArrayList target) {
        return r.buf != null
            ? readUInt64ListUtf8(r, target)
            : readUInt64ListStr(r, target);
    }

    private static LongArrayList readUInt64ListUtf8(JsonReader r, LongArrayList target) {
        int p = beginArrayFastUtf8(r);
        LongArrayList list = target != null ? target : new LongArrayList();
        if (p < 0) {
            return list;
        }
        byte[] b = r.buf;
        int lim = r.limit;
        int origSize = list.size();
        int n = origSize;
        long[] arr = CollectSpi.rawArray(list);
        int resumePos = p;
        while (p < lim) {
            byte c = b[p];
            if ((c & 0xFF) <= ' ') {
                p = skipWsUtf8(b, p, lim);
                if (p >= lim) {
                    break;
                }
                c = b[p];
            }
            boolean quoted = false;
            if (c == '"') {
                quoted = true;
                if (++p >= lim) {
                    break;
                }
                c = b[p];
            }
            long val;
            if (c == '0') {
                val = 0L;
                if (++p >= lim) {
                    break;
                }
                c = b[p];
            } else if (c >= '1' && c <= '9') {
                val = c - '0';
                p++;
                int maxEnd = (lim - p > 17) ? (p + 17) : lim;
                while (p < maxEnd) {
                    c = b[p];
                    int d = (char) (c - '0');
                    if (d > 9) {
                        break;
                    }
                    val = val * 10L + d;
                    p++;
                }
                if (p >= lim) {
                    break;
                }
                if (p == maxEnd) {
                    c = b[p];
                }
            } else {
                break;
            }
            if (quoted) {
                if (c != '"' || ++p >= lim) {
                    break;
                }
                c = b[p];
            }
            if (c != ',' && c != ']') {
                p = skipWsToSepUtf8(b, c, p, lim);
                if (p < 0) {
                    break;
                }
                c = b[p];
            }
            if (n == arr.length) {
                arr = CollectSpi.ensureRawArray(list, n + 1);
            }
            arr[n++] = val;
            if (c == ']') {
                CollectSpi.setSizeAfterAppend(list, n);
                r.pos = p + 1;
                r.finishValue();
                return list;
            }
            resumePos = p;
            p++;
        }
        return finishUInt64Slow(r, list, origSize, n, resumePos);
    }

    private static LongArrayList readUInt64ListStr(JsonReader r, LongArrayList target) {
        int p = beginArrayFastStr(r);
        LongArrayList list = target != null ? target : new LongArrayList();
        if (p < 0) {
            return list;
        }
        String s = r.str;
        final int lim = Math.min(r.limit, s.length());
        int origSize = list.size();
        int n = origSize;
        long[] arr = CollectSpi.rawArray(list);
        int resumePos = p;
        while (p < lim) {
            char c = s.charAt(p);
            if (c <= ' ') {
                p = skipWsStr(s, p, lim);
                if (p >= lim) {
                    break;
                }
                c = s.charAt(p);
            }
            boolean quoted = false;
            if (c == '"') {
                quoted = true;
                if (++p >= lim) {
                    break;
                }
                c = s.charAt(p);
            }
            long val;
            if (c == '0') {
                val = 0L;
                if (++p >= lim) {
                    break;
                }
                c = s.charAt(p);
            } else if (c >= '1' && c <= '9') {
                val = c - '0';
                p++;
                int maxEnd = (lim - p > 17) ? (p + 17) : lim;
                while (p < maxEnd) {
                    c = s.charAt(p);
                    int d = (char) (c - '0');
                    if (d > 9) {
                        break;
                    }
                    val = val * 10L + d;
                    p++;
                }
                if (p >= lim) {
                    break;
                }
                if (p == maxEnd) {
                    c = s.charAt(p);
                }
            } else {
                break;
            }
            if (quoted) {
                if (c != '"' || ++p >= lim) {
                    break;
                }
                c = s.charAt(p);
            }
            if (c != ',' && c != ']') {
                p = skipWsToSepStr(s, c, p, lim);
                if (p < 0) {
                    break;
                }
                c = s.charAt(p);
            }
            if (n == arr.length) {
                arr = CollectSpi.ensureRawArray(list, n + 1);
            }
            arr[n++] = val;
            if (c == ']') {
                CollectSpi.setSizeAfterAppend(list, n);
                r.pos = p + 1;
                r.finishValue();
                return list;
            }
            resumePos = p;
            p++;
        }
        return finishUInt64Slow(r, list, origSize, n, resumePos);
    }

    private static LongArrayList finishUInt64Slow(
        JsonReader r, LongArrayList list, int origSize, int n, int resumePos) {
        if (n > origSize) {
            CollectSpi.setSizeAfterAppend(list, n);
        }
        enterSlowArray(r, resumePos, n > origSize);
        while (r.nextElement()) {
            list.addLong(r.readUInt64());
        }
        r.endArray();
        return list;
    }

    // ---- Float ----

    static FloatArrayList readFloatList(JsonReader r, FloatArrayList target) {
        return r.buf != null
            ? readFloatListUtf8(r, target)
            : readFloatListStr(r, target);
    }

    private static FloatArrayList readFloatListUtf8(JsonReader r, FloatArrayList target) {
        int p = beginArrayFastUtf8(r);
        FloatArrayList list = target != null ? target : new FloatArrayList();
        if (p < 0) {
            return list;
        }
        byte[] b = r.buf;
        int lim = r.limit;
        int origSize = list.size();
        int n = origSize;
        float[] arr = CollectSpi.rawArray(list);
        int resumePos = p;
        fast:
        while (p < lim) {
            byte c = b[p];
            if ((c & 0xFF) <= ' ') {
                p = skipWsUtf8(b, p, lim);
                if (p >= lim) {
                    break;
                }
                c = b[p];
            }
            boolean neg = false;
            if (c == '-') {
                neg = true;
                if (++p >= lim) {
                    break;
                }
                c = b[p];
            }
            int d = (char) (c - '0');
            if (d > 9) {
                break;
            }
            p++;
            long sig = d;
            int dotPos = d == 0 ? -1 : 0;
            for (; p < lim; p++) {
                int dig = (char) ((c = b[p]) - '0');
                if (dig <= 9) {
                    if (sig >= JsonReader.MAX_FAST_SIG || dotPos < 0) {
                        break fast;
                    }
                    sig = sig * 10L + dig;
                } else if (c == '.' && dotPos <= 0) {
                    dotPos = p + 1;
                } else {
                    break;
                }
            }
            if (p >= lim) {
                break;
            }
            int fracDigits = 0;
            if (dotPos > 0) {
                fracDigits = p - dotPos;
                if (fracDigits == 0) {
                    break;
                }
            }
            int exp10 = -fracDigits;
            if ((c | 0x20) == 'e') {
                if (fracDigits > 350) {
                    break;
                }
                long expPacked = parseExpUtf8(b, p, lim);
                if (expPacked < 0L) {
                    break;
                }
                p = (int) (expPacked >>> 32);
                if (p >= lim) {
                    break;
                }
                c = b[p];
                exp10 += (int) expPacked;
            }
            float v = JsonDoubles.tryParseFloat(neg, sig, exp10);
            if (!Float.isFinite(v)) {
                break;
            }
            if (c != ',' && c != ']') {
                p = skipWsToSepUtf8(b, c, p, lim);
                if (p < 0) {
                    break;
                }
                c = b[p];
            }
            if (n == arr.length) {
                arr = CollectSpi.ensureRawArray(list, n + 1);
            }
            arr[n++] = v;
            if (c == ']') {
                CollectSpi.setSizeAfterAppend(list, n);
                r.pos = p + 1;
                r.finishValue();
                return list;
            }
            resumePos = p;
            p++;
        }
        return finishFloatSlow(r, list, origSize, n, resumePos);
    }

    private static FloatArrayList readFloatListStr(JsonReader r, FloatArrayList target) {
        int p = beginArrayFastStr(r);
        FloatArrayList list = target != null ? target : new FloatArrayList();
        if (p < 0) {
            return list;
        }
        String s = r.str;
        final int lim = Math.min(r.limit, s.length());
        int origSize = list.size();
        int n = origSize;
        float[] arr = CollectSpi.rawArray(list);
        int resumePos = p;
        fast:
        while (p < lim) {
            char c = s.charAt(p);
            if (c <= ' ') {
                p = skipWsStr(s, p, lim);
                if (p >= lim) {
                    break;
                }
                c = s.charAt(p);
            }
            boolean neg = false;
            if (c == '-') {
                neg = true;
                if (++p >= lim) {
                    break;
                }
                c = s.charAt(p);
            }
            int d = (char) (c - '0');
            if (d > 9) {
                break;
            }
            p++;
            long sig = d;
            int dotPos = d == 0 ? -1 : 0;
            for (; p < lim; p++) {
                int dig = (char) ((c = s.charAt(p)) - '0');
                if (dig <= 9) {
                    if (sig >= JsonReader.MAX_FAST_SIG || dotPos < 0) {
                        break fast;
                    }
                    sig = sig * 10L + dig;
                } else if (c == '.' && dotPos <= 0) {
                    dotPos = p + 1;
                } else {
                    break;
                }
            }
            if (p >= lim) {
                break;
            }
            int fracDigits = 0;
            if (dotPos > 0) {
                fracDigits = p - dotPos;
                if (fracDigits == 0) {
                    break;
                }
            }
            int exp10 = -fracDigits;
            if ((c | 0x20) == 'e') {
                if (fracDigits > 350) {
                    break;
                }
                long expPacked = parseExpStr(s, p, lim);
                if (expPacked < 0L) {
                    break;
                }
                p = (int) (expPacked >>> 32);
                if (p >= lim) {
                    break;
                }
                c = s.charAt(p);
                exp10 += (int) expPacked;
            }
            float v = JsonDoubles.tryParseFloat(neg, sig, exp10);
            if (!Float.isFinite(v)) {
                break;
            }
            if (c != ',' && c != ']') {
                p = skipWsToSepStr(s, c, p, lim);
                if (p < 0) {
                    break;
                }
                c = s.charAt(p);
            }
            if (n == arr.length) {
                arr = CollectSpi.ensureRawArray(list, n + 1);
            }
            arr[n++] = v;
            if (c == ']') {
                CollectSpi.setSizeAfterAppend(list, n);
                r.pos = p + 1;
                r.finishValue();
                return list;
            }
            resumePos = p;
            p++;
        }
        return finishFloatSlow(r, list, origSize, n, resumePos);
    }

    private static FloatArrayList finishFloatSlow(
        JsonReader r, FloatArrayList list, int origSize, int n, int resumePos) {
        if (n > origSize) {
            CollectSpi.setSizeAfterAppend(list, n);
        }
        enterSlowArray(r, resumePos, n > origSize);
        while (r.nextElement()) {
            list.addFloat(r.readFloat());
        }
        r.endArray();
        return list;
    }

    // ---- Double ----

    static DoubleArrayList readDoubleList(JsonReader r, DoubleArrayList target) {
        return r.buf != null
            ? readDoubleListUtf8(r, target)
            : readDoubleListStr(r, target);
    }

    private static DoubleArrayList readDoubleListUtf8(JsonReader r, DoubleArrayList target) {
        int p = beginArrayFastUtf8(r);
        DoubleArrayList list = target != null ? target : new DoubleArrayList();
        if (p < 0) {
            return list;
        }
        byte[] b = r.buf;
        int lim = r.limit;
        int origSize = list.size();
        int n = origSize;
        double[] arr = CollectSpi.rawArray(list);
        int resumePos = p;
        fast:
        while (p < lim) {
            byte c = b[p];
            if ((c & 0xFF) <= ' ') {
                p = skipWsUtf8(b, p, lim);
                if (p >= lim) {
                    break;
                }
                c = b[p];
            }
            boolean neg = false;
            if (c == '-') {
                neg = true;
                if (++p >= lim) {
                    break;
                }
                c = b[p];
            }
            int d = (char) (c - '0');
            if (d > 9) {
                break;
            }
            p++;
            long sig = d;
            int dotPos = d == 0 ? -1 : 0;
            for (; p < lim; p++) {
                int dig = (char) ((c = b[p]) - '0');
                if (dig <= 9) {
                    if (sig >= JsonReader.MAX_FAST_SIG || dotPos < 0) {
                        break fast;
                    }
                    sig = sig * 10L + dig;
                } else if (c == '.' && dotPos <= 0) {
                    dotPos = p + 1;
                } else {
                    break;
                }
            }
            if (p >= lim) {
                break;
            }
            int fracDigits = 0;
            if (dotPos > 0) {
                fracDigits = p - dotPos;
                if (fracDigits == 0) {
                    break;
                }
            }
            int exp10 = -fracDigits;
            if ((c | 0x20) == 'e') {
                if (fracDigits > 350) {
                    break;
                }
                long expPacked = parseExpUtf8(b, p, lim);
                if (expPacked < 0L) {
                    break;
                }
                p = (int) (expPacked >>> 32);
                if (p >= lim) {
                    break;
                }
                c = b[p];
                exp10 += (int) expPacked;
            }
            double v = JsonDoubles.tryParseDouble(neg, sig, exp10);
            if (!Double.isFinite(v)) {
                break;
            }
            if (c != ',' && c != ']') {
                p = skipWsToSepUtf8(b, c, p, lim);
                if (p < 0) {
                    break;
                }
                c = b[p];
            }
            if (n == arr.length) {
                arr = CollectSpi.ensureRawArray(list, n + 1);
            }
            arr[n++] = v;
            if (c == ']') {
                CollectSpi.setSizeAfterAppend(list, n);
                r.pos = p + 1;
                r.finishValue();
                return list;
            }
            resumePos = p;
            p++;
        }
        return finishDoubleSlow(r, list, origSize, n, resumePos);
    }

    private static DoubleArrayList readDoubleListStr(JsonReader r, DoubleArrayList target) {
        int p = beginArrayFastStr(r);
        DoubleArrayList list = target != null ? target : new DoubleArrayList();
        if (p < 0) {
            return list;
        }
        String s = r.str;
        final int lim = Math.min(r.limit, s.length());
        int origSize = list.size();
        int n = origSize;
        double[] arr = CollectSpi.rawArray(list);
        int resumePos = p;
        fast:
        while (p < lim) {
            char c = s.charAt(p);
            if (c <= ' ') {
                p = skipWsStr(s, p, lim);
                if (p >= lim) {
                    break;
                }
                c = s.charAt(p);
            }
            boolean neg = false;
            if (c == '-') {
                neg = true;
                if (++p >= lim) {
                    break;
                }
                c = s.charAt(p);
            }
            int d = (char) (c - '0');
            if (d > 9) {
                break;
            }
            p++;
            long sig = d;
            int dotPos = d == 0 ? -1 : 0;
            for (; p < lim; p++) {
                int dig = (char) ((c = s.charAt(p)) - '0');
                if (dig <= 9) {
                    if (sig >= JsonReader.MAX_FAST_SIG || dotPos < 0) {
                        break fast;
                    }
                    sig = sig * 10L + dig;
                } else if (c == '.' && dotPos <= 0) {
                    dotPos = p + 1;
                } else {
                    break;
                }
            }
            if (p >= lim) {
                break;
            }
            int fracDigits = 0;
            if (dotPos > 0) {
                fracDigits = p - dotPos;
                if (fracDigits == 0) {
                    break;
                }
            }
            int exp10 = -fracDigits;
            if ((c | 0x20) == 'e') {
                if (fracDigits > 350) {
                    break;
                }
                long expPacked = parseExpStr(s, p, lim);
                if (expPacked < 0L) {
                    break;
                }
                p = (int) (expPacked >>> 32);
                if (p >= lim) {
                    break;
                }
                c = s.charAt(p);
                exp10 += (int) expPacked;
            }
            double v = JsonDoubles.tryParseDouble(neg, sig, exp10);
            if (!Double.isFinite(v)) {
                break;
            }
            if (c != ',' && c != ']') {
                p = skipWsToSepStr(s, c, p, lim);
                if (p < 0) {
                    break;
                }
                c = s.charAt(p);
            }
            if (n == arr.length) {
                arr = CollectSpi.ensureRawArray(list, n + 1);
            }
            arr[n++] = v;
            if (c == ']') {
                CollectSpi.setSizeAfterAppend(list, n);
                r.pos = p + 1;
                r.finishValue();
                return list;
            }
            resumePos = p;
            p++;
        }
        return finishDoubleSlow(r, list, origSize, n, resumePos);
    }

    private static DoubleArrayList finishDoubleSlow(
        JsonReader r, DoubleArrayList list, int origSize, int n, int resumePos) {
        if (n > origSize) {
            CollectSpi.setSizeAfterAppend(list, n);
        }
        enterSlowArray(r, resumePos, n > origSize);
        while (r.nextElement()) {
            list.addDouble(r.readDouble());
        }
        r.endArray();
        return list;
    }

    // ---- Bool ----

    static BooleanArrayList readBoolList(JsonReader r, BooleanArrayList target) {
        return r.buf != null
            ? readBoolListUtf8(r, target)
            : readBoolListStr(r, target);
    }

    private static BooleanArrayList readBoolListUtf8(JsonReader r, BooleanArrayList target) {
        int p = beginArrayFastUtf8(r);
        BooleanArrayList list = target != null ? target : new BooleanArrayList();
        if (p < 0) {
            return list;
        }
        byte[] b = r.buf;
        int lim = r.limit;
        int origSize = list.size();
        int n = origSize;
        boolean[] arr = CollectSpi.rawArray(list);
        int resumePos = p;
        while (p < lim) {
            byte c = b[p];
            if ((c & 0xFF) <= ' ') {
                p = skipWsUtf8(b, p, lim);
                if (p >= lim) {
                    break;
                }
                c = b[p];
            }
            boolean val;
            if (c == 't' && lim - p >= 5
                && b[p + 1] == 'r' && b[p + 2] == 'u' && b[p + 3] == 'e') {
                val = true;
                p += 4;
            } else if (c == 'f' && lim - p >= 6
                && b[p + 1] == 'a' && b[p + 2] == 'l'
                && b[p + 3] == 's' && b[p + 4] == 'e') {
                val = false;
                p += 5;
            } else {
                break;
            }
            c = b[p];
            if (c != ',' && c != ']') {
                p = skipWsToSepUtf8(b, c, p, lim);
                if (p < 0) {
                    break;
                }
                c = b[p];
            }
            if (n == arr.length) {
                arr = CollectSpi.ensureRawArray(list, n + 1);
            }
            arr[n++] = val;
            if (c == ']') {
                CollectSpi.setSizeAfterAppend(list, n);
                r.pos = p + 1;
                r.finishValue();
                return list;
            }
            resumePos = p;
            p++;
        }
        return finishBoolSlow(r, list, origSize, n, resumePos);
    }

    private static BooleanArrayList readBoolListStr(JsonReader r, BooleanArrayList target) {
        int p = beginArrayFastStr(r);
        BooleanArrayList list = target != null ? target : new BooleanArrayList();
        if (p < 0) {
            return list;
        }
        String s = r.str;
        final int lim = Math.min(r.limit, s.length());
        int origSize = list.size();
        int n = origSize;
        boolean[] arr = CollectSpi.rawArray(list);
        int resumePos = p;
        while (p < lim) {
            char c = s.charAt(p);
            if (c <= ' ') {
                p = skipWsStr(s, p, lim);
                if (p >= lim) {
                    break;
                }
                c = s.charAt(p);
            }
            boolean val;
            if (c == 't' && lim - p >= 5
                && s.charAt(p + 1) == 'r' && s.charAt(p + 2) == 'u' && s.charAt(p + 3) == 'e') {
                val = true;
                p += 4;
            } else if (c == 'f' && lim - p >= 6
                && s.charAt(p + 1) == 'a' && s.charAt(p + 2) == 'l'
                && s.charAt(p + 3) == 's' && s.charAt(p + 4) == 'e') {
                val = false;
                p += 5;
            } else {
                break;
            }
            c = s.charAt(p);
            if (c != ',' && c != ']') {
                p = skipWsToSepStr(s, c, p, lim);
                if (p < 0) {
                    break;
                }
                c = s.charAt(p);
            }
            if (n == arr.length) {
                arr = CollectSpi.ensureRawArray(list, n + 1);
            }
            arr[n++] = val;
            if (c == ']') {
                CollectSpi.setSizeAfterAppend(list, n);
                r.pos = p + 1;
                r.finishValue();
                return list;
            }
            resumePos = p;
            p++;
        }
        return finishBoolSlow(r, list, origSize, n, resumePos);
    }

    private static BooleanArrayList finishBoolSlow(
        JsonReader r, BooleanArrayList list, int origSize, int n, int resumePos) {
        if (n > origSize) {
            CollectSpi.setSizeAfterAppend(list, n);
        }
        enterSlowArray(r, resumePos, n > origSize);
        while (r.nextElement()) {
            list.addBoolean(r.readBool());
        }
        r.endArray();
        return list;
    }
}

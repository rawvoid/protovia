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

package io.github.rawvoid.protovia.json.runtime;

import java.nio.charset.StandardCharsets;
import java.util.Comparator;

/**
 * Generated-code JSON runtime helpers for pre-encoded literals and canonical UTF-8 map key sorting.
 *
 * @implNote Generated-code runtime SPI; not a stable user API. Generated codecs and
 *     {@code protovia-json} must come from matching versions.
 * @author Rawvoid
 */
public final class JsonRuntime {

    /**
     * UTF-8 / Unicode code-point string comparator for canonical Proto3 JSON map key sorting
     * (surrogate-adjusted UTF-16 order so supplementary characters {@code U+10000+} sort after
     * {@code U+E000..U+FFFF}).
     */
    public static final Comparator<String> UTF8_COMPARATOR = JsonRuntime::compareUtf8;

    private JsonRuntime() {
    }

    /**
     * Encodes an ASCII-only literal to US-ASCII bytes for generated codec constants.
     *
     * @param literal non-null ASCII literal
     * @return US-ASCII encoded bytes
     */
    public static byte[] ascii(String literal) {
        return literal.getBytes(StandardCharsets.US_ASCII);
    }

    /**
     * Encodes a UTF-8 literal to UTF-8 bytes for generated codec constants.
     *
     * @param literal non-null UTF-8 literal
     * @return UTF-8 encoded bytes
     */
    public static byte[] utf8(String literal) {
        return literal.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Compares two strings in unsigned UTF-8 byte / Unicode code-point order without allocating
     * byte arrays (surrogate-adjusted UTF-16 order).
     *
     * @param a non-null first string
     * @param b non-null second string
     * @return negative, zero, or positive integer as {@code a} is less than, equal to, or
     *     greater than {@code b}
     */
    public static int compareUtf8(String a, String b) {
        int lenA = a.length();
        int lenB = b.length();
        int limit = Math.min(lenA, lenB);
        for (int i = 0; i < limit; i++) {
            char c1 = a.charAt(i);
            char c2 = b.charAt(i);
            if (c1 != c2) {
                if (c1 >= 0xD800 || c2 >= 0xD800) {
                    int k1 = c1 >= 0xE000 ? c1 - 0x0800 : (c1 >= 0xD800 ? c1 + 0x2000 : c1);
                    int k2 = c2 >= 0xE000 ? c2 - 0x0800 : (c2 >= 0xD800 ? c2 + 0x2000 : c2);
                    return k1 - k2;
                }
                return c1 - c2;
            }
        }
        return lenA - lenB;
    }
}

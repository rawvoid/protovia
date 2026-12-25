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

package io.github.rawvoid.protovia.wkt;

import java.util.Arrays;

/**
 * {@code google.protobuf.BytesValue}.
 *
 * <p>The wrapped {@code byte[]} is stored and returned without defensive copying for zero-copy
 * performance; callers must treat it as read-only and must not mutate it.
 *
 * @param value wrapped bytes; {@code null} or empty is stored as a shared empty array
 * @author Rawvoid
 */
public record BytesValue(byte[] value) {

    private static final byte[] EMPTY = new byte[0];

    public BytesValue {
        if (value == null || value.length == 0) {
            value = EMPTY;
        }
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof BytesValue other && Arrays.equals(value, other.value);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(value);
    }

    @Override
    public String toString() {
        return "BytesValue{" + value.length + " bytes}";
    }
}

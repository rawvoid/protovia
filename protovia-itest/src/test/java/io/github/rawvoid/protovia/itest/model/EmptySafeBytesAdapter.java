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

package io.github.rawvoid.protovia.itest.model;

import io.github.rawvoid.protovia.annotation.ProtoScalar;
import io.github.rawvoid.protovia.codec.ProtoAdapter;
import io.github.rawvoid.protovia.ProtoType;

import java.nio.charset.StandardCharsets;

/**
 * Test {@code BYTES} adapter that accepts empty wire arrays for missing-value map tests.
 *
 * @author Rawvoid
 */
@ProtoScalar(ProtoType.BYTES)
public final class EmptySafeBytesAdapter implements ProtoAdapter<String, byte[]> {

    public static final EmptySafeBytesAdapter INSTANCE = new EmptySafeBytesAdapter();
    private static final byte[] EMPTY = new byte[0];

    private EmptySafeBytesAdapter() {
    }

    @Override
    public byte[] toWire(String value) {
        return value.isEmpty() ? EMPTY : value.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public String fromWire(byte[] wire) {
        return wire.length == 0 ? "" : new String(wire, StandardCharsets.UTF_8);
    }
}

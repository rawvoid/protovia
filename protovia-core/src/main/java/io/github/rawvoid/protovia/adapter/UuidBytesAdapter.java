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

package io.github.rawvoid.protovia.adapter;

import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.ProtoType;
import io.github.rawvoid.protovia.annotation.ProtoScalar;
import io.github.rawvoid.protovia.codec.ProtoAdapter;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.util.UUID;

/**
 * Opt-in {@link UUID} as proto3 {@code bytes} (16 bytes in big-endian network byte order).
 * Pairs with {@link UuidStringAdapter} when compact binary representation is preferred.
 * Unused unless named in {@code @ProtoField(adapter)} / {@code @ProtoUseAdapters}.
 *
 * @author Rawvoid
 */
@ProtoScalar(ProtoType.BYTES)
public final class UuidBytesAdapter implements ProtoAdapter<UUID, byte[]> {

    public static final UuidBytesAdapter INSTANCE = new UuidBytesAdapter();

    private static final VarHandle LONG_BE =
        MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.BIG_ENDIAN);

    private UuidBytesAdapter() {
    }

    @Override
    public byte[] toWire(UUID value) {
        byte[] bytes = new byte[16];
        LONG_BE.set(bytes, 0, value.getMostSignificantBits());
        LONG_BE.set(bytes, 8, value.getLeastSignificantBits());
        return bytes;
    }

    @Override
    public UUID fromWire(byte[] wire) {
        if (wire == null || wire.length != 16) {
            throw ProtoException.wireFormat(
                "invalid UUID bytes: expected exactly 16 bytes, got " + (wire == null ? 0 : wire.length));
        }
        return new UUID((long) LONG_BE.get(wire, 0), (long) LONG_BE.get(wire, 8));
    }
}

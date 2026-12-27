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

import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * Opt-in {@link LocalDateTime} as proto3 {@code int64} epoch millisecond.
 * Unused unless named in {@code @ProtoField(adapter)} / {@code @ProtoUseAdapters}.
 *
 * @implNote {@link LocalDateTime} has no timezone component. This adapter implicitly assumes
 * and binds to {@link ZoneOffset#UTC} during serialization and deserialization.
 * Drops sub-millisecond precision.
 *
 * @author Rawvoid
 */
@ProtoScalar(ProtoType.INT64)
public final class LocalDateTimeEpochMilliAdapter implements ProtoAdapter<LocalDateTime, Long> {

    public static final LocalDateTimeEpochMilliAdapter INSTANCE = new LocalDateTimeEpochMilliAdapter();

    private LocalDateTimeEpochMilliAdapter() {
    }

    @Override
    public Long toWire(LocalDateTime value) {
        try {
            return toEpochMilli(value.toEpochSecond(ZoneOffset.UTC), value.getNano());
        } catch (ArithmeticException e) {
            throw ProtoException.encodeError("LocalDateTime out of int64 epoch milliseconds range: " + value, e);
        }
    }

    @Override
    public LocalDateTime fromWire(Long wire) {
        return fromEpochMilliUtc(wire);
    }

    static long toEpochMilli(long epochSecond, int nano) {
        if (epochSecond < 0L && nano > 0) {
            long millis = Math.multiplyExact(epochSecond + 1L, 1000L);
            long adjustment = (nano / 1_000_000) - 1000L;
            return Math.addExact(millis, adjustment);
        }
        return Math.addExact(Math.multiplyExact(epochSecond, 1000L), nano / 1_000_000);
    }

    static LocalDateTime fromEpochMilliUtc(long epochMilli) {
        return LocalDateTime.ofEpochSecond(
            Math.floorDiv(epochMilli, 1000L),
            Math.floorMod(epochMilli, 1000) * 1_000_000,
            ZoneOffset.UTC);
    }
}

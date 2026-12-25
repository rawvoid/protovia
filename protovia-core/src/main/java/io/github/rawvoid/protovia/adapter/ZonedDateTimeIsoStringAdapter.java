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

import java.time.DateTimeException;
import java.time.ZonedDateTime;

/**
 * Opt-in {@link ZonedDateTime} as proto3 {@code string} formatted in ISO-8601 extended with a
 * bracketed time-zone identifier (RFC 9557 / Java {@link ZonedDateTime#toString()} format, e.g.
 * {@code "2026-08-18T15:47:05.123+08:00[Asia/Shanghai]"}).
 * Unused unless named in {@code @ProtoField(adapter)} / {@code @ProtoUseAdapters}.
 *
 * @author Rawvoid
 */
@ProtoScalar(ProtoType.STRING)
public final class ZonedDateTimeIsoStringAdapter implements ProtoAdapter<ZonedDateTime, String> {

    public static final ZonedDateTimeIsoStringAdapter INSTANCE = new ZonedDateTimeIsoStringAdapter();

    private ZonedDateTimeIsoStringAdapter() {
    }

    @Override
    public String toWire(ZonedDateTime value) {
        return value.toString();
    }

    @Override
    public ZonedDateTime fromWire(String wire) {
        try {
            return ZonedDateTime.parse(wire);
        } catch (DateTimeException e) {
            throw ProtoException.wireFormat("invalid ZonedDateTime string: " + wire, e);
        }
    }
}

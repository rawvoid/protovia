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
import java.time.ZoneOffset;

/**
 * Opt-in {@link ZoneOffset} as proto3 {@code int32} total seconds offset from UTC (e.g. +28800 for +08:00).
 * Unused unless named in {@code @ProtoField(adapter)} / {@code @ProtoUseAdapters}.
 *
 * @author Rawvoid
 */
@ProtoScalar(ProtoType.INT32)
public final class ZoneOffsetSecondsAdapter implements ProtoAdapter<ZoneOffset, Integer> {

    public static final ZoneOffsetSecondsAdapter INSTANCE = new ZoneOffsetSecondsAdapter();

    private ZoneOffsetSecondsAdapter() {
    }

    @Override
    public Integer toWire(ZoneOffset value) {
        return value.getTotalSeconds();
    }

    @Override
    public ZoneOffset fromWire(Integer wire) {
        try {
            return ZoneOffset.ofTotalSeconds(wire);
        } catch (DateTimeException e) {
            throw ProtoException.wireFormat("invalid ZoneOffset seconds: " + wire, e);
        }
    }
}

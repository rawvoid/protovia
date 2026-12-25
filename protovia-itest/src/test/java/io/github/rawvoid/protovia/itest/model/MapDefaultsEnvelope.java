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

import io.github.rawvoid.protovia.ProtoAny;
import io.github.rawvoid.protovia.adapter.UuidStringAdapter;
import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
import io.github.rawvoid.protovia.annotation.ProtoField;
import io.github.rawvoid.protovia.annotation.ProtoMessage;
import io.github.rawvoid.protovia.wkt.BytesValue;
import io.github.rawvoid.protovia.wkt.Int32Value;

import java.nio.ByteBuffer;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Envelope exercising missing/lazy defaults and unboxed scalar locals across map variants.
 *
 * @author Rawvoid
 */
@ProtoMessage
@ProtoUseAdapters(UuidStringAdapter.class)
public class MapDefaultsEnvelope {

    @ProtoField(number = 1)
    public Map<String, MutableMapValuePojo> pojos;

    @ProtoField(number = 2)
    public Map<String, Address> records;

    @ProtoField(number = 3)
    public Map<String, WideSplitPojo> widePojos;

    @ProtoField(number = 4)
    public Map<String, WideSplitRecord> wideRecords;

    @ProtoField(number = 5)
    public Map<String, Instant> instants;

    @ProtoField(number = 6)
    public Map<String, Duration> durations;

    @ProtoField(number = 7)
    public Map<String, ProtoAny> anys;

    @ProtoField(number = 8)
    public Map<String, Int32Value> int32Wrappers;

    @ProtoField(number = 9)
    public Map<String, BytesValue> bytesWrappers;

    @ProtoField(number = 10)
    public Map<UUID, MutableMapValuePojo> adaptedKeyPojos;

    @ProtoField(number = 11)
    public Map<String, byte[]> rawBytes;

    @ProtoField(number = 12)
    public Map<String, ByteBuffer> buffers;

    @ProtoField(number = 13, valueAdapter = EmptySafeBytesAdapter.class)
    public Map<UUID, String> adaptedKeyAndBytesVal;

    @ProtoField(number = 14)
    public Map<Integer, Float> intFloat;

    @ProtoField(number = 15)
    public Map<Long, Double> longDouble;

    @ProtoField(number = 16)
    public Map<Boolean, Long> boolLong;

    @ProtoField(number = 17)
    public String trailer;
}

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

package io.github.rawvoid.protovia.json.wkt;

import io.github.rawvoid.protovia.json.JsonCodec;
import io.github.rawvoid.protovia.wkt.BoolValue;
import io.github.rawvoid.protovia.wkt.BytesValue;
import io.github.rawvoid.protovia.wkt.DoubleValue;
import io.github.rawvoid.protovia.wkt.FloatValue;
import io.github.rawvoid.protovia.wkt.Int32Value;
import io.github.rawvoid.protovia.wkt.Int64Value;
import io.github.rawvoid.protovia.wkt.StringValue;
import io.github.rawvoid.protovia.wkt.UInt32Value;
import io.github.rawvoid.protovia.wkt.UInt64Value;

/**
 * Built-in {@link JsonCodec} singletons for the proto3 wrapper well-known types
 * ({@code google.protobuf.*Value}).
 *
 * @author Rawvoid
 */
public final class WrapperJsonCodecs {

    public static final JsonCodec<DoubleValue> DOUBLE = WrapperJsonCodec.doubleValue();
    public static final JsonCodec<FloatValue> FLOAT = WrapperJsonCodec.floatValue();
    public static final JsonCodec<Int64Value> INT64 = WrapperJsonCodec.int64();
    public static final JsonCodec<UInt64Value> UINT64 = WrapperJsonCodec.uint64();
    public static final JsonCodec<Int32Value> INT32 = WrapperJsonCodec.int32();
    public static final JsonCodec<UInt32Value> UINT32 = WrapperJsonCodec.uint32();
    public static final JsonCodec<BoolValue> BOOL = WrapperJsonCodec.bool();
    public static final JsonCodec<StringValue> STRING = WrapperJsonCodec.string();
    public static final JsonCodec<BytesValue> BYTES = WrapperJsonCodec.bytes();

    private WrapperJsonCodecs() {
    }
}

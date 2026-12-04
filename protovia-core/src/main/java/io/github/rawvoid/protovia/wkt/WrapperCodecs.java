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

import io.github.rawvoid.protovia.codec.ProtoCodec;

/**
 * Built-in {@link ProtoCodec} singletons for the proto3 wrapper well-known types
 * ({@code google.protobuf.*Value}).
 *
 * @author Rawvoid
 */
public final class WrapperCodecs {

    public static final ProtoCodec<DoubleValue> DOUBLE = WrapperCodec.doubleValue();
    public static final ProtoCodec<FloatValue> FLOAT = WrapperCodec.floatValue();
    public static final ProtoCodec<Int64Value> INT64 = WrapperCodec.int64();
    public static final ProtoCodec<UInt64Value> UINT64 = WrapperCodec.uint64();
    public static final ProtoCodec<Int32Value> INT32 = WrapperCodec.int32();
    public static final ProtoCodec<UInt32Value> UINT32 = WrapperCodec.uint32();
    public static final ProtoCodec<BoolValue> BOOL = WrapperCodec.bool();
    public static final ProtoCodec<StringValue> STRING = WrapperCodec.string();
    public static final ProtoCodec<BytesValue> BYTES = WrapperCodec.bytes();

    private WrapperCodecs() {
    }
}

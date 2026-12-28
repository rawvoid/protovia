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

package io.github.rawvoid.protovia.processor.model;

import io.github.rawvoid.protovia.ProtoAny;
import io.github.rawvoid.protovia.wkt.*;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Built-in protobuf well-known types shared by schema parsing, codec generation, and {@code .proto} export.
 *
 * @author Rawvoid
 */
public enum WellKnownType {

    TIMESTAMP(
        Instant.class,
        TimestampProtoCodec.class,
        "INSTANCE",
        "io.github.rawvoid.protovia.json.wkt.TimestampJsonCodec",
        "INSTANCE",
        "google.protobuf.Timestamp",
        "google/protobuf/timestamp.proto"),
    DURATION(
        Duration.class,
        DurationProtoCodec.class,
        "INSTANCE",
        "io.github.rawvoid.protovia.json.wkt.DurationJsonCodec",
        "INSTANCE",
        "google.protobuf.Duration",
        "google/protobuf/duration.proto"),
    ANY(
        ProtoAny.class,
        AnyProtoCodec.class,
        "INSTANCE",
        "io.github.rawvoid.protovia.json.wkt.AnyJsonCodec",
        "INSTANCE",
        "google.protobuf.Any",
        "google/protobuf/any.proto"),
    DOUBLE_VALUE(
        DoubleValue.class,
        WrapperProtoCodecs.class,
        "DOUBLE",
        "io.github.rawvoid.protovia.json.wkt.WrapperJsonCodecs",
        "DOUBLE",
        "google.protobuf.DoubleValue",
        "google/protobuf/wrappers.proto"),
    FLOAT_VALUE(
        FloatValue.class,
        WrapperProtoCodecs.class,
        "FLOAT",
        "io.github.rawvoid.protovia.json.wkt.WrapperJsonCodecs",
        "FLOAT",
        "google.protobuf.FloatValue",
        "google/protobuf/wrappers.proto"),
    INT64_VALUE(
        Int64Value.class,
        WrapperProtoCodecs.class,
        "INT64",
        "io.github.rawvoid.protovia.json.wkt.WrapperJsonCodecs",
        "INT64",
        "google.protobuf.Int64Value",
        "google/protobuf/wrappers.proto"),
    UINT64_VALUE(
        UInt64Value.class,
        WrapperProtoCodecs.class,
        "UINT64",
        "io.github.rawvoid.protovia.json.wkt.WrapperJsonCodecs",
        "UINT64",
        "google.protobuf.UInt64Value",
        "google/protobuf/wrappers.proto"),
    INT32_VALUE(
        Int32Value.class,
        WrapperProtoCodecs.class,
        "INT32",
        "io.github.rawvoid.protovia.json.wkt.WrapperJsonCodecs",
        "INT32",
        "google.protobuf.Int32Value",
        "google/protobuf/wrappers.proto"),
    UINT32_VALUE(
        UInt32Value.class,
        WrapperProtoCodecs.class,
        "UINT32",
        "io.github.rawvoid.protovia.json.wkt.WrapperJsonCodecs",
        "UINT32",
        "google.protobuf.UInt32Value",
        "google/protobuf/wrappers.proto"),
    BOOL_VALUE(
        BoolValue.class,
        WrapperProtoCodecs.class,
        "BOOL",
        "io.github.rawvoid.protovia.json.wkt.WrapperJsonCodecs",
        "BOOL",
        "google.protobuf.BoolValue",
        "google/protobuf/wrappers.proto"),
    STRING_VALUE(
        StringValue.class,
        WrapperProtoCodecs.class,
        "STRING",
        "io.github.rawvoid.protovia.json.wkt.WrapperJsonCodecs",
        "STRING",
        "google.protobuf.StringValue",
        "google/protobuf/wrappers.proto"),
    BYTES_VALUE(
        BytesValue.class,
        WrapperProtoCodecs.class,
        "BYTES",
        "io.github.rawvoid.protovia.json.wkt.WrapperJsonCodecs",
        "BYTES",
        "google.protobuf.BytesValue",
        "google/protobuf/wrappers.proto");

    private static final Map<String, WellKnownType> BY_JAVA_TYPE = Arrays.stream(values())
        .collect(Collectors.toUnmodifiableMap(w -> w.javaType.getCanonicalName(), Function.identity()));

    private final Class<?> javaType;
    private final CodecRef protoCodec;
    private final CodecRef jsonCodec;
    private final String protoFullName;
    private final String importPath;

    WellKnownType(
        Class<?> javaType,
        Class<?> codecOwner,
        String codecMember,
        String jsonCodecOwner,
        String jsonCodecMember,
        String protoFullName,
        String importPath) {
        this.javaType = javaType;
        this.protoCodec = new CodecRef(codecOwner.getName(), codecMember);
        this.jsonCodec = new CodecRef(jsonCodecOwner, jsonCodecMember);
        this.protoFullName = protoFullName;
        this.importPath = importPath;
    }

    public Class<?> javaType() {
        return javaType;
    }

    public CodecRef protoCodec() {
        return protoCodec;
    }

    public CodecRef jsonCodec() {
        return jsonCodec;
    }

    public String protoFullName() {
        return protoFullName;
    }

    public String importPath() {
        return importPath;
    }

    public static WellKnownType byJavaType(String fqcn) {
        return fqcn == null ? null : BY_JAVA_TYPE.get(fqcn);
    }

    public static boolean isWellKnownJavaType(String fqcn) {
        return fqcn != null && BY_JAVA_TYPE.containsKey(fqcn);
    }

    public static boolean isWellKnownFullName(String fullName) {
        return fullName != null && fullName.startsWith("google.protobuf.");
    }
}

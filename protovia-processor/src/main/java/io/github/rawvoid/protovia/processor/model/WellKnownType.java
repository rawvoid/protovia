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
        "java.time.Instant",
        CodecRef.instance("io.github.rawvoid.protovia.wkt.TimestampCodec"),
        "google.protobuf.Timestamp",
        "google/protobuf/timestamp.proto"),
    DURATION(
        "java.time.Duration",
        CodecRef.instance("io.github.rawvoid.protovia.wkt.DurationCodec"),
        "google.protobuf.Duration",
        "google/protobuf/duration.proto"),
    ANY(
        "io.github.rawvoid.protovia.ProtoAny",
        CodecRef.instance("io.github.rawvoid.protovia.wkt.AnyCodec"),
        "google.protobuf.Any",
        "google/protobuf/any.proto"),
    DOUBLE_VALUE(
        "io.github.rawvoid.protovia.wkt.DoubleValue",
        wrapperCodec("DOUBLE"),
        "google.protobuf.DoubleValue",
        Constants.WRAPPERS_PROTO),
    FLOAT_VALUE(
        "io.github.rawvoid.protovia.wkt.FloatValue",
        wrapperCodec("FLOAT"),
        "google.protobuf.FloatValue",
        Constants.WRAPPERS_PROTO),
    INT64_VALUE(
        "io.github.rawvoid.protovia.wkt.Int64Value",
        wrapperCodec("INT64"),
        "google.protobuf.Int64Value",
        Constants.WRAPPERS_PROTO),
    UINT64_VALUE(
        "io.github.rawvoid.protovia.wkt.UInt64Value",
        wrapperCodec("UINT64"),
        "google.protobuf.UInt64Value",
        Constants.WRAPPERS_PROTO),
    INT32_VALUE(
        "io.github.rawvoid.protovia.wkt.Int32Value",
        wrapperCodec("INT32"),
        "google.protobuf.Int32Value",
        Constants.WRAPPERS_PROTO),
    UINT32_VALUE(
        "io.github.rawvoid.protovia.wkt.UInt32Value",
        wrapperCodec("UINT32"),
        "google.protobuf.UInt32Value",
        Constants.WRAPPERS_PROTO),
    BOOL_VALUE(
        "io.github.rawvoid.protovia.wkt.BoolValue",
        wrapperCodec("BOOL"),
        "google.protobuf.BoolValue",
        Constants.WRAPPERS_PROTO),
    STRING_VALUE(
        "io.github.rawvoid.protovia.wkt.StringValue",
        wrapperCodec("STRING"),
        "google.protobuf.StringValue",
        Constants.WRAPPERS_PROTO),
    BYTES_VALUE(
        "io.github.rawvoid.protovia.wkt.BytesValue",
        wrapperCodec("BYTES"),
        "google.protobuf.BytesValue",
        Constants.WRAPPERS_PROTO);

    private static final Map<String, WellKnownType> BY_JAVA_TYPE = Arrays.stream(values())
        .collect(Collectors.toUnmodifiableMap(WellKnownType::javaType, Function.identity()));

    private final String javaType;
    private final CodecRef codec;
    private final String protoFullName;
    private final String importPath;

    WellKnownType(String javaType, CodecRef codec, String protoFullName, String importPath) {
        this.javaType = javaType;
        this.codec = codec;
        this.protoFullName = protoFullName;
        this.importPath = importPath;
    }

    public String javaType() {
        return javaType;
    }

    public CodecRef codec() {
        return codec;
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

    private static CodecRef wrapperCodec(String member) {
        return new CodecRef(Constants.WRAPPER_CODECS, member);
    }

    private static final class Constants {
        static final String WRAPPER_CODECS = "io.github.rawvoid.protovia.wkt.WrapperCodecs";
        static final String WRAPPERS_PROTO = "google/protobuf/wrappers.proto";
    }
}

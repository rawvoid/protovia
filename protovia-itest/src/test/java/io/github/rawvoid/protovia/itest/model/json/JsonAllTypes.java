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

package io.github.rawvoid.protovia.itest.model.json;

import io.github.rawvoid.protovia.ProtoAny;
import io.github.rawvoid.protovia.ProtoType;
import io.github.rawvoid.protovia.annotation.ProtoField;
import io.github.rawvoid.protovia.annotation.ProtoMessage;
import io.github.rawvoid.protovia.itest.model.Address;
import io.github.rawvoid.protovia.itest.model.Status;
import io.github.rawvoid.protovia.json.annotation.JsonField;
import io.github.rawvoid.protovia.wkt.BoolValue;
import io.github.rawvoid.protovia.wkt.BytesValue;
import io.github.rawvoid.protovia.wkt.DoubleValue;
import io.github.rawvoid.protovia.wkt.FloatValue;
import io.github.rawvoid.protovia.wkt.Int32Value;
import io.github.rawvoid.protovia.wkt.Int64Value;
import io.github.rawvoid.protovia.wkt.StringValue;
import io.github.rawvoid.protovia.wkt.UInt32Value;
import io.github.rawvoid.protovia.wkt.UInt64Value;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Full-coverage Proto3 message covering all scalar wire types, explicit optional presence,
 * repeated fields, map key types, custom JSON field naming, and well-known types for
 * bidirectional interop testing against official protobuf {@code JsonFormat}.
 *
 * @author Rawvoid
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@ProtoMessage
public class JsonAllTypes {

    // ---- 15 proto3 scalar types ----

    @ProtoField(number = 1, name = "int32_val", type = ProtoType.INT32)
    private int int32Val;

    @ProtoField(number = 2, name = "uint32_val", type = ProtoType.UINT32)
    private int uint32Val;

    @ProtoField(number = 3, name = "sint32_val", type = ProtoType.SINT32)
    private int sint32Val;

    @ProtoField(number = 4, name = "fixed32_val", type = ProtoType.FIXED32)
    private int fixed32Val;

    @ProtoField(number = 5, name = "sfixed32_val", type = ProtoType.SFIXED32)
    private int sfixed32Val;

    @ProtoField(number = 6, name = "int64_val", type = ProtoType.INT64)
    private long int64Val;

    @ProtoField(number = 7, name = "uint64_val", type = ProtoType.UINT64)
    private long uint64Val;

    @ProtoField(number = 8, name = "sint64_val", type = ProtoType.SINT64)
    private long sint64Val;

    @ProtoField(number = 9, name = "fixed64_val", type = ProtoType.FIXED64)
    private long fixed64Val;

    @ProtoField(number = 10, name = "sfixed64_val", type = ProtoType.SFIXED64)
    private long sfixed64Val;

    @ProtoField(number = 11, name = "float_val", type = ProtoType.FLOAT)
    private float floatVal;

    @ProtoField(number = 12, name = "double_val", type = ProtoType.DOUBLE)
    private double doubleVal;

    @ProtoField(number = 13, name = "bool_val", type = ProtoType.BOOL)
    private boolean boolVal;

    @ProtoField(number = 14, name = "string_val", type = ProtoType.STRING)
    private String stringVal;

    @ProtoField(number = 15, name = "bytes_val", type = ProtoType.BYTES)
    private byte[] bytesVal;

    // ---- Explicit optional fields ----

    @Builder.Default
    @ProtoField(number = 16, name = "opt_int")
    private Optional<Integer> optInt = Optional.empty();

    @Builder.Default
    @ProtoField(number = 17, name = "opt_str")
    private Optional<String> optStr = Optional.empty();

    @ProtoField(number = 18, name = "opt_bool", optional = true)
    private Boolean optBool;

    // ---- Repeated fields ----

    @Builder.Default
    @ProtoField(number = 19, name = "repeated_strings")
    private List<String> repeatedStrings = new ArrayList<>();

    @Builder.Default
    @ProtoField(number = 20, name = "repeated_ints")
    private List<Integer> repeatedInts = new ArrayList<>();

    @Builder.Default
    @ProtoField(number = 21, name = "repeated_addresses")
    private List<Address> repeatedAddresses = new ArrayList<>();

    @Builder.Default
    @ProtoField(number = 22, name = "repeated_statuses")
    private List<Status> repeatedStatuses = new ArrayList<>();

    // ---- Maps ----

    @Builder.Default
    @ProtoField(number = 23, name = "string_int_map")
    private Map<String, Integer> stringIntMap = new LinkedHashMap<>();

    @Builder.Default
    @ProtoField(number = 24, name = "int32_string_map")
    private Map<Integer, String> int32StringMap = new LinkedHashMap<>();

    @Builder.Default
    @ProtoField(number = 25, name = "int64_string_map")
    private Map<Long, String> int64StringMap = new LinkedHashMap<>();

    @Builder.Default
    @ProtoField(number = 26, name = "uint64_string_map", keyType = ProtoType.UINT64)
    private Map<Long, String> uint64StringMap = new LinkedHashMap<>();

    @Builder.Default
    @ProtoField(number = 27, name = "bool_string_map")
    private Map<Boolean, String> boolStringMap = new LinkedHashMap<>();

    // ---- Custom wire + JSON name ----

    @ProtoField(number = 28, name = "custom_wire_name")
    @JsonField(name = "customJsonAlias")
    private String customNameField;

    // ---- Well-known types ----

    @ProtoField(number = 29, name = "timestamp_val")
    private Instant timestampVal;

    @ProtoField(number = 30, name = "duration_val")
    private Duration durationVal;

    @ProtoField(number = 31, name = "double_wrap")
    private DoubleValue doubleWrap;

    @ProtoField(number = 32, name = "float_wrap")
    private FloatValue floatWrap;

    @ProtoField(number = 33, name = "int64_wrap")
    private Int64Value int64Wrap;

    @ProtoField(number = 34, name = "uint64_wrap")
    private UInt64Value uint64Wrap;

    @ProtoField(number = 35, name = "int32_wrap")
    private Int32Value int32Wrap;

    @ProtoField(number = 36, name = "uint32_wrap")
    private UInt32Value uint32Wrap;

    @ProtoField(number = 37, name = "bool_wrap")
    private BoolValue boolWrap;

    @ProtoField(number = 38, name = "string_wrap")
    private StringValue stringWrap;

    @ProtoField(number = 39, name = "bytes_wrap")
    private BytesValue bytesWrap;

    @ProtoField(number = 40, name = "any_val")
    private ProtoAny anyVal;
}

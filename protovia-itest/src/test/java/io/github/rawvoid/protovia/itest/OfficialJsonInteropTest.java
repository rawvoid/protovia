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

package io.github.rawvoid.protovia.itest;

import com.google.protobuf.AnyProto;
import com.google.protobuf.ByteString;
import com.google.protobuf.DescriptorProtos;
import com.google.protobuf.Descriptors;
import com.google.protobuf.DurationProto;
import com.google.protobuf.DynamicMessage;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Message;
import com.google.protobuf.TimestampProto;
import com.google.protobuf.WrappersProto;
import com.google.protobuf.util.JsonFormat;
import io.github.rawvoid.protovia.ProtoAny;
import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.Protovia;
import io.github.rawvoid.protovia.itest.model.Account;
import io.github.rawvoid.protovia.itest.model.Address;
import io.github.rawvoid.protovia.itest.model.Alias;
import io.github.rawvoid.protovia.itest.model.ApiRS;
import io.github.rawvoid.protovia.itest.model.Carrier;
import io.github.rawvoid.protovia.itest.model.Contact;
import io.github.rawvoid.protovia.itest.model.Email;
import io.github.rawvoid.protovia.itest.model.FlatAllFeatures;
import io.github.rawvoid.protovia.itest.model.Home;
import io.github.rawvoid.protovia.itest.model.Status;
import io.github.rawvoid.protovia.itest.model.Target;
import io.github.rawvoid.protovia.itest.model.User;
import io.github.rawvoid.protovia.itest.model.json.JsonAllTypes;
import io.github.rawvoid.protovia.json.JsonCodec;
import io.github.rawvoid.protovia.json.JsonOptions;
import io.github.rawvoid.protovia.json.JsonTypeRegistry;
import io.github.rawvoid.protovia.json.ProtoviaJson;
import io.github.rawvoid.protovia.wkt.BoolValue;
import io.github.rawvoid.protovia.wkt.BytesValue;
import io.github.rawvoid.protovia.wkt.DoubleValue;
import io.github.rawvoid.protovia.wkt.FloatValue;
import io.github.rawvoid.protovia.wkt.Int32Value;
import io.github.rawvoid.protovia.wkt.Int64Value;
import io.github.rawvoid.protovia.wkt.StringValue;
import io.github.rawvoid.protovia.wkt.UInt32Value;
import io.github.rawvoid.protovia.wkt.UInt64Value;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bidirectional Proto3 JSON interoperability tests verifying Protovia JSON codecs against
 * official {@code com.google.protobuf.util.JsonFormat}.
 *
 * @author Rawvoid
 */
class OfficialJsonInteropTest {

    private static Descriptors.Descriptor addressDescriptor;
    private static Descriptors.EnumDescriptor statusDescriptor;
    private static Descriptors.Descriptor userDescriptor;
    private static Descriptors.Descriptor contactDescriptor;
    private static Descriptors.Descriptor aliasDescriptor;
    private static Descriptors.Descriptor apiRsDescriptor;
    private static Descriptors.Descriptor flatAllFeaturesDescriptor;
    private static Descriptors.Descriptor flatEmptyDescriptor;
    private static Descriptors.Descriptor accountDescriptor;
    private static Descriptors.Descriptor carrierDescriptor;
    private static Descriptors.Descriptor jsonAllTypesDescriptor;

    private static JsonTypeRegistry protoviaRegistry;
    private static JsonFormat.TypeRegistry officialRegistry;

    @BeforeAll
    static void setUpDescriptors() throws Exception {
        DescriptorProtos.EnumDescriptorProto status = DescriptorProtos.EnumDescriptorProto.newBuilder()
            .setName("Status")
            .addValue(enumValue("STATUS_UNKNOWN", 0))
            .addValue(enumValue("STATUS_ACTIVE", 1))
            .addValue(enumValue("STATUS_BANNED", 2))
            .build();

        DescriptorProtos.DescriptorProto address = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("Address")
            .addField(field("city", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addField(field("street", 2, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .build();

        DescriptorProtos.DescriptorProto.Builder user = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("User")
            .addField(field("name", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addField(field("age", 2, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32))
            .addField(field("score", 3, DescriptorProtos.FieldDescriptorProto.Type.TYPE_SINT64))
            .addField(repeated("tags", 4, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addField(field("address", 5, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".io.github.rawvoid.protovia.itest.model.Address"))
            .addField(mapField("scores", 6, ".io.github.rawvoid.protovia.itest.model.User.ScoresEntry"))
            .addField(field("status", 7, DescriptorProtos.FieldDescriptorProto.Type.TYPE_ENUM)
                .setTypeName(".io.github.rawvoid.protovia.itest.model.Status"))
            .addField(field("level", 8, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32)
                .setProto3Optional(true))
            .addField(repeated("ranks", 9, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32))
            .addField(repeated("unpacked", 10, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32)
                .setOptions(DescriptorProtos.FieldOptions.newBuilder().setPacked(false)))
            .addField(field("payload", 11, DescriptorProtos.FieldDescriptorProto.Type.TYPE_BYTES))
            .addNestedType(mapEntry(
                "ScoresEntry",
                DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING,
                DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32));

        DescriptorProtos.DescriptorProto contact = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("Contact")
            .addField(field("name", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addOneofDecl(DescriptorProtos.OneofDescriptorProto.newBuilder().setName("target"))
            .addField(field("email", 10, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING)
                .setOneofIndex(0))
            .addField(field("address", 11, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".io.github.rawvoid.protovia.itest.model.Address")
                .setOneofIndex(0))
            .build();

        DescriptorProtos.DescriptorProto alias = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("Alias")
            .addOneofDecl(DescriptorProtos.OneofDescriptorProto.newBuilder().setName("target"))
            .addField(field("email", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING)
                .setOneofIndex(0))
            .addField(field("address", 2, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".io.github.rawvoid.protovia.itest.model.Address")
                .setOneofIndex(0))
            .build();

        DescriptorProtos.DescriptorProto apiRs = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("ApiRS")
            .addField(field("success", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_BOOL))
            .addOneofDecl(DescriptorProtos.OneofDescriptorProto.newBuilder().setName("data"))
            .addField(field("email", 10, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING)
                .setOneofIndex(0))
            .addField(field("address", 11, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".io.github.rawvoid.protovia.itest.model.Address")
                .setOneofIndex(0))
            .build();

        DescriptorProtos.DescriptorProto flatAllFeatures = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("FlatAllFeatures")
            .addNestedType(DescriptorProtos.DescriptorProto.newBuilder().setName("Empty"))
            .addField(field("id", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32))
            .addField(field("name", 2, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addField(field("data", 3, DescriptorProtos.FieldDescriptorProto.Type.TYPE_BYTES))
            .addField(field("status", 4, DescriptorProtos.FieldDescriptorProto.Type.TYPE_ENUM)
                .setTypeName(".io.github.rawvoid.protovia.itest.model.Status"))
            .addField(repeated("tags", 5, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addField(repeated("unpackedNums", 6, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32)
                .setOptions(DescriptorProtos.FieldOptions.newBuilder().setPacked(false)))
            .addOneofDecl(DescriptorProtos.OneofDescriptorProto.newBuilder().setName("choice"))
            .addField(field("text", 7, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING)
                .setOneofIndex(0))
            .addField(field("empty", 8, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".io.github.rawvoid.protovia.itest.model.FlatAllFeatures.Empty")
                .setOneofIndex(0))
            .build();

        DescriptorProtos.DescriptorProto account = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("Account")
            .addField(field("id", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT64))
            .addField(field("created_at", 2, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT64))
            .addField(field("name", 16, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .build();

        Descriptors.FileDescriptor modelFd = Descriptors.FileDescriptor.buildFrom(
            DescriptorProtos.FileDescriptorProto.newBuilder()
                .setName("itest_models.proto")
                .setSyntax("proto3")
                .setPackage("io.github.rawvoid.protovia.itest.model")
                .addEnumType(status)
                .addMessageType(address)
                .addMessageType(user)
                .addMessageType(contact)
                .addMessageType(alias)
                .addMessageType(apiRs)
                .addMessageType(flatAllFeatures)
                .addMessageType(account)
                .build(),
            new Descriptors.FileDescriptor[0]);

        addressDescriptor = modelFd.findMessageTypeByName("Address");
        statusDescriptor = modelFd.findEnumTypeByName("Status");
        userDescriptor = modelFd.findMessageTypeByName("User");
        contactDescriptor = modelFd.findMessageTypeByName("Contact");
        aliasDescriptor = modelFd.findMessageTypeByName("Alias");
        apiRsDescriptor = modelFd.findMessageTypeByName("ApiRS");
        flatAllFeaturesDescriptor = modelFd.findMessageTypeByName("FlatAllFeatures");
        flatEmptyDescriptor = flatAllFeaturesDescriptor.findNestedTypeByName("Empty");
        accountDescriptor = modelFd.findMessageTypeByName("Account");

        DescriptorProtos.DescriptorProto carrier = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("Carrier")
            .addField(field("name", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addField(field("extra", 2, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".google.protobuf.Any"))
            .addField(field("count", 3, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".google.protobuf.Int32Value"))
            .build();

        Descriptors.FileDescriptor carrierFd = Descriptors.FileDescriptor.buildFrom(
            DescriptorProtos.FileDescriptorProto.newBuilder()
                .setName("carrier.proto")
                .setSyntax("proto3")
                .setPackage("example.v1")
                .addDependency(AnyProto.getDescriptor().getName())
                .addDependency(WrappersProto.getDescriptor().getName())
                .addMessageType(carrier)
                .build(),
            new Descriptors.FileDescriptor[]{
                AnyProto.getDescriptor(),
                WrappersProto.getDescriptor()
            });
        carrierDescriptor = carrierFd.findMessageTypeByName("Carrier");

        String allTypesPrefix = ".io.github.rawvoid.protovia.itest.model.json.JsonAllTypes.";
        DescriptorProtos.DescriptorProto jsonAllTypes = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("JsonAllTypes")
            .addField(field("int32_val", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32))
            .addField(field("uint32_val", 2, DescriptorProtos.FieldDescriptorProto.Type.TYPE_UINT32))
            .addField(field("sint32_val", 3, DescriptorProtos.FieldDescriptorProto.Type.TYPE_SINT32))
            .addField(field("fixed32_val", 4, DescriptorProtos.FieldDescriptorProto.Type.TYPE_FIXED32))
            .addField(field("sfixed32_val", 5, DescriptorProtos.FieldDescriptorProto.Type.TYPE_SFIXED32))
            .addField(field("int64_val", 6, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT64))
            .addField(field("uint64_val", 7, DescriptorProtos.FieldDescriptorProto.Type.TYPE_UINT64))
            .addField(field("sint64_val", 8, DescriptorProtos.FieldDescriptorProto.Type.TYPE_SINT64))
            .addField(field("fixed64_val", 9, DescriptorProtos.FieldDescriptorProto.Type.TYPE_FIXED64))
            .addField(field("sfixed64_val", 10, DescriptorProtos.FieldDescriptorProto.Type.TYPE_SFIXED64))
            .addField(field("float_val", 11, DescriptorProtos.FieldDescriptorProto.Type.TYPE_FLOAT))
            .addField(field("double_val", 12, DescriptorProtos.FieldDescriptorProto.Type.TYPE_DOUBLE))
            .addField(field("bool_val", 13, DescriptorProtos.FieldDescriptorProto.Type.TYPE_BOOL))
            .addField(field("string_val", 14, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addField(field("bytes_val", 15, DescriptorProtos.FieldDescriptorProto.Type.TYPE_BYTES))
            .addField(field("opt_int", 16, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32)
                .setProto3Optional(true))
            .addField(field("opt_str", 17, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING)
                .setProto3Optional(true))
            .addField(field("opt_bool", 18, DescriptorProtos.FieldDescriptorProto.Type.TYPE_BOOL)
                .setProto3Optional(true))
            .addField(repeated("repeated_strings", 19, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addField(repeated("repeated_ints", 20, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32))
            .addField(repeated("repeated_addresses", 21, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".io.github.rawvoid.protovia.itest.model.Address"))
            .addField(repeated("repeated_statuses", 22, DescriptorProtos.FieldDescriptorProto.Type.TYPE_ENUM)
                .setTypeName(".io.github.rawvoid.protovia.itest.model.Status"))
            .addField(mapField("string_int_map", 23, allTypesPrefix + "StringIntMapEntry"))
            .addField(mapField("int32_string_map", 24, allTypesPrefix + "Int32StringMapEntry"))
            .addField(mapField("int64_string_map", 25, allTypesPrefix + "Int64StringMapEntry"))
            .addField(mapField("uint64_string_map", 26, allTypesPrefix + "Uint64StringMapEntry"))
            .addField(mapField("bool_string_map", 27, allTypesPrefix + "BoolStringMapEntry"))
            .addField(field("custom_wire_name", 28, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING)
                .setJsonName("customJsonAlias"))
            .addField(field("timestamp_val", 29, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".google.protobuf.Timestamp"))
            .addField(field("duration_val", 30, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".google.protobuf.Duration"))
            .addField(field("double_wrap", 31, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".google.protobuf.DoubleValue"))
            .addField(field("float_wrap", 32, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".google.protobuf.FloatValue"))
            .addField(field("int64_wrap", 33, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".google.protobuf.Int64Value"))
            .addField(field("uint64_wrap", 34, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".google.protobuf.UInt64Value"))
            .addField(field("int32_wrap", 35, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".google.protobuf.Int32Value"))
            .addField(field("uint32_wrap", 36, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".google.protobuf.UInt32Value"))
            .addField(field("bool_wrap", 37, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".google.protobuf.BoolValue"))
            .addField(field("string_wrap", 38, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".google.protobuf.StringValue"))
            .addField(field("bytes_wrap", 39, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".google.protobuf.BytesValue"))
            .addField(field("any_val", 40, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".google.protobuf.Any"))
            .addNestedType(mapEntry(
                "StringIntMapEntry",
                DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING,
                DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32))
            .addNestedType(mapEntry(
                "Int32StringMapEntry",
                DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32,
                DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addNestedType(mapEntry(
                "Int64StringMapEntry",
                DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT64,
                DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addNestedType(mapEntry(
                "Uint64StringMapEntry",
                DescriptorProtos.FieldDescriptorProto.Type.TYPE_UINT64,
                DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addNestedType(mapEntry(
                "BoolStringMapEntry",
                DescriptorProtos.FieldDescriptorProto.Type.TYPE_BOOL,
                DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .build();

        Descriptors.FileDescriptor jsonAllTypesFd = Descriptors.FileDescriptor.buildFrom(
            DescriptorProtos.FileDescriptorProto.newBuilder()
                .setName("json_all_types.proto")
                .setSyntax("proto3")
                .setPackage("io.github.rawvoid.protovia.itest.model.json")
                .addDependency(modelFd.getName())
                .addDependency(TimestampProto.getDescriptor().getName())
                .addDependency(DurationProto.getDescriptor().getName())
                .addDependency(WrappersProto.getDescriptor().getName())
                .addDependency(AnyProto.getDescriptor().getName())
                .addMessageType(jsonAllTypes)
                .build(),
            new Descriptors.FileDescriptor[]{
                modelFd,
                TimestampProto.getDescriptor(),
                DurationProto.getDescriptor(),
                WrappersProto.getDescriptor(),
                AnyProto.getDescriptor()
            });
        jsonAllTypesDescriptor = jsonAllTypesFd.findMessageTypeByName("JsonAllTypes");

        protoviaRegistry = JsonTypeRegistry.builder()
            .add(User.class)
            .add(Carrier.class)
            .build();

        officialRegistry = JsonFormat.TypeRegistry.newBuilder()
            .add(userDescriptor)
            .add(carrierDescriptor)
            .add(com.google.protobuf.Timestamp.getDescriptor())
            .add(com.google.protobuf.Duration.getDescriptor())
            .add(WrappersProto.getDescriptor().getMessageTypes())
            .add(com.google.protobuf.Any.getDescriptor())
            .build();
    }

    // =========================================================================
    // 1. User bidirectional interop
    // =========================================================================

    @Test
    void userBidirectionalInterop() throws Exception {
        User user = sampleUser();
        DynamicMessage officialUser = buildOfficialUser(user);

        // Protovia -> JsonFormat
        String protoviaJson = ProtoviaJson.toJson(user);
        String officialCompact = JsonFormat.printer()
            .omittingInsignificantWhitespace()
            .print(officialUser);
        assertEquals(officialCompact, protoviaJson);

        DynamicMessage.Builder parsedBuilder = DynamicMessage.newBuilder(userDescriptor);
        JsonFormat.parser().merge(protoviaJson, parsedBuilder);
        DynamicMessage parsed = parsedBuilder.build();

        assertEquals("Ada", parsed.getField(userDescriptor.findFieldByName("name")));
        assertEquals(36, parsed.getField(userDescriptor.findFieldByName("age")));
        assertEquals(-7L, parsed.getField(userDescriptor.findFieldByName("score")));
        assertEquals(List.of("dev", "java"), parsed.getField(userDescriptor.findFieldByName("tags")));
        Message parsedAddr = (Message) parsed.getField(userDescriptor.findFieldByName("address"));
        assertEquals("Paris", parsedAddr.getField(addressDescriptor.findFieldByName("city")));
        assertEquals("Rue", parsedAddr.getField(addressDescriptor.findFieldByName("street")));
        assertEquals(Map.of("math", 99), readDynamicMap(parsed, "scores"));
        Descriptors.EnumValueDescriptor parsedStatus =
            (Descriptors.EnumValueDescriptor) parsed.getField(userDescriptor.findFieldByName("status"));
        assertEquals("STATUS_ACTIVE", parsedStatus.getName());
        assertEquals(1, parsedStatus.getNumber());
        assertTrue(parsed.hasField(userDescriptor.findFieldByName("level")));
        assertEquals(0, parsed.getField(userDescriptor.findFieldByName("level")));
        assertEquals(List.of(1, 2, 3), parsed.getField(userDescriptor.findFieldByName("ranks")));
        assertEquals(List.of(8, 9), parsed.getField(userDescriptor.findFieldByName("unpacked")));
        assertEquals(ByteString.copyFrom(new byte[]{1, 2, 3}),
            parsed.getField(userDescriptor.findFieldByName("payload")));
        assertArrayEquals(Protovia.toBytes(user), parsed.toByteArray());

        // JsonFormat -> Protovia
        String officialPrettyJson = JsonFormat.printer().print(officialUser);
        User decoded = ProtoviaJson.fromJson(officialPrettyJson, User.class);
        assertEquals(user, decoded);
        assertArrayEquals(user.getPayload(), decoded.getPayload());
    }

    @Test
    void emptyUserRoundTrip() throws Exception {
        User empty = new User();
        String protoviaJson = ProtoviaJson.toJson(empty);
        assertEquals("{}", protoviaJson);

        DynamicMessage.Builder parsedBuilder = DynamicMessage.newBuilder(userDescriptor);
        JsonFormat.parser().merge(protoviaJson, parsedBuilder);
        assertTrue(parsedBuilder.build().getAllFields().isEmpty());

        String officialEmpty = JsonFormat.printer()
            .omittingInsignificantWhitespace()
            .print(DynamicMessage.newBuilder(userDescriptor).build());
        assertEquals("{}", officialEmpty);

        User decoded = ProtoviaJson.fromJson(officialEmpty, User.class);
        assertNull(decoded.getName());
        assertEquals(0, decoded.getAge());
        assertEquals(0L, decoded.getScore());
        assertTrue(decoded.getTags().isEmpty());
        assertNull(decoded.getAddress());
        assertTrue(decoded.getScores().isEmpty());
        assertNull(decoded.getStatus());
        assertNull(decoded.getLevel());
        assertTrue(decoded.getRanks().isEmpty());
        assertTrue(decoded.getUnpacked().isEmpty());
        assertNull(decoded.getPayload());
    }

    // =========================================================================
    // 2. JsonAllTypes full-type bidirectional interop
    // =========================================================================

    @Test
    void jsonAllTypesFullBidirectionalInterop() throws Exception {
        Instant ts = Instant.parse("2020-01-02T03:04:05.006Z");
        Duration dur = Duration.ofSeconds(-1, 500_000_000); // -0.500s
        User packedUser = sampleUser();

        Map<String, Integer> strMap = new LinkedHashMap<>();
        strMap.put("alpha", 1);
        strMap.put("beta", -2);

        Map<Integer, String> int32Map = new LinkedHashMap<>();
        int32Map.put(Integer.MIN_VALUE, "min32");
        int32Map.put(0, "zero32");
        int32Map.put(Integer.MAX_VALUE, "max32");

        Map<Long, String> int64Map = new LinkedHashMap<>();
        int64Map.put(Long.MIN_VALUE, "min64");
        int64Map.put(0L, "zero64");
        int64Map.put(Long.MAX_VALUE, "max64");

        Map<Long, String> uint64Map = new LinkedHashMap<>();
        uint64Map.put(0L, "u0");
        uint64Map.put(42L, "u42");
        uint64Map.put(-1L, "umax");

        Map<Boolean, String> boolMap = new LinkedHashMap<>();
        boolMap.put(Boolean.FALSE, "no");
        boolMap.put(Boolean.TRUE, "yes");

        JsonAllTypes sent = JsonAllTypes.builder()
            .int32Val(Integer.MIN_VALUE)
            .uint32Val(-1)
            .sint32Val(Integer.MAX_VALUE)
            .fixed32Val(-1)
            .sfixed32Val(Integer.MIN_VALUE)
            .int64Val(Long.MIN_VALUE)
            .uint64Val(-1L)
            .sint64Val(Long.MAX_VALUE)
            .fixed64Val(-1L)
            .sfixed64Val(Long.MIN_VALUE)
            .floatVal(3.25f)
            .doubleVal(-123456.7890123)
            .boolVal(true)
            .stringVal("Hello 世界 🌍 \"\\/\n\t")
            .bytesVal(new byte[]{0, 1, 2, (byte) 0xFF, (byte) 0x80, 0x7F})
            .optInt(Optional.of(0))
            .optStr(Optional.of(""))
            .optBool(Boolean.FALSE)
            .repeatedStrings(List.of("a", "", "中文"))
            .repeatedInts(List.of(Integer.MIN_VALUE, 0, Integer.MAX_VALUE))
            .repeatedAddresses(List.of(new Address("Tokyo", "Ginza"), new Address("Paris", "Rue")))
            .repeatedStatuses(List.of(Status.UNKNOWN, Status.ACTIVE, Status.BANNED))
            .stringIntMap(strMap)
            .int32StringMap(int32Map)
            .int64StringMap(int64Map)
            .uint64StringMap(uint64Map)
            .boolStringMap(boolMap)
            .customNameField("aliased-value")
            .timestampVal(ts)
            .durationVal(dur)
            .doubleWrap(new DoubleValue(2.5))
            .floatWrap(new FloatValue(-1.25f))
            .int64Wrap(new Int64Value(Long.MIN_VALUE))
            .uint64Wrap(new UInt64Value(-1L))
            .int32Wrap(new Int32Value(-42))
            .uint32Wrap(new UInt32Value(-1))
            .boolWrap(new BoolValue(true))
            .stringWrap(new StringValue("wrapped"))
            .bytesWrap(new BytesValue(new byte[]{9, 8, 7}))
            .anyVal(Protovia.pack(packedUser))
            .build();

        JsonCodec<JsonAllTypes> codec = ProtoviaJson.codec(JsonAllTypes.class)
            .withOptions(JsonOptions.builder().typeRegistry(protoviaRegistry).build());

        // Protovia -> JsonFormat
        String protoviaJson = codec.toJson(sent);
        assertTrue(protoviaJson.contains("\"uint32Val\":4294967295"));
        assertTrue(protoviaJson.contains("\"fixed32Val\":4294967295"));
        assertTrue(protoviaJson.contains("\"int64Val\":\"-9223372036854775808\""));
        assertTrue(protoviaJson.contains("\"uint64Val\":\"18446744073709551615\""));
        assertTrue(protoviaJson.contains("\"sint64Val\":\"9223372036854775807\""));
        assertTrue(protoviaJson.contains("\"fixed64Val\":\"18446744073709551615\""));
        assertTrue(protoviaJson.contains("\"18446744073709551615\":\"umax\""));
        assertTrue(protoviaJson.contains("\"customJsonAlias\":\"aliased-value\""));
        assertTrue(protoviaJson.contains("\"optInt\":0"));
        assertTrue(protoviaJson.contains("\"optStr\":\"\""));
        assertTrue(protoviaJson.contains("\"optBool\":false"));
        assertTrue(protoviaJson.contains("\"timestampVal\":\"2020-01-02T03:04:05.006Z\""));
        assertTrue(protoviaJson.contains("\"durationVal\":\"-0.500s\""));

        DynamicMessage.Builder parsedBuilder = DynamicMessage.newBuilder(jsonAllTypesDescriptor);
        JsonFormat.parser().usingTypeRegistry(officialRegistry).merge(protoviaJson, parsedBuilder);
        DynamicMessage parsed = parsedBuilder.build();

        assertEquals(Integer.MIN_VALUE, parsed.getField(jsonAllTypesDescriptor.findFieldByName("int32_val")));
        assertEquals(-1, parsed.getField(jsonAllTypesDescriptor.findFieldByName("uint32_val")));
        assertEquals(Long.MIN_VALUE, parsed.getField(jsonAllTypesDescriptor.findFieldByName("int64_val")));
        assertEquals(-1L, parsed.getField(jsonAllTypesDescriptor.findFieldByName("uint64_val")));
        assertEquals(Long.MAX_VALUE, parsed.getField(jsonAllTypesDescriptor.findFieldByName("sint64_val")));
        assertEquals(ByteString.copyFrom(sent.getBytesVal()),
            parsed.getField(jsonAllTypesDescriptor.findFieldByName("bytes_val")));
        assertTrue(parsed.hasField(jsonAllTypesDescriptor.findFieldByName("opt_int")));
        assertEquals(0, parsed.getField(jsonAllTypesDescriptor.findFieldByName("opt_int")));
        assertTrue(parsed.hasField(jsonAllTypesDescriptor.findFieldByName("opt_str")));
        assertEquals("", parsed.getField(jsonAllTypesDescriptor.findFieldByName("opt_str")));
        assertTrue(parsed.hasField(jsonAllTypesDescriptor.findFieldByName("opt_bool")));
        assertEquals(Boolean.FALSE, parsed.getField(jsonAllTypesDescriptor.findFieldByName("opt_bool")));
        assertEquals(strMap, readDynamicMap(parsed, "string_int_map"));
        assertEquals(int32Map, readDynamicMap(parsed, "int32_string_map"));
        assertEquals(int64Map, readDynamicMap(parsed, "int64_string_map"));
        assertEquals(uint64Map, readDynamicMap(parsed, "uint64_string_map"));
        assertEquals(boolMap, readDynamicMap(parsed, "bool_string_map"));
        assertEquals("aliased-value", parsed.getField(jsonAllTypesDescriptor.findFieldByName("custom_wire_name")));

        com.google.protobuf.Timestamp parsedTs = com.google.protobuf.Timestamp.parseFrom(
            ((Message) parsed.getField(jsonAllTypesDescriptor.findFieldByName("timestamp_val"))).toByteArray());
        assertEquals(toProtoTimestamp(ts), parsedTs);

        com.google.protobuf.Duration parsedDur = com.google.protobuf.Duration.parseFrom(
            ((Message) parsed.getField(jsonAllTypesDescriptor.findFieldByName("duration_val"))).toByteArray());
        assertEquals(toProtoDuration(dur), parsedDur);

        com.google.protobuf.Any parsedAny = com.google.protobuf.Any.parseFrom(
            ((Message) parsed.getField(jsonAllTypesDescriptor.findFieldByName("any_val"))).toByteArray());
        assertEquals("type.googleapis.com/io.github.rawvoid.protovia.itest.model.User", parsedAny.getTypeUrl());
        DynamicMessage unpackedUser = DynamicMessage.parseFrom(userDescriptor, parsedAny.getValue());
        assertEquals("Ada", unpackedUser.getField(userDescriptor.findFieldByName("name")));

        // Wire round-trip from JsonFormat-parsed DynamicMessage back into Protovia
        JsonAllTypes fromOfficialWire = Protovia.fromBytes(parsed.toByteArray(), JsonAllTypes.class);
        assertEquals(sent, fromOfficialWire);
        assertEquals(packedUser, Protovia.unpack(fromOfficialWire.getAnyVal(), User.class));

        // JsonFormat -> Protovia (build DynamicMessage independently and print via official JsonFormat)
        DynamicMessage official = buildOfficialAllTypes(sent);
        String officialJson = JsonFormat.printer()
            .usingTypeRegistry(officialRegistry)
            .print(official);
        JsonAllTypes decoded = codec.fromJson(officialJson);
        assertEquals(sent, decoded);
        assertArrayEquals(sent.getBytesVal(), decoded.getBytesVal());
        assertEquals(packedUser, Protovia.unpack(decoded.getAnyVal(), User.class));
    }

    @Test
    void jsonAllTypesFloatAndDoubleNonFiniteBidirectional() throws Exception {
        float[] specialFloats = {Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY};
        double[] specialDoubles = {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};
        String[] expectedTokens = {"\"NaN\"", "\"Infinity\"", "\"-Infinity\""};

        for (int i = 0; i < expectedTokens.length; i++) {
            float f = specialFloats[i];
            double d = specialDoubles[i];
            String token = expectedTokens[i];

            JsonAllTypes sent = JsonAllTypes.builder()
                .floatVal(f)
                .doubleVal(d)
                .floatWrap(new FloatValue(f))
                .doubleWrap(new DoubleValue(d))
                .build();

            String protoviaJson = ProtoviaJson.toJson(sent);
            assertTrue(protoviaJson.contains("\"floatVal\":" + token), protoviaJson);
            assertTrue(protoviaJson.contains("\"doubleVal\":" + token), protoviaJson);
            assertTrue(protoviaJson.contains("\"floatWrap\":" + token), protoviaJson);
            assertTrue(protoviaJson.contains("\"doubleWrap\":" + token), protoviaJson);

            DynamicMessage.Builder parsedBuilder = DynamicMessage.newBuilder(jsonAllTypesDescriptor);
            JsonFormat.parser().merge(protoviaJson, parsedBuilder);
            DynamicMessage parsed = parsedBuilder.build();
            float parsedF = (Float) parsed.getField(jsonAllTypesDescriptor.findFieldByName("float_val"));
            double parsedD = (Double) parsed.getField(jsonAllTypesDescriptor.findFieldByName("double_val"));
            assertEquals(Float.floatToIntBits(f), Float.floatToIntBits(parsedF));
            assertEquals(Double.doubleToLongBits(d), Double.doubleToLongBits(parsedD));

            com.google.protobuf.FloatValue parsedWrapF = com.google.protobuf.FloatValue.parseFrom(
                ((Message) parsed.getField(jsonAllTypesDescriptor.findFieldByName("float_wrap"))).toByteArray());
            com.google.protobuf.DoubleValue parsedWrapD = com.google.protobuf.DoubleValue.parseFrom(
                ((Message) parsed.getField(jsonAllTypesDescriptor.findFieldByName("double_wrap"))).toByteArray());
            assertEquals(Float.floatToIntBits(f), Float.floatToIntBits(parsedWrapF.getValue()));
            assertEquals(Double.doubleToLongBits(d), Double.doubleToLongBits(parsedWrapD.getValue()));

            DynamicMessage official = DynamicMessage.newBuilder(jsonAllTypesDescriptor)
                .setField(jsonAllTypesDescriptor.findFieldByName("float_val"), f)
                .setField(jsonAllTypesDescriptor.findFieldByName("double_val"), d)
                .setField(jsonAllTypesDescriptor.findFieldByName("float_wrap"),
                    com.google.protobuf.FloatValue.of(f))
                .setField(jsonAllTypesDescriptor.findFieldByName("double_wrap"),
                    com.google.protobuf.DoubleValue.of(d))
                .build();
            String officialJson = JsonFormat.printer()
                .omittingInsignificantWhitespace()
                .print(official);
            assertEquals(officialJson, protoviaJson);

            JsonAllTypes decoded = ProtoviaJson.fromJson(officialJson, JsonAllTypes.class);
            assertEquals(Float.floatToIntBits(f), Float.floatToIntBits(decoded.getFloatVal()));
            assertEquals(Double.doubleToLongBits(d), Double.doubleToLongBits(decoded.getDoubleVal()));
            assertNotNull(decoded.getFloatWrap());
            assertNotNull(decoded.getDoubleWrap());
            assertEquals(Float.floatToIntBits(f), Float.floatToIntBits(decoded.getFloatWrap().value()));
            assertEquals(Double.doubleToLongBits(d), Double.doubleToLongBits(decoded.getDoubleWrap().value()));
        }
    }

    @Test
    void jsonAllTypesWrappersDefaultZeroVsNullAndOptionalPresenceBidirectional() throws Exception {
        // Present zero/empty defaults on all 9 wrappers and all 3 optional fields
        JsonAllTypes presentDefaults = JsonAllTypes.builder()
            .optInt(Optional.of(0))
            .optStr(Optional.of(""))
            .optBool(Boolean.FALSE)
            .doubleWrap(new DoubleValue(0.0))
            .floatWrap(new FloatValue(0.0f))
            .int64Wrap(new Int64Value(0L))
            .uint64Wrap(new UInt64Value(0L))
            .int32Wrap(new Int32Value(0))
            .uint32Wrap(new UInt32Value(0))
            .boolWrap(new BoolValue(false))
            .stringWrap(new StringValue(""))
            .bytesWrap(new BytesValue(new byte[0]))
            .build();

        DynamicMessage officialPresent = DynamicMessage.newBuilder(jsonAllTypesDescriptor)
            .setField(jsonAllTypesDescriptor.findFieldByName("opt_int"), 0)
            .setField(jsonAllTypesDescriptor.findFieldByName("opt_str"), "")
            .setField(jsonAllTypesDescriptor.findFieldByName("opt_bool"), false)
            .setField(jsonAllTypesDescriptor.findFieldByName("double_wrap"), com.google.protobuf.DoubleValue.of(0.0))
            .setField(jsonAllTypesDescriptor.findFieldByName("float_wrap"), com.google.protobuf.FloatValue.of(0.0f))
            .setField(jsonAllTypesDescriptor.findFieldByName("int64_wrap"), com.google.protobuf.Int64Value.of(0L))
            .setField(jsonAllTypesDescriptor.findFieldByName("uint64_wrap"), com.google.protobuf.UInt64Value.of(0L))
            .setField(jsonAllTypesDescriptor.findFieldByName("int32_wrap"), com.google.protobuf.Int32Value.of(0))
            .setField(jsonAllTypesDescriptor.findFieldByName("uint32_wrap"), com.google.protobuf.UInt32Value.of(0))
            .setField(jsonAllTypesDescriptor.findFieldByName("bool_wrap"), com.google.protobuf.BoolValue.of(false))
            .setField(jsonAllTypesDescriptor.findFieldByName("string_wrap"), com.google.protobuf.StringValue.of(""))
            .setField(jsonAllTypesDescriptor.findFieldByName("bytes_wrap"),
                com.google.protobuf.BytesValue.of(ByteString.EMPTY))
            .build();

        String protoviaJson = ProtoviaJson.toJson(presentDefaults);
        String officialJson = JsonFormat.printer()
            .omittingInsignificantWhitespace()
            .print(officialPresent);
        assertEquals(officialJson, protoviaJson);

        DynamicMessage.Builder parsedBuilder = DynamicMessage.newBuilder(jsonAllTypesDescriptor);
        JsonFormat.parser().merge(protoviaJson, parsedBuilder);
        DynamicMessage parsed = parsedBuilder.build();
        for (String name : List.of(
            "opt_int", "opt_str", "opt_bool",
            "double_wrap", "float_wrap", "int64_wrap", "uint64_wrap",
            "int32_wrap", "uint32_wrap", "bool_wrap", "string_wrap", "bytes_wrap")) {
            assertTrue(parsed.hasField(jsonAllTypesDescriptor.findFieldByName(name)),
                "Expected field present in DynamicMessage: " + name);
        }

        JsonAllTypes decodedPresent = ProtoviaJson.fromJson(officialJson, JsonAllTypes.class);
        assertEquals(Optional.of(0), decodedPresent.getOptInt());
        assertEquals(Optional.of(""), decodedPresent.getOptStr());
        assertEquals(Boolean.FALSE, decodedPresent.getOptBool());
        assertEquals(new DoubleValue(0.0), decodedPresent.getDoubleWrap());
        assertEquals(new FloatValue(0.0f), decodedPresent.getFloatWrap());
        assertEquals(new Int64Value(0L), decodedPresent.getInt64Wrap());
        assertEquals(new UInt64Value(0L), decodedPresent.getUint64Wrap());
        assertEquals(new Int32Value(0), decodedPresent.getInt32Wrap());
        assertEquals(new UInt32Value(0), decodedPresent.getUint32Wrap());
        assertEquals(new BoolValue(false), decodedPresent.getBoolWrap());
        assertEquals(new StringValue(""), decodedPresent.getStringWrap());
        assertEquals(new BytesValue(new byte[0]), decodedPresent.getBytesWrap());

        // Absent (null / Optional.empty)
        JsonAllTypes absent = new JsonAllTypes();
        assertEquals("{}", ProtoviaJson.toJson(absent));
        JsonAllTypes decodedAbsent = ProtoviaJson.fromJson("{}", JsonAllTypes.class);
        assertEquals(Optional.empty(), decodedAbsent.getOptInt());
        assertEquals(Optional.empty(), decodedAbsent.getOptStr());
        assertNull(decodedAbsent.getOptBool());
        assertNull(decodedAbsent.getDoubleWrap());
        assertNull(decodedAbsent.getFloatWrap());
        assertNull(decodedAbsent.getInt64Wrap());
        assertNull(decodedAbsent.getUint64Wrap());
        assertNull(decodedAbsent.getInt32Wrap());
        assertNull(decodedAbsent.getUint32Wrap());
        assertNull(decodedAbsent.getBoolWrap());
        assertNull(decodedAbsent.getStringWrap());
        assertNull(decodedAbsent.getBytesWrap());
    }

    @Test
    void jsonAllTypesTimestampAndDurationEdgeCasesBidirectional() throws Exception {
        List<Instant> timestamps = List.of(
            Instant.EPOCH,
            Instant.ofEpochSecond(-1, 500_000_000),
            Instant.ofEpochSecond(-86_400, 123_456_789),
            Instant.parse("2020-01-02T03:04:05.006Z"),
            Instant.parse("2020-01-02T03:04:05.000123Z"),
            Instant.parse("2020-01-02T03:04:05.123456789Z")
        );
        List<Duration> durations = List.of(
            Duration.ZERO,
            Duration.ofSeconds(123),
            Duration.ofNanos(6_000_000),
            Duration.ofNanos(123_456_789),
            Duration.ofSeconds(-1, 500_000_000),
            Duration.ofSeconds(-10, -250_000)
        );

        for (int i = 0; i < timestamps.size(); i++) {
            Instant ts = timestamps.get(i);
            Duration dur = durations.get(i);
            JsonAllTypes sent = JsonAllTypes.builder()
                .timestampVal(ts)
                .durationVal(dur)
                .build();

            DynamicMessage official = DynamicMessage.newBuilder(jsonAllTypesDescriptor)
                .setField(jsonAllTypesDescriptor.findFieldByName("timestamp_val"), toProtoTimestamp(ts))
                .setField(jsonAllTypesDescriptor.findFieldByName("duration_val"), toProtoDuration(dur))
                .build();

            String protoviaJson = ProtoviaJson.toJson(sent);
            String officialJson = JsonFormat.printer()
                .omittingInsignificantWhitespace()
                .print(official);
            assertEquals(officialJson, protoviaJson);

            DynamicMessage.Builder parsedBuilder = DynamicMessage.newBuilder(jsonAllTypesDescriptor);
            JsonFormat.parser().merge(protoviaJson, parsedBuilder);
            DynamicMessage parsed = parsedBuilder.build();
            assertEquals(toProtoTimestamp(ts), com.google.protobuf.Timestamp.parseFrom(
                ((Message) parsed.getField(jsonAllTypesDescriptor.findFieldByName("timestamp_val"))).toByteArray()));
            assertEquals(toProtoDuration(dur), com.google.protobuf.Duration.parseFrom(
                ((Message) parsed.getField(jsonAllTypesDescriptor.findFieldByName("duration_val"))).toByteArray()));

            JsonAllTypes decoded = ProtoviaJson.fromJson(officialJson, JsonAllTypes.class);
            assertEquals(ts, decoded.getTimestampVal());
            assertEquals(dur, decoded.getDurationVal());
        }

        // Non-UTC RFC 3339 offset parsed identically by both
        String withOffset = "{\"timestampVal\":\"2020-01-02T05:04:05.006+02:00\"}";
        JsonAllTypes protoviaParsed = ProtoviaJson.fromJson(withOffset, JsonAllTypes.class);
        DynamicMessage.Builder officialBuilder = DynamicMessage.newBuilder(jsonAllTypesDescriptor);
        JsonFormat.parser().merge(withOffset, officialBuilder);
        com.google.protobuf.Timestamp officialTs = com.google.protobuf.Timestamp.parseFrom(
            ((Message) officialBuilder.build()
                .getField(jsonAllTypesDescriptor.findFieldByName("timestamp_val"))).toByteArray());
        assertEquals(Instant.parse("2020-01-02T03:04:05.006Z"), protoviaParsed.getTimestampVal());
        assertEquals(toProtoTimestamp(protoviaParsed.getTimestampVal()), officialTs);
    }

    @Test
    void base64PaddingAndUrlSafeInputInterop() throws Exception {
        // 5 bytes (len % 3 == 2 -> single '=') and 4 bytes (len % 3 == 1 -> double '==')
        byte[][] paddedSamples = {
            {1, 2, 3, 4, 5},
            {1, 2, 3, 4}
        };
        String[] expectedBase64 = {
            "AQIDBAU=",
            "AQIDBA=="
        };

        for (int i = 0; i < paddedSamples.length; i++) {
            byte[] sample = paddedSamples[i];
            String expectedJson = "{\"bytesVal\":\"" + expectedBase64[i] + "\"}";
            JsonAllTypes sent = JsonAllTypes.builder().bytesVal(sample).build();
            DynamicMessage official = buildOfficialAllTypes(sent);

            String protoviaJson = ProtoviaJson.toJson(sent);
            String officialJson = JsonFormat.printer()
                .omittingInsignificantWhitespace()
                .print(official);
            assertEquals(expectedJson, protoviaJson);
            assertEquals(officialJson, protoviaJson);

            DynamicMessage.Builder parsedBuilder = DynamicMessage.newBuilder(jsonAllTypesDescriptor);
            JsonFormat.parser().merge(protoviaJson, parsedBuilder);
            assertEquals(ByteString.copyFrom(sample),
                parsedBuilder.build().getField(jsonAllTypesDescriptor.findFieldByName("bytes_val")));

            JsonAllTypes decoded = ProtoviaJson.fromJson(officialJson, JsonAllTypes.class);
            assertArrayEquals(sample, decoded.getBytesVal());
        }

        // Standard and URL-safe Base64 (both padded and unpadded) for bytes producing '+', '/', and '=='
        byte[] urlBytes = {(byte) 0xfb, (byte) 0xff, (byte) 0xfe, 0x01};
        for (String encoded : List.of("+//+AQ==", "+//+AQ", "-__-AQ==", "-__-AQ")) {
            String json = "{\"bytesVal\":\"" + encoded + "\"}";

            JsonAllTypes protoviaDecoded = ProtoviaJson.fromJson(json, JsonAllTypes.class);
            assertArrayEquals(urlBytes, protoviaDecoded.getBytesVal(), encoded);

            DynamicMessage.Builder officialBuilder = DynamicMessage.newBuilder(jsonAllTypesDescriptor);
            JsonFormat.parser().merge(json, officialBuilder);
            assertEquals(ByteString.copyFrom(urlBytes),
                officialBuilder.build().getField(jsonAllTypesDescriptor.findFieldByName("bytes_val")),
                encoded);
        }
    }

    // =========================================================================
    // 3. JsonOptions parity against JsonFormat
    // =========================================================================

    @Test
    void optionsPreservingProtoFieldNamesAndReadingBothNamesParity() throws Exception {
        JsonAllTypes msg = JsonAllTypes.builder()
            .int32Val(42)
            .stringVal("hello")
            .optInt(Optional.of(0))
            .customNameField("secret")
            .build();
        DynamicMessage official = buildOfficialAllTypes(msg);

        JsonCodec<JsonAllTypes> preservingCodec = ProtoviaJson.codec(JsonAllTypes.class)
            .withOptions(JsonOptions.builder().preservingProtoFieldNames(true).build());

        String protoviaPreserved = preservingCodec.toJson(msg);
        String officialPreserved = JsonFormat.printer()
            .preservingProtoFieldNames()
            .omittingInsignificantWhitespace()
            .print(official);
        assertEquals(officialPreserved, protoviaPreserved);
        assertTrue(protoviaPreserved.contains("\"int32_val\":42"));
        assertTrue(protoviaPreserved.contains("\"opt_int\":0"));
        assertTrue(protoviaPreserved.contains("\"custom_wire_name\":\"secret\""));
        assertFalse(protoviaPreserved.contains("customJsonAlias"));

        String protoviaCamel = ProtoviaJson.toJson(msg);
        String officialCamel = JsonFormat.printer()
            .omittingInsignificantWhitespace()
            .print(official);
        assertEquals(officialCamel, protoviaCamel);
        assertTrue(protoviaCamel.contains("\"int32Val\":42"));
        assertTrue(protoviaCamel.contains("\"optInt\":0"));
        assertTrue(protoviaCamel.contains("\"customJsonAlias\":\"secret\""));

        // Default readers accept both jsonName (camelCase / customJsonAlias) and protoName (snake_case / custom_wire_name)
        assertEquals(msg, ProtoviaJson.fromJson(officialPreserved, JsonAllTypes.class));
        assertEquals(msg, ProtoviaJson.fromJson(officialCamel, JsonAllTypes.class));

        DynamicMessage.Builder fromProtoNames = DynamicMessage.newBuilder(jsonAllTypesDescriptor);
        JsonFormat.parser().merge(protoviaPreserved, fromProtoNames);
        assertEquals("secret",
            fromProtoNames.build().getField(jsonAllTypesDescriptor.findFieldByName("custom_wire_name")));

        DynamicMessage.Builder fromJsonNames = DynamicMessage.newBuilder(jsonAllTypesDescriptor);
        JsonFormat.parser().merge(protoviaCamel, fromJsonNames);
        assertEquals("secret",
            fromJsonNames.build().getField(jsonAllTypesDescriptor.findFieldByName("custom_wire_name")));
    }

    @Test
    void optionsIncludingDefaultValuesMatchesAlwaysPrintFieldsWithNoPresence() throws Exception {
        JsonOptions incDefOpts = JsonOptions.builder()
            .includingDefaultValues(true)
            .sortingMapKeys(true)
            .build();

        // Empty User: prints implicit scalars, empty [], empty {}, omits unset Address and optional level
        String protoviaEmptyUser = ProtoviaJson.codec(User.class)
            .withOptions(incDefOpts)
            .toJson(new User());
        String officialEmptyUser = JsonFormat.printer()
            .alwaysPrintFieldsWithNoPresence()
            .omittingInsignificantWhitespace()
            .sortingMapKeys()
            .print(DynamicMessage.newBuilder(userDescriptor).build());
        assertEquals(officialEmptyUser, protoviaEmptyUser);
        assertFalse(protoviaEmptyUser.contains("\"address\""));
        assertFalse(protoviaEmptyUser.contains("\"level\""));
        assertTrue(protoviaEmptyUser.contains("\"status\":\"STATUS_UNKNOWN\""));
        assertTrue(protoviaEmptyUser.contains("\"tags\":[]"));
        assertTrue(protoviaEmptyUser.contains("\"scores\":{}"));

        // Empty JsonAllTypes: prints all 15 implicit scalars + empty repeateds + empty maps + customJsonAlias,
        // while omitting unset optional fields, WKTs, wrappers, and Any
        String protoviaEmptyAll = ProtoviaJson.codec(JsonAllTypes.class)
            .withOptions(incDefOpts)
            .toJson(new JsonAllTypes());
        String officialEmptyAll = JsonFormat.printer()
            .alwaysPrintFieldsWithNoPresence()
            .omittingInsignificantWhitespace()
            .sortingMapKeys()
            .print(DynamicMessage.newBuilder(jsonAllTypesDescriptor).build());
        assertEquals(officialEmptyAll, protoviaEmptyAll);
        assertFalse(protoviaEmptyAll.contains("\"optInt\""));
        assertFalse(protoviaEmptyAll.contains("\"optStr\""));
        assertFalse(protoviaEmptyAll.contains("\"optBool\""));
        assertFalse(protoviaEmptyAll.contains("\"timestampVal\""));
        assertFalse(protoviaEmptyAll.contains("\"int32Wrap\""));
        assertFalse(protoviaEmptyAll.contains("\"anyVal\""));

        // Empty Contact: prints implicit name:"", omits unset oneof target
        String protoviaEmptyContact = ProtoviaJson.codec(Contact.class)
            .withOptions(incDefOpts)
            .toJson(new Contact());
        String officialEmptyContact = JsonFormat.printer()
            .alwaysPrintFieldsWithNoPresence()
            .omittingInsignificantWhitespace()
            .print(DynamicMessage.newBuilder(contactDescriptor).build());
        assertEquals(officialEmptyContact, protoviaEmptyContact);
        assertEquals("{\"name\":\"\"}", protoviaEmptyContact);
    }

    @Test
    void optionsPrintingEnumsAsIntsParity() throws Exception {
        User user = sampleUser();
        DynamicMessage officialUser = buildOfficialUser(user);

        JsonCodec<User> intEnumCodec = ProtoviaJson.codec(User.class)
            .withOptions(JsonOptions.builder().printingEnumsAsInts(true).build());
        String protoviaJson = intEnumCodec.toJson(user);
        String officialJson = JsonFormat.printer()
            .printingEnumsAsInts()
            .omittingInsignificantWhitespace()
            .print(officialUser);
        assertEquals(officialJson, protoviaJson);
        assertTrue(protoviaJson.contains("\"status\":1"));

        // Repeated enums as ints
        JsonAllTypes statuses = JsonAllTypes.builder()
            .repeatedStatuses(List.of(Status.UNKNOWN, Status.ACTIVE, Status.BANNED))
            .build();
        DynamicMessage officialStatuses = buildOfficialAllTypes(statuses);
        String protoviaRep = ProtoviaJson.codec(JsonAllTypes.class)
            .withOptions(JsonOptions.builder().printingEnumsAsInts(true).build())
            .toJson(statuses);
        String officialRep = JsonFormat.printer()
            .printingEnumsAsInts()
            .omittingInsignificantWhitespace()
            .print(officialStatuses);
        assertEquals(officialRep, protoviaRep);
        assertEquals("{\"repeatedStatuses\":[0,1,2]}", protoviaRep);

        // Both parsers accept enum integer values
        assertEquals(user, ProtoviaJson.fromJson(officialJson, User.class));
        DynamicMessage.Builder parsed = DynamicMessage.newBuilder(userDescriptor);
        JsonFormat.parser().merge(protoviaJson, parsed);
        assertEquals(1, ((Descriptors.EnumValueDescriptor) parsed.build()
            .getField(userDescriptor.findFieldByName("status"))).getNumber());
    }

    @Test
    void optionsIgnoringUnknownFieldsParity() throws Exception {
        String withUnknown = "{\"name\":\"Ada\",\"unknownScalar\":123,"
            + "\"unknownNested\":{\"arr\":[1,true,null,\"中文\"]},\"age\":36}";

        // Default strict mode rejects unknown fields with WIRE_FORMAT
        ProtoException ex = assertThrows(ProtoException.class,
            () -> ProtoviaJson.fromJson(withUnknown, User.class));
        assertEquals(ProtoException.Kind.WIRE_FORMAT, ex.kind());
        assertThrows(InvalidProtocolBufferException.class,
            () -> JsonFormat.parser().merge(withUnknown, DynamicMessage.newBuilder(userDescriptor)));

        // Lenient mode ignores unknown fields identically to JsonFormat.parser().ignoringUnknownFields()
        JsonCodec<User> lenient = ProtoviaJson.codec(User.class)
            .withOptions(JsonOptions.builder().ignoringUnknownFields(true).build());
        User protoviaUser = lenient.fromJson(withUnknown);

        DynamicMessage.Builder officialBuilder = DynamicMessage.newBuilder(userDescriptor);
        JsonFormat.parser().ignoringUnknownFields().merge(withUnknown, officialBuilder);
        DynamicMessage officialUser = officialBuilder.build();

        assertEquals("Ada", protoviaUser.getName());
        assertEquals(36, protoviaUser.getAge());
        assertEquals(officialUser.getField(userDescriptor.findFieldByName("name")), protoviaUser.getName());
        assertEquals(officialUser.getField(userDescriptor.findFieldByName("age")), protoviaUser.getAge());
    }

    @Test
    void optionsSortingMapKeysParityAndCodePointOrder() throws Exception {
        // 1. Exact parity against JsonFormat.printer().sortingMapKeys() on ASCII + CJK BMP (< 0xD800),
        //    signed int32, signed int64, non-negative uint64, and bool map keys inserted unsorted.
        Map<String, Integer> strMap = new LinkedHashMap<>();
        strMap.put("zeta", 1);
        strMap.put("日本語", 2);
        strMap.put("alpha", 3);
        strMap.put("中文", 4);
        strMap.put("Beta", 5);
        strMap.put("", 6);

        Map<Integer, String> int32Map = new LinkedHashMap<>();
        int32Map.put(100, "c");
        int32Map.put(-10, "a");
        int32Map.put(0, "b");

        Map<Long, String> int64Map = new LinkedHashMap<>();
        int64Map.put(50L, "c");
        int64Map.put(-100L, "a");
        int64Map.put(0L, "b");

        Map<Long, String> nonNegUint64Map = new LinkedHashMap<>();
        nonNegUint64Map.put(99L, "c");
        nonNegUint64Map.put(0L, "a");
        nonNegUint64Map.put(5L, "b");

        Map<Boolean, String> boolMap = new LinkedHashMap<>();
        boolMap.put(Boolean.TRUE, "yes");
        boolMap.put(Boolean.FALSE, "no");

        JsonAllTypes msg = JsonAllTypes.builder()
            .stringIntMap(strMap)
            .int32StringMap(int32Map)
            .int64StringMap(int64Map)
            .uint64StringMap(nonNegUint64Map)
            .boolStringMap(boolMap)
            .build();
        DynamicMessage official = buildOfficialAllTypes(msg);

        String protoviaSorted = ProtoviaJson.codec(JsonAllTypes.class)
            .withOptions(JsonOptions.builder().sortingMapKeys(true).build())
            .toJson(msg);
        String officialSorted = JsonFormat.printer()
            .sortingMapKeys()
            .omittingInsignificantWhitespace()
            .print(official);
        assertEquals(officialSorted, protoviaSorted);

        // 2. Verify Protovia UTF-8 / Unicode code point order (U+FF00 before U+1F600 "😀")
        //    and unsigned uint64 order ("0" before "18446744073709551615"), while confirming
        //    JsonFormat.parser() decodes the exact map contents. Asserted directly because
        //    protobuf-java-util 4.37.1 sorts map keys via a raw TreeMap using UTF-16
        //    String.compareTo and signed Long.compareTo instead of the UTF-8 / unsigned uint64 spec.
        Map<String, Integer> unicodeMap = new LinkedHashMap<>();
        unicodeMap.put("\uD83D\uDE00", 2); // U+1F600 (UTF-8: F0 9F 98 80)
        unicodeMap.put("\uFF00", 1);       // U+FF00  (UTF-8: EF BC 80)
        unicodeMap.put("z", 0);            // U+007A  (UTF-8: 7A)

        Map<Long, String> unsignedMaxMap = new LinkedHashMap<>();
        unsignedMaxMap.put(-1L, "max");
        unsignedMaxMap.put(0L, "zero");
        unsignedMaxMap.put(1L, "one");

        JsonAllTypes codePointMsg = JsonAllTypes.builder()
            .stringIntMap(unicodeMap)
            .uint64StringMap(unsignedMaxMap)
            .build();
        String codePointSorted = ProtoviaJson.codec(JsonAllTypes.class)
            .withOptions(JsonOptions.builder().sortingMapKeys(true).build())
            .toJson(codePointMsg);
        assertEquals(
            "{\"stringIntMap\":{\"z\":0,\"\uFF00\":1,\"\uD83D\uDE00\":2},"
                + "\"uint64StringMap\":{\"0\":\"zero\",\"1\":\"one\",\"18446744073709551615\":\"max\"}}",
            codePointSorted);

        DynamicMessage.Builder parsedUnicode = DynamicMessage.newBuilder(jsonAllTypesDescriptor);
        JsonFormat.parser().merge(codePointSorted, parsedUnicode);
        assertEquals(unicodeMap, readDynamicMap(parsedUnicode.build(), "string_int_map"));
        assertEquals(unsignedMaxMap, readDynamicMap(parsedUnicode.build(), "uint64_string_map"));
    }

    @Test
    void optionsPrettyPrintParsesCleanlyViaJsonFormat() throws Exception {
        User user = sampleUser();
        JsonCodec<User> prettyCodec = ProtoviaJson.codec(User.class)
            .withOptions(JsonOptions.builder().prettyPrint(true).build());
        String pretty = prettyCodec.toJson(user);
        assertTrue(pretty.contains("\n  \"name\": \"Ada\""));

        DynamicMessage.Builder parsedBuilder = DynamicMessage.newBuilder(userDescriptor);
        JsonFormat.parser().merge(pretty, parsedBuilder);
        assertArrayEquals(Protovia.toBytes(user), parsedBuilder.build().toByteArray());
    }

    @Test
    void explicitNullOnKnownFieldsAndUnknownEnumInterop() throws Exception {
        // Explicit JSON null on known User fields (scalar, repeated, message, map, enum, optional, bytes)
        String userAllNull = "{"
            + "\"name\":null,\"age\":null,\"score\":null,\"tags\":null,"
            + "\"address\":null,\"scores\":null,\"status\":null,\"level\":null,"
            + "\"ranks\":null,\"unpacked\":null,\"payload\":null}";
        User protoviaNullUser = ProtoviaJson.fromJson(userAllNull, User.class);
        assertNull(protoviaNullUser.getName());
        assertEquals(0, protoviaNullUser.getAge());
        assertEquals(0L, protoviaNullUser.getScore());
        assertTrue(protoviaNullUser.getTags().isEmpty());
        assertNull(protoviaNullUser.getAddress());
        assertTrue(protoviaNullUser.getScores().isEmpty());
        assertNull(protoviaNullUser.getStatus());
        assertNull(protoviaNullUser.getLevel());
        assertTrue(protoviaNullUser.getRanks().isEmpty());
        assertTrue(protoviaNullUser.getUnpacked().isEmpty());
        assertNull(protoviaNullUser.getPayload());

        DynamicMessage.Builder officialNullUser = DynamicMessage.newBuilder(userDescriptor);
        JsonFormat.parser().merge(userAllNull, officialNullUser);
        assertTrue(officialNullUser.build().getAllFields().isEmpty());

        // Explicit JSON null on JsonAllTypes (scalars, optionals, repeated, map, WKTs, wrappers, Any)
        String allTypesNull = "{"
            + "\"int32Val\":null,\"stringVal\":null,\"bytesVal\":null,"
            + "\"optInt\":null,\"optStr\":null,\"optBool\":null,"
            + "\"repeatedStrings\":null,\"stringIntMap\":null,"
            + "\"timestampVal\":null,\"durationVal\":null,"
            + "\"int32Wrap\":null,\"stringWrap\":null,\"bytesWrap\":null,\"anyVal\":null}";
        JsonAllTypes protoviaNullAll = ProtoviaJson.fromJson(allTypesNull, JsonAllTypes.class);
        assertEquals(0, protoviaNullAll.getInt32Val());
        assertNull(protoviaNullAll.getStringVal());
        assertNull(protoviaNullAll.getBytesVal());
        assertEquals(Optional.empty(), protoviaNullAll.getOptInt());
        assertEquals(Optional.empty(), protoviaNullAll.getOptStr());
        assertNull(protoviaNullAll.getOptBool());
        assertTrue(protoviaNullAll.getRepeatedStrings().isEmpty());
        assertTrue(protoviaNullAll.getStringIntMap().isEmpty());
        assertNull(protoviaNullAll.getTimestampVal());
        assertNull(protoviaNullAll.getDurationVal());
        assertNull(protoviaNullAll.getInt32Wrap());
        assertNull(protoviaNullAll.getStringWrap());
        assertNull(protoviaNullAll.getBytesWrap());
        assertNull(protoviaNullAll.getAnyVal());

        DynamicMessage.Builder officialNullAll = DynamicMessage.newBuilder(jsonAllTypesDescriptor);
        JsonFormat.parser().merge(allTypesNull, officialNullAll);
        assertTrue(officialNullAll.build().getAllFields().isEmpty());

        // Explicit JSON null on both oneof branches leaves the oneof unset without conflict
        String contactNull = "{\"name\":null,\"email\":null,\"address\":null}";
        Contact protoviaNullContact = ProtoviaJson.fromJson(contactNull, Contact.class);
        assertNull(protoviaNullContact.getName());
        assertNull(protoviaNullContact.getTarget());

        DynamicMessage.Builder officialNullContact = DynamicMessage.newBuilder(contactDescriptor);
        JsonFormat.parser().merge(contactNull, officialNullContact);
        DynamicMessage builtNullContact = officialNullContact.build();
        assertTrue(builtNullContact.getAllFields().isEmpty());
        Descriptors.OneofDescriptor targetOneof = contactDescriptor.getOneofs().stream()
            .filter(o -> o.getName().equals("target"))
            .findFirst()
            .orElseThrow();
        assertNull(builtNullContact.getOneofFieldDescriptor(targetOneof));

        // Unknown numeric enum value: Protovia -> UNRECOGNIZED, JsonFormat -> enum number 99
        String unknownEnumNumber = "{\"status\":99}";
        User protoviaNumeric = ProtoviaJson.fromJson(unknownEnumNumber, User.class);
        assertEquals(Status.UNRECOGNIZED, protoviaNumeric.getStatus());

        DynamicMessage.Builder officialNumericBuilder = DynamicMessage.newBuilder(userDescriptor);
        JsonFormat.parser().merge(unknownEnumNumber, officialNumericBuilder);
        Descriptors.EnumValueDescriptor officialNumericStatus =
            (Descriptors.EnumValueDescriptor) officialNumericBuilder.build()
                .getField(userDescriptor.findFieldByName("status"));
        assertEquals(99, officialNumericStatus.getNumber());

        // Unknown enum string name: rejected in strict mode, ignored under ignoringUnknownFields
        String unknownEnumName = "{\"status\":\"STATUS_FUTURE\"}";
        ProtoException ex = assertThrows(ProtoException.class,
            () -> ProtoviaJson.fromJson(unknownEnumName, User.class));
        assertEquals(ProtoException.Kind.WIRE_FORMAT, ex.kind());
        assertThrows(InvalidProtocolBufferException.class,
            () -> JsonFormat.parser().merge(unknownEnumName, DynamicMessage.newBuilder(userDescriptor)));

        JsonCodec<User> lenient = ProtoviaJson.codec(User.class)
            .withOptions(JsonOptions.builder().ignoringUnknownFields(true).build());
        User protoviaIgnored = lenient.fromJson(unknownEnumName);
        assertNull(protoviaIgnored.getStatus());

        DynamicMessage.Builder officialIgnoredBuilder = DynamicMessage.newBuilder(userDescriptor);
        JsonFormat.parser().ignoringUnknownFields().merge(unknownEnumName, officialIgnoredBuilder);
        DynamicMessage officialIgnored = officialIgnoredBuilder.build();
        assertFalse(officialIgnored.hasField(userDescriptor.findFieldByName("status")));
        assertEquals(0, ((Descriptors.EnumValueDescriptor) officialIgnored
            .getField(userDescriptor.findFieldByName("status"))).getNumber());
    }

    // =========================================================================
    // 4. oneof bidirectional interop
    // =========================================================================

    @Test
    void contactOneofBidirectionalInterop() throws Exception {
        // String case (non-empty and empty string preserving explicit oneof presence)
        for (String emailValue : List.of("ada@example.com", "")) {
            Contact sent = Contact.builder()
                .name("Ada")
                .target(new Email(emailValue))
                .build();
            DynamicMessage official = DynamicMessage.newBuilder(contactDescriptor)
                .setField(contactDescriptor.findFieldByName("name"), "Ada")
                .setField(contactDescriptor.findFieldByName("email"), emailValue)
                .build();

            String protoviaJson = ProtoviaJson.toJson(sent);
            String officialJson = JsonFormat.printer().omittingInsignificantWhitespace().print(official);
            assertEquals(officialJson, protoviaJson);

            DynamicMessage.Builder parsedBuilder = DynamicMessage.newBuilder(contactDescriptor);
            JsonFormat.parser().merge(protoviaJson, parsedBuilder);
            DynamicMessage parsed = parsedBuilder.build();
            assertTrue(parsed.hasField(contactDescriptor.findFieldByName("email")));
            assertEquals(emailValue, parsed.getField(contactDescriptor.findFieldByName("email")));
            assertFalse(parsed.hasField(contactDescriptor.findFieldByName("address")));

            assertEquals(sent, ProtoviaJson.fromJson(JsonFormat.printer().print(official), Contact.class));
        }

        // Nested message case (Home -> Address)
        Contact homeContact = Contact.builder()
            .name("Ada")
            .target(new Home(new Address("Paris", "Rue")))
            .build();
        DynamicMessage officialHome = DynamicMessage.newBuilder(contactDescriptor)
            .setField(contactDescriptor.findFieldByName("name"), "Ada")
            .setField(contactDescriptor.findFieldByName("address"), buildOfficialAddress("Paris", "Rue"))
            .build();

        String protoviaHomeJson = ProtoviaJson.toJson(homeContact);
        assertEquals(
            JsonFormat.printer().omittingInsignificantWhitespace().print(officialHome),
            protoviaHomeJson);

        DynamicMessage.Builder parsedHome = DynamicMessage.newBuilder(contactDescriptor);
        JsonFormat.parser().merge(protoviaHomeJson, parsedHome);
        assertArrayEquals(Protovia.toBytes(homeContact), parsedHome.build().toByteArray());

        assertEquals(homeContact, ProtoviaJson.fromJson(JsonFormat.printer().print(officialHome), Contact.class));
    }

    @Test
    void aliasOneofBidirectionalInterop() throws Exception {
        // Field 1: email
        Alias emailAlias = Alias.builder().target(new Email("ada@example.com")).build();
        DynamicMessage officialEmail = DynamicMessage.newBuilder(aliasDescriptor)
            .setField(aliasDescriptor.findFieldByName("email"), "ada@example.com")
            .build();
        String protoviaEmailJson = ProtoviaJson.toJson(emailAlias);
        assertEquals(
            JsonFormat.printer().omittingInsignificantWhitespace().print(officialEmail),
            protoviaEmailJson);
        DynamicMessage.Builder parsedEmail = DynamicMessage.newBuilder(aliasDescriptor);
        JsonFormat.parser().merge(protoviaEmailJson, parsedEmail);
        assertEquals("ada@example.com", parsedEmail.build().getField(aliasDescriptor.findFieldByName("email")));
        assertEquals(emailAlias, ProtoviaJson.fromJson(JsonFormat.printer().print(officialEmail), Alias.class));

        // Field 2: address
        Alias homeAlias = Alias.builder().target(new Home(new Address("Lyon", "Place"))).build();
        DynamicMessage officialHome = DynamicMessage.newBuilder(aliasDescriptor)
            .setField(aliasDescriptor.findFieldByName("address"), buildOfficialAddress("Lyon", "Place"))
            .build();
        String protoviaHomeJson = ProtoviaJson.toJson(homeAlias);
        assertEquals(
            JsonFormat.printer().omittingInsignificantWhitespace().print(officialHome),
            protoviaHomeJson);
        DynamicMessage.Builder parsedHome = DynamicMessage.newBuilder(aliasDescriptor);
        JsonFormat.parser().merge(protoviaHomeJson, parsedHome);
        assertArrayEquals(Protovia.toBytes(homeAlias), parsedHome.build().toByteArray());
        assertEquals(homeAlias, ProtoviaJson.fromJson(JsonFormat.printer().print(officialHome), Alias.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void genericApiRsOneofBidirectionalInterop() throws Exception {
        ApiRS<Target> emailRs = new ApiRS<>();
        emailRs.success = true;
        emailRs.data = new Email("ops@example.com");

        DynamicMessage officialEmail = DynamicMessage.newBuilder(apiRsDescriptor)
            .setField(apiRsDescriptor.findFieldByName("success"), true)
            .setField(apiRsDescriptor.findFieldByName("email"), "ops@example.com")
            .build();

        String protoviaEmailJson = ProtoviaJson.toJson(emailRs);
        assertEquals(
            JsonFormat.printer().omittingInsignificantWhitespace().print(officialEmail),
            protoviaEmailJson);

        DynamicMessage.Builder parsedEmail = DynamicMessage.newBuilder(apiRsDescriptor);
        JsonFormat.parser().merge(protoviaEmailJson, parsedEmail);
        assertEquals(true, parsedEmail.build().getField(apiRsDescriptor.findFieldByName("success")));
        assertEquals("ops@example.com", parsedEmail.build().getField(apiRsDescriptor.findFieldByName("email")));

        ApiRS<Target> decodedEmail = ProtoviaJson.fromJson(JsonFormat.printer().print(officialEmail), ApiRS.class);
        assertTrue(decodedEmail.success);
        assertEquals(new Email("ops@example.com"), decodedEmail.data);

        // Nested Address branch
        ApiRS<Target> homeRs = new ApiRS<>();
        homeRs.success = true;
        homeRs.data = new Home(new Address("Paris", "Rue"));
        DynamicMessage officialHome = DynamicMessage.newBuilder(apiRsDescriptor)
            .setField(apiRsDescriptor.findFieldByName("success"), true)
            .setField(apiRsDescriptor.findFieldByName("address"), buildOfficialAddress("Paris", "Rue"))
            .build();

        String protoviaHomeJson = ProtoviaJson.toJson(homeRs);
        assertEquals(
            JsonFormat.printer().omittingInsignificantWhitespace().print(officialHome),
            protoviaHomeJson);

        ApiRS<Target> decodedHome = ProtoviaJson.fromJson(JsonFormat.printer().print(officialHome), ApiRS.class);
        assertTrue(decodedHome.success);
        assertEquals(new Home(new Address("Paris", "Rue")), decodedHome.data);
    }

    @Test
    void flatAllFeaturesOneofIncludingEmptyCaseBidirectionalInterop() throws Exception {
        // Empty oneof case -> "empty":{}
        FlatAllFeatures emptyChoice = new FlatAllFeatures();
        emptyChoice.id = 7;
        emptyChoice.name = "flat";
        emptyChoice.data = new byte[]{4, 5, 6};
        emptyChoice.status = Status.BANNED;
        emptyChoice.tags = List.of("x", "y");
        emptyChoice.unpackedNums = List.of(10, 20);
        emptyChoice.choice = new FlatAllFeatures.Empty();

        DynamicMessage officialEmptyChoice = DynamicMessage.newBuilder(flatAllFeaturesDescriptor)
            .setField(flatAllFeaturesDescriptor.findFieldByName("id"), 7)
            .setField(flatAllFeaturesDescriptor.findFieldByName("name"), "flat")
            .setField(flatAllFeaturesDescriptor.findFieldByName("data"), ByteString.copyFrom(new byte[]{4, 5, 6}))
            .setField(flatAllFeaturesDescriptor.findFieldByName("status"), statusDescriptor.findValueByNumber(2))
            .setField(flatAllFeaturesDescriptor.findFieldByName("tags"), List.of("x", "y"))
            .setField(flatAllFeaturesDescriptor.findFieldByName("unpackedNums"), List.of(10, 20))
            .setField(flatAllFeaturesDescriptor.findFieldByName("empty"),
                DynamicMessage.newBuilder(flatEmptyDescriptor).build())
            .build();

        String protoviaJson = ProtoviaJson.toJson(emptyChoice);
        String officialJson = JsonFormat.printer()
            .omittingInsignificantWhitespace()
            .print(officialEmptyChoice);
        assertEquals(officialJson, protoviaJson);
        assertTrue(protoviaJson.contains("\"empty\":{}"));

        DynamicMessage.Builder parsedBuilder = DynamicMessage.newBuilder(flatAllFeaturesDescriptor);
        JsonFormat.parser().merge(protoviaJson, parsedBuilder);
        DynamicMessage parsed = parsedBuilder.build();
        assertTrue(parsed.hasField(flatAllFeaturesDescriptor.findFieldByName("empty")));
        assertFalse(parsed.hasField(flatAllFeaturesDescriptor.findFieldByName("text")));
        assertArrayEquals(Protovia.toBytes(emptyChoice), parsed.toByteArray());

        FlatAllFeatures decoded = ProtoviaJson.fromJson(
            JsonFormat.printer().print(officialEmptyChoice), FlatAllFeatures.class);
        assertEquals(7, decoded.id);
        assertEquals("flat", decoded.name);
        assertArrayEquals(new byte[]{4, 5, 6}, decoded.data);
        assertEquals(Status.BANNED, decoded.status);
        assertEquals(List.of("x", "y"), decoded.tags);
        assertEquals(List.of(10, 20), decoded.unpackedNums);
        assertEquals(new FlatAllFeatures.Empty(), decoded.choice);

        // Text oneof case
        FlatAllFeatures textChoice = new FlatAllFeatures();
        textChoice.id = 8;
        textChoice.choice = new FlatAllFeatures.Text("note");
        DynamicMessage officialTextChoice = DynamicMessage.newBuilder(flatAllFeaturesDescriptor)
            .setField(flatAllFeaturesDescriptor.findFieldByName("id"), 8)
            .setField(flatAllFeaturesDescriptor.findFieldByName("text"), "note")
            .build();
        assertEquals(
            JsonFormat.printer().omittingInsignificantWhitespace().print(officialTextChoice),
            ProtoviaJson.toJson(textChoice));
        FlatAllFeatures decodedText = ProtoviaJson.fromJson(
            JsonFormat.printer().print(officialTextChoice), FlatAllFeatures.class);
        assertEquals(8, decodedText.id);
        assertEquals(new FlatAllFeatures.Text("note"), decodedText.choice);
    }

    // =========================================================================
    // 5. ProtoAny bidirectional interop
    // =========================================================================

    @Test
    void protoAnyUserMessageAndWktsBidirectionalInterop() throws Exception {
        JsonCodec<ProtoAny> anyCodec = ProtoviaJson.codec(ProtoAny.class)
            .withOptions(JsonOptions.builder().typeRegistry(protoviaRegistry).build());
        JsonFormat.Printer officialPrinter = JsonFormat.printer()
            .usingTypeRegistry(officialRegistry)
            .omittingInsignificantWhitespace();
        JsonFormat.Parser officialParser = JsonFormat.parser()
            .usingTypeRegistry(officialRegistry);

        // 1. User message -> inline JSON {"@type": "...", ...}
        User user = sampleUser();
        ProtoAny packedUser = Protovia.pack(user);
        com.google.protobuf.Any officialPackedUser = com.google.protobuf.Any.pack(buildOfficialUser(user));

        String protoviaUserAnyJson = anyCodec.toJson(packedUser);
        String officialUserAnyJson = officialPrinter.print(officialPackedUser);
        assertEquals(officialUserAnyJson, protoviaUserAnyJson);
        assertTrue(protoviaUserAnyJson.startsWith(
            "{\"@type\":\"type.googleapis.com/io.github.rawvoid.protovia.itest.model.User\",\"name\":\"Ada\""));

        com.google.protobuf.Any.Builder parsedUserAny = com.google.protobuf.Any.newBuilder();
        officialParser.merge(protoviaUserAnyJson, parsedUserAny);
        assertEquals(officialPackedUser.getTypeUrl(), parsedUserAny.getTypeUrl());
        assertArrayEquals(Protovia.toBytes(user), parsedUserAny.getValue().toByteArray());

        ProtoAny backUserAny = anyCodec.fromJson(officialUserAnyJson);
        assertEquals(user, Protovia.unpack(backUserAny, User.class));

        // 2. Timestamp WKT -> wrapped JSON {"@type": "...", "value": "..."}
        Instant ts = Instant.parse("2020-01-02T03:04:05.006Z");
        ProtoAny packedTs = Protovia.pack(ts);
        com.google.protobuf.Any officialPackedTs = com.google.protobuf.Any.pack(toProtoTimestamp(ts));

        String protoviaTsJson = anyCodec.toJson(packedTs);
        String officialTsJson = officialPrinter.print(officialPackedTs);
        assertEquals(officialTsJson, protoviaTsJson);
        assertEquals(
            "{\"@type\":\"type.googleapis.com/google.protobuf.Timestamp\",\"value\":\"2020-01-02T03:04:05.006Z\"}",
            protoviaTsJson);

        com.google.protobuf.Any.Builder parsedTsAny = com.google.protobuf.Any.newBuilder();
        officialParser.merge(protoviaTsJson, parsedTsAny);
        assertEquals(toProtoTimestamp(ts), parsedTsAny.build().unpack(com.google.protobuf.Timestamp.class));
        assertEquals(ts, Protovia.unpack(anyCodec.fromJson(officialTsJson), Instant.class));

        // 3. Duration WKT -> wrapped JSON {"@type": "...", "value": "..."}
        Duration dur = Duration.ofSeconds(-1, 500_000_000);
        ProtoAny packedDur = Protovia.pack(dur);
        com.google.protobuf.Any officialPackedDur = com.google.protobuf.Any.pack(toProtoDuration(dur));

        String protoviaDurJson = anyCodec.toJson(packedDur);
        String officialDurJson = officialPrinter.print(officialPackedDur);
        assertEquals(officialDurJson, protoviaDurJson);
        assertEquals(
            "{\"@type\":\"type.googleapis.com/google.protobuf.Duration\",\"value\":\"-0.500s\"}",
            protoviaDurJson);

        com.google.protobuf.Any.Builder parsedDurAny = com.google.protobuf.Any.newBuilder();
        officialParser.merge(protoviaDurJson, parsedDurAny);
        assertEquals(toProtoDuration(dur), parsedDurAny.build().unpack(com.google.protobuf.Duration.class));
        assertEquals(dur, Protovia.unpack(anyCodec.fromJson(officialDurJson), Duration.class));

        // 4. Int32Value WKT (including default zero and non-zero) -> wrapped JSON {"@type": "...", "value": N}
        for (int n : new int[]{0, 42}) {
            ProtoAny packedInt = Protovia.pack(new Int32Value(n));
            com.google.protobuf.Any officialPackedInt =
                com.google.protobuf.Any.pack(com.google.protobuf.Int32Value.of(n));

            String protoviaIntJson = anyCodec.toJson(packedInt);
            String officialIntJson = officialPrinter.print(officialPackedInt);
            assertEquals(officialIntJson, protoviaIntJson);
            assertEquals(
                "{\"@type\":\"type.googleapis.com/google.protobuf.Int32Value\",\"value\":" + n + "}",
                protoviaIntJson);

            com.google.protobuf.Any.Builder parsedIntAny = com.google.protobuf.Any.newBuilder();
            officialParser.merge(protoviaIntJson, parsedIntAny);
            assertEquals(n, parsedIntAny.build().unpack(com.google.protobuf.Int32Value.class).getValue());
            assertEquals(new Int32Value(n), Protovia.unpack(anyCodec.fromJson(officialIntJson), Int32Value.class));
        }

        // 5. Empty Any -> "{}"
        ProtoAny emptyAny = new ProtoAny("", new byte[0]);
        assertEquals("{}", anyCodec.toJson(emptyAny));
        assertEquals("{}", officialPrinter.print(com.google.protobuf.Any.getDefaultInstance()));
        assertEquals(emptyAny, anyCodec.fromJson("{}"));
    }

    @Test
    void nestedProtoAnyInsideCarrierBidirectionalInterop() throws Exception {
        JsonCodec<Carrier> carrierCodec = ProtoviaJson.codec(Carrier.class)
            .withOptions(JsonOptions.builder().typeRegistry(protoviaRegistry).build());
        JsonFormat.Printer officialPrinter = JsonFormat.printer()
            .usingTypeRegistry(officialRegistry)
            .omittingInsignificantWhitespace();
        JsonFormat.Parser officialParser = JsonFormat.parser()
            .usingTypeRegistry(officialRegistry);

        // Nested Carrier(User) packed inside an outer Carrier with count = Int32Value(0)
        User user = sampleUser();
        Carrier inner = Carrier.builder()
            .name("inner-box")
            .extra(Protovia.pack(user))
            .count(new Int32Value(7))
            .build();
        Carrier outer = Carrier.builder()
            .name("outer-box")
            .extra(Protovia.pack(inner))
            .count(new Int32Value(0))
            .build();

        DynamicMessage officialInner = DynamicMessage.newBuilder(carrierDescriptor)
            .setField(carrierDescriptor.findFieldByName("name"), "inner-box")
            .setField(carrierDescriptor.findFieldByName("extra"),
                com.google.protobuf.Any.pack(buildOfficialUser(user)))
            .setField(carrierDescriptor.findFieldByName("count"), com.google.protobuf.Int32Value.of(7))
            .build();
        DynamicMessage officialOuter = DynamicMessage.newBuilder(carrierDescriptor)
            .setField(carrierDescriptor.findFieldByName("name"), "outer-box")
            .setField(carrierDescriptor.findFieldByName("extra"), com.google.protobuf.Any.pack(officialInner))
            .setField(carrierDescriptor.findFieldByName("count"), com.google.protobuf.Int32Value.of(0))
            .build();

        String protoviaJson = carrierCodec.toJson(outer);
        String officialJson = officialPrinter.print(officialOuter);
        assertEquals(officialJson, protoviaJson);

        // Protovia -> JsonFormat
        DynamicMessage.Builder parsedOuterBuilder = DynamicMessage.newBuilder(carrierDescriptor);
        officialParser.merge(protoviaJson, parsedOuterBuilder);
        DynamicMessage parsedOuter = parsedOuterBuilder.build();
        assertEquals("outer-box", parsedOuter.getField(carrierDescriptor.findFieldByName("name")));
        assertTrue(parsedOuter.hasField(carrierDescriptor.findFieldByName("count")));
        assertEquals(0, com.google.protobuf.Int32Value.parseFrom(
            ((Message) parsedOuter.getField(carrierDescriptor.findFieldByName("count"))).toByteArray()).getValue());
        com.google.protobuf.Any parsedOuterAny = com.google.protobuf.Any.parseFrom(
            ((Message) parsedOuter.getField(carrierDescriptor.findFieldByName("extra"))).toByteArray());
        assertEquals("type.googleapis.com/example.v1.Carrier", parsedOuterAny.getTypeUrl());
        DynamicMessage parsedInner = DynamicMessage.parseFrom(carrierDescriptor, parsedOuterAny.getValue());
        assertEquals("inner-box", parsedInner.getField(carrierDescriptor.findFieldByName("name")));

        // JsonFormat -> Protovia
        Carrier decodedOuter = carrierCodec.fromJson(officialJson);
        assertEquals("outer-box", decodedOuter.getName());
        assertEquals(new Int32Value(0), decodedOuter.getCount());
        Carrier decodedInner = Protovia.unpack(decodedOuter.getExtra(), Carrier.class);
        assertEquals("inner-box", decodedInner.getName());
        assertEquals(new Int32Value(7), decodedInner.getCount());
        assertEquals(user, Protovia.unpack(decodedInner.getExtra(), User.class));
    }

    // =========================================================================
    // 6. Inherited mixin + ProtoAdapter interop
    // =========================================================================

    @Test
    void inheritedAccountWithInstantEpochMilliAdapterBidirectionalInterop() throws Exception {
        Instant created = Instant.parse("2020-01-02T03:04:05.006Z");
        Account sent = new Account();
        sent.id = 7L;
        sent.createdAt = created;
        sent.name = "Ada";

        DynamicMessage official = DynamicMessage.newBuilder(accountDescriptor)
            .setField(accountDescriptor.findFieldByName("id"), 7L)
            .setField(accountDescriptor.findFieldByName("created_at"), created.toEpochMilli())
            .setField(accountDescriptor.findFieldByName("name"), "Ada")
            .build();

        // Default camelCase JSON ("createdAt" as quoted int64 decimal string)
        String protoviaJson = ProtoviaJson.toJson(sent);
        String officialJson = JsonFormat.printer()
            .omittingInsignificantWhitespace()
            .print(official);
        assertEquals(officialJson, protoviaJson);
        assertEquals(
            "{\"id\":\"7\",\"createdAt\":\"" + created.toEpochMilli() + "\",\"name\":\"Ada\"}",
            protoviaJson);

        DynamicMessage.Builder parsedBuilder = DynamicMessage.newBuilder(accountDescriptor);
        JsonFormat.parser().merge(protoviaJson, parsedBuilder);
        DynamicMessage parsed = parsedBuilder.build();
        assertEquals(7L, parsed.getField(accountDescriptor.findFieldByName("id")));
        assertEquals(created.toEpochMilli(), parsed.getField(accountDescriptor.findFieldByName("created_at")));
        assertEquals("Ada", parsed.getField(accountDescriptor.findFieldByName("name")));
        assertArrayEquals(Protovia.toBytes(sent), parsed.toByteArray());

        Account decoded = ProtoviaJson.fromJson(JsonFormat.printer().print(official), Account.class);
        assertEquals(7L, decoded.id);
        assertEquals(created, decoded.createdAt);
        assertEquals("Ada", decoded.name);

        // Preserving proto field names ("created_at")
        String protoviaSnake = ProtoviaJson.codec(Account.class)
            .withOptions(JsonOptions.builder().preservingProtoFieldNames(true).build())
            .toJson(sent);
        String officialSnake = JsonFormat.printer()
            .preservingProtoFieldNames()
            .omittingInsignificantWhitespace()
            .print(official);
        assertEquals(officialSnake, protoviaSnake);
        assertTrue(protoviaSnake.contains("\"created_at\":\"" + created.toEpochMilli() + "\""));

        Account decodedFromSnake = ProtoviaJson.fromJson(officialSnake, Account.class);
        assertEquals(7L, decodedFromSnake.id);
        assertEquals(created, decodedFromSnake.createdAt);
        assertEquals("Ada", decodedFromSnake.name);
    }

    // =========================================================================
    // 7. Byte / stream API parity
    // =========================================================================

    @Test
    void byteBufferAndStreamApisParityWithJsonFormatUtf8() throws Exception {
        User unicodeUser = User.builder()
            .name("阿达 · Ada 🚀")
            .age(36)
            .score(-7L)
            .tags(List.of("中文", "日本語", "café"))
            .address(new Address("東京", "銀座 1-2-3"))
            .scores(Map.of("数学", 100))
            .status(Status.ACTIVE)
            .level(0)
            .ranks(List.of(1, 2, 3))
            .unpacked(List.of(8, 9))
            .payload(new byte[]{1, 2, 3})
            .build();
        DynamicMessage officialUser = buildOfficialUser(unicodeUser);

        byte[] officialUtf8 = JsonFormat.printer()
            .omittingInsignificantWhitespace()
            .print(officialUser)
            .getBytes(StandardCharsets.UTF_8);

        // toUtf8Bytes
        byte[] protoviaUtf8 = ProtoviaJson.toUtf8Bytes(unicodeUser);
        assertArrayEquals(officialUtf8, protoviaUtf8);

        DynamicMessage.Builder parsedFromBytes = DynamicMessage.newBuilder(userDescriptor);
        try (InputStreamReader reader = new InputStreamReader(
            new ByteArrayInputStream(protoviaUtf8), StandardCharsets.UTF_8)) {
            JsonFormat.parser().merge(reader, parsedFromBytes);
        }
        assertArrayEquals(Protovia.toBytes(unicodeUser), parsedFromBytes.build().toByteArray());

        // fromUtf8Bytes(byte[])
        assertEquals(unicodeUser, ProtoviaJson.fromUtf8Bytes(officialUtf8, User.class));

        // fromUtf8Bytes(byte[], offset, length) surrounded by non-JSON junk bytes
        byte[] padded = new byte[officialUtf8.length + 11];
        for (int i = 0; i < padded.length; i++) {
            padded[i] = (byte) '!';
        }
        System.arraycopy(officialUtf8, 0, padded, 5, officialUtf8.length);
        assertEquals(unicodeUser, ProtoviaJson.fromUtf8Bytes(padded, 5, officialUtf8.length, User.class));

        // fromByteBuffer (heap slice, verifying position & limit remain unchanged)
        ByteBuffer heapBuf = ByteBuffer.wrap(padded, 5, officialUtf8.length);
        int heapPos = heapBuf.position();
        int heapLimit = heapBuf.limit();
        assertEquals(unicodeUser, ProtoviaJson.fromByteBuffer(heapBuf, User.class));
        assertEquals(heapPos, heapBuf.position());
        assertEquals(heapLimit, heapBuf.limit());

        // fromByteBuffer (direct ByteBuffer with non-zero position, verifying position & limit remain unchanged)
        ByteBuffer directBuf = ByteBuffer.allocateDirect(officialUtf8.length + 6);
        directBuf.put((byte) 'A').put((byte) 'B').put((byte) 'C');
        int directStart = directBuf.position();
        directBuf.put(officialUtf8);
        int directEnd = directBuf.position();
        directBuf.put((byte) 'X').put((byte) 'Y').put((byte) 'Z');
        directBuf.position(directStart).limit(directEnd);
        assertEquals(unicodeUser, ProtoviaJson.fromByteBuffer(directBuf, User.class));
        assertEquals(directStart, directBuf.position());
        assertEquals(directEnd, directBuf.limit());

        // write(OutputStream, T)
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ProtoviaJson.write(out, unicodeUser);
        assertArrayEquals(officialUtf8, out.toByteArray());

        // read(InputStream, Class<T>) including chunked stream delivery
        assertEquals(unicodeUser, ProtoviaJson.read(new ByteArrayInputStream(officialUtf8), User.class));
        try (InputStream chunked = chunkedInputStream(officialUtf8, 3)) {
            assertEquals(unicodeUser, ProtoviaJson.read(chunked, User.class));
        }
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private static User sampleUser() {
        User user = new User();
        user.setName("Ada");
        user.setAge(36);
        user.setScore(-7L);
        user.setTags(List.of("dev", "java"));
        user.setAddress(new Address("Paris", "Rue"));
        user.setScores(Map.of("math", 99));
        user.setStatus(Status.ACTIVE);
        user.setLevel(0);
        user.setRanks(List.of(1, 2, 3));
        user.setUnpacked(List.of(8, 9));
        user.setPayload(new byte[]{1, 2, 3});
        return user;
    }

    private static DynamicMessage buildOfficialAddress(String city, String street) {
        DynamicMessage.Builder b = DynamicMessage.newBuilder(addressDescriptor);
        if (city != null) {
            b.setField(addressDescriptor.findFieldByName("city"), city);
        }
        if (street != null) {
            b.setField(addressDescriptor.findFieldByName("street"), street);
        }
        return b.build();
    }

    private static DynamicMessage buildOfficialUser(User user) {
        DynamicMessage.Builder b = DynamicMessage.newBuilder(userDescriptor);
        if (user.getName() != null) {
            b.setField(userDescriptor.findFieldByName("name"), user.getName());
        }
        b.setField(userDescriptor.findFieldByName("age"), user.getAge());
        b.setField(userDescriptor.findFieldByName("score"), user.getScore());
        if (user.getTags() != null && !user.getTags().isEmpty()) {
            b.setField(userDescriptor.findFieldByName("tags"), user.getTags());
        }
        if (user.getAddress() != null) {
            b.setField(userDescriptor.findFieldByName("address"),
                buildOfficialAddress(user.getAddress().city(), user.getAddress().street()));
        }
        if (user.getScores() != null && !user.getScores().isEmpty()) {
            addDynamicMap(b, "scores", user.getScores());
        }
        if (user.getStatus() != null) {
            b.setField(userDescriptor.findFieldByName("status"),
                statusDescriptor.findValueByNumber(user.getStatus().ordinal()));
        }
        if (user.getLevel() != null) {
            b.setField(userDescriptor.findFieldByName("level"), user.getLevel());
        }
        if (user.getRanks() != null && !user.getRanks().isEmpty()) {
            b.setField(userDescriptor.findFieldByName("ranks"), user.getRanks());
        }
        if (user.getUnpacked() != null && !user.getUnpacked().isEmpty()) {
            b.setField(userDescriptor.findFieldByName("unpacked"), user.getUnpacked());
        }
        if (user.getPayload() != null) {
            b.setField(userDescriptor.findFieldByName("payload"), ByteString.copyFrom(user.getPayload()));
        }
        return b.build();
    }

    private static DynamicMessage buildOfficialAllTypes(JsonAllTypes m) {
        DynamicMessage.Builder b = DynamicMessage.newBuilder(jsonAllTypesDescriptor);
        b.setField(jsonAllTypesDescriptor.findFieldByName("int32_val"), m.getInt32Val());
        b.setField(jsonAllTypesDescriptor.findFieldByName("uint32_val"), m.getUint32Val());
        b.setField(jsonAllTypesDescriptor.findFieldByName("sint32_val"), m.getSint32Val());
        b.setField(jsonAllTypesDescriptor.findFieldByName("fixed32_val"), m.getFixed32Val());
        b.setField(jsonAllTypesDescriptor.findFieldByName("sfixed32_val"), m.getSfixed32Val());
        b.setField(jsonAllTypesDescriptor.findFieldByName("int64_val"), m.getInt64Val());
        b.setField(jsonAllTypesDescriptor.findFieldByName("uint64_val"), m.getUint64Val());
        b.setField(jsonAllTypesDescriptor.findFieldByName("sint64_val"), m.getSint64Val());
        b.setField(jsonAllTypesDescriptor.findFieldByName("fixed64_val"), m.getFixed64Val());
        b.setField(jsonAllTypesDescriptor.findFieldByName("sfixed64_val"), m.getSfixed64Val());
        b.setField(jsonAllTypesDescriptor.findFieldByName("float_val"), m.getFloatVal());
        b.setField(jsonAllTypesDescriptor.findFieldByName("double_val"), m.getDoubleVal());
        b.setField(jsonAllTypesDescriptor.findFieldByName("bool_val"), m.isBoolVal());
        if (m.getStringVal() != null) {
            b.setField(jsonAllTypesDescriptor.findFieldByName("string_val"), m.getStringVal());
        }
        if (m.getBytesVal() != null) {
            b.setField(jsonAllTypesDescriptor.findFieldByName("bytes_val"), ByteString.copyFrom(m.getBytesVal()));
        }
        if (m.getOptInt() != null && m.getOptInt().isPresent()) {
            b.setField(jsonAllTypesDescriptor.findFieldByName("opt_int"), m.getOptInt().get());
        }
        if (m.getOptStr() != null && m.getOptStr().isPresent()) {
            b.setField(jsonAllTypesDescriptor.findFieldByName("opt_str"), m.getOptStr().get());
        }
        if (m.getOptBool() != null) {
            b.setField(jsonAllTypesDescriptor.findFieldByName("opt_bool"), m.getOptBool());
        }
        if (m.getRepeatedStrings() != null && !m.getRepeatedStrings().isEmpty()) {
            b.setField(jsonAllTypesDescriptor.findFieldByName("repeated_strings"), m.getRepeatedStrings());
        }
        if (m.getRepeatedInts() != null && !m.getRepeatedInts().isEmpty()) {
            b.setField(jsonAllTypesDescriptor.findFieldByName("repeated_ints"), m.getRepeatedInts());
        }
        if (m.getRepeatedAddresses() != null && !m.getRepeatedAddresses().isEmpty()) {
            Descriptors.FieldDescriptor addrField = jsonAllTypesDescriptor.findFieldByName("repeated_addresses");
            for (Address addr : m.getRepeatedAddresses()) {
                b.addRepeatedField(addrField, buildOfficialAddress(addr.city(), addr.street()));
            }
        }
        if (m.getRepeatedStatuses() != null && !m.getRepeatedStatuses().isEmpty()) {
            Descriptors.FieldDescriptor statusField = jsonAllTypesDescriptor.findFieldByName("repeated_statuses");
            for (Status s : m.getRepeatedStatuses()) {
                b.addRepeatedField(statusField, statusDescriptor.findValueByNumber(s.ordinal()));
            }
        }
        if (m.getStringIntMap() != null && !m.getStringIntMap().isEmpty()) {
            addDynamicMap(b, "string_int_map", m.getStringIntMap());
        }
        if (m.getInt32StringMap() != null && !m.getInt32StringMap().isEmpty()) {
            addDynamicMap(b, "int32_string_map", m.getInt32StringMap());
        }
        if (m.getInt64StringMap() != null && !m.getInt64StringMap().isEmpty()) {
            addDynamicMap(b, "int64_string_map", m.getInt64StringMap());
        }
        if (m.getUint64StringMap() != null && !m.getUint64StringMap().isEmpty()) {
            addDynamicMap(b, "uint64_string_map", m.getUint64StringMap());
        }
        if (m.getBoolStringMap() != null && !m.getBoolStringMap().isEmpty()) {
            addDynamicMap(b, "bool_string_map", m.getBoolStringMap());
        }
        if (m.getCustomNameField() != null) {
            b.setField(jsonAllTypesDescriptor.findFieldByName("custom_wire_name"), m.getCustomNameField());
        }
        if (m.getTimestampVal() != null) {
            b.setField(jsonAllTypesDescriptor.findFieldByName("timestamp_val"),
                toProtoTimestamp(m.getTimestampVal()));
        }
        if (m.getDurationVal() != null) {
            b.setField(jsonAllTypesDescriptor.findFieldByName("duration_val"),
                toProtoDuration(m.getDurationVal()));
        }
        if (m.getDoubleWrap() != null) {
            b.setField(jsonAllTypesDescriptor.findFieldByName("double_wrap"),
                com.google.protobuf.DoubleValue.of(m.getDoubleWrap().value()));
        }
        if (m.getFloatWrap() != null) {
            b.setField(jsonAllTypesDescriptor.findFieldByName("float_wrap"),
                com.google.protobuf.FloatValue.of(m.getFloatWrap().value()));
        }
        if (m.getInt64Wrap() != null) {
            b.setField(jsonAllTypesDescriptor.findFieldByName("int64_wrap"),
                com.google.protobuf.Int64Value.of(m.getInt64Wrap().value()));
        }
        if (m.getUint64Wrap() != null) {
            b.setField(jsonAllTypesDescriptor.findFieldByName("uint64_wrap"),
                com.google.protobuf.UInt64Value.of(m.getUint64Wrap().value()));
        }
        if (m.getInt32Wrap() != null) {
            b.setField(jsonAllTypesDescriptor.findFieldByName("int32_wrap"),
                com.google.protobuf.Int32Value.of(m.getInt32Wrap().value()));
        }
        if (m.getUint32Wrap() != null) {
            b.setField(jsonAllTypesDescriptor.findFieldByName("uint32_wrap"),
                com.google.protobuf.UInt32Value.of(m.getUint32Wrap().value()));
        }
        if (m.getBoolWrap() != null) {
            b.setField(jsonAllTypesDescriptor.findFieldByName("bool_wrap"),
                com.google.protobuf.BoolValue.of(m.getBoolWrap().value()));
        }
        if (m.getStringWrap() != null) {
            b.setField(jsonAllTypesDescriptor.findFieldByName("string_wrap"),
                com.google.protobuf.StringValue.of(m.getStringWrap().value()));
        }
        if (m.getBytesWrap() != null) {
            b.setField(jsonAllTypesDescriptor.findFieldByName("bytes_wrap"),
                com.google.protobuf.BytesValue.of(ByteString.copyFrom(m.getBytesWrap().value())));
        }
        if (m.getAnyVal() != null) {
            b.setField(jsonAllTypesDescriptor.findFieldByName("any_val"),
                com.google.protobuf.Any.newBuilder()
                    .setTypeUrl(m.getAnyVal().typeUrl())
                    .setValue(ByteString.copyFrom(m.getAnyVal().value()))
                    .build());
        }
        return b.build();
    }

    private static com.google.protobuf.Timestamp toProtoTimestamp(Instant instant) {
        return com.google.protobuf.Timestamp.newBuilder()
            .setSeconds(instant.getEpochSecond())
            .setNanos(instant.getNano())
            .build();
    }

    private static com.google.protobuf.Duration toProtoDuration(Duration duration) {
        long seconds = duration.getSeconds();
        int nanos = duration.getNano();
        if (seconds < 0 && nanos > 0) {
            seconds += 1;
            nanos -= 1_000_000_000;
        }
        return com.google.protobuf.Duration.newBuilder()
            .setSeconds(seconds)
            .setNanos(nanos)
            .build();
    }

    private static void addDynamicMap(DynamicMessage.Builder builder, String fieldName, Map<?, ?> map) {
        Descriptors.FieldDescriptor field = builder.getDescriptorForType().findFieldByName(fieldName);
        Descriptors.Descriptor entryDesc = field.getMessageType();
        Descriptors.FieldDescriptor keyField = entryDesc.findFieldByName("key");
        Descriptors.FieldDescriptor valField = entryDesc.findFieldByName("value");
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            DynamicMessage entryMsg = DynamicMessage.newBuilder(entryDesc)
                .setField(keyField, entry.getKey())
                .setField(valField, entry.getValue())
                .build();
            builder.addRepeatedField(field, entryMsg);
        }
    }

    @SuppressWarnings("unchecked")
    private static <K, V> Map<K, V> readDynamicMap(DynamicMessage msg, String fieldName) {
        Descriptors.FieldDescriptor field = msg.getDescriptorForType().findFieldByName(fieldName);
        Descriptors.Descriptor entryDesc = field.getMessageType();
        Descriptors.FieldDescriptor keyField = entryDesc.findFieldByName("key");
        Descriptors.FieldDescriptor valField = entryDesc.findFieldByName("value");
        Map<K, V> result = new LinkedHashMap<>();
        for (Object item : (List<?>) msg.getField(field)) {
            Message entry = (Message) item;
            result.put((K) entry.getField(keyField), (V) entry.getField(valField));
        }
        return result;
    }

    private static InputStream chunkedInputStream(byte[] data, int maxChunk) {
        return new FilterInputStream(new ByteArrayInputStream(data)) {
            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                return super.read(b, off, Math.min(len, maxChunk));
            }
        };
    }

    private static DescriptorProtos.EnumValueDescriptorProto.Builder enumValue(String name, int number) {
        return DescriptorProtos.EnumValueDescriptorProto.newBuilder()
            .setName(name)
            .setNumber(number);
    }

    private static DescriptorProtos.FieldDescriptorProto.Builder field(
        String name, int number, DescriptorProtos.FieldDescriptorProto.Type type) {
        return DescriptorProtos.FieldDescriptorProto.newBuilder()
            .setName(name)
            .setNumber(number)
            .setType(type)
            .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL);
    }

    private static DescriptorProtos.FieldDescriptorProto.Builder repeated(
        String name, int number, DescriptorProtos.FieldDescriptorProto.Type type) {
        return DescriptorProtos.FieldDescriptorProto.newBuilder()
            .setName(name)
            .setNumber(number)
            .setType(type)
            .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_REPEATED);
    }

    private static DescriptorProtos.FieldDescriptorProto.Builder mapField(
        String name, int number, String entryTypeName) {
        return DescriptorProtos.FieldDescriptorProto.newBuilder()
            .setName(name)
            .setNumber(number)
            .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_REPEATED)
            .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
            .setTypeName(entryTypeName);
    }

    private static DescriptorProtos.DescriptorProto.Builder mapEntry(
        String name,
        DescriptorProtos.FieldDescriptorProto.Type keyType,
        DescriptorProtos.FieldDescriptorProto.Type valueType) {
        return DescriptorProtos.DescriptorProto.newBuilder()
            .setName(name)
            .setOptions(DescriptorProtos.MessageOptions.newBuilder().setMapEntry(true))
            .addField(field("key", 1, keyType))
            .addField(field("value", 2, valueType));
    }
}

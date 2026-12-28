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

import com.google.protobuf.ByteString;
import com.google.protobuf.DescriptorProtos;
import com.google.protobuf.Descriptors;
import com.google.protobuf.DynamicMessage;
import io.github.rawvoid.protovia.ProtoAny;
import io.github.rawvoid.protovia.Protovia;
import io.github.rawvoid.protovia.itest.model.*;
import io.github.rawvoid.protovia.wkt.DurationProtoCodec;
import io.github.rawvoid.protovia.wkt.Int32Value;
import io.github.rawvoid.protovia.wkt.StringValue;
import io.github.rawvoid.protovia.wkt.WrapperProtoCodecs;
import io.github.rawvoid.protovia.wkt.TimestampProtoCodec;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Rawvoid
 */
class OfficialInteropTest {

    private static Descriptors.Descriptor userDescriptor;
    private static Descriptors.Descriptor addressDescriptor;

    @Test
    void protoviaBytesAreReadableByDynamicMessage() throws Exception {
        User user = sample();
        byte[] bytes = Protovia.toBytes(user);
        DynamicMessage parsed = DynamicMessage.parseFrom(userDescriptor, bytes);

        assertEquals("Ada", parsed.getField(userDescriptor.findFieldByName("name")));
        assertEquals(36, parsed.getField(userDescriptor.findFieldByName("age")));
        assertEquals(-7L, parsed.getField(userDescriptor.findFieldByName("score")));
        assertEquals(List.of("dev", "java"), parsed.getField(userDescriptor.findFieldByName("tags")));
        DynamicMessage address = (DynamicMessage) parsed.getField(userDescriptor.findFieldByName("address"));
        assertEquals("Paris", address.getField(addressDescriptor.findFieldByName("city")));
        assertEquals(Status.ACTIVE.ordinal(), ((Descriptors.EnumValueDescriptor)
            parsed.getField(userDescriptor.findFieldByName("status"))).getNumber());
        assertEquals(0, parsed.getField(userDescriptor.findFieldByName("level")));
        assertEquals(List.of(1, 2, 3), parsed.getField(userDescriptor.findFieldByName("ranks")));
        assertEquals(ByteString.copyFrom(new byte[]{1, 2, 3}),
            parsed.getField(userDescriptor.findFieldByName("payload")));
    }

    @Test
    void dynamicMessageBytesAreReadableByProtovia() throws Exception {
        DynamicMessage.Builder builder = DynamicMessage.newBuilder(userDescriptor);
        builder.setField(userDescriptor.findFieldByName("name"), "Ada");
        builder.setField(userDescriptor.findFieldByName("age"), 36);
        builder.setField(userDescriptor.findFieldByName("score"), -7L);
        builder.setField(userDescriptor.findFieldByName("tags"), List.of("dev", "java"));
        DynamicMessage.Builder addr = DynamicMessage.newBuilder(addressDescriptor);
        addr.setField(addressDescriptor.findFieldByName("city"), "Paris");
        addr.setField(addressDescriptor.findFieldByName("street"), "Rue");
        builder.setField(userDescriptor.findFieldByName("address"), addr.build());
        builder.setField(userDescriptor.findFieldByName("status"),
            userDescriptor.findFieldByName("status").getEnumType().findValueByNumber(1));
        builder.setField(userDescriptor.findFieldByName("level"), 0);
        builder.setField(userDescriptor.findFieldByName("ranks"), List.of(1, 2, 3));
        builder.setField(userDescriptor.findFieldByName("unpacked"), List.of(8, 9));
        builder.setField(userDescriptor.findFieldByName("payload"), ByteString.copyFrom(new byte[]{1, 2, 3}));

        Descriptors.Descriptor entry = userDescriptor.findNestedTypeByName("ScoresEntry");
        DynamicMessage math = DynamicMessage.newBuilder(entry)
            .setField(entry.findFieldByName("key"), "math")
            .setField(entry.findFieldByName("value"), 99)
            .build();
        builder.addRepeatedField(userDescriptor.findFieldByName("scores"), math);

        byte[] bytes = builder.build().toByteArray();
        User back = Protovia.fromBytes(bytes, User.class);
        assertEquals("Ada", back.getName());
        assertEquals(36, back.getAge());
        assertEquals(-7L, back.getScore());
        assertEquals(List.of("dev", "java"), back.getTags());
        assertEquals(new Address("Paris", "Rue"), back.getAddress());
        assertEquals(Status.ACTIVE, back.getStatus());
        assertEquals(0, back.getLevel());
        assertEquals(List.of(1, 2, 3), back.getRanks());
        assertEquals(List.of(8, 9), back.getUnpacked());
        assertArrayEquals(new byte[]{1, 2, 3}, back.getPayload());
        assertEquals(99, back.getScores().get("math"));
    }

    @Test
    void timestampAndDurationMatchOfficial() throws Exception {
        Instant at = Instant.parse("2020-01-02T03:04:05.006Z");
        java.time.Duration wait = java.time.Duration.ofSeconds(-1, 500_000_000);

        com.google.protobuf.Timestamp officialTs = com.google.protobuf.Timestamp.newBuilder()
            .setSeconds(at.getEpochSecond())
            .setNanos(at.getNano())
            .build();
        assertArrayEquals(officialTs.toByteArray(), encode(TimestampProtoCodec.INSTANCE, at));
        assertEquals(at, TimestampProtoCodec.INSTANCE.readFrom(
            io.github.rawvoid.protovia.wire.ProtoReader.of(officialTs.toByteArray())));

        com.google.protobuf.Duration officialDur = com.google.protobuf.Duration.parseFrom(
            encode(DurationProtoCodec.INSTANCE, wait));
        assertEquals(wait, DurationProtoCodec.INSTANCE.readFrom(
            io.github.rawvoid.protovia.wire.ProtoReader.of(officialDur.toByteArray())));

        Timed timed = new Timed();
        timed.at = at;
        timed.wait = wait;
        Timed back = Protovia.fromBytes(Protovia.toBytes(timed), Timed.class);
        assertEquals(at, back.at);
        assertEquals(wait, back.wait);
    }

    @Test
    void oneofInteropsWithDynamicMessage() throws Exception {
        DescriptorProtos.DescriptorProto address = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("Address")
            .addField(field("city", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addField(field("street", 2, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .build();
        DescriptorProtos.DescriptorProto contact = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("Contact")
            .addField(field("name", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addOneofDecl(DescriptorProtos.OneofDescriptorProto.newBuilder().setName("target"))
            .addField(field("email", 10, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING)
                .setOneofIndex(0))
            .addField(field("address", 11, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".Address")
                .setOneofIndex(0))
            .build();
        Descriptors.FileDescriptor fd = Descriptors.FileDescriptor.buildFrom(
            DescriptorProtos.FileDescriptorProto.newBuilder()
                .setName("contact.proto")
                .setSyntax("proto3")
                .addMessageType(address)
                .addMessageType(contact)
                .build(),
            new Descriptors.FileDescriptor[0]);
        Descriptors.Descriptor desc = fd.findMessageTypeByName("Contact");
        Descriptors.Descriptor addrDesc = fd.findMessageTypeByName("Address");

        Contact c = new Contact();
        c.name = "Ada";
        c.target = new Email("ada@example.com");
        DynamicMessage parsed = DynamicMessage.parseFrom(desc, Protovia.toBytes(c));
        assertEquals("Ada", parsed.getField(desc.findFieldByName("name")));
        assertEquals("ada@example.com", parsed.getField(desc.findFieldByName("email")));

        DynamicMessage official = DynamicMessage.newBuilder(desc)
            .setField(desc.findFieldByName("name"), "Ada")
            .setField(desc.findFieldByName("address"),
                DynamicMessage.newBuilder(addrDesc)
                    .setField(addrDesc.findFieldByName("city"), "Paris")
                    .setField(addrDesc.findFieldByName("street"), "Rue")
                    .build())
            .build();
        Contact back = Protovia.fromBytes(official.toByteArray(), Contact.class);
        assertEquals("Ada", back.name);
        assertEquals(new Home(new Address("Paris", "Rue")), back.target);
    }

    @Test
    void aliasOneofInteropsWithDynamicMessageAtNumbersOneAndTwo() throws Exception {
        DescriptorProtos.DescriptorProto address = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("Address")
            .addField(field("city", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addField(field("street", 2, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .build();
        DescriptorProtos.DescriptorProto alias = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("Alias")
            .addOneofDecl(DescriptorProtos.OneofDescriptorProto.newBuilder().setName("target"))
            .addField(field("email", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING)
                .setOneofIndex(0))
            .addField(field("address", 2, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".Address")
                .setOneofIndex(0))
            .build();
        Descriptors.FileDescriptor fd = Descriptors.FileDescriptor.buildFrom(
            DescriptorProtos.FileDescriptorProto.newBuilder()
                .setName("alias.proto")
                .setSyntax("proto3")
                .addMessageType(address)
                .addMessageType(alias)
                .build(),
            new Descriptors.FileDescriptor[0]);
        Descriptors.Descriptor desc = fd.findMessageTypeByName("Alias");
        Descriptors.Descriptor addrDesc = fd.findMessageTypeByName("Address");

        Alias sent = new Alias();
        sent.target = new Email("ada@example.com");
        DynamicMessage parsed = DynamicMessage.parseFrom(desc, Protovia.toBytes(sent));
        assertEquals("ada@example.com", parsed.getField(desc.findFieldByName("email")));
        assertFalse(parsed.hasField(desc.findFieldByName("address")));

        DynamicMessage official = DynamicMessage.newBuilder(desc)
            .setField(desc.findFieldByName("address"),
                DynamicMessage.newBuilder(addrDesc)
                    .setField(addrDesc.findFieldByName("city"), "Paris")
                    .setField(addrDesc.findFieldByName("street"), "Rue")
                    .build())
            .build();
        Alias back = Protovia.fromBytes(official.toByteArray(), Alias.class);
        assertEquals(new Home(new Address("Paris", "Rue")), back.target);
    }

    @Test
    void genericOneofInteropsWithDynamicMessage() throws Exception {
        DescriptorProtos.DescriptorProto address = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("Address")
            .addField(field("city", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addField(field("street", 2, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .build();
        DescriptorProtos.DescriptorProto api = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("ApiRS")
            .addField(field("success", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_BOOL))
            .addOneofDecl(DescriptorProtos.OneofDescriptorProto.newBuilder().setName("data"))
            .addField(field("email", 10, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING)
                .setOneofIndex(0))
            .addField(field("address", 11, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".Address")
                .setOneofIndex(0))
            .build();
        Descriptors.FileDescriptor fd = Descriptors.FileDescriptor.buildFrom(
            DescriptorProtos.FileDescriptorProto.newBuilder()
                .setName("apirs.proto")
                .setSyntax("proto3")
                .addMessageType(address)
                .addMessageType(api)
                .build(),
            new Descriptors.FileDescriptor[0]);
        Descriptors.Descriptor desc = fd.findMessageTypeByName("ApiRS");
        Descriptors.Descriptor addrDesc = fd.findMessageTypeByName("Address");

        ApiRS<Target> sent = new ApiRS<>();
        sent.success = true;
        sent.data = new Email("ada@example.com");
        DynamicMessage parsed = DynamicMessage.parseFrom(desc, Protovia.toBytes(sent));
        assertEquals(true, parsed.getField(desc.findFieldByName("success")));
        assertEquals("ada@example.com", parsed.getField(desc.findFieldByName("email")));

        DynamicMessage official = DynamicMessage.newBuilder(desc)
            .setField(desc.findFieldByName("success"), true)
            .setField(desc.findFieldByName("address"),
                DynamicMessage.newBuilder(addrDesc)
                    .setField(addrDesc.findFieldByName("city"), "Paris")
                    .setField(addrDesc.findFieldByName("street"), "Rue")
                    .build())
            .build();
        ApiRS<Target> back = Protovia.fromBytes(official.toByteArray(), ApiRS.class);
        assertTrue(back.success);
        assertEquals(new Home(new Address("Paris", "Rue")), back.data);
    }

    @Test
    void oneofUnknownEnumInteropsWithDynamicMessage() throws Exception {
        DescriptorProtos.EnumDescriptorProto kind = DescriptorProtos.EnumDescriptorProto.newBuilder()
            .setName("Kind")
            .addValue(DescriptorProtos.EnumValueDescriptorProto.newBuilder().setName("UNSPECIFIED").setNumber(0))
            .addValue(DescriptorProtos.EnumValueDescriptorProto.newBuilder().setName("ALPHA").setNumber(1))
            .addValue(DescriptorProtos.EnumValueDescriptorProto.newBuilder().setName("BETA").setNumber(99))
            .build();
        DescriptorProtos.DescriptorProto picker = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("KindPicker")
            .addOneofDecl(DescriptorProtos.OneofDescriptorProto.newBuilder().setName("choice"))
            .addField(field("kind", 10, DescriptorProtos.FieldDescriptorProto.Type.TYPE_ENUM)
                .setTypeName(".Kind")
                .setOneofIndex(0))
            .addField(field("label", 11, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING)
                .setOneofIndex(0))
            .build();
        Descriptors.FileDescriptor fd = Descriptors.FileDescriptor.buildFrom(
            DescriptorProtos.FileDescriptorProto.newBuilder()
                .setName("kind.proto")
                .setSyntax("proto3")
                .addEnumType(kind)
                .addMessageType(picker)
                .build(),
            new Descriptors.FileDescriptor[0]);
        Descriptors.Descriptor desc = fd.findMessageTypeByName("KindPicker");
        Descriptors.EnumDescriptor kindDesc = fd.findEnumTypeByName("Kind");

        DynamicMessage official = DynamicMessage.newBuilder(desc)
            .setField(desc.findFieldByName("kind"), kindDesc.findValueByNumber(99))
            .build();
        KindPicker captured = Protovia.fromBytes(official.toByteArray(), KindPicker.class);
        assertNull(captured.choice);
        DynamicMessage parsed = DynamicMessage.parseFrom(desc, Protovia.toBytes(captured));
        assertEquals(99, ((Descriptors.EnumValueDescriptor) parsed.getField(desc.findFieldByName("kind"))).getNumber());
    }

    @Test
    void unknownFieldsSurviveDynamicMessage() throws Exception {
        Envelope env = new Envelope();
        env.name = "Ada";
        byte[] base = Protovia.toBytes(env);

        DescriptorProtos.DescriptorProto extra = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("Envelope")
            .addField(field("name", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addField(field("secret", 15, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32))
            .build();
        Descriptors.FileDescriptor fd = Descriptors.FileDescriptor.buildFrom(
            DescriptorProtos.FileDescriptorProto.newBuilder()
                .setName("envelope.proto")
                .setSyntax("proto3")
                .addMessageType(extra)
                .build(),
            new Descriptors.FileDescriptor[0]);
        Descriptors.Descriptor desc = fd.findMessageTypeByName("Envelope");

        DynamicMessage richer = DynamicMessage.newBuilder(desc)
            .setField(desc.findFieldByName("name"), "Ada")
            .setField(desc.findFieldByName("secret"), 99)
            .build();
        Envelope captured = Protovia.fromBytes(richer.toByteArray(), Envelope.class);
        assertEquals("Ada", captured.name);
        DynamicMessage parsed = DynamicMessage.parseFrom(desc, Protovia.toBytes(captured));
        assertEquals(99, parsed.getField(desc.findFieldByName("secret")));
        assertEquals(base.length < Protovia.toBytes(captured).length, true);
    }

    @Test
    void inheritedAccountInteropsWithDynamicMessage() throws Exception {
        DescriptorProtos.DescriptorProto account = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("Account")
            .addField(field("id", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT64))
            .addField(field("created_at", 2, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT64))
            .addField(field("name", 16, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .build();
        Descriptors.FileDescriptor fd = Descriptors.FileDescriptor.buildFrom(
            DescriptorProtos.FileDescriptorProto.newBuilder()
                .setName("account.proto")
                .setSyntax("proto3")
                .addMessageType(account)
                .build(),
            new Descriptors.FileDescriptor[0]);
        Descriptors.Descriptor desc = fd.findMessageTypeByName("Account");

        Instant created = Instant.parse("2020-01-02T03:04:05.006Z");
        Account sent = new Account();
        sent.id = 7;
        sent.createdAt = created;
        sent.name = "Ada";
        DynamicMessage parsed = DynamicMessage.parseFrom(desc, Protovia.toBytes(sent));
        assertEquals(7L, parsed.getField(desc.findFieldByName("id")));
        assertEquals(created.toEpochMilli(), parsed.getField(desc.findFieldByName("created_at")));
        assertEquals("Ada", parsed.getField(desc.findFieldByName("name")));

        DynamicMessage official = DynamicMessage.newBuilder(desc)
            .setField(desc.findFieldByName("id"), 7L)
            .setField(desc.findFieldByName("created_at"), created.toEpochMilli())
            .setField(desc.findFieldByName("name"), "Ada")
            .build();
        Account back = Protovia.fromBytes(official.toByteArray(), Account.class);
        assertEquals(7, back.id);
        assertEquals(created, back.createdAt);
        assertEquals("Ada", back.name);
    }

    @Test
    void anyPacksInstantAgainstOfficial() throws Exception {
        Instant at = Instant.parse("2020-01-02T03:04:05.006Z");
        ProtoAny packed = Protovia.pack(at);
        com.google.protobuf.Any official = com.google.protobuf.Any.parseFrom(Protovia.toBytes(packed));
        assertEquals("type.googleapis.com/google.protobuf.Timestamp", official.getTypeUrl());
        com.google.protobuf.Timestamp ts = official.unpack(com.google.protobuf.Timestamp.class);
        assertEquals(at.getEpochSecond(), ts.getSeconds());
        assertEquals(at.getNano(), ts.getNanos());

        com.google.protobuf.Any officialPack = com.google.protobuf.Any.pack(
            com.google.protobuf.Timestamp.newBuilder()
                .setSeconds(at.getEpochSecond())
                .setNanos(at.getNano())
                .build());
        ProtoAny back = Protovia.fromBytes(officialPack.toByteArray(), ProtoAny.class);
        assertTrue(back.is(Protovia.codec(Instant.class)));
        assertEquals(at, Protovia.unpack(back, Instant.class));
    }

    @Test
    void anyPacksUserAgainstDynamicMessage() throws Exception {
        User user = sample();
        ProtoAny packed = Protovia.pack(user);
        assertEquals("type.googleapis.com/io.github.rawvoid.protovia.itest.model.User", packed.typeUrl());
        assertEquals(user, Protovia.unpack(packed, User.class));

        com.google.protobuf.Any official = com.google.protobuf.Any.parseFrom(Protovia.toBytes(packed));
        assertEquals("type.googleapis.com/io.github.rawvoid.protovia.itest.model.User", official.getTypeUrl());
        DynamicMessage parsed = DynamicMessage.parseFrom(userDescriptor, official.getValue().toByteArray());
        assertEquals("Ada", parsed.getField(userDescriptor.findFieldByName("name")));

        DynamicMessage officialUser = DynamicMessage.parseFrom(userDescriptor, Protovia.toBytes(user));
        com.google.protobuf.Any officialPack = com.google.protobuf.Any.pack(officialUser);
        User back = Protovia.unpack(Protovia.fromBytes(officialPack.toByteArray(), ProtoAny.class), User.class);
        assertEquals("Ada", back.getName());
        assertEquals(36, back.getAge());
    }

    @Test
    void wrappersMatchOfficial() throws Exception {
        assertArrayEquals(
            com.google.protobuf.Int32Value.of(42).toByteArray(),
            encode(WrapperProtoCodecs.INT32, new Int32Value(42)));
        assertEquals(0, encode(WrapperProtoCodecs.INT32, new Int32Value(0)).length);
        assertEquals(
            42,
            com.google.protobuf.Int32Value.parseFrom(
                encode(WrapperProtoCodecs.INT32, new Int32Value(42))).getValue());
        assertEquals(
            new Int32Value(-7),
            WrapperProtoCodecs.INT32.readFrom(io.github.rawvoid.protovia.wire.ProtoReader.of(
                com.google.protobuf.Int32Value.of(-7).toByteArray())));

        assertArrayEquals(
            com.google.protobuf.StringValue.of("hi").toByteArray(),
            encode(WrapperProtoCodecs.STRING, new StringValue("hi")));

        Carrier carrier = new Carrier();
        carrier.name = "box";
        carrier.count = new Int32Value(0);
        carrier.extra = Protovia.pack(new Int32Value(7));
        byte[] bytes = Protovia.toBytes(carrier);
        // field 3 Int32Value(0) is present as an empty nested message: tag 0x1A, length 0
        assertTrue(indexOf(bytes, new byte[]{0x1A, 0x00}) >= 0);

        com.google.protobuf.Any officialAny = com.google.protobuf.Any.parseFrom(
            Protovia.toBytes(carrier.extra));
        assertEquals(7, officialAny.unpack(com.google.protobuf.Int32Value.class).getValue());

        Carrier back = Protovia.fromBytes(bytes, Carrier.class);
        assertEquals("box", back.name);
        assertEquals(new Int32Value(0), back.count);
        assertEquals(new Int32Value(7), Protovia.unpack(back.extra, Int32Value.class));
        assertFalse(back.extra.is(WrapperProtoCodecs.STRING));
    }

    @Test
    void emptyMessageInteroperable() throws Exception {
        byte[] empty = Protovia.toBytes(new User());
        DynamicMessage parsed = DynamicMessage.parseFrom(userDescriptor, empty);
        assertTrue(parsed.getUnknownFields().asMap().isEmpty());
        User back = Protovia.fromBytes(DynamicMessage.newBuilder(userDescriptor).build().toByteArray(), User.class);
        assertEquals(0, back.getAge());
    }

    @BeforeAll
    static void descriptors() throws Exception {
        DescriptorProtos.DescriptorProto address = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("Address")
            .addField(field("city", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addField(field("street", 2, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .build();

        DescriptorProtos.EnumDescriptorProto status = DescriptorProtos.EnumDescriptorProto.newBuilder()
            .setName("Status")
            .addValue(DescriptorProtos.EnumValueDescriptorProto.newBuilder().setName("UNKNOWN").setNumber(0))
            .addValue(DescriptorProtos.EnumValueDescriptorProto.newBuilder().setName("ACTIVE").setNumber(1))
            .addValue(DescriptorProtos.EnumValueDescriptorProto.newBuilder().setName("BANNED").setNumber(2))
            .build();

        DescriptorProtos.DescriptorProto.Builder user = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("User")
            .addField(field("name", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addField(field("age", 2, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32))
            .addField(field("score", 3, DescriptorProtos.FieldDescriptorProto.Type.TYPE_SINT64))
            .addField(repeated("tags", 4, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addField(field("address", 5, DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".io.github.rawvoid.protovia.itest.model.Address"))
            .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName("scores")
                .setNumber(6)
                .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_REPEATED)
                .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".io.github.rawvoid.protovia.itest.model.User.ScoresEntry"))
            .addField(field("status", 7, DescriptorProtos.FieldDescriptorProto.Type.TYPE_ENUM)
                .setTypeName(".io.github.rawvoid.protovia.itest.model.Status"))
            .addField(field("level", 8, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32)
                .setProto3Optional(true))
            .addField(repeated("ranks", 9, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32))
            .addField(repeated("unpacked", 10, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32)
                .setOptions(DescriptorProtos.FieldOptions.newBuilder().setPacked(false)))
            .addField(field("payload", 11, DescriptorProtos.FieldDescriptorProto.Type.TYPE_BYTES))
            .addNestedType(DescriptorProtos.DescriptorProto.newBuilder()
                .setName("ScoresEntry")
                .setOptions(DescriptorProtos.MessageOptions.newBuilder().setMapEntry(true))
                .addField(field("key", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
                .addField(field("value", 2, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32)));

        DescriptorProtos.FileDescriptorProto file = DescriptorProtos.FileDescriptorProto.newBuilder()
            .setName("user.proto")
            .setSyntax("proto3")
            .setPackage("io.github.rawvoid.protovia.itest.model")
            .addMessageType(address)
            .addMessageType(user)
            .addEnumType(status)
            .build();

        Descriptors.FileDescriptor fd = Descriptors.FileDescriptor.buildFrom(file, new Descriptors.FileDescriptor[0]);
        addressDescriptor = fd.findMessageTypeByName("Address");
        userDescriptor = fd.findMessageTypeByName("User");
    }

    private static <T> byte[] encode(io.github.rawvoid.protovia.ProtoCodec<T> codec, T value) {
        int size = codec.computeSize(value);
        io.github.rawvoid.protovia.wire.ProtoWriter w =
            io.github.rawvoid.protovia.wire.ProtoWriter.of(size);
        codec.writeTo(w, value);
        return w.finish();
    }

    private static User sample() {
        User user = new User();
        user.setName("Ada");
        user.setAge(36);
        user.setScore(-7);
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

    private static int indexOf(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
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
}

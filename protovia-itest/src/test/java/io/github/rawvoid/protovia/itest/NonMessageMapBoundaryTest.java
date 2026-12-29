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
import io.github.rawvoid.protovia.ProtoCodec;
import io.github.rawvoid.protovia.Protovia;
import io.github.rawvoid.protovia.itest.model.CountingBytesVal;
import io.github.rawvoid.protovia.itest.model.CountingBytesValAdapter;
import io.github.rawvoid.protovia.itest.model.CountingKey;
import io.github.rawvoid.protovia.itest.model.CountingKeyAdapter;
import io.github.rawvoid.protovia.itest.model.CountingStringVal;
import io.github.rawvoid.protovia.itest.model.CountingStringValAdapter;
import io.github.rawvoid.protovia.itest.model.CountingU64Key;
import io.github.rawvoid.protovia.itest.model.CountingU64KeyAdapter;
import io.github.rawvoid.protovia.itest.model.DeterministicAndAdaptedMaps;
import io.github.rawvoid.protovia.itest.model.FlatNonMessageMaps;
import io.github.rawvoid.protovia.itest.model.FlatNonStringMaps;
import io.github.rawvoid.protovia.itest.model.NegativeEnum;
import io.github.rawvoid.protovia.runtime.GeneratedProtoCodec;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end boundary round-trip and {@code protobuf-java} interoperability tests for non-message
 * maps (pure scalar/enum, {@code bytes}/{@code ByteBuffer}, {@code String}, deterministic, and
 * adapted maps), including exact entry-length varint boundaries ({@code 0, 127, 128, 16383, 16384})
 * with ASCII and CJK content.
 *
 * @author Rawvoid
 */
class NonMessageMapBoundaryTest {

    private static Descriptors.Descriptor flatMapsDescriptor;
    private static Descriptors.Descriptor flatNonStringDescriptor;

    @BeforeAll
    static void buildDescriptor() throws Exception {
        DescriptorProtos.EnumDescriptorProto negEnum = DescriptorProtos.EnumDescriptorProto.newBuilder()
            .setName("NegativeEnum")
            .addValue(DescriptorProtos.EnumValueDescriptorProto.newBuilder().setName("ZERO").setNumber(0))
            .addValue(DescriptorProtos.EnumValueDescriptorProto.newBuilder().setName("POSITIVE").setNumber(1))
            .addValue(DescriptorProtos.EnumValueDescriptorProto.newBuilder().setName("NEGATIVE_ONE").setNumber(-1))
            .addValue(DescriptorProtos.EnumValueDescriptorProto.newBuilder()
                .setName("MIN_VALUE").setNumber(Integer.MIN_VALUE))
            .build();

        DescriptorProtos.DescriptorProto.Builder msg = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("FlatNonMessageMaps");

        addMapField(msg, "int_long", "IntLongEntry", 1,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32, null,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT64, null);
        addMapField(msg, "int_enum", "IntEnumEntry", 2,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32, null,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_ENUM, ".NegativeEnum");
        addMapField(msg, "long_bytes", "LongBytesEntry", 3,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT64, null,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_BYTES, null);
        addMapField(msg, "str_str", "StrStrEntry", 4,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING, null,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING, null);
        addMapField(msg, "str_double", "StrDoubleEntry", 5,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING, null,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_DOUBLE, null);
        addMapField(msg, "int_str", "IntStrEntry", 6,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32, null,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING, null);
        addMapField(msg, "str_bytes", "StrBytesEntry", 7,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING, null,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_BYTES, null);
        addMapField(msg, "str_buffers", "StrBuffersEntry", 8,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING, null,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_BYTES, null);
        msg.addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
            .setName("trailer")
            .setNumber(9)
            .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL)
            .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING));

        DescriptorProtos.DescriptorProto.Builder nonStringMsg = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("FlatNonStringMaps");
        addMapField(nonStringMsg, "int_long", "IntLongEntry", 1,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32, null,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT64, null);
        addMapField(nonStringMsg, "int_enum", "IntEnumEntry", 2,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32, null,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_ENUM, ".NegativeEnum");
        addMapField(nonStringMsg, "long_bytes", "LongBytesEntry", 3,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT64, null,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_BYTES, null);
        addMapField(nonStringMsg, "int_buffers", "IntBuffersEntry", 4,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32, null,
            DescriptorProtos.FieldDescriptorProto.Type.TYPE_BYTES, null);
        nonStringMsg.addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
            .setName("trailer")
            .setNumber(5)
            .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL)
            .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING));

        DescriptorProtos.FileDescriptorProto fileProto = DescriptorProtos.FileDescriptorProto.newBuilder()
            .setName("flat_maps.proto")
            .setSyntax("proto3")
            .addEnumType(negEnum)
            .addMessageType(msg)
            .addMessageType(nonStringMsg)
            .build();
        Descriptors.FileDescriptor fileDesc = Descriptors.FileDescriptor.buildFrom(
            fileProto, new Descriptors.FileDescriptor[0]);
        flatMapsDescriptor = fileDesc.findMessageTypeByName("FlatNonMessageMaps");
        flatNonStringDescriptor = fileDesc.findMessageTypeByName("FlatNonStringMaps");
    }

    @Test
    void pureScalarEnumBytesAndDoubleMapsMatchProtobufJavaWithCorrectSizeCachePolicy() throws Exception {
        GeneratedProtoCodec<FlatNonStringMaps> nonStringCodec =
            (GeneratedProtoCodec<FlatNonStringMaps>) Protovia.codec(FlatNonStringMaps.class);
        assertFalse(nonStringCodec.needsSizeCache(), "FlatNonStringMaps must skip SizeCache");

        GeneratedProtoCodec<FlatNonMessageMaps> codec =
            (GeneratedProtoCodec<FlatNonMessageMaps>) Protovia.codec(FlatNonMessageMaps.class);
        assertTrue(codec.needsSizeCache(), "FlatNonMessageMaps with String maps must use SizeCache");

        // Exercise SizeCache-bypassed non-String maps directly on FlatNonStringMaps.
        FlatNonStringMaps nonString = new FlatNonStringMaps();
        nonString.intLong.put(-1, Long.MAX_VALUE);
        nonString.intLong.put(Integer.MIN_VALUE, Long.MIN_VALUE);
        nonString.intEnum.put(-1, NegativeEnum.NEGATIVE_ONE);
        nonString.intEnum.put(Integer.MIN_VALUE, NegativeEnum.MIN_VALUE);
        nonString.longBytes.put(42L, new byte[]{1, 2, 3, 4});
        nonString.longBytes.put(-1L, filledBytes(128));
        nonString.intBuffers.put(7, ByteBuffer.wrap(new byte[]{9, 8, 7}));
        nonString.trailer = "ns-end";
        byte[] nonStringBytes = nonStringCodec.toBytes(nonString);
        assertArrayEquals(buildOfficialNonString(nonString).toByteArray(), nonStringBytes);
        FlatNonStringMaps nonStringBack = nonStringCodec.fromBytes(nonStringBytes);
        assertEquals(nonString.intLong, nonStringBack.intLong);
        assertEquals(nonString.intEnum, nonStringBack.intEnum);
        assertArrayEquals(nonString.longBytes.get(42L), nonStringBack.longBytes.get(42L));
        assertArrayEquals(nonString.longBytes.get(-1L), nonStringBack.longBytes.get(-1L));
        assertArrayEquals(new byte[]{9, 8, 7}, remaining(nonStringBack.intBuffers.get(7)));
        assertEquals("ns-end", nonStringBack.trailer);

        FlatNonMessageMaps msg = new FlatNonMessageMaps();
        // Pure scalar map: negative int32 (10B varint), MIN/MAX int64 (up to 22B max entry).
        msg.intLong.put(-1, Long.MAX_VALUE);
        msg.intLong.put(Integer.MIN_VALUE, Long.MIN_VALUE);
        msg.intLong.put(1, -1L);
        // Pure scalar/enum map: negative int32 key (11B) + negative enum value (11B) == 22B max entry!
        msg.intEnum.put(-1, NegativeEnum.NEGATIVE_ONE);
        msg.intEnum.put(Integer.MIN_VALUE, NegativeEnum.MIN_VALUE);
        msg.intEnum.put(7, NegativeEnum.POSITIVE);
        // Map<Long, byte[]>
        msg.longBytes.put(42L, new byte[]{1, 2, 3, 4});
        msg.longBytes.put(Long.MAX_VALUE, filledBytes(125));
        msg.longBytes.put(-1L, filledBytes(128));
        // Map<String, Double>
        msg.strDouble.put("cpu", 99.5);
        msg.strDouble.put("指标", -0.25);
        // Map<String, ByteBuffer>
        msg.strBuffers.put("buf", ByteBuffer.wrap(new byte[]{9, 8, 7}));
        msg.trailer = "end";

        byte[] protoviaBytes = codec.toBytes(msg);

        // Verify exact-buffer direct writeTo matches identically.
        ProtoWriter direct = ProtoWriter.of(codec.computeSize(msg));
        codec.writeTo(direct, msg);
        assertArrayEquals(protoviaBytes, direct.finish());

        // Verify protobuf-java DynamicMessage produces byte-for-byte identical bytes for non-default entries.
        DynamicMessage official = buildOfficial(msg);
        assertArrayEquals(official.toByteArray(), protoviaBytes);

        // Verify bidirectional decode parity.
        DynamicMessage parsedOfficial = DynamicMessage.parseFrom(flatMapsDescriptor, protoviaBytes);
        assertEquals(official, parsedOfficial);

        FlatNonMessageMaps back = codec.fromBytes(official.toByteArray());
        assertEquals(msg.intLong, back.intLong);
        assertEquals(msg.intEnum, back.intEnum);
        assertEquals(msg.longBytes.keySet(), back.longBytes.keySet());
        for (Map.Entry<Long, byte[]> e : msg.longBytes.entrySet()) {
            assertArrayEquals(e.getValue(), back.longBytes.get(e.getKey()));
        }
        assertEquals(msg.strDouble, back.strDouble);
        assertArrayEquals(new byte[]{9, 8, 7}, remaining(back.strBuffers.get("buf")));
        assertEquals("end", back.trailer);
    }

    @Test
    void exactMapEntryLengthBoundariesZeroOne127_128_16383_16384AsciiAndCjk() throws Exception {
        // 1. SizeCache-bypassed non-String Map<Long, byte[]> & Map<Integer, ByteBuffer> exact length boundaries:
        //    0B, 1B payload (3B entry), 2B min scalar, 22B max scalar, 127B, 128B, 16383B, 16384B, 16390B.
        assertNonStringBytesBoundary(0L, new byte[0], 0, false);
        assertNonStringBytesBoundary(0L, new byte[]{0x7f}, 3, false); // 1B bytes payload
        assertNonStringBytesBoundary(1L, filledBytes(123), 127, true); // 2 + (1+1+123) == 127B
        assertNonStringBytesBoundary(1L, filledBytes(124), 128, true); // 2 + (1+1+124) == 128B
        assertNonStringBytesBoundary(1L, filledBytes(16378), 16383, true); // 2 + (1+2+16378) == 16383B
        assertNonStringBytesBoundary(1L, filledBytes(16379), 16384, true); // 2 + (1+2+16379) == 16384B
        assertNonStringBytesBoundary(1L, filledBytes(16384), 16390, true); // 2 + (1+3+16384) == 16390B
        assertNonStringBufferBoundary(1, filledBytes(123), 127);
        assertNonStringBufferBoundary(1, filledBytes(124), 128);

        // 2. Entry payload == 0 bytes on String map (default empty key & value omitted on wire).
        assertEntryPayloadSizeAndInterop("", "", 0, false);

        // 3. Smallest non-empty scalar entry (2B: key=1, val=0) & 1-byte string/bytes payload.
        assertScalarEntryPayloadSize(1, 0L, 2);
        assertScalarEntryPayloadSize(-1, -1L, 22);
        assertBytesEntryPayloadSize(0L, new byte[]{0x7f}, 3); // 1B bytes payload
        assertEntryPayloadSizeAndInterop("", "a", 3, false);  // 1B string payload

        // 3. Exact 127 bytes (max 1-byte varint entry length): ASCII, CJK at exact kLen+vLen==41, and mixed.
        assertEntryPayloadSizeAndInterop("k", "a".repeat(122), 127, true);
        assertEntryPayloadSizeAndInterop("a".repeat(20), "b".repeat(103), 127, true);
        assertEntryPayloadSizeAndInterop("键", "中".repeat(40), 127, true); // kLen=1, vLen=40 -> kLen+vLen=41, 5+122=127

        // 4. Exact 128 bytes (first 2-byte varint entry length): ASCII and CJK (kLen+vLen==42).
        assertEntryPayloadSizeAndInterop("k", "a".repeat(123), 128, true);
        assertEntryPayloadSizeAndInterop("键a", "中".repeat(40), 128, true); // kLen=2, vLen=40 -> kLen+vLen=42, 6+122=128
        assertEntryPayloadSizeAndInterop("键一", "中".repeat(40), 130, true); // pure CJK > 128B

        // 5. Exact 16383 bytes (max 2-byte varint entry length): ASCII and CJK.
        assertEntryPayloadSizeAndInterop("k", "a".repeat(16377), 16383, true);
        assertEntryPayloadSizeAndInterop("键", "中".repeat(5458) + "x", 16383, true);

        // 6. Exact 16384 bytes (first 3-byte varint entry length): ASCII and CJK.
        assertEntryPayloadSizeAndInterop("k", "a".repeat(16378), 16384, true);
        assertEntryPayloadSizeAndInterop("键", "中".repeat(5458) + "xy", 16384, true);

        // 7. String value itself >= 16384 bytes (3-byte string length varint + 3-byte entry length varint).
        assertEntryPayloadSizeAndInterop("k", "a".repeat(16384), 16391, true);

        // 8. Map<String, Double>, Map<Integer, String>, Map<String, byte[]> across exact 127 / 128 boundaries.
        assertStrDoubleBoundary("中".repeat(38), 1.5, 125); // kLen == 38
        assertStrDoubleBoundary("a".repeat(116), 1.5, 127); // exact 127B
        assertStrDoubleBoundary("中".repeat(39), 1.5, 128); // kLen == 39, exact 128B

        assertIntStrBoundary(-1, "中".repeat(38), 127);     // 11B + 116B == 127B (vLen == 38)
        assertIntStrBoundary(-1, "中".repeat(38) + "a", 128); // 11B + 117B == 128B (vLen == 39)
        assertIntStrBoundary(1, "a".repeat(123), 127);      // 2B + 125B == 127B
        assertIntStrBoundary(1, "a".repeat(124), 128);      // 2B + 126B == 128B

        assertStrBytesBoundary("中".repeat(10), filledBytes(93), 127); // 32B + 95B == 127B
        assertStrBytesBoundary("中".repeat(10), filledBytes(94), 128); // 32B + 96B == 128B
        assertStrBytesBoundary("k", filledBytes(16377), 16383);
        assertStrBytesBoundary("k", filledBytes(16378), 16384);
    }

    @Test
    void deterministicAndAdaptedMapsInvokeToWireExactlyOnceAndRoundTrip() {
        DeterministicAndAdaptedMaps msg = new DeterministicAndAdaptedMaps();
        msg.detStrStr.put("键二", "值二");
        msg.detStrStr.put("键一", "值一");
        msg.detStrStr.put("长键", "中".repeat(50));

        msg.detIntLong.put(2, 200L);
        msg.detIntLong.put(-1, Long.MAX_VALUE);

        msg.adaptedStrBytes.put(new CountingStringVal("ak1"), new CountingBytesVal(new byte[]{1, 2}));
        msg.adaptedStrBytes.put(new CountingStringVal("ak2"), new CountingBytesVal(filledBytes(130)));

        msg.adaptedDetStr.put(new CountingKey("dk2"), "v2");
        msg.adaptedDetStr.put(new CountingKey("dk1"), "中".repeat(45));

        msg.adaptedNumEnum.put(new CountingU64Key(10L), NegativeEnum.NEGATIVE_ONE);
        msg.adaptedNumEnum.put(new CountingU64Key(-1L), NegativeEnum.POSITIVE);

        CountingStringValAdapter.reset();
        CountingBytesValAdapter.reset();
        CountingKeyAdapter.reset();
        CountingU64KeyAdapter.reset();

        byte[] encoded = Protovia.toBytes(msg);
        // Reference-wire and deterministic pre-adapted maps must call toWire exactly once per entry!
        assertEquals(2, CountingStringValAdapter.toWireCalls(), "adapted STRING map key toWire must run 1x");
        assertEquals(2, CountingBytesValAdapter.toWireCalls(), "adapted BYTES map value toWire must run 1x");
        assertEquals(2, CountingKeyAdapter.toWireCalls(), "deterministic adapted map key toWire must run 1x");
        // Non-object-cached numeric adapter runs once in computeSize and once in writeTo (never twice in writeTo).
        assertEquals(4, CountingU64KeyAdapter.toWireCalls(), "numeric adapter toWire must run 1x size + 1x write");

        // Verify deterministic ordering is stable regardless of insertion order.
        DeterministicAndAdaptedMaps reordered = new DeterministicAndAdaptedMaps();
        reordered.detStrStr.put("长键", "中".repeat(50));
        reordered.detStrStr.put("键一", "值一");
        reordered.detStrStr.put("键二", "值二");
        reordered.detIntLong.put(-1, Long.MAX_VALUE);
        reordered.detIntLong.put(2, 200L);
        reordered.adaptedStrBytes.putAll(msg.adaptedStrBytes);
        reordered.adaptedDetStr.put(new CountingKey("dk1"), "中".repeat(45));
        reordered.adaptedDetStr.put(new CountingKey("dk2"), "v2");
        reordered.adaptedNumEnum.putAll(msg.adaptedNumEnum);
        assertArrayEquals(encoded, Protovia.toBytes(reordered));

        DeterministicAndAdaptedMaps back = Protovia.fromBytes(encoded, DeterministicAndAdaptedMaps.class);
        assertEquals(msg.detStrStr, back.detStrStr);
        assertEquals(msg.detIntLong, back.detIntLong);
        assertEquals(msg.adaptedStrBytes, back.adaptedStrBytes);
        assertEquals(msg.adaptedDetStr, back.adaptedDetStr);
        assertEquals(msg.adaptedNumEnum, back.adaptedNumEnum);
    }

    private static void assertEntryPayloadSizeAndInterop(
        String key, String value, int expectedPayloadBytes, boolean exactOfficialBytes) throws Exception {
        for (String trailer : new String[]{null, "tail"}) {
            FlatNonMessageMaps msg = new FlatNonMessageMaps();
            msg.strStr.put(key, value);
            msg.trailer = trailer;

            byte[] wire = Protovia.toBytes(msg);
            assertEquals(expectedPayloadBytes, readFirstMapEntryLength(wire, 4),
                "unexpected entry payload size for kLen=" + key.length() + ", vLen=" + value.length());

            FlatNonMessageMaps back = Protovia.fromBytes(wire, FlatNonMessageMaps.class);
            assertEquals(msg.strStr, back.strStr);
            assertEquals(trailer, back.trailer);

            DynamicMessage parsedOfficial = DynamicMessage.parseFrom(flatMapsDescriptor, wire);
            DynamicMessage expectedOfficial = buildOfficial(msg);
            assertEquals(expectedOfficial, parsedOfficial);
            if (exactOfficialBytes) {
                assertArrayEquals(expectedOfficial.toByteArray(), wire);
            }
        }
    }

    private static void assertScalarEntryPayloadSize(int key, long value, int expectedPayloadBytes) throws Exception {
        FlatNonMessageMaps msg = new FlatNonMessageMaps();
        msg.intLong.put(key, value);
        byte[] wire = Protovia.toBytes(msg);
        assertEquals(expectedPayloadBytes, readFirstMapEntryLength(wire, 1));
        FlatNonMessageMaps back = Protovia.fromBytes(wire, FlatNonMessageMaps.class);
        assertEquals(msg.intLong, back.intLong);
        assertEquals(buildOfficial(msg), DynamicMessage.parseFrom(flatMapsDescriptor, wire));
    }

    private static void assertBytesEntryPayloadSize(long key, byte[] value, int expectedPayloadBytes) throws Exception {
        FlatNonMessageMaps msg = new FlatNonMessageMaps();
        msg.longBytes.put(key, value);
        byte[] wire = Protovia.toBytes(msg);
        assertEquals(expectedPayloadBytes, readFirstMapEntryLength(wire, 3));
        FlatNonMessageMaps back = Protovia.fromBytes(wire, FlatNonMessageMaps.class);
        assertArrayEquals(value, back.longBytes.get(key));
        assertEquals(buildOfficial(msg), DynamicMessage.parseFrom(flatMapsDescriptor, wire));
    }

    private static void assertStrDoubleBoundary(String key, double value, int expectedPayloadBytes) throws Exception {
        for (String trailer : new String[]{null, "t"}) {
            FlatNonMessageMaps msg = new FlatNonMessageMaps();
            msg.strDouble.put(key, value);
            msg.trailer = trailer;
            byte[] wire = Protovia.toBytes(msg);
            assertEquals(expectedPayloadBytes, readFirstMapEntryLength(wire, 5));
            assertArrayEquals(buildOfficial(msg).toByteArray(), wire);
            FlatNonMessageMaps back = Protovia.fromBytes(wire, FlatNonMessageMaps.class);
            assertEquals(msg.strDouble, back.strDouble);
            assertEquals(trailer, back.trailer);
        }
    }

    private static void assertIntStrBoundary(int key, String value, int expectedPayloadBytes) throws Exception {
        for (String trailer : new String[]{null, "t"}) {
            FlatNonMessageMaps msg = new FlatNonMessageMaps();
            msg.intStr.put(key, value);
            msg.trailer = trailer;
            byte[] wire = Protovia.toBytes(msg);
            assertEquals(expectedPayloadBytes, readFirstMapEntryLength(wire, 6));
            assertArrayEquals(buildOfficial(msg).toByteArray(), wire);
            FlatNonMessageMaps back = Protovia.fromBytes(wire, FlatNonMessageMaps.class);
            assertEquals(msg.intStr, back.intStr);
            assertEquals(trailer, back.trailer);
        }
    }

    private static void assertStrBytesBoundary(String key, byte[] value, int expectedPayloadBytes) throws Exception {
        for (String trailer : new String[]{null, "t"}) {
            FlatNonMessageMaps msg = new FlatNonMessageMaps();
            msg.strBytes.put(key, value);
            msg.trailer = trailer;
            byte[] wire = Protovia.toBytes(msg);
            assertEquals(expectedPayloadBytes, readFirstMapEntryLength(wire, 7));
            assertArrayEquals(buildOfficial(msg).toByteArray(), wire);
            FlatNonMessageMaps back = Protovia.fromBytes(wire, FlatNonMessageMaps.class);
            assertArrayEquals(value, back.strBytes.get(key));
            assertEquals(trailer, back.trailer);
        }
    }

    private static void assertNonStringBytesBoundary(
        long key, byte[] value, int expectedPayloadBytes, boolean exactOfficialBytes) throws Exception {
        for (String trailer : new String[]{null, "t"}) {
            FlatNonStringMaps msg = new FlatNonStringMaps();
            msg.longBytes.put(key, value);
            msg.trailer = trailer;
            byte[] wire = Protovia.toBytes(msg);
            assertEquals(expectedPayloadBytes, readFirstMapEntryLength(wire, 3));
            FlatNonStringMaps back = Protovia.fromBytes(wire, FlatNonStringMaps.class);
            assertArrayEquals(value, back.longBytes.get(key));
            assertEquals(trailer, back.trailer);
            DynamicMessage expected = buildOfficialNonString(msg);
            assertEquals(expected, DynamicMessage.parseFrom(flatNonStringDescriptor, wire));
            if (exactOfficialBytes) {
                assertArrayEquals(expected.toByteArray(), wire);
            }
        }
    }

    private static void assertNonStringBufferBoundary(int key, byte[] value, int expectedPayloadBytes)
        throws Exception {
        for (String trailer : new String[]{null, "t"}) {
            FlatNonStringMaps msg = new FlatNonStringMaps();
            msg.intBuffers.put(key, ByteBuffer.wrap(value));
            msg.trailer = trailer;
            byte[] wire = Protovia.toBytes(msg);
            assertEquals(expectedPayloadBytes, readFirstMapEntryLength(wire, 4));
            assertArrayEquals(buildOfficialNonString(msg).toByteArray(), wire);
            FlatNonStringMaps back = Protovia.fromBytes(wire, FlatNonStringMaps.class);
            assertArrayEquals(value, remaining(back.intBuffers.get(key)));
            assertEquals(trailer, back.trailer);
        }
    }

    private static DynamicMessage buildOfficialNonString(FlatNonStringMaps msg) {
        DynamicMessage.Builder b = DynamicMessage.newBuilder(flatNonStringDescriptor);
        addEntries(b, flatNonStringDescriptor, "int_long", "IntLongEntry", msg.intLong, v -> v);
        Descriptors.EnumDescriptor enumDesc = flatNonStringDescriptor.getFile().findEnumTypeByName("NegativeEnum");
        addEntries(b, flatNonStringDescriptor, "int_enum", "IntEnumEntry", msg.intEnum, e -> switch (e) {
            case ZERO -> enumDesc.findValueByNumber(0);
            case POSITIVE -> enumDesc.findValueByNumber(1);
            case NEGATIVE_ONE -> enumDesc.findValueByNumber(-1);
            case MIN_VALUE -> enumDesc.findValueByNumber(Integer.MIN_VALUE);
        });
        addEntries(b, flatNonStringDescriptor, "long_bytes", "LongBytesEntry", msg.longBytes, ByteString::copyFrom);
        addEntries(b, flatNonStringDescriptor, "int_buffers", "IntBuffersEntry", msg.intBuffers,
            buf -> ByteString.copyFrom(remaining(buf)));
        if (msg.trailer != null && !msg.trailer.isEmpty()) {
            b.setField(flatNonStringDescriptor.findFieldByName("trailer"), msg.trailer);
        }
        return b.build();
    }

    private static int readFirstMapEntryLength(byte[] wire, int expectedFieldNumber) {
        ProtoReader reader = ProtoReader.of(wire);
        int tag = reader.readTag();
        assertEquals(expectedFieldNumber, tag >>> 3);
        return reader.readUInt32();
    }

    private static DynamicMessage buildOfficial(FlatNonMessageMaps msg) {
        DynamicMessage.Builder b = DynamicMessage.newBuilder(flatMapsDescriptor);
        addEntries(b, "int_long", "IntLongEntry", msg.intLong, v -> v);
        Descriptors.EnumDescriptor enumDesc = flatMapsDescriptor.getFile().findEnumTypeByName("NegativeEnum");
        addEntries(b, "int_enum", "IntEnumEntry", msg.intEnum, e -> switch (e) {
            case ZERO -> enumDesc.findValueByNumber(0);
            case POSITIVE -> enumDesc.findValueByNumber(1);
            case NEGATIVE_ONE -> enumDesc.findValueByNumber(-1);
            case MIN_VALUE -> enumDesc.findValueByNumber(Integer.MIN_VALUE);
        });
        addEntries(b, "long_bytes", "LongBytesEntry", msg.longBytes, ByteString::copyFrom);
        addEntries(b, "str_str", "StrStrEntry", msg.strStr, v -> v);
        addEntries(b, "str_double", "StrDoubleEntry", msg.strDouble, v -> v);
        addEntries(b, "int_str", "IntStrEntry", msg.intStr, v -> v);
        addEntries(b, "str_bytes", "StrBytesEntry", msg.strBytes, ByteString::copyFrom);
        addEntries(b, "str_buffers", "StrBuffersEntry", msg.strBuffers, buf -> ByteString.copyFrom(remaining(buf)));
        if (msg.trailer != null && !msg.trailer.isEmpty()) {
            b.setField(flatMapsDescriptor.findFieldByName("trailer"), msg.trailer);
        }
        return b.build();
    }

    private static <K, V> void addEntries(
        DynamicMessage.Builder parent,
        String fieldName,
        String entryName,
        Map<K, V> map,
        java.util.function.Function<V, Object> valueMapper) {
        addEntries(parent, flatMapsDescriptor, fieldName, entryName, map, valueMapper);
    }

    private static <K, V> void addEntries(
        DynamicMessage.Builder parent,
        Descriptors.Descriptor owner,
        String fieldName,
        String entryName,
        Map<K, V> map,
        java.util.function.Function<V, Object> valueMapper) {
        if (map == null || map.isEmpty()) {
            return;
        }
        Descriptors.FieldDescriptor field = owner.findFieldByName(fieldName);
        Descriptors.Descriptor entryDesc = owner.findNestedTypeByName(entryName);
        Descriptors.FieldDescriptor keyField = entryDesc.findFieldByName("key");
        Descriptors.FieldDescriptor valField = entryDesc.findFieldByName("value");
        for (Map.Entry<K, V> e : map.entrySet()) {
            DynamicMessage entry = DynamicMessage.newBuilder(entryDesc)
                .setField(keyField, e.getKey())
                .setField(valField, valueMapper.apply(e.getValue()))
                .build();
            parent.addRepeatedField(field, entry);
        }
    }

    private static void addMapField(
        DescriptorProtos.DescriptorProto.Builder parent,
        String fieldName,
        String entryName,
        int number,
        DescriptorProtos.FieldDescriptorProto.Type keyType,
        String keyTypeName,
        DescriptorProtos.FieldDescriptorProto.Type valType,
        String valTypeName) {
        DescriptorProtos.FieldDescriptorProto.Builder kf = DescriptorProtos.FieldDescriptorProto.newBuilder()
            .setName("key")
            .setNumber(1)
            .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL)
            .setType(keyType);
        if (keyTypeName != null) {
            kf.setTypeName(keyTypeName);
        }
        DescriptorProtos.FieldDescriptorProto.Builder vf = DescriptorProtos.FieldDescriptorProto.newBuilder()
            .setName("value")
            .setNumber(2)
            .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL)
            .setType(valType);
        if (valTypeName != null) {
            vf.setTypeName(valTypeName);
        }
        parent.addNestedType(DescriptorProtos.DescriptorProto.newBuilder()
            .setName(entryName)
            .setOptions(DescriptorProtos.MessageOptions.newBuilder().setMapEntry(true))
            .addField(kf)
            .addField(vf));
        parent.addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
            .setName(fieldName)
            .setNumber(number)
            .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_REPEATED)
            .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
            .setTypeName("." + parent.getName() + "." + entryName));
    }

    private static byte[] filledBytes(int len) {
        byte[] out = new byte[len];
        for (int i = 0; i < len; i++) {
            out[i] = (byte) ((i * 31 + 7) & 0xFF);
        }
        return out;
    }

    private static byte[] remaining(ByteBuffer buf) {
        ByteBuffer dup = buf.duplicate();
        byte[] out = new byte[dup.remaining()];
        dup.get(out);
        return out;
    }
}

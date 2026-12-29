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

import com.google.protobuf.DescriptorProtos;
import com.google.protobuf.Descriptors;
import com.google.protobuf.DynamicMessage;
import io.github.rawvoid.protovia.Protovia;
import io.github.rawvoid.protovia.itest.model.BoolOneof;
import io.github.rawvoid.protovia.itest.model.FlagBox;
import io.github.rawvoid.protovia.itest.model.FusedTagScalarModel;
import io.github.rawvoid.protovia.itest.model.LowTagFalseBoolModel;
import io.github.rawvoid.protovia.itest.model.Status;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Byte-for-byte {@code protobuf-java} interoperability and false-bool fidelity tests for fused
 * 1-byte and 2-byte tag scalar writes.
 *
 * @author Rawvoid
 */
class FusedTagWriteInteropTest {

    private static Descriptors.Descriptor fusedDescriptor;
    private static Descriptors.Descriptor lowBoolDescriptor;

    @BeforeAll
    static void buildDescriptors() throws Exception {
        DescriptorProtos.EnumDescriptorProto statusEnum = DescriptorProtos.EnumDescriptorProto.newBuilder()
            .setName("Status")
            .addValue(DescriptorProtos.EnumValueDescriptorProto.newBuilder().setName("UNKNOWN").setNumber(0))
            .addValue(DescriptorProtos.EnumValueDescriptorProto.newBuilder().setName("ACTIVE").setNumber(1))
            .addValue(DescriptorProtos.EnumValueDescriptorProto.newBuilder().setName("BANNED").setNumber(2))
            .build();

        DescriptorProtos.DescriptorProto mapEntry = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("BoolKeyMapEntry")
            .setOptions(DescriptorProtos.MessageOptions.newBuilder().setMapEntry(true))
            .addField(field("key", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_BOOL))
            .addField(field("value", 2, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32))
            .build();

        DescriptorProtos.DescriptorProto.Builder fused = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("FusedTagScalarModel")
            .addNestedType(mapEntry)
            .addOneofDecl(DescriptorProtos.OneofDescriptorProto.newBuilder().setName("oneof_high"))
            .addOneofDecl(DescriptorProtos.OneofDescriptorProto.newBuilder().setName("_opt_bool_low"))
            .addOneofDecl(DescriptorProtos.OneofDescriptorProto.newBuilder().setName("_jopt_bool_low"))
            .addOneofDecl(DescriptorProtos.OneofDescriptorProto.newBuilder().setName("_opt_bool_high"))
            .addOneofDecl(DescriptorProtos.OneofDescriptorProto.newBuilder().setName("_jopt_bool_high"))
            .addOneofDecl(DescriptorProtos.OneofDescriptorProto.newBuilder().setName("_adapted_bool_high"))
            .addField(field("i32_low", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32))
            .addField(field("u32_low", 2, DescriptorProtos.FieldDescriptorProto.Type.TYPE_UINT32))
            .addField(field("s32_low", 3, DescriptorProtos.FieldDescriptorProto.Type.TYPE_SINT32))
            .addField(field("i64_low", 4, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT64))
            .addField(field("u64_low", 5, DescriptorProtos.FieldDescriptorProto.Type.TYPE_UINT64))
            .addField(field("s64_low", 6, DescriptorProtos.FieldDescriptorProto.Type.TYPE_SINT64))
            .addField(field("f32_low", 7, DescriptorProtos.FieldDescriptorProto.Type.TYPE_FIXED32))
            .addField(field("flt_low", 8, DescriptorProtos.FieldDescriptorProto.Type.TYPE_FLOAT))
            .addField(field("f64_low", 9, DescriptorProtos.FieldDescriptorProto.Type.TYPE_FIXED64))
            .addField(field("dbl_low", 10, DescriptorProtos.FieldDescriptorProto.Type.TYPE_DOUBLE))
            .addField(field("prim_bool_low", 11, DescriptorProtos.FieldDescriptorProto.Type.TYPE_BOOL))
            .addField(field("box_bool_low", 12, DescriptorProtos.FieldDescriptorProto.Type.TYPE_BOOL))
            .addField(enumField("enum_low", 13, "Status"))
            .addField(proto3OptionalBool("opt_bool_low", 14, 1))
            .addField(proto3OptionalBool("jopt_bool_low", 15, 2))
            .addField(field("i32_high", 16, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32))
            .addField(field("prim_bool_high", 17, DescriptorProtos.FieldDescriptorProto.Type.TYPE_BOOL))
            .addField(field("box_bool_high", 18, DescriptorProtos.FieldDescriptorProto.Type.TYPE_BOOL))
            .addField(field("f64_high", 19, DescriptorProtos.FieldDescriptorProto.Type.TYPE_FIXED64))
            .addField(field("dbl_high", 20, DescriptorProtos.FieldDescriptorProto.Type.TYPE_DOUBLE))
            .addField(enumField("enum_high", 21, "Status"))
            .addField(proto3OptionalBool("opt_bool_high", 22, 3))
            .addField(proto3OptionalBool("jopt_bool_high", 23, 4))
            .addField(proto3OptionalBool("adapted_bool_high", 24, 5))
            .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName("unpacked_bool_high")
                .setNumber(25)
                .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_REPEATED)
                .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_BOOL)
                .setOptions(DescriptorProtos.FieldOptions.newBuilder().setPacked(false)))
            .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName("bool_key_map")
                .setNumber(26)
                .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_REPEATED)
                .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName("BoolKeyMapEntry"))
            .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName("packed_ints_high")
                .setNumber(27)
                .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_REPEATED)
                .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32))
            .addField(field("text_high", 28, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName("high_bool")
                .setNumber(29)
                .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL)
                .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_BOOL)
                .setOneofIndex(0));

        DescriptorProtos.DescriptorProto.Builder lowBool = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("LowTagFalseBoolModel")
            .addOneofDecl(DescriptorProtos.OneofDescriptorProto.newBuilder().setName("oneof_bool"))
            .addOneofDecl(DescriptorProtos.OneofDescriptorProto.newBuilder().setName("_opt_bool"))
            .addOneofDecl(DescriptorProtos.OneofDescriptorProto.newBuilder().setName("_jopt_bool"))
            .addOneofDecl(DescriptorProtos.OneofDescriptorProto.newBuilder().setName("_adapted_bool"))
            .addField(proto3OptionalBool("opt_bool", 1, 1))
            .addField(proto3OptionalBool("jopt_bool", 2, 2))
            .addField(proto3OptionalBool("adapted_bool", 3, 3))
            .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName("unpacked_bool")
                .setNumber(4)
                .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_REPEATED)
                .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_BOOL)
                .setOptions(DescriptorProtos.FieldOptions.newBuilder().setPacked(false)))
            .addField(field("label", 5, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName("low_bool")
                .setNumber(6)
                .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL)
                .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_BOOL)
                .setOneofIndex(0))
            .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName("high_bool")
                .setNumber(16)
                .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL)
                .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_BOOL)
                .setOneofIndex(0));

        DescriptorProtos.FileDescriptorProto fileProto = DescriptorProtos.FileDescriptorProto.newBuilder()
            .setName("fused_interop.proto")
            .setPackage("fused")
            .setSyntax("proto3")
            .addEnumType(statusEnum)
            .addMessageType(fused)
            .addMessageType(lowBool)
            .build();
        Descriptors.FileDescriptor fd = Descriptors.FileDescriptor.buildFrom(fileProto, new Descriptors.FileDescriptor[0]);
        fusedDescriptor = fd.findMessageTypeByName("FusedTagScalarModel");
        lowBoolDescriptor = fd.findMessageTypeByName("LowTagFalseBoolModel");
    }

    private static DescriptorProtos.FieldDescriptorProto.Builder field(
        String name, int number, DescriptorProtos.FieldDescriptorProto.Type type) {
        return DescriptorProtos.FieldDescriptorProto.newBuilder()
            .setName(name)
            .setNumber(number)
            .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL)
            .setType(type);
    }

    private static DescriptorProtos.FieldDescriptorProto.Builder enumField(
        String name, int number, String typeName) {
        return DescriptorProtos.FieldDescriptorProto.newBuilder()
            .setName(name)
            .setNumber(number)
            .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL)
            .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_ENUM)
            .setTypeName(typeName);
    }

    private static DescriptorProtos.FieldDescriptorProto.Builder proto3OptionalBool(
        String name, int number, int oneofIndex) {
        return DescriptorProtos.FieldDescriptorProto.newBuilder()
            .setName(name)
            .setNumber(number)
            .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL)
            .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_BOOL)
            .setOneofIndex(oneofIndex)
            .setProto3Optional(true);
    }

    @Test
    void mixedOneAndTwoByteScalarsMatchProtobufJavaByteForByte() throws Exception {
        FusedTagScalarModel model = new FusedTagScalarModel();
        model.i32Low = -42;
        model.u32Low = 300_000;
        model.s32Low = -12345;
        model.i64Low = 1_700_000_000_123L;
        model.u64Low = Long.MIN_VALUE;
        model.s64Low = -9_876_543_210L;
        model.f32Low = 0x12345678;
        model.fltLow = -0.0f;
        model.f64Low = 0x0102030405060708L;
        model.dblLow = -123.456d;
        model.primBoolLow = true;
        model.boxBoolLow = Boolean.TRUE;
        model.enumLow = Status.ACTIVE;
        model.optBoolLow = Boolean.FALSE;
        model.joptBoolLow = Optional.of(Boolean.FALSE);

        model.i32High = -999;
        model.primBoolHigh = true;
        model.boxBoolHigh = Boolean.TRUE;
        model.f64High = 0x1122334455667788L;
        model.dblHigh = 987.654d;
        model.enumHigh = Status.BANNED;
        model.optBoolHigh = Boolean.FALSE;
        model.joptBoolHigh = Optional.of(Boolean.FALSE);
        model.adaptedBoolHigh = new FlagBox(false);
        model.unpackedBoolHigh = List.of(false, true, false);
        Map<Boolean, Integer> bmap = new LinkedHashMap<>();
        bmap.put(true, 7);
        model.boolKeyMap = bmap;
        model.packedIntsHigh = List.of(1, -2, 16384);
        model.textHigh = "hello 世界";
        model.oneofHigh = new BoolOneof.HighBool(false);

        byte[] protoviaBytes = Protovia.toBytes(model);

        Descriptors.Descriptor mapEntry = fusedDescriptor.findNestedTypeByName("BoolKeyMapEntry");
        DynamicMessage.Builder expected = DynamicMessage.newBuilder(fusedDescriptor)
            .setField(fusedDescriptor.findFieldByName("i32_low"), -42)
            .setField(fusedDescriptor.findFieldByName("u32_low"), 300_000)
            .setField(fusedDescriptor.findFieldByName("s32_low"), -12345)
            .setField(fusedDescriptor.findFieldByName("i64_low"), 1_700_000_000_123L)
            .setField(fusedDescriptor.findFieldByName("u64_low"), Long.MIN_VALUE)
            .setField(fusedDescriptor.findFieldByName("s64_low"), -9_876_543_210L)
            .setField(fusedDescriptor.findFieldByName("f32_low"), 0x12345678)
            .setField(fusedDescriptor.findFieldByName("flt_low"), -0.0f)
            .setField(fusedDescriptor.findFieldByName("f64_low"), 0x0102030405060708L)
            .setField(fusedDescriptor.findFieldByName("dbl_low"), -123.456d)
            .setField(fusedDescriptor.findFieldByName("prim_bool_low"), true)
            .setField(fusedDescriptor.findFieldByName("box_bool_low"), true)
            .setField(fusedDescriptor.findFieldByName("enum_low"),
                fusedDescriptor.findFieldByName("enum_low").getEnumType().findValueByNumber(1))
            .setField(fusedDescriptor.findFieldByName("opt_bool_low"), false)
            .setField(fusedDescriptor.findFieldByName("jopt_bool_low"), false)
            .setField(fusedDescriptor.findFieldByName("i32_high"), -999)
            .setField(fusedDescriptor.findFieldByName("prim_bool_high"), true)
            .setField(fusedDescriptor.findFieldByName("box_bool_high"), true)
            .setField(fusedDescriptor.findFieldByName("f64_high"), 0x1122334455667788L)
            .setField(fusedDescriptor.findFieldByName("dbl_high"), 987.654d)
            .setField(fusedDescriptor.findFieldByName("enum_high"),
                fusedDescriptor.findFieldByName("enum_high").getEnumType().findValueByNumber(2))
            .setField(fusedDescriptor.findFieldByName("opt_bool_high"), false)
            .setField(fusedDescriptor.findFieldByName("jopt_bool_high"), false)
            .setField(fusedDescriptor.findFieldByName("adapted_bool_high"), false)
            .setField(fusedDescriptor.findFieldByName("unpacked_bool_high"), List.of(false, true, false))
            .addRepeatedField(fusedDescriptor.findFieldByName("bool_key_map"),
                DynamicMessage.newBuilder(mapEntry)
                    .setField(mapEntry.findFieldByName("key"), true)
                    .setField(mapEntry.findFieldByName("value"), 7)
                    .build())
            .setField(fusedDescriptor.findFieldByName("packed_ints_high"), List.of(1, -2, 16384))
            .setField(fusedDescriptor.findFieldByName("text_high"), "hello 世界")
            .setField(fusedDescriptor.findFieldByName("high_bool"), false);

        byte[] officialBytes = expected.build().toByteArray();
        assertArrayEquals(officialBytes, protoviaBytes);

        // Round-trip back via Protovia and confirm every false bool stayed false
        FusedTagScalarModel decoded = Protovia.fromBytes(officialBytes, FusedTagScalarModel.class);
        assertEquals(-42, decoded.i32Low);
        assertEquals(300_000, decoded.u32Low);
        assertEquals(-12345, decoded.s32Low);
        assertEquals(1_700_000_000_123L, decoded.i64Low);
        assertEquals(Long.MIN_VALUE, decoded.u64Low);
        assertEquals(-9_876_543_210L, decoded.s64Low);
        assertEquals(0x12345678, decoded.f32Low);
        assertEquals(Float.floatToRawIntBits(-0.0f), Float.floatToRawIntBits(decoded.fltLow));
        assertEquals(0x0102030405060708L, decoded.f64Low);
        assertEquals(-123.456d, decoded.dblLow);
        assertTrue(decoded.primBoolLow);
        assertEquals(Boolean.TRUE, decoded.boxBoolLow);
        assertEquals(Status.ACTIVE, decoded.enumLow);
        assertEquals(Boolean.FALSE, decoded.optBoolLow);
        assertEquals(Optional.of(Boolean.FALSE), decoded.joptBoolLow);
        assertEquals(-999, decoded.i32High);
        assertTrue(decoded.primBoolHigh);
        assertEquals(Boolean.TRUE, decoded.boxBoolHigh);
        assertEquals(0x1122334455667788L, decoded.f64High);
        assertEquals(987.654d, decoded.dblHigh);
        assertEquals(Status.BANNED, decoded.enumHigh);
        assertEquals(Boolean.FALSE, decoded.optBoolHigh);
        assertEquals(Optional.of(Boolean.FALSE), decoded.joptBoolHigh);
        assertEquals(new FlagBox(false), decoded.adaptedBoolHigh);
        assertEquals(List.of(false, true, false), decoded.unpackedBoolHigh);
        assertEquals(Map.of(true, 7), decoded.boolKeyMap);
        assertEquals(List.of(1, -2, 16384), decoded.packedIntsHigh);
        assertEquals("hello 世界", decoded.textHigh);
        assertEquals(new BoolOneof.HighBool(false), decoded.oneofHigh);
    }

    @Test
    void allFiveFalseWritableBoolPathsOnLowTagsMatchProtobufJavaByteForByte() throws Exception {
        LowTagFalseBoolModel model = new LowTagFalseBoolModel();
        model.optBool = Boolean.FALSE;
        model.joptBool = Optional.of(Boolean.FALSE);
        model.adaptedBool = new FlagBox(false);
        model.unpackedBool = List.of(false, true, false);
        model.oneofBool = new BoolOneof.LowBool(false);
        model.label = "ascii-label";

        byte[] protoviaBytes = Protovia.toBytes(model);
        byte[] officialBytes = DynamicMessage.newBuilder(lowBoolDescriptor)
            .setField(lowBoolDescriptor.findFieldByName("opt_bool"), false)
            .setField(lowBoolDescriptor.findFieldByName("jopt_bool"), false)
            .setField(lowBoolDescriptor.findFieldByName("adapted_bool"), false)
            .setField(lowBoolDescriptor.findFieldByName("unpacked_bool"), List.of(false, true, false))
            .setField(lowBoolDescriptor.findFieldByName("low_bool"), false)
            .setField(lowBoolDescriptor.findFieldByName("label"), "ascii-label")
            .build()
            .toByteArray();

        assertArrayEquals(officialBytes, protoviaBytes);

        DynamicMessage parsed = DynamicMessage.parseFrom(lowBoolDescriptor, protoviaBytes);
        assertTrue(parsed.hasField(lowBoolDescriptor.findFieldByName("opt_bool")));
        assertFalse((Boolean) parsed.getField(lowBoolDescriptor.findFieldByName("opt_bool")));
        assertTrue(parsed.hasField(lowBoolDescriptor.findFieldByName("jopt_bool")));
        assertFalse((Boolean) parsed.getField(lowBoolDescriptor.findFieldByName("jopt_bool")));
        assertTrue(parsed.hasField(lowBoolDescriptor.findFieldByName("adapted_bool")));
        assertFalse((Boolean) parsed.getField(lowBoolDescriptor.findFieldByName("adapted_bool")));
        assertEquals(List.of(false, true, false),
            parsed.getField(lowBoolDescriptor.findFieldByName("unpacked_bool")));
        assertTrue(parsed.hasField(lowBoolDescriptor.findFieldByName("low_bool")));
        assertFalse((Boolean) parsed.getField(lowBoolDescriptor.findFieldByName("low_bool")));
        assertEquals("ascii-label", parsed.getField(lowBoolDescriptor.findFieldByName("label")));

        LowTagFalseBoolModel decoded = Protovia.fromBytes(protoviaBytes, LowTagFalseBoolModel.class);
        assertEquals(Boolean.FALSE, decoded.optBool);
        assertEquals(Optional.of(Boolean.FALSE), decoded.joptBool);
        assertEquals(new FlagBox(false), decoded.adaptedBool);
        assertEquals(List.of(false, true, false), decoded.unpackedBool);
        assertEquals(new BoolOneof.LowBool(false), decoded.oneofBool);
        assertEquals("ascii-label", decoded.label);
    }
}

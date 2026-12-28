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

package io.github.rawvoid.protovia.processor.gen.wire;

import com.palantir.javapoet.ArrayTypeName;
import com.palantir.javapoet.CodeBlock;
import com.palantir.javapoet.ParameterizedTypeName;
import com.palantir.javapoet.TypeName;
import io.github.rawvoid.protovia.ProtoType;
import io.github.rawvoid.protovia.processor.model.EnumModel;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.OneofCaseModel;
import io.github.rawvoid.protovia.processor.model.PrimitiveListSpec;
import io.github.rawvoid.protovia.processor.model.WellKnownType;
import io.github.rawvoid.protovia.wire.CodedSize;
import io.github.rawvoid.protovia.wire.WireType;

import java.util.List;
import java.util.function.BiConsumer;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.BYTE_BUFFER;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.MAP;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.MAP_ENTRY;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.PROTO_EXCEPTION;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.PROTO_MAPS;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.PROTO_MAPS_KEYED_ENTRY;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.UNKNOWN_FIELDS;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.adapterInstance;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.boxedType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.enumConstant;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.javaType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.oneofCaseType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.optionalValueType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.primitiveListType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.wireBoxedType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.wireLocalType;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.CODED_SIZE;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.COMPARATOR;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.GENERATED_PROTO_CODEC;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.PACKED_WIRE;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.WIRE_SPI;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.protoCodecInstance;
import static io.github.rawvoid.protovia.processor.model.Names.enumFrom;
import static io.github.rawvoid.protovia.processor.model.Names.enumNumberOf;

/**
 * Pure wire-format expressions, presence predicates, and shared statement fragments consumed by
 * the {@code gen.wire} emitters. All message- and field-level policy lives in
 * {@link WireMessagePlan}.
 *
 * @author Rawvoid
 */
final class WireExprs {

    enum PackedOp {
        READ,
        SIZE,
        WRITE
    }

    private WireExprs() {
    }

    // ---- Wire types, tags & fixed widths ----

    static int oneofWire(OneofCaseModel c) {
        if (c.empty() || c.selfMessage) {
            return WireType.LEN;
        }
        return unpackedWire(c.payload);
    }

    static int unpackedWire(FieldModel field) {
        if (field.kind == FieldKind.MAP || field.kind == FieldKind.MESSAGE) {
            return WireType.LEN;
        }
        FieldModel target = field.kind == FieldKind.REPEATED ? field.element : field;
        if (target != null && target.kind == FieldKind.ENUM) {
            return WireType.VARINT;
        }
        if (target == null || target.kind == FieldKind.MESSAGE || target.protoType == null
            || target.protoType == ProtoType.STRING || target.protoType == ProtoType.BYTES) {
            return WireType.LEN;
        }
        return switch (target.protoType) {
            case FIXED32, SFIXED32, FLOAT -> WireType.I32;
            case FIXED64, SFIXED64, DOUBLE -> WireType.I64;
            default -> WireType.VARINT;
        };
    }

    static int packedFixedWidth(FieldModel element) {
        if (element.kind != FieldKind.SCALAR || element.protoType == null) {
            return 0;
        }
        return switch (element.protoType) {
            case BOOL -> 1;
            case FIXED32, SFIXED32, FLOAT -> 4;
            case FIXED64, SFIXED64, DOUBLE -> 8;
            default -> 0;
        };
    }

    static boolean isOneOrTwoByteTag(int tagValue) {
        return (tagValue & ~0x3FFF) == 0;
    }

    static boolean isTwoByteTag(int tagValue) {
        return (tagValue & ~0x7F) != 0 && (tagValue & ~0x3FFF) == 0;
    }

    static int encodeTwoByteVarintLe(int tagValue) {
        return ((tagValue & 0x7F) | 0x80) | ((tagValue >>> 7) << 8);
    }

    static void writeTag(CodeBlock.Builder b, int tagValue, String tagConst, String leConst) {
        if ((tagValue & ~0x7F) == 0) {
            b.addStatement("writer.writeRawByte($L)", tagConst);
        } else if ((tagValue & ~0x3FFF) == 0) {
            if (leConst == null) {
                throw new IllegalStateException("missing 2-byte LE constant for " + tagConst);
            }
            b.addStatement("$T.writeRawShort(writer, $L)", WIRE_SPI, leConst);
        } else {
            b.addStatement("writer.writeUInt32NoTag($L)", tagConst);
        }
    }

    static void writeLiteralTag(CodeBlock.Builder b, int tagValue) {
        if ((tagValue & ~0x7F) == 0) {
            b.addStatement("writer.writeRawByte($L)", tagValue);
        } else if ((tagValue & ~0x3FFF) == 0) {
            b.addStatement("$T.writeRawShort(writer, $L)", WIRE_SPI, encodeTwoByteVarintLe(tagValue));
        } else {
            b.addStatement("writer.writeUInt32NoTag($L)", tagValue);
        }
    }

    static CodeBlock matchTagExpr(int tagValue, String tagConst, String leConst) {
        if ((tagValue & ~0x7F) == 0) {
            return CodeBlock.of("$T.matchTag1(reader, $L)", WIRE_SPI, tagConst);
        }
        if ((tagValue & ~0x3FFF) == 0) {
            if (leConst == null) {
                throw new IllegalStateException("missing 2-byte LE constant for " + tagConst);
            }
            return CodeBlock.of("$T.matchTag2(reader, $L)", WIRE_SPI, leConst);
        }
        throw new IllegalStateException("tag exceeds 2 bytes: " + tagValue);
    }

    // ---- Presence predicates ----

    static CodeBlock presentCondition(FieldModel field, String var, boolean optional, boolean javaOptional) {
        if (javaOptional) {
            return CodeBlock.of("$L != null && $L.isPresent()", var, var);
        }
        if (optional || field.adapterType != null) {
            return CodeBlock.of("$L != null", var);
        }
        if (field.primitive) {
            return switch (field.protoType) {
                case BOOL -> CodeBlock.of("$L", var);
                case FLOAT -> CodeBlock.of("Float.floatToRawIntBits($L) != 0", var);
                case DOUBLE -> CodeBlock.of("Double.doubleToRawLongBits($L) != 0L", var);
                case INT64, UINT64, SINT64, FIXED64, SFIXED64 -> CodeBlock.of("$L != 0L", var);
                default -> CodeBlock.of("$L != 0", var);
            };
        }
        if (field.byteArray) {
            return CodeBlock.of("$L != null && $L.length != 0", var, var);
        }
        if (field.byteBuffer) {
            return CodeBlock.of("$L != null && $L.remaining() != 0", var, var);
        }
        return switch (field.protoType) {
            case STRING -> CodeBlock.of("$L != null && !$L.isEmpty()", var, var);
            case BOOL -> CodeBlock.of("$L != null && $L", var, var);
            case FLOAT -> CodeBlock.of("$L != null && Float.floatToRawIntBits($L) != 0", var, var);
            case DOUBLE -> CodeBlock.of("$L != null && Double.doubleToRawLongBits($L) != 0L", var, var);
            case INT64, UINT64, SINT64, FIXED64, SFIXED64 -> CodeBlock.of("$L != null && $L != 0L", var, var);
            default -> CodeBlock.of("$L != null && $L != 0", var, var);
        };
    }

    static CodeBlock presentRepeated(FieldModel field) {
        if (field.array) {
            return CodeBlock.of("$L != null && $L.length != 0", field.localName, field.localName);
        }
        return CodeBlock.of("$L != null && !$L.isEmpty()", field.localName, field.localName);
    }

    static CodeBlock enumPresent(FieldModel field, String var) {
        if (field.enumModel.unrecognized == null) {
            return CodeBlock.of("$L != null", var);
        }
        return CodeBlock.of("$L != null && $L != $L",
            var, var, enumConstant(field.enumModel, field.enumModel.unrecognized));
    }

    // ---- SizeCache / PackedWire policy predicates ----

    static boolean cachesMessageSize(FieldModel field) {
        if (field.wellKnownType == null) {
            return true;
        }
        return field.wellKnownType == WellKnownType.STRING_VALUE
            || field.wellKnownType == WellKnownType.ANY;
    }

    static boolean cachesPackedSize(FieldModel field) {
        return packedFixedWidth(field.element) == 0;
    }

    static boolean cachesAdaptedWire(FieldModel field) {
        return field.adapterType != null
            && (field.protoType == ProtoType.STRING || field.protoType == ProtoType.BYTES);
    }

    static boolean usesPackedWire(FieldModel field) {
        if (field.kind != FieldKind.REPEATED || !field.packable()) {
            return false;
        }
        FieldModel el = field.element;
        if (el.kind != FieldKind.SCALAR || el.adapterType != null) {
            return false;
        }
        return !field.array || el.primitive;
    }

    static boolean isConcretePrimitiveList(FieldModel field) {
        PrimitiveListSpec spec = PrimitiveListSpec.of(field);
        return spec != null && !field.array && javaType(field).equals(primitiveListType(spec));
    }

    // ---- PackedWire calls ----

    static String packedWireSuffix(ProtoType protoType, PackedOp op) {
        return switch (protoType) {
            case INT32 -> "Int32";
            case UINT32 -> op == PackedOp.READ ? "Int32" : "UInt32";
            case SINT32 -> "SInt32";
            case FIXED32, SFIXED32 -> "Fixed32";
            case FLOAT -> "Float";
            case INT64, UINT64 -> "Int64";
            case SINT64 -> "SInt64";
            case FIXED64, SFIXED64 -> "Fixed64";
            case DOUBLE -> "Double";
            case BOOL -> "Bool";
            default -> throw new IllegalStateException("non-packable proto type: " + protoType);
        };
    }

    static CodeBlock packedFixedLengthExpr(FieldModel field, String var) {
        int width = packedFixedWidth(field.element);
        String count = field.array ? var + ".length" : var + ".size()";
        return switch (width) {
            case 1 -> CodeBlock.of("$L", count);
            case 4 -> CodeBlock.of("$L << 2", count);
            case 8 -> CodeBlock.of("$L << 3", count);
            default -> throw new IllegalStateException("expected fixed packed width for " + field.name);
        };
    }

    static CodeBlock packedWireSizeCall(FieldModel field, String var) {
        if (field.array || isConcretePrimitiveList(field)) {
            if (packedFixedWidth(field.element) > 0) {
                return packedFixedLengthExpr(field, var);
            }
            return CodeBlock.of("$T.size$L($L)",
                PACKED_WIRE, packedWireSuffix(field.element.protoType, PackedOp.SIZE), var);
        }
        return CodeBlock.of("$T.size$L($L, $S)",
            PACKED_WIRE, packedWireSuffix(field.element.protoType, PackedOp.SIZE), var, field.name);
    }

    static CodeBlock packedWireWriteCall(FieldModel field, String var) {
        if (field.array || isConcretePrimitiveList(field)) {
            return CodeBlock.of("$T.write$L(writer, $L)",
                PACKED_WIRE, packedWireSuffix(field.element.protoType, PackedOp.WRITE), var);
        }
        return CodeBlock.of("$T.write$L(writer, $L, $S)",
            PACKED_WIRE, packedWireSuffix(field.element.protoType, PackedOp.WRITE), var, field.name);
    }

    static CodeBlock packedWireReadCall(FieldModel field, String target) {
        return CodeBlock.of("$T.read$L(reader, $L)",
            PACKED_WIRE, packedWireSuffix(field.element.protoType, PackedOp.READ), target);
    }

    // ---- Field & adapter helpers ----

    static void loadField(CodeBlock.Builder b, FieldModel field) {
        b.addStatement("$T $L = $L", javaType(field), field.localName, field.readExpr);
    }

    static boolean isDeterministicAdaptedKey(FieldModel field) {
        return field.deterministic && field.mapKey.adapterType != null;
    }

    static String wireLocal(FieldModel field) {
        return "_wire_" + field.number;
    }

    static String oneofWireLocal(OneofCaseModel c) {
        return "_wire_" + c.number;
    }

    static void assignToWire(CodeBlock.Builder b, FieldModel field, String javaValue, String wireVar) {
        b.addStatement("$T $L = $L.toWire($L)",
            wireLocalType(field), wireVar, adapterInstance(field), javaValue);
    }

    static void assignToWireForSize(CodeBlock.Builder b, FieldModel field, String javaValue, String wireVar) {
        assignToWire(b, field, javaValue, wireVar);
        if (cachesAdaptedWire(field)) {
            b.addStatement("cache.pushObject($L)", wireVar);
        }
    }

    static void assignToWireForWrite(CodeBlock.Builder b, FieldModel field, String javaValue, String wireVar) {
        if (cachesAdaptedWire(field)) {
            b.addStatement("$T $L = $T.takeObjectOrNull(writer)", wireLocalType(field), wireVar, WIRE_SPI);
            b.beginControlFlow("if ($L == null)", wireVar);
            b.addStatement("$L = $L.toWire($L)", wireVar, adapterInstance(field), javaValue);
            b.endControlFlow();
        } else {
            assignToWire(b, field, javaValue, wireVar);
        }
    }

    static String adaptedValue(CodeBlock.Builder b, FieldModel field, String javaValue, String wireName) {
        if (field.adapterType == null) {
            return javaValue;
        }
        assignToWire(b, field, javaValue, wireName);
        return wireName;
    }

    static String adaptedValueForSize(CodeBlock.Builder b, FieldModel field, String javaValue, String wireName) {
        if (field.adapterType == null) {
            return javaValue;
        }
        assignToWireForSize(b, field, javaValue, wireName);
        return wireName;
    }

    static String adaptedValueForWrite(CodeBlock.Builder b, FieldModel field, String javaValue, String wireName) {
        if (field.adapterType == null) {
            return javaValue;
        }
        assignToWireForWrite(b, field, javaValue, wireName);
        return wireName;
    }

    static CodeBlock fromWire(FieldModel field, CodeBlock read) {
        return CodeBlock.of("$L.fromWire($L)", adapterInstance(field), read);
    }

    // ---- Map loop & message payload helpers ----

    static void beginMapLoop(CodeBlock.Builder b, FieldModel field, boolean computeSize) {
        if (!field.deterministic) {
            b.beginControlFlow("for ($T.Entry<$T, $T> _e : $L.entrySet())",
                MAP, boxedType(field.mapKey), boxedType(field.mapValue), field.localName);
            return;
        }
        String sorted = "_sorted_" + field.number;
        if (field.mapKey.adapterType != null) {
            TypeName entryType = ParameterizedTypeName.get(
                PROTO_MAPS_KEYED_ENTRY, wireBoxedType(field.mapKey), boxedType(field.mapValue));
            TypeName arrayType = ArrayTypeName.of(entryType);
            CodeBlock sortCall = CodeBlock.of("$T.sortedAdaptedEntries($L, _k -> $L.toWire(_k), $L)",
                PROTO_MAPS, field.localName, adapterInstance(field.mapKey), wireKeyOrder(field.mapKey.protoType));
            emitCachedMapSnapshot(b, arrayType, sorted, sortCall, computeSize);
            b.beginControlFlow("for ($T _e : $L)", entryType, sorted);
        } else {
            TypeName entryType = ParameterizedTypeName.get(
                MAP_ENTRY, boxedType(field.mapKey), boxedType(field.mapValue));
            TypeName arrayType = ArrayTypeName.of(entryType);
            CodeBlock sortCall = CodeBlock.of("$T.sortedEntriesArray($L, $L)",
                PROTO_MAPS, field.localName, wireKeyOrder(field.mapKey.protoType));
            emitCachedMapSnapshot(b, arrayType, sorted, sortCall, computeSize);
            b.beginControlFlow("for ($T _e : $L)", entryType, sorted);
        }
    }

    private static void emitCachedMapSnapshot(
        CodeBlock.Builder b, TypeName arrayType, String sortedVar, CodeBlock sortCall, boolean computeSize) {
        if (computeSize) {
            b.addStatement("$T $L = $L", arrayType, sortedVar, sortCall);
            b.addStatement("cache.pushObject($L)", sortedVar);
        } else {
            b.addStatement("$T $L = $T.takeObjectOrNull(writer)", arrayType, sortedVar, WIRE_SPI);
            b.beginControlFlow("if ($L == null)", sortedVar);
            b.addStatement("$L = $L", sortedVar, sortCall);
            b.endControlFlow();
        }
    }

    static String mapEntryKeyExpr(FieldModel field) {
        return isDeterministicAdaptedKey(field) ? "_e.wireKey()" : "_e.getKey()";
    }

    static String mapEntryValueExpr(FieldModel field) {
        return isDeterministicAdaptedKey(field) ? "_e.value()" : "_e.getValue()";
    }

    static CodeBlock wireKeyOrder(ProtoType protoType) {
        return switch (protoType) {
            case UINT32, FIXED32 -> CodeBlock.of("$T::compareUnsigned", Integer.class);
            case UINT64, FIXED64 -> CodeBlock.of("$T::compareUnsigned", Long.class);
            default -> CodeBlock.of("$T.naturalOrder()", COMPARATOR);
        };
    }

    static CodeBlock computeNestedSize(FieldModel field, String valueVar) {
        if (field.wellKnownType != null) {
            return CodeBlock.of("$L.computeSize($L)", protoCodecInstance(field), valueVar);
        }
        TypeName targetType = field.javaOptional ? optionalValueType(field) : javaType(field);
        return CodeBlock.of("(($T<$T>) $L).computeSize($L, cache)",
            GENERATED_PROTO_CODEC, targetType, protoCodecInstance(field), valueVar);
    }

    static String oneofScalarPayload(CodeBlock.Builder b, OneofCaseModel c, String value) {
        if (c.accessor == null || c.payload.primitive) {
            return value;
        }
        b.addStatement("$T _p = $L", javaType(c.payload), value);
        b.beginControlFlow("if (_p == null)");
        b.addStatement("throw $T.encodeError($S)", PROTO_EXCEPTION,
            "oneof case " + c.exportName() + " payload cannot be null");
        b.endControlFlow();
        return "_p";
    }

    static void writeMessagePayload(CodeBlock.Builder b, FieldModel field, String value, String sizeLocal) {
        CodeBlock codec = protoCodecInstance(field);
        if (!cachesMessageSize(field)) {
            b.addStatement("writer.writeUInt32NoTag($L.computeSize($L))", codec, value);
            b.addStatement("$L.writeTo(writer, $L)", codec, value);
            return;
        }
        b.addStatement("int $L = $T.takeSizeOrNegative(writer)", sizeLocal, WIRE_SPI);
        b.beginControlFlow("if ($L < 0)", sizeLocal);
        b.addStatement("$L = $L.computeSize($L)", sizeLocal, codec, value);
        b.endControlFlow();
        b.addStatement("writer.writeUInt32NoTag($L)", sizeLocal);
        b.addStatement("$L.writeTo(writer, $L)", codec, value);
    }

    static void emitReadMessageFresh(
        CodeBlock.Builder b, FieldModel field, TypeName valueType, String resultVar) {
        b.addStatement("int _old = $T.enterMessage(reader)", WIRE_SPI);
        b.addStatement("$T $L", valueType, resultVar);
        emitReadMessageFreshBody(b, field, resultVar);
    }

    static void emitReadMessageFreshAssign(CodeBlock.Builder b, FieldModel field, String resultVar) {
        b.addStatement("int _old = $T.enterMessage(reader)", WIRE_SPI);
        emitReadMessageFreshBody(b, field, resultVar);
    }

    private static void emitReadMessageFreshBody(CodeBlock.Builder b, FieldModel field, String resultVar) {
        CodeBlock codec = protoCodecInstance(field);
        b.beginControlFlow("try");
        b.addStatement("$L = $L.readFrom(reader)", resultVar, codec);
        b.nextControlFlow("catch ($T _t)", Throwable.class);
        b.addStatement("$T.abortMessage(reader, _old)", WIRE_SPI);
        b.addStatement("throw _t");
        b.endControlFlow();
        b.addStatement("$T.exitMessage(reader, _old)", WIRE_SPI);
    }

    static void emitReadMessageMerge(
        CodeBlock.Builder b, FieldModel field, TypeName valueType, String currentVar, String resultVar) {
        CodeBlock codec = protoCodecInstance(field);
        b.addStatement("int _old = $T.enterMessage(reader)", WIRE_SPI);
        if (!currentVar.equals(resultVar)) {
            b.addStatement("$T $L", valueType, resultVar);
        }
        b.beginControlFlow("try");
        b.addStatement("$L = $L == null ? $L.readFrom(reader) : $L.mergeFrom(reader, $L)",
            resultVar, currentVar, codec, codec, currentVar);
        b.nextControlFlow("catch ($T _t)", Throwable.class);
        b.addStatement("$T.abortMessage(reader, _old)", WIRE_SPI);
        b.addStatement("throw _t");
        b.endControlFlow();
        b.addStatement("$T.exitMessage(reader, _old)", WIRE_SPI);
    }

    // ---- Unpacked repeated & packed loops ----

    static void emitUnpackedElementSize(CodeBlock.Builder b, FieldModel field) {
        nullElementCheck(b, field.element, "_item", field.name);
        if (field.element.kind == FieldKind.ENUM) {
            b.addStatement("_size += $L",
                enumSizeCall(field.number, CodeBlock.of("$L(_item)", enumNumberOf(field.element.enumModel))));
        } else if (field.element.kind == FieldKind.MESSAGE) {
            if (cachesMessageSize(field.element)) {
                b.addStatement("int _itemSlot = cache.reserve()");
                b.addStatement("int _itemSize = $L", computeNestedSize(field.element, "_item"));
                b.addStatement("cache.set(_itemSlot, _itemSize)");
                b.addStatement("_size += $L", lengthDelimitedSizeCall(field.number, "_itemSize"));
            } else {
                b.addStatement("_size += $L",
                    lengthDelimitedSizeCall(field.number, computeNestedSize(field.element, "_item")));
            }
        } else {
            String value = adaptedValueForSize(b, field.element, "_item", "_itemWire");
            b.addStatement("_size += $L", sizeCall(field.element, field.number, value));
        }
    }

    static void emitUnpackedElementWrite(CodeBlock.Builder b, WireMessagePlan.WireFieldPlan fp) {
        FieldModel field = fp.field();
        nullElementCheck(b, field.element, "_item", field.name);
        if (field.element.kind == FieldKind.ENUM) {
            writeTag(b, fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst());
            b.addStatement("writer.writeInt32NoTag($L(_item))", enumNumberOf(field.element.enumModel));
        } else if (field.element.kind == FieldKind.MESSAGE) {
            writeTag(b, fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst());
            writeMessagePayload(b, field.element, "_item", "_itemSize");
        } else {
            String value = adaptedValueForWrite(b, field.element, "_item", "_itemWire");
            writeTag(b, fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst());
            b.addStatement("$L", writeNoTag("writer", field.element, value));
        }
    }

    static void nullElementCheck(CodeBlock.Builder b, FieldModel element, String var, String fieldName) {
        if (!element.primitive) {
            b.beginControlFlow("if ($L == null)", var);
            b.addStatement("throw $T.encodeError($S)", PROTO_EXCEPTION, "null element in field " + fieldName);
            b.endControlFlow();
        }
    }

    static void oneofCases(
        CodeBlock.Builder b,
        WireMessagePlan.WireFieldPlan fp,
        BiConsumer<CodeBlock.Builder, WireMessagePlan.WireOneofCasePlan> caseBody) {
        FieldModel field = fp.field();
        b.beginControlFlow("if ($L != null)", field.localName);
        boolean first = true;
        for (WireMessagePlan.WireOneofCasePlan cp : fp.oneofCasePlans()) {
            if (first) {
                b.beginControlFlow("if ($L instanceof $T _c)", field.localName, oneofCaseType(cp.oneofCase()));
            } else {
                b.nextControlFlow("else if ($L instanceof $T _c)", field.localName, oneofCaseType(cp.oneofCase()));
            }
            first = false;
            caseBody.accept(b, cp);
        }
        if (!first) {
            b.nextControlFlow("else");
            b.addStatement("throw $T.typeMismatch($S + $L.getClass().getName())",
                PROTO_EXCEPTION,
                "oneof '" + field.name + "' value has unexpected type ",
                field.localName);
            b.endControlFlow();
        }
        b.endControlFlow();
    }

    static void packedElements(CodeBlock.Builder b, FieldModel field, boolean write) {
        String list = write ? field.localName : "values";
        b.beginControlFlow("for ($T _item : $L)", javaType(field.element), list);
        nullElementCheck(b, field.element, "_item", field.name);
        String value = adaptedValue(b, field.element, "_item", "_itemWire");
        if (write) {
            if (field.element.kind == FieldKind.ENUM) {
                b.addStatement("writer.writeInt32NoTag($L(_item))", enumNumberOf(field.element.enumModel));
            } else {
                b.addStatement("$L", writeNoTag("writer", field.element, value));
            }
        } else if (packedFixedWidth(field.element) == 0) {
            if (field.element.kind == FieldKind.ENUM) {
                b.addStatement("_packed += $T.enumValueNoTag($L(_item))",
                    CODED_SIZE, enumNumberOf(field.element.enumModel));
            } else {
                b.addStatement("_packed += $L", sizeNoTag(field.element, value));
            }
        }
        b.endControlFlow();
    }

    // ---- Primitive size / write / read expressions ----

    static CodeBlock sizeCall(FieldModel field, int number, String value) {
        int tagSize = CodedSize.tag(number);
        return switch (field.protoType) {
            case INT32 -> CodeBlock.of("$L + $T.int32NoTag($L)", tagSize, CODED_SIZE, value);
            case UINT32 -> CodeBlock.of("$L + $T.uint32NoTag($L)", tagSize, CODED_SIZE, value);
            case SINT32 -> CodeBlock.of("$L + $T.sint32NoTag($L)", tagSize, CODED_SIZE, value);
            case INT64 -> CodeBlock.of("$L + $T.int64NoTag($L)", tagSize, CODED_SIZE, value);
            case UINT64 -> CodeBlock.of("$L + $T.uint64NoTag($L)", tagSize, CODED_SIZE, value);
            case SINT64 -> CodeBlock.of("$L + $T.sint64NoTag($L)", tagSize, CODED_SIZE, value);
            case BOOL -> CodeBlock.of("$L", tagSize + 1);
            case FIXED32, SFIXED32, FLOAT -> CodeBlock.of("$L", tagSize + 4);
            case FIXED64, SFIXED64, DOUBLE -> CodeBlock.of("$L", tagSize + 8);
            case STRING -> CodeBlock.of("$L + $T.stringNoTag($L)", tagSize, CODED_SIZE, value);
            case BYTES -> CodeBlock.of("$L + $T.bytesNoTag($L)", tagSize, CODED_SIZE, value);
            default -> CodeBlock.of("$L + $T.int32NoTag($L)", tagSize, CODED_SIZE, value);
        };
    }

    static CodeBlock enumSizeCall(int number, CodeBlock numExpr) {
        return CodeBlock.of("$L + $T.int32NoTag($L)", CodedSize.tag(number), CODED_SIZE, numExpr);
    }

    static CodeBlock lengthDelimitedSizeCall(int number, Object dataSizeExpr) {
        return CodeBlock.of("$L + $T.lengthDelimitedNoTag($L)", CodedSize.tag(number), CODED_SIZE, dataSizeExpr);
    }

    /**
     * Varint-only element size without tag (fixed-width packed types use {@link #packedFixedLengthExpr}).
     */
    static CodeBlock sizeNoTag(FieldModel field, String value) {
        return switch (field.protoType) {
            case INT32 -> CodeBlock.of("$T.int32NoTag($L)", CODED_SIZE, value);
            case UINT32 -> CodeBlock.of("$T.uint32NoTag($L)", CODED_SIZE, value);
            case SINT32 -> CodeBlock.of("$T.sint32NoTag($L)", CODED_SIZE, value);
            case INT64 -> CodeBlock.of("$T.int64NoTag($L)", CODED_SIZE, value);
            case UINT64 -> CodeBlock.of("$T.uint64NoTag($L)", CODED_SIZE, value);
            case SINT64 -> CodeBlock.of("$T.sint64NoTag($L)", CODED_SIZE, value);
            default -> throw new IllegalStateException("unexpected non-varint packed type: " + field.protoType);
        };
    }

    static CodeBlock writeNoTag(String writer, FieldModel field, String value) {
        if (field.byteBuffer) {
            return CodeBlock.of("$L.writeBytesNoTag($L)", writer, value);
        }
        return switch (field.protoType) {
            case INT32 -> CodeBlock.of("$L.writeInt32NoTag($L)", writer, value);
            case UINT32 -> CodeBlock.of("$L.writeUInt32NoTag($L)", writer, value);
            case SINT32 -> CodeBlock.of("$L.writeSInt32NoTag($L)", writer, value);
            case INT64, UINT64 -> CodeBlock.of("$L.writeUInt64NoTag($L)", writer, value);
            case SINT64 -> CodeBlock.of("$L.writeSInt64NoTag($L)", writer, value);
            case BOOL -> CodeBlock.of("$L.writeBoolNoTag($L)", writer, value);
            case FIXED32, SFIXED32 -> CodeBlock.of("$L.writeFixed32NoTag($L)", writer, value);
            case FLOAT -> CodeBlock.of("$L.writeFloatNoTag($L)", writer, value);
            case FIXED64, SFIXED64 -> CodeBlock.of("$L.writeFixed64NoTag($L)", writer, value);
            case DOUBLE -> CodeBlock.of("$L.writeDoubleNoTag($L)", writer, value);
            case STRING -> CodeBlock.of("$L.writeStringNoTag($L)", writer, value);
            case BYTES -> CodeBlock.of("$L.writeBytesNoTag($L)", writer, value);
            default -> CodeBlock.of("$L.writeInt32NoTag($L)", writer, value);
        };
    }

    static CodeBlock readCall(FieldModel field) {
        if (field.byteBuffer) {
            return CodeBlock.of("reader.readByteBuffer()");
        }
        return switch (field.protoType) {
            case INT32 -> CodeBlock.of("reader.readInt32()");
            case UINT32 -> CodeBlock.of("reader.readUInt32()");
            case SINT32 -> CodeBlock.of("reader.readSInt32()");
            case INT64 -> CodeBlock.of("reader.readInt64()");
            case UINT64 -> CodeBlock.of("reader.readUInt64()");
            case SINT64 -> CodeBlock.of("reader.readSInt64()");
            case BOOL -> CodeBlock.of("reader.readBool()");
            case FIXED32 -> CodeBlock.of("reader.readFixed32()");
            case SFIXED32 -> CodeBlock.of("reader.readSFixed32()");
            case FLOAT -> CodeBlock.of("reader.readFloat()");
            case FIXED64 -> CodeBlock.of("reader.readFixed64()");
            case SFIXED64 -> CodeBlock.of("reader.readSFixed64()");
            case DOUBLE -> CodeBlock.of("reader.readDouble()");
            case STRING -> CodeBlock.of("reader.readString()");
            case BYTES -> CodeBlock.of("reader.readBytes()");
            default -> CodeBlock.of("reader.readInt32()");
        };
    }

    static CodeBlock mapMissingDefault(FieldModel part) {
        if (part.kind == FieldKind.MESSAGE) {
            throw new IllegalStateException("message map default must decode from exhausted ProtoReader");
        }
        if (part.kind == FieldKind.ENUM) {
            return CodeBlock.of("$L(0)", enumFrom(part.enumModel));
        }
        if (part.byteBuffer) {
            return CodeBlock.of("$T.allocate(0)", BYTE_BUFFER);
        }
        return switch (part.protoType) {
            case BOOL -> CodeBlock.of("false");
            case STRING -> CodeBlock.of("$S", "");
            case BYTES -> CodeBlock.of("new byte[0]");
            case FLOAT -> CodeBlock.of("0F");
            case DOUBLE -> CodeBlock.of("0D");
            case INT64, UINT64, SINT64, FIXED64, SFIXED64 -> CodeBlock.of("0L");
            default -> CodeBlock.of("0");
        };
    }

    // ---- Unknown-field helpers ----

    static String oneofEnumConstName(int firstCaseNumber) {
        return "_ONEOF_ENUMS_" + firstCaseNumber;
    }

    static String oneofEnumExcludedConstName(int firstCaseNumber, int excludedCaseNumber) {
        return "_ONEOF_ENUMS_" + firstCaseNumber + "_EX_" + excludedCaseNumber;
    }

    static void emitUnknown(CodeBlock.Builder b, WireMessagePlan plan, boolean computeSize) {
        MessageModel model = plan.model();
        if (model.unknown == null) {
            return;
        }
        String uLocal = model.unknown.localName();
        b.addStatement("$T $L = $L", UNKNOWN_FIELDS, uLocal, model.unknown.readExpr());
        b.beginControlFlow("if ($L != null)", uLocal);
        if (computeSize) {
            b.addStatement("_size += $L.serializedSize()", uLocal);
        } else {
            b.addStatement("$L.writeTo(writer)", uLocal);
        }
        b.endControlFlow();
    }

    static void emitUnknownExclusionChecks(CodeBlock.Builder b, List<WireMessagePlan.WireFieldPlan> fields) {
        for (WireMessagePlan.WireFieldPlan fp : fields) {
            FieldModel field = fp.field();
            if (field.kind == FieldKind.ENUM) {
                loadField(b, field);
                emitSingularEnumExclusion(b, field);
            } else if (field.kind == FieldKind.ONEOF && !fp.oneofEnumNumbers().isEmpty()) {
                loadField(b, field);
                emitOneofEnumExclusion(b, fp);
            }
        }
    }

    private static void emitSingularEnumExclusion(CodeBlock.Builder b, FieldModel field) {
        if (field.javaOptional) {
            if (field.enumModel.unrecognized != null) {
                b.beginControlFlow("if ($L != null && $L.isPresent() && $L.get() != $L)",
                    field.localName, field.localName, field.localName,
                    enumConstant(field.enumModel, field.enumModel.unrecognized));
            } else {
                b.beginControlFlow("if ($L != null && $L.isPresent())", field.localName, field.localName);
            }
        } else if (field.enumModel.unrecognized != null) {
            b.beginControlFlow("if ($L != null && $L != $L)",
                field.localName, field.localName, enumConstant(field.enumModel, field.enumModel.unrecognized));
        } else {
            b.beginControlFlow("if ($L != null)", field.localName);
        }
        b.addStatement("_excl[_exclN++] = $L", field.number);
        b.endControlFlow();
    }

    private static void emitOneofEnumExclusion(CodeBlock.Builder b, WireMessagePlan.WireFieldPlan fp) {
        FieldModel field = fp.field();
        CodeBlock.Builder cond = CodeBlock.builder();
        cond.add("$L != null", field.localName);
        for (WireMessagePlan.WireOneofCasePlan cp : fp.oneofCasePlans()) {
            OneofCaseModel c = cp.oneofCase();
            if (c.payload == null || c.payload.kind != FieldKind.ENUM) {
                continue;
            }
            EnumModel enums = c.payload.enumModel;
            if (c.accessor != null) {
                String uc = "_uc_" + c.number;
                if (enums.unrecognized != null) {
                    cond.add(" && !($L instanceof $T $L && ($L.$L == null || $L.$L == $L))",
                        field.localName, oneofCaseType(c), uc, uc, c.accessor, uc, c.accessor,
                        enumConstant(enums, enums.unrecognized));
                } else {
                    cond.add(" && !($L instanceof $T $L && $L.$L == null)",
                        field.localName, oneofCaseType(c), uc, uc, c.accessor);
                }
            } else if (enums.unrecognized != null) {
                cond.add(" && $L != $L", field.localName, enumConstant(enums, enums.unrecognized));
            }
        }
        b.beginControlFlow("if ($L)", cond.build());
        for (int number : fp.oneofEnumNumbers()) {
            b.addStatement("_excl[_exclN++] = $L", number);
        }
        b.endControlFlow();
    }
}

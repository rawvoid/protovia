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

package io.github.rawvoid.protovia.processor.gen;

import com.palantir.javapoet.*;
import io.github.rawvoid.protovia.ProtoType;
import io.github.rawvoid.protovia.processor.model.CollectionKind;
import io.github.rawvoid.protovia.processor.model.EnumModel;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.OneofCaseModel;
import io.github.rawvoid.protovia.processor.model.PrimitiveListSpec;
import io.github.rawvoid.protovia.processor.model.WellKnownType;
import io.github.rawvoid.protovia.wire.CodedSize;
import io.github.rawvoid.protovia.wire.WireType;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

import static io.github.rawvoid.protovia.processor.gen.GenTypes.*;
import static io.github.rawvoid.protovia.processor.gen.WireTypes.*;
import static io.github.rawvoid.protovia.processor.model.Names.enumFrom;
import static io.github.rawvoid.protovia.processor.model.Names.enumNumberOf;

/**
 * Shared {@link CodeBlock} fragments and statement patterns for size / write / read.
 *
 * @author Rawvoid
 */
final class WireCodegen {

    static final int SPLIT_THRESHOLD = 80;
    static final int CHUNK_SIZE = 40;

    private WireCodegen() {
    }

    static boolean shouldSplit(MessageModel model) {
        int units = 0;
        for (FieldModel field : model.fields) {
            units += fieldUnits(field);
            if (units > SPLIT_THRESHOLD) {
                return true;
            }
        }
        return false;
    }

    static boolean shouldSplitRead(MessageModel model) {
        return shouldSplit(model) || (model.record && model.recordComponents.size() > SPLIT_THRESHOLD);
    }

    static boolean usesLazyUnknown(MessageModel model) {
        return model.unknown != null && (model.instantiation.usesLocals() || !shouldSplitRead(model));
    }

    static boolean outlineUnknown(MessageModel model) {
        return model.unknown != null && (shouldSplit(model) || countUnknownEnumExclusions(model) > 0);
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

    static CodeBlock matchTagExpr(int tagValue, String tagConst) {
        if ((tagValue & ~0x7F) == 0) {
            return CodeBlock.of("$T.matchTag1(reader, $L)", WIRE_SPI, tagConst);
        }
        if ((tagValue & ~0x3FFF) == 0) {
            return CodeBlock.of("$T.matchTag2(reader, $L_LE)", WIRE_SPI, tagConst);
        }
        throw new IllegalStateException("tag exceeds 2 bytes: " + tagValue);
    }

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

    enum PackedOp {
        READ,
        SIZE,
        WRITE
    }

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

    static List<Integer> oneofEnumNumbers(FieldModel field) {
        List<Integer> numbers = new ArrayList<>();
        for (OneofCaseModel c : field.oneofCases) {
            if (c.payload != null && c.payload.kind == FieldKind.ENUM) {
                numbers.add(c.number);
            }
        }
        return numbers;
    }

    static String oneofEnumConstName(int firstCaseNumber) {
        return "_ONEOF_ENUMS_" + firstCaseNumber;
    }

    static String oneofEnumExcludedConstName(int firstCaseNumber, int excludedCaseNumber) {
        return "_ONEOF_ENUMS_" + firstCaseNumber + "_EX_" + excludedCaseNumber;
    }

    static List<List<FieldModel>> chunkFields(List<FieldModel> fields) {
        List<List<FieldModel>> chunks = new ArrayList<>();
        List<FieldModel> current = new ArrayList<>();
        int currentUnits = 0;
        for (FieldModel field : fields) {
            int units = fieldUnits(field);
            if (!current.isEmpty() && currentUnits + units > CHUNK_SIZE) {
                chunks.add(current);
                current = new ArrayList<>();
                currentUnits = 0;
            }
            current.add(field);
            currentUnits += units;
        }
        if (!current.isEmpty()) {
            chunks.add(current);
        }
        return chunks;
    }

    static <T> List<List<T>> chunkList(List<T> items) {
        List<List<T>> chunks = new ArrayList<>();
        for (int i = 0; i < items.size(); i += CHUNK_SIZE) {
            chunks.add(items.subList(i, Math.min(i + CHUNK_SIZE, items.size())));
        }
        return chunks;
    }

    private static int fieldUnits(FieldModel field) {
        return switch (field.kind) {
            case ONEOF -> {
                int units = 0;
                for (OneofCaseModel c : field.oneofCases) {
                    units += (c.payload != null && c.payload.kind == FieldKind.ENUM) ? 2 : 1;
                }
                yield Math.max(1, units);
            }
            case REPEATED -> {
                if (field.packable()) {
                    yield field.array && field.element.kind == FieldKind.ENUM ? 4 : 3;
                }
                yield field.array || (field.element != null && field.element.kind == FieldKind.MESSAGE) ? 2 : 1;
            }
            case MAP -> field.deterministic ? 2 : 1;
            case SCALAR, ENUM, MESSAGE -> 1;
        };
    }

    static void loadField(CodeBlock.Builder b, FieldModel field) {
        b.addStatement("$T $L = $L", javaType(field), field.localName, field.readExpr);
    }

    static TypeName wireLocalType(FieldModel field) {
        return switch (field.protoType) {
            case INT32, UINT32, SINT32, FIXED32, SFIXED32 -> TypeName.INT;
            case INT64, UINT64, SINT64, FIXED64, SFIXED64 -> TypeName.LONG;
            case BOOL -> TypeName.BOOLEAN;
            case FLOAT -> TypeName.FLOAT;
            case DOUBLE -> TypeName.DOUBLE;
            case STRING -> ClassName.get(String.class);
            case BYTES -> ArrayTypeName.of(TypeName.BYTE);
            default -> TypeName.INT;
        };
    }

    static TypeName wireBoxedType(FieldModel field) {
        return wireLocalType(field).box();
    }

    static boolean isDeterministicAdaptedKey(FieldModel field) {
        return field.deterministic && field.mapKey.adapterType != null;
    }

    static TypeName mapEntryKeyParamType(FieldModel field) {
        return isDeterministicAdaptedKey(field) ? wireBoxedType(field.mapKey) : boxedType(field.mapKey);
    }

    static TypeName mapReadLocalType(FieldModel part) {
        if (part.adapterType != null) {
            return wireLocalType(part);
        }
        if (part.kind == FieldKind.SCALAR && !part.byteArray && !part.byteBuffer) {
            return wireLocalType(part);
        }
        return boxedType(part);
    }

    static boolean isLazyMapValue(FieldModel value) {
        return value.kind == FieldKind.MESSAGE || value.protoType == ProtoType.BYTES;
    }

    static String wireLocal(FieldModel field) {
        return "_wire_" + field.number;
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

    /**
     * Begins a loop over map entries in write order: sorted by wire key (cached in {@code SizeCache})
     * when {@link FieldModel#deterministic} is set, otherwise {@code entrySet()}.
     * Size and write use the exact same order so {@code SizeCache} slots and objects stay aligned.
     */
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
            if (computeSize) {
                b.addStatement("$T $L = $L", arrayType, sorted, sortCall);
                b.addStatement("cache.pushObject($L)", sorted);
            } else {
                b.addStatement("$T $L = $T.takeObjectOrNull(writer)", arrayType, sorted, WIRE_SPI);
                b.beginControlFlow("if ($L == null)", sorted);
                b.addStatement("$L = $L", sorted, sortCall);
                b.endControlFlow();
            }
            b.beginControlFlow("for ($T _e : $L)", entryType, sorted);
        } else {
            TypeName entryType = ParameterizedTypeName.get(
                MAP_ENTRY, boxedType(field.mapKey), boxedType(field.mapValue));
            TypeName arrayType = ArrayTypeName.of(entryType);
            CodeBlock sortCall = CodeBlock.of("$T.sortedEntriesArray($L, $L)",
                PROTO_MAPS, field.localName, wireKeyOrder(field.mapKey.protoType));
            if (computeSize) {
                b.addStatement("$T $L = $L", arrayType, sorted, sortCall);
                b.addStatement("cache.pushObject($L)", sorted);
            } else {
                b.addStatement("$T $L = $T.takeObjectOrNull(writer)", arrayType, sorted, WIRE_SPI);
                b.beginControlFlow("if ($L == null)", sorted);
                b.addStatement("$L = $L", sorted, sortCall);
                b.endControlFlow();
            }
            b.beginControlFlow("for ($T _e : $L)", entryType, sorted);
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

    static String oneofWireLocal(OneofCaseModel c) {
        return "_wire_" + c.number;
    }

    static CodeBlock computeNestedSize(FieldModel field, String valueVar) {
        if (field.wellKnownType != null) {
            return CodeBlock.of("$L.computeSize($L)", codecInstance(field), valueVar);
        }
        return CodeBlock.of("$L.computeSize($L, cache)", codecInstance(field), valueVar);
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

    static CodeBlock fromWire(FieldModel field, CodeBlock read) {
        return CodeBlock.of("$L.fromWire($L)", adapterInstance(field), read);
    }

    static void writeTag(CodeBlock.Builder b, int tagValue, Object tagExpr) {
        if ((tagValue & ~0x7F) == 0) {
            b.addStatement("writer.writeRawByte($L)", tagExpr);
        } else if ((tagValue & ~0x3FFF) == 0) {
            if (tagExpr instanceof String name) {
                b.addStatement("$T.writeRawShort(writer, $L_LE)", WIRE_SPI, name);
            } else {
                b.addStatement("$T.writeRawShort(writer, $L)", WIRE_SPI, encodeTwoByteVarintLe(tagValue));
            }
        } else {
            b.addStatement("writer.writeUInt32NoTag($L)", tagExpr);
        }
    }

    static void writeMessagePayload(CodeBlock.Builder b, FieldModel field, String value, String sizeLocal) {
        CodeBlock codec = codecInstance(field);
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
        CodeBlock codec = codecInstance(field);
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
        CodeBlock codec = codecInstance(field);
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

    static boolean isKnownRandomAccessList(FieldModel field) {
        if (field.collectionKind != CollectionKind.LIST || field.array) {
            return false;
        }
        TypeName raw = rawTypeName(javaType(field));
        if (ARRAY_LIST.equals(raw)) {
            return true;
        }
        PrimitiveListSpec spec = PrimitiveListSpec.of(field);
        return spec != null && primitiveListType(spec).equals(raw);
    }

    static boolean isKnownNonRandomAccessList(FieldModel field) {
        return field.collectionKind == CollectionKind.LIST
            && !field.array
            && LINKED_LIST.equals(rawTypeName(javaType(field)));
    }

    static boolean needsRandomAccessDispatch(FieldModel field) {
        return field.kind == FieldKind.REPEATED
            && field.collectionKind == CollectionKind.LIST
            && !field.array
            && !(field.packed && field.packable())
            && !isKnownRandomAccessList(field)
            && !isKnownNonRandomAccessList(field);
    }

    static boolean listSizeFallbackNeedsCache(FieldModel field) {
        return (field.element.kind == FieldKind.MESSAGE && cachesMessageSize(field.element))
            || (field.element.kind == FieldKind.SCALAR && cachesAdaptedWire(field.element));
    }

    static String unpackedListSizeHelper(FieldModel field) {
        return "_sizeList_" + field.number;
    }

    static String unpackedListWriteHelper(FieldModel field) {
        return "_writeList_" + field.number;
    }

    static void emitUnpackedElementSize(CodeBlock.Builder b, FieldModel field) {
        nullElementCheck(b, field.element, "item", field.name);
        if (field.element.kind == FieldKind.ENUM) {
            b.addStatement("size += $L",
                enumSizeCall(field.number, CodeBlock.of("$L(item)", enumNumberOf(field.element.enumModel))));
        } else if (field.element.kind == FieldKind.MESSAGE) {
            if (cachesMessageSize(field.element)) {
                b.addStatement("int itemSlot = cache.reserve()");
                b.addStatement("int itemSize = $L", computeNestedSize(field.element, "item"));
                b.addStatement("cache.set(itemSlot, itemSize)");
                b.addStatement("size += $L", lengthDelimitedSizeCall(field.number, "itemSize"));
            } else {
                b.addStatement("size += $L",
                    lengthDelimitedSizeCall(field.number, computeNestedSize(field.element, "item")));
            }
        } else {
            String value = adaptedValueForSize(b, field.element, "item", "itemWire");
            b.addStatement("size += $L", sizeCall(field.element, field.number, value));
        }
    }

    static void emitUnpackedElementWrite(CodeBlock.Builder b, FieldModel field, int tagValue, String tag) {
        nullElementCheck(b, field.element, "item", field.name);
        if (field.element.kind == FieldKind.ENUM) {
            writeTag(b, tagValue, tag);
            b.addStatement("writer.writeInt32NoTag($L(item))", enumNumberOf(field.element.enumModel));
        } else if (field.element.kind == FieldKind.MESSAGE) {
            writeTag(b, tagValue, tag);
            writeMessagePayload(b, field.element, "item", "itemSize");
        } else {
            String value = adaptedValueForWrite(b, field.element, "item", "itemWire");
            writeTag(b, tagValue, tag);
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
        FieldModel field,
        BiConsumer<CodeBlock.Builder, OneofCaseModel> caseBody) {
        b.beginControlFlow("if ($L != null)", field.localName);
        boolean first = true;
        for (OneofCaseModel c : field.oneofCases) {
            if (first) {
                b.beginControlFlow("if ($L instanceof $T _c)", field.localName, oneofCaseType(c));
            } else {
                b.nextControlFlow("else if ($L instanceof $T _c)", field.localName, oneofCaseType(c));
            }
            first = false;
            caseBody.accept(b, c);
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

    static CodeBlock sizeCall(FieldModel field, int number, String value) {
        int tagSize = CodedSize.tag(number);
        return switch (field.protoType) {
            case INT32 -> CodeBlock.of("$L + $T.int32($L)", tagSize, CODED_SIZE, value);
            case UINT32 -> CodeBlock.of("$L + $T.uint32($L)", tagSize, CODED_SIZE, value);
            case SINT32 -> CodeBlock.of("$L + $T.sint32($L)", tagSize, CODED_SIZE, value);
            case INT64 -> CodeBlock.of("$L + $T.int64($L)", tagSize, CODED_SIZE, value);
            case UINT64 -> CodeBlock.of("$L + $T.uint64($L)", tagSize, CODED_SIZE, value);
            case SINT64 -> CodeBlock.of("$L + $T.sint64($L)", tagSize, CODED_SIZE, value);
            case BOOL -> CodeBlock.of("$L", tagSize + 1);
            case FIXED32, SFIXED32, FLOAT -> CodeBlock.of("$L", tagSize + 4);
            case FIXED64, SFIXED64, DOUBLE -> CodeBlock.of("$L", tagSize + 8);
            case STRING -> CodeBlock.of("$L + $T.stringNoTag($L)", tagSize, CODED_SIZE, value);
            case BYTES -> CodeBlock.of("$L + $T.bytesNoTag($L)", tagSize, CODED_SIZE, value);
            default -> CodeBlock.of("$L + $T.int32($L)", tagSize, CODED_SIZE, value);
        };
    }

    static CodeBlock enumSizeCall(int number, CodeBlock numExpr) {
        return CodeBlock.of("$L + $T.int32($L)", CodedSize.tag(number), CODED_SIZE, numExpr);
    }

    static CodeBlock lengthDelimitedSizeCall(int number, Object dataSizeExpr) {
        return CodeBlock.of("$L + $T.lengthDelimitedNoTag($L)", CodedSize.tag(number), CODED_SIZE, dataSizeExpr);
    }

    static CodeBlock sizeNoTag(FieldModel field, String value) {
        return switch (field.protoType) {
            case INT32 -> CodeBlock.of("$T.int32($L)", CODED_SIZE, value);
            case UINT32 -> CodeBlock.of("$T.uint32($L)", CODED_SIZE, value);
            case SINT32 -> CodeBlock.of("$T.sint32($L)", CODED_SIZE, value);
            case INT64 -> CodeBlock.of("$T.int64($L)", CODED_SIZE, value);
            case UINT64 -> CodeBlock.of("$T.uint64($L)", CODED_SIZE, value);
            case SINT64 -> CodeBlock.of("$T.sint64($L)", CODED_SIZE, value);
            case BOOL -> CodeBlock.of("$T.bool($L)", CODED_SIZE, value);
            case FIXED32, SFIXED32, FLOAT -> CodeBlock.of("4");
            case FIXED64, SFIXED64, DOUBLE -> CodeBlock.of("8");
            default -> CodeBlock.of("$T.int32($L)", CODED_SIZE, value);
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

    static CodeBlock wrapOptional(FieldModel field, CodeBlock expr) {
        if (field.javaOptional) {
            return CodeBlock.of("$T.of($L)", OPTIONAL, expr);
        }
        return expr;
    }

    static CodeBlock wrapOptional(FieldModel field, String expr) {
        return wrapOptional(field, CodeBlock.of("$L", expr));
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

    static CodeBlock collectionEnsure(String container, FieldModel field) {
        TypeName raw = rawTypeName(javaType(field));
        ClassName impl = implType(field);
        if (field.collectionKind == CollectionKind.LIST && LIST.equals(raw) && !field.array) {
            PrimitiveListSpec spec = PrimitiveListSpec.of(field);
            if (spec != null) {
                return CodeBlock.of("$T.$L($L)", PROTO_LISTS, primitiveEnsureMethod(spec), container);
            }
            if (ARRAY_LIST.equals(impl)) {
                return CodeBlock.of("$T.ensureArrayList($L)", PROTO_LISTS, container);
            }
        }
        if (field.collectionKind == CollectionKind.SET && SET.equals(raw) && LINKED_HASH_SET.equals(impl)) {
            return CodeBlock.of("$T.ensureLinkedHashSet($L)", PROTO_LISTS, container);
        }
        CodeBlock ctor = implConstructorRef(field);
        return switch (field.collectionKind) {
            case SET -> CodeBlock.of("$T.ensureMutableSet($L, $L)", PROTO_LISTS, container, ctor);
            case COLLECTION -> CodeBlock.of("$T.ensureMutableCollection($L, $L)", PROTO_LISTS, container, ctor);
            case LIST -> PrimitiveListSpec.of(field) != null && !field.array
                ? CodeBlock.of("$T.ensureMutablePrimitiveList($L, $L)", PROTO_LISTS, container, ctor)
                : CodeBlock.of("$T.ensureMutableList($L, $L)", PROTO_LISTS, container, ctor);
            case NONE -> throw new IllegalStateException("unexpected non-collection field " + field.name);
        };
    }

    static CodeBlock mapEnsure(String container, FieldModel field) {
        if (MAP.equals(rawTypeName(javaType(field))) && LINKED_HASH_MAP.equals(implType(field))) {
            return CodeBlock.of("$T.ensureLinkedHashMap($L)", PROTO_LISTS, container);
        }
        return CodeBlock.of("$T.ensureMutableMap($L, $L)", PROTO_LISTS, container, implConstructorRef(field));
    }

    static boolean usesMonomorphicEnsure(FieldModel field) {
        TypeName raw = rawTypeName(javaType(field));
        ClassName impl = implType(field);
        if (field.kind == FieldKind.MAP) {
            return MAP.equals(raw) && LINKED_HASH_MAP.equals(impl);
        }
        if (field.collectionKind == CollectionKind.LIST && LIST.equals(raw) && !field.array) {
            return PrimitiveListSpec.of(field) != null || ARRAY_LIST.equals(impl);
        }
        return field.collectionKind == CollectionKind.SET && SET.equals(raw) && LINKED_HASH_SET.equals(impl);
    }

    private static String primitiveEnsureMethod(PrimitiveListSpec spec) {
        return switch (spec) {
            case INT -> "ensureIntList";
            case LONG -> "ensureLongList";
            case FLOAT -> "ensureFloatList";
            case DOUBLE -> "ensureDoubleList";
            case BOOLEAN -> "ensureBooleanList";
        };
    }

    static TypeName arrayBuilderType(FieldModel field) {
        PrimitiveListSpec spec = PrimitiveListSpec.of(field);
        if (spec != null) {
            return primitiveListType(spec);
        }
        return ParameterizedTypeName.get(ARRAY_LIST, boxedType(field.element));
    }

    static CodeBlock toArray(FieldModel field, String listVar) {
        PrimitiveListSpec spec = PrimitiveListSpec.of(field);
        if (spec != null) {
            return CodeBlock.of("$L.$L()", listVar, spec.toArray());
        }
        return CodeBlock.of("$L.toArray($T[]::new)", listVar, javaType(field.element));
    }

    static CodeBlock primitiveAdd(FieldModel field, String list, CodeBlock value) {
        PrimitiveListSpec spec = PrimitiveListSpec.of(field);
        if (spec == null) {
            return null;
        }
        return CodeBlock.of("$T.$L($L, $L)", PROTO_LISTS, spec.add(), list, value);
    }

    static void packedElements(CodeBlock.Builder b, FieldModel field, boolean write) {
        String list = write ? field.localName : "values";
        b.beginControlFlow("for ($T item : $L)", javaType(field.element), list);
        nullElementCheck(b, field.element, "item", field.name);
        String value = adaptedValue(b, field.element, "item", "itemWire");
        if (write) {
            if (field.element.kind == FieldKind.ENUM) {
                b.addStatement("writer.writeInt32NoTag($L(item))", enumNumberOf(field.element.enumModel));
            } else {
                b.addStatement("$L", writeNoTag("writer", field.element, value));
            }
        } else if (packedFixedWidth(field.element) == 0) {
            if (field.element.kind == FieldKind.ENUM) {
                b.addStatement("packed += $T.enumValue($L(item))",
                    CODED_SIZE, enumNumberOf(field.element.enumModel));
            } else {
                b.addStatement("packed += $L", sizeNoTag(field.element, value));
            }
        }
        b.endControlFlow();
    }

    static void mapEntrySizeAdd(
        CodeBlock.Builder b, FieldModel part, String var, int number, String sizeVar, boolean preAdapted) {
        if (part.kind == FieldKind.MESSAGE) {
            if (cachesMessageSize(part)) {
                b.addStatement("int $LSlot = cache.reserve()", var);
                b.addStatement("int $LSize = $L", var, computeNestedSize(part, var));
                b.addStatement("cache.set($LSlot, $LSize)", var, var);
                b.addStatement("$L += $L", sizeVar, lengthDelimitedSizeCall(number, var + "Size"));
            } else {
                b.addStatement("$L += $L", sizeVar,
                    lengthDelimitedSizeCall(number, computeNestedSize(part, var)));
            }
            return;
        }
        if (part.kind == FieldKind.ENUM) {
            b.addStatement("int $LN = $L($L)", var, enumNumberOf(part.enumModel), var);
            b.beginControlFlow("if ($LN != 0)", var);
            b.addStatement("$L += $L", sizeVar, enumSizeCall(number, CodeBlock.of("$LN", var)));
            b.endControlFlow();
            return;
        }
        String sizeValue = var;
        if (preAdapted) {
            b.beginControlFlow("if ($L)", wireDefaultPresent(part.protoType, sizeValue));
        } else if (part.adapterType != null) {
            sizeValue = var + "Wire";
            assignToWireForSize(b, part, var, sizeValue);
            b.beginControlFlow("if ($L)", wireDefaultPresent(part.protoType, sizeValue));
        } else {
            b.beginControlFlow("if ($L)", mapDefaultSkip(part, var));
        }
        b.addStatement("$L += $L", sizeVar, sizeCall(part, number, sizeValue));
        b.endControlFlow();
    }

    static void mapEntryPartWrite(
        CodeBlock.Builder b, FieldModel part, String var, int number, boolean preAdapted) {
        int tag = WireType.tag(number, unpackedWire(part));
        if (part.kind == FieldKind.MESSAGE) {
            writeTag(b, tag, tag);
            writeMessagePayload(b, part, var, var + "Size");
            return;
        }
        if (part.kind == FieldKind.ENUM) {
            b.addStatement("int $LN = $L($L)", var, enumNumberOf(part.enumModel), var);
            b.beginControlFlow("if ($LN != 0)", var);
            writeTag(b, tag, tag);
            b.addStatement("writer.writeInt32NoTag($LN)", var);
            b.endControlFlow();
            return;
        }
        String writeValue = var;
        if (preAdapted) {
            b.beginControlFlow("if ($L)", wireDefaultPresent(part.protoType, writeValue));
        } else if (part.adapterType != null) {
            writeValue = var + "Wire";
            assignToWireForWrite(b, part, var, writeValue);
            b.beginControlFlow("if ($L)", wireDefaultPresent(part.protoType, writeValue));
        } else {
            b.beginControlFlow("if ($L)", mapDefaultSkip(part, var));
        }
        writeTag(b, tag, tag);
        b.addStatement("$L", writeNoTag("writer", part, writeValue));
        b.endControlFlow();
    }

    static void mapPartAssign(CodeBlock.Builder b, FieldModel part, String var, boolean freshMessage) {
        if (part.kind == FieldKind.MESSAGE) {
            if (freshMessage) {
                emitReadMessageFreshAssign(b, part, var);
            } else {
                emitReadMessageMerge(b, part, boxedType(part), var, var);
            }
            return;
        }
        if (part.kind == FieldKind.ENUM) {
            b.addStatement("int $LN = reader.readEnum()", var);
            b.addStatement("$T $LE = $L($LN)", enumType(part.enumModel), var, enumFrom(part.enumModel), var);
            if (part.enumModel.unrecognized != null) {
                b.beginControlFlow("if ($LE != null && $LE != $L)",
                    var, var, enumConstant(part.enumModel, part.enumModel.unrecognized));
            } else {
                b.beginControlFlow("if ($LE != null)", var);
            }
            b.addStatement("$L = $LE", var, var);
            b.addStatement("_unknownEnum = false");
            b.nextControlFlow("else");
            b.addStatement("_unknownEnum = true");
            b.endControlFlow();
            return;
        }
        b.addStatement("$L = $L", var, readCall(part));
    }

    static void emitUnknown(CodeBlock.Builder b, MessageModel model, boolean computeSize) {
        if (model.unknown == null) {
            return;
        }
        String uLocal = model.unknown.localName();
        b.addStatement("$T $L = $L", UNKNOWN_FIELDS, uLocal, model.unknown.readExpr());
        int maxExcluded = countUnknownEnumExclusions(model);
        if (maxExcluded == 0) {
            b.beginControlFlow("if ($L != null)", uLocal);
            if (computeSize) {
                b.addStatement("size += $L.serializedSize()", uLocal);
            } else {
                b.addStatement("$L.writeTo(writer)", uLocal);
            }
            b.endControlFlow();
            return;
        }
        b.beginControlFlow("if ($L != null && !$L.isEmpty())", uLocal, uLocal);
        b.addStatement("int[] _excl = new int[$L]", maxExcluded);
        b.addStatement("int _exclN = 0");
        emitUnknownExclusionChecks(b, model.fields, false);
        if (computeSize) {
            b.addStatement("size += $T.serializedSizeExcluding($L, _excl, _exclN)", UNKNOWN_FIELDS_SUPPORT, uLocal);
        } else {
            b.addStatement("$T.writeToExcluding($L, writer, _excl, _exclN)", UNKNOWN_FIELDS_SUPPORT, uLocal);
        }
        b.endControlFlow();
    }

    static int countUnknownEnumExclusions(MessageModel model) {
        int count = 0;
        for (FieldModel field : model.fields) {
            if (field.kind == FieldKind.ENUM) {
                count++;
            } else if (field.kind == FieldKind.ONEOF) {
                for (OneofCaseModel c : field.oneofCases) {
                    if (c.payload != null && c.payload.kind == FieldKind.ENUM) {
                        count++;
                    }
                }
            }
        }
        return count;
    }

    static List<FieldModel> unknownExclusionFields(MessageModel model) {
        List<FieldModel> result = new ArrayList<>();
        for (FieldModel field : model.fields) {
            if (field.kind == FieldKind.ENUM) {
                result.add(field);
            } else if (field.kind == FieldKind.ONEOF) {
                for (OneofCaseModel c : field.oneofCases) {
                    if (c.payload != null && c.payload.kind == FieldKind.ENUM) {
                        result.add(field);
                        break;
                    }
                }
            }
        }
        return result;
    }

    static void emitUnknownExclusionChecks(CodeBlock.Builder b, List<FieldModel> fields, boolean loadFromValue) {
        for (FieldModel field : fields) {
            if (field.kind == FieldKind.ENUM) {
                if (loadFromValue) {
                    loadField(b, field);
                }
                emitSingularEnumExclusion(b, field);
            } else if (field.kind == FieldKind.ONEOF) {
                boolean hasEnum = false;
                for (OneofCaseModel c : field.oneofCases) {
                    if (c.payload != null && c.payload.kind == FieldKind.ENUM) {
                        hasEnum = true;
                        break;
                    }
                }
                if (hasEnum) {
                    if (loadFromValue) {
                        loadField(b, field);
                    }
                    emitOneofEnumExclusion(b, field);
                }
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

    private static void emitOneofEnumExclusion(CodeBlock.Builder b, FieldModel field) {
        List<OneofCaseModel> enumCases = new ArrayList<>();
        for (OneofCaseModel c : field.oneofCases) {
            if (c.payload != null && c.payload.kind == FieldKind.ENUM) {
                enumCases.add(c);
            }
        }
        if (enumCases.isEmpty()) {
            return;
        }
        CodeBlock.Builder cond = CodeBlock.builder();
        cond.add("$L != null", field.localName);
        for (OneofCaseModel c : enumCases) {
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
        for (OneofCaseModel c : enumCases) {
            b.addStatement("_excl[_exclN++] = $L", c.number);
        }
        b.endControlFlow();
    }
}

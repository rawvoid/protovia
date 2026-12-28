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

package io.github.rawvoid.protovia.processor.gen.json;

import com.palantir.javapoet.ArrayTypeName;
import com.palantir.javapoet.ClassName;
import com.palantir.javapoet.CodeBlock;
import com.palantir.javapoet.MethodSpec;
import com.palantir.javapoet.ParameterizedTypeName;
import com.palantir.javapoet.TypeName;
import com.palantir.javapoet.TypeSpec;
import io.github.rawvoid.protovia.ProtoType;
import io.github.rawvoid.protovia.processor.gen.EmitSupport;
import io.github.rawvoid.protovia.processor.model.EnumModel;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.Names;

import javax.lang.model.element.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.HASH_SET;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.MAP_ENTRY;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.PROTO_EXCEPTION;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.PROTO_MAPS;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.PROTO_MAPS_KEYED_ENTRY;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.SET;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.adapterInstance;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.boxedType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.enumConstant;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.enumType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.javaType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.newImpl;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.wireBoxedType;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_READER;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_RUNTIME;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_SPI;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_TOKEN;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_WRITER;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.jsonCodecInstance;

/**
 * Emits private helper methods (enum conversion and map read/write) for a generated
 * {@code XxxJsonCodec}.
 *
 * @author Rawvoid
 */
final class JsonHelperEmitter {

    private JsonHelperEmitter() {
    }

    /**
     * Emits all required private helper methods onto {@code type}.
     *
     * @param type target codec class builder
     * @param plan precomputed JSON plan containing slots and resolved adapter bindings
     */
    static void emit(TypeSpec.Builder type, JsonMessagePlan plan) {
        JsonSlots slots = plan.slots();
        for (EnumModel enumModel : slots.uniqueEnums()) {
            type.addMethod(EmitSupport.buildEnumNumberOf(enumModel));
            type.addMethod(buildEnumJsonNameOf(enumModel));
            type.addMethod(buildEnumJsonWrite(enumModel));
            type.addMethod(buildEnumJsonRead(enumModel));
        }
        for (FieldModel field : slots.mapFields()) {
            type.addMethod(buildMapWrite(field, plan));
            type.addMethod(buildMapRead(field, plan));
        }
    }

    private static MethodSpec buildEnumJsonNameOf(EnumModel enumModel) {
        CodeBlock.Builder body = CodeBlock.builder();
        body.add("return switch (value) {\n");
        body.indent();
        for (EnumModel.Constant c : enumModel.constants) {
            body.addStatement("case $L -> $L", c.name(), JsonNames.enumConstField(enumModel, c.name()));
        }
        if (enumModel.unrecognized != null) {
            body.addStatement("case $L -> throw $T.encodeError($S)",
                enumModel.unrecognized,
                PROTO_EXCEPTION,
                enumModel.typeName + "." + enumModel.unrecognized + " has no JSON name");
        }
        body.unindent();
        body.add("};\n");
        return MethodSpec.methodBuilder(JsonNames.enumJsonNameOf(enumModel))
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(ArrayTypeName.of(TypeName.BYTE))
            .addParameter(enumType(enumModel), "value")
            .addCode(body.build())
            .build();
    }

    private static MethodSpec buildEnumJsonWrite(EnumModel enumModel) {
        CodeBlock.Builder body = CodeBlock.builder();
        body.beginControlFlow("if (writer.options().printEnumsAsInts())");
        body.addStatement("writer.writeInt32($L(value))", Names.enumNumberOf(enumModel));
        body.nextControlFlow("else");
        body.addStatement("$T.writeRawQuotedAscii(writer, $L(value))", JSON_SPI, JsonNames.enumJsonNameOf(enumModel));
        body.endControlFlow();
        return MethodSpec.methodBuilder(JsonNames.enumJsonWrite(enumModel))
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.VOID)
            .addParameter(JSON_WRITER, "writer")
            .addParameter(enumType(enumModel), "value")
            .addCode(body.build())
            .build();
    }

    private static MethodSpec buildEnumJsonRead(EnumModel enumModel) {
        Map<Integer, List<EnumModel.Constant>> byHash = new HashMap<>();
        for (EnumModel.Constant c : enumModel.constants) {
            int hash = JsonSlots.fnv1a32(enumModel.protoConstantName(c));
            byHash.computeIfAbsent(hash, ignored -> new ArrayList<>()).add(c);
        }
        List<Integer> sortedHashes = new ArrayList<>(byHash.keySet());
        sortedHashes.sort(Integer::compare);

        CodeBlock.Builder body = CodeBlock.builder();
        body.beginControlFlow("if ($T.tryReadStringSlice(reader))", JSON_SPI);
        if (!sortedHashes.isEmpty()) {
            body.add("$T _e = switch ($T.stringSliceHash(reader)) {\n", enumType(enumModel), JSON_SPI);
            body.indent();
            for (int hash : sortedHashes) {
                List<EnumModel.Constant> entries = byHash.get(hash);
                CodeBlock.Builder expr = CodeBlock.builder();
                for (int i = 0; i < entries.size(); i++) {
                    EnumModel.Constant c = entries.get(i);
                    if (i > 0) {
                        expr.add(" : ");
                    }
                    expr.add("$T.stringSliceEqualsQuoted(reader, $L) ? $L",
                        JSON_SPI,
                        JsonNames.enumConstField(enumModel, c.name()),
                        enumConstant(enumModel, c.name()));
                }
                expr.add(" : null");
                body.addStatement("case $L -> $L", hash, expr.build());
            }
            body.addStatement("default -> null");
            body.unindent();
            body.add("};\n");
            body.beginControlFlow("if (_e != null)");
            body.addStatement("return _e");
            body.endControlFlow();
        }
        body.beginControlFlow("if (reader.options().ignoreUnknownFields())");
        body.addStatement("return null");
        body.endControlFlow();
        body.addStatement("throw $T.decodeError(\"unknown enum value '\" + $T.stringSlice(reader) + $S)",
            PROTO_EXCEPTION,
            JSON_SPI,
            "' for " + enumModel.typeName);
        body.endControlFlow();

        body.beginControlFlow("if (reader.peek() == $T.NUMBER)", JSON_TOKEN);
        body.add("return switch (reader.readInt32()) {\n");
        body.indent();
        for (EnumModel.Constant c : enumModel.constants) {
            body.addStatement("case $L -> $L", c.number(), enumConstant(enumModel, c.name()));
        }
        if (enumModel.unrecognized != null) {
            body.addStatement("default -> $L", enumConstant(enumModel, enumModel.unrecognized));
        } else {
            body.addStatement("default -> null");
        }
        body.unindent();
        body.add("};\n");
        body.endControlFlow();
        body.addStatement("throw $T.decodeError($S)",
            PROTO_EXCEPTION,
            "expected enum string or int32 for " + enumModel.typeName);
        return MethodSpec.methodBuilder(JsonNames.enumJsonRead(enumModel))
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(enumType(enumModel))
            .addParameter(JSON_READER, "reader")
            .addCode(body.build())
            .build();
    }

    private static MethodSpec buildMapWrite(FieldModel field, JsonMessagePlan plan) {
        CodeBlock.Builder body = CodeBlock.builder();
        body.addStatement("writer.beginObject()");
        if (field.deterministic) {
            emitSortedMapWrite(body, field, plan);
        } else {
            body.beginControlFlow("if (writer.options().sortMapKeys())");
            emitSortedMapWrite(body, field, plan);
            body.nextControlFlow("else");
            emitUnsortedMapWrite(body, field, plan);
            body.endControlFlow();
        }
        body.addStatement("writer.endObject()");
        return MethodSpec.methodBuilder(JsonNames.mapWrite(field))
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.VOID)
            .addParameter(JSON_WRITER, "writer")
            .addParameter(javaType(field), "map")
            .addCode(body.build())
            .build();
    }

    private static void emitSortedMapWrite(CodeBlock.Builder body, FieldModel field, JsonMessagePlan plan) {
        FieldModel mapKey = field.mapKey;
        FieldModel mapValue = field.mapValue;
        JsonAdapterRef keyAdapter = plan.mapKeyAdapter(field);
        JsonAdapterRef valAdapter = plan.mapValueAdapter(field);
        TypeName boxedVal = boxedType(mapValue);

        if (keyAdapter != null) {
            TypeName entryType = ParameterizedTypeName.get(
                PROTO_MAPS_KEYED_ENTRY, ClassName.get(String.class), boxedVal);
            body.addStatement(
                "$T _entries = $T.sortedAdaptedEntries(map, _k -> $T.INSTANCE.toJsonString(_k), $T.UTF8_COMPARATOR)",
                ArrayTypeName.of(entryType),
                PROTO_MAPS,
                ClassName.get(keyAdapter.adapterType()),
                JSON_RUNTIME);
            body.beginControlFlow("for ($T _e : _entries)", entryType);
            body.addStatement("writer.writeFieldName(_e.wireKey())");
            emitWriteMapValue(body, field, "_e.value()", valAdapter);
            body.endControlFlow();
        } else {
            CodeBlock comparator = mapKeyComparator(mapKey.protoType);
            if (mapKey.adapterType != null) {
                TypeName entryType = ParameterizedTypeName.get(
                    PROTO_MAPS_KEYED_ENTRY, wireBoxedType(mapKey), boxedVal);
                body.addStatement("$T _entries = $T.sortedAdaptedEntries(map, _k -> $L.toWire(_k), $L)",
                    ArrayTypeName.of(entryType), PROTO_MAPS, adapterInstance(mapKey), comparator);
                body.beginControlFlow("for ($T _e : _entries)", entryType);
                emitWriteFieldName(body, mapKey.protoType, CodeBlock.of("_e.wireKey()"));
                emitWriteMapValue(body, field, "_e.value()", valAdapter);
                body.endControlFlow();
            } else {
                TypeName entryType = ParameterizedTypeName.get(MAP_ENTRY, boxedType(mapKey), boxedVal);
                body.addStatement("$T _entries = $T.sortedEntriesArray(map, $L)",
                    ArrayTypeName.of(entryType), PROTO_MAPS, comparator);
                body.beginControlFlow("for ($T _e : _entries)", entryType);
                body.addStatement("$T _v = _e.getValue()", boxedVal);
                body.beginControlFlow("if (_v == null)");
                body.addStatement("throw $T.encodeError($S)",
                    PROTO_EXCEPTION, "map entry for field " + field.name + " cannot contain null");
                body.endControlFlow();
                emitWriteFieldName(body, mapKey.protoType, CodeBlock.of("_e.getKey()"));
                emitWriteMapValue(body, field, "_v", valAdapter);
                body.endControlFlow();
            }
        }
    }

    private static void emitUnsortedMapWrite(CodeBlock.Builder body, FieldModel field, JsonMessagePlan plan) {
        FieldModel mapKey = field.mapKey;
        FieldModel mapValue = field.mapValue;
        JsonAdapterRef keyAdapter = plan.mapKeyAdapter(field);
        JsonAdapterRef valAdapter = plan.mapValueAdapter(field);
        TypeName boxedKey = boxedType(mapKey);
        TypeName boxedVal = boxedType(mapValue);
        TypeName entryType = ParameterizedTypeName.get(MAP_ENTRY, boxedKey, boxedVal);

        body.beginControlFlow("for ($T _e : map.entrySet())", entryType);
        body.addStatement("$T _k = _e.getKey()", boxedKey);
        body.addStatement("$T _v = _e.getValue()", boxedVal);
        body.beginControlFlow("if (_k == null || _v == null)");
        body.addStatement("throw $T.encodeError($S)",
            PROTO_EXCEPTION, "map entry for field " + field.name + " cannot contain null");
        body.endControlFlow();
        if (keyAdapter != null) {
            body.addStatement("$T _kw = $T.INSTANCE.toJsonString(_k)",
                String.class, ClassName.get(keyAdapter.adapterType()));
            body.beginControlFlow("if (_kw == null)");
            body.addStatement("throw $T.encodeError($S)",
                PROTO_EXCEPTION,
                keyAdapter.adapterType().getQualifiedName() + ".toJsonString returned null for field " + field.name);
            body.endControlFlow();
            body.addStatement("writer.writeFieldName(_kw)");
        } else if (mapKey.adapterType != null) {
            body.addStatement("$T _kw = $L.toWire(_k)", wireBoxedType(mapKey), adapterInstance(mapKey));
            body.beginControlFlow("if (_kw == null)");
            body.addStatement("throw $T.encodeError($S)",
                PROTO_EXCEPTION, "adapted map key returned null for field " + field.name);
            body.endControlFlow();
            emitWriteFieldName(body, mapKey.protoType, CodeBlock.of("_kw"));
        } else {
            emitWriteFieldName(body, mapKey.protoType, CodeBlock.of("_k"));
        }
        emitWriteMapValue(body, field, "_v", valAdapter);
        body.endControlFlow();
    }

    private static CodeBlock mapKeyComparator(ProtoType keyType) {
        return switch (keyType) {
            case STRING -> CodeBlock.of("$T.UTF8_COMPARATOR", JSON_RUNTIME);
            case BOOL -> CodeBlock.of("$T::compare", Boolean.class);
            case UINT32, FIXED32 -> CodeBlock.of("$T::compareUnsigned", Integer.class);
            case UINT64, FIXED64 -> CodeBlock.of("$T::compareUnsigned", Long.class);
            case INT32, SINT32, SFIXED32 -> CodeBlock.of("$T::compare", Integer.class);
            case INT64, SINT64, SFIXED64 -> CodeBlock.of("$T::compare", Long.class);
            default -> throw new IllegalStateException("unsupported JSON map key protoType: " + keyType);
        };
    }

    private static void emitWriteFieldName(CodeBlock.Builder body, ProtoType keyType, CodeBlock keyExpr) {
        String method = switch (keyType) {
            case STRING -> "writeFieldName";
            case BOOL -> "writeFieldNameBool";
            case INT32, SINT32, SFIXED32 -> "writeFieldNameInt32";
            case UINT32, FIXED32 -> "writeFieldNameUInt32";
            case INT64, SINT64, SFIXED64 -> "writeFieldNameInt64";
            case UINT64, FIXED64 -> "writeFieldNameUInt64";
            default -> throw new IllegalStateException("unsupported JSON map key protoType: " + keyType);
        };
        body.addStatement("writer.$L($L)", method, keyExpr);
    }

    private static void emitWriteMapValue(
        CodeBlock.Builder body, FieldModel field, String valueExpr, JsonAdapterRef valAdapter) {
        if (valAdapter != null) {
            body.addStatement("$T.INSTANCE.writeTo(writer, $L)",
                ClassName.get(valAdapter.adapterType()), valueExpr);
            return;
        }
        FieldModel mapValue = field.mapValue;
        if (mapValue.adapterType != null) {
            body.addStatement("$T _vw = $L.toWire($L)",
                wireBoxedType(mapValue), adapterInstance(mapValue), valueExpr);
            body.beginControlFlow("if (_vw == null)");
            body.addStatement("throw $T.encodeError($S)",
                PROTO_EXCEPTION, "adapted map value returned null for field " + field.name);
            body.endControlFlow();
            body.addStatement("writer.$L(_vw)", scalarWriteMethod(mapValue.protoType));
        } else if (mapValue.kind == FieldKind.ENUM) {
            body.addStatement("$L(writer, $L)", JsonNames.enumJsonWrite(mapValue.enumModel), valueExpr);
        } else if (mapValue.kind == FieldKind.MESSAGE) {
            body.addStatement("$L.writeTo(writer, $L)", jsonCodecInstance(mapValue), valueExpr);
        } else {
            body.addStatement("writer.$L($L)", scalarWriteMethod(mapValue.protoType), valueExpr);
        }
    }

    private static MethodSpec buildMapRead(FieldModel field, JsonMessagePlan plan) {
        FieldModel mapKey = field.mapKey;
        FieldModel mapValue = field.mapValue;
        JsonAdapterRef keyAdapter = plan.mapKeyAdapter(field);
        JsonAdapterRef valAdapter = plan.mapValueAdapter(field);
        boolean unadaptedEnum = valAdapter == null && mapValue.kind == FieldKind.ENUM;
        TypeName boxedKey = boxedType(mapKey);
        CodeBlock.Builder body = CodeBlock.builder();
        body.addStatement("$T _map = $L", javaType(field), newImpl(field));
        if (unadaptedEnum) {
            body.addStatement("$T<$T> _skipped = null", SET, boxedKey);
        }
        body.addStatement("reader.beginObject()");
        body.beginControlFlow("while (reader.nextField())");
        if (keyAdapter != null) {
            body.addStatement("$T _k = $T.INSTANCE.fromJsonString(reader.fieldName())",
                boxedKey, ClassName.get(keyAdapter.adapterType()));
            body.beginControlFlow("if (_k == null)");
            body.addStatement("throw $T.decodeError($S)",
                PROTO_EXCEPTION,
                keyAdapter.adapterType().getQualifiedName() + ".fromJsonString returned null for field " + field.name);
            body.endControlFlow();
        } else {
            CodeBlock keyRead = readMapKeyExpr(mapKey.protoType);
            if (mapKey.adapterType != null) {
                body.addStatement("$T _k = $L.fromWire($L)", boxedKey, adapterInstance(mapKey), keyRead);
            } else {
                body.addStatement("$T _k = $L", boxedKey, keyRead);
            }
        }
        if (unadaptedEnum) {
            EnumModel enumModel = mapValue.enumModel;
            body.addStatement("$T _v = $L(reader)", enumType(enumModel), JsonNames.enumJsonRead(enumModel));
            if (enumModel.unrecognized != null) {
                body.beginControlFlow("if (_v == null || _v == $L)",
                    enumConstant(enumModel, enumModel.unrecognized));
            } else {
                body.beginControlFlow("if (_v == null)");
            }
            body.beginControlFlow("if (_map.containsKey(_k))");
            body.addStatement("throw $T.decodeError($S)", PROTO_EXCEPTION, "duplicate map key");
            body.endControlFlow();
            body.beginControlFlow("if (_skipped == null)");
            body.addStatement("_skipped = new $T<>()", HASH_SET);
            body.endControlFlow();
            body.beginControlFlow("if (!_skipped.add(_k))");
            body.addStatement("throw $T.decodeError($S)", PROTO_EXCEPTION, "duplicate map key");
            body.endControlFlow();
            body.nextControlFlow("else if (_map.put(_k, _v) != null || (_skipped != null && _skipped.contains(_k)))");
            body.addStatement("throw $T.decodeError($S)", PROTO_EXCEPTION, "duplicate map key");
            body.endControlFlow();
        } else {
            emitReadNonEnumMapValue(body, field, mapValue, valAdapter);
            body.beginControlFlow("if (_map.put(_k, _v) != null)");
            body.addStatement("throw $T.decodeError($S)", PROTO_EXCEPTION, "duplicate map key");
            body.endControlFlow();
        }
        body.endControlFlow();
        body.addStatement("reader.endObject()");
        body.addStatement("return _map");
        return MethodSpec.methodBuilder(JsonNames.mapRead(field))
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(javaType(field))
            .addParameter(JSON_READER, "reader")
            .addCode(body.build())
            .build();
    }

    private static CodeBlock readMapKeyExpr(ProtoType keyType) {
        return switch (keyType) {
            case STRING -> CodeBlock.of("reader.fieldName()");
            case BOOL -> CodeBlock.of("reader.fieldNameAsBool()");
            case INT32, SINT32, SFIXED32 -> CodeBlock.of("reader.fieldNameAsInt32()");
            case UINT32, FIXED32 -> CodeBlock.of("reader.fieldNameAsUInt32()");
            case INT64, SINT64, SFIXED64 -> CodeBlock.of("reader.fieldNameAsInt64()");
            case UINT64, FIXED64 -> CodeBlock.of("reader.fieldNameAsUInt64()");
            default -> throw new IllegalStateException("unsupported JSON map key protoType: " + keyType);
        };
    }

    private static void emitReadNonEnumMapValue(
        CodeBlock.Builder body, FieldModel field, FieldModel mapValue, JsonAdapterRef valAdapter) {
        if (valAdapter != null) {
            body.addStatement("$T _v = $T.INSTANCE.readFrom(reader)",
                TypeName.get(valAdapter.targetType()), ClassName.get(valAdapter.adapterType()));
            body.beginControlFlow("if (_v == null)");
            body.addStatement("throw $T.decodeError($S)",
                PROTO_EXCEPTION,
                valAdapter.adapterType().getQualifiedName() + ".readFrom returned null for field " + field.name);
            body.endControlFlow();
            return;
        }
        TypeName boxedVal = boxedType(mapValue);
        if (mapValue.adapterType != null) {
            body.addStatement("$T _v = $L.fromWire($L)",
                boxedVal, adapterInstance(mapValue), readScalarExpr(mapValue, true));
        } else if (mapValue.kind == FieldKind.MESSAGE) {
            body.addStatement("$T _v = $L.readFrom(reader)", boxedVal, jsonCodecInstance(mapValue));
        } else {
            body.addStatement("$T _v = $L", boxedVal, readScalarExpr(mapValue, false));
        }
    }

    private static String scalarWriteMethod(ProtoType protoType) {
        return switch (protoType) {
            case INT32, SINT32, SFIXED32 -> "writeInt32";
            case UINT32, FIXED32 -> "writeUInt32";
            case INT64, SINT64, SFIXED64 -> "writeInt64";
            case UINT64, FIXED64 -> "writeUInt64";
            case BOOL -> "writeBool";
            case FLOAT -> "writeFloat";
            case DOUBLE -> "writeDouble";
            case STRING -> "writeString";
            case BYTES -> "writeBytes";
            default -> throw new IllegalStateException("unsupported JSON scalar protoType: " + protoType);
        };
    }

    private static CodeBlock readScalarExpr(FieldModel part, boolean adapted) {
        return switch (part.protoType) {
            case INT32, SINT32, SFIXED32 -> CodeBlock.of("reader.readInt32()");
            case UINT32, FIXED32 -> CodeBlock.of("reader.readUInt32()");
            case INT64, SINT64, SFIXED64 -> CodeBlock.of("reader.readInt64()");
            case UINT64, FIXED64 -> CodeBlock.of("reader.readUInt64()");
            case BOOL -> CodeBlock.of("reader.readBool()");
            case FLOAT -> CodeBlock.of("reader.readFloat()");
            case DOUBLE -> CodeBlock.of("reader.readDouble()");
            case STRING -> CodeBlock.of("reader.readString()");
            case BYTES -> CodeBlock.of(!adapted && part.byteBuffer ? "reader.readByteBuffer()" : "reader.readBytes()");
            default -> throw new IllegalStateException("unsupported JSON scalar protoType: " + part.protoType);
        };
    }
}

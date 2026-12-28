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

import com.palantir.javapoet.ClassName;
import com.palantir.javapoet.CodeBlock;
import com.palantir.javapoet.MethodSpec;
import com.palantir.javapoet.TypeName;
import com.palantir.javapoet.TypeSpec;
import io.github.rawvoid.protovia.ProtoType;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.OneofCaseModel;
import io.github.rawvoid.protovia.processor.model.PrimitiveListSpec;

import javax.lang.model.element.Modifier;
import java.util.List;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.PROTO_EXCEPTION;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.adapterInstance;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.enumConstant;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.enumType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.javaType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.oneofCaseType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.primitiveListType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.wireBoxedType;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_OPTIONS;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_SPI;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_WRITER;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.jsonCodecInstance;
import static io.github.rawvoid.protovia.processor.model.Names.enumJsonWrite;
import static io.github.rawvoid.protovia.processor.model.Names.jsonMapWrite;

/**
 * Emits {@code writeTo(JsonWriter, T)} and chunked write helpers for generated JSON codecs.
 *
 * @author Rawvoid
 */
final class JsonWriteEmitter {

    private JsonWriteEmitter() {
    }

    static void emit(TypeSpec.Builder type, JsonMessagePlan plan, TypeName msgType) {
        MessageModel model = plan.model();
        JsonSlots slots = plan.slots();
        WriteFlags allFlags = flagsFor(model.fields, plan, slots);

        CodeBlock.Builder body = CodeBlock.builder();
        if (allFlags.needOpts()) {
            body.addStatement("$T _opts = writer.options()", JSON_OPTIONS);
        }
        if (allFlags.needIncDef()) {
            body.addStatement("boolean _incDef = _opts.includingDefaultValues()");
        }
        if (allFlags.needPresNames()) {
            body.addStatement("boolean _presNames = _opts.preservingProtoFieldNames()");
        }
        body.addStatement("writer.beginObject()");

        if (!slots.shouldSplitWrite(model)) {
            for (FieldModel field : model.fields) {
                writeField(body, field, plan, slots);
            }
            body.addStatement("writer.endObject()");
            type.addMethod(MethodSpec.methodBuilder("writeTo")
                .addAnnotation(Override.class)
                .addModifiers(Modifier.PUBLIC)
                .returns(TypeName.VOID)
                .addParameter(JSON_WRITER, "writer")
                .addParameter(msgType, "value")
                .addCode(body.build())
                .build());
            return;
        }

        List<List<FieldModel>> chunks = slots.chunkFields(model.fields);
        for (int i = 0; i < chunks.size(); i++) {
            WriteFlags cf = flagsFor(chunks.get(i), plan, slots);
            body.addStatement("$L", chunkCall(i, cf));
        }
        body.addStatement("writer.endObject()");
        type.addMethod(MethodSpec.methodBuilder("writeTo")
            .addAnnotation(Override.class)
            .addModifiers(Modifier.PUBLIC)
            .returns(TypeName.VOID)
            .addParameter(JSON_WRITER, "writer")
            .addParameter(msgType, "value")
            .addCode(body.build())
            .build());

        for (int i = 0; i < chunks.size(); i++) {
            List<FieldModel> chunk = chunks.get(i);
            type.addMethod(writeToChunk(i, chunk, flagsFor(chunk, plan, slots), msgType, plan, slots));
        }
    }

    private static MethodSpec writeToChunk(
        int index,
        List<FieldModel> fields,
        WriteFlags flags,
        TypeName msgType,
        JsonMessagePlan plan,
        JsonSlots slots) {
        CodeBlock.Builder body = CodeBlock.builder();
        for (FieldModel field : fields) {
            writeField(body, field, plan, slots);
        }
        MethodSpec.Builder method = MethodSpec.methodBuilder("_writeTo_" + index)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.VOID)
            .addParameter(JSON_WRITER, "writer")
            .addParameter(msgType, "value");
        if (flags.needIncDef()) {
            method.addParameter(TypeName.BOOLEAN, "_incDef");
        }
        if (flags.needPresNames()) {
            method.addParameter(TypeName.BOOLEAN, "_presNames");
        }
        return method.addCode(body.build()).build();
    }

    private static String chunkCall(int index, WriteFlags flags) {
        StringBuilder call = new StringBuilder("_writeTo_").append(index).append("(writer, value");
        if (flags.needIncDef()) {
            call.append(", _incDef");
        }
        if (flags.needPresNames()) {
            call.append(", _presNames");
        }
        return call.append(')').toString();
    }

    private static WriteFlags flagsFor(List<FieldModel> fields, JsonMessagePlan plan, JsonSlots slots) {
        boolean needIncDef = false;
        boolean needPresNames = false;
        for (FieldModel field : fields) {
            if (field.kind == FieldKind.ONEOF) {
                for (OneofCaseModel c : field.oneofCases) {
                    if (slots.slotByNumber(c.number).hasDistinctProtoName()) {
                        needPresNames = true;
                    }
                }
                continue;
            }
            if (slots.slotByNumber(field.number).hasDistinctProtoName()) {
                needPresNames = true;
            }
            switch (field.kind) {
                case REPEATED, MAP -> needIncDef = true;
                case SCALAR, ENUM -> {
                    if (!field.optional && !field.javaOptional && plan.fieldAdapter(field) == null) {
                        needIncDef = true;
                    }
                }
                case MESSAGE, ONEOF -> {
                }
            }
        }
        return new WriteFlags(needIncDef, needPresNames);
    }

    private static void writeField(
        CodeBlock.Builder b,
        FieldModel field,
        JsonMessagePlan plan,
        JsonSlots slots) {
        b.addStatement("$T $L = $L", javaType(field), field.localName, field.readExpr);
        switch (field.kind) {
            case SCALAR, ENUM, MESSAGE -> {
                JsonSlots.Slot slot = slots.slotByNumber(field.number);
                JsonAdapterRef jsonAdapter = plan.fieldAdapter(field);
                if (jsonAdapter != null) {
                    emitJsonAdaptedField(b, field, slot, jsonAdapter);
                } else if (field.kind == FieldKind.SCALAR) {
                    if (field.adapterType != null) {
                        emitAdaptedScalar(b, field, slot);
                    } else {
                        emitScalar(b, field, slot);
                    }
                } else if (field.kind == FieldKind.ENUM) {
                    emitEnum(b, field, slot);
                } else {
                    emitMessage(b, field, slot);
                }
            }
            case REPEATED -> emitRepeated(b, field, plan, slots.slotByNumber(field.number));
            case MAP -> emitMap(b, field, slots.slotByNumber(field.number));
            case ONEOF -> emitOneof(b, field, plan, slots);
        }
    }

    private static void emitJsonAdaptedField(
        CodeBlock.Builder b, FieldModel field, JsonSlots.Slot slot, JsonAdapterRef jsonAdapter) {
        ClassName adapterClass = ClassName.get(jsonAdapter.adapterType());
        String f = field.localName;
        if (field.javaOptional) {
            b.beginControlFlow("if ($L != null && $L.isPresent())", f, f);
            writeKey(b, slot);
            b.addStatement("$T.INSTANCE.writeTo(writer, $L.get())", adapterClass, f);
            b.endControlFlow();
        } else {
            b.beginControlFlow("if ($L != null)", f);
            writeKey(b, slot);
            b.addStatement("$T.INSTANCE.writeTo(writer, $L)", adapterClass, f);
            b.endControlFlow();
        }
    }

    private static void writeKey(CodeBlock.Builder b, JsonSlots.Slot slot) {
        boolean jsonAscii = JsonSlots.isAscii(slot.keyJsonLiteral());
        if (!slot.hasDistinctProtoName()) {
            b.addStatement("$T.$L(writer, $L)",
                JSON_SPI,
                jsonAscii ? "writeRawAsciiFieldName" : "writeRawFieldName",
                slot.keyJsonConst());
            return;
        }
        boolean protoAscii = JsonSlots.isAscii(slot.keyProtoLiteral());
        if (protoAscii == jsonAscii) {
            b.addStatement("$T.$L(writer, _presNames ? $L : $L)",
                JSON_SPI,
                jsonAscii ? "writeRawAsciiFieldName" : "writeRawFieldName",
                slot.keyProtoConst(), slot.keyJsonConst());
        } else {
            b.beginControlFlow("if (_presNames)");
            b.addStatement("$T.$L(writer, $L)",
                JSON_SPI,
                protoAscii ? "writeRawAsciiFieldName" : "writeRawFieldName",
                slot.keyProtoConst());
            b.nextControlFlow("else");
            b.addStatement("$T.$L(writer, $L)",
                JSON_SPI,
                jsonAscii ? "writeRawAsciiFieldName" : "writeRawFieldName",
                slot.keyJsonConst());
            b.endControlFlow();
        }
    }

    private static void emitScalar(CodeBlock.Builder b, FieldModel field, JsonSlots.Slot slot) {
        String f = field.localName;
        if (field.javaOptional) {
            b.beginControlFlow("if ($L != null && $L.isPresent())", f, f);
            writeKey(b, slot);
            b.addStatement("$L", writeScalar(field.protoType, f + ".get()"));
            b.endControlFlow();
        } else if (field.optional) {
            b.beginControlFlow("if ($L != null)", f);
            writeKey(b, slot);
            b.addStatement("$L", writeScalar(field.protoType, f));
            b.endControlFlow();
        } else if (field.primitive) {
            b.beginControlFlow("if (_incDef || $L)", nonDefaultCondition(field, f));
            writeKey(b, slot);
            b.addStatement("$L", writeScalar(field.protoType, f));
            b.endControlFlow();
        } else {
            b.beginControlFlow("if ($L != null)", f);
            b.beginControlFlow("if (_incDef || $L)", nonDefaultCondition(field, f));
            writeKey(b, slot);
            b.addStatement("$L", writeScalar(field.protoType, f));
            b.endControlFlow();
            b.nextControlFlow("else if (_incDef)");
            writeKey(b, slot);
            b.addStatement("$L", writeScalarDefault(field.protoType));
            b.endControlFlow();
        }
    }

    private static void emitAdaptedScalar(CodeBlock.Builder b, FieldModel field, JsonSlots.Slot slot) {
        String f = field.localName;
        if (field.javaOptional) {
            b.beginControlFlow("if ($L != null && $L.isPresent())", f, f);
            emitAdaptedWrite(b, field, slot, f + ".get()");
            b.endControlFlow();
        } else if (field.optional) {
            b.beginControlFlow("if ($L != null)", f);
            emitAdaptedWrite(b, field, slot, f);
            b.endControlFlow();
        } else {
            b.beginControlFlow("if ($L != null)", f);
            emitAdaptedWrite(b, field, slot, f);
            b.nextControlFlow("else if (_incDef)");
            writeKey(b, slot);
            b.addStatement("$L", writeScalarDefault(field.protoType));
            b.endControlFlow();
        }
    }

    private static void emitAdaptedWrite(
        CodeBlock.Builder b, FieldModel field, JsonSlots.Slot slot, String valueExpr) {
        b.addStatement("$T _w = $L.toWire($L)", wireBoxedType(field), adapterInstance(field), valueExpr);
        b.beginControlFlow("if (_w == null)");
        b.addStatement("throw $T.encodeError($S)", PROTO_EXCEPTION,
            "adapter returned null for field " + field.name);
        b.endControlFlow();
        writeKey(b, slot);
        b.addStatement("$L", writeScalar(field.protoType, "_w"));
    }

    private static void emitEnum(CodeBlock.Builder b, FieldModel field, JsonSlots.Slot slot) {
        String f = field.localName;
        if (field.javaOptional) {
            b.beginControlFlow("if ($L != null && $L.isPresent())", f, f);
            b.addStatement("$T _ev = $L.get()", enumType(field.enumModel), f);
            writeKey(b, slot);
            b.addStatement("$L(writer, _ev)", enumJsonWrite(field.enumModel));
            b.endControlFlow();
        } else if (field.optional) {
            b.beginControlFlow("if ($L != null)", f);
            writeKey(b, slot);
            b.addStatement("$L(writer, $L)", enumJsonWrite(field.enumModel), f);
            b.endControlFlow();
        } else {
            CodeBlock zeroConst = enumConstant(field.enumModel, field.enumModel.zeroConstant().name());
            String writeEnum = enumJsonWrite(field.enumModel);
            b.beginControlFlow("if ($L != null)", f);
            b.beginControlFlow("if (_incDef || $L != $L)", f, zeroConst);
            writeKey(b, slot);
            b.addStatement("$L(writer, $L)", writeEnum, f);
            b.endControlFlow();
            b.nextControlFlow("else if (_incDef)");
            writeKey(b, slot);
            b.addStatement("$L(writer, $L)", writeEnum, zeroConst);
            b.endControlFlow();
        }
    }

    private static void emitMessage(CodeBlock.Builder b, FieldModel field, JsonSlots.Slot slot) {
        String f = field.localName;
        if (field.javaOptional) {
            b.beginControlFlow("if ($L != null && $L.isPresent())", f, f);
            writeKey(b, slot);
            b.addStatement("$L.writeTo(writer, $L.get())", jsonCodecInstance(field), f);
            b.endControlFlow();
        } else {
            b.beginControlFlow("if ($L != null)", f);
            writeKey(b, slot);
            b.addStatement("$L.writeTo(writer, $L)", jsonCodecInstance(field), f);
            b.endControlFlow();
        }
    }

    private static void emitRepeated(
        CodeBlock.Builder b, FieldModel field, JsonMessagePlan plan, JsonSlots.Slot slot) {
        String f = field.localName;
        String present = field.array
            ? f + " != null && " + f + ".length != 0"
            : f + " != null && !" + f + ".isEmpty()";

        b.beginControlFlow("if ($L)", present);
        writeKey(b, slot);
        b.addStatement("writer.beginArray()");

        JsonAdapterRef elemAdapter = plan.elementAdapter(field);
        if (elemAdapter != null) {
            ClassName adapterClass = ClassName.get(elemAdapter.adapterType());
            b.beginControlFlow("for ($T _item : $L)", javaType(field.element), f);
            b.beginControlFlow("if (_item == null)");
            b.addStatement("throw $T.encodeError($S)", PROTO_EXCEPTION,
                "null element in field " + field.name);
            b.endControlFlow();
            b.addStatement("$T.INSTANCE.writeTo(writer, _item)", adapterClass);
            b.endControlFlow();
        } else {
            PrimitiveListSpec spec = PrimitiveListSpec.ofPacked(field);
            if (field.array) {
                b.beginControlFlow("for ($T _item : $L)", javaType(field.element), f);
                emitRepeatedElement(b, field, "_item");
                b.endControlFlow();
            } else if (spec != null && javaType(field).equals(primitiveListType(spec))) {
                // Direct indexed loop avoids JEP 441 subtype pattern compile error on concrete *ArrayList fields.
                b.beginControlFlow("for (int _i = 0, _n = $L.size(); _i < _n; _i++)", f);
                b.addStatement("$L", writeScalar(field.element.protoType, f + "." + spec.get() + "(_i)"));
                b.endControlFlow();
            } else if (spec != null) {
                b.beginControlFlow("if ($L instanceof $T _prim)", f, primitiveListType(spec));
                b.beginControlFlow("for (int _i = 0, _n = _prim.size(); _i < _n; _i++)");
                b.addStatement("$L", writeScalar(field.element.protoType, "_prim." + spec.get() + "(_i)"));
                b.endControlFlow();
                b.nextControlFlow("else");
                b.beginControlFlow("for ($T _item : $L)", javaType(field.element), f);
                emitRepeatedElement(b, field, "_item");
                b.endControlFlow();
                b.endControlFlow();
            } else {
                b.beginControlFlow("for ($T _item : $L)", javaType(field.element), f);
                emitRepeatedElement(b, field, "_item");
                b.endControlFlow();
            }
        }

        b.addStatement("writer.endArray()");
        b.nextControlFlow("else if (_incDef)");
        writeKey(b, slot);
        b.addStatement("writer.beginArray()");
        b.addStatement("writer.endArray()");
        b.endControlFlow();
    }

    private static void emitRepeatedElement(CodeBlock.Builder b, FieldModel field, String itemVar) {
        FieldModel element = field.element;
        if (!element.primitive) {
            b.beginControlFlow("if ($L == null)", itemVar);
            b.addStatement("throw $T.encodeError($S)", PROTO_EXCEPTION,
                "null element in field " + field.name);
            b.endControlFlow();
        }
        if (element.kind == FieldKind.ENUM) {
            b.addStatement("$L(writer, $L)", enumJsonWrite(element.enumModel), itemVar);
        } else if (element.kind == FieldKind.MESSAGE) {
            b.addStatement("$L.writeTo(writer, $L)", jsonCodecInstance(element), itemVar);
        } else if (element.adapterType != null) {
            b.addStatement("$T _w = $L.toWire($L)", wireBoxedType(element), adapterInstance(element), itemVar);
            b.beginControlFlow("if (_w == null)");
            b.addStatement("throw $T.encodeError($S)", PROTO_EXCEPTION,
                "adapter returned null for field " + field.name);
            b.endControlFlow();
            b.addStatement("$L", writeScalar(element.protoType, "_w"));
        } else {
            b.addStatement("$L", writeScalar(element.protoType, itemVar));
        }
    }

    private static void emitMap(CodeBlock.Builder b, FieldModel field, JsonSlots.Slot slot) {
        String f = field.localName;
        b.beginControlFlow("if ($L != null && !$L.isEmpty())", f, f);
        writeKey(b, slot);
        b.addStatement("$L(writer, $L)", jsonMapWrite(field), f);
        b.nextControlFlow("else if (_incDef)");
        writeKey(b, slot);
        b.addStatement("writer.beginObject()");
        b.addStatement("writer.endObject()");
        b.endControlFlow();
    }

    private static void emitOneof(
        CodeBlock.Builder b, FieldModel field, JsonMessagePlan plan, JsonSlots slots) {
        String f = field.localName;
        b.beginControlFlow("if ($L != null)", f);
        boolean first = true;
        for (OneofCaseModel c : field.oneofCases) {
            if (first) {
                b.beginControlFlow("if ($L instanceof $T _c)", f, oneofCaseType(c));
            } else {
                b.nextControlFlow("else if ($L instanceof $T _c)", f, oneofCaseType(c));
            }
            first = false;
            emitOneofCase(b, c, plan, slots.slotByNumber(c.number));
        }
        if (!first) {
            b.nextControlFlow("else");
            b.addStatement("throw $T.typeMismatch($S + $L.getClass().getName())",
                PROTO_EXCEPTION,
                "oneof '" + field.name + "' value has unexpected type ",
                f);
            b.endControlFlow();
        }
        b.endControlFlow();
    }

    private static void emitOneofCase(
        CodeBlock.Builder b, OneofCaseModel c, JsonMessagePlan plan, JsonSlots.Slot slot) {
        if (c.empty()) {
            writeKey(b, slot);
            b.addStatement("writer.beginObject()");
            b.addStatement("writer.endObject()");
            return;
        }
        JsonAdapterRef caseAdapter = plan.oneofCaseAdapter(c);
        if (caseAdapter != null) {
            ClassName adapterClass = ClassName.get(caseAdapter.adapterType());
            if (c.accessor == null) {
                writeKey(b, slot);
                b.addStatement("$T.INSTANCE.writeTo(writer, _c)", adapterClass);
            } else {
                b.addStatement("$T _p = _c.$L", javaType(c.payload), c.accessor);
                if (c.payload.kind == FieldKind.MESSAGE || c.payload.kind == FieldKind.ENUM) {
                    b.beginControlFlow("if (_p != null)");
                    writeKey(b, slot);
                    b.addStatement("$T.INSTANCE.writeTo(writer, _p)", adapterClass);
                    b.endControlFlow();
                } else {
                    b.beginControlFlow("if (_p == null)");
                    b.addStatement("throw $T.encodeError($S)", PROTO_EXCEPTION,
                        "oneof case " + c.exportName() + " payload cannot be null");
                    b.endControlFlow();
                    writeKey(b, slot);
                    b.addStatement("$T.INSTANCE.writeTo(writer, _p)", adapterClass);
                }
            }
            return;
        }
        if (c.selfMessage) {
            writeKey(b, slot);
            b.addStatement("$L.writeTo(writer, _c)", jsonCodecInstance(c.payload));
            return;
        }
        String expr = c.accessor == null ? "_c" : "_c." + c.accessor;
        if (c.payload.kind == FieldKind.MESSAGE) {
            b.addStatement("$T _p = $L", javaType(c.payload), expr);
            b.beginControlFlow("if (_p != null)");
            writeKey(b, slot);
            b.addStatement("$L.writeTo(writer, _p)", jsonCodecInstance(c.payload));
            b.endControlFlow();
            return;
        }
        if (c.payload.kind == FieldKind.ENUM) {
            if (c.accessor == null) {
                writeKey(b, slot);
                b.addStatement("$L(writer, _c)", enumJsonWrite(c.payload.enumModel));
            } else {
                b.addStatement("$T _p = $L", javaType(c.payload), expr);
                b.beginControlFlow("if (_p != null)");
                writeKey(b, slot);
                b.addStatement("$L(writer, _p)", enumJsonWrite(c.payload.enumModel));
                b.endControlFlow();
            }
            return;
        }
        String scalarExpr;
        if (c.accessor != null && !c.payload.primitive) {
            b.addStatement("$T _p = $L", javaType(c.payload), expr);
            b.beginControlFlow("if (_p == null)");
            b.addStatement("throw $T.encodeError($S)", PROTO_EXCEPTION,
                "oneof case " + c.exportName() + " payload cannot be null");
            b.endControlFlow();
            scalarExpr = "_p";
        } else {
            scalarExpr = expr;
        }
        if (c.payload.adapterType != null) {
            b.addStatement("$T _w = $L.toWire($L)",
                wireBoxedType(c.payload), adapterInstance(c.payload), scalarExpr);
            b.beginControlFlow("if (_w == null)");
            b.addStatement("throw $T.encodeError($S)", PROTO_EXCEPTION,
                "adapter returned null for oneof case " + c.exportName());
            b.endControlFlow();
            writeKey(b, slot);
            b.addStatement("$L", writeScalar(c.payload.protoType, "_w"));
        } else {
            writeKey(b, slot);
            b.addStatement("$L", writeScalar(c.payload.protoType, scalarExpr));
        }
    }

    private static CodeBlock nonDefaultCondition(FieldModel field, String expr) {
        if (field.byteArray) {
            return CodeBlock.of("$L.length != 0", expr);
        }
        if (field.byteBuffer) {
            return CodeBlock.of("$L.remaining() != 0", expr);
        }
        return switch (field.protoType) {
            case BOOL -> CodeBlock.of("$L", expr);
            case FLOAT -> CodeBlock.of("$T.floatToRawIntBits($L) != 0", Float.class, expr);
            case DOUBLE -> CodeBlock.of("$T.doubleToRawLongBits($L) != 0L", Double.class, expr);
            case INT64, UINT64, SINT64, FIXED64, SFIXED64 -> CodeBlock.of("$L != 0L", expr);
            case INT32, UINT32, SINT32, FIXED32, SFIXED32 -> CodeBlock.of("$L != 0", expr);
            case STRING -> CodeBlock.of("!$L.isEmpty()", expr);
            default -> throw new IllegalStateException("unexpected scalar protoType: " + field.protoType);
        };
    }

    private static CodeBlock writeScalar(ProtoType protoType, String expr) {
        return switch (protoType) {
            case INT32, SINT32, SFIXED32 -> CodeBlock.of("writer.writeInt32($L)", expr);
            case UINT32, FIXED32 -> CodeBlock.of("writer.writeUInt32($L)", expr);
            case INT64, SINT64, SFIXED64 -> CodeBlock.of("writer.writeInt64($L)", expr);
            case UINT64, FIXED64 -> CodeBlock.of("writer.writeUInt64($L)", expr);
            case FLOAT -> CodeBlock.of("writer.writeFloat($L)", expr);
            case DOUBLE -> CodeBlock.of("writer.writeDouble($L)", expr);
            case BOOL -> CodeBlock.of("writer.writeBool($L)", expr);
            case STRING -> CodeBlock.of("writer.writeString($L)", expr);
            case BYTES -> CodeBlock.of("writer.writeBytes($L)", expr);
            default -> throw new IllegalStateException("unexpected scalar protoType: " + protoType);
        };
    }

    private static CodeBlock writeScalarDefault(ProtoType protoType) {
        return switch (protoType) {
            case INT32, SINT32, SFIXED32, UINT32, FIXED32 -> CodeBlock.of("writer.writeInt32(0)");
            case INT64, SINT64, SFIXED64, UINT64, FIXED64 -> CodeBlock.of("writer.writeInt64(0L)");
            case FLOAT -> CodeBlock.of("writer.writeFloat(0F)");
            case DOUBLE -> CodeBlock.of("writer.writeDouble(0D)");
            case BOOL -> CodeBlock.of("writer.writeBool(false)");
            case STRING, BYTES -> CodeBlock.of("writer.writeString(\"\")");
            default -> throw new IllegalStateException("unexpected scalar protoType: " + protoType);
        };
    }

    private record WriteFlags(boolean needIncDef, boolean needPresNames) {

        boolean needOpts() {
            return needIncDef || needPresNames;
        }
    }
}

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
import io.github.rawvoid.protovia.processor.model.CollectionKind;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.OneofCaseModel;
import io.github.rawvoid.protovia.processor.model.PrimitiveListSpec;

import javax.lang.model.element.Modifier;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.GENERATED_JSON_CODEC;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_OPTIONS;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_SPI;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_WRITER;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.OBJECTS;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.PROTO_EXCEPTION;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.adapterInstance;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.enumConstant;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.enumType;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.javaType;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.jsonCodecInstance;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.oneofCaseType;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.primitiveListType;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.wireBoxedType;
import static io.github.rawvoid.protovia.processor.model.Names.enumJsonWrite;
import static io.github.rawvoid.protovia.processor.model.Names.jsonMapWrite;

/**
 * Emits {@code writeTo(JsonWriter, T)}, {@code estimateJsonSize(T, int)}, and chunked write helpers
 * for generated JSON codecs.
 *
 * @author Rawvoid
 */
final class JsonWriteEmitter {

    private static final int DEFAULT_SIZE_ESTIMATE = 256;
    private static final long MIN_SIZE_ESTIMATE = 64L;
    private static final long MAX_SIZE_ESTIMATE = 262_144L;
    private static final int MAX_ESTIMATE_DEPTH = 3;
    private static final ClassName BYTE_BUFFER = ClassName.get(ByteBuffer.class);

    private JsonWriteEmitter() {
    }

    static void emit(TypeSpec.Builder type, JsonMessagePlan plan, TypeName msgType) {
        MessageModel model = plan.model();
        JsonSlots slots = plan.slots();
        Map<Integer, JsonSlots.Slot> slotByNumber = indexSlots(slots);
        WriteFlags allFlags = flagsFor(model.fields, plan, slotByNumber);

        CodeBlock.Builder body = CodeBlock.builder();
        body.addStatement("$T.requireNonNull(writer, $S)", OBJECTS, "writer");
        body.addStatement("$T.requireNonNull(value, $S)", OBJECTS, "value");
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
                writeField(body, field, plan, slotByNumber);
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
            WriteFlags cf = flagsFor(chunks.get(i), plan, slotByNumber);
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
            type.addMethod(writeToChunk(i, chunk, flagsFor(chunk, plan, slotByNumber), msgType, plan, slotByNumber));
        }
    }

    private static MethodSpec writeToChunk(
        int index,
        List<FieldModel> fields,
        WriteFlags flags,
        TypeName msgType,
        JsonMessagePlan plan,
        Map<Integer, JsonSlots.Slot> slotByNumber) {
        CodeBlock.Builder body = CodeBlock.builder();
        for (FieldModel field : fields) {
            writeField(body, field, plan, slotByNumber);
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

    private static Map<Integer, JsonSlots.Slot> indexSlots(JsonSlots slots) {
        Map<Integer, JsonSlots.Slot> map = new HashMap<>(slots.slots().size() * 2);
        for (JsonSlots.Slot slot : slots.slots()) {
            map.put(slot.fieldNumber(), slot);
        }
        return map;
    }

    private static WriteFlags flagsFor(
        List<FieldModel> fields, JsonMessagePlan plan, Map<Integer, JsonSlots.Slot> slotByNumber) {
        boolean needIncDef = false;
        boolean needPresNames = false;
        for (FieldModel field : fields) {
            if (field.kind == FieldKind.ONEOF) {
                for (OneofCaseModel c : field.oneofCases) {
                    if (slotByNumber.get(c.number).hasDistinctProtoName()) {
                        needPresNames = true;
                    }
                }
                continue;
            }
            if (slotByNumber.get(field.number).hasDistinctProtoName()) {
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
        Map<Integer, JsonSlots.Slot> slotByNumber) {
        b.addStatement("$T $L = $L", javaType(field), field.localName, field.readExpr);
        switch (field.kind) {
            case SCALAR, ENUM, MESSAGE -> {
                JsonSlots.Slot slot = slotByNumber.get(field.number);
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
            case REPEATED -> emitRepeated(b, field, plan, slotByNumber.get(field.number));
            case MAP -> emitMap(b, field, slotByNumber.get(field.number));
            case ONEOF -> emitOneof(b, field, plan, slotByNumber);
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
        CodeBlock.Builder b,
        FieldModel field,
        JsonMessagePlan plan,
        Map<Integer, JsonSlots.Slot> slotByNumber) {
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
            emitOneofCase(b, c, plan, slotByNumber.get(c.number));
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

    static void emitEstimateSize(TypeSpec.Builder type, JsonMessagePlan plan, TypeName msgType) {
        MessageModel model = plan.model();
        JsonSlots slots = plan.slots();
        Map<Integer, JsonSlots.Slot> slotByNumber = indexSlots(slots);
        boolean split = slots.shouldSplitWrite(model);

        long base = 2L;
        CodeBlock.Builder dynamic = split ? null : CodeBlock.builder();
        boolean hasDynamic = false;

        for (FieldModel field : model.fields) {
            if (field.kind == FieldKind.ONEOF) {
                if (split) {
                    base += 32L;
                } else {
                    hasDynamic = true;
                    dynamic.beginControlFlow("if ($L != null)", field.readExpr);
                    dynamic.addStatement("_est += 32L");
                    dynamic.endControlFlow();
                }
                continue;
            }

            long keyOverhead = keyOverhead(slotByNumber.get(field.number));
            switch (field.kind) {
                case SCALAR -> {
                    if (plan.fieldAdapter(field) != null || field.adapterType != null) {
                        base += keyOverhead + 12L;
                    } else if (field.protoType == ProtoType.STRING) {
                        if (split) {
                            base += keyOverhead + 16L;
                        } else {
                            hasDynamic = true;
                            emitEstimateString(dynamic, field, keyOverhead);
                        }
                    } else if (field.protoType == ProtoType.BYTES) {
                        if (split) {
                            base += keyOverhead + 16L;
                        } else {
                            hasDynamic = true;
                            emitEstimateBytes(dynamic, field, keyOverhead);
                        }
                    } else {
                        base += keyOverhead + scalarAvgBytes(field.protoType);
                    }
                }
                case ENUM -> base += keyOverhead + 16L;
                case MESSAGE -> {
                    boolean adapted = plan.fieldAdapter(field) != null;
                    if (split) {
                        long msgEst = adapted ? 16L : messageEstimate(field);
                        base += keyOverhead + msgEst;
                    } else if (!adapted && field.wellKnownType == null) {
                        hasDynamic = true;
                        emitEstimateNestedMessage(dynamic, field, keyOverhead);
                    } else {
                        hasDynamic = true;
                        long msgEst = adapted ? 16L : messageEstimate(field);
                        emitEstimateMessage(dynamic, field, keyOverhead + msgEst);
                    }
                }
                case REPEATED -> {
                    if (split) {
                        base += keyOverhead + 16L;
                    } else {
                        hasDynamic = true;
                        boolean adapted = plan.elementAdapter(field) != null;
                        if (!adapted
                            && field.element.kind == FieldKind.MESSAGE
                            && field.element.wellKnownType == null
                            && (field.array || field.collectionKind == CollectionKind.LIST)) {
                            emitEstimateRepeatedMessage(dynamic, field, keyOverhead + 2L);
                        } else {
                            long elemFactor = adapted
                                ? 16L
                                : repeatedElemFactor(field.element);
                            emitEstimateRepeated(dynamic, field, keyOverhead + 2L, elemFactor);
                        }
                    }
                }
                case MAP -> {
                    if (split) {
                        base += keyOverhead + 16L;
                    } else {
                        hasDynamic = true;
                        emitEstimateMap(dynamic, field, keyOverhead + 2L);
                    }
                }
                case ONEOF -> throw new AssertionError("handled above");
            }
        }

        if (!hasDynamic || base >= MAX_SIZE_ESTIMATE) {
            int clamped = (int) Math.max(MIN_SIZE_ESTIMATE, Math.min(base, MAX_SIZE_ESTIMATE));
            if (clamped == DEFAULT_SIZE_ESTIMATE) {
                return;
            }
            type.addMethod(MethodSpec.methodBuilder("estimateJsonSize")
                .addAnnotation(Override.class)
                .addModifiers(Modifier.PROTECTED)
                .returns(TypeName.INT)
                .addParameter(msgType, "value")
                .addParameter(TypeName.INT, "depth")
                .addStatement("return $L", clamped)
                .build());
            return;
        }

        CodeBlock.Builder body = CodeBlock.builder();
        body.addStatement("long _est = $LL", base);
        body.add(dynamic.build());
        body.beginControlFlow("if (depth == 0)");
        body.addStatement("_est += _est >>> 3");
        body.endControlFlow();
        body.addStatement("return (int) $T.min(_est, $LL)", Math.class, MAX_SIZE_ESTIMATE);

        type.addMethod(MethodSpec.methodBuilder("estimateJsonSize")
            .addAnnotation(Override.class)
            .addModifiers(Modifier.PROTECTED)
            .returns(TypeName.INT)
            .addParameter(msgType, "value")
            .addParameter(TypeName.INT, "depth")
            .addCode(body.build())
            .build());
    }

    private static void emitEstimateString(CodeBlock.Builder b, FieldModel field, long keyOverhead) {
        long fixed = keyOverhead + 2L;
        String f = field.localName;
        b.addStatement("$T $L = $L", javaType(field), f, field.readExpr);
        if (field.javaOptional) {
            b.beginControlFlow("if ($L != null)", f);
            b.addStatement("$T _s = $L.orElse(null)", String.class, f);
            b.beginControlFlow("if (_s != null)");
            b.addStatement("int _len = _s.length()");
            b.beginControlFlow("if (_len != 0)");
            b.addStatement("_est += $LL + (_s.charAt(0) >= 0x80 ? _len * 3L : _len)", fixed);
            b.endControlFlow();
            b.endControlFlow();
            b.endControlFlow();
        } else {
            b.beginControlFlow("if ($L != null)", f);
            b.addStatement("int _len = $L.length()", f);
            b.beginControlFlow("if (_len != 0)");
            b.addStatement("_est += $LL + ($L.charAt(0) >= 0x80 ? _len * 3L : _len)", fixed, f);
            b.endControlFlow();
            b.endControlFlow();
        }
    }

    private static void emitEstimateBytes(CodeBlock.Builder b, FieldModel field, long keyOverhead) {
        long fixed = keyOverhead + 2L;
        String f = field.localName;
        b.addStatement("$T $L = $L", javaType(field), f, field.readExpr);
        if (field.byteArray) {
            if (field.javaOptional) {
                b.beginControlFlow("if ($L != null)", f);
                b.addStatement("byte[] _b = $L.orElse(null)", f);
                b.beginControlFlow("if (_b != null && _b.length != 0)");
                b.addStatement("_est += $LL + _b.length + (_b.length >>> 1)", fixed);
                b.endControlFlow();
                b.endControlFlow();
            } else {
                b.beginControlFlow("if ($L != null && $L.length != 0)", f, f);
                b.addStatement("_est += $LL + $L.length + ($L.length >>> 1)", fixed, f, f);
                b.endControlFlow();
            }
        } else if (field.byteBuffer) {
            if (field.javaOptional) {
                b.beginControlFlow("if ($L != null)", f);
                b.addStatement("$T _bb = $L.orElse(null)", BYTE_BUFFER, f);
                b.beginControlFlow("if (_bb != null)");
                b.addStatement("int _r = _bb.remaining()");
                b.beginControlFlow("if (_r != 0)");
                b.addStatement("_est += $LL + _r + (_r >>> 1)", fixed);
                b.endControlFlow();
                b.endControlFlow();
                b.endControlFlow();
            } else {
                b.beginControlFlow("if ($L != null)", f);
                b.addStatement("int _r = $L.remaining()", f);
                b.beginControlFlow("if (_r != 0)");
                b.addStatement("_est += $LL + _r + (_r >>> 1)", fixed);
                b.endControlFlow();
                b.endControlFlow();
            }
        } else {
            throw new IllegalStateException("unexpected unadapted BYTES field: " + field.name);
        }
    }

    private static void emitEstimateNestedMessage(CodeBlock.Builder b, FieldModel field, long keyOverhead) {
        String f = field.localName;
        b.addStatement("$T $L = $L", javaType(field), f, field.readExpr);
        if (field.javaOptional) {
            b.beginControlFlow("if ($L != null)", f);
            b.addStatement("$T _m = $L.orElse(null)", ClassName.get(field.messageType), f);
            b.beginControlFlow("if (_m != null)");
            b.addStatement(
                "_est += $LL + ($T.compareUnsigned(depth, $L) < 0"
                    + " ? $T.estimateNestedJsonSize($L, _m, depth + 1) : 32L)",
                keyOverhead, Integer.class, MAX_ESTIMATE_DEPTH, GENERATED_JSON_CODEC, jsonCodecInstance(field));
            b.endControlFlow();
            b.endControlFlow();
        } else {
            b.beginControlFlow("if ($L != null)", f);
            b.addStatement(
                "_est += $LL + ($T.compareUnsigned(depth, $L) < 0"
                    + " ? $T.estimateNestedJsonSize($L, $L, depth + 1) : 32L)",
                keyOverhead, Integer.class, MAX_ESTIMATE_DEPTH, GENERATED_JSON_CODEC, jsonCodecInstance(field), f);
            b.endControlFlow();
        }
    }

    private static void emitEstimateMessage(CodeBlock.Builder b, FieldModel field, long presentBytes) {
        if (field.javaOptional) {
            String f = field.localName;
            b.addStatement("$T $L = $L", javaType(field), f, field.readExpr);
            b.beginControlFlow("if ($L != null && $L.isPresent())", f, f);
            b.addStatement("_est += $LL", presentBytes);
            b.endControlFlow();
        } else {
            b.beginControlFlow("if ($L != null)", field.readExpr);
            b.addStatement("_est += $LL", presentBytes);
            b.endControlFlow();
        }
    }

    private static void emitEstimateRepeatedMessage(CodeBlock.Builder b, FieldModel field, long fixed) {
        String f = field.localName;
        FieldModel element = field.element;
        b.addStatement("$T $L = $L", javaType(field), f, field.readExpr);
        b.beginControlFlow("if ($L != null)", f);
        if (field.array) {
            b.addStatement("int _n = $L.length", f);
        } else {
            b.addStatement("int _n = $L.size()", f);
        }
        b.beginControlFlow("if (_n != 0)");
        b.addStatement("$T _first = $T.compareUnsigned(depth, $L) < 0 ? $L : null",
            ClassName.get(element.messageType),
            Integer.class,
            MAX_ESTIMATE_DEPTH,
            field.array ? f + "[0]" : f + ".get(0)");
        b.addStatement("long _elem = _first != null ? (long) $T.estimateNestedJsonSize($L, _first, depth + 1) + 1L : 33L",
            GENERATED_JSON_CODEC,
            jsonCodecInstance(element));
        b.addStatement("_est += $LL + (long) _n * _elem", fixed);
        b.endControlFlow();
        b.endControlFlow();
    }

    private static void emitEstimateRepeated(
        CodeBlock.Builder b, FieldModel field, long fixed, long elemFactor) {
        String f = field.localName;
        b.addStatement("$T $L = $L", javaType(field), f, field.readExpr);
        if (field.array) {
            b.beginControlFlow("if ($L != null && $L.length != 0)", f, f);
            b.addStatement("_est += $LL + (long) $L.length * $LL", fixed, f, elemFactor);
            b.endControlFlow();
        } else {
            b.beginControlFlow("if ($L != null && !$L.isEmpty())", f, f);
            b.addStatement("_est += $LL + (long) $L.size() * $LL", fixed, f, elemFactor);
            b.endControlFlow();
        }
    }

    private static void emitEstimateMap(CodeBlock.Builder b, FieldModel field, long fixed) {
        String f = field.localName;
        b.addStatement("$T $L = $L", javaType(field), f, field.readExpr);
        b.beginControlFlow("if ($L != null && !$L.isEmpty())", f, f);
        b.addStatement("_est += $LL + (long) $L.size() * 16L", fixed, f);
        b.endControlFlow();
    }

    private static long keyOverhead(JsonSlots.Slot slot) {
        return slot.keyJsonLiteral().getBytes(StandardCharsets.UTF_8).length + 1L;
    }

    private static long scalarAvgBytes(ProtoType protoType) {
        return switch (protoType) {
            case BOOL, INT32, UINT32, SINT32, FIXED32, SFIXED32 -> 6L;
            case INT64, UINT64, SINT64, FIXED64, SFIXED64, DOUBLE -> 12L;
            case FLOAT -> 10L;
            default -> throw new IllegalStateException("unexpected fixed scalar protoType: " + protoType);
        };
    }

    private static long repeatedElemFactor(FieldModel element) {
        return switch (element.kind) {
            case SCALAR -> switch (element.protoType) {
                case BOOL, INT32, UINT32, SINT32, FIXED32, SFIXED32 -> 5L;
                case FLOAT, DOUBLE, INT64, UINT64, SINT64, FIXED64, SFIXED64, STRING -> 12L;
                case BYTES -> 16L;
                default -> throw new IllegalStateException("unexpected scalar protoType: " + element.protoType);
            };
            case ENUM -> 12L;
            case MESSAGE -> 32L;
            default -> throw new IllegalStateException("unexpected repeated element kind: " + element.kind);
        };
    }

    private static long messageEstimate(FieldModel field) {
        if (field.wellKnownType == null) {
            return 32L;
        }
        return switch (field.wellKnownType) {
            case TIMESTAMP, DURATION -> 28L;
            case DOUBLE_VALUE, FLOAT_VALUE, INT64_VALUE, UINT64_VALUE,
                 INT32_VALUE, UINT32_VALUE, BOOL_VALUE, STRING_VALUE, BYTES_VALUE -> 12L;
            case ANY -> 32L;
        };
    }

    private record WriteFlags(boolean needIncDef, boolean needPresNames) {

        boolean needOpts() {
            return needIncDef || needPresNames;
        }
    }
}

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

import com.palantir.javapoet.CodeBlock;
import com.palantir.javapoet.MethodSpec;
import com.palantir.javapoet.TypeName;
import com.palantir.javapoet.TypeSpec;
import io.github.rawvoid.protovia.ProtoType;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.ListTraversalStrategy;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.PrimitiveBatchOp;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.RepeatedPlan;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.Slot;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.WriteChunk;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.WriteFlags;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.OneofCaseModel;

import javax.lang.model.element.Modifier;
import java.util.List;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.PROTO_EXCEPTION;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.enumConstant;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.enumType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.javaType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.oneofCaseType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.primitiveListType;
import static io.github.rawvoid.protovia.processor.gen.json.JsonExprs.emitJsonAdapterWrite;
import static io.github.rawvoid.protovia.processor.gen.json.JsonExprs.emitNullElementCheck;
import static io.github.rawvoid.protovia.processor.gen.json.JsonExprs.emitOptionalOrPresent;
import static io.github.rawvoid.protovia.processor.gen.json.JsonExprs.emitProtoAdapterToWire;
import static io.github.rawvoid.protovia.processor.gen.json.JsonExprs.loadField;
import static io.github.rawvoid.protovia.processor.gen.json.JsonExprs.nonDefaultCondition;
import static io.github.rawvoid.protovia.processor.gen.json.JsonExprs.presentRepeated;
import static io.github.rawvoid.protovia.processor.gen.json.JsonExprs.writeKey;
import static io.github.rawvoid.protovia.processor.gen.json.JsonExprs.writeScalar;
import static io.github.rawvoid.protovia.processor.gen.json.JsonExprs.writeScalarDefault;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_OPTIONS;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_SPI;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_WRITER;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.jsonCodecInstance;
import static io.github.rawvoid.protovia.processor.gen.json.JsonNames.enumJsonWrite;
import static io.github.rawvoid.protovia.processor.gen.json.JsonNames.listWrite;
import static io.github.rawvoid.protovia.processor.gen.json.JsonNames.mapWrite;

/**
 * Emits {@code writeTo(JsonWriter, T)} and chunked write helpers for generated JSON codecs,
 * mirroring {@link io.github.rawvoid.protovia.processor.gen.wire.WireWriteEmitter}.
 *
 * @author Rawvoid
 */
final class JsonWriteEmitter {

    private JsonWriteEmitter() {
    }

    static void emit(TypeSpec.Builder type, JsonMessagePlan plan) {
        TypeName msgType = plan.msgType();
        WriteFlags allFlags = plan.writeFlags();

        CodeBlock.Builder body = CodeBlock.builder();
        if (allFlags.needIncDef() && allFlags.needPresNames()) {
            body.addStatement("$T _opts = writer.options()", JSON_OPTIONS);
            body.addStatement("boolean _incDef = _opts.includeDefaultValues()");
            body.addStatement("boolean _presNames = _opts.preserveProtoFieldNames()");
        } else if (allFlags.needIncDef()) {
            body.addStatement("boolean _incDef = writer.options().includeDefaultValues()");
        } else if (allFlags.needPresNames()) {
            body.addStatement("boolean _presNames = writer.options().preserveProtoFieldNames()");
        }
        body.addStatement("writer.beginObject()");

        if (!plan.splitWrite()) {
            for (FieldModel field : plan.model().fields) {
                writeField(body, field, plan);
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

        List<WriteChunk> chunks = plan.writeChunks();
        for (int i = 0; i < chunks.size(); i++) {
            body.addStatement("$L", chunkCall(i, chunks.get(i).flags()));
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
            type.addMethod(writeToChunk(i, chunks.get(i), plan));
        }
    }

    private static MethodSpec writeToChunk(int index, WriteChunk chunk, JsonMessagePlan plan) {
        CodeBlock.Builder body = CodeBlock.builder();
        for (FieldModel field : chunk.fields()) {
            writeField(body, field, plan);
        }
        MethodSpec.Builder method = MethodSpec.methodBuilder("_writeTo_" + index)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.VOID)
            .addParameter(JSON_WRITER, "writer")
            .addParameter(plan.msgType(), "value");
        if (chunk.flags().needIncDef()) {
            method.addParameter(TypeName.BOOLEAN, "_incDef");
        }
        if (chunk.flags().needPresNames()) {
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

    private static void writeField(CodeBlock.Builder b, FieldModel field, JsonMessagePlan plan) {
        loadField(b, field);
        switch (field.kind) {
            case SCALAR, ENUM, MESSAGE -> {
                Slot slot = plan.slotByNumber(field.number);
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
            case REPEATED -> emitRepeated(b, field, plan, plan.slotByNumber(field.number));
            case MAP -> emitMap(b, field, plan.slotByNumber(field.number));
            case ONEOF -> emitOneof(b, field, plan);
        }
    }

    private static void emitJsonAdaptedField(
        CodeBlock.Builder b, FieldModel field, Slot slot, JsonAdapterRef jsonAdapter) {
        emitOptionalOrPresent(b, field, field.localName, valExpr -> {
            writeKey(b, slot);
            emitJsonAdapterWrite(b, jsonAdapter, valExpr);
        });
    }

    private static void emitScalar(CodeBlock.Builder b, FieldModel field, Slot slot) {
        String f = field.localName;
        if (field.javaOptional || field.optional) {
            emitOptionalOrPresent(b, field, f, valExpr -> {
                writeKey(b, slot);
                b.addStatement("$L", writeScalar(field.protoType, valExpr));
            });
        } else if (field.primitive) {
            b.beginControlFlow("if (_incDef || $L)", nonDefaultCondition(field, f));
            writeKey(b, slot);
            b.addStatement("$L", writeScalar(field.protoType, f));
            b.endControlFlow();
        } else if (field.byteArray || field.byteBuffer) {
            b.beginControlFlow("if ($L != null && $L)", f, nonDefaultCondition(field, f));
            writeKey(b, slot);
            b.addStatement("$L", writeScalar(field.protoType, f));
            b.nextControlFlow("else if (_incDef)");
            writeKey(b, slot);
            b.addStatement("$L", writeScalarDefault(field.protoType));
            b.endControlFlow();
        } else {
            b.beginControlFlow("if (($L != null && $L) || _incDef)", f, nonDefaultCondition(field, f));
            writeKey(b, slot);
            b.addStatement("$L", writeScalar(field.protoType, nonNullOrDefaultExpr(field.protoType, f)));
            b.endControlFlow();
        }
    }

    private static String nonNullOrDefaultExpr(ProtoType protoType, String f) {
        String defaultLiteral = switch (protoType) {
            case INT32, SINT32, SFIXED32, UINT32, FIXED32 -> "0";
            case INT64, SINT64, SFIXED64, UINT64, FIXED64 -> "0L";
            case FLOAT -> "0F";
            case DOUBLE -> "0D";
            case BOOL -> "false";
            case STRING -> "\"\"";
            default -> throw new IllegalStateException("unexpected scalar protoType: " + protoType);
        };
        return f + " != null ? " + f + " : " + defaultLiteral;
    }

    private static void emitAdaptedScalar(CodeBlock.Builder b, FieldModel field, Slot slot) {
        String f = field.localName;
        if (field.javaOptional || field.optional) {
            emitOptionalOrPresent(b, field, f, valExpr -> emitAdaptedWrite(b, field, slot, valExpr));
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
        CodeBlock.Builder b, FieldModel field, Slot slot, String valueExpr) {
        emitProtoAdapterToWire(b, field, "_w", valueExpr, "adapter returned null for field " + field.name);
        writeKey(b, slot);
        b.addStatement("$L", writeScalar(field.protoType, "_w"));
    }

    private static void emitEnum(CodeBlock.Builder b, FieldModel field, Slot slot) {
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
            b.beginControlFlow("if (($L != null && $L != $L) || _incDef)", f, f, zeroConst);
            writeKey(b, slot);
            b.addStatement("$L(writer, $L != null ? $L : $L)", writeEnum, f, f, zeroConst);
            b.endControlFlow();
        }
    }

    private static void emitMessage(CodeBlock.Builder b, FieldModel field, Slot slot) {
        emitOptionalOrPresent(b, field, field.localName, valExpr -> {
            writeKey(b, slot);
            b.addStatement("$L.writeTo(writer, $L)", jsonCodecInstance(field), valExpr);
        });
    }

    private static void emitRepeated(
        CodeBlock.Builder b, FieldModel field, JsonMessagePlan plan, Slot slot) {
        String f = field.localName;
        RepeatedPlan rp = plan.repeatedPlan(field);
        JsonAdapterRef elemAdapter = plan.elementAdapter(field);
        if (rp.strategy() == ListTraversalStrategy.RANDOM_ACCESS_DISPATCH) {
            b.beginControlFlow("if (($L) || _incDef)", presentRepeated(field));
            writeKey(b, slot);
            b.addStatement("$L(writer, $L)", listWrite(field), f);
            b.endControlFlow();
            return;
        }
        b.beginControlFlow("if ($L)", presentRepeated(field));
        writeKey(b, slot);
        switch (rp.strategy()) {
            case PRIMITIVE_LIST -> b.addStatement(
                "$T.$L(writer, $L)", JSON_SPI, rp.primitiveBatchOp().writeMethod(), f);
            case DIRECT_RANDOM_ACCESS -> emitIndexedRepeatedArray(b, field, elemAdapter, f);
            case ITERABLE -> {
                if (rp.hasPrimitiveBatch()) {
                    PrimitiveBatchOp batchOp = rp.primitiveBatchOp();
                    b.beginControlFlow("if ($L instanceof $T _prim)", f, primitiveListType(batchOp.listSpec()));
                    b.addStatement("$T.$L(writer, _prim)", JSON_SPI, batchOp.writeMethod());
                    b.nextControlFlow("else");
                    emitForEachRepeatedArray(b, field, elemAdapter, f);
                    b.endControlFlow();
                } else {
                    emitForEachRepeatedArray(b, field, elemAdapter, f);
                }
            }
            case RANDOM_ACCESS_DISPATCH, NONE -> throw new IllegalStateException(
                "unexpected repeated traversal strategy " + rp.strategy() + " for field " + field.name);
        }
        b.nextControlFlow("else if (_incDef)");
        writeKey(b, slot);
        b.addStatement("writer.beginArray()");
        b.addStatement("writer.endArray()");
        b.endControlFlow();
    }

    static void emitIndexedRepeatedArray(
        CodeBlock.Builder b, FieldModel field, JsonAdapterRef elemAdapter, String listVar) {
        b.addStatement("writer.beginArray()");
        b.beginControlFlow("for (int _i = 0, _n = $L.size(); _i < _n; _i++)", listVar);
        b.addStatement("$T _item = $L.get(_i)", javaType(field.element), listVar);
        emitRepeatedElement(b, field, elemAdapter, "_item");
        b.endControlFlow();
        b.addStatement("writer.endArray()");
    }

    static void emitForEachRepeatedArray(
        CodeBlock.Builder b, FieldModel field, JsonAdapterRef elemAdapter, String iterableVar) {
        b.addStatement("writer.beginArray()");
        b.beginControlFlow("for ($T _item : $L)", javaType(field.element), iterableVar);
        emitRepeatedElement(b, field, elemAdapter, "_item");
        b.endControlFlow();
        b.addStatement("writer.endArray()");
    }

    static void emitRepeatedElement(
        CodeBlock.Builder b, FieldModel field, JsonAdapterRef elemAdapter, String itemVar) {
        FieldModel element = field.element;
        emitNullElementCheck(b, element, itemVar, field.name);
        if (elemAdapter != null) {
            emitJsonAdapterWrite(b, elemAdapter, itemVar);
        } else if (element.kind == FieldKind.ENUM) {
            b.addStatement("$L(writer, $L)", enumJsonWrite(element.enumModel), itemVar);
        } else if (element.kind == FieldKind.MESSAGE) {
            b.addStatement("$L.writeTo(writer, $L)", jsonCodecInstance(element), itemVar);
        } else if (element.adapterType != null) {
            emitProtoAdapterToWire(b, element, "_w", itemVar, "adapter returned null for field " + field.name);
            b.addStatement("$L", writeScalar(element.protoType, "_w"));
        } else {
            b.addStatement("$L", writeScalar(element.protoType, itemVar));
        }
    }

    private static void emitMap(CodeBlock.Builder b, FieldModel field, Slot slot) {
        String f = field.localName;
        b.beginControlFlow("if (($L != null && !$L.isEmpty()) || _incDef)", f, f);
        writeKey(b, slot);
        b.addStatement("$L(writer, $L)", mapWrite(field), f);
        b.endControlFlow();
    }

    private static void emitOneof(CodeBlock.Builder b, FieldModel field, JsonMessagePlan plan) {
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
            emitOneofCase(b, c, plan, plan.slotByNumber(c.number));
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
        CodeBlock.Builder b, OneofCaseModel c, JsonMessagePlan plan, Slot slot) {
        if (c.empty()) {
            writeKey(b, slot);
            b.addStatement("writer.beginObject()");
            b.addStatement("writer.endObject()");
            return;
        }
        JsonAdapterRef caseAdapter = plan.oneofCaseAdapter(c);
        if (caseAdapter != null) {
            if (c.accessor == null) {
                writeKey(b, slot);
                emitJsonAdapterWrite(b, caseAdapter, "_c");
            } else {
                b.addStatement("$T _p = _c.$L", javaType(c.payload), c.accessor);
                if (c.payload.kind == FieldKind.MESSAGE || c.payload.kind == FieldKind.ENUM) {
                    b.beginControlFlow("if (_p != null)");
                    writeKey(b, slot);
                    emitJsonAdapterWrite(b, caseAdapter, "_p");
                    b.endControlFlow();
                } else {
                    b.beginControlFlow("if (_p == null)");
                    b.addStatement("throw $T.encodeError($S)", PROTO_EXCEPTION,
                        "oneof case " + c.exportName() + " payload cannot be null");
                    b.endControlFlow();
                    writeKey(b, slot);
                    emitJsonAdapterWrite(b, caseAdapter, "_p");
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
            emitProtoAdapterToWire(
                b, c.payload, "_w", scalarExpr, "adapter returned null for oneof case " + c.exportName());
            writeKey(b, slot);
            b.addStatement("$L", writeScalar(c.payload.protoType, "_w"));
        } else {
            writeKey(b, slot);
            b.addStatement("$L", writeScalar(c.payload.protoType, scalarExpr));
        }
    }
}

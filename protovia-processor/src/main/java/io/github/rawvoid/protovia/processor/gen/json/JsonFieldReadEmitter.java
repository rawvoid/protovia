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
import com.palantir.javapoet.ParameterizedTypeName;
import com.palantir.javapoet.TypeSpec;
import io.github.rawvoid.protovia.processor.gen.EmitSupport;
import io.github.rawvoid.protovia.processor.gen.ReadMode;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.Slot;
import io.github.rawvoid.protovia.processor.model.EnumModel;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.OneofCaseModel;
import io.github.rawvoid.protovia.processor.model.PrimitiveListSpec;

import javax.lang.model.element.Modifier;
import java.util.List;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.ARRAY_LIST;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.PROTO_EXCEPTION;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.arrayBuilderType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.boxedType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.enumConstant;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.enumType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.javaType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.newImpl;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.oneofCaseType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.primitiveListType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.toArray;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.wrapOptional;
import static io.github.rawvoid.protovia.processor.gen.json.JsonExprs.emitJsonAdapterRead;
import static io.github.rawvoid.protovia.processor.gen.json.JsonExprs.readScalar;
import static io.github.rawvoid.protovia.processor.gen.json.JsonExprs.readScalarCall;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_READER;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_SPI;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.jsonCodecInstance;

/**
 * Emits shared JSON read loops, speculative ordered matching, chunk dispatch, and per-slot
 * decoding primitives used by both POJO and immutable read paths, mirroring
 * {@link io.github.rawvoid.protovia.processor.gen.wire.WireFieldReadEmitter}.
 *
 * @author Rawvoid
 */
final class JsonFieldReadEmitter {

    private JsonFieldReadEmitter() {
    }

    // ---- Speculative & general read loops ----

    static void emitSpeculativeBody(CodeBlock.Builder b, JsonMessagePlan plan, ReadMode mode) {
        List<Slot> slotList = plan.slots();
        int slotCount = slotList.size();
        int oneofCount = plan.oneofCount();

        b.addStatement("reader.beginObject()");
        b.beginControlFlow("_spec:");
        for (int i = 0; i < slotCount; i++) {
            Slot slot = slotList.get(i);
            b.beginControlFlow("if ((_m = $T.tryMatchField(reader, $L)) < 0)", JSON_SPI, slot.keyJsonConst());
            if (i > 0) {
                b.addStatement("_seen = $LL", prefixMask(i));
            }
            b.addStatement("break _spec");
            b.endControlFlow();
            b.beginControlFlow("if (_m != 0)");
            emitSlotDecode(b, slot, plan, mode, true);
            b.endControlFlow();
        }
        b.addStatement("_seen = $LL", prefixMask(slotCount));
        b.endControlFlow();

        b.beginControlFlow("if (!$T.tryEndObject(reader))", JSON_SPI);
        if (mode == ReadMode.POJO) {
            if (oneofCount > 0) {
                b.addStatement("_readFallback(reader, msg, _seen, _oneofs)");
            } else {
                b.addStatement("_readFallback(reader, msg, _seen)");
            }
        } else {
            b.addStatement("boolean _ignoreUnknown = reader.options().ignoreUnknownFields()");
            emitReadLoopBody(b, plan, mode, true);
            b.addStatement("reader.endObject()");
        }
        b.endControlFlow();
    }

    private static long prefixMask(int count) {
        return count == 64 ? -1L : (1L << count) - 1L;
    }

    static void emitReadLoop(CodeBlock.Builder b, JsonMessagePlan plan, ReadMode mode) {
        b.addStatement("reader.beginObject()");
        emitReadLoopBody(b, plan, mode, false);
        b.addStatement("reader.endObject()");
    }

    static void emitReadLoopBody(
        CodeBlock.Builder b,
        JsonMessagePlan plan,
        ReadMode mode,
        boolean useRepeatedHelpers) {
        int slotCount = plan.slots().size();
        b.beginControlFlow("while (reader.nextField())");
        b.addStatement("int _slot = _matchField(reader)");
        b.beginControlFlow("if (_slot < 0)");
        b.beginControlFlow("if (_ignoreUnknown)");
        b.addStatement("reader.skipValue()");
        b.addStatement("continue");
        b.endControlFlow();
        b.addStatement("throw $T.decodeError(\"unknown JSON field '\" + reader.fieldName() + \"'\")",
            PROTO_EXCEPTION);
        b.endControlFlow();

        if (slotCount > 0) {
            emitDuplicateCheck(b, slotCount);
            b.beginControlFlow("if (reader.tryConsumeNull())");
            b.addStatement("continue");
            b.endControlFlow();
            if (mode == ReadMode.POJO_SPLIT || mode == ReadMode.LOCALS_SPLIT) {
                emitChunkDispatch(b, plan.readChunks(), mode, plan.oneofCount());
            } else {
                emitSlotSwitch(b, plan.slots(), plan, mode, useRepeatedHelpers);
            }
        }

        b.endControlFlow();
    }

    private static void emitDuplicateCheck(CodeBlock.Builder b, int slotCount) {
        if (slotCount <= 64) {
            b.addStatement("long _bit = 1L << _slot");
            b.beginControlFlow("if ((_seen & _bit) != 0L)");
            b.addStatement("throw $T.decodeError(\"duplicate JSON field '\" + reader.fieldName() + \"'\")",
                PROTO_EXCEPTION);
            b.endControlFlow();
            b.addStatement("_seen |= _bit");
            return;
        }
        b.addStatement("int _wi = _slot >>> 6");
        b.addStatement("long _bit = 1L << _slot");
        b.beginControlFlow("if ((_seen[_wi] & _bit) != 0L)");
        b.addStatement("throw $T.decodeError(\"duplicate JSON field '\" + reader.fieldName() + \"'\")",
            PROTO_EXCEPTION);
        b.endControlFlow();
        b.addStatement("_seen[_wi] |= _bit");
    }

    private static void emitChunkDispatch(
        CodeBlock.Builder b, List<List<Slot>> chunks, ReadMode mode, int oneofCount) {
        if (chunks.isEmpty()) {
            return;
        }
        if (chunks.size() == 1) {
            emitChunkCall(b, 0, mode, oneofCount);
            return;
        }
        for (int i = 0; i < chunks.size(); i++) {
            if (i == 0) {
                b.beginControlFlow("if (_slot < $L)", chunks.get(1).getFirst().index());
                emitChunkCall(b, i, mode, oneofCount);
            } else if (i < chunks.size() - 1) {
                b.nextControlFlow("else if (_slot < $L)", chunks.get(i + 1).getFirst().index());
                emitChunkCall(b, i, mode, oneofCount);
            } else {
                b.nextControlFlow("else");
                emitChunkCall(b, i, mode, oneofCount);
                b.endControlFlow();
            }
        }
    }

    private static void emitChunkCall(CodeBlock.Builder b, int index, ReadMode mode, int oneofCount) {
        if (mode == ReadMode.LOCALS_SPLIT) {
            b.addStatement("_readChunk_$L(reader, _slot, _s)", index);
        } else if (oneofCount == 0) {
            b.addStatement("_readChunk_$L(reader, _slot, msg)", index);
        } else if (oneofCount <= 64) {
            b.addStatement("_oneofs = _readChunk_$L(reader, _slot, msg, _oneofs)", index);
        } else {
            b.addStatement("_readChunk_$L(reader, _slot, msg, _oneofs)", index);
        }
    }

    static void emitSlotSwitch(
        CodeBlock.Builder b,
        List<Slot> slots,
        JsonMessagePlan plan,
        ReadMode mode,
        boolean useRepeatedHelpers) {
        b.beginControlFlow("switch (_slot)");
        for (Slot slot : slots) {
            b.beginControlFlow("case $L ->", slot.index());
            emitSlotDecode(b, slot, plan, mode, useRepeatedHelpers);
            b.endControlFlow();
        }
        b.endControlFlow();
    }

    // ---- Per-slot decoding ----

    private static void emitSlotDecode(
        CodeBlock.Builder b,
        Slot slot,
        JsonMessagePlan plan,
        ReadMode mode,
        boolean useRepeatedHelpers) {
        if (slot.isOneof()) {
            emitOneofDecode(b, slot, plan, mode);
            return;
        }
        FieldModel field = slot.field();
        JsonAdapterRef jsonAdapter = plan.fieldAdapter(field);
        if (jsonAdapter != null) {
            emitJsonAdapterRead(b, jsonAdapter, "_v", "field " + field.name);
            store(b, field, mode, wrapOptional(field, "_v"));
            return;
        }
        switch (field.kind) {
            case SCALAR -> store(b, field, mode, wrapOptional(field, readScalar(field)));
            case ENUM -> {
                EnumModel enumModel = field.enumModel;
                b.addStatement("$T _e = $L(reader)", enumType(enumModel), JsonNames.enumJsonRead(enumModel));
                b.beginControlFlow("if (_e != null)");
                store(b, field, mode, wrapOptional(field, "_e"));
                b.endControlFlow();
            }
            case MESSAGE -> store(b, field, mode,
                wrapOptional(field, CodeBlock.of("$L.readFrom(reader)", jsonCodecInstance(field))));
            case REPEATED -> {
                if (useRepeatedHelpers) {
                    store(b, field, mode, CodeBlock.of("$L(reader)", JsonNames.repeatedRead(field)));
                } else {
                    emitRepeatedDecodeBody(b, field, plan, mode);
                }
            }
            case MAP -> store(b, field, mode, CodeBlock.of("$L(reader)", JsonNames.mapRead(field)));
            case ONEOF -> throw new IllegalStateException("oneof field must be represented as case slots");
        }
    }

    static void emitRepeatedReadHelpers(TypeSpec.Builder type, JsonMessagePlan plan) {
        for (FieldModel field : plan.model().fields) {
            if (field.kind != FieldKind.REPEATED || plan.fieldAdapter(field) != null) {
                continue;
            }
            CodeBlock.Builder b = CodeBlock.builder();
            emitRepeatedDecodeBody(b, field, plan, null);
            type.addMethod(MethodSpec.methodBuilder(JsonNames.repeatedRead(field))
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                .returns(javaType(field))
                .addParameter(JSON_READER, "reader")
                .addCode(b.build())
                .build());
        }
    }

    private static void emitRepeatedDecodeBody(
        CodeBlock.Builder b, FieldModel field, JsonMessagePlan plan, ReadMode mode) {
        b.addStatement("reader.beginArray()");
        JsonAdapterRef elemAdapter = plan.elementAdapter(field);
        if (elemAdapter != null) {
            if (field.array) {
                b.addStatement("$T _arr = new $T<>()",
                    ParameterizedTypeName.get(ARRAY_LIST, boxedType(field.element)), ARRAY_LIST);
                b.beginControlFlow("while (reader.nextElement())");
                emitJsonAdapterRead(b, elemAdapter, "_v", "field " + field.name);
                b.addStatement("_arr.add(_v)");
                b.endControlFlow();
                b.addStatement("reader.endArray()");
                emitRepeatedResult(b, field, mode,
                    CodeBlock.of("_arr.toArray($T[]::new)", javaType(field.element)));
                return;
            }
            b.addStatement("$T _list = $L", javaType(field), newImpl(field));
            b.beginControlFlow("while (reader.nextElement())");
            emitJsonAdapterRead(b, elemAdapter, "_v", "field " + field.name);
            b.addStatement("_list.add(_v)");
            b.endControlFlow();
            b.addStatement("reader.endArray()");
            emitRepeatedResult(b, field, mode, CodeBlock.of("_list"));
            return;
        }
        if (field.array) {
            PrimitiveListSpec spec = PrimitiveListSpec.of(field);
            if (spec != null) {
                b.addStatement("$T _arr = new $T()", primitiveListType(spec), primitiveListType(spec));
                b.beginControlFlow("while (reader.nextElement())");
                b.addStatement("_arr.$L($L)", spec.add(), readScalarCall(field.element));
                b.endControlFlow();
            } else {
                b.addStatement("$T _arr = new $T<>()", arrayBuilderType(field), ARRAY_LIST);
                b.beginControlFlow("while (reader.nextElement())");
                emitElementAdd(b, field.element, "_arr");
                b.endControlFlow();
            }
            b.addStatement("reader.endArray()");
            emitRepeatedResult(b, field, mode, toArray(field, "_arr"));
            return;
        }
        PrimitiveListSpec spec = PrimitiveListSpec.ofPacked(field);
        if (spec != null) {
            b.addStatement("$T _list = new $T()", primitiveListType(spec), primitiveListType(spec));
            b.beginControlFlow("while (reader.nextElement())");
            b.addStatement("_list.$L($L)", spec.add(), readScalarCall(field.element));
            b.endControlFlow();
        } else {
            b.addStatement("$T _list = $L", javaType(field), newImpl(field));
            b.beginControlFlow("while (reader.nextElement())");
            emitElementAdd(b, field.element, "_list");
            b.endControlFlow();
        }
        b.addStatement("reader.endArray()");
        emitRepeatedResult(b, field, mode, CodeBlock.of("_list"));
    }

    private static void emitRepeatedResult(
        CodeBlock.Builder b, FieldModel field, ReadMode mode, CodeBlock expr) {
        if (mode == null) {
            b.addStatement("return $L", expr);
        } else {
            store(b, field, mode, expr);
        }
    }

    private static void emitElementAdd(CodeBlock.Builder b, FieldModel element, String targetVar) {
        switch (element.kind) {
            case ENUM -> {
                EnumModel enumModel = element.enumModel;
                b.addStatement("$T _e = $L(reader)", enumType(enumModel), JsonNames.enumJsonRead(enumModel));
                if (enumModel.unrecognized != null) {
                    b.beginControlFlow("if (_e != null && _e != $L)",
                        enumConstant(enumModel, enumModel.unrecognized));
                } else {
                    b.beginControlFlow("if (_e != null)");
                }
                b.addStatement("$L.add(_e)", targetVar);
                b.endControlFlow();
            }
            case MESSAGE -> b.addStatement("$L.add($L.readFrom(reader))",
                targetVar, jsonCodecInstance(element));
            default -> b.addStatement("$L.add($L)", targetVar, readScalar(element));
        }
    }

    private static void emitOneofDecode(
        CodeBlock.Builder b, Slot slot, JsonMessagePlan plan, ReadMode mode) {
        FieldModel field = slot.field();
        OneofCaseModel c = slot.oneofCase();
        int oneofCount = plan.oneofCount();
        JsonAdapterRef caseAdapter = plan.oneofCaseAdapter(c);
        if (caseAdapter != null) {
            emitOneofCheckAndSet(b, slot, mode, oneofCount);
            emitJsonAdapterRead(b, caseAdapter, "_v", "oneof case " + c.exportName());
            store(b, field, mode,
                c.accessor == null
                    ? CodeBlock.of("_v")
                    : CodeBlock.of("new $T(_v)", oneofCaseType(c)));
            return;
        }
        if (c.empty()) {
            emitOneofCheckAndSet(b, slot, mode, oneofCount);
            b.addStatement("reader.beginObject()");
            b.beginControlFlow("while (reader.nextField())");
            b.beginControlFlow("if (reader.options().ignoreUnknownFields())");
            b.addStatement("reader.skipValue()");
            b.nextControlFlow("else");
            b.addStatement("throw $T.decodeError(\"unknown JSON field '\" + reader.fieldName() + \"'\")",
                PROTO_EXCEPTION);
            b.endControlFlow();
            b.endControlFlow();
            b.addStatement("reader.endObject()");
            store(b, field, mode, CodeBlock.of("new $T()", oneofCaseType(c)));
            return;
        }
        if (c.selfMessage) {
            emitOneofCheckAndSet(b, slot, mode, oneofCount);
            store(b, field, mode, CodeBlock.of("$L.readFrom(reader)", jsonCodecInstance(c.payload)));
            return;
        }
        if (c.payload.kind == FieldKind.MESSAGE) {
            emitOneofCheckAndSet(b, slot, mode, oneofCount);
            store(b, field, mode,
                CodeBlock.of("new $T($L.readFrom(reader))", oneofCaseType(c), jsonCodecInstance(c.payload)));
            return;
        }
        if (c.payload.kind == FieldKind.ENUM) {
            EnumModel enumModel = c.payload.enumModel;
            b.addStatement("$T _e = $L(reader)", enumType(enumModel), JsonNames.enumJsonRead(enumModel));
            b.beginControlFlow("if (_e != null)");
            emitOneofCheckAndSet(b, slot, mode, oneofCount);
            store(b, field, mode,
                c.accessor == null
                    ? CodeBlock.of("_e")
                    : CodeBlock.of("new $T(_e)", oneofCaseType(c)));
            b.endControlFlow();
            return;
        }
        emitOneofCheckAndSet(b, slot, mode, oneofCount);
        CodeBlock read = readScalar(c.payload);
        store(b, field, mode,
            c.accessor == null ? read : CodeBlock.of("new $T($L)", oneofCaseType(c), read));
    }

    private static void emitOneofCheckAndSet(
        CodeBlock.Builder b, Slot slot, ReadMode mode, int oneofCount) {
        String oneofsRef = mode == ReadMode.LOCALS_SPLIT ? "_s._oneofs" : "_oneofs";
        String msg = "multiple fields set for oneof '" + slot.field().exportName() + "'";
        int oneofIndex = slot.oneofIndex();
        if (oneofCount <= 64) {
            b.addStatement("long _obit = 1L << $L", oneofIndex);
            b.beginControlFlow("if (($L & _obit) != 0L)", oneofsRef);
            b.addStatement("throw $T.decodeError($S)", PROTO_EXCEPTION, msg);
            b.endControlFlow();
            b.addStatement("$L |= _obit", oneofsRef);
            return;
        }
        b.addStatement("int _ow = $L", oneofIndex >>> 6);
        b.addStatement("long _obit = 1L << $L", oneofIndex & 63);
        b.beginControlFlow("if (($L[_ow] & _obit) != 0L)", oneofsRef);
        b.addStatement("throw $T.decodeError($S)", PROTO_EXCEPTION, msg);
        b.endControlFlow();
        b.addStatement("$L[_ow] |= _obit", oneofsRef);
    }

    private static void store(CodeBlock.Builder b, FieldModel field, ReadMode mode, CodeBlock expr) {
        if (mode.usesLocals()) {
            b.addStatement("$L = $L", mode.localRef(field), expr);
        } else {
            EmitSupport.assign(b, field, "msg", expr);
        }
    }
}

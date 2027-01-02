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
import com.palantir.javapoet.ParameterizedTypeName;
import com.palantir.javapoet.TypeSpec;
import io.github.rawvoid.protovia.processor.gen.EmitSupport;
import io.github.rawvoid.protovia.processor.gen.ReadMode;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.PrimitiveBatchOp;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.RepeatedPlan;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.Slot;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.SpecStep;
import io.github.rawvoid.protovia.processor.model.EnumModel;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.OneofCaseModel;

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
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_READER;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_SPI;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.reusableExactClass;

/**
 * Emits shared JSON read loops, speculative ordered matching, chunk dispatch, and per-slot
 * decoding primitives used by both POJO and immutable read paths, mirroring
 * {@link io.github.rawvoid.protovia.processor.gen.wire.WireFieldReadEmitter}.
 *
 * @author Rawvoid
 */
final class JsonFieldReadEmitter {

    /**
     * Maximum consecutive {@code JsonSpi.MATCH_MISS} skips tolerated before exiting speculative
     * decoding ({@code < 0} means pure skip-omitted with no miss counter).
     */
    static final int SPEC_MAX_CONSECUTIVE_MISSES = 1;

    private JsonFieldReadEmitter() {
    }

    // ---- Speculative & general read loops ----

    static void emitSpeculativeBody(
        CodeBlock.Builder b, JsonMessagePlan plan, ReadMode mode, JsonReadMode ioMode) {
        List<SpecStep> steps = plan.specSteps();
        int oneofCount = plan.oneofCount();
        boolean boundedMisses = SPEC_MAX_CONSECUTIVE_MISSES >= 0
            && steps.size() > SPEC_MAX_CONSECUTIVE_MISSES + 1;

        b.addStatement("$L", ioMode.spiCall("beginObject"));
        b.beginControlFlow("_spec:");
        if (boundedMisses) {
            b.addStatement("int _misses = 0");
        }
        for (int stepIdx = 0; stepIdx < steps.size(); stepIdx++) {
            boolean hasNext = stepIdx + 1 < steps.size();
            boolean resetMisses = boundedMisses && stepIdx > 0 && hasNext;
            boolean canExceedBudget = boundedMisses && stepIdx >= SPEC_MAX_CONSECUTIVE_MISSES;
            SpecStep step = steps.get(stepIdx);
            switch (step) {
                case SpecStep.SingleField(Slot slot) -> emitSpecSingleField(
                    b, slot, plan, mode, ioMode, hasNext, boundedMisses, resetMisses, canExceedBudget);
                case SpecStep.OneofGroup(var ignoredField, var ignoredOneofIdx, List<Slot> cases) ->
                    emitSpecOneofGroup(
                        b, cases, plan, mode, ioMode, hasNext, boundedMisses, resetMisses, canExceedBudget);
            }
        }
        b.endControlFlow();

        b.beginControlFlow("if (!$L)", ioMode.spiCall("tryEndObject"));
        if (mode == ReadMode.POJO) {
            if (oneofCount > 0) {
                b.addStatement("$L(reader, msg, _seen, _oneofs)", ioMode.fallbackMethod());
            } else {
                b.addStatement("$L(reader, msg, _seen)", ioMode.fallbackMethod());
            }
        } else {
            b.addStatement("boolean _ignoreUnknown = reader.options().ignoreUnknownFields()");
            emitReadLoopBody(b, plan, mode, true, false, ioMode);
            b.addStatement("$L", ioMode.spiCall("endObject"));
        }
        b.endControlFlow();
    }

    private static void emitSpecSingleField(
        CodeBlock.Builder b,
        Slot slot,
        JsonMessagePlan plan,
        ReadMode mode,
        JsonReadMode ioMode,
        boolean hasNext,
        boolean boundedMisses,
        boolean resetMisses,
        boolean canExceedBudget) {
        b.beginControlFlow("if ((_m = $L) >= 0)", ioMode.tryMatchFieldExpr(slot));
        emitMarkSeen(b, slot.index());
        if (resetMisses) {
            b.addStatement("_misses = 0");
        }
        b.beginControlFlow("if (_m != 0)");
        emitSlotDecode(b, slot, plan, mode, true, true, ioMode);
        b.endControlFlow();
        if (hasNext) {
            emitSpecMissBranch(b, boundedMisses, canExceedBudget);
        }
        b.endControlFlow();
    }

    private static void emitSpecOneofGroup(
        CodeBlock.Builder b,
        List<Slot> cases,
        JsonMessagePlan plan,
        ReadMode mode,
        JsonReadMode ioMode,
        boolean hasNext,
        boolean boundedMisses,
        boolean resetMisses,
        boolean canExceedBudget) {
        for (int i = 0; i < cases.size(); i++) {
            Slot c = cases.get(i);
            boolean isLastCase = (i == cases.size() - 1);
            if (i == 0) {
                b.beginControlFlow("if ((_m = $L) >= 0)", ioMode.tryMatchFieldExpr(c));
            } else {
                b.nextControlFlow("else if ((_m = $L) >= 0)", ioMode.tryMatchFieldExpr(c));
            }
            emitMarkSeen(b, c.index());
            if (resetMisses) {
                b.addStatement("_misses = 0");
            }
            b.beginControlFlow("if (_m != 0)");
            emitSlotDecode(b, c, plan, mode, true, true, ioMode);
            b.endControlFlow();

            if (!isLastCase) {
                b.nextControlFlow("else if (_m < -1)");
                b.addStatement("break _spec");
            } else if (hasNext) {
                emitSpecMissBranch(b, boundedMisses, canExceedBudget);
            }
        }
        b.endControlFlow();
    }

    private static void emitSpecMissBranch(
        CodeBlock.Builder b, boolean boundedMisses, boolean canExceedBudget) {
        if (!boundedMisses) {
            b.nextControlFlow("else if (_m < -1)");
            b.addStatement("break _spec");
        } else if (canExceedBudget) {
            b.nextControlFlow("else if (_m < -1 || ++_misses > $L)", SPEC_MAX_CONSECUTIVE_MISSES);
            b.addStatement("break _spec");
        } else {
            b.nextControlFlow("else if (_m < -1)");
            b.addStatement("break _spec");
            b.nextControlFlow("else");
            b.addStatement("_misses++");
        }
    }

    private static void emitMarkSeen(CodeBlock.Builder b, int slotIndex) {
        if (slotIndex == 0) {
            b.addStatement("_seen |= 1L");
        } else {
            b.addStatement("_seen |= 1L << $L", slotIndex);
        }
    }

    static void emitReadLoop(
        CodeBlock.Builder b, JsonMessagePlan plan, ReadMode mode, JsonReadMode ioMode) {
        emitReadLoop(b, plan, mode, false, ioMode);
    }

    static void emitReadLoop(
        CodeBlock.Builder b,
        JsonMessagePlan plan,
        ReadMode mode,
        boolean outlineSlotSwitch,
        JsonReadMode ioMode) {
        b.addStatement("$L", ioMode.spiCall("beginObject"));
        emitReadLoopBody(b, plan, mode, false, outlineSlotSwitch, ioMode);
        b.addStatement("$L", ioMode.spiCall("endObject"));
    }

    static void emitReadLoopBody(
        CodeBlock.Builder b,
        JsonMessagePlan plan,
        ReadMode mode,
        boolean useRepeatedHelpers,
        boolean outlineSlotSwitch,
        JsonReadMode ioMode) {
        int slotCount = plan.slots().size();
        b.beginControlFlow("while ($L)", ioMode.spiCall("nextField"));
        b.addStatement("int _slot = $L(reader)", ioMode.matchFieldMethod());
        b.beginControlFlow("if (_slot < 0)");
        b.beginControlFlow("if (_ignoreUnknown)");
        b.addStatement("reader.skipValue()");
        b.addStatement("continue");
        b.endControlFlow();
        b.addStatement("throw $T.decodeError(\"unknown JSON field '\" + $L + \"'\")",
            PROTO_EXCEPTION, ioMode.spiCall("fieldName"));
        b.endControlFlow();

        if (slotCount > 0) {
            emitDuplicateCheck(b, slotCount, ioMode);
            b.beginControlFlow("if ($L)", ioMode.spiCall("tryConsumeNull"));
            b.addStatement("continue");
            b.endControlFlow();
            if (mode == ReadMode.POJO_SPLIT || mode == ReadMode.LOCALS_SPLIT) {
                emitChunkDispatch(b, plan.readChunks(), mode, plan.oneofCount(), ioMode);
            } else if (outlineSlotSwitch && mode == ReadMode.POJO) {
                emitPojoSlotCall(b, ioMode.slotMethod(), plan.oneofCount());
            } else {
                emitSlotSwitch(b, plan.slots(), plan, mode, useRepeatedHelpers, ioMode);
            }
        }

        b.endControlFlow();
    }

    private static void emitDuplicateCheck(
        CodeBlock.Builder b, int slotCount, JsonReadMode ioMode) {
        if (slotCount <= 64) {
            b.addStatement("long _bit = 1L << _slot");
            b.beginControlFlow("if ((_seen & _bit) != 0L)");
            b.addStatement("throw $T.decodeError(\"duplicate JSON field '\" + $L + \"'\")",
                PROTO_EXCEPTION, ioMode.spiCall("fieldName"));
            b.endControlFlow();
            b.addStatement("_seen |= _bit");
            return;
        }
        b.addStatement("int _wi = _slot >>> 6");
        b.addStatement("long _bit = 1L << _slot");
        b.beginControlFlow("if ((_seen[_wi] & _bit) != 0L)");
        b.addStatement("throw $T.decodeError(\"duplicate JSON field '\" + $L + \"'\")",
            PROTO_EXCEPTION, ioMode.spiCall("fieldName"));
        b.endControlFlow();
        b.addStatement("_seen[_wi] |= _bit");
    }

    private static void emitChunkDispatch(
        CodeBlock.Builder b,
        List<List<Slot>> chunks,
        ReadMode mode,
        int oneofCount,
        JsonReadMode ioMode) {
        if (chunks.isEmpty()) {
            return;
        }
        if (chunks.size() == 1) {
            emitChunkCall(b, 0, mode, oneofCount, ioMode);
            return;
        }
        for (int i = 0; i < chunks.size(); i++) {
            if (i == 0) {
                b.beginControlFlow("if (_slot < $L)", chunks.get(1).getFirst().index());
                emitChunkCall(b, i, mode, oneofCount, ioMode);
            } else if (i < chunks.size() - 1) {
                b.nextControlFlow("else if (_slot < $L)", chunks.get(i + 1).getFirst().index());
                emitChunkCall(b, i, mode, oneofCount, ioMode);
            } else {
                b.nextControlFlow("else");
                emitChunkCall(b, i, mode, oneofCount, ioMode);
                b.endControlFlow();
            }
        }
    }

    private static void emitChunkCall(
        CodeBlock.Builder b, int index, ReadMode mode, int oneofCount, JsonReadMode ioMode) {
        String methodName = ioMode.chunkMethod(index);
        if (mode == ReadMode.LOCALS_SPLIT) {
            b.addStatement("$L(reader, _slot, _s)", methodName);
        } else {
            emitPojoSlotCall(b, methodName, oneofCount);
        }
    }

    private static void emitPojoSlotCall(CodeBlock.Builder b, String methodName, int oneofCount) {
        if (oneofCount == 0) {
            b.addStatement("$L(reader, _slot, msg)", methodName);
        } else if (oneofCount <= 64) {
            b.addStatement("_oneofs = $L(reader, _slot, msg, _oneofs)", methodName);
        } else {
            b.addStatement("$L(reader, _slot, msg, _oneofs)", methodName);
        }
    }

    static void emitSlotSwitch(
        CodeBlock.Builder b,
        List<Slot> slots,
        JsonMessagePlan plan,
        ReadMode mode,
        boolean useRepeatedHelpers,
        JsonReadMode ioMode) {
        b.beginControlFlow("switch (_slot)");
        for (Slot slot : slots) {
            b.beginControlFlow("case $L ->", slot.index());
            emitSlotDecode(b, slot, plan, mode, useRepeatedHelpers, false, ioMode);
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
        boolean useRepeatedHelpers,
        boolean inSpeculative,
        JsonReadMode ioMode) {
        if (slot.isOneof()) {
            emitOneofDecode(b, slot, plan, mode, inSpeculative, ioMode);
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
            case SCALAR -> store(b, field, mode, wrapOptional(field, readScalar(field, ioMode)));
            case ENUM -> {
                EnumModel enumModel = field.enumModel;
                b.addStatement("$T _e = $L(reader)", enumType(enumModel), ioMode.enumMethod(enumModel));
                b.beginControlFlow("if (_e != null)");
                store(b, field, mode, wrapOptional(field, "_e"));
                b.endControlFlow();
            }
            case MESSAGE -> store(b, field, mode,
                wrapOptional(field, ioMode.readMessageExpr(field)));
            case REPEATED -> emitRepeatedSlot(b, field, plan, mode, useRepeatedHelpers, ioMode);
            case MAP -> {
                if (!mode.usesLocals() && reusableExactClass(field) != null) {
                    store(b, field, mode,
                        CodeBlock.of("$L(reader, $L)", ioMode.mapMethod(field), field.accessOn("msg")));
                } else {
                    store(b, field, mode, CodeBlock.of("$L(reader)", ioMode.mapMethod(field)));
                }
            }
            case ONEOF -> throw new IllegalStateException("oneof field must be represented as case slots");
        }
    }

    private static void emitRepeatedSlot(
        CodeBlock.Builder b,
        FieldModel field,
        JsonMessagePlan plan,
        ReadMode mode,
        boolean useRepeatedHelpers,
        JsonReadMode ioMode) {
        RepeatedPlan rp = plan.repeatedPlan(field);
        if (rp.hasPrimitiveBatch()) {
            emitPrimitiveBatchRead(b, field, rp, mode);
            return;
        }
        if (useRepeatedHelpers) {
            if (!mode.usesLocals() && reusableExactClass(field) != null) {
                store(b, field, mode,
                    CodeBlock.of("$L(reader, $L)", ioMode.repeatedMethod(field), field.accessOn("msg")));
            } else {
                store(b, field, mode, CodeBlock.of("$L(reader)", ioMode.repeatedMethod(field)));
            }
        } else {
            emitRepeatedDecodeBody(b, field, plan, mode, false, ioMode);
        }
    }

    private static void emitPrimitiveBatchRead(
        CodeBlock.Builder b, FieldModel field, RepeatedPlan rp, ReadMode mode) {
        PrimitiveBatchOp op = rp.primitiveBatchOp();
        if (field.array) {
            store(b, field, mode,
                CodeBlock.of("$T.$L(reader).$L()", JSON_SPI, op.readMethod(), op.listSpec().toArray()));
            return;
        }
        if (mode.usesLocals()) {
            store(b, field, mode, CodeBlock.of("$T.$L(reader)", JSON_SPI, op.readMethod()));
            return;
        }
        ClassName primType = primitiveListType(op.listSpec());
        b.addStatement("$T _cur = $L", javaType(field), field.accessOn("msg"));
        if (rp.concretePrimitiveList()) {
            store(b, field, mode, CodeBlock.of(
                "$T.$L(reader, _cur != null && _cur.getClass() == $T.class && _cur.isEmpty() ? _cur : null)",
                JSON_SPI, op.readMethod(), primType));
        } else {
            store(b, field, mode, CodeBlock.of(
                "$T.$L(reader, _cur != null && _cur.getClass() == $T.class && _cur.isEmpty() ? ($T) _cur : null)",
                JSON_SPI, op.readMethod(), primType, primType));
        }
    }

    static void emitRepeatedReadHelpers(
        TypeSpec.Builder type, JsonMessagePlan plan, boolean pojo, JsonReadMode ioMode) {
        for (FieldModel field : plan.model().fields) {
            if (field.kind != FieldKind.REPEATED
                || plan.fieldAdapter(field) != null
                || plan.repeatedPlan(field).hasPrimitiveBatch()) {
                continue;
            }
            boolean reusable = pojo && reusableExactClass(field) != null;
            CodeBlock.Builder b = CodeBlock.builder();
            emitRepeatedDecodeBody(b, field, plan, null, reusable, ioMode);
            MethodSpec.Builder m = MethodSpec.methodBuilder(ioMode.repeatedMethod(field))
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                .returns(javaType(field))
                .addParameter(JSON_READER, "reader");
            if (reusable) {
                m.addParameter(javaType(field), "_target");
            }
            type.addMethod(m.addCode(b.build()).build());
        }
    }

    private static void emitRepeatedDecodeBody(
        CodeBlock.Builder b,
        FieldModel field,
        JsonMessagePlan plan,
        ReadMode mode,
        boolean hasTargetParam,
        JsonReadMode ioMode) {
        b.addStatement("$L", ioMode.spiCall("beginArray"));
        JsonAdapterRef elemAdapter = plan.elementAdapter(field);
        if (elemAdapter != null) {
            if (field.array) {
                b.addStatement("$T _arr = new $T<>()",
                    ParameterizedTypeName.get(ARRAY_LIST, boxedType(field.element)), ARRAY_LIST);
                b.beginControlFlow("while ($L)", ioMode.spiCall("nextElement"));
                emitJsonAdapterRead(b, elemAdapter, "_v", "field " + field.name);
                b.addStatement("_arr.add(_v)");
                b.endControlFlow();
                b.addStatement("$L", ioMode.spiCall("endArray"));
                emitRepeatedResult(b, field, mode,
                    CodeBlock.of("_arr.toArray($T[]::new)", javaType(field.element)));
                return;
            }
            emitInitRepeatedList(b, field, mode, hasTargetParam);
            b.beginControlFlow("while ($L)", ioMode.spiCall("nextElement"));
            emitJsonAdapterRead(b, elemAdapter, "_v", "field " + field.name);
            b.addStatement("_list.add(_v)");
            b.endControlFlow();
            b.addStatement("$L", ioMode.spiCall("endArray"));
            emitRepeatedResult(b, field, mode, CodeBlock.of("_list"));
            return;
        }
        if (field.array) {
            b.addStatement("$T _arr = new $T<>()", arrayBuilderType(field), ARRAY_LIST);
            b.beginControlFlow("while ($L)", ioMode.spiCall("nextElement"));
            emitElementAdd(b, field.element, "_arr", ioMode);
            b.endControlFlow();
            b.addStatement("$L", ioMode.spiCall("endArray"));
            emitRepeatedResult(b, field, mode, toArray(field, "_arr"));
            return;
        }
        emitInitRepeatedList(b, field, mode, hasTargetParam);
        b.beginControlFlow("while ($L)", ioMode.spiCall("nextElement"));
        emitElementAdd(b, field.element, "_list", ioMode);
        b.endControlFlow();
        b.addStatement("$L", ioMode.spiCall("endArray"));
        emitRepeatedResult(b, field, mode, CodeBlock.of("_list"));
    }

    private static void emitInitRepeatedList(
        CodeBlock.Builder b, FieldModel field, ReadMode mode, boolean hasTargetParam) {
        ClassName exactClass = (hasTargetParam || (mode != null && !mode.usesLocals()))
            ? reusableExactClass(field)
            : null;
        if (exactClass == null) {
            b.addStatement("$T _list = $L", javaType(field), newImpl(field));
            return;
        }
        if (!hasTargetParam) {
            b.addStatement("$T _target = $L", javaType(field), field.accessOn("msg"));
        }
        b.addStatement(
            "$T _list = _target != null && _target.getClass() == $T.class && _target.isEmpty() ? _target : $L",
            javaType(field), exactClass, newImpl(field));
    }

    private static void emitRepeatedResult(
        CodeBlock.Builder b, FieldModel field, ReadMode mode, CodeBlock expr) {
        if (mode == null) {
            b.addStatement("return $L", expr);
        } else {
            store(b, field, mode, expr);
        }
    }

    private static void emitElementAdd(
        CodeBlock.Builder b, FieldModel element, String targetVar, JsonReadMode ioMode) {
        switch (element.kind) {
            case ENUM -> {
                EnumModel enumModel = element.enumModel;
                b.addStatement("$T _e = $L(reader)", enumType(enumModel), ioMode.enumMethod(enumModel));
                if (enumModel.unrecognized != null) {
                    b.beginControlFlow("if (_e != null && _e != $L)",
                        enumConstant(enumModel, enumModel.unrecognized));
                } else {
                    b.beginControlFlow("if (_e != null)");
                }
                b.addStatement("$L.add(_e)", targetVar);
                b.endControlFlow();
            }
            case MESSAGE -> b.addStatement("$L.add($L)", targetVar, ioMode.readMessageExpr(element));
            default -> b.addStatement("$L.add($L)", targetVar, readScalar(element, ioMode));
        }
    }

    private static void emitOneofDecode(
        CodeBlock.Builder b,
        Slot slot,
        JsonMessagePlan plan,
        ReadMode mode,
        boolean inSpeculative,
        JsonReadMode ioMode) {
        FieldModel field = slot.field();
        OneofCaseModel c = slot.oneofCase();
        int oneofCount = plan.oneofCount();
        JsonAdapterRef caseAdapter = plan.oneofCaseAdapter(c);
        if (caseAdapter != null) {
            emitOneofCheckAndSet(b, slot, mode, oneofCount, inSpeculative);
            emitJsonAdapterRead(b, caseAdapter, "_v", "oneof case " + c.exportName());
            store(b, field, mode,
                c.accessor == null
                    ? CodeBlock.of("_v")
                    : CodeBlock.of("new $T(_v)", oneofCaseType(c)));
            return;
        }
        if (c.empty()) {
            emitOneofCheckAndSet(b, slot, mode, oneofCount, inSpeculative);
            b.addStatement("$L", ioMode.spiCall("beginObject"));
            b.beginControlFlow("while ($L)", ioMode.spiCall("nextField"));
            b.beginControlFlow("if (reader.options().ignoreUnknownFields())");
            b.addStatement("reader.skipValue()");
            b.nextControlFlow("else");
            b.addStatement("throw $T.decodeError(\"unknown JSON field '\" + $L + \"'\")",
                PROTO_EXCEPTION, ioMode.spiCall("fieldName"));
            b.endControlFlow();
            b.endControlFlow();
            b.addStatement("$L", ioMode.spiCall("endObject"));
            store(b, field, mode, CodeBlock.of("new $T()", oneofCaseType(c)));
            return;
        }
        if (c.selfMessage) {
            emitOneofCheckAndSet(b, slot, mode, oneofCount, inSpeculative);
            store(b, field, mode, ioMode.readMessageExpr(c.payload));
            return;
        }
        if (c.payload.kind == FieldKind.MESSAGE) {
            emitOneofCheckAndSet(b, slot, mode, oneofCount, inSpeculative);
            store(b, field, mode,
                CodeBlock.of("new $T($L)", oneofCaseType(c), ioMode.readMessageExpr(c.payload)));
            return;
        }
        if (c.payload.kind == FieldKind.ENUM) {
            EnumModel enumModel = c.payload.enumModel;
            b.addStatement("$T _e = $L(reader)", enumType(enumModel), ioMode.enumMethod(enumModel));
            b.beginControlFlow("if (_e != null)");
            emitOneofCheckAndSet(b, slot, mode, oneofCount, inSpeculative);
            store(b, field, mode,
                c.accessor == null
                    ? CodeBlock.of("_e")
                    : CodeBlock.of("new $T(_e)", oneofCaseType(c)));
            b.endControlFlow();
            return;
        }
        emitOneofCheckAndSet(b, slot, mode, oneofCount, inSpeculative);
        CodeBlock read = readScalar(c.payload, ioMode);
        store(b, field, mode,
            c.accessor == null ? read : CodeBlock.of("new $T($L)", oneofCaseType(c), read));
    }

    private static void emitOneofCheckAndSet(
        CodeBlock.Builder b, Slot slot, ReadMode mode, int oneofCount, boolean inSpeculative) {
        int oneofIndex = slot.oneofIndex();
        if (inSpeculative) {
            if (oneofIndex == 0) {
                b.addStatement("_oneofs |= 1L");
            } else {
                b.addStatement("_oneofs |= 1L << $L", oneofIndex);
            }
            return;
        }
        String oneofsRef = mode == ReadMode.LOCALS_SPLIT ? "_s._oneofs" : "_oneofs";
        String msg = "multiple fields set for oneof '" + slot.field().exportName() + "'";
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

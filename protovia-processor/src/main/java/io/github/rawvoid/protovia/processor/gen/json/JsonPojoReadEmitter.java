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
import com.palantir.javapoet.CodeBlock;
import com.palantir.javapoet.MethodSpec;
import com.palantir.javapoet.TypeName;
import com.palantir.javapoet.TypeSpec;
import io.github.rawvoid.protovia.processor.gen.EmitSupport;
import io.github.rawvoid.protovia.processor.gen.ReadMode;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.Slot;
import io.github.rawvoid.protovia.processor.model.AccessKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;

import javax.lang.model.element.Modifier;
import java.util.List;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.UNKNOWN_FIELDS;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.newImpl;
import static io.github.rawvoid.protovia.processor.gen.json.JsonFieldReadEmitter.emitReadLoop;
import static io.github.rawvoid.protovia.processor.gen.json.JsonFieldReadEmitter.emitReadLoopBody;
import static io.github.rawvoid.protovia.processor.gen.json.JsonFieldReadEmitter.emitRepeatedReadHelpers;
import static io.github.rawvoid.protovia.processor.gen.json.JsonFieldReadEmitter.emitSlotSwitch;
import static io.github.rawvoid.protovia.processor.gen.json.JsonFieldReadEmitter.emitSpeculativeBody;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_READER;
import static io.github.rawvoid.protovia.processor.gen.json.JsonReadEmitter.chunkCollections;
import static io.github.rawvoid.protovia.processor.gen.json.JsonReadEmitter.emitReadPrologue;
import static io.github.rawvoid.protovia.processor.gen.json.JsonReadEmitter.readFromSpec;

/**
 * Emits {@code readFrom} and split helpers for mutable POJO messages from a
 * {@link JsonMessagePlan}, mirroring
 * {@link io.github.rawvoid.protovia.processor.gen.wire.WirePojoReadEmitter}.
 *
 * @author Rawvoid
 */
final class JsonPojoReadEmitter {

    /**
     * Minimum POJO slot count above which the unsplit {@code switch (_slot)} is outlined from the
     * {@code while (reader.nextField())} loop into a dedicated {@code _readSlot} helper. At
     * {@code >= 25} slots, {@code _readSlot} exceeds HotSpot C2's {@code FreqInlineSize} (325 B)
     * even for minimal scalar fields, preventing C2 from re-inlining the switch into the field
     * loop while keeping the loop frame small and register-spill-free.
     */
    static final int SLOT_OUTLINE_THRESHOLD = 24;

    private JsonPojoReadEmitter() {
    }

    static void emit(TypeSpec.Builder type, JsonMessagePlan plan) {
        if (plan.splitRead()) {
            emitPojoSplit(type, plan);
        } else {
            emitPojoUnsplit(type, plan);
        }
    }

    private static void emitPojoUnsplit(TypeSpec.Builder type, JsonMessagePlan plan) {
        MessageModel model = plan.model();
        TypeName msgType = plan.msgType();
        int slotCount = plan.slots().size();
        int oneofCount = plan.oneofCount();
        boolean speculate = plan.speculative();
        boolean outlineSlot = slotCount > SLOT_OUTLINE_THRESHOLD;

        for (JsonReadMode ioMode : JsonReadMode.values()) {
            CodeBlock.Builder b = CodeBlock.builder();
            if (speculate) {
                b.addStatement("$T msg = new $T()", msgType, msgType);
                b.addStatement("int _m");
                b.addStatement("long _seen = 0L");
                if (oneofCount > 0) {
                    b.addStatement("long _oneofs = 0L");
                }
                emitSpeculativeBody(b, plan, ReadMode.POJO, ioMode);
            } else {
                emitReadPrologue(b, slotCount, oneofCount, true);
                b.addStatement("$T msg = new $T()", msgType, msgType);
                emitReadLoop(b, plan, ReadMode.POJO, outlineSlot, ioMode);
            }
            for (FieldModel field : plan.collectionFields()) {
                b.beginControlFlow("if ($L == null)", field.accessOn("msg"));
                EmitSupport.assign(b, field, "msg", newImpl(field));
                b.endControlFlow();
            }
            emitPojoUnknownEmpty(b, model);
            b.addStatement("return msg");
            type.addMethod(readFromSpec(msgType, ioMode, b.build()));
            if (speculate) {
                type.addMethod(pojoReadFallback(plan, outlineSlot, ioMode));
            }
            if (outlineSlot) {
                type.addMethod(pojoSlotMethod(
                    ioMode.slotMethod(), plan.slots(), plan, ReadMode.POJO, speculate, ioMode));
            }
            if (speculate) {
                emitRepeatedReadHelpers(type, plan, true, ioMode);
            }
        }
    }

    private static MethodSpec pojoReadFallback(
        JsonMessagePlan plan, boolean outlineSlot, JsonReadMode ioMode) {
        int oneofCount = plan.oneofCount();
        CodeBlock.Builder b = CodeBlock.builder();
        b.addStatement("boolean _ignoreUnknown = reader.options().ignoreUnknownFields()");
        emitReadLoopBody(b, plan, ReadMode.POJO, true, outlineSlot, ioMode);
        b.addStatement("$L", ioMode.spiCall("endObject"));
        MethodSpec.Builder m = MethodSpec.methodBuilder(ioMode.fallbackMethod())
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.VOID)
            .addParameter(JSON_READER, "reader")
            .addParameter(plan.msgType(), "msg")
            .addParameter(TypeName.LONG, "_seen");
        if (oneofCount > 0) {
            m.addParameter(TypeName.LONG, "_oneofs");
        }
        return m.addCode(b.build()).build();
    }

    private static void emitPojoSplit(TypeSpec.Builder type, JsonMessagePlan plan) {
        MessageModel model = plan.model();
        TypeName msgType = plan.msgType();
        int slotCount = plan.slots().size();
        int oneofCount = plan.oneofCount();
        List<List<Slot>> chunks = plan.readChunks();
        List<List<FieldModel>> collectionChunks = chunkCollections(plan);

        for (JsonReadMode ioMode : JsonReadMode.values()) {
            CodeBlock.Builder b = CodeBlock.builder();
            emitReadPrologue(b, slotCount, oneofCount, true);
            b.addStatement("$T msg = new $T()", msgType, msgType);
            emitReadLoop(b, plan, ReadMode.POJO_SPLIT, ioMode);
            for (int i = 0; i < collectionChunks.size(); i++) {
                b.addStatement("_fillAbsent_$L(msg)", i);
            }
            emitPojoUnknownEmpty(b, model);
            b.addStatement("return msg");
            type.addMethod(readFromSpec(msgType, ioMode, b.build()));

            for (int i = 0; i < chunks.size(); i++) {
                type.addMethod(pojoSlotMethod(
                    ioMode.chunkMethod(i), chunks.get(i), plan, ReadMode.POJO_SPLIT, false, ioMode));
            }
        }
        for (int i = 0; i < collectionChunks.size(); i++) {
            type.addMethod(pojoFillAbsentChunk(i, collectionChunks.get(i), msgType));
        }
    }

    private static MethodSpec pojoSlotMethod(
        String name,
        List<Slot> slots,
        JsonMessagePlan plan,
        ReadMode mode,
        boolean useRepeatedHelpers,
        JsonReadMode ioMode) {
        int oneofCount = plan.oneofCount();
        boolean returnOneofs = oneofCount > 0 && oneofCount <= 64;
        boolean arrayOneofs = oneofCount > 64;
        CodeBlock.Builder b = CodeBlock.builder();
        emitSlotSwitch(b, slots, plan, mode, useRepeatedHelpers, ioMode);
        if (returnOneofs) {
            b.addStatement("return _oneofs");
        }
        MethodSpec.Builder m = MethodSpec.methodBuilder(name)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(returnOneofs ? TypeName.LONG : TypeName.VOID)
            .addParameter(JSON_READER, "reader")
            .addParameter(TypeName.INT, "_slot")
            .addParameter(plan.msgType(), "msg");
        if (returnOneofs) {
            m.addParameter(TypeName.LONG, "_oneofs");
        } else if (arrayOneofs) {
            m.addParameter(ArrayTypeName.of(TypeName.LONG), "_oneofs");
        }
        return m.addCode(b.build()).build();
    }

    private static MethodSpec pojoFillAbsentChunk(int index, List<FieldModel> fields, TypeName msgType) {
        CodeBlock.Builder b = CodeBlock.builder();
        for (FieldModel field : fields) {
            b.beginControlFlow("if ($L == null)", field.accessOn("msg"));
            EmitSupport.assign(b, field, "msg", newImpl(field));
            b.endControlFlow();
        }
        return MethodSpec.methodBuilder("_fillAbsent_" + index)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.VOID)
            .addParameter(msgType, "msg")
            .addCode(b.build())
            .build();
    }

    private static void emitPojoUnknownEmpty(CodeBlock.Builder b, MessageModel model) {
        if (model.unknown == null) {
            return;
        }
        if (model.unknown.accessKind() == AccessKind.FIELD) {
            b.addStatement("$L = $T.EMPTY", model.unknown.accessOn("msg"), UNKNOWN_FIELDS);
        } else {
            b.addStatement("msg.$L($T.EMPTY)", model.unknown.setterName(), UNKNOWN_FIELDS);
        }
    }
}

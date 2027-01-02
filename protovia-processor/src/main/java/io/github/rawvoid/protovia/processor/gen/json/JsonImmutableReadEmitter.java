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
import com.palantir.javapoet.FieldSpec;
import com.palantir.javapoet.MethodSpec;
import com.palantir.javapoet.TypeName;
import com.palantir.javapoet.TypeSpec;
import io.github.rawvoid.protovia.processor.gen.EmitSupport;
import io.github.rawvoid.protovia.processor.gen.ReadMode;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.Slot;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.Names;

import javax.lang.model.element.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.GENERATED;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.OPTIONAL;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.UNKNOWN_FIELDS;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.defaultValue;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.javaType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.newImpl;
import static io.github.rawvoid.protovia.processor.gen.json.JsonFieldReadEmitter.emitReadLoop;
import static io.github.rawvoid.protovia.processor.gen.json.JsonFieldReadEmitter.emitRepeatedReadHelpers;
import static io.github.rawvoid.protovia.processor.gen.json.JsonFieldReadEmitter.emitSlotSwitch;
import static io.github.rawvoid.protovia.processor.gen.json.JsonFieldReadEmitter.emitSpeculativeBody;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_READER;
import static io.github.rawvoid.protovia.processor.gen.json.JsonReadEmitter.bitsetWords;
import static io.github.rawvoid.protovia.processor.gen.json.JsonReadEmitter.chunkCollections;
import static io.github.rawvoid.protovia.processor.gen.json.JsonReadEmitter.emitReadPrologue;
import static io.github.rawvoid.protovia.processor.gen.json.JsonReadEmitter.readFromSpec;

/**
 * Emits {@code readFrom} and split helpers for records, {@code @ProtoCreator}, and
 * {@code @ProtoBuilder} messages from a {@link JsonMessagePlan}, mirroring
 * {@link io.github.rawvoid.protovia.processor.gen.wire.WireImmutableReadEmitter}.
 *
 * @author Rawvoid
 */
final class JsonImmutableReadEmitter {

    private static final String STATE_CLASS_NAME = "_ReadState";

    private JsonImmutableReadEmitter() {
    }

    static void emit(TypeSpec.Builder type, JsonMessagePlan plan) {
        if (plan.splitRead()) {
            emitImmutableSplit(type, plan);
        } else {
            emitImmutableUnsplit(type, plan);
        }
    }

    private static void emitImmutableUnsplit(TypeSpec.Builder type, JsonMessagePlan plan) {
        MessageModel model = plan.model();
        TypeName msgType = plan.msgType();
        int slotCount = plan.slots().size();
        int oneofCount = plan.oneofCount();
        boolean speculate = plan.speculative();

        for (JsonReadMode ioMode : JsonReadMode.values()) {
            CodeBlock.Builder b = CodeBlock.builder();
            if (speculate) {
                b.addStatement("int _m");
                b.addStatement("long _seen = 0L");
                if (oneofCount > 0) {
                    b.addStatement("long _oneofs = 0L");
                }
                emitImmutableLocalInits(b, model);
                emitSpeculativeBody(b, plan, ReadMode.LOCALS, ioMode);
            } else {
                emitReadPrologue(b, slotCount, oneofCount, true);
                emitImmutableLocalInits(b, model);
                emitReadLoop(b, plan, ReadMode.LOCALS, ioMode);
            }
            for (FieldModel field : plan.collectionFields()) {
                b.beginControlFlow("if ($L == null)", field.localName);
                b.addStatement("$L = $L", field.localName, newImpl(field));
                b.endControlFlow();
            }
            instantiate(b, model, false);
            type.addMethod(readFromSpec(msgType, ioMode, b.build()));
            if (speculate) {
                emitRepeatedReadHelpers(type, plan, false, ioMode);
            }
        }
    }

    private static void emitImmutableSplit(TypeSpec.Builder type, JsonMessagePlan plan) {
        MessageModel model = plan.model();
        TypeName msgType = plan.msgType();
        int slotCount = plan.slots().size();
        int oneofCount = plan.oneofCount();
        ClassName stateType = plan.codecType().nestedClass(STATE_CLASS_NAME);
        type.addType(buildReadStateType(model, oneofCount));

        List<List<String>> optionalInitChunks = chunkOptionalLocals(model);
        List<List<Slot>> chunks = plan.readChunks();
        List<List<FieldModel>> collectionChunks = chunkCollections(plan);

        for (JsonReadMode ioMode : JsonReadMode.values()) {
            CodeBlock.Builder b = CodeBlock.builder();
            emitReadPrologue(b, slotCount, oneofCount, false);
            b.addStatement("$T _s = new $T()", stateType, stateType);
            if (oneofCount > 64) {
                b.addStatement("_s._oneofs = new long[$L]", bitsetWords(oneofCount));
            }
            for (int i = 0; i < optionalInitChunks.size(); i++) {
                b.addStatement("_initState_$L(_s)", i);
            }
            emitReadLoop(b, plan, ReadMode.LOCALS_SPLIT, ioMode);
            for (int i = 0; i < collectionChunks.size(); i++) {
                b.addStatement("_fillAbsent_$L(_s)", i);
            }
            instantiate(b, model, true);
            type.addMethod(readFromSpec(msgType, ioMode, b.build()));

            for (int i = 0; i < chunks.size(); i++) {
                type.addMethod(immutableReadChunk(i, chunks.get(i), plan, stateType, ioMode));
            }
        }
        for (int i = 0; i < optionalInitChunks.size(); i++) {
            type.addMethod(immutableInitStateChunk(i, optionalInitChunks.get(i), stateType));
        }
        for (int i = 0; i < collectionChunks.size(); i++) {
            type.addMethod(immutableFillAbsentChunk(i, collectionChunks.get(i), stateType));
        }
    }

    private static TypeSpec buildReadStateType(MessageModel model, int oneofCount) {
        TypeSpec.Builder state = TypeSpec.classBuilder(STATE_CLASS_NAME)
            .addAnnotation(GENERATED)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC, Modifier.FINAL);
        if (model.record) {
            for (MessageModel.RecordComponentModel component : model.recordComponents) {
                if (component.field() == null) {
                    continue;
                }
                state.addField(FieldSpec.builder(
                    javaType(component.type()), Names.safeLocal(component.name())).build());
            }
        } else {
            for (FieldModel field : model.fields) {
                state.addField(FieldSpec.builder(javaType(field), field.localName).build());
            }
        }
        if (oneofCount > 0 && oneofCount <= 64) {
            state.addField(FieldSpec.builder(TypeName.LONG, "_oneofs").build());
        } else if (oneofCount > 64) {
            state.addField(FieldSpec.builder(ArrayTypeName.of(TypeName.LONG), "_oneofs").build());
        }
        return state.build();
    }

    private static void emitImmutableLocalInits(CodeBlock.Builder b, MessageModel model) {
        if (model.record) {
            for (MessageModel.RecordComponentModel component : model.recordComponents) {
                FieldModel field = component.field();
                if (field == null) {
                    continue;
                }
                String local = Names.safeLocal(component.name());
                if (field.isCollection()) {
                    b.addStatement("$T $L = null", javaType(component.type()), local);
                } else {
                    b.addStatement("$T $L = $L",
                        javaType(component.type()), local, defaultValue(component.type()));
                }
            }
            return;
        }
        for (FieldModel field : model.fields) {
            if (field.isCollection()) {
                b.addStatement("$T $L = null", javaType(field), field.localName);
            } else {
                b.addStatement("$T $L = $L", javaType(field), field.localName, defaultValue(field.javaType));
            }
        }
    }

    private static MethodSpec immutableInitStateChunk(
        int index, List<String> optionalLocals, ClassName stateType) {
        CodeBlock.Builder b = CodeBlock.builder();
        for (String local : optionalLocals) {
            b.addStatement("_s.$L = $T.empty()", local, OPTIONAL);
        }
        return MethodSpec.methodBuilder("_initState_" + index)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.VOID)
            .addParameter(stateType, "_s")
            .addCode(b.build())
            .build();
    }

    private static MethodSpec immutableReadChunk(
        int index, List<Slot> chunk, JsonMessagePlan plan, ClassName stateType, JsonReadMode ioMode) {
        CodeBlock.Builder b = CodeBlock.builder();
        emitSlotSwitch(b, chunk, plan, ReadMode.LOCALS_SPLIT, false, ioMode);
        return MethodSpec.methodBuilder(ioMode.chunkMethod(index))
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.VOID)
            .addParameter(JSON_READER, "reader")
            .addParameter(TypeName.INT, "_slot")
            .addParameter(stateType, "_s")
            .addCode(b.build())
            .build();
    }

    private static MethodSpec immutableFillAbsentChunk(
        int index, List<FieldModel> fields, ClassName stateType) {
        CodeBlock.Builder b = CodeBlock.builder();
        for (FieldModel field : fields) {
            b.beginControlFlow("if (_s.$L == null)", field.localName);
            b.addStatement("_s.$L = $L", field.localName, newImpl(field));
            b.endControlFlow();
        }
        return MethodSpec.methodBuilder("_fillAbsent_" + index)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.VOID)
            .addParameter(stateType, "_s")
            .addCode(b.build())
            .build();
    }

    private static List<List<String>> chunkOptionalLocals(MessageModel model) {
        List<String> optionalLocals = new ArrayList<>();
        if (model.record) {
            for (MessageModel.RecordComponentModel component : model.recordComponents) {
                FieldModel field = component.field();
                if (field != null && field.javaOptional) {
                    optionalLocals.add(Names.safeLocal(component.name()));
                }
            }
        } else {
            for (FieldModel field : model.fields) {
                if (field.javaOptional) {
                    optionalLocals.add(field.localName);
                }
            }
        }
        return optionalLocals.isEmpty() ? List.of() : EmitSupport.chunkList(optionalLocals);
    }

    private static void instantiate(CodeBlock.Builder b, MessageModel model, boolean splitLocals) {
        Map<String, MessageModel.RecordComponentModel> recordByLocal = recordComponentsByLocal(model);
        EmitSupport.instantiate(
            b,
            model,
            (localName, unknown) -> slotExpr(localName, unknown, recordByLocal, splitLocals));
    }

    private static Map<String, MessageModel.RecordComponentModel> recordComponentsByLocal(MessageModel model) {
        if (!model.record || model.recordComponents.isEmpty()) {
            return Map.of();
        }
        Map<String, MessageModel.RecordComponentModel> map = new HashMap<>(model.recordComponents.size() * 2);
        for (MessageModel.RecordComponentModel component : model.recordComponents) {
            map.put(Names.safeLocal(component.name()), component);
        }
        return map;
    }

    private static CodeBlock slotExpr(
        String localName,
        boolean unknown,
        Map<String, MessageModel.RecordComponentModel> recordByLocal,
        boolean splitLocals) {
        if (unknown) {
            return CodeBlock.of("$T.EMPTY", UNKNOWN_FIELDS);
        }
        MessageModel.RecordComponentModel component = recordByLocal.get(localName);
        if (component != null && component.field() == null) {
            return defaultValue(component.type());
        }
        return CodeBlock.of("$L", splitLocals ? "_s." + localName : localName);
    }
}

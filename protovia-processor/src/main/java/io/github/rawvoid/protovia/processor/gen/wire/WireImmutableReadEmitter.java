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

import com.palantir.javapoet.ClassName;
import com.palantir.javapoet.CodeBlock;
import com.palantir.javapoet.FieldSpec;
import com.palantir.javapoet.MethodSpec;
import com.palantir.javapoet.TypeName;
import com.palantir.javapoet.TypeSpec;
import io.github.rawvoid.protovia.processor.gen.EmitSupport;
import io.github.rawvoid.protovia.processor.gen.ReadMode;
import io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan.WireFieldPlan;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.Names;

import javax.lang.model.element.Modifier;
import java.util.ArrayList;
import java.util.List;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.GENERATED;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.UNKNOWN_FIELDS;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.arrayBuilderType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.defaultValue;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.javaType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.newImpl;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.toArray;
import static io.github.rawvoid.protovia.processor.gen.wire.WireFieldReadEmitter.emitSpecSteps;
import static io.github.rawvoid.protovia.processor.gen.wire.WireFieldReadEmitter.readCases;
import static io.github.rawvoid.protovia.processor.gen.wire.WireFieldReadEmitter.readLoop;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.PROTO_READER;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.UNKNOWN_FIELDS_BUILDER;
import static io.github.rawvoid.protovia.processor.gen.wire.WireReadEmitter.arrayBuilderRef;
import static io.github.rawvoid.protovia.processor.gen.wire.WireReadEmitter.arrayBuilderVar;
import static io.github.rawvoid.protovia.processor.gen.wire.WireReadEmitter.finalizeArrayBuilders;
import static io.github.rawvoid.protovia.processor.gen.wire.WireReadEmitter.initArrayBuilders;
import static io.github.rawvoid.protovia.processor.gen.wire.WireReadEmitter.mergeFromSpec;
import static io.github.rawvoid.protovia.processor.gen.wire.WireReadEmitter.readFromSpec;

/**
 * Emits {@code readFrom}, {@code mergeFrom}, and split helpers for records, {@code @ProtoCreator},
 * and {@code @ProtoBuilder} messages from a {@link WireMessagePlan}.
 *
 * @author Rawvoid
 */
final class WireImmutableReadEmitter {

    private WireImmutableReadEmitter() {
    }

    static void emit(TypeSpec.Builder type, WireMessagePlan plan) {
        if (plan.splitRead()) {
            emitLocalsSplit(type, plan);
        } else if (plan.speculativeImmutable()) {
            type.addMethod(readFromLocalsSpeculative(plan));
            type.addMethod(mergeFromLocals(plan, true));
        } else {
            type.addMethod(mergeFromLocals(plan, false));
        }
    }

    private static MethodSpec readFromLocalsSpeculative(WireMessagePlan plan) {
        MessageModel model = plan.model();
        CodeBlock.Builder b = CodeBlock.builder();
        if (model.record) {
            for (MessageModel.RecordComponentModel component : model.recordComponents) {
                recordComponentFreshInit(b, model, component);
            }
        } else {
            for (FieldModel field : model.fields) {
                fieldLocalFreshInit(b, field);
            }
            if (model.unknown != null) {
                b.addStatement("$T _ub = null", UNKNOWN_FIELDS_BUILDER);
            }
        }
        emitSpecSteps(b, plan, ReadMode.LOCALS, true, false);
        b.beginControlFlow("if (reader.remaining() > 0)");
        readLoop(b, plan, ReadMode.LOCALS, false);
        b.endControlFlow();
        EmitSupport.instantiate(
            b,
            model,
            (localName, unknown) -> unknown
                ? CodeBlock.of("_ub == null ? $T.EMPTY : _ub.build()", UNKNOWN_FIELDS)
                : CodeBlock.of("$L", localName));
        return readFromSpec(plan.msgType(), b.build());
    }

    private static MethodSpec mergeFromLocals(WireMessagePlan plan, boolean delegateNullToReadFrom) {
        MessageModel model = plan.model();
        CodeBlock.Builder b = CodeBlock.builder();
        if (delegateNullToReadFrom) {
            b.beginControlFlow("if (existing == null)");
            b.addStatement("return readFrom(reader)");
            b.endControlFlow();
        }
        if (model.record) {
            for (MessageModel.RecordComponentModel component : model.recordComponents) {
                recordComponentInit(b, model, component);
            }
        } else {
            for (FieldModel field : model.fields) {
                fieldLocalInit(b, field);
            }
            if (model.unknown != null) {
                unknownLocalInit(b, model);
            }
        }
        initArrayBuilders(b, plan);
        readLoop(b, plan, ReadMode.LOCALS);
        finalizeArrayBuilders(b, plan, ReadMode.LOCALS, null);
        if (model.unknown != null) {
            b.addStatement(
                "$T $L = _ub != null ? _ub.build() : (_existingUnknown != null ? _existingUnknown : $T.EMPTY)",
                UNKNOWN_FIELDS, model.unknown.localName(), UNKNOWN_FIELDS);
        }
        instantiate(b, model, false);
        return mergeFromSpec(plan.msgType(), b.build());
    }

    private static void emitLocalsSplit(TypeSpec.Builder type, WireMessagePlan plan) {
        MessageModel model = plan.model();
        TypeName msgType = plan.msgType();
        ClassName stateType = plan.codecType().nestedClass("_ReadState");
        List<WireFieldPlan> arrayFields = plan.arrayFields();

        TypeSpec.Builder state = TypeSpec.classBuilder("_ReadState")
            .addAnnotation(GENERATED)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC, Modifier.FINAL);
        if (model.record) {
            for (MessageModel.RecordComponentModel component : model.recordComponents) {
                if (model.unknown != null && component.name().equals(model.unknown.name())) {
                    continue;
                }
                state.addField(
                    FieldSpec.builder(javaType(component.type()), Names.safeLocal(component.name())).build());
            }
        } else {
            for (FieldModel field : model.fields) {
                state.addField(FieldSpec.builder(javaType(field), field.localName).build());
            }
        }
        for (WireFieldPlan fp : arrayFields) {
            FieldModel field = fp.field();
            state.addField(FieldSpec.builder(arrayBuilderType(field), arrayBuilderVar(field)).build());
        }
        if (model.unknown != null) {
            state.addField(FieldSpec.builder(UNKNOWN_FIELDS, "_existingUnknown").build());
            state.addField(FieldSpec.builder(UNKNOWN_FIELDS_BUILDER, "_ub").build());
        }
        type.addType(state.build());

        List<MethodSpec> initMethods = buildStateInitMethods(model, msgType, stateType);
        List<List<WireFieldPlan>> chunks = plan.readChunks();
        List<List<WireFieldPlan>> arrayChunks = arrayFields.isEmpty()
            ? List.of()
            : EmitSupport.chunkList(arrayFields);

        CodeBlock.Builder b = CodeBlock.builder();
        b.addStatement("$T _s = new $T()", stateType, stateType);
        for (int i = 0; i < initMethods.size(); i++) {
            b.addStatement("_initState_$L(_s, existing)", i);
        }
        if (model.unknown != null) {
            b.addStatement("_s._existingUnknown = existing != null ? $L : null",
                model.unknown.accessOn("existing"));
        }
        b.addStatement("int _tag");
        b.beginControlFlow("while ((_tag = reader.readTag()) != 0)");
        for (int i = 0; i < chunks.size(); i++) {
            b.beginControlFlow("if (_readChunk_$L(reader, _tag, _s))", i);
            b.addStatement("continue");
            b.endControlFlow();
        }
        if (model.unknown != null) {
            b.beginControlFlow("if (_s._ub == null)");
            b.addStatement("_s._ub = $T.builder(_s._existingUnknown)", UNKNOWN_FIELDS);
            b.endControlFlow();
            b.addStatement("_s._ub.merge(reader)");
        } else {
            b.addStatement("reader.skipField()");
        }
        b.endControlFlow();
        for (int i = 0; i < arrayChunks.size(); i++) {
            b.addStatement("_finalizeArrays_$L(_s)", i);
        }
        if (model.unknown != null) {
            b.addStatement(
                "$T $L = _s._ub != null ? _s._ub.build() "
                    + ": (_s._existingUnknown != null ? _s._existingUnknown : $T.EMPTY)",
                UNKNOWN_FIELDS, model.unknown.localName(), UNKNOWN_FIELDS);
        }
        instantiate(b, model, true);
        type.addMethod(mergeFromSpec(msgType, b.build()));

        initMethods.forEach(type::addMethod);
        for (int i = 0; i < chunks.size(); i++) {
            type.addMethod(localsReadChunk(i, chunks.get(i), plan, stateType));
        }
        for (int i = 0; i < arrayChunks.size(); i++) {
            type.addMethod(localsFinalizeArraysChunk(i, arrayChunks.get(i), stateType));
        }
    }

    private static List<MethodSpec> buildStateInitMethods(
        MessageModel model, TypeName msgType, ClassName stateType) {
        List<MethodSpec> methods = new ArrayList<>();
        if (model.record) {
            List<MessageModel.RecordComponentModel> components = new ArrayList<>();
            for (MessageModel.RecordComponentModel component : model.recordComponents) {
                if (model.unknown != null && component.name().equals(model.unknown.name())) {
                    continue;
                }
                components.add(component);
            }
            List<List<MessageModel.RecordComponentModel>> chunks = EmitSupport.chunkList(components);
            for (int i = 0; i < chunks.size(); i++) {
                CodeBlock.Builder b = CodeBlock.builder();
                for (MessageModel.RecordComponentModel component : chunks.get(i)) {
                    String target = "_s." + Names.safeLocal(component.name());
                    String fromExisting = "existing." + component.name() + "()";
                    FieldModel field = component.field();
                    if (field != null && field.isCollection()) {
                        assignCollectionState(b, field, target, fromExisting);
                    } else {
                        b.addStatement("$L = existing != null ? $L : $L",
                            target, fromExisting, defaultValue(component.type()));
                    }
                }
                methods.add(stateInitMethodSpec(i, stateType, msgType, b.build()));
            }
        } else {
            List<List<FieldModel>> chunks = EmitSupport.chunkList(model.fields);
            for (int i = 0; i < chunks.size(); i++) {
                CodeBlock.Builder b = CodeBlock.builder();
                for (FieldModel field : chunks.get(i)) {
                    String target = "_s." + field.localName;
                    String fromExisting = field.accessOn("existing");
                    if (field.isCollection()) {
                        assignCollectionState(b, field, target, fromExisting);
                    } else {
                        b.addStatement("$L = existing != null ? $L : $L",
                            target, fromExisting, defaultValue(field.javaType));
                    }
                }
                methods.add(stateInitMethodSpec(i, stateType, msgType, b.build()));
            }
        }
        return methods;
    }

    private static MethodSpec stateInitMethodSpec(
        int index, ClassName stateType, TypeName msgType, CodeBlock body) {
        return MethodSpec.methodBuilder("_initState_" + index)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.VOID)
            .addParameter(stateType, "_s")
            .addParameter(msgType, "existing")
            .addCode(body)
            .build();
    }

    private static void assignCollectionState(
        CodeBlock.Builder b, FieldModel field, String target, String fromExisting) {
        if (field.implCopyConstructor) {
            b.addStatement("$L = existing != null && $L != null ? $L : $L",
                target, fromExisting, newImpl(field, fromExisting), newImpl(field));
            return;
        }
        b.addStatement("$L = $L", target, newImpl(field));
        b.beginControlFlow("if (existing != null && $L != null)", fromExisting);
        if (field.kind == FieldKind.MAP) {
            b.addStatement("$L.putAll($L)", target, fromExisting);
        } else {
            b.addStatement("$L.addAll($L)", target, fromExisting);
        }
        b.endControlFlow();
    }

    private static MethodSpec localsReadChunk(
        int index, List<WireFieldPlan> fields, WireMessagePlan plan, ClassName stateType) {
        CodeBlock.Builder b = CodeBlock.builder();
        b.beginControlFlow("switch (_tag)");
        for (WireFieldPlan fp : fields) {
            readCases(b, fp, ReadMode.LOCALS_SPLIT, plan);
        }
        b.beginControlFlow("default ->");
        b.addStatement("return false");
        b.endControlFlow();
        b.endControlFlow();
        b.addStatement("return true");
        return MethodSpec.methodBuilder("_readChunk_" + index)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.BOOLEAN)
            .addParameter(PROTO_READER, "reader")
            .addParameter(TypeName.INT, "_tag")
            .addParameter(stateType, "_s")
            .addCode(b.build())
            .build();
    }

    private static MethodSpec localsFinalizeArraysChunk(
        int index, List<WireFieldPlan> fields, ClassName stateType) {
        CodeBlock.Builder b = CodeBlock.builder();
        for (WireFieldPlan fp : fields) {
            FieldModel field = fp.field();
            String builderVar = arrayBuilderRef(ReadMode.LOCALS_SPLIT, field);
            b.beginControlFlow("if ($L != null)", builderVar);
            b.addStatement("$L = $L", ReadMode.LOCALS_SPLIT.localRef(field), toArray(field, builderVar));
            b.endControlFlow();
        }
        return MethodSpec.methodBuilder("_finalizeArrays_" + index)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.VOID)
            .addParameter(stateType, "_s")
            .addCode(b.build())
            .build();
    }

    private static void instantiate(CodeBlock.Builder b, MessageModel model, boolean splitLocals) {
        EmitSupport.instantiate(
            b,
            model,
            (localName, unknown) -> CodeBlock.of("$L", splitLocals && !unknown ? "_s." + localName : localName));
    }

    private static void fieldLocalFreshInit(CodeBlock.Builder b, FieldModel field) {
        if (field.isCollection()) {
            b.addStatement("$T $L = $L", javaType(field), field.localName, newImpl(field));
            return;
        }
        b.addStatement("$T $L = $L", javaType(field), field.localName, defaultValue(field.javaType));
    }

    private static void recordComponentFreshInit(
        CodeBlock.Builder b, MessageModel model, MessageModel.RecordComponentModel component) {
        if (model.unknown != null && component.name().equals(model.unknown.name())) {
            b.addStatement("$T _ub = null", UNKNOWN_FIELDS_BUILDER);
            return;
        }
        String local = Names.safeLocal(component.name());
        FieldModel field = component.field();
        if (field != null && field.isCollection()) {
            b.addStatement("$T $L = $L", javaType(component.type()), local, newImpl(field));
            return;
        }
        b.addStatement("$T $L = $L", javaType(component.type()), local, defaultValue(component.type()));
    }

    private static void fieldLocalInit(CodeBlock.Builder b, FieldModel field) {
        String local = field.localName;
        String fromExisting = field.accessOn("existing");
        if (field.isCollection()) {
            initCollectionLocal(b, field, javaType(field), local, fromExisting);
            return;
        }
        b.addStatement("$T $L = existing != null ? $L : $L",
            javaType(field), local, fromExisting, defaultValue(field.javaType));
    }

    private static void recordComponentInit(
        CodeBlock.Builder b, MessageModel model, MessageModel.RecordComponentModel component) {
        String local = Names.safeLocal(component.name());
        String fromExisting = "existing." + component.name() + "()";
        if (model.unknown != null && component.name().equals(model.unknown.name())) {
            b.addStatement("$T _existingUnknown = existing != null ? $L : null", UNKNOWN_FIELDS, fromExisting);
            b.addStatement("$T _ub = null", UNKNOWN_FIELDS_BUILDER);
            return;
        }
        FieldModel field = component.field();
        if (field != null && field.isCollection()) {
            initCollectionLocal(b, field, javaType(component.type()), local, fromExisting);
            return;
        }
        b.addStatement("$T $L = existing != null ? $L : $L",
            javaType(component.type()), local, fromExisting, defaultValue(component.type()));
    }

    private static void initCollectionLocal(
        CodeBlock.Builder b, FieldModel field, TypeName typeName, String local, String fromExisting) {
        if (field.implCopyConstructor) {
            b.addStatement("$T $L = existing != null && $L != null ? $L : $L",
                typeName, local, fromExisting, newImpl(field, fromExisting), newImpl(field));
            return;
        }
        b.addStatement("$T $L = $L", typeName, local, newImpl(field));
        b.beginControlFlow("if (existing != null && $L != null)", fromExisting);
        if (field.kind == FieldKind.MAP) {
            b.addStatement("$L.putAll($L)", local, fromExisting);
        } else {
            b.addStatement("$L.addAll($L)", local, fromExisting);
        }
        b.endControlFlow();
    }

    private static void unknownLocalInit(CodeBlock.Builder b, MessageModel model) {
        b.addStatement("$T _existingUnknown = existing != null ? $L : null",
            UNKNOWN_FIELDS, model.unknown.accessOn("existing"));
        b.addStatement("$T _ub = null", UNKNOWN_FIELDS_BUILDER);
    }
}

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
import io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan.SpecStep;
import io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan.WireFieldPlan;
import io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan.WireOneofCasePlan;
import io.github.rawvoid.protovia.processor.model.AccessKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;

import javax.lang.model.element.Modifier;
import java.util.List;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.GENERATED;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.UNKNOWN_FIELDS;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.arrayBuilderType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.javaType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.newImpl;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.toArray;
import static io.github.rawvoid.protovia.processor.gen.wire.WireExprs.matchTagExpr;
import static io.github.rawvoid.protovia.processor.gen.wire.WireFieldReadEmitter.emitMapEntryReadCall;
import static io.github.rawvoid.protovia.processor.gen.wire.WireFieldReadEmitter.ensureMapDirect;
import static io.github.rawvoid.protovia.processor.gen.wire.WireFieldReadEmitter.ensureRepeatedDirect;
import static io.github.rawvoid.protovia.processor.gen.wire.WireFieldReadEmitter.readCases;
import static io.github.rawvoid.protovia.processor.gen.wire.WireFieldReadEmitter.readEnumField;
import static io.github.rawvoid.protovia.processor.gen.wire.WireFieldReadEmitter.readLoop;
import static io.github.rawvoid.protovia.processor.gen.wire.WireFieldReadEmitter.readMessage;
import static io.github.rawvoid.protovia.processor.gen.wire.WireFieldReadEmitter.readOneofCase;
import static io.github.rawvoid.protovia.processor.gen.wire.WireFieldReadEmitter.readPackedSpec;
import static io.github.rawvoid.protovia.processor.gen.wire.WireFieldReadEmitter.readScalar;
import static io.github.rawvoid.protovia.processor.gen.wire.WireFieldReadEmitter.repeatedAdd;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.PROTO_READER;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.UNKNOWN_FIELDS_BUILDER;
import static io.github.rawvoid.protovia.processor.gen.wire.WireReadEmitter.arrayBuilderRef;
import static io.github.rawvoid.protovia.processor.gen.wire.WireReadEmitter.arrayBuilderVar;
import static io.github.rawvoid.protovia.processor.gen.wire.WireReadEmitter.collectionCacheVar;
import static io.github.rawvoid.protovia.processor.gen.wire.WireReadEmitter.finalizeArrayBuilders;
import static io.github.rawvoid.protovia.processor.gen.wire.WireReadEmitter.initArrayBuilders;
import static io.github.rawvoid.protovia.processor.gen.wire.WireReadEmitter.mergeFromSpec;

/**
 * Emits {@code mergeFrom} and split helpers for mutable POJO messages from a {@link WireMessagePlan}.
 *
 * @author Rawvoid
 */
final class WirePojoReadEmitter {

    private WirePojoReadEmitter() {
    }

    static void emit(TypeSpec.Builder type, WireMessagePlan plan) {
        if (plan.splitRead()) {
            emitPojoSplit(type, plan);
        } else if (plan.speculativePojo()) {
            type.addMethod(mergeFromPojoSpeculative(plan));
            type.addMethod(mergeFallback(plan));
        } else {
            type.addMethod(mergeFromPojo(plan));
        }
    }

    private static MethodSpec mergeFromPojoSpeculative(WireMessagePlan plan) {
        MessageModel model = plan.model();
        TypeName msgType = plan.msgType();
        CodeBlock.Builder b = CodeBlock.builder();
        b.addStatement("$T msg = existing != null ? existing : new $T()", msgType, msgType);
        initCollectionCaches(b, plan);
        if (model.unknown != null) {
            unknownLazyInit(b, model);
        }
        for (SpecStep step : plan.specSteps()) {
            emitSpecStep(b, step, plan);
        }
        b.beginControlFlow("if (reader.remaining() > 0)");
        if (model.unknown != null) {
            b.addStatement("_ub = _mergeFallback(reader, msg, _existingUnknown, _ub)");
        } else {
            b.addStatement("_mergeFallback(reader, msg)");
        }
        b.endControlFlow();
        fillAbsentCollections(b, plan);
        if (model.unknown != null) {
            unknownLazyStore(b, model);
        }
        b.addStatement("return msg");
        return mergeFromSpec(msgType, b.build());
    }

    private static void emitSpecStep(CodeBlock.Builder b, SpecStep step, WireMessagePlan plan) {
        WireFieldPlan fp = step.fieldPlan();
        FieldModel field = fp.field();
        if (step.oneofCasePlan() != null) {
            WireOneofCasePlan cp = step.oneofCasePlan();
            b.beginControlFlow("if ($L)", matchTagExpr(cp.tag(), cp.tagConst(), cp.tagLeConst()));
            readOneofCase(b, fp, ReadMode.POJO, plan, cp);
            b.endControlFlow();
            return;
        }
        switch (field.kind) {
            case SCALAR -> {
                b.beginControlFlow("if ($L)",
                    matchTagExpr(fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst()));
                readScalar(b, field, ReadMode.POJO);
                b.endControlFlow();
            }
            case ENUM -> {
                b.beginControlFlow("if ($L)",
                    matchTagExpr(fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst()));
                readEnumField(b, fp, ReadMode.POJO, plan);
                b.endControlFlow();
            }
            case MESSAGE -> {
                b.beginControlFlow("if ($L)",
                    matchTagExpr(fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst()));
                readMessage(b, field, ReadMode.POJO);
                b.endControlFlow();
            }
            case REPEATED -> emitSpecRepeated(b, fp, plan);
            case MAP -> {
                CodeBlock match = matchTagExpr(fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst());
                b.beginControlFlow("if ($L)", match);
                ensureMapDirect(b, field);
                b.beginControlFlow("do");
                emitMapEntryReadCall(b, field, ReadMode.POJO, plan);
                b.endControlFlow("while ($L)", match);
                b.endControlFlow();
            }
            case ONEOF -> throw new IllegalStateException("oneof must be flattened into case steps");
        }
    }

    private static void emitSpecRepeated(CodeBlock.Builder b, WireFieldPlan fp, WireMessagePlan plan) {
        if (fp.writesPacked()) {
            b.beginControlFlow("if ($L)", matchTagExpr(fp.packedTag(), fp.packedTagConst(), fp.packedLeConst()));
            readPackedSpec(b, fp, plan);
            b.endControlFlow();
            return;
        }
        CodeBlock match = matchTagExpr(fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst());
        b.beginControlFlow("if ($L)", match);
        ensureRepeatedDirect(b, fp.field());
        b.beginControlFlow("do");
        repeatedAdd(b, fp, ReadMode.POJO, plan);
        b.endControlFlow("while ($L)", match);
        b.endControlFlow();
    }

    private static MethodSpec mergeFallback(WireMessagePlan plan) {
        MessageModel model = plan.model();
        CodeBlock.Builder b = CodeBlock.builder();
        initCollectionCaches(b, plan);
        readLoop(b, plan, ReadMode.POJO);
        if (model.unknown != null) {
            b.addStatement("return _ub");
        }
        MethodSpec.Builder m = MethodSpec.methodBuilder("_mergeFallback")
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(model.unknown != null ? UNKNOWN_FIELDS_BUILDER : TypeName.VOID)
            .addParameter(PROTO_READER, "reader")
            .addParameter(plan.msgType(), "msg");
        if (model.unknown != null) {
            m.addParameter(UNKNOWN_FIELDS, "_existingUnknown");
            m.addParameter(UNKNOWN_FIELDS_BUILDER, "_ub");
        }
        return m.addCode(b.build()).build();
    }

    private static MethodSpec mergeFromPojo(WireMessagePlan plan) {
        MessageModel model = plan.model();
        TypeName msgType = plan.msgType();
        CodeBlock.Builder b = CodeBlock.builder();
        b.addStatement("$T msg = existing != null ? existing : new $T()", msgType, msgType);
        initCollectionCaches(b, plan);
        initArrayBuilders(b, plan);
        if (model.unknown != null) {
            unknownLazyInit(b, model);
        }
        readLoop(b, plan, ReadMode.POJO);
        finalizeArrayBuilders(b, plan, ReadMode.POJO, "msg");
        fillAbsentCollections(b, plan);
        if (model.unknown != null) {
            unknownLazyStore(b, model);
        }
        b.addStatement("return msg");
        return mergeFromSpec(msgType, b.build());
    }

    private static void emitPojoSplit(TypeSpec.Builder type, WireMessagePlan plan) {
        MessageModel model = plan.model();
        TypeName msgType = plan.msgType();
        List<WireFieldPlan> arrayFields = plan.arrayFields();
        List<WireFieldPlan> collectionFields = plan.collectionFields();
        boolean hasArrays = plan.hasArrays();
        ClassName arrayStateType = plan.codecType().nestedClass("_ArrayState");

        if (hasArrays) {
            TypeSpec.Builder arrState = TypeSpec.classBuilder("_ArrayState")
                .addAnnotation(GENERATED)
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC, Modifier.FINAL);
            for (WireFieldPlan fp : arrayFields) {
                FieldModel field = fp.field();
                arrState.addField(FieldSpec.builder(arrayBuilderType(field), arrayBuilderVar(field)).build());
            }
            type.addType(arrState.build());
        }

        List<List<WireFieldPlan>> chunks = plan.readChunks();
        CodeBlock.Builder b = CodeBlock.builder();
        b.addStatement("$T msg = existing != null ? existing : new $T()", msgType, msgType);
        if (hasArrays) {
            b.addStatement("$T _arr = new $T()", arrayStateType, arrayStateType);
        }
        if (model.unknown != null) {
            unknownInit(b, model);
        }
        b.addStatement("int _tag");
        b.beginControlFlow("while ((_tag = reader.readTag()) != 0)");
        String extraArgs = (hasArrays ? ", _arr" : "") + (model.unknown != null ? ", _ub" : "");
        for (int i = 0; i < chunks.size(); i++) {
            b.beginControlFlow("if (_readChunk_$L(reader, _tag, msg$L))", i, extraArgs);
            b.addStatement("continue");
            b.endControlFlow();
        }
        if (model.unknown != null) {
            b.addStatement("_ub.merge(reader)");
        } else {
            b.addStatement("reader.skipField()");
        }
        b.endControlFlow();

        List<List<WireFieldPlan>> arrayChunks = hasArrays ? EmitSupport.chunkList(arrayFields) : List.of();
        for (int i = 0; i < arrayChunks.size(); i++) {
            b.addStatement("_finalizeArrays_$L(_arr, msg)", i);
        }
        List<List<WireFieldPlan>> collectionChunks = collectionFields.isEmpty()
            ? List.of()
            : EmitSupport.chunkList(collectionFields);
        for (int i = 0; i < collectionChunks.size(); i++) {
            b.addStatement("_fillAbsent_$L(msg)", i);
        }
        if (model.unknown != null) {
            unknownStore(b, model);
        }
        b.addStatement("return msg");
        type.addMethod(mergeFromSpec(msgType, b.build()));

        for (int i = 0; i < chunks.size(); i++) {
            type.addMethod(pojoReadChunk(i, chunks.get(i), plan, hasArrays ? arrayStateType : null));
        }
        for (int i = 0; i < arrayChunks.size(); i++) {
            type.addMethod(pojoFinalizeArraysChunk(i, arrayChunks.get(i), msgType, arrayStateType));
        }
        for (int i = 0; i < collectionChunks.size(); i++) {
            type.addMethod(pojoFillAbsentChunk(i, collectionChunks.get(i), msgType));
        }
    }

    private static MethodSpec pojoReadChunk(
        int index, List<WireFieldPlan> fields, WireMessagePlan plan, ClassName arrayStateType) {
        CodeBlock.Builder b = CodeBlock.builder();
        b.beginControlFlow("switch (_tag)");
        for (WireFieldPlan fp : fields) {
            readCases(b, fp, ReadMode.POJO_SPLIT, plan);
        }
        b.beginControlFlow("default ->");
        b.addStatement("return false");
        b.endControlFlow();
        b.endControlFlow();
        b.addStatement("return true");
        MethodSpec.Builder m = MethodSpec.methodBuilder("_readChunk_" + index)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.BOOLEAN)
            .addParameter(PROTO_READER, "reader")
            .addParameter(TypeName.INT, "_tag")
            .addParameter(plan.msgType(), "msg");
        if (arrayStateType != null) {
            m.addParameter(arrayStateType, "_arr");
        }
        if (plan.model().unknown != null) {
            m.addParameter(UNKNOWN_FIELDS_BUILDER, "_ub");
        }
        return m.addCode(b.build()).build();
    }

    private static MethodSpec pojoFinalizeArraysChunk(
        int index, List<WireFieldPlan> fields, TypeName msgType, ClassName arrayStateType) {
        CodeBlock.Builder b = CodeBlock.builder();
        for (WireFieldPlan fp : fields) {
            FieldModel field = fp.field();
            String builderVar = arrayBuilderRef(ReadMode.POJO_SPLIT, field);
            b.beginControlFlow("if ($L != null)", builderVar);
            EmitSupport.assign(b, field, "msg", toArray(field, builderVar));
            b.endControlFlow();
        }
        return MethodSpec.methodBuilder("_finalizeArrays_" + index)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.VOID)
            .addParameter(arrayStateType, "_arr")
            .addParameter(msgType, "msg")
            .addCode(b.build())
            .build();
    }

    private static MethodSpec pojoFillAbsentChunk(int index, List<WireFieldPlan> fields, TypeName msgType) {
        CodeBlock.Builder b = CodeBlock.builder();
        for (WireFieldPlan fp : fields) {
            FieldModel field = fp.field();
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

    private static void initCollectionCaches(CodeBlock.Builder b, WireMessagePlan plan) {
        for (WireFieldPlan fp : plan.collectionFields()) {
            FieldModel field = fp.field();
            b.addStatement("$T $L = null", javaType(field), collectionCacheVar(field));
        }
    }

    private static void fillAbsentCollections(CodeBlock.Builder b, WireMessagePlan plan) {
        for (WireFieldPlan fp : plan.collectionFields()) {
            FieldModel field = fp.field();
            b.beginControlFlow("if ($L == null && $L == null)",
                collectionCacheVar(field), field.accessOn("msg"));
            EmitSupport.assign(b, field, "msg", newImpl(field));
            b.endControlFlow();
        }
    }

    private static void unknownLazyInit(CodeBlock.Builder b, MessageModel model) {
        b.addStatement("$T _existingUnknown = $L", UNKNOWN_FIELDS, model.unknown.accessOn("msg"));
        b.addStatement("$T _ub = null", UNKNOWN_FIELDS_BUILDER);
    }

    private static void unknownLazyStore(CodeBlock.Builder b, MessageModel model) {
        MessageModel.UnknownField u = model.unknown;
        b.beginControlFlow("if (_ub != null)");
        storeUnknown(b, u, CodeBlock.of("_ub.build()"));
        b.nextControlFlow("else if (_existingUnknown == null)");
        storeUnknown(b, u, CodeBlock.of("$T.EMPTY", UNKNOWN_FIELDS));
        b.endControlFlow();
    }

    private static void unknownInit(CodeBlock.Builder b, MessageModel model) {
        b.addStatement("$T _ub = $T.builder($L)",
            UNKNOWN_FIELDS_BUILDER, UNKNOWN_FIELDS, model.unknown.accessOn("msg"));
    }

    private static void unknownStore(CodeBlock.Builder b, MessageModel model) {
        storeUnknown(b, model.unknown, CodeBlock.of("_ub.build()"));
    }

    private static void storeUnknown(CodeBlock.Builder b, MessageModel.UnknownField u, CodeBlock expr) {
        if (u.accessKind() == AccessKind.FIELD) {
            b.addStatement("$L = $L", u.accessOn("msg"), expr);
        } else {
            b.addStatement("msg.$L($L)", u.setterName(), expr);
        }
    }
}

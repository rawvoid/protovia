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
import com.palantir.javapoet.ParameterizedTypeName;
import com.palantir.javapoet.TypeName;
import com.palantir.javapoet.TypeSpec;
import io.github.rawvoid.protovia.processor.model.AccessKind;
import io.github.rawvoid.protovia.processor.model.EnumModel;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.Names;
import io.github.rawvoid.protovia.processor.model.OneofCaseModel;
import io.github.rawvoid.protovia.processor.model.PrimitiveListSpec;

import javax.lang.model.element.Modifier;
import java.util.ArrayList;
import java.util.List;

import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.ARRAY_LIST;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.GENERATED;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_READER;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_SPI;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.OBJECTS;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.OPTIONAL;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.PROTO_EXCEPTION;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.UNKNOWN_FIELDS;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.adapterInstance;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.arrayBuilderType;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.boxedType;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.defaultValue;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.enumConstant;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.enumType;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.javaType;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.jsonCodecInstance;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.newImpl;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.oneofCaseType;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.primitiveListType;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.toArray;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.wrapOptional;

/**
 * Emits {@code _matchField}, {@code readFrom}, and wide-DTO split helpers for generated JSON codecs.
 *
 * @author Rawvoid
 */
final class JsonReadEmitter {

    private static final String STATE_CLASS_NAME = "_JsonReadState";
    private static final int SPEC_MAX_SLOTS = 64;
    private static final int SPEC_MAX_UNITS = 64;

    private enum ReadMode {
        POJO,
        POJO_SPLIT,
        LOCALS,
        LOCALS_SPLIT
    }

    private JsonReadEmitter() {
    }

    static void emit(
        TypeSpec.Builder type,
        ClassName codecType,
        JsonMessagePlan plan,
        TypeName msgType) {
        MessageModel model = plan.model();
        JsonSlots slots = plan.slots();
        emitMatchField(type, slots);
        boolean split = slots.shouldSplitRead(model);
        if (model.instantiation.usesLocals()) {
            if (split) {
                emitImmutableSplit(type, codecType, plan, msgType);
            } else {
                emitImmutableUnsplit(type, plan, msgType);
            }
        } else if (split) {
            emitPojoSplit(type, plan, msgType);
        } else {
            emitPojoUnsplit(type, plan, msgType);
        }
    }

    // ---- Field name hash matching ----

    private static void emitMatchField(TypeSpec.Builder type, JsonSlots slots) {
        List<JsonSlots.HashBucket> buckets = slots.hashBuckets();
        MethodSpec.Builder m = MethodSpec.methodBuilder("_matchField")
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.INT)
            .addParameter(JSON_READER, "reader");
        if (buckets.isEmpty()) {
            m.addStatement("return -1");
            type.addMethod(m.build());
            return;
        }
        if (buckets.size() <= JsonSlots.MATCH_SPLIT_THRESHOLD) {
            m.addCode(matchSwitch(CodeBlock.of("reader.fieldNameHash()"), buckets));
            type.addMethod(m.build());
            return;
        }
        List<List<JsonSlots.HashBucket>> chunks = JsonSlots.chunkList(buckets);
        CodeBlock.Builder b = CodeBlock.builder();
        b.addStatement("int _h = reader.fieldNameHash()");
        for (int i = 0; i < chunks.size() - 1; i++) {
            b.beginControlFlow("if (_h <= $L)", chunks.get(i).getLast().hash());
            b.addStatement("return _matchField_$L(reader, _h)", i);
            b.endControlFlow();
        }
        b.addStatement("return _matchField_$L(reader, _h)", chunks.size() - 1);
        m.addCode(b.build());
        type.addMethod(m.build());

        for (int i = 0; i < chunks.size(); i++) {
            type.addMethod(matchFieldChunk(i, chunks.get(i)));
        }
    }

    private static MethodSpec matchFieldChunk(int index, List<JsonSlots.HashBucket> buckets) {
        return MethodSpec.methodBuilder("_matchField_" + index)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.INT)
            .addParameter(JSON_READER, "reader")
            .addParameter(TypeName.INT, "_h")
            .addCode(matchSwitch(CodeBlock.of("_h"), buckets))
            .build();
    }

    private static CodeBlock matchSwitch(CodeBlock hashExpr, List<JsonSlots.HashBucket> buckets) {
        CodeBlock.Builder b = CodeBlock.builder();
        b.add("return switch ($L) {\n", hashExpr).indent();
        for (JsonSlots.HashBucket bucket : buckets) {
            b.addStatement("case $L -> $L", bucket.hash(), bucketMatchExpr(bucket));
        }
        b.addStatement("default -> -1");
        b.unindent().add("};\n");
        return b.build();
    }

    private static CodeBlock bucketMatchExpr(JsonSlots.HashBucket bucket) {
        List<JsonSlots.HashEntry> entries = bucket.entries();
        CodeBlock.Builder b = CodeBlock.builder();
        for (int i = 0; i < entries.size(); i++) {
            JsonSlots.HashEntry entry = entries.get(i);
            if (i > 0) {
                b.add(" : ");
            }
            b.add("reader.fieldNameEquals($L) ? $L", entry.nameConst(), entry.slotIndex());
        }
        b.add(" : -1");
        return b.build();
    }

    // ---- POJO readFrom ----

    private static void emitPojoUnsplit(
        TypeSpec.Builder type, JsonMessagePlan plan, TypeName msgType) {
        MessageModel model = plan.model();
        JsonSlots slots = plan.slots();
        int slotCount = slots.slots().size();
        int oneofCount = slots.oneofCount();
        boolean speculate = canSpeculate(plan);
        CodeBlock.Builder b = CodeBlock.builder();
        if (speculate) {
            b.addStatement("$T.requireNonNull(reader, \"reader\")", OBJECTS);
            b.addStatement("$T msg = new $T()", msgType, msgType);
            b.addStatement("int _m");
            b.addStatement("long _seen = 0L");
            if (oneofCount > 0) {
                b.addStatement("long _oneofs = 0L");
            }
            emitSpeculativeBody(b, plan, ReadMode.POJO, List.of(), oneofCount);
        } else {
            emitReadPrologue(b, slotCount, oneofCount, true);
            b.addStatement("$T msg = new $T()", msgType, msgType);
            emitReadLoop(b, plan, ReadMode.POJO, List.of(), oneofCount);
        }
        for (FieldModel field : collectionFields(model)) {
            b.beginControlFlow("if ($L == null)", field.accessOn("msg"));
            JsonSlots.assign(b, field, "msg", newImpl(field));
            b.endControlFlow();
        }
        emitPojoUnknownEmpty(b, model);
        b.addStatement("return msg");
        type.addMethod(readFromSpec(msgType, b.build()));
        if (speculate) {
            type.addMethod(pojoReadFallback(plan, msgType, oneofCount));
            emitRepeatedReadHelpers(type, plan);
        }
    }

    private static MethodSpec pojoReadFallback(
        JsonMessagePlan plan, TypeName msgType, int oneofCount) {
        CodeBlock.Builder b = CodeBlock.builder();
        b.addStatement("boolean _ignoreUnknown = reader.options().ignoringUnknownFields()");
        emitReadLoopBody(b, plan, ReadMode.POJO, List.of(), oneofCount, true);
        b.addStatement("reader.endObject()");
        MethodSpec.Builder m = MethodSpec.methodBuilder("_readFallback")
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.VOID)
            .addParameter(JSON_READER, "reader")
            .addParameter(msgType, "msg")
            .addParameter(TypeName.LONG, "_seen");
        if (oneofCount > 0) {
            m.addParameter(TypeName.LONG, "_oneofs");
        }
        return m.addCode(b.build()).build();
    }

    private static void emitPojoSplit(
        TypeSpec.Builder type, JsonMessagePlan plan, TypeName msgType) {
        MessageModel model = plan.model();
        JsonSlots slots = plan.slots();
        int slotCount = slots.slots().size();
        int oneofCount = slots.oneofCount();
        List<List<JsonSlots.Slot>> chunks = JsonSlots.chunkSlots(slots.slots());
        List<List<FieldModel>> collectionChunks = chunkCollections(model);

        CodeBlock.Builder b = CodeBlock.builder();
        emitReadPrologue(b, slotCount, oneofCount, true);
        b.addStatement("$T msg = new $T()", msgType, msgType);
        emitReadLoop(b, plan, ReadMode.POJO_SPLIT, chunks, oneofCount);
        for (int i = 0; i < collectionChunks.size(); i++) {
            b.addStatement("_fillAbsent_$L(msg)", i);
        }
        emitPojoUnknownEmpty(b, model);
        b.addStatement("return msg");
        type.addMethod(readFromSpec(msgType, b.build()));

        for (int i = 0; i < chunks.size(); i++) {
            type.addMethod(pojoReadChunk(i, chunks.get(i), plan, msgType, oneofCount));
        }
        for (int i = 0; i < collectionChunks.size(); i++) {
            type.addMethod(pojoFillAbsentChunk(i, collectionChunks.get(i), msgType));
        }
    }

    private static MethodSpec pojoReadChunk(
        int index, List<JsonSlots.Slot> chunk, JsonMessagePlan plan, TypeName msgType, int oneofCount) {
        boolean returnOneofs = oneofCount > 0 && oneofCount <= 64;
        boolean arrayOneofs = oneofCount > 64;
        CodeBlock.Builder b = CodeBlock.builder();
        emitSlotSwitch(b, chunk, plan, ReadMode.POJO_SPLIT, oneofCount, false);
        if (returnOneofs) {
            b.addStatement("return _oneofs");
        }
        MethodSpec.Builder m = MethodSpec.methodBuilder("_readChunk_" + index)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(returnOneofs ? TypeName.LONG : TypeName.VOID)
            .addParameter(JSON_READER, "reader")
            .addParameter(TypeName.INT, "_slot")
            .addParameter(msgType, "msg");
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
            JsonSlots.assign(b, field, "msg", newImpl(field));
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

    // ---- Immutable / Record / Builder readFrom ----

    private static void emitImmutableUnsplit(
        TypeSpec.Builder type, JsonMessagePlan plan, TypeName msgType) {
        MessageModel model = plan.model();
        JsonSlots slots = plan.slots();
        int slotCount = slots.slots().size();
        int oneofCount = slots.oneofCount();
        boolean speculate = canSpeculate(plan);
        CodeBlock.Builder b = CodeBlock.builder();
        if (speculate) {
            b.addStatement("$T.requireNonNull(reader, \"reader\")", OBJECTS);
            b.addStatement("int _m");
            b.addStatement("long _seen = 0L");
            if (oneofCount > 0) {
                b.addStatement("long _oneofs = 0L");
            }
            emitImmutableLocalInits(b, model);
            emitSpeculativeBody(b, plan, ReadMode.LOCALS, List.of(), oneofCount);
        } else {
            emitReadPrologue(b, slotCount, oneofCount, true);
            emitImmutableLocalInits(b, model);
            emitReadLoop(b, plan, ReadMode.LOCALS, List.of(), oneofCount);
        }
        for (FieldModel field : collectionFields(model)) {
            b.beginControlFlow("if ($L == null)", field.localName);
            b.addStatement("$L = $L", field.localName, newImpl(field));
            b.endControlFlow();
        }
        JsonSlots.instantiate(b, model, false);
        type.addMethod(readFromSpec(msgType, b.build()));
        if (speculate) {
            emitRepeatedReadHelpers(type, plan);
        }
    }

    private static void emitImmutableSplit(
        TypeSpec.Builder type,
        ClassName codecType,
        JsonMessagePlan plan,
        TypeName msgType) {
        MessageModel model = plan.model();
        JsonSlots slots = plan.slots();
        int slotCount = slots.slots().size();
        int oneofCount = slots.oneofCount();
        ClassName stateType = codecType.nestedClass(STATE_CLASS_NAME);
        type.addType(buildReadStateType(model, oneofCount));

        List<List<String>> optionalInitChunks = chunkOptionalLocals(model);
        List<List<JsonSlots.Slot>> chunks = JsonSlots.chunkSlots(slots.slots());
        List<List<FieldModel>> collectionChunks = chunkCollections(model);

        CodeBlock.Builder b = CodeBlock.builder();
        emitReadPrologue(b, slotCount, oneofCount, false);
        b.addStatement("$T _s = new $T()", stateType, stateType);
        if (oneofCount > 64) {
            b.addStatement("_s._oneofs = new long[$L]", bitsetWords(oneofCount));
        }
        for (int i = 0; i < optionalInitChunks.size(); i++) {
            b.addStatement("_initState_$L(_s)", i);
        }
        emitReadLoop(b, plan, ReadMode.LOCALS_SPLIT, chunks, oneofCount);
        for (int i = 0; i < collectionChunks.size(); i++) {
            b.addStatement("_fillAbsent_$L(_s)", i);
        }
        JsonSlots.instantiate(b, model, true);
        type.addMethod(readFromSpec(msgType, b.build()));

        for (int i = 0; i < optionalInitChunks.size(); i++) {
            type.addMethod(immutableInitStateChunk(i, optionalInitChunks.get(i), stateType));
        }
        for (int i = 0; i < chunks.size(); i++) {
            type.addMethod(immutableReadChunk(i, chunks.get(i), plan, stateType, oneofCount));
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
                if (JsonSlots.isCollection(field)) {
                    b.addStatement("$T $L = null", javaType(component.type()), local);
                } else {
                    b.addStatement("$T $L = $L",
                        javaType(component.type()), local, defaultValue(component.type()));
                }
            }
            return;
        }
        for (FieldModel field : model.fields) {
            if (JsonSlots.isCollection(field)) {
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
        int index, List<JsonSlots.Slot> chunk, JsonMessagePlan plan, ClassName stateType, int oneofCount) {
        CodeBlock.Builder b = CodeBlock.builder();
        emitSlotSwitch(b, chunk, plan, ReadMode.LOCALS_SPLIT, oneofCount, false);
        return MethodSpec.methodBuilder("_readChunk_" + index)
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

    // ---- Shared read loop & prologue ----

    private static MethodSpec readFromSpec(TypeName msgType, CodeBlock body) {
        return MethodSpec.methodBuilder("readFrom")
            .addAnnotation(Override.class)
            .addModifiers(Modifier.PUBLIC)
            .returns(msgType)
            .addParameter(JSON_READER, "reader")
            .addCode(body)
            .build();
    }

    private static void emitReadPrologue(
        CodeBlock.Builder b,
        int slotCount,
        int oneofCount,
        boolean declareOneofs) {
        b.addStatement("$T.requireNonNull(reader, \"reader\")", OBJECTS);
        b.addStatement("boolean _ignoreUnknown = reader.options().ignoringUnknownFields()");
        if (slotCount > 0 && slotCount <= 64) {
            b.addStatement("long _seen = 0L");
        } else if (slotCount > 64) {
            b.addStatement("long[] _seen = new long[$L]", bitsetWords(slotCount));
        }
        if (declareOneofs && oneofCount > 0) {
            if (oneofCount <= 64) {
                b.addStatement("long _oneofs = 0L");
            } else {
                b.addStatement("long[] _oneofs = new long[$L]", bitsetWords(oneofCount));
            }
        }
    }

    private static boolean canSpeculate(JsonMessagePlan plan) {
        List<JsonSlots.Slot> slotList = plan.slots().slots();
        int count = slotList.size();
        if (count == 0 || count > SPEC_MAX_SLOTS) {
            return false;
        }
        int units = 0;
        for (JsonSlots.Slot slot : slotList) {
            if (!JsonSlots.hasValidUtf16(slot.jsonName())
                || slot.keyJsonLiteral().length() < 3) {
                return false;
            }
            units += slot.isOneof() ? 2 : 1;
            if (units > SPEC_MAX_UNITS) {
                return false;
            }
        }
        return true;
    }

    private static void emitSpeculativeBody(
        CodeBlock.Builder b,
        JsonMessagePlan plan,
        ReadMode mode,
        List<List<JsonSlots.Slot>> chunks,
        int oneofCount) {
        List<JsonSlots.Slot> slotList = plan.slots().slots();
        int slotCount = slotList.size();

        b.addStatement("reader.beginObject()");
        b.beginControlFlow("_spec:");
        for (int i = 0; i < slotCount; i++) {
            JsonSlots.Slot slot = slotList.get(i);
            b.beginControlFlow("if ((_m = $T.tryMatchField(reader, $L)) < 0)", JSON_SPI, slot.keyJsonConst());
            if (i > 0) {
                b.addStatement("_seen = $LL", prefixMask(i));
            }
            b.addStatement("break _spec");
            b.endControlFlow();
            b.beginControlFlow("if (_m != 0)");
            emitSlotDecode(b, slot, plan, mode, oneofCount, true);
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
            b.addStatement("boolean _ignoreUnknown = reader.options().ignoringUnknownFields()");
            emitReadLoopBody(b, plan, mode, chunks, oneofCount, true);
            b.addStatement("reader.endObject()");
        }
        b.endControlFlow();
    }

    private static long prefixMask(int count) {
        return count == 64 ? -1L : (1L << count) - 1L;
    }

    private static void emitReadLoop(
        CodeBlock.Builder b,
        JsonMessagePlan plan,
        ReadMode mode,
        List<List<JsonSlots.Slot>> chunks,
        int oneofCount) {
        b.addStatement("reader.beginObject()");
        emitReadLoopBody(b, plan, mode, chunks, oneofCount, false);
        b.addStatement("reader.endObject()");
    }

    private static void emitReadLoopBody(
        CodeBlock.Builder b,
        JsonMessagePlan plan,
        ReadMode mode,
        List<List<JsonSlots.Slot>> chunks,
        int oneofCount,
        boolean useRepeatedHelpers) {
        JsonSlots slots = plan.slots();
        int slotCount = slots.slots().size();
        b.beginControlFlow("while (reader.nextField())");
        b.addStatement("int _slot = _matchField(reader)");
        b.beginControlFlow("if (_slot < 0)");
        b.beginControlFlow("if (_ignoreUnknown)");
        b.addStatement("reader.skipValue()");
        b.addStatement("continue");
        b.endControlFlow();
        b.addStatement("throw $T.wireFormat(\"unknown JSON field '\" + reader.fieldName() + \"'\")",
            PROTO_EXCEPTION);
        b.endControlFlow();

        if (slotCount > 0) {
            emitDuplicateCheck(b, slotCount);
            b.beginControlFlow("if (reader.tryConsumeNull())");
            b.addStatement("continue");
            b.endControlFlow();
            if (mode == ReadMode.POJO_SPLIT || mode == ReadMode.LOCALS_SPLIT) {
                emitChunkDispatch(b, chunks, mode, oneofCount);
            } else {
                emitSlotSwitch(b, slots.slots(), plan, mode, oneofCount, useRepeatedHelpers);
            }
        }

        b.endControlFlow();
    }

    private static void emitDuplicateCheck(CodeBlock.Builder b, int slotCount) {
        if (slotCount <= 64) {
            b.addStatement("long _bit = 1L << _slot");
            b.beginControlFlow("if ((_seen & _bit) != 0L)");
            b.addStatement("throw $T.wireFormat(\"duplicate JSON field '\" + reader.fieldName() + \"'\")",
                PROTO_EXCEPTION);
            b.endControlFlow();
            b.addStatement("_seen |= _bit");
            return;
        }
        b.addStatement("int _wi = _slot >>> 6");
        b.addStatement("long _bit = 1L << _slot");
        b.beginControlFlow("if ((_seen[_wi] & _bit) != 0L)");
        b.addStatement("throw $T.wireFormat(\"duplicate JSON field '\" + reader.fieldName() + \"'\")",
            PROTO_EXCEPTION);
        b.endControlFlow();
        b.addStatement("_seen[_wi] |= _bit");
    }

    private static void emitChunkDispatch(
        CodeBlock.Builder b, List<List<JsonSlots.Slot>> chunks, ReadMode mode, int oneofCount) {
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

    private static void emitSlotSwitch(
        CodeBlock.Builder b,
        List<JsonSlots.Slot> slots,
        JsonMessagePlan plan,
        ReadMode mode,
        int oneofCount,
        boolean useRepeatedHelpers) {
        b.beginControlFlow("switch (_slot)");
        for (JsonSlots.Slot slot : slots) {
            b.beginControlFlow("case $L ->", slot.index());
            emitSlotDecode(b, slot, plan, mode, oneofCount, useRepeatedHelpers);
            b.endControlFlow();
        }
        b.endControlFlow();
    }

    // ---- Per-slot decoding ----

    private static void emitSlotDecode(
        CodeBlock.Builder b,
        JsonSlots.Slot slot,
        JsonMessagePlan plan,
        ReadMode mode,
        int oneofCount,
        boolean useRepeatedHelpers) {
        if (slot.isOneof()) {
            emitOneofDecode(b, slot, plan, mode, oneofCount);
            return;
        }
        FieldModel field = slot.field();
        JsonAdapterRef jsonAdapter = plan.fieldAdapter(field);
        if (jsonAdapter != null) {
            emitAdapterRead(b, jsonAdapter, "field " + field.name);
            store(b, field, mode, wrapOptional(field, "_v"));
            return;
        }
        switch (field.kind) {
            case SCALAR -> store(b, field, mode, wrapOptional(field, readScalar(field)));
            case ENUM -> {
                EnumModel enumModel = field.enumModel;
                b.addStatement("$T _e = $L(reader)", enumType(enumModel), Names.enumJsonRead(enumModel));
                b.beginControlFlow("if (_e != null)");
                store(b, field, mode, wrapOptional(field, "_e"));
                b.endControlFlow();
            }
            case MESSAGE -> store(b, field, mode,
                wrapOptional(field, CodeBlock.of("$L.readFrom(reader)", jsonCodecInstance(field))));
            case REPEATED -> {
                if (useRepeatedHelpers) {
                    store(b, field, mode, CodeBlock.of("_readRepeated_$L(reader)", field.number));
                } else {
                    emitRepeatedDecode(b, field, plan, mode);
                }
            }
            case MAP -> store(b, field, mode, CodeBlock.of("$L(reader)", Names.jsonMapRead(field)));
            case ONEOF -> throw new IllegalStateException("oneof field must be represented as case slots");
        }
    }

    private static void emitRepeatedReadHelpers(TypeSpec.Builder type, JsonMessagePlan plan) {
        for (FieldModel field : plan.model().fields) {
            if (field.kind != FieldKind.REPEATED || plan.fieldAdapter(field) != null) {
                continue;
            }
            CodeBlock.Builder b = CodeBlock.builder();
            emitRepeatedDecodeBody(b, field, plan, null);
            type.addMethod(MethodSpec.methodBuilder("_readRepeated_" + field.number)
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                .returns(javaType(field))
                .addParameter(JSON_READER, "reader")
                .addCode(b.build())
                .build());
        }
    }

    private static void emitRepeatedDecode(
        CodeBlock.Builder b, FieldModel field, JsonMessagePlan plan, ReadMode mode) {
        emitRepeatedDecodeBody(b, field, plan, mode);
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
                emitAdapterRead(b, elemAdapter, "field " + field.name);
                b.addStatement("_arr.add(_v)");
                b.endControlFlow();
                b.addStatement("reader.endArray()");
                emitRepeatedResult(b, field, mode,
                    CodeBlock.of("_arr.toArray($T[]::new)", javaType(field.element)));
                return;
            }
            b.addStatement("$T _list = $L", javaType(field), newImpl(field));
            b.beginControlFlow("while (reader.nextElement())");
            emitAdapterRead(b, elemAdapter, "field " + field.name);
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
                b.addStatement("_arr.$L($L)", spec.add(), readCall(field.element));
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
            b.addStatement("_list.$L($L)", spec.add(), readCall(field.element));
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
                b.addStatement("$T _e = $L(reader)", enumType(enumModel), Names.enumJsonRead(enumModel));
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
        CodeBlock.Builder b,
        JsonSlots.Slot slot,
        JsonMessagePlan plan,
        ReadMode mode,
        int oneofCount) {
        FieldModel field = slot.field();
        OneofCaseModel c = slot.oneofCase();
        JsonAdapterRef caseAdapter = plan.oneofCaseAdapter(c);
        if (caseAdapter != null) {
            emitOneofCheckAndSet(b, slot, mode, oneofCount);
            emitAdapterRead(b, caseAdapter, "oneof case " + c.exportName());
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
            b.beginControlFlow("if (reader.options().ignoringUnknownFields())");
            b.addStatement("reader.skipValue()");
            b.nextControlFlow("else");
            b.addStatement("throw $T.wireFormat(\"unknown JSON field '\" + reader.fieldName() + \"'\")",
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
            b.addStatement("$T _e = $L(reader)", enumType(enumModel), Names.enumJsonRead(enumModel));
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
        CodeBlock.Builder b, JsonSlots.Slot slot, ReadMode mode, int oneofCount) {
        String oneofsRef = mode == ReadMode.LOCALS_SPLIT ? "_s._oneofs" : "_oneofs";
        String msg = "multiple fields set for oneof '" + slot.field().exportName() + "'";
        int oneofIndex = slot.oneofIndex();
        if (oneofCount <= 64) {
            b.addStatement("long _obit = 1L << $L", oneofIndex);
            b.beginControlFlow("if (($L & _obit) != 0L)", oneofsRef);
            b.addStatement("throw $T.wireFormat($S)", PROTO_EXCEPTION, msg);
            b.endControlFlow();
            b.addStatement("$L |= _obit", oneofsRef);
            return;
        }
        b.addStatement("int _ow = $L", oneofIndex >>> 6);
        b.addStatement("long _obit = 1L << $L", oneofIndex & 63);
        b.beginControlFlow("if (($L[_ow] & _obit) != 0L)", oneofsRef);
        b.addStatement("throw $T.wireFormat($S)", PROTO_EXCEPTION, msg);
        b.endControlFlow();
        b.addStatement("$L[_ow] |= _obit", oneofsRef);
    }

    // ---- Helpers ----

    private static void emitAdapterRead(
        CodeBlock.Builder b, JsonAdapterRef adapter, String contextLabel) {
        ClassName adapterClass = ClassName.get(adapter.adapterType());
        b.addStatement("$T _v = $T.INSTANCE.readFrom(reader)",
            TypeName.get(adapter.targetType()), adapterClass);
        b.beginControlFlow("if (_v == null)");
        b.addStatement("throw $T.wireFormat($S)", PROTO_EXCEPTION,
            "JsonAdapter " + adapterClass.simpleName() + " returned null for " + contextLabel);
        b.endControlFlow();
    }

    private static void store(CodeBlock.Builder b, FieldModel field, ReadMode mode, CodeBlock expr) {
        switch (mode) {
            case POJO, POJO_SPLIT -> JsonSlots.assign(b, field, "msg", expr);
            case LOCALS -> b.addStatement("$L = $L", field.localName, expr);
            case LOCALS_SPLIT -> b.addStatement("_s.$L = $L", field.localName, expr);
        }
    }

    private static CodeBlock readScalar(FieldModel field) {
        CodeBlock read = readCall(field);
        if (field.adapterType != null) {
            return CodeBlock.of("$L.fromWire($L)", adapterInstance(field), read);
        }
        return read;
    }

    private static CodeBlock readCall(FieldModel field) {
        if (field.byteBuffer) {
            return CodeBlock.of("reader.readByteBuffer()");
        }
        return switch (field.protoType) {
            case INT32, SINT32, SFIXED32 -> CodeBlock.of("reader.readInt32()");
            case UINT32, FIXED32 -> CodeBlock.of("reader.readUInt32()");
            case INT64, SINT64, SFIXED64 -> CodeBlock.of("reader.readInt64()");
            case UINT64, FIXED64 -> CodeBlock.of("reader.readUInt64()");
            case FLOAT -> CodeBlock.of("reader.readFloat()");
            case DOUBLE -> CodeBlock.of("reader.readDouble()");
            case BOOL -> CodeBlock.of("reader.readBool()");
            case STRING -> CodeBlock.of("reader.readString()");
            case BYTES -> CodeBlock.of("reader.readBytes()");
            default -> throw new IllegalStateException("unsupported scalar proto type: " + field.protoType);
        };
    }

    private static List<FieldModel> collectionFields(MessageModel model) {
        List<FieldModel> result = new ArrayList<>();
        for (FieldModel field : model.fields) {
            if (JsonSlots.isCollection(field)) {
                result.add(field);
            }
        }
        return result;
    }

    private static List<List<FieldModel>> chunkCollections(MessageModel model) {
        List<FieldModel> collections = collectionFields(model);
        return collections.isEmpty() ? List.of() : JsonSlots.chunkList(collections);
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
        return optionalLocals.isEmpty() ? List.of() : JsonSlots.chunkList(optionalLocals);
    }

    private static int bitsetWords(int bitCount) {
        return (bitCount + 63) >>> 6;
    }
}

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
import com.palantir.javapoet.TypeName;
import io.github.rawvoid.protovia.processor.gen.EmitSupport;
import io.github.rawvoid.protovia.processor.gen.ReadMode;
import io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan.SpecStep;
import io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan.WireFieldPlan;
import io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan.WireOneofCasePlan;
import io.github.rawvoid.protovia.processor.model.AccessKind;
import io.github.rawvoid.protovia.processor.model.CollectionKind;
import io.github.rawvoid.protovia.processor.model.EnumModel;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.OneofCaseModel;
import io.github.rawvoid.protovia.processor.model.PrimitiveListSpec;

import java.util.List;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.ARRAY_LIST;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.HASH_SET;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.OPTIONAL;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.PROTO_EXCEPTION;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.SET;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.UNKNOWN_FIELDS;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.arrayBuilderType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.enumConstant;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.enumType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.javaType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.newImpl;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.oneofCaseType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.wrapOptional;
import static io.github.rawvoid.protovia.processor.gen.wire.WireExprs.emitReadMessageFresh;
import static io.github.rawvoid.protovia.processor.gen.wire.WireExprs.emitReadMessageFreshAssign;
import static io.github.rawvoid.protovia.processor.gen.wire.WireExprs.emitReadMessageMerge;
import static io.github.rawvoid.protovia.processor.gen.wire.WireExprs.fromWire;
import static io.github.rawvoid.protovia.processor.gen.wire.WireExprs.matchTagExpr;
import static io.github.rawvoid.protovia.processor.gen.wire.WireExprs.packedWireReadCall;
import static io.github.rawvoid.protovia.processor.gen.wire.WireExprs.readCall;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.HASH_MAP;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.LINKED_HASH_MAP;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.LINKED_HASH_SET;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.LIST;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.MAP;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.PROTO_LISTS;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.WIRE_TYPE;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.implConstructorRef;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.implType;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.optionalValueType;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.rawTypeName;
import static io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan.packedFixedWidth;
import static io.github.rawvoid.protovia.processor.gen.wire.WireNames.enumFrom;
import static io.github.rawvoid.protovia.processor.gen.wire.WireNames.mapEntryRead;
import static io.github.rawvoid.protovia.processor.gen.wire.WireNames.oneofEnumConst;
import static io.github.rawvoid.protovia.processor.gen.wire.WireNames.oneofEnumExcludedConst;
import static io.github.rawvoid.protovia.processor.gen.wire.WireReadEmitter.arrayBuilderRef;
import static io.github.rawvoid.protovia.processor.gen.wire.WireReadEmitter.collectionCacheVar;
import static io.github.rawvoid.protovia.processor.gen.wire.WireReadEmitter.mapVar;
import static io.github.rawvoid.protovia.processor.gen.wire.WireReadEmitter.repeatedVar;
import static io.github.rawvoid.protovia.processor.gen.wire.WireReadEmitter.usesColCache;

/**
 * Emits per-field wire-read primitives shared by POJO and immutable read paths.
 *
 * @author Rawvoid
 */
final class WireFieldReadEmitter {

    private WireFieldReadEmitter() {
    }

    static void emitSpecSteps(
        CodeBlock.Builder b,
        WireMessagePlan plan,
        ReadMode mode,
        boolean freshMessage,
        boolean hasExistingUnknown) {
        for (SpecStep step : plan.specSteps()) {
            emitSpecStep(b, step, plan, mode, freshMessage, hasExistingUnknown);
        }
    }

    private static void emitSpecStep(
        CodeBlock.Builder b,
        SpecStep step,
        WireMessagePlan plan,
        ReadMode mode,
        boolean freshMessage,
        boolean hasExistingUnknown) {
        WireFieldPlan fp = step.fieldPlan();
        FieldModel field = fp.field();
        if (step.oneofCasePlan() != null) {
            WireOneofCasePlan cp = step.oneofCasePlan();
            b.beginControlFlow("if ($L)", matchTagExpr(cp.tag(), cp.tagConst(), cp.tagLeConst()));
            readOneofCase(b, fp, mode, plan, cp, freshMessage, hasExistingUnknown);
            b.endControlFlow();
            return;
        }
        switch (field.kind) {
            case SCALAR -> {
                b.beginControlFlow("if ($L)",
                    matchTagExpr(fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst()));
                readScalar(b, field, mode);
                b.endControlFlow();
            }
            case ENUM -> {
                b.beginControlFlow("if ($L)",
                    matchTagExpr(fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst()));
                readEnumField(b, fp, mode, plan, hasExistingUnknown);
                b.endControlFlow();
            }
            case MESSAGE -> {
                b.beginControlFlow("if ($L)",
                    matchTagExpr(fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst()));
                readMessage(b, field, mode, freshMessage);
                b.endControlFlow();
            }
            case REPEATED -> emitSpecRepeated(b, fp, plan, mode, hasExistingUnknown);
            case MAP -> {
                CodeBlock match = matchTagExpr(fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst());
                b.beginControlFlow("if ($L)", match);
                if (!mode.usesLocals()) {
                    ensureMapDirect(b, field);
                }
                b.beginControlFlow("do");
                emitMapEntryReadCall(b, field, mode, plan, hasExistingUnknown);
                b.endControlFlow("while ($L)", match);
                b.endControlFlow();
            }
            case ONEOF -> throw new IllegalStateException("oneof must be flattened into case steps");
        }
    }

    private static void emitSpecRepeated(
        CodeBlock.Builder b,
        WireFieldPlan fp,
        WireMessagePlan plan,
        ReadMode mode,
        boolean hasExistingUnknown) {
        if (fp.writesPacked()) {
            b.beginControlFlow("if ($L)", matchTagExpr(fp.packedTag(), fp.packedTagConst(), fp.packedLeConst()));
            readPackedSpec(b, fp, plan, mode, hasExistingUnknown);
            b.endControlFlow();
            return;
        }
        CodeBlock match = matchTagExpr(fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst());
        b.beginControlFlow("if ($L)", match);
        if (!mode.usesLocals()) {
            ensureRepeatedDirect(b, fp.field());
        }
        b.beginControlFlow("do");
        repeatedAdd(b, fp, mode, plan, hasExistingUnknown);
        b.endControlFlow("while ($L)", match);
        b.endControlFlow();
    }

    static void readLoop(CodeBlock.Builder b, WireMessagePlan plan, ReadMode mode) {
        readLoop(b, plan, mode, true);
    }

    static void readLoop(CodeBlock.Builder b, WireMessagePlan plan, ReadMode mode, boolean hasExistingUnknown) {
        b.addStatement("int _tag");
        b.beginControlFlow("while ((_tag = reader.readTag()) != 0)");
        b.beginControlFlow("switch (_tag)");
        for (WireFieldPlan fp : plan.fieldPlans()) {
            readCases(b, fp, mode, plan, hasExistingUnknown);
        }
        unknownDefault(b, plan, mode, hasExistingUnknown);
        b.endControlFlow();
        b.endControlFlow();
    }

    static void readCases(CodeBlock.Builder b, WireFieldPlan fp, ReadMode mode, WireMessagePlan plan) {
        readCases(b, fp, mode, plan, true);
    }

    private static void readCases(
        CodeBlock.Builder b, WireFieldPlan fp, ReadMode mode, WireMessagePlan plan, boolean hasExistingUnknown) {
        FieldModel field = fp.field();
        String tag = fp.unpackedTagConst();
        switch (field.kind) {
            case SCALAR -> {
                b.beginControlFlow("case $L ->", tag);
                readScalar(b, field, mode);
                b.endControlFlow();
            }
            case ENUM -> {
                b.beginControlFlow("case $L ->", tag);
                readEnumField(b, fp, mode, plan, hasExistingUnknown);
                b.endControlFlow();
            }
            case MESSAGE -> {
                b.beginControlFlow("case $L ->", tag);
                readMessage(b, field, mode, false);
                b.endControlFlow();
            }
            case REPEATED -> readRepeated(b, fp, mode, plan, hasExistingUnknown);
            case MAP -> {
                b.beginControlFlow("case $L ->", tag);
                ensureMap(b, field, mode);
                emitMapEntryReadCall(b, field, mode, plan, hasExistingUnknown);
                b.endControlFlow();
            }
            case ONEOF -> readOneof(b, fp, mode, plan, hasExistingUnknown);
        }
    }

    private static void readScalar(CodeBlock.Builder b, FieldModel field, ReadMode mode) {
        CodeBlock read = readCall(field);
        if (field.adapterType != null) {
            read = fromWire(field, read);
        }
        store(b, field, mode, wrapOptional(field, read));
    }

    private static void emitMapEntryReadCall(
        CodeBlock.Builder b, FieldModel field, ReadMode mode, WireMessagePlan plan, boolean hasExistingUnknown) {
        if (field.mapValue.kind == FieldKind.ENUM && plan.model().unknown != null) {
            if (plan.usesLazyUnknown()) {
                b.addStatement("$L = $L(reader, $L, $L, $L)",
                    unknownBuilderRef(mode),
                    mapEntryRead(field),
                    mapVar(mode, field),
                    existingUnknownRef(mode, hasExistingUnknown),
                    unknownBuilderRef(mode));
            } else {
                b.addStatement("$L(reader, $L, $L)",
                    mapEntryRead(field), mapVar(mode, field), unknownBuilderRef(mode));
            }
        } else {
            b.addStatement("$L(reader, $L)", mapEntryRead(field), mapVar(mode, field));
        }
    }

    private static void readEnumField(
        CodeBlock.Builder b, WireFieldPlan fp, ReadMode mode, WireMessagePlan plan, boolean hasExistingUnknown) {
        FieldModel field = fp.field();
        String tag = fp.unpackedTagConst();
        if (plan.model().unknown == null) {
            CodeBlock decoded = CodeBlock.of("$L(reader.readEnum())", enumFrom(field.enumModel));
            if (field.enumModel.unrecognized != null || !field.javaOptional) {
                store(b, field, mode, wrapOptional(field, decoded));
            } else {
                store(b, field, mode, CodeBlock.of("$T.ofNullable($L)", OPTIONAL, decoded));
            }
            return;
        }
        b.addStatement("int _n = reader.readEnum()");
        b.addStatement("$T _e = $L(_n)", enumType(field.enumModel), enumFrom(field.enumModel));
        if (field.enumModel.unrecognized != null) {
            b.beginControlFlow("if (_e == $L)", enumConstant(field.enumModel, field.enumModel.unrecognized));
            mergeUnknownVarint(b, plan, mode, tag, hasExistingUnknown);
            store(b, field, mode, wrapOptional(field, "_e"));
            b.nextControlFlow("else");
            removeUnknownField(b, plan, mode, field.number, hasExistingUnknown);
            store(b, field, mode, wrapOptional(field, "_e"));
            b.endControlFlow();
        } else {
            b.beginControlFlow("if (_e != null)");
            removeUnknownField(b, plan, mode, field.number, hasExistingUnknown);
            store(b, field, mode, wrapOptional(field, "_e"));
            b.nextControlFlow("else");
            mergeUnknownVarint(b, plan, mode, tag, hasExistingUnknown);
            store(b, field, mode, field.javaOptional
                ? CodeBlock.of("$T.empty()", OPTIONAL)
                : CodeBlock.of("null"));
            b.endControlFlow();
        }
    }

    private static void readOneof(
        CodeBlock.Builder b, WireFieldPlan fp, ReadMode mode, WireMessagePlan plan, boolean hasExistingUnknown) {
        for (WireOneofCasePlan cp : fp.oneofCasePlans()) {
            b.beginControlFlow("case $L ->", cp.tagConst());
            readOneofCase(b, fp, mode, plan, cp, false, hasExistingUnknown);
            b.endControlFlow();
        }
    }

    private static void readOneofCase(
        CodeBlock.Builder b,
        WireFieldPlan fp,
        ReadMode mode,
        WireMessagePlan plan,
        WireOneofCasePlan cp,
        boolean freshMessage,
        boolean hasExistingUnknown) {
        FieldModel field = fp.field();
        OneofCaseModel c = cp.oneofCase();
        List<Integer> enumCaseNumbers = fp.oneofEnumNumbers();
        if (c.empty()) {
            b.addStatement("int _old = reader.pushLengthDelimited()");
            b.beginControlFlow("while (reader.readTag() != 0)");
            b.addStatement("reader.skipField()");
            b.endControlFlow();
            b.addStatement("reader.popLimit(_old)");
            removeAllOneofUnknowns(b, plan, mode, enumCaseNumbers, hasExistingUnknown);
            store(b, field, mode, CodeBlock.of("new $T()", oneofCaseType(c)));
        } else if (c.selfMessage) {
            readOneofSelfMessage(b, field, mode, c, freshMessage);
            removeAllOneofUnknowns(b, plan, mode, enumCaseNumbers, hasExistingUnknown);
        } else if (c.payload.kind == FieldKind.MESSAGE) {
            readOneofWrappedMessage(b, field, mode, c, freshMessage);
            removeAllOneofUnknowns(b, plan, mode, enumCaseNumbers, hasExistingUnknown);
        } else if (c.payload.kind == FieldKind.ENUM) {
            readOneofEnum(b, field, mode, plan, cp, enumCaseNumbers, hasExistingUnknown);
        } else {
            CodeBlock read = readCall(c.payload);
            if (c.payload.adapterType != null) {
                read = fromWire(c.payload, read);
            }
            if (c.accessor == null) {
                store(b, field, mode, read);
            } else {
                store(b, field, mode, CodeBlock.of("new $T($L)", oneofCaseType(c), read));
            }
            removeAllOneofUnknowns(b, plan, mode, enumCaseNumbers, hasExistingUnknown);
        }
    }

    private static void readOneofSelfMessage(
        CodeBlock.Builder b, FieldModel field, ReadMode mode, OneofCaseModel c, boolean freshMessage) {
        TypeName caseType = oneofCaseType(c);
        if (freshMessage) {
            if (mode.usesLocals()) {
                emitReadMessageFreshAssign(b, c.payload, mode.localRef(field));
            } else {
                emitReadMessageFresh(b, c.payload, caseType, "_val");
                store(b, field, mode, CodeBlock.of("_val"));
            }
            return;
        }
        if (mode.usesLocals()) {
            b.addStatement("$T _cur = $L instanceof $T _prev ? _prev : null",
                caseType, mode.localRef(field), caseType);
        } else {
            b.addStatement("Object _raw = $L", field.accessOn("msg"));
            b.addStatement("$T _cur = _raw instanceof $T _prev ? _prev : null", caseType, caseType);
        }
        emitReadMessageMerge(b, c.payload, caseType, "_cur", "_val");
        store(b, field, mode, CodeBlock.of("_val"));
    }

    private static void readOneofWrappedMessage(
        CodeBlock.Builder b, FieldModel field, ReadMode mode, OneofCaseModel c, boolean freshMessage) {
        TypeName caseType = oneofCaseType(c);
        TypeName payloadType = javaType(c.payload);
        if (freshMessage) {
            emitReadMessageFresh(b, c.payload, payloadType, "_val");
            store(b, field, mode, CodeBlock.of("new $T(_val)", caseType));
            return;
        }
        if (mode.usesLocals()) {
            b.addStatement("$T _cur = $L instanceof $T _prev ? _prev.$L : null",
                payloadType, mode.localRef(field), caseType, c.accessor);
        } else {
            b.addStatement("Object _raw = $L", field.accessOn("msg"));
            b.addStatement("$T _cur = _raw instanceof $T _prev ? _prev.$L : null",
                payloadType, caseType, c.accessor);
        }
        emitReadMessageMerge(b, c.payload, payloadType, "_cur", "_val");
        store(b, field, mode, CodeBlock.of("new $T(_val)", caseType));
    }

    private static void readOneofEnum(
        CodeBlock.Builder b,
        FieldModel field,
        ReadMode mode,
        WireMessagePlan plan,
        WireOneofCasePlan cp,
        List<Integer> enumCaseNumbers,
        boolean hasExistingUnknown) {
        OneofCaseModel c = cp.oneofCase();
        EnumModel enums = c.payload.enumModel;
        if (plan.model().unknown == null) {
            if (enums.unrecognized != null || c.accessor == null) {
                CodeBlock decoded = CodeBlock.of("$L(reader.readEnum())", enumFrom(enums));
                CodeBlock constructed = c.accessor == null
                    ? decoded
                    : CodeBlock.of("new $T($L)", oneofCaseType(c), decoded);
                store(b, field, mode, constructed);
                return;
            }
            b.addStatement("$T _e = $L(reader.readEnum())", enumType(enums), enumFrom(enums));
            b.beginControlFlow("if (_e != null)");
            store(b, field, mode, CodeBlock.of("new $T(_e)", oneofCaseType(c)));
            b.nextControlFlow("else");
            store(b, field, mode, CodeBlock.of("null"));
            b.endControlFlow();
            return;
        }
        b.addStatement("int _n = reader.readEnum()");
        b.addStatement("$T _e = $L(_n)", enumType(enums), enumFrom(enums));
        CodeBlock constructed = c.accessor == null
            ? CodeBlock.of("_e")
            : CodeBlock.of("new $T(_e)", oneofCaseType(c));
        if (enums.unrecognized != null) {
            b.beginControlFlow("if (_e == $L)", enumConstant(enums, enums.unrecognized));
            removeOtherOneofUnknowns(b, plan, mode, enumCaseNumbers, c.number, hasExistingUnknown);
            mergeUnknownVarint(b, plan, mode, cp.tagConst(), hasExistingUnknown);
            store(b, field, mode, constructed);
            b.nextControlFlow("else");
            removeAllOneofUnknowns(b, plan, mode, enumCaseNumbers, hasExistingUnknown);
            store(b, field, mode, constructed);
            b.endControlFlow();
        } else {
            b.beginControlFlow("if (_e != null)");
            removeAllOneofUnknowns(b, plan, mode, enumCaseNumbers, hasExistingUnknown);
            store(b, field, mode, constructed);
            b.nextControlFlow("else");
            removeOtherOneofUnknowns(b, plan, mode, enumCaseNumbers, c.number, hasExistingUnknown);
            mergeUnknownVarint(b, plan, mode, cp.tagConst(), hasExistingUnknown);
            store(b, field, mode, CodeBlock.of("null"));
            b.endControlFlow();
        }
    }

    private static void readRepeated(
        CodeBlock.Builder b, WireFieldPlan fp, ReadMode mode, WireMessagePlan plan, boolean hasExistingUnknown) {
        FieldModel field = fp.field();
        if (fp.acceptsPacked() && fp.usesPackedWire()) {
            b.beginControlFlow("case $L, $L ->", fp.unpackedTagConst(), fp.packedTagConst());
            ensureRepeated(b, field, mode);
            b.beginControlFlow("if (reader.wireType() == $T.LEN)", WIRE_TYPE);
            b.addStatement("$L", packedWireReadCall(field, repeatedVar(mode, field)));
            b.nextControlFlow("else");
            repeatedAdd(b, fp, mode, plan, hasExistingUnknown);
            b.endControlFlow();
            b.endControlFlow();
            return;
        }
        if (fp.acceptsPacked()) {
            b.beginControlFlow("case $L, $L ->", fp.unpackedTagConst(), fp.packedTagConst());
            b.beginControlFlow("if (reader.wireType() == $T.LEN)", WIRE_TYPE);
            emitPackedNonWireBody(b, fp, mode, plan, false, hasExistingUnknown);
            b.nextControlFlow("else");
            ensureRepeated(b, field, mode);
            repeatedAdd(b, fp, mode, plan, hasExistingUnknown);
            b.endControlFlow();
            b.endControlFlow();
        } else {
            b.beginControlFlow("case $L ->", fp.unpackedTagConst());
            ensureRepeated(b, field, mode);
            repeatedAdd(b, fp, mode, plan, hasExistingUnknown);
            b.endControlFlow();
        }
    }

    private static void readPackedSpec(
        CodeBlock.Builder b,
        WireFieldPlan fp,
        WireMessagePlan plan,
        ReadMode mode,
        boolean hasExistingUnknown) {
        FieldModel field = fp.field();
        if (fp.usesPackedWire()) {
            if (!mode.usesLocals()) {
                ensureRepeatedDirect(b, field);
            }
            b.addStatement("$L", packedWireReadCall(field, repeatedVar(mode, field)));
            return;
        }
        emitPackedNonWireBody(b, fp, mode, plan, !mode.usesLocals(), hasExistingUnknown);
    }

    private static void emitPackedNonWireBody(
        CodeBlock.Builder b,
        WireFieldPlan fp,
        ReadMode mode,
        WireMessagePlan plan,
        boolean directEnsure,
        boolean hasExistingUnknown) {
        FieldModel field = fp.field();
        int width = packedFixedWidth(field.element);
        b.addStatement("int _oldLimit = reader.pushLengthDelimited()");
        if (width == 8) {
            b.addStatement("int _rem = reader.remaining()");
            b.beginControlFlow("if ((_rem & 7) != 0)");
            b.addStatement(
                "throw $T.decodeError(\"truncated message: packed fixed64 length \" + _rem"
                    + " + \" is not a multiple of 8\")",
                PROTO_EXCEPTION);
            b.endControlFlow();
        } else if (width == 4) {
            b.addStatement("int _rem = reader.remaining()");
            b.beginControlFlow("if ((_rem & 3) != 0)");
            b.addStatement(
                "throw $T.decodeError(\"truncated message: packed fixed32 length \" + _rem"
                    + " + \" is not a multiple of 4\")",
                PROTO_EXCEPTION);
            b.endControlFlow();
        }
        if (directEnsure) {
            ensureRepeatedDirect(b, field);
        } else {
            ensureRepeated(b, field, mode);
        }
        b.beginControlFlow("while (reader.remaining() > 0)");
        repeatedAdd(b, fp, mode, plan, hasExistingUnknown);
        b.endControlFlow();
        b.addStatement("reader.popLimit(_oldLimit)");
    }

    private static void ensureRepeatedDirect(CodeBlock.Builder b, FieldModel field) {
        String col = collectionCacheVar(field);
        emitDirectRepeatedEnsure(b, field, col);
        EmitSupport.assign(b, field, "msg", col);
    }

    private static void ensureRepeated(CodeBlock.Builder b, FieldModel field, ReadMode mode) {
        if (field.array) {
            String builderVar = arrayBuilderRef(mode, field);
            b.beginControlFlow("if ($L == null)", builderVar);
            b.addStatement("$L = new $T()", builderVar, arrayBuilderType(field));
            seedArrayBuilder(b, field, mode);
            b.endControlFlow();
            return;
        }
        if (mode.usesLocals()) {
            return;
        }
        if (usesColCache(mode)) {
            String col = collectionCacheVar(field);
            b.beginControlFlow("if ($L == null)", col);
            ensureRepeatedDirect(b, field);
            b.endControlFlow();
            return;
        }
        if (field.accessKind == AccessKind.FIELD) {
            String access = field.accessOn("msg");
            b.addStatement("$L = $L", access, collectionEnsure(access, field));
        } else {
            b.addStatement("$T $L = $L", javaType(field), field.localName, field.accessOn("msg"));
            b.addStatement("$L = $L", field.localName, collectionEnsure(field.localName, field));
            EmitSupport.assign(b, field, "msg", field.localName);
        }
    }

    private static void emitDirectRepeatedEnsure(CodeBlock.Builder b, FieldModel field, String col) {
        if (usesMonomorphicEnsure(field)) {
            b.addStatement("$L = $L", col, collectionEnsure(field.accessOn("msg"), field));
            return;
        }
        b.addStatement("$T _cur = $L", javaType(field), field.accessOn("msg"));
        if (PrimitiveListSpec.isConcreteList(field)) {
            b.addStatement("$L = _cur != null ? _cur : $L", col, newImpl(field));
            return;
        }
        ClassName impl = implType(field);
        TypeName raw = rawTypeName(javaType(field));
        if ((field.collectionKind == CollectionKind.LIST && ARRAY_LIST.equals(impl) && ARRAY_LIST.equals(raw))
            || (field.collectionKind == CollectionKind.SET
                && (HASH_SET.equals(impl) || LINKED_HASH_SET.equals(impl))
                && (HASH_SET.equals(raw) || LINKED_HASH_SET.equals(raw)))) {
            b.addStatement("$L = _cur != null ? _cur : $L", col, newImpl(field));
            return;
        }
        b.beginControlFlow("if (_cur == null)");
        b.addStatement("$L = $L", col, newImpl(field));
        b.nextControlFlow("else");
        b.addStatement("$L = $L", col, collectionEnsure("_cur", field));
        b.endControlFlow();
    }

    private static void readMessage(CodeBlock.Builder b, FieldModel field, ReadMode mode, boolean freshMessage) {
        if (field.javaOptional) {
            TypeName msgType = optionalValueType(field);
            if (freshMessage) {
                emitReadMessageFresh(b, field, msgType, "_val");
                store(b, field, mode, CodeBlock.of("$T.of(_val)", OPTIONAL));
                return;
            }
            String currentExpr = mode.usesLocals() ? mode.localRef(field) : field.accessOn("msg");
            b.addStatement("$T _opt = $L", javaType(field), currentExpr);
            b.addStatement("$T _cur = _opt != null && _opt.isPresent() ? _opt.get() : null", msgType);
            emitReadMessageMerge(b, field, msgType, "_cur", "_val");
            store(b, field, mode, CodeBlock.of("$T.of(_val)", OPTIONAL));
            return;
        }
        TypeName msgType = javaType(field);
        if (freshMessage) {
            if (mode.usesLocals()) {
                emitReadMessageFreshAssign(b, field, mode.localRef(field));
            } else {
                emitReadMessageFresh(b, field, msgType, "_val");
                store(b, field, mode, CodeBlock.of("_val"));
            }
            return;
        }
        String currentExpr = mode.usesLocals() ? mode.localRef(field) : field.accessOn("msg");
        b.addStatement("$T _cur = $L", msgType, currentExpr);
        emitReadMessageMerge(b, field, msgType, "_cur", "_val");
        store(b, field, mode, CodeBlock.of("_val"));
    }

    private static void seedArrayBuilder(CodeBlock.Builder b, FieldModel field, ReadMode mode) {
        String existing = mode.usesLocals()
            ? mode.localRef(field)
            : field.accessOn("msg");
        String builderVar = arrayBuilderRef(mode, field);
        PrimitiveListSpec spec = PrimitiveListSpec.of(field);
        b.beginControlFlow("if ($L != null)", existing);
        b.beginControlFlow("for ($T _item : $L)", javaType(field.element), existing);
        if (spec != null) {
            b.addStatement("$L.$L(_item)", builderVar, spec.add());
        } else {
            b.addStatement("$L.add(_item)", builderVar);
        }
        b.endControlFlow();
        b.endControlFlow();
    }

    private static void repeatedAdd(
        CodeBlock.Builder b, WireFieldPlan fp, ReadMode mode, WireMessagePlan plan, boolean hasExistingUnknown) {
        FieldModel field = fp.field();
        if (field.element.kind == FieldKind.ENUM) {
            EnumModel enums = field.element.enumModel;
            if (plan.model().unknown == null) {
                b.addStatement("$T _item = $L(reader.readEnum())", enumType(enums), enumFrom(enums));
                if (enums.unrecognized != null) {
                    b.beginControlFlow("if (_item != $L)", enumConstant(enums, enums.unrecognized));
                    repeatedAddValue(b, field, mode, CodeBlock.of("_item"));
                    b.endControlFlow();
                } else {
                    b.beginControlFlow("if (_item != null)");
                    repeatedAddValue(b, field, mode, CodeBlock.of("_item"));
                    b.endControlFlow();
                }
                return;
            }
            b.addStatement("int _n = reader.readEnum()");
            b.addStatement("$T _item = $L(_n)", enumType(enums), enumFrom(enums));
            String tag = fp.unpackedTagConst();
            if (enums.unrecognized != null) {
                b.beginControlFlow("if (_item == $L)", enumConstant(enums, enums.unrecognized));
                mergeUnknownVarint(b, plan, mode, tag, hasExistingUnknown);
                b.nextControlFlow("else");
                repeatedAddValue(b, field, mode, CodeBlock.of("_item"));
                b.endControlFlow();
            } else {
                b.beginControlFlow("if (_item != null)");
                repeatedAddValue(b, field, mode, CodeBlock.of("_item"));
                b.nextControlFlow("else");
                mergeUnknownVarint(b, plan, mode, tag, hasExistingUnknown);
                b.endControlFlow();
            }
            return;
        }
        if (field.element.kind == FieldKind.MESSAGE) {
            emitReadMessageFresh(b, field.element, javaType(field.element), "_val");
            repeatedAddValue(b, field, mode, CodeBlock.of("_val"));
            return;
        }
        CodeBlock addend = readCall(field.element);
        if (field.element.adapterType != null) {
            addend = fromWire(field.element, addend);
        }
        repeatedAddValue(b, field, mode, addend);
    }

    private static void repeatedAddValue(CodeBlock.Builder b, FieldModel field, ReadMode mode, CodeBlock addend) {
        String target = repeatedVar(mode, field);
        PrimitiveListSpec spec = PrimitiveListSpec.of(field);
        if (spec != null && (field.array || PrimitiveListSpec.isConcreteList(field))) {
            b.addStatement("$L.$L($L)", target, spec.add(), addend);
            return;
        }
        CodeBlock add = primitiveAdd(field, target, addend);
        if (add != null) {
            b.addStatement("$L", add);
        } else {
            b.addStatement("$L.add($L)", target, addend);
        }
    }

    private static void ensureMapDirect(CodeBlock.Builder b, FieldModel field) {
        String col = collectionCacheVar(field);
        emitDirectMapEnsure(b, field, col);
        EmitSupport.assign(b, field, "msg", col);
    }

    private static void ensureMap(CodeBlock.Builder b, FieldModel field, ReadMode mode) {
        if (mode.usesLocals()) {
            return;
        }
        if (usesColCache(mode)) {
            String col = collectionCacheVar(field);
            b.beginControlFlow("if ($L == null)", col);
            ensureMapDirect(b, field);
            b.endControlFlow();
            return;
        }
        if (field.accessKind == AccessKind.FIELD) {
            String access = field.accessOn("msg");
            b.addStatement("$L = $L", access, mapEnsure(access, field));
        } else {
            b.addStatement("$T $L = $L", javaType(field), field.localName, field.accessOn("msg"));
            b.addStatement("$L = $L", field.localName, mapEnsure(field.localName, field));
            EmitSupport.assign(b, field, "msg", field.localName);
        }
    }

    private static void emitDirectMapEnsure(CodeBlock.Builder b, FieldModel field, String col) {
        if (usesMonomorphicEnsure(field)) {
            b.addStatement("$L = $L", col, mapEnsure(field.accessOn("msg"), field));
            return;
        }
        b.addStatement("$T _cur = $L", javaType(field), field.accessOn("msg"));
        ClassName impl = implType(field);
        TypeName raw = rawTypeName(javaType(field));
        if ((HASH_MAP.equals(impl) || LINKED_HASH_MAP.equals(impl))
            && (HASH_MAP.equals(raw) || LINKED_HASH_MAP.equals(raw))) {
            b.addStatement("$L = _cur != null ? _cur : $L", col, newImpl(field));
            return;
        }
        b.beginControlFlow("if (_cur == null)");
        b.addStatement("$L = $L", col, newImpl(field));
        b.nextControlFlow("else");
        b.addStatement("$L = $L", col, mapEnsure("_cur", field));
        b.endControlFlow();
    }

    private static CodeBlock collectionEnsure(String container, FieldModel field) {
        TypeName raw = rawTypeName(javaType(field));
        ClassName impl = implType(field);
        if (field.collectionKind == CollectionKind.LIST && LIST.equals(raw) && !field.array) {
            PrimitiveListSpec spec = PrimitiveListSpec.of(field);
            if (spec != null) {
                return CodeBlock.of("$T.$L($L)", PROTO_LISTS, primitiveEnsureMethod(spec), container);
            }
            if (ARRAY_LIST.equals(impl)) {
                return CodeBlock.of("$T.ensureArrayList($L)", PROTO_LISTS, container);
            }
        }
        if (field.collectionKind == CollectionKind.SET && SET.equals(raw) && LINKED_HASH_SET.equals(impl)) {
            return CodeBlock.of("$T.ensureLinkedHashSet($L)", PROTO_LISTS, container);
        }
        CodeBlock ctor = implConstructorRef(field);
        return switch (field.collectionKind) {
            case SET -> CodeBlock.of("$T.ensureMutableSet($L, $L)", PROTO_LISTS, container, ctor);
            case COLLECTION -> CodeBlock.of("$T.ensureMutableCollection($L, $L)", PROTO_LISTS, container, ctor);
            case LIST -> PrimitiveListSpec.of(field) != null && !field.array
                ? CodeBlock.of("$T.ensureMutablePrimitiveList($L, $L)", PROTO_LISTS, container, ctor)
                : CodeBlock.of("$T.ensureMutableList($L, $L)", PROTO_LISTS, container, ctor);
            case NONE -> throw new IllegalStateException("unexpected non-collection field " + field.name);
        };
    }

    private static CodeBlock mapEnsure(String container, FieldModel field) {
        if (MAP.equals(rawTypeName(javaType(field))) && LINKED_HASH_MAP.equals(implType(field))) {
            return CodeBlock.of("$T.ensureLinkedHashMap($L)", PROTO_LISTS, container);
        }
        return CodeBlock.of("$T.ensureMutableMap($L, $L)", PROTO_LISTS, container, implConstructorRef(field));
    }

    private static boolean usesMonomorphicEnsure(FieldModel field) {
        TypeName raw = rawTypeName(javaType(field));
        ClassName impl = implType(field);
        if (field.kind == FieldKind.MAP) {
            return MAP.equals(raw) && LINKED_HASH_MAP.equals(impl);
        }
        if (field.collectionKind == CollectionKind.LIST && LIST.equals(raw) && !field.array) {
            return PrimitiveListSpec.of(field) != null || ARRAY_LIST.equals(impl);
        }
        return field.collectionKind == CollectionKind.SET && SET.equals(raw) && LINKED_HASH_SET.equals(impl);
    }

    private static String primitiveEnsureMethod(PrimitiveListSpec spec) {
        return switch (spec) {
            case INT -> "ensureIntList";
            case LONG -> "ensureLongList";
            case FLOAT -> "ensureFloatList";
            case DOUBLE -> "ensureDoubleList";
            case BOOLEAN -> "ensureBooleanList";
        };
    }

    private static CodeBlock primitiveAdd(FieldModel field, String list, CodeBlock value) {
        PrimitiveListSpec spec = PrimitiveListSpec.of(field);
        if (spec == null) {
            return null;
        }
        return CodeBlock.of("$T.$L($L, $L)", PROTO_LISTS, spec.add(), list, value);
    }

    private static void store(CodeBlock.Builder b, FieldModel field, ReadMode mode, CodeBlock expr) {
        if (mode.usesLocals()) {
            b.addStatement("$L = $L", mode.localRef(field), expr);
        } else {
            EmitSupport.assign(b, field, "msg", expr);
        }
    }

    private static String unknownBuilderRef(ReadMode mode) {
        return mode == ReadMode.LOCALS_SPLIT ? "_s._ub" : "_ub";
    }

    private static String existingUnknownRef(ReadMode mode, boolean hasExistingUnknown) {
        if (!hasExistingUnknown) {
            return "null";
        }
        return mode == ReadMode.LOCALS_SPLIT ? "_s._existingUnknown" : "_existingUnknown";
    }

    private static void unknownDefault(
        CodeBlock.Builder b, WireMessagePlan plan, ReadMode mode, boolean hasExistingUnknown) {
        if (plan.model().unknown != null) {
            if (plan.usesLazyUnknown()) {
                String ub = unknownBuilderRef(mode);
                b.beginControlFlow("default ->");
                b.beginControlFlow("if ($L == null)", ub);
                if (hasExistingUnknown) {
                    b.addStatement("$L = $T.builder($L)", ub, UNKNOWN_FIELDS, existingUnknownRef(mode, true));
                } else {
                    b.addStatement("$L = $T.builder()", ub, UNKNOWN_FIELDS);
                }
                b.endControlFlow();
                b.addStatement("$L.merge(reader)", ub);
                b.endControlFlow();
            } else {
                b.addStatement("default -> $L.merge(reader)", unknownBuilderRef(mode));
            }
        } else {
            b.addStatement("default -> reader.skipField()");
        }
    }

    private static void mergeUnknownVarint(
        CodeBlock.Builder b, WireMessagePlan plan, ReadMode mode, String tag, boolean hasExistingUnknown) {
        if (plan.model().unknown == null) {
            return;
        }
        String ub = unknownBuilderRef(mode);
        if (plan.usesLazyUnknown()) {
            b.addStatement("$L = _mergeUnknownVarint($L, $L, $L, _n)",
                ub, ub, existingUnknownRef(mode, hasExistingUnknown), tag);
        } else {
            b.addStatement("$L.mergeVarint($L, _n)", ub, tag);
        }
    }

    private static void removeUnknownField(
        CodeBlock.Builder b, WireMessagePlan plan, ReadMode mode, int fieldNumber, boolean hasExistingUnknown) {
        if (plan.model().unknown == null) {
            return;
        }
        String ub = unknownBuilderRef(mode);
        if (plan.usesLazyUnknown()) {
            b.addStatement("$L = _removeUnknownField($L, $L, $L)",
                ub, ub, existingUnknownRef(mode, hasExistingUnknown), fieldNumber);
        } else {
            b.addStatement("$L.removeField($L)", ub, fieldNumber);
        }
    }

    private static void removeAllOneofUnknowns(
        CodeBlock.Builder b,
        WireMessagePlan plan,
        ReadMode mode,
        List<Integer> enumCaseNumbers,
        boolean hasExistingUnknown) {
        if (plan.model().unknown == null || enumCaseNumbers.isEmpty()) {
            return;
        }
        if (enumCaseNumbers.size() == 1) {
            removeUnknownField(b, plan, mode, enumCaseNumbers.getFirst(), hasExistingUnknown);
            return;
        }
        removeUnknownFieldsConst(b, plan, mode, oneofEnumConst(enumCaseNumbers.getFirst()), hasExistingUnknown);
    }

    private static void removeOtherOneofUnknowns(
        CodeBlock.Builder b,
        WireMessagePlan plan,
        ReadMode mode,
        List<Integer> enumCaseNumbers,
        int excluded,
        boolean hasExistingUnknown) {
        if (plan.model().unknown == null || enumCaseNumbers.size() <= 1) {
            return;
        }
        if (enumCaseNumbers.size() == 2) {
            int other = enumCaseNumbers.getFirst() == excluded ? enumCaseNumbers.get(1) : enumCaseNumbers.getFirst();
            removeUnknownField(b, plan, mode, other, hasExistingUnknown);
            return;
        }
        removeUnknownFieldsConst(
            b, plan, mode, oneofEnumExcludedConst(enumCaseNumbers.getFirst(), excluded), hasExistingUnknown);
    }

    private static void removeUnknownFieldsConst(
        CodeBlock.Builder b, WireMessagePlan plan, ReadMode mode, String constName, boolean hasExistingUnknown) {
        String ub = unknownBuilderRef(mode);
        if (plan.usesLazyUnknown()) {
            b.addStatement("$L = _removeUnknownFields($L, $L, $L)",
                ub, ub, existingUnknownRef(mode, hasExistingUnknown), constName);
        } else {
            b.addStatement("$L.removeFields($L)", ub, constName);
        }
    }
}

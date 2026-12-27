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

package io.github.rawvoid.protovia.processor.gen;

import com.palantir.javapoet.ClassName;
import com.palantir.javapoet.CodeBlock;
import com.palantir.javapoet.TypeName;
import io.github.rawvoid.protovia.processor.model.AccessKind;
import io.github.rawvoid.protovia.processor.model.CollectionKind;
import io.github.rawvoid.protovia.processor.model.EnumModel;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.Names;
import io.github.rawvoid.protovia.processor.model.OneofCaseModel;
import io.github.rawvoid.protovia.processor.model.PrimitiveListSpec;

import java.util.List;

import static io.github.rawvoid.protovia.processor.gen.GenTypes.ARRAY_LIST;
import static io.github.rawvoid.protovia.processor.gen.GenTypes.HASH_MAP;
import static io.github.rawvoid.protovia.processor.gen.GenTypes.HASH_SET;
import static io.github.rawvoid.protovia.processor.gen.GenTypes.LINKED_HASH_MAP;
import static io.github.rawvoid.protovia.processor.gen.GenTypes.LINKED_HASH_SET;
import static io.github.rawvoid.protovia.processor.gen.GenTypes.OPTIONAL;
import static io.github.rawvoid.protovia.processor.gen.GenTypes.PROTO_EXCEPTION;
import static io.github.rawvoid.protovia.processor.gen.GenTypes.UNKNOWN_FIELDS;
import static io.github.rawvoid.protovia.processor.gen.GenTypes.WIRE_TYPE;
import static io.github.rawvoid.protovia.processor.gen.GenTypes.enumConstant;
import static io.github.rawvoid.protovia.processor.gen.GenTypes.enumType;
import static io.github.rawvoid.protovia.processor.gen.GenTypes.implType;
import static io.github.rawvoid.protovia.processor.gen.GenTypes.javaType;
import static io.github.rawvoid.protovia.processor.gen.GenTypes.newImpl;
import static io.github.rawvoid.protovia.processor.gen.GenTypes.oneofCaseType;
import static io.github.rawvoid.protovia.processor.gen.GenTypes.optionalValueType;
import static io.github.rawvoid.protovia.processor.gen.GenTypes.primitiveListType;
import static io.github.rawvoid.protovia.processor.gen.GenTypes.rawTypeName;
import static io.github.rawvoid.protovia.processor.gen.ReadMode.collectionCacheVar;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.collectionEnsure;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.emitReadMessageFresh;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.emitReadMessageMerge;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.fromWire;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.isConcretePrimitiveList;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.mapEnsure;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.oneofEnumConstName;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.oneofEnumExcludedConstName;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.oneofEnumNumbers;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.packedWireReadCall;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.primitiveAdd;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.readCall;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.usesMonomorphicEnsure;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.usesPackedWire;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.wrapOptional;
import static io.github.rawvoid.protovia.processor.gen.WireTypes.packedFixedWidth;
import static io.github.rawvoid.protovia.processor.model.Names.enumFrom;
import static io.github.rawvoid.protovia.processor.model.Names.mapEntryRead;

/**
 * Emits per-field wire-read primitives shared by POJO and immutable read paths.
 *
 * @author Rawvoid
 */
final class FieldReadEmitter {

    private FieldReadEmitter() {
    }

    static void readLoop(CodeBlock.Builder b, MessageModel model, ReadMode mode) {
        b.addStatement("int tag");
        b.beginControlFlow("while ((tag = reader.readTag()) != 0)");
        b.beginControlFlow("switch (tag)");
        for (FieldModel field : model.fields) {
            readCases(b, field, mode, model);
        }
        unknownDefault(b, model, mode);
        b.endControlFlow();
        b.endControlFlow();
    }

    static void readCases(CodeBlock.Builder b, FieldModel field, ReadMode mode, MessageModel model) {
        String tag = Names.tagConstant(field.number);
        switch (field.kind) {
            case SCALAR -> {
                b.beginControlFlow("case $L ->", tag);
                readScalar(b, field, mode);
                b.endControlFlow();
            }
            case ENUM -> {
                b.beginControlFlow("case $L ->", tag);
                readEnumField(b, field, mode, model, tag);
                b.endControlFlow();
            }
            case MESSAGE -> {
                b.beginControlFlow("case $L ->", tag);
                readMessage(b, field, mode);
                b.endControlFlow();
            }
            case REPEATED -> readRepeated(b, field, mode, tag, model);
            case MAP -> {
                b.beginControlFlow("case $L ->", tag);
                ensureMap(b, field, mode);
                emitMapEntryReadCall(b, field, mode, model);
                b.endControlFlow();
            }
            case ONEOF -> readOneof(b, field, mode, model);
        }
    }

    static void readScalar(CodeBlock.Builder b, FieldModel field, ReadMode mode) {
        CodeBlock read = readCall(field);
        if (field.adapterType != null) {
            read = fromWire(field, read);
        }
        store(b, field, mode, wrapOptional(field, read));
    }

    static void emitMapEntryReadCall(CodeBlock.Builder b, FieldModel field, ReadMode mode, MessageModel model) {
        if (field.mapValue.kind == FieldKind.ENUM && model.unknown != null) {
            if (mode.usesLazyUnknown()) {
                b.addStatement("$L = $L(reader, $L, $L, $L)",
                    mode.unknownBuilderRef(),
                    mapEntryRead(field),
                    mode.mapVar(field),
                    mode.unknownBuilderRef(),
                    mode.existingUnknownRef());
            } else {
                b.addStatement("$L(reader, $L, $L)",
                    mapEntryRead(field), mode.mapVar(field), mode.unknownBuilderRef());
            }
        } else {
            b.addStatement("$L(reader, $L)", mapEntryRead(field), mode.mapVar(field));
        }
    }

    static void readEnumField(
        CodeBlock.Builder b, FieldModel field, ReadMode mode, MessageModel model, String tag) {
        if (model.unknown == null) {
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
            mergeUnknownVarint(b, model, mode, tag);
            store(b, field, mode, wrapOptional(field, "_e"));
            b.nextControlFlow("else");
            removeUnknownField(b, model, mode, field.number);
            store(b, field, mode, wrapOptional(field, "_e"));
            b.endControlFlow();
        } else {
            b.beginControlFlow("if (_e != null)");
            removeUnknownField(b, model, mode, field.number);
            store(b, field, mode, wrapOptional(field, "_e"));
            b.nextControlFlow("else");
            mergeUnknownVarint(b, model, mode, tag);
            store(b, field, mode, field.javaOptional
                ? CodeBlock.of("$T.empty()", OPTIONAL)
                : CodeBlock.of("null"));
            b.endControlFlow();
        }
    }

    private static void readOneof(CodeBlock.Builder b, FieldModel field, ReadMode mode, MessageModel model) {
        List<Integer> enumCaseNumbers = oneofEnumNumbers(field);
        for (OneofCaseModel c : field.oneofCases) {
            b.beginControlFlow("case $L ->", c.tagConstant);
            readOneofCase(b, field, mode, model, c, enumCaseNumbers);
            b.endControlFlow();
        }
    }

    static void readOneofCase(
        CodeBlock.Builder b,
        FieldModel field,
        ReadMode mode,
        MessageModel model,
        OneofCaseModel c,
        List<Integer> enumCaseNumbers) {
        if (c.empty()) {
            b.addStatement("int _old = reader.pushLengthDelimited()");
            b.beginControlFlow("while (reader.readTag() != 0)");
            b.addStatement("reader.skipField()");
            b.endControlFlow();
            b.addStatement("reader.popLimit(_old)");
            removeAllOneofUnknowns(b, model, mode, enumCaseNumbers);
            store(b, field, mode, CodeBlock.of("new $T()", oneofCaseType(c)));
        } else if (c.selfMessage) {
            readOneofSelfMessage(b, field, mode, c);
            removeAllOneofUnknowns(b, model, mode, enumCaseNumbers);
        } else if (c.payload.kind == FieldKind.MESSAGE) {
            readOneofWrappedMessage(b, field, mode, c);
            removeAllOneofUnknowns(b, model, mode, enumCaseNumbers);
        } else if (c.payload.kind == FieldKind.ENUM) {
            readOneofEnum(b, field, mode, model, c, enumCaseNumbers);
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
            removeAllOneofUnknowns(b, model, mode, enumCaseNumbers);
        }
    }

    private static void readOneofSelfMessage(
        CodeBlock.Builder b, FieldModel field, ReadMode mode, OneofCaseModel c) {
        TypeName caseType = oneofCaseType(c);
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
        CodeBlock.Builder b, FieldModel field, ReadMode mode, OneofCaseModel c) {
        TypeName caseType = oneofCaseType(c);
        TypeName payloadType = javaType(c.payload);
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
        MessageModel model,
        OneofCaseModel c,
        List<Integer> enumCaseNumbers) {
        EnumModel enums = c.payload.enumModel;
        if (model.unknown == null) {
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
            removeOtherOneofUnknowns(b, model, mode, enumCaseNumbers, c.number);
            mergeUnknownVarint(b, model, mode, c.tagConstant);
            store(b, field, mode, constructed);
            b.nextControlFlow("else");
            removeAllOneofUnknowns(b, model, mode, enumCaseNumbers);
            store(b, field, mode, constructed);
            b.endControlFlow();
        } else {
            b.beginControlFlow("if (_e != null)");
            removeAllOneofUnknowns(b, model, mode, enumCaseNumbers);
            store(b, field, mode, constructed);
            b.nextControlFlow("else");
            removeOtherOneofUnknowns(b, model, mode, enumCaseNumbers, c.number);
            mergeUnknownVarint(b, model, mode, c.tagConstant);
            store(b, field, mode, CodeBlock.of("null"));
            b.endControlFlow();
        }
    }

    private static void readRepeated(
        CodeBlock.Builder b, FieldModel field, ReadMode mode, String tag, MessageModel model) {
        if (field.packable() && usesPackedWire(field)) {
            b.beginControlFlow("case $L, $L_PACKED ->", tag, tag);
            ensureRepeated(b, field, mode);
            b.beginControlFlow("if (reader.wireType() == $T.LEN)", WIRE_TYPE);
            b.addStatement("$L", packedWireReadCall(field, mode.repeatedVar(field)));
            b.nextControlFlow("else");
            repeatedAdd(b, field, mode, model);
            b.endControlFlow();
            b.endControlFlow();
            return;
        }
        if (field.packable()) {
            b.beginControlFlow("case $L, $L_PACKED ->", tag, tag);
            b.beginControlFlow("if (reader.wireType() == $T.LEN)", WIRE_TYPE);
            emitPackedNonWireBody(b, field, mode, model, false);
            b.nextControlFlow("else");
            ensureRepeated(b, field, mode);
            repeatedAdd(b, field, mode, model);
            b.endControlFlow();
            b.endControlFlow();
        } else {
            b.beginControlFlow("case $L ->", tag);
            ensureRepeated(b, field, mode);
            repeatedAdd(b, field, mode, model);
            b.endControlFlow();
        }
    }

    static void readPackedSpec(CodeBlock.Builder b, FieldModel field, MessageModel model) {
        if (usesPackedWire(field)) {
            ensureRepeatedDirect(b, field);
            b.addStatement("$L", packedWireReadCall(field, ReadMode.POJO.repeatedVar(field)));
            return;
        }
        emitPackedNonWireBody(b, field, ReadMode.POJO, model, true);
    }

    private static void emitPackedNonWireBody(
        CodeBlock.Builder b, FieldModel field, ReadMode mode, MessageModel model, boolean directEnsure) {
        int width = packedFixedWidth(field.element);
        b.addStatement("int _oldLimit = reader.pushLengthDelimited()");
        if (width == 8) {
            b.addStatement("int _rem = reader.remaining()");
            b.beginControlFlow("if ((_rem & 7) != 0)");
            b.addStatement("throw $T.truncated(\"packed fixed64 length \" + _rem + \" is not a multiple of 8\")",
                PROTO_EXCEPTION);
            b.endControlFlow();
        } else if (width == 4) {
            b.addStatement("int _rem = reader.remaining()");
            b.beginControlFlow("if ((_rem & 3) != 0)");
            b.addStatement("throw $T.truncated(\"packed fixed32 length \" + _rem + \" is not a multiple of 4\")",
                PROTO_EXCEPTION);
            b.endControlFlow();
        }
        if (directEnsure) {
            ensureRepeatedDirect(b, field);
        } else {
            ensureRepeated(b, field, mode);
        }
        b.beginControlFlow("while (reader.remaining() > 0)");
        repeatedAdd(b, field, mode, model);
        b.endControlFlow();
        b.addStatement("reader.popLimit(_oldLimit)");
    }

    static void ensureRepeatedDirect(CodeBlock.Builder b, FieldModel field) {
        String col = collectionCacheVar(field);
        emitDirectRepeatedEnsure(b, field, col);
        assign(b, field, "msg", col);
    }

    private static void ensureRepeated(CodeBlock.Builder b, FieldModel field, ReadMode mode) {
        if (field.array) {
            String builderVar = mode.arrayBuilderRef(field);
            b.beginControlFlow("if ($L == null)", builderVar);
            b.addStatement("$L = new $T()", builderVar, WireCodegen.arrayBuilderType(field));
            seedArrayBuilder(b, field, mode);
            b.endControlFlow();
            return;
        }
        if (mode.usesLocals()) {
            // The locals path starts every collection out as a fresh mutable instance, so there is nothing to ensure.
            return;
        }
        if (mode.usesColCache()) {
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
            assign(b, field, "msg", field.localName);
        }
    }

    private static void emitDirectRepeatedEnsure(CodeBlock.Builder b, FieldModel field, String col) {
        if (usesMonomorphicEnsure(field)) {
            b.addStatement("$L = $L", col, collectionEnsure(field.accessOn("msg"), field));
            return;
        }
        b.addStatement("$T _cur = $L", javaType(field), field.accessOn("msg"));
        if (isConcretePrimitiveList(field)) {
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

    static void readMessage(CodeBlock.Builder b, FieldModel field, ReadMode mode) {
        if (field.javaOptional) {
            TypeName msgType = optionalValueType(field);
            String currentExpr = mode.usesLocals() ? mode.localRef(field) : field.accessOn("msg");
            b.addStatement("$T _opt = $L", javaType(field), currentExpr);
            b.addStatement("$T _cur = _opt != null && _opt.isPresent() ? _opt.get() : null", msgType);
            emitReadMessageMerge(b, field, msgType, "_cur", "_val");
            store(b, field, mode, CodeBlock.of("$T.of(_val)", OPTIONAL));
            return;
        }
        TypeName msgType = javaType(field);
        String currentExpr = mode.usesLocals() ? mode.localRef(field) : field.accessOn("msg");
        b.addStatement("$T _cur = $L", msgType, currentExpr);
        emitReadMessageMerge(b, field, msgType, "_cur", "_val");
        store(b, field, mode, CodeBlock.of("_val"));
    }

    private static void seedArrayBuilder(CodeBlock.Builder b, FieldModel field, ReadMode mode) {
        String existing = mode.usesLocals()
            ? mode.localRef(field)
            : field.accessOn("msg");
        String builderVar = mode.arrayBuilderRef(field);
        PrimitiveListSpec spec = PrimitiveListSpec.of(field);
        b.beginControlFlow("if ($L != null)", existing);
        b.beginControlFlow("for ($T item : $L)", javaType(field.element), existing);
        if (spec != null) {
            b.addStatement("$L.$L(item)", builderVar, spec.add());
        } else {
            b.addStatement("$L.add(item)", builderVar);
        }
        b.endControlFlow();
        b.endControlFlow();
    }

    static void repeatedAdd(CodeBlock.Builder b, FieldModel field, ReadMode mode, MessageModel model) {
        if (field.element.kind == FieldKind.ENUM) {
            EnumModel enums = field.element.enumModel;
            if (model.unknown == null) {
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
            String tag = Names.tagConstant(field.number);
            if (enums.unrecognized != null) {
                b.beginControlFlow("if (_item == $L)", enumConstant(enums, enums.unrecognized));
                mergeUnknownVarint(b, model, mode, tag);
                b.nextControlFlow("else");
                repeatedAddValue(b, field, mode, CodeBlock.of("_item"));
                b.endControlFlow();
            } else {
                b.beginControlFlow("if (_item != null)");
                repeatedAddValue(b, field, mode, CodeBlock.of("_item"));
                b.nextControlFlow("else");
                mergeUnknownVarint(b, model, mode, tag);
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
        String target = mode.repeatedVar(field);
        PrimitiveListSpec spec = PrimitiveListSpec.of(field);
        if (spec != null && (field.array || javaType(field).equals(primitiveListType(spec)))) {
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

    static void ensureMapDirect(CodeBlock.Builder b, FieldModel field) {
        String col = collectionCacheVar(field);
        emitDirectMapEnsure(b, field, col);
        assign(b, field, "msg", col);
    }

    private static void ensureMap(CodeBlock.Builder b, FieldModel field, ReadMode mode) {
        if (mode.usesLocals()) {
            // Same as a repeated local: the map exists before the first entry is read.
            return;
        }
        if (mode.usesColCache()) {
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
            assign(b, field, "msg", field.localName);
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

    private static void store(CodeBlock.Builder b, FieldModel field, ReadMode mode, CodeBlock expr) {
        if (mode.usesLocals()) {
            b.addStatement("$L = $L", mode.localRef(field), expr);
        } else {
            assign(b, field, "msg", expr);
        }
    }

    static void assign(CodeBlock.Builder b, FieldModel field, String target, Object expr) {
        if (field.accessKind == AccessKind.FIELD) {
            b.addStatement("$L = $L", field.accessOn(target), expr);
        } else {
            b.addStatement("$L.$L($L)", target, field.setterName, expr);
        }
    }

    private static void unknownDefault(CodeBlock.Builder b, MessageModel model, ReadMode mode) {
        if (model.unknown != null) {
            if (mode.usesLazyUnknown()) {
                String ub = mode.unknownBuilderRef();
                b.beginControlFlow("default ->");
                b.beginControlFlow("if ($L == null)", ub);
                b.addStatement("$L = $T.newBuilder($L)", ub, UNKNOWN_FIELDS, mode.existingUnknownRef());
                b.endControlFlow();
                b.addStatement("$L.merge(reader)", ub);
                b.endControlFlow();
            } else {
                b.addStatement("default -> $L.merge(reader)", mode.unknownBuilderRef());
            }
        } else {
            b.addStatement("default -> reader.skipField()");
        }
    }

    private static void mergeUnknownVarint(CodeBlock.Builder b, MessageModel model, ReadMode mode, String tag) {
        if (model.unknown == null) {
            return;
        }
        String ub = mode.unknownBuilderRef();
        if (mode.usesLazyUnknown()) {
            b.addStatement("$L = _mergeUnknownVarint($L, $L, $L, _n)", ub, ub, mode.existingUnknownRef(), tag);
        } else {
            b.addStatement("$L.mergeVarint($L, _n)", ub, tag);
        }
    }

    private static void removeUnknownField(CodeBlock.Builder b, MessageModel model, ReadMode mode, int fieldNumber) {
        if (model.unknown == null) {
            return;
        }
        String ub = mode.unknownBuilderRef();
        if (mode.usesLazyUnknown()) {
            b.addStatement("$L = _removeUnknownField($L, $L, $L)", ub, ub, mode.existingUnknownRef(), fieldNumber);
        } else {
            b.addStatement("$L.removeField($L)", ub, fieldNumber);
        }
    }

    private static void removeAllOneofUnknowns(
        CodeBlock.Builder b, MessageModel model, ReadMode mode, List<Integer> enumCaseNumbers) {
        if (model.unknown == null || enumCaseNumbers.isEmpty()) {
            return;
        }
        if (enumCaseNumbers.size() == 1) {
            removeUnknownField(b, model, mode, enumCaseNumbers.getFirst());
            return;
        }
        removeUnknownFieldsConst(b, mode, oneofEnumConstName(enumCaseNumbers.getFirst()));
    }

    private static void removeOtherOneofUnknowns(
        CodeBlock.Builder b, MessageModel model, ReadMode mode, List<Integer> enumCaseNumbers, int excluded) {
        if (model.unknown == null || enumCaseNumbers.size() <= 1) {
            return;
        }
        if (enumCaseNumbers.size() == 2) {
            int other = enumCaseNumbers.getFirst() == excluded ? enumCaseNumbers.get(1) : enumCaseNumbers.getFirst();
            removeUnknownField(b, model, mode, other);
            return;
        }
        removeUnknownFieldsConst(b, mode, oneofEnumExcludedConstName(enumCaseNumbers.getFirst(), excluded));
    }

    private static void removeUnknownFieldsConst(CodeBlock.Builder b, ReadMode mode, String constName) {
        String ub = mode.unknownBuilderRef();
        if (mode.usesLazyUnknown()) {
            b.addStatement("$L = _removeUnknownFields($L, $L, $L)", ub, ub, mode.existingUnknownRef(), constName);
        } else {
            b.addStatement("$L.removeFields($L)", ub, constName);
        }
    }
}

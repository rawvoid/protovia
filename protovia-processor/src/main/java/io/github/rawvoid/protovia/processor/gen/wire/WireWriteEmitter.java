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

import com.palantir.javapoet.CodeBlock;
import com.palantir.javapoet.MethodSpec;
import com.palantir.javapoet.TypeName;
import com.palantir.javapoet.TypeSpec;
import io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan.MapEntryPlan;
import io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan.WireFieldPlan;
import io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan.WireOneofCasePlan;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.OneofCaseModel;

import javax.lang.model.element.Modifier;
import java.util.List;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.UNKNOWN_FIELDS;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.enumConstant;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.enumType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.javaType;
import static io.github.rawvoid.protovia.processor.gen.wire.WireExprs.*;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.PROTO_WRITER;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.RANDOM_ACCESS;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.UNKNOWN_FIELDS_SUPPORT;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.WIRE_SPI;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.optionalValueType;
import static io.github.rawvoid.protovia.processor.gen.wire.WireNames.mapEntryWrite;
import static io.github.rawvoid.protovia.processor.gen.wire.WireNames.packedSizeOf;
import static io.github.rawvoid.protovia.processor.gen.wire.WireNames.unpackedListWrite;
import static io.github.rawvoid.protovia.processor.model.Names.enumNumberOf;

/**
 * Emits {@code writeTo} and related field-write logic from a {@link WireMessagePlan}.
 *
 * @author Rawvoid
 */
final class WireWriteEmitter {

    private WireWriteEmitter() {
    }

    static void emit(TypeSpec.Builder type, WireMessagePlan plan) {
        MessageModel model = plan.model();
        TypeName msgType = plan.msgType();
        if (!plan.split()) {
            type.addMethod(writeTo(plan));
            if (plan.outlineUnknown()) {
                type.addMethod(writeUnknownMethod(plan));
            }
            return;
        }
        List<List<WireFieldPlan>> chunks = plan.fieldChunks();
        CodeBlock.Builder body = CodeBlock.builder();
        for (int i = 0; i < chunks.size(); i++) {
            body.addStatement("_writeTo_$L(writer, value)", i);
        }
        if (model.unknown != null) {
            body.addStatement("_writeUnknown(writer, value)");
        }
        type.addMethod(MethodSpec.methodBuilder("writeTo")
            .addAnnotation(Override.class)
            .addModifiers(Modifier.PUBLIC)
            .returns(TypeName.VOID)
            .addParameter(PROTO_WRITER, "writer")
            .addParameter(msgType, "value")
            .addCode(body.build())
            .build());
        for (int i = 0; i < chunks.size(); i++) {
            type.addMethod(writeToChunk(i, chunks.get(i), msgType));
        }
        if (model.unknown != null) {
            type.addMethod(writeUnknownMethod(plan));
        }
    }

    private static MethodSpec writeTo(WireMessagePlan plan) {
        CodeBlock.Builder body = CodeBlock.builder();
        for (WireFieldPlan fp : plan.fieldPlans()) {
            writeField(body, fp);
        }
        if (plan.outlineUnknown()) {
            body.addStatement("_writeUnknown(writer, value)");
        } else {
            emitUnknown(body, plan, false);
        }
        return MethodSpec.methodBuilder("writeTo")
            .addAnnotation(Override.class)
            .addModifiers(Modifier.PUBLIC)
            .returns(TypeName.VOID)
            .addParameter(PROTO_WRITER, "writer")
            .addParameter(plan.msgType(), "value")
            .addCode(body.build())
            .build();
    }

    private static MethodSpec writeToChunk(int index, List<WireFieldPlan> fields, TypeName msgType) {
        CodeBlock.Builder body = CodeBlock.builder();
        for (WireFieldPlan fp : fields) {
            writeField(body, fp);
        }
        return MethodSpec.methodBuilder("_writeTo_" + index)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.VOID)
            .addParameter(PROTO_WRITER, "writer")
            .addParameter(msgType, "value")
            .addCode(body.build())
            .build();
    }

    private static MethodSpec writeUnknownMethod(WireMessagePlan plan) {
        MessageModel model = plan.model();
        CodeBlock.Builder body = CodeBlock.builder();
        String uLocal = model.unknown.localName();
        body.addStatement("$T $L = $L", UNKNOWN_FIELDS, uLocal, model.unknown.readExpr());
        int maxExcluded = plan.maxUnknownExclusions();
        if (maxExcluded == 0) {
            body.beginControlFlow("if ($L != null)", uLocal);
            body.addStatement("$L.writeTo(writer)", uLocal);
            body.endControlFlow();
        } else {
            body.beginControlFlow("if ($L != null && !$L.isEmpty())", uLocal, uLocal);
            body.addStatement("int[] _excl = new int[$L]", maxExcluded);
            body.addStatement("int _exclN = _collectExcludedEnums(value, _excl)");
            body.addStatement("$T.writeToExcluding($L, writer, _excl, _exclN)", UNKNOWN_FIELDS_SUPPORT, uLocal);
            body.endControlFlow();
        }
        return MethodSpec.methodBuilder("_writeUnknown")
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.VOID)
            .addParameter(PROTO_WRITER, "writer")
            .addParameter(plan.msgType(), "value")
            .addCode(body.build())
            .build();
    }

    private static void writeField(CodeBlock.Builder b, WireFieldPlan fp) {
        FieldModel field = fp.field();
        loadField(b, field);
        switch (field.kind) {
            case SCALAR -> {
                String valueExpr = field.javaOptional ? field.localName + ".get()" : field.localName;
                b.beginControlFlow("if ($L)",
                    presentCondition(field, field.localName, field.optional, field.javaOptional));
                if (field.adapterType != null) {
                    assignToWireForWrite(b, field, valueExpr, wireLocal(field), fp.cachesObject());
                    writeTaggedScalar(b, field, fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst(),
                        wireLocal(field), false);
                } else {
                    boolean knownTrue = !field.optional && !field.javaOptional;
                    writeTaggedScalar(b, field, fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst(),
                        valueExpr, knownTrue);
                }
                b.endControlFlow();
            }
            case ENUM -> writeEnum(b, fp);
            case MESSAGE -> writeMessage(b, fp);
            case REPEATED -> writeRepeated(b, fp);
            case MAP -> writeMap(b, fp);
            case ONEOF -> writeOneof(b, fp);
        }
    }

    private static void writeMessage(CodeBlock.Builder b, WireFieldPlan fp) {
        FieldModel field = fp.field();
        String sz = "_sz_" + field.number;
        if (field.javaOptional) {
            String msgVar = "_msg_" + field.number;
            b.beginControlFlow("if ($L != null && $L.isPresent())", field.localName, field.localName);
            b.addStatement("$T $L = $L.get()", optionalValueType(field), msgVar, field.localName);
            writeTaggedMessage(b, field, fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst(),
                msgVar, sz, fp.cachesIntSize());
            b.endControlFlow();
        } else {
            b.beginControlFlow("if ($L != null)", field.localName);
            writeTaggedMessage(b, field, fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst(),
                field.localName, sz, fp.cachesIntSize());
            b.endControlFlow();
        }
    }

    private static void writeEnum(CodeBlock.Builder b, WireFieldPlan fp) {
        FieldModel field = fp.field();
        String helper = enumNumberOf(field.enumModel);
        if (field.javaOptional) {
            String ev = "_ev_" + field.number;
            b.beginControlFlow("if ($L != null && $L.isPresent())", field.localName, field.localName);
            b.addStatement("$T $L = $L.get()", enumType(field.enumModel), ev, field.localName);
            if (field.enumModel.unrecognized != null) {
                b.beginControlFlow("if ($L != $L)", ev, enumConstant(field.enumModel, field.enumModel.unrecognized));
                writeTaggedInt32(b, fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst(),
                    CodeBlock.of("$L($L)", helper, ev));
                b.endControlFlow();
            } else {
                writeTaggedInt32(b, fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst(),
                    CodeBlock.of("$L($L)", helper, ev));
            }
            b.endControlFlow();
            return;
        }
        if (field.optional) {
            b.beginControlFlow("if ($L)", enumPresent(field, field.localName));
            writeTaggedInt32(b, fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst(),
                CodeBlock.of("$L($L)", helper, field.localName));
            b.endControlFlow();
        } else {
            String numVar = "_num_" + field.number;
            b.beginControlFlow("if ($L)", enumPresent(field, field.localName));
            b.addStatement("int $L = $L($L)", numVar, helper, field.localName);
            b.beginControlFlow("if ($L != 0)", numVar);
            writeTaggedInt32(b, fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst(),
                CodeBlock.of("$L", numVar));
            b.endControlFlow();
            b.endControlFlow();
        }
    }

    private static void writeRepeated(CodeBlock.Builder b, WireFieldPlan fp) {
        FieldModel field = fp.field();
        b.beginControlFlow("if ($L)", presentRepeated(field));
        if (fp.writesPacked()) {
            boolean bulk = fp.usesPackedWire();
            if (fp.cachesPackedSize()) {
                String packed = "_packed_" + field.number;
                CodeBlock fallback = bulk
                    ? packedWireSizeCall(field, field.localName)
                    : CodeBlock.of("$L($L)", packedSizeOf(field), field.localName);
                b.addStatement("int $L = $T.takeSizeOrNegative(writer)", packed, WIRE_SPI);
                b.beginControlFlow("if ($L < 0)", packed);
                b.addStatement("$L = $L", packed, fallback);
                b.endControlFlow();
                writeTaggedLength(b, fp.packedTag(), fp.packedTagConst(), fp.packedLeConst(),
                    CodeBlock.of("$L", packed));
            } else {
                writeTaggedLength(b, fp.packedTag(), fp.packedTagConst(), fp.packedLeConst(),
                    packedFixedLengthExpr(field, field.localName));
            }
            if (bulk) {
                b.addStatement("$L", packedWireWriteCall(field, field.localName));
            } else {
                packedElements(b, field, true);
            }
        } else {
            switch (fp.listRandomAccessStrategy()) {
                case DIRECT_RANDOM_ACCESS -> {
                    b.beginControlFlow("for (int _i = 0, _n = $L.size(); _i < _n; _i++)", field.localName);
                    b.addStatement("$T _item = $L.get(_i)", javaType(field.element), field.localName);
                    emitUnpackedElementWrite(b, fp);
                    b.endControlFlow();
                }
                case DISPATCH_WITH_FALLBACK -> {
                    b.beginControlFlow("if ($L instanceof $T)", field.localName, RANDOM_ACCESS);
                    b.beginControlFlow("for (int _i = 0, _n = $L.size(); _i < _n; _i++)", field.localName);
                    b.addStatement("$T _item = $L.get(_i)", javaType(field.element), field.localName);
                    emitUnpackedElementWrite(b, fp);
                    b.endControlFlow();
                    b.nextControlFlow("else");
                    b.addStatement("$L(writer, $L)", unpackedListWrite(field), field.localName);
                    b.endControlFlow();
                }
                case DIRECT_SEQUENTIAL -> {
                    b.beginControlFlow("for ($T _item : $L)", javaType(field.element), field.localName);
                    emitUnpackedElementWrite(b, fp);
                    b.endControlFlow();
                }
                case NONE -> throw new IllegalStateException("expected unpacked list strategy for " + field.name);
            }
        }
        b.endControlFlow();
    }

    private static void writeOneof(CodeBlock.Builder b, WireFieldPlan fp) {
        oneofCases(b, fp, WireWriteEmitter::oneofCaseWrite);
    }

    private static void oneofCaseWrite(CodeBlock.Builder b, WireOneofCasePlan cp) {
        OneofCaseModel c = cp.oneofCase();
        String value = c.accessor == null ? "_c" : "_c." + c.accessor;
        if (c.empty()) {
            if ((cp.tag() & ~0x7F) == 0) {
                // High byte of a 1B tag constant is 0x00, writing [tag, 0] in one little-endian short store.
                b.addStatement("$T.writeRawShort(writer, $L)", WIRE_SPI, cp.tagConst());
            } else {
                writeTag(b, cp.tag(), cp.tagConst(), cp.tagLeConst());
                b.addStatement("writer.writeRawByte(0)");
            }
        } else if (c.selfMessage) {
            writeTaggedMessage(b, c.payload, cp.tag(), cp.tagConst(), cp.tagLeConst(),
                "_c", "_sz_" + c.number, cp.cachesIntSize());
        } else if (c.payload.kind == FieldKind.MESSAGE) {
            b.addStatement("$T _p = $L", javaType(c.payload), value);
            b.beginControlFlow("if (_p != null)");
            writeTaggedMessage(b, c.payload, cp.tag(), cp.tagConst(), cp.tagLeConst(),
                "_p", "_sz_" + c.number, cp.cachesIntSize());
            b.endControlFlow();
        } else if (c.payload.kind == FieldKind.ENUM) {
            b.beginControlFlow("if ($L)", enumPresent(c.payload, value));
            writeTaggedInt32(b, cp.tag(), cp.tagConst(), cp.tagLeConst(),
                CodeBlock.of("$L($L)", enumNumberOf(c.payload.enumModel), value));
            b.endControlFlow();
        } else {
            String scalarValue = oneofScalarPayload(b, c, value);
            if (c.payload.adapterType != null) {
                String w = oneofWireLocal(c);
                assignToWireForWrite(b, c.payload, scalarValue, w, cp.cachesObject());
                writeTaggedScalar(b, c.payload, cp.tag(), cp.tagConst(), cp.tagLeConst(), w, false);
            } else {
                writeTaggedScalar(b, c.payload, cp.tag(), cp.tagConst(), cp.tagLeConst(), scalarValue, false);
            }
        }
    }

    private static void writeMap(CodeBlock.Builder b, WireFieldPlan fp) {
        FieldModel field = fp.field();
        MapEntryPlan mp = fp.mapEntryPlan();
        b.beginControlFlow("if ($L != null && !$L.isEmpty())", field.localName, field.localName);
        beginMapLoop(b, fp, false);
        b.addStatement("$L(writer, $L, $L)", mapEntryWrite(field), mapEntryKeyExpr(mp), mapEntryValueExpr(mp));
        b.endControlFlow();
        b.endControlFlow();
    }
}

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
import io.github.rawvoid.protovia.ProtoType;
import io.github.rawvoid.protovia.processor.gen.EmitSupport;
import io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan.ListRandomAccessStrategy;
import io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan.MapEntryPlan;
import io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan.WireFieldPlan;
import io.github.rawvoid.protovia.processor.model.EnumModel;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.OneofCaseModel;

import javax.lang.model.element.Modifier;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.PROTO_EXCEPTION;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.UNKNOWN_FIELDS;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.boxedType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.enumConstant;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.enumType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.javaType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.wireBoxedType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.wireLocalType;
import static io.github.rawvoid.protovia.processor.gen.wire.WireExprs.*;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.INT_ARRAY;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.PROTO_READER;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.PROTO_WRITER;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.SIZE_CACHE;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.UNKNOWN_FIELDS_BUILDER;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.WIRE_SPI;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.protoCodecInstance;
import static io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan.packedFixedWidth;
import static io.github.rawvoid.protovia.processor.gen.wire.WireNames.enumFrom;
import static io.github.rawvoid.protovia.processor.gen.wire.WireNames.mapEntryRead;
import static io.github.rawvoid.protovia.processor.gen.wire.WireNames.mapEntrySizeOf;
import static io.github.rawvoid.protovia.processor.gen.wire.WireNames.mapEntryWrite;
import static io.github.rawvoid.protovia.processor.gen.wire.WireNames.packedSizeOf;
import static io.github.rawvoid.protovia.processor.gen.wire.WireNames.unpackedListSize;
import static io.github.rawvoid.protovia.processor.gen.wire.WireNames.unpackedListWrite;
import static io.github.rawvoid.protovia.processor.model.Names.enumNumberOf;

/**
 * Emits private helper methods (enum conversion, packed sizing, list fallbacks, map entry
 * read/write/size, and unknown-field helpers) for a generated {@code XxxProtoCodec}.
 *
 * @author Rawvoid
 */
final class WireHelperEmitter {

    private WireHelperEmitter() {
    }

    static void emit(TypeSpec.Builder type, WireMessagePlan plan) {
        emitEnumHelpers(type, plan);
        emitPackedSizeHelpers(type, plan);
        emitUnpackedListHelpers(type, plan);
        emitMapHelpers(type, plan);
        emitUnknownExclusionHelpers(type, plan);
        emitLazyUnknownHelpers(type, plan);
    }

    private static void emitEnumHelpers(TypeSpec.Builder type, WireMessagePlan plan) {
        Set<String> seen = new LinkedHashSet<>();
        for (FieldModel field : plan.model().fields) {
            collectEnums(field, seen, type);
        }
    }

    private static void collectEnums(FieldModel field, Set<String> seen, TypeSpec.Builder type) {
        if (field.kind == FieldKind.ENUM && field.enumModel != null) {
            addEnumHelper(field.enumModel, seen, type);
        }
        if (field.element != null) {
            collectEnums(field.element, seen, type);
        }
        if (field.oneofCases != null) {
            for (OneofCaseModel c : field.oneofCases) {
                if (c.payload != null) {
                    collectEnums(c.payload, seen, type);
                }
            }
        }
        if (field.mapKey != null) {
            collectEnums(field.mapKey, seen, type);
        }
        if (field.mapValue != null) {
            collectEnums(field.mapValue, seen, type);
        }
    }

    private static void addEnumHelper(EnumModel model, Set<String> seen, TypeSpec.Builder type) {
        String key = model.type.getQualifiedName().toString();
        if (!seen.add(key)) {
            return;
        }
        type.addMethod(EmitSupport.buildEnumNumberOf(model));
        type.addMethod(buildEnumFrom(model));
    }

    private static MethodSpec buildEnumFrom(EnumModel model) {
        CodeBlock.Builder body = CodeBlock.builder();
        body.add("return switch (number) {\n");
        body.indent();
        for (EnumModel.Constant c : model.constants) {
            body.addStatement("case $L -> $L", c.number(), enumConstant(model, c.name()));
        }
        if (model.unrecognized != null) {
            body.addStatement("default -> $L", enumConstant(model, model.unrecognized));
        } else {
            body.addStatement("default -> null");
        }
        body.unindent();
        body.add("};\n");
        return MethodSpec.methodBuilder(enumFrom(model))
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(enumType(model))
            .addParameter(TypeName.INT, "number")
            .addCode(body.build())
            .build();
    }

    private static void emitPackedSizeHelpers(TypeSpec.Builder type, WireMessagePlan plan) {
        for (WireFieldPlan fp : plan.fieldPlans()) {
            if (!fp.writesPacked() || fp.usesPackedWire()) {
                continue;
            }
            FieldModel field = fp.field();
            CodeBlock.Builder body = CodeBlock.builder();
            int width = packedFixedWidth(field.element);
            if (width > 0) {
                if (!field.element.primitive) {
                    packedElements(body, field, false);
                }
                String count = field.array ? "values.length" : "values.size()";
                body.addStatement("return $L * $L", count, width);
            } else {
                body.addStatement("int _packed = 0");
                packedElements(body, field, false);
                body.addStatement("return _packed");
            }
            type.addMethod(MethodSpec.methodBuilder(packedSizeOf(field))
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                .returns(TypeName.INT)
                .addParameter(javaType(field), "values")
                .addCode(body.build())
                .build());
        }
    }

    private static void emitUnpackedListHelpers(TypeSpec.Builder type, WireMessagePlan plan) {
        for (WireFieldPlan fp : plan.fieldPlans()) {
            if (fp.listRandomAccessStrategy() != ListRandomAccessStrategy.DISPATCH_WITH_FALLBACK) {
                continue;
            }
            FieldModel field = fp.field();
            CodeBlock.Builder sizeBody = CodeBlock.builder();
            sizeBody.addStatement("int _size = 0");
            sizeBody.beginControlFlow("for ($T _item : values)", javaType(field.element));
            emitUnpackedElementSize(sizeBody, fp);
            sizeBody.endControlFlow();
            sizeBody.addStatement("return _size");
            MethodSpec.Builder sizeMethod = MethodSpec.methodBuilder(unpackedListSize(field))
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                .returns(TypeName.INT)
                .addParameter(javaType(field), "values");
            if (fp.listFallbackNeedsCache()) {
                sizeMethod.addParameter(SIZE_CACHE, "cache");
            }
            type.addMethod(sizeMethod.addCode(sizeBody.build()).build());

            CodeBlock.Builder writeBody = CodeBlock.builder();
            writeBody.beginControlFlow("for ($T _item : values)", javaType(field.element));
            emitUnpackedElementWrite(writeBody, fp);
            writeBody.endControlFlow();
            type.addMethod(MethodSpec.methodBuilder(unpackedListWrite(field))
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                .returns(TypeName.VOID)
                .addParameter(PROTO_WRITER, "writer")
                .addParameter(javaType(field), "values")
                .addCode(writeBody.build())
                .build());
        }
    }

    private static void emitMapHelpers(TypeSpec.Builder type, WireMessagePlan plan) {
        boolean captureUnknown = plan.model().unknown != null;
        boolean lazyUnknown = plan.usesLazyUnknown();
        for (WireFieldPlan fp : plan.fieldPlans()) {
            if (fp.field().kind != FieldKind.MAP) {
                continue;
            }
            type.addMethod(mapEntrySize(fp));
            type.addMethod(mapEntryWriteMethod(fp));
            type.addMethod(mapEntryReadMethod(fp, captureUnknown, lazyUnknown));
        }
    }

    private static MethodSpec mapEntrySize(WireFieldPlan fp) {
        FieldModel field = fp.field();
        MapEntryPlan mp = fp.mapEntryPlan();
        boolean needsCache = mp.sizeHelperNeedsCache();
        CodeBlock.Builder body = CodeBlock.builder();
        body.beginControlFlow("if (k == null || v == null)");
        body.addStatement("throw $T.encodeError($S)",
            PROTO_EXCEPTION, "map entry for field " + field.name + " cannot contain null");
        body.endControlFlow();
        if (mp.cachesEntrySize()) {
            body.addStatement("int _entrySlot = cache.reserve()");
        }
        body.addStatement("int _entrySize = 0");
        mapEntrySizeAdd(
            body, field.mapKey, "k", 1, "_entrySize", mp.preAdaptedKey(), false, mp.cachesKeyObject());
        mapEntrySizeAdd(
            body, field.mapValue, "v", 2, "_entrySize", false, mp.cachesValueSize(), mp.cachesValueObject());
        if (mp.cachesEntrySize()) {
            body.addStatement("cache.set(_entrySlot, _entrySize)");
        }
        body.addStatement("return _entrySize");
        MethodSpec.Builder method = MethodSpec.methodBuilder(mapEntrySizeOf(field))
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.INT)
            .addParameter(mapEntryKeyParamType(field, mp), "k")
            .addParameter(boxedType(field.mapValue), "v");
        if (needsCache) {
            method.addParameter(SIZE_CACHE, "cache");
        }
        return method.addCode(body.build()).build();
    }

    private static MethodSpec mapEntryWriteMethod(WireFieldPlan fp) {
        FieldModel field = fp.field();
        MapEntryPlan mp = fp.mapEntryPlan();
        CodeBlock.Builder body = CodeBlock.builder();
        body.beginControlFlow("if (k == null || v == null)");
        body.addStatement("throw $T.encodeError($S)",
            PROTO_EXCEPTION, "map entry for field " + field.name + " cannot contain null");
        body.endControlFlow();
        if (mp.cachesEntrySize()) {
            body.addStatement("int _entrySize = $T.takeSizeOrNegative(writer)", WIRE_SPI);
            body.beginControlFlow("if (_entrySize < 0)");
            body.addStatement("_entrySize = $L(k, v, $T.NOOP)", mapEntrySizeOf(field), SIZE_CACHE);
            body.endControlFlow();
            writeTaggedLength(body, fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst(),
                CodeBlock.of("_entrySize"));
            mapEntryPartWrite(
                body, field.mapKey, "k", mp.keyTag(), mp.preAdaptedKey(), false, mp.cachesKeyObject());
            mapEntryPartWrite(
                body, field.mapValue, "v", mp.valueTag(), false, mp.cachesValueSize(), mp.cachesValueObject());
        } else {
            boolean keyUncachedAdapter = !mp.preAdaptedKey() && field.mapKey.adapterType != null;
            boolean valUncachedAdapter = field.mapValue.adapterType != null;
            if (keyUncachedAdapter || valUncachedAdapter) {
                if (keyUncachedAdapter) {
                    assignToWire(body, field.mapKey, "k", "_kWire");
                }
                if (valUncachedAdapter) {
                    assignToWire(body, field.mapValue, "v", "_vWire");
                }
                String kVar = keyUncachedAdapter ? "_kWire" : "k";
                String vVar = valUncachedAdapter ? "_vWire" : "v";
                boolean kPre = mp.preAdaptedKey() || keyUncachedAdapter;
                boolean vPre = valUncachedAdapter;
                body.addStatement("int _entrySize = 0");
                mapEntrySizeAdd(body, field.mapKey, kVar, 1, "_entrySize", kPre, false, false);
                mapEntrySizeAdd(body, field.mapValue, vVar, 2, "_entrySize", vPre, false, false);
                if (mp.pureScalarOrEnum()) {
                    writeTaggedSmallLength(body, fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst(),
                        "_entrySize");
                } else {
                    writeTaggedLength(body, fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst(),
                        CodeBlock.of("_entrySize"));
                }
                mapEntryPartWrite(body, field.mapKey, kVar, mp.keyTag(), kPre, false, false);
                mapEntryPartWrite(body, field.mapValue, vVar, mp.valueTag(), vPre, false, false);
            } else {
                body.addStatement("int _entrySize = $L(k, v)", mapEntrySizeOf(field));
                if (mp.pureScalarOrEnum()) {
                    writeTaggedSmallLength(body, fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst(),
                        "_entrySize");
                } else {
                    writeTaggedLength(body, fp.unpackedTag(), fp.unpackedTagConst(), fp.unpackedLeConst(),
                        CodeBlock.of("_entrySize"));
                }
                mapEntryPartWrite(body, field.mapKey, "k", mp.keyTag(), mp.preAdaptedKey(), false, false);
                mapEntryPartWrite(body, field.mapValue, "v", mp.valueTag(), false, false, false);
            }
        }
        return MethodSpec.methodBuilder(mapEntryWrite(field))
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.VOID)
            .addParameter(PROTO_WRITER, "writer")
            .addParameter(mapEntryKeyParamType(field, mp), "k")
            .addParameter(boxedType(field.mapValue), "v")
            .addCode(body.build())
            .build();
    }

    private static MethodSpec mapEntryReadMethod(WireFieldPlan fp, boolean captureUnknown, boolean lazyUnknown) {
        FieldModel field = fp.field();
        MapEntryPlan mp = fp.mapEntryPlan();
        FieldModel key = field.mapKey;
        FieldModel value = field.mapValue;
        boolean keyAdapted = key.adapterType != null;
        boolean valueAdapted = value.adapterType != null;
        boolean valueEnum = value.kind == FieldKind.ENUM;
        boolean valueLazy = mp.lazyValue();
        boolean captureEnumUnknown = valueEnum && captureUnknown;
        boolean lazyCapture = captureEnumUnknown && lazyUnknown;
        String kLoop = keyAdapted ? "_kWire" : "_k";
        String vLoop = valueAdapted ? "_vWire" : "_v";
        CodeBlock.Builder body = CodeBlock.builder();
        body.addStatement("$T $L = $L", wireLocalType(key), kLoop, mapMissingDefault(key));
        if (valueLazy) {
            body.addStatement("$T $L = null", mapReadLocalType(value), vLoop);
        } else {
            body.addStatement("$T $L = $L", mapReadLocalType(value), vLoop, mapMissingDefault(value));
        }
        if (valueEnum) {
            body.addStatement("boolean _unknownEnum = false");
        }
        if (captureEnumUnknown) {
            body.addStatement("byte[] _entryBytes = reader.readBytes()");
            body.addStatement("reader = reader.subReader(_entryBytes)");
        } else {
            body.addStatement("int _oldLimit = reader.pushLengthDelimited()");
        }
        int kTag = mp.keyTag();
        int vTag = mp.valueTag();
        body.beginControlFlow("if ($T.matchTag1(reader, $L))", WIRE_SPI, kTag);
        mapPartAssign(body, key, kLoop, false);
        body.endControlFlow();
        body.beginControlFlow("if ($T.matchTag1(reader, $L))", WIRE_SPI, vTag);
        mapPartAssign(body, value, vLoop, true);
        body.endControlFlow();
        body.beginControlFlow("if (reader.remaining() > 0)");
        body.addStatement("int _tag");
        body.beginControlFlow("while ((_tag = reader.readTag()) != 0)");
        body.beginControlFlow("switch (_tag)");
        body.beginControlFlow("case $L ->", kTag);
        mapPartAssign(body, key, kLoop, false);
        body.endControlFlow();
        body.beginControlFlow("case $L ->", vTag);
        mapPartAssign(body, value, vLoop, false);
        body.endControlFlow();
        body.addStatement("default -> reader.skipField()");
        body.endControlFlow();
        body.endControlFlow();
        body.endControlFlow();
        if (value.kind == FieldKind.MESSAGE) {
            body.beginControlFlow("if (_v == null)");
            body.addStatement("_v = $L.readFrom(reader)", protoCodecInstance(value));
            body.endControlFlow();
        }
        if (!captureEnumUnknown) {
            body.addStatement("reader.popLimit(_oldLimit)");
        }
        if (valueEnum) {
            body.beginControlFlow("if (_unknownEnum)");
            if (lazyCapture) {
                body.beginControlFlow("if (_ub == null)");
                body.addStatement("_ub = $T.builder(_existingUnknown)", UNKNOWN_FIELDS);
                body.endControlFlow();
                body.addStatement("_ub.mergeLengthDelimited($L, _entryBytes)", fp.unpackedTagConst());
                body.addStatement("return _ub");
            } else if (captureEnumUnknown) {
                body.addStatement("_ub.mergeLengthDelimited($L, _entryBytes)", fp.unpackedTagConst());
                body.addStatement("return");
            } else {
                body.addStatement("return");
            }
            body.endControlFlow();
        }
        if (keyAdapted) {
            body.addStatement("$T _k = $L", boxedType(key), fromWire(key, CodeBlock.of("_kWire")));
        }
        if (valueLazy && value.kind != FieldKind.MESSAGE) {
            body.beginControlFlow("if ($L == null)", vLoop);
            body.addStatement("$L = $L", vLoop, mapMissingDefault(value));
            body.endControlFlow();
        }
        if (valueAdapted && keyAdapted) {
            body.addStatement("$T _v = $L", boxedType(value), fromWire(value, CodeBlock.of("_vWire")));
            body.addStatement("target.put(_k, _v)");
        } else if (valueAdapted) {
            body.addStatement("target.put(_k, $L)", fromWire(value, CodeBlock.of("_vWire")));
        } else {
            body.addStatement("target.put(_k, _v)");
        }
        if (lazyCapture) {
            body.addStatement("return _ub");
        }
        MethodSpec.Builder method = MethodSpec.methodBuilder(mapEntryRead(field))
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(lazyCapture ? UNKNOWN_FIELDS_BUILDER : TypeName.VOID)
            .addParameter(PROTO_READER, "reader")
            .addParameter(javaType(field), "target");
        if (lazyCapture) {
            method.addParameter(UNKNOWN_FIELDS, "_existingUnknown");
        }
        if (captureEnumUnknown) {
            method.addParameter(UNKNOWN_FIELDS_BUILDER, "_ub");
        }
        return method.addCode(body.build()).build();
    }

    private static TypeName mapEntryKeyParamType(FieldModel field, MapEntryPlan mp) {
        return mp.preAdaptedKey() ? wireBoxedType(field.mapKey) : boxedType(field.mapKey);
    }

    private static TypeName mapReadLocalType(FieldModel part) {
        if (part.adapterType != null) {
            return wireLocalType(part);
        }
        if (part.kind == FieldKind.SCALAR && !part.byteArray && !part.byteBuffer) {
            return wireLocalType(part);
        }
        return boxedType(part);
    }

    private static CodeBlock mapDefaultSkip(FieldModel part, String var) {
        if (part.byteArray) {
            return CodeBlock.of("$L.length != 0", var);
        }
        if (part.byteBuffer) {
            return CodeBlock.of("$L.remaining() != 0", var);
        }
        return switch (part.protoType) {
            case BOOL -> CodeBlock.of("$L", var);
            case STRING -> CodeBlock.of("!$L.isEmpty()", var);
            case FLOAT -> CodeBlock.of("Float.floatToRawIntBits($L) != 0", var);
            case DOUBLE -> CodeBlock.of("Double.doubleToRawLongBits($L) != 0L", var);
            case INT64, UINT64, SINT64, FIXED64, SFIXED64 -> CodeBlock.of("$L != 0L", var);
            default -> CodeBlock.of("$L != 0", var);
        };
    }

    private static CodeBlock wireDefaultPresent(ProtoType protoType, String w) {
        return switch (protoType) {
            case BOOL -> CodeBlock.of("$L", w);
            case STRING -> CodeBlock.of("!$L.isEmpty()", w);
            case BYTES -> CodeBlock.of("$L.length != 0", w);
            case FLOAT -> CodeBlock.of("Float.floatToRawIntBits($L) != 0", w);
            case DOUBLE -> CodeBlock.of("Double.doubleToRawLongBits($L) != 0L", w);
            case INT64, UINT64, SINT64, FIXED64, SFIXED64 -> CodeBlock.of("$L != 0L", w);
            default -> CodeBlock.of("$L != 0", w);
        };
    }

    private static void mapEntrySizeAdd(
        CodeBlock.Builder b,
        FieldModel part,
        String var,
        int number,
        String sizeVar,
        boolean preAdapted,
        boolean cachesSize,
        boolean cachesWire) {
        String p = "_" + var;
        if (part.kind == FieldKind.MESSAGE) {
            if (cachesSize) {
                b.addStatement("int $LSlot = cache.reserve()", p);
                b.addStatement("int $LSize = $L", p, computeNestedSize(part, var));
                b.addStatement("cache.set($LSlot, $LSize)", p, p);
                b.addStatement("$L += $L", sizeVar, lengthDelimitedSizeCall(number, p + "Size"));
            } else {
                b.addStatement("$L += $L", sizeVar,
                    lengthDelimitedSizeCall(number, computeNestedSize(part, var)));
            }
            return;
        }
        if (part.kind == FieldKind.ENUM) {
            b.addStatement("int $LSizeN = $L($L)", p, enumNumberOf(part.enumModel), var);
            b.beginControlFlow("if ($LSizeN != 0)", p);
            b.addStatement("$L += $L", sizeVar, enumSizeCall(number, CodeBlock.of("$LSizeN", p)));
            b.endControlFlow();
            return;
        }
        String sizeValue = var;
        if (preAdapted) {
            b.beginControlFlow("if ($L)", wireDefaultPresent(part.protoType, sizeValue));
        } else if (part.adapterType != null) {
            sizeValue = p + "Wire";
            assignToWireForSize(b, part, var, sizeValue, cachesWire);
            b.beginControlFlow("if ($L)", wireDefaultPresent(part.protoType, sizeValue));
        } else {
            b.beginControlFlow("if ($L)", mapDefaultSkip(part, var));
        }
        b.addStatement("$L += $L", sizeVar, sizeCall(part, number, sizeValue));
        b.endControlFlow();
    }

    private static void mapEntryPartWrite(
        CodeBlock.Builder b,
        FieldModel part,
        String var,
        int tag,
        boolean preAdapted,
        boolean cachesSize,
        boolean cachesWire) {
        String p = "_" + var;
        if (part.kind == FieldKind.MESSAGE) {
            writeTaggedMessage(b, part, tag, null, null, var, p + "Size", cachesSize);
            return;
        }
        if (part.kind == FieldKind.ENUM) {
            b.addStatement("int $LN = $L($L)", p, enumNumberOf(part.enumModel), var);
            b.beginControlFlow("if ($LN != 0)", p);
            writeTaggedInt32(b, tag, null, null, CodeBlock.of("$LN", p));
            b.endControlFlow();
            return;
        }
        String writeValue = var;
        if (preAdapted) {
            b.beginControlFlow("if ($L)", wireDefaultPresent(part.protoType, writeValue));
        } else if (part.adapterType != null) {
            writeValue = p + "Wire";
            assignToWireForWrite(b, part, var, writeValue, cachesWire);
            b.beginControlFlow("if ($L)", wireDefaultPresent(part.protoType, writeValue));
        } else {
            b.beginControlFlow("if ($L)", mapDefaultSkip(part, var));
        }
        writeTaggedScalar(b, part, tag, null, null, writeValue, true);
        b.endControlFlow();
    }

    private static void mapPartAssign(CodeBlock.Builder b, FieldModel part, String var, boolean freshMessage) {
        if (part.kind == FieldKind.MESSAGE) {
            if (freshMessage) {
                emitReadMessageFreshAssign(b, part, var);
            } else {
                emitReadMessageMerge(b, part, boxedType(part), var, var);
            }
            return;
        }
        if (part.kind == FieldKind.ENUM) {
            b.addStatement("int $LN = reader.readEnum()", var);
            b.addStatement("$T $LE = $L($LN)", enumType(part.enumModel), var, enumFrom(part.enumModel), var);
            if (part.enumModel.unrecognized != null) {
                b.beginControlFlow("if ($LE != null && $LE != $L)",
                    var, var, enumConstant(part.enumModel, part.enumModel.unrecognized));
            } else {
                b.beginControlFlow("if ($LE != null)", var);
            }
            b.addStatement("$L = $LE", var, var);
            b.addStatement("_unknownEnum = false");
            b.nextControlFlow("else");
            b.addStatement("_unknownEnum = true");
            b.endControlFlow();
            return;
        }
        b.addStatement("$L = $L", var, readCall(part));
    }

    private static void emitUnknownExclusionHelpers(TypeSpec.Builder type, WireMessagePlan plan) {
        if (plan.model().unknown == null || plan.maxUnknownExclusions() == 0) {
            return;
        }
        TypeName msgType = plan.msgType();
        List<WireFieldPlan> exclFields = plan.unknownExclusionFields();
        List<List<WireFieldPlan>> chunks = WireMessagePlan.chunkFieldPlans(exclFields);
        if (chunks.size() <= 1) {
            CodeBlock.Builder body = CodeBlock.builder();
            body.addStatement("int _exclN = 0");
            emitUnknownExclusionChecks(body, exclFields);
            body.addStatement("return _exclN");
            type.addMethod(MethodSpec.methodBuilder("_collectExcludedEnums")
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                .returns(TypeName.INT)
                .addParameter(msgType, "value")
                .addParameter(INT_ARRAY, "_excl")
                .addCode(body.build())
                .build());
            return;
        }
        CodeBlock.Builder main = CodeBlock.builder();
        main.addStatement("int _exclN = 0");
        for (int i = 0; i < chunks.size(); i++) {
            main.addStatement("_exclN = _collectExcludedEnums_$L(value, _excl, _exclN)", i);
        }
        main.addStatement("return _exclN");
        type.addMethod(MethodSpec.methodBuilder("_collectExcludedEnums")
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.INT)
            .addParameter(msgType, "value")
            .addParameter(INT_ARRAY, "_excl")
            .addCode(main.build())
            .build());
        for (int i = 0; i < chunks.size(); i++) {
            CodeBlock.Builder chunkBody = CodeBlock.builder();
            emitUnknownExclusionChecks(chunkBody, chunks.get(i));
            chunkBody.addStatement("return _exclN");
            type.addMethod(MethodSpec.methodBuilder("_collectExcludedEnums_" + i)
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                .returns(TypeName.INT)
                .addParameter(msgType, "value")
                .addParameter(INT_ARRAY, "_excl")
                .addParameter(TypeName.INT, "_exclN")
                .addCode(chunkBody.build())
                .build());
        }
    }

    private static void emitLazyUnknownHelpers(TypeSpec.Builder type, WireMessagePlan plan) {
        if (!plan.usesLazyUnknown()) {
            return;
        }
        boolean needsMergeVarint = false;
        boolean needsRemoveField = false;
        boolean needsRemoveFields = false;
        for (WireFieldPlan fp : plan.fieldPlans()) {
            FieldModel field = fp.field();
            if (field.kind == FieldKind.ENUM) {
                needsMergeVarint = true;
                needsRemoveField = true;
            } else if (field.kind == FieldKind.REPEATED && field.element.kind == FieldKind.ENUM) {
                needsMergeVarint = true;
            } else if (field.kind == FieldKind.ONEOF) {
                int enumCount = fp.oneofEnumNumbers().size();
                if (enumCount > 0) {
                    needsMergeVarint = true;
                }
                if (enumCount == 1 || enumCount == 2) {
                    needsRemoveField = true;
                }
                if (enumCount >= 2) {
                    needsRemoveFields = true;
                }
            }
        }
        if (needsMergeVarint) {
            CodeBlock.Builder body = CodeBlock.builder();
            body.beginControlFlow("if (_ub == null)");
            body.addStatement("_ub = $T.builder(_existingUnknown)", UNKNOWN_FIELDS);
            body.endControlFlow();
            body.addStatement("return _ub.mergeVarint(tag, value)");
            type.addMethod(MethodSpec.methodBuilder("_mergeUnknownVarint")
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                .returns(UNKNOWN_FIELDS_BUILDER)
                .addParameter(UNKNOWN_FIELDS_BUILDER, "_ub")
                .addParameter(UNKNOWN_FIELDS, "_existingUnknown")
                .addParameter(TypeName.INT, "tag")
                .addParameter(TypeName.INT, "value")
                .addCode(body.build())
                .build());
        }
        if (needsRemoveField) {
            CodeBlock.Builder body = CodeBlock.builder();
            body.beginControlFlow("if (_ub == null)");
            body.beginControlFlow("if (_existingUnknown == null || _existingUnknown.isEmpty())");
            body.addStatement("return null");
            body.endControlFlow();
            body.addStatement("_ub = $T.builder(_existingUnknown)", UNKNOWN_FIELDS);
            body.endControlFlow();
            body.addStatement("return _ub.removeField(fieldNumber)");
            type.addMethod(MethodSpec.methodBuilder("_removeUnknownField")
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                .returns(UNKNOWN_FIELDS_BUILDER)
                .addParameter(UNKNOWN_FIELDS_BUILDER, "_ub")
                .addParameter(UNKNOWN_FIELDS, "_existingUnknown")
                .addParameter(TypeName.INT, "fieldNumber")
                .addCode(body.build())
                .build());
        }
        if (needsRemoveFields) {
            CodeBlock.Builder body = CodeBlock.builder();
            body.beginControlFlow("if (_ub == null)");
            body.beginControlFlow("if (_existingUnknown == null || _existingUnknown.isEmpty())");
            body.addStatement("return null");
            body.endControlFlow();
            body.addStatement("_ub = $T.builder(_existingUnknown)", UNKNOWN_FIELDS);
            body.endControlFlow();
            body.addStatement("return _ub.removeFields(fieldNumbers)");
            type.addMethod(MethodSpec.methodBuilder("_removeUnknownFields")
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                .returns(UNKNOWN_FIELDS_BUILDER)
                .addParameter(UNKNOWN_FIELDS_BUILDER, "_ub")
                .addParameter(UNKNOWN_FIELDS, "_existingUnknown")
                .addParameter(INT_ARRAY, "fieldNumbers")
                .addCode(body.build())
                .build());
        }
    }
}

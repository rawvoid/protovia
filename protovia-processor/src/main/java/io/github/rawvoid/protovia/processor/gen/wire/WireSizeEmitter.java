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
import io.github.rawvoid.protovia.wire.CodedSize;

import javax.lang.model.element.Modifier;
import java.util.List;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.UNKNOWN_FIELDS;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.enumConstant;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.enumType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.javaType;
import static io.github.rawvoid.protovia.processor.gen.wire.WireExprs.*;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.RANDOM_ACCESS;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.SIZE_CACHE;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.UNKNOWN_FIELDS_SUPPORT;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.optionalValueType;
import static io.github.rawvoid.protovia.processor.gen.wire.WireNames.mapEntrySizeOf;
import static io.github.rawvoid.protovia.processor.gen.wire.WireNames.packedSizeOf;
import static io.github.rawvoid.protovia.processor.gen.wire.WireNames.unpackedListSize;
import static io.github.rawvoid.protovia.processor.model.Names.enumNumberOf;

/**
 * Emits {@code computeSize} methods and related field-size logic from a {@link WireMessagePlan}.
 *
 * @author Rawvoid
 */
final class WireSizeEmitter {

    private WireSizeEmitter() {
    }

    static void emit(TypeSpec.Builder type, WireMessagePlan plan) {
        MessageModel model = plan.model();
        TypeName msgType = plan.msgType();
        boolean cached = plan.needsSizeCache();
        boolean split = plan.split();
        boolean outlinedUnknown = plan.outlineUnknown();

        if (!cached) {
            if (!split) {
                CodeBlock.Builder body = CodeBlock.builder();
                body.addStatement("int _size = 0");
                for (WireFieldPlan fp : plan.fieldPlans()) {
                    computeField(body, fp);
                }
                if (outlinedUnknown) {
                    body.addStatement("_size += _unknownSize(value)");
                } else {
                    emitUnknown(body, plan, true);
                }
                body.addStatement("return _size");
                type.addMethod(MethodSpec.methodBuilder("computeSize")
                    .addAnnotation(Override.class)
                    .addModifiers(Modifier.PUBLIC)
                    .returns(TypeName.INT)
                    .addParameter(msgType, "value")
                    .addCode(body.build())
                    .build());
                if (outlinedUnknown) {
                    type.addMethod(unknownSizeMethod(plan));
                }
                return;
            }
            List<List<WireFieldPlan>> chunks = plan.fieldChunks();
            CodeBlock.Builder body = CodeBlock.builder();
            body.addStatement("int _size = 0");
            for (int i = 0; i < chunks.size(); i++) {
                body.addStatement("_size += _computeSize_$L(value)", i);
            }
            if (model.unknown != null) {
                body.addStatement("_size += _unknownSize(value)");
            }
            body.addStatement("return _size");
            type.addMethod(MethodSpec.methodBuilder("computeSize")
                .addAnnotation(Override.class)
                .addModifiers(Modifier.PUBLIC)
                .returns(TypeName.INT)
                .addParameter(msgType, "value")
                .addCode(body.build())
                .build());
            for (int i = 0; i < chunks.size(); i++) {
                type.addMethod(computeSizeChunk(i, chunks.get(i), msgType, false));
            }
            if (model.unknown != null) {
                type.addMethod(unknownSizeMethod(plan));
            }
            return;
        }

        type.addMethod(MethodSpec.methodBuilder("computeSize")
            .addAnnotation(Override.class)
            .addModifiers(Modifier.PUBLIC)
            .returns(TypeName.INT)
            .addParameter(msgType, "value")
            .addStatement("return computeSize(value, $T.NOOP)", SIZE_CACHE)
            .build());
        if (!split) {
            type.addMethod(computeSizeWithCache(plan));
            if (outlinedUnknown) {
                type.addMethod(unknownSizeMethod(plan));
            }
            return;
        }
        List<List<WireFieldPlan>> chunks = plan.fieldChunks();
        CodeBlock.Builder body = CodeBlock.builder();
        body.addStatement("int _size = 0");
        for (int i = 0; i < chunks.size(); i++) {
            body.addStatement("_size += _computeSize_$L(value, cache)", i);
        }
        if (model.unknown != null) {
            body.addStatement("_size += _unknownSize(value)");
        }
        body.addStatement("return _size");
        type.addMethod(MethodSpec.methodBuilder("computeSize")
            .addAnnotation(Override.class)
            .addModifiers(Modifier.PUBLIC)
            .returns(TypeName.INT)
            .addParameter(msgType, "value")
            .addParameter(SIZE_CACHE, "cache")
            .addCode(body.build())
            .build());
        for (int i = 0; i < chunks.size(); i++) {
            type.addMethod(computeSizeChunk(i, chunks.get(i), msgType, true));
        }
        if (model.unknown != null) {
            type.addMethod(unknownSizeMethod(plan));
        }
    }

    private static MethodSpec computeSizeWithCache(WireMessagePlan plan) {
        CodeBlock.Builder body = CodeBlock.builder();
        body.addStatement("int _size = 0");
        for (WireFieldPlan fp : plan.fieldPlans()) {
            computeField(body, fp);
        }
        if (plan.outlineUnknown()) {
            body.addStatement("_size += _unknownSize(value)");
        } else {
            emitUnknown(body, plan, true);
        }
        body.addStatement("return _size");
        return MethodSpec.methodBuilder("computeSize")
            .addAnnotation(Override.class)
            .addModifiers(Modifier.PUBLIC)
            .returns(TypeName.INT)
            .addParameter(plan.msgType(), "value")
            .addParameter(SIZE_CACHE, "cache")
            .addCode(body.build())
            .build();
    }

    private static MethodSpec computeSizeChunk(
        int index, List<WireFieldPlan> fields, TypeName msgType, boolean withCache) {
        CodeBlock.Builder body = CodeBlock.builder();
        body.addStatement("int _size = 0");
        for (WireFieldPlan fp : fields) {
            computeField(body, fp);
        }
        body.addStatement("return _size");
        MethodSpec.Builder method = MethodSpec.methodBuilder("_computeSize_" + index)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.INT)
            .addParameter(msgType, "value");
        if (withCache) {
            method.addParameter(SIZE_CACHE, "cache");
        }
        return method.addCode(body.build()).build();
    }

    private static MethodSpec unknownSizeMethod(WireMessagePlan plan) {
        MessageModel model = plan.model();
        CodeBlock.Builder body = CodeBlock.builder();
        String uLocal = model.unknown.localName();
        body.addStatement("$T $L = $L", UNKNOWN_FIELDS, uLocal, model.unknown.readExpr());
        int maxExcluded = plan.maxUnknownExclusions();
        if (maxExcluded == 0) {
            body.addStatement("return $L != null ? $L.serializedSize() : 0", uLocal, uLocal);
        } else {
            body.beginControlFlow("if ($L != null && !$L.isEmpty())", uLocal, uLocal);
            body.addStatement("int[] _excl = new int[$L]", maxExcluded);
            body.addStatement("int _exclN = _collectExcludedEnums(value, _excl)");
            body.addStatement("return $T.serializedSizeExcluding($L, _excl, _exclN)", UNKNOWN_FIELDS_SUPPORT, uLocal);
            body.endControlFlow();
            body.addStatement("return 0");
        }
        return MethodSpec.methodBuilder("_unknownSize")
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.INT)
            .addParameter(plan.msgType(), "value")
            .addCode(body.build())
            .build();
    }

    private static void computeField(CodeBlock.Builder b, WireFieldPlan fp) {
        FieldModel field = fp.field();
        loadField(b, field);
        switch (field.kind) {
            case SCALAR -> computeScalar(b, fp);
            case ENUM -> computeEnum(b, field, field.localName, field.number, field.optional);
            case MESSAGE -> computeMessage(b, fp);
            case REPEATED -> computeRepeated(b, fp);
            case MAP -> computeMap(b, fp);
            case ONEOF -> computeOneof(b, fp);
        }
    }

    private static void computeScalar(CodeBlock.Builder b, WireFieldPlan fp) {
        FieldModel field = fp.field();
        String var = field.localName;
        String valueExpr = field.javaOptional ? var + ".get()" : var;
        b.beginControlFlow("if ($L)", presentCondition(field, var, field.optional, field.javaOptional));
        if (field.adapterType != null) {
            assignToWireForSize(b, field, valueExpr, wireLocal(field), fp.cachesObject());
            b.addStatement("_size += $L", sizeCall(field, field.number, wireLocal(field)));
        } else {
            b.addStatement("_size += $L", sizeCall(field, field.number, valueExpr));
        }
        b.endControlFlow();
    }

    private static void computeMessage(CodeBlock.Builder b, WireFieldPlan fp) {
        FieldModel field = fp.field();
        String slot = "_slot_" + field.number;
        String sz = "_sz_" + field.number;
        boolean cached = fp.cachesIntSize();
        if (field.javaOptional) {
            String msgVar = "_msg_" + field.number;
            b.beginControlFlow("if ($L != null && $L.isPresent())", field.localName, field.localName);
            b.addStatement("$T $L = $L.get()", optionalValueType(field), msgVar, field.localName);
            if (cached) {
                b.addStatement("int $L = cache.reserve()", slot);
                b.addStatement("int $L = $L", sz, computeNestedSize(field, msgVar));
                b.addStatement("cache.set($L, $L)", slot, sz);
                b.addStatement("_size += $L", lengthDelimitedSizeCall(field.number, sz));
            } else {
                b.addStatement("_size += $L", lengthDelimitedSizeCall(field.number, computeNestedSize(field, msgVar)));
            }
            b.endControlFlow();
        } else {
            b.beginControlFlow("if ($L != null)", field.localName);
            if (cached) {
                b.addStatement("int $L = cache.reserve()", slot);
                b.addStatement("int $L = $L", sz, computeNestedSize(field, field.localName));
                b.addStatement("cache.set($L, $L)", slot, sz);
                b.addStatement("_size += $L", lengthDelimitedSizeCall(field.number, sz));
            } else {
                b.addStatement("_size += $L",
                    lengthDelimitedSizeCall(field.number, computeNestedSize(field, field.localName)));
            }
            b.endControlFlow();
        }
    }

    private static void computeEnum(CodeBlock.Builder b, FieldModel field, String var, int number, boolean optional) {
        String helper = enumNumberOf(field.enumModel);
        if (field.javaOptional) {
            String ev = "_ev_" + number;
            b.beginControlFlow("if ($L != null && $L.isPresent())", var, var);
            b.addStatement("$T $L = $L.get()", enumType(field.enumModel), ev, var);
            if (field.enumModel.unrecognized != null) {
                b.beginControlFlow("if ($L != $L)", ev, enumConstant(field.enumModel, field.enumModel.unrecognized));
                b.addStatement("_size += $L", enumSizeCall(number, CodeBlock.of("$L($L)", helper, ev)));
                b.endControlFlow();
            } else {
                b.addStatement("_size += $L", enumSizeCall(number, CodeBlock.of("$L($L)", helper, ev)));
            }
            b.endControlFlow();
            return;
        }
        if (optional) {
            b.beginControlFlow("if ($L)", enumPresent(field, var));
            b.addStatement("_size += $L", enumSizeCall(number, CodeBlock.of("$L($L)", helper, var)));
            b.endControlFlow();
        } else {
            String numVar = "_num_" + number;
            b.beginControlFlow("if ($L)", enumPresent(field, var));
            b.addStatement("int $L = $L($L)", numVar, helper, var);
            b.beginControlFlow("if ($L != 0)", numVar);
            b.addStatement("_size += $L", enumSizeCall(number, CodeBlock.of("$L", numVar)));
            b.endControlFlow();
            b.endControlFlow();
        }
    }

    private static void computeRepeated(CodeBlock.Builder b, WireFieldPlan fp) {
        FieldModel field = fp.field();
        b.beginControlFlow("if ($L)", presentRepeated(field));
        if (fp.writesPacked()) {
            CodeBlock sizeExpr = fp.usesPackedWire()
                ? packedWireSizeCall(field, field.localName)
                : CodeBlock.of("$L($L)", packedSizeOf(field), field.localName);
            if (fp.cachesPackedSize()) {
                String packed = "_packed_" + field.number;
                b.addStatement("int $L = $L", packed, sizeExpr);
                b.addStatement("cache.push($L)", packed);
                b.addStatement("_size += $L", lengthDelimitedSizeCall(field.number, packed));
            } else {
                b.addStatement("_size += $L", lengthDelimitedSizeCall(field.number, sizeExpr));
            }
        } else {
            if (fp.cachesIntSize()) {
                String countExpr = field.array ? field.localName + ".length" : field.localName + ".size()";
                b.addStatement("cache.ensureAdditional($L)", countExpr);
            }
            switch (fp.listRandomAccessStrategy()) {
                case DIRECT_RANDOM_ACCESS -> {
                    b.beginControlFlow("for (int _i = 0, _n = $L.size(); _i < _n; _i++)", field.localName);
                    b.addStatement("$T _item = $L.get(_i)", javaType(field.element), field.localName);
                    emitUnpackedElementSize(b, fp);
                    b.endControlFlow();
                }
                case DISPATCH_WITH_FALLBACK -> {
                    b.beginControlFlow("if ($L instanceof $T)", field.localName, RANDOM_ACCESS);
                    b.beginControlFlow("for (int _i = 0, _n = $L.size(); _i < _n; _i++)", field.localName);
                    b.addStatement("$T _item = $L.get(_i)", javaType(field.element), field.localName);
                    emitUnpackedElementSize(b, fp);
                    b.endControlFlow();
                    b.nextControlFlow("else");
                    if (fp.listFallbackNeedsCache()) {
                        b.addStatement("_size += $L($L, cache)", unpackedListSize(field), field.localName);
                    } else {
                        b.addStatement("_size += $L($L)", unpackedListSize(field), field.localName);
                    }
                    b.endControlFlow();
                }
                case DIRECT_SEQUENTIAL -> {
                    b.beginControlFlow("for ($T _item : $L)", javaType(field.element), field.localName);
                    emitUnpackedElementSize(b, fp);
                    b.endControlFlow();
                }
                case NONE -> throw new IllegalStateException("expected unpacked list strategy for " + field.name);
            }
        }
        b.endControlFlow();
    }

    private static void computeMap(CodeBlock.Builder b, WireFieldPlan fp) {
        FieldModel field = fp.field();
        MapEntryPlan mp = fp.mapEntryPlan();
        b.beginControlFlow("if ($L != null && !$L.isEmpty())", field.localName, field.localName);
        if (fp.cachesIntSize()) {
            b.addStatement("cache.ensureAdditional($L.size())", field.localName);
        }
        beginMapLoop(b, fp, true);
        CodeBlock entrySize = mp.sizeHelperNeedsCache()
            ? CodeBlock.of("$L($L, $L, cache)", mapEntrySizeOf(field), mapEntryKeyExpr(mp), mapEntryValueExpr(mp))
            : CodeBlock.of("$L($L, $L)", mapEntrySizeOf(field), mapEntryKeyExpr(mp), mapEntryValueExpr(mp));
        b.addStatement("_size += $L", lengthDelimitedSizeCall(field.number, entrySize));
        b.endControlFlow();
        b.endControlFlow();
    }

    private static void computeOneof(CodeBlock.Builder b, WireFieldPlan fp) {
        oneofCases(b, fp, WireSizeEmitter::oneofCaseSize);
    }

    private static void oneofCaseSize(CodeBlock.Builder b, WireOneofCasePlan cp) {
        OneofCaseModel c = cp.oneofCase();
        String value = c.accessor == null ? "_c" : "_c." + c.accessor;
        if (c.empty()) {
            b.addStatement("_size += $L", CodedSize.tag(c.number) + 1);
        } else if (c.selfMessage) {
            if (cp.cachesIntSize()) {
                String slot = "_slot_" + c.number;
                String sz = "_sz_" + c.number;
                b.addStatement("int $L = cache.reserve()", slot);
                b.addStatement("int $L = $L", sz, computeNestedSize(c.payload, "_c"));
                b.addStatement("cache.set($L, $L)", slot, sz);
                b.addStatement("_size += $L", lengthDelimitedSizeCall(c.number, sz));
            } else {
                b.addStatement("_size += $L",
                    lengthDelimitedSizeCall(c.number, computeNestedSize(c.payload, "_c")));
            }
        } else if (c.payload.kind == FieldKind.MESSAGE) {
            String slot = "_slot_" + c.number;
            String sz = "_sz_" + c.number;
            b.addStatement("$T _p = $L", javaType(c.payload), value);
            b.beginControlFlow("if (_p != null)");
            if (cp.cachesIntSize()) {
                b.addStatement("int $L = cache.reserve()", slot);
                b.addStatement("int $L = $L", sz, computeNestedSize(c.payload, "_p"));
                b.addStatement("cache.set($L, $L)", slot, sz);
                b.addStatement("_size += $L", lengthDelimitedSizeCall(c.number, sz));
            } else {
                b.addStatement("_size += $L", lengthDelimitedSizeCall(c.number, computeNestedSize(c.payload, "_p")));
            }
            b.endControlFlow();
        } else if (c.payload.kind == FieldKind.ENUM) {
            b.beginControlFlow("if ($L)", enumPresent(c.payload, value));
            b.addStatement("_size += $L",
                enumSizeCall(c.number, CodeBlock.of("$L($L)", enumNumberOf(c.payload.enumModel), value)));
            b.endControlFlow();
        } else {
            String scalarValue = oneofScalarPayload(b, c, value);
            if (c.payload.adapterType != null) {
                String w = oneofWireLocal(c);
                assignToWireForSize(b, c.payload, scalarValue, w, cp.cachesObject());
                b.addStatement("_size += $L", sizeCall(c.payload, c.number, w));
            } else {
                b.addStatement("_size += $L", sizeCall(c.payload, c.number, scalarValue));
            }
        }
    }
}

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

import com.palantir.javapoet.CodeBlock;
import com.palantir.javapoet.MethodSpec;
import com.palantir.javapoet.TypeName;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.OneofCaseModel;
import io.github.rawvoid.protovia.wire.CodedSize;

import javax.lang.model.element.Modifier;
import java.util.ArrayList;
import java.util.List;

import static io.github.rawvoid.protovia.processor.gen.GenTypes.*;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.*;
import static io.github.rawvoid.protovia.processor.gen.WireTypes.*;
import static io.github.rawvoid.protovia.processor.model.Names.*;

/**
 * Emits {@code computeSize} methods and related field-size logic.
 *
 * @author Rawvoid
 */
final class SizeEmitter {

    private SizeEmitter() {
    }

    static List<MethodSpec> computeSizeMethods(MessageModel model, TypeName msgType) {
        List<MethodSpec> methods = new ArrayList<>();
        boolean cached = CodecGenerator.needsSizeCache(model);
        boolean split = shouldSplit(model);
        boolean outlinedUnknown = outlineUnknown(model);
        if (!cached) {
            if (!split) {
                CodeBlock.Builder body = CodeBlock.builder();
                body.addStatement("int size = 0");
                for (FieldModel field : model.fields) {
                    computeField(body, field);
                }
                if (outlinedUnknown) {
                    body.addStatement("size += _unknownSize(value)");
                } else {
                    emitUnknown(body, model, true);
                }
                body.addStatement("return size");
                methods.add(MethodSpec.methodBuilder("computeSize")
                    .addAnnotation(Override.class)
                    .addModifiers(Modifier.PUBLIC)
                    .returns(TypeName.INT)
                    .addParameter(msgType, "value")
                    .addCode(body.build())
                    .build());
                if (outlinedUnknown) {
                    methods.add(unknownSizeMethod(model, msgType));
                }
                return methods;
            }
            List<List<FieldModel>> chunks = chunkFields(model.fields);
            CodeBlock.Builder body = CodeBlock.builder();
            body.addStatement("int size = 0");
            for (int i = 0; i < chunks.size(); i++) {
                body.addStatement("size += _computeSize_$L(value)", i);
            }
            if (model.unknown != null) {
                body.addStatement("size += _unknownSize(value)");
            }
            body.addStatement("return size");
            methods.add(MethodSpec.methodBuilder("computeSize")
                .addAnnotation(Override.class)
                .addModifiers(Modifier.PUBLIC)
                .returns(TypeName.INT)
                .addParameter(msgType, "value")
                .addCode(body.build())
                .build());
            for (int i = 0; i < chunks.size(); i++) {
                methods.add(computeSizeChunk(i, chunks.get(i), msgType, false));
            }
            if (model.unknown != null) {
                methods.add(unknownSizeMethod(model, msgType));
            }
            return methods;
        }
        methods.add(MethodSpec.methodBuilder("computeSize")
            .addAnnotation(Override.class)
            .addModifiers(Modifier.PUBLIC)
            .returns(TypeName.INT)
            .addParameter(msgType, "value")
            .addStatement("return computeSize(value, $T.NOOP)", SIZE_CACHE)
            .build());
        if (!split) {
            methods.add(computeSizeWithCache(model, msgType, outlinedUnknown));
            if (outlinedUnknown) {
                methods.add(unknownSizeMethod(model, msgType));
            }
            return methods;
        }
        List<List<FieldModel>> chunks = chunkFields(model.fields);
        CodeBlock.Builder body = CodeBlock.builder();
        body.addStatement("int size = 0");
        for (int i = 0; i < chunks.size(); i++) {
            body.addStatement("size += _computeSize_$L(value, cache)", i);
        }
        if (model.unknown != null) {
            body.addStatement("size += _unknownSize(value)");
        }
        body.addStatement("return size");
        methods.add(MethodSpec.methodBuilder("computeSize")
            .addAnnotation(Override.class)
            .addModifiers(Modifier.PUBLIC)
            .returns(TypeName.INT)
            .addParameter(msgType, "value")
            .addParameter(SIZE_CACHE, "cache")
            .addCode(body.build())
            .build());
        for (int i = 0; i < chunks.size(); i++) {
            methods.add(computeSizeChunk(i, chunks.get(i), msgType, true));
        }
        if (model.unknown != null) {
            methods.add(unknownSizeMethod(model, msgType));
        }
        return methods;
    }

    private static MethodSpec computeSizeWithCache(MessageModel model, TypeName msgType, boolean outlinedUnknown) {
        CodeBlock.Builder body = CodeBlock.builder();
        body.addStatement("int size = 0");
        for (FieldModel field : model.fields) {
            computeField(body, field);
        }
        if (outlinedUnknown) {
            body.addStatement("size += _unknownSize(value)");
        } else {
            emitUnknown(body, model, true);
        }
        body.addStatement("return size");
        return MethodSpec.methodBuilder("computeSize")
            .addAnnotation(Override.class)
            .addModifiers(Modifier.PUBLIC)
            .returns(TypeName.INT)
            .addParameter(msgType, "value")
            .addParameter(SIZE_CACHE, "cache")
            .addCode(body.build())
            .build();
    }

    private static MethodSpec computeSizeChunk(
        int index, List<FieldModel> fields, TypeName msgType, boolean withCache) {
        CodeBlock.Builder body = CodeBlock.builder();
        body.addStatement("int size = 0");
        for (FieldModel field : fields) {
            computeField(body, field);
        }
        body.addStatement("return size");
        MethodSpec.Builder method = MethodSpec.methodBuilder("_computeSize_" + index)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.INT)
            .addParameter(msgType, "value");
        if (withCache) {
            method.addParameter(SIZE_CACHE, "cache");
        }
        return method.addCode(body.build()).build();
    }

    private static MethodSpec unknownSizeMethod(MessageModel model, TypeName msgType) {
        CodeBlock.Builder body = CodeBlock.builder();
        String uLocal = model.unknown.localName();
        body.addStatement("$T $L = $L", UNKNOWN_FIELDS, uLocal, model.unknown.readExpr());
        int maxExcluded = countUnknownEnumExclusions(model);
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
            .addParameter(msgType, "value")
            .addCode(body.build())
            .build();
    }

    private static void computeField(CodeBlock.Builder b, FieldModel field) {
        loadField(b, field);
        switch (field.kind) {
            case SCALAR -> computeScalar(b, field, field.localName, field.number, field.optional, field.javaOptional);
            case ENUM -> computeEnum(b, field, field.localName, field.number, field.optional);
            case MESSAGE -> computeMessage(b, field);
            case REPEATED -> computeRepeated(b, field);
            case MAP -> computeMap(b, field);
            case ONEOF -> computeOneof(b, field);
        }
    }

    private static void computeScalar(
        CodeBlock.Builder b, FieldModel field, String var, int number, boolean optional, boolean javaOptional) {
        String valueExpr = javaOptional ? var + ".get()" : var;
        b.beginControlFlow("if ($L)", presentCondition(field, var, optional, javaOptional));
        if (field.adapterType != null) {
            assignToWireForSize(b, field, valueExpr, wireLocal(field));
            b.addStatement("size += $L", sizeCall(field, number, wireLocal(field)));
        } else {
            b.addStatement("size += $L", sizeCall(field, number, valueExpr));
        }
        b.endControlFlow();
    }

    private static void computeMessage(CodeBlock.Builder b, FieldModel field) {
        String slot = "_slot_" + field.number;
        String sz = "_sz_" + field.number;
        boolean cached = cachesMessageSize(field);
        if (field.javaOptional) {
            String msgVar = "_msg_" + field.number;
            b.beginControlFlow("if ($L != null && $L.isPresent())", field.localName, field.localName);
            b.addStatement("$T $L = $L.get()", optionalValueType(field), msgVar, field.localName);
            if (cached) {
                b.addStatement("int $L = cache.reserve()", slot);
                b.addStatement("int $L = $L", sz, computeNestedSize(field, msgVar));
                b.addStatement("cache.set($L, $L)", slot, sz);
                b.addStatement("size += $L", lengthDelimitedSizeCall(field.number, sz));
            } else {
                b.addStatement("size += $L", lengthDelimitedSizeCall(field.number, computeNestedSize(field, msgVar)));
            }
            b.endControlFlow();
        } else {
            b.beginControlFlow("if ($L != null)", field.localName);
            if (cached) {
                b.addStatement("int $L = cache.reserve()", slot);
                b.addStatement("int $L = $L", sz, computeNestedSize(field, field.localName));
                b.addStatement("cache.set($L, $L)", slot, sz);
                b.addStatement("size += $L", lengthDelimitedSizeCall(field.number, sz));
            } else {
                b.addStatement("size += $L",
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
                b.addStatement("size += $L", enumSizeCall(number, CodeBlock.of("$L($L)", helper, ev)));
                b.endControlFlow();
            } else {
                b.addStatement("size += $L", enumSizeCall(number, CodeBlock.of("$L($L)", helper, ev)));
            }
            b.endControlFlow();
            return;
        }
        if (optional) {
            b.beginControlFlow("if ($L)", enumPresent(field, var));
            b.addStatement("size += $L", enumSizeCall(number, CodeBlock.of("$L($L)", helper, var)));
            b.endControlFlow();
        } else {
            String numVar = "_num_" + number;
            b.beginControlFlow("if ($L)", enumPresent(field, var));
            b.addStatement("int $L = $L($L)", numVar, helper, var);
            b.beginControlFlow("if ($L != 0)", numVar);
            b.addStatement("size += $L", enumSizeCall(number, CodeBlock.of("$L", numVar)));
            b.endControlFlow();
            b.endControlFlow();
        }
    }

    private static void computeRepeated(CodeBlock.Builder b, FieldModel field) {
        b.beginControlFlow("if ($L)", presentRepeated(field));
        if (field.packed && field.packable()) {
            CodeBlock sizeExpr = usesPackedWire(field)
                ? packedWireSizeCall(field, field.localName)
                : CodeBlock.of("$L($L)", packedSizeOf(field), field.localName);
            if (cachesPackedSize(field)) {
                String packed = "_packed_" + field.number;
                b.addStatement("int $L = $L", packed, sizeExpr);
                b.addStatement("cache.push($L)", packed);
                b.addStatement("size += $L", lengthDelimitedSizeCall(field.number, packed));
            } else {
                b.addStatement("size += $L", lengthDelimitedSizeCall(field.number, sizeExpr));
            }
        } else if (isKnownRandomAccessList(field)) {
            b.beginControlFlow("for (int _i = 0, _n = $L.size(); _i < _n; _i++)", field.localName);
            b.addStatement("$T item = $L.get(_i)", javaType(field.element), field.localName);
            emitUnpackedElementSize(b, field);
            b.endControlFlow();
        } else if (needsRandomAccessDispatch(field)) {
            b.beginControlFlow("if ($L instanceof $T)", field.localName, RANDOM_ACCESS);
            b.beginControlFlow("for (int _i = 0, _n = $L.size(); _i < _n; _i++)", field.localName);
            b.addStatement("$T item = $L.get(_i)", javaType(field.element), field.localName);
            emitUnpackedElementSize(b, field);
            b.endControlFlow();
            b.nextControlFlow("else");
            if (listSizeFallbackNeedsCache(field)) {
                b.addStatement("size += $L($L, cache)", unpackedListSizeHelper(field), field.localName);
            } else {
                b.addStatement("size += $L($L)", unpackedListSizeHelper(field), field.localName);
            }
            b.endControlFlow();
        } else {
            b.beginControlFlow("for ($T item : $L)", javaType(field.element), field.localName);
            emitUnpackedElementSize(b, field);
            b.endControlFlow();
        }
        b.endControlFlow();
    }

    private static void computeMap(CodeBlock.Builder b, FieldModel field) {
        b.beginControlFlow("if ($L != null && !$L.isEmpty())", field.localName, field.localName);
        beginMapLoop(b, field, true);
        CodeBlock entrySize = CodeBlock.of("$L($L, $L, cache)",
            mapEntrySizeOf(field), mapEntryKeyExpr(field), mapEntryValueExpr(field));
        b.addStatement("size += $L", lengthDelimitedSizeCall(field.number, entrySize));
        b.endControlFlow();
        b.endControlFlow();
    }

    private static void computeOneof(CodeBlock.Builder b, FieldModel field) {
        oneofCases(b, field, SizeEmitter::oneofCaseSize);
    }

    private static void oneofCaseSize(CodeBlock.Builder b, OneofCaseModel c) {
        String value = c.accessor == null ? "_c" : "_c." + c.accessor;
        if (c.empty()) {
            b.addStatement("size += $L", CodedSize.tag(c.number) + 1);
        } else if (c.selfMessage) {
            if (cachesMessageSize(c.payload)) {
                String slot = "_slot_" + c.number;
                String sz = "_sz_" + c.number;
                b.addStatement("int $L = cache.reserve()", slot);
                b.addStatement("int $L = $L", sz, computeNestedSize(c.payload, "_c"));
                b.addStatement("cache.set($L, $L)", slot, sz);
                b.addStatement("size += $L", lengthDelimitedSizeCall(c.number, sz));
            } else {
                b.addStatement("size += $L",
                    lengthDelimitedSizeCall(c.number, computeNestedSize(c.payload, "_c")));
            }
        } else if (c.payload.kind == FieldKind.MESSAGE) {
            String slot = "_slot_" + c.number;
            String sz = "_sz_" + c.number;
            b.addStatement("$T _p = $L", javaType(c.payload), value);
            b.beginControlFlow("if (_p != null)");
            if (cachesMessageSize(c.payload)) {
                b.addStatement("int $L = cache.reserve()", slot);
                b.addStatement("int $L = $L", sz, computeNestedSize(c.payload, "_p"));
                b.addStatement("cache.set($L, $L)", slot, sz);
                b.addStatement("size += $L", lengthDelimitedSizeCall(c.number, sz));
            } else {
                b.addStatement("size += $L", lengthDelimitedSizeCall(c.number, computeNestedSize(c.payload, "_p")));
            }
            b.endControlFlow();
        } else if (c.payload.kind == FieldKind.ENUM) {
            b.beginControlFlow("if ($L)", enumPresent(c.payload, value));
            b.addStatement("size += $L",
                enumSizeCall(c.number, CodeBlock.of("$L($L)", enumNumberOf(c.payload.enumModel), value)));
            b.endControlFlow();
        } else {
            String scalarValue = oneofScalarPayload(b, c, value);
            if (c.payload.adapterType != null) {
                String w = oneofWireLocal(c);
                assignToWireForSize(b, c.payload, scalarValue, w);
                b.addStatement("size += $L", sizeCall(c.payload, c.number, w));
            } else {
                b.addStatement("size += $L", sizeCall(c.payload, c.number, scalarValue));
            }
        }
    }
}

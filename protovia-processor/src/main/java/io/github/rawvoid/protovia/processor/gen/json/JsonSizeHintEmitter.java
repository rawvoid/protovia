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

import com.palantir.javapoet.ClassName;
import com.palantir.javapoet.CodeBlock;
import com.palantir.javapoet.MethodSpec;
import com.palantir.javapoet.TypeName;
import com.palantir.javapoet.TypeSpec;
import io.github.rawvoid.protovia.ProtoType;
import io.github.rawvoid.protovia.processor.gen.CommonGenTypes;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.PrimitiveBatchOp;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.RepeatedPlan;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.Slot;
import io.github.rawvoid.protovia.processor.model.CollectionKind;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.PrimitiveListSpec;

import javax.lang.model.element.Modifier;
import java.nio.charset.StandardCharsets;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.BYTE_BUFFER;
import static io.github.rawvoid.protovia.processor.gen.json.JsonExprs.loadField;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.GENERATED_JSON_CODEC;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_RUNTIME;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.jsonCodecInstance;

/**
 * Emits {@code estimateJsonSize(T, int)} (UTF-8 bytes) and {@code estimateJsonCharSize(T, int)}
 * (Latin-1/UTF-16 characters with bitwise-inverted non-Latin-1 signaling) output capacity hints
 * for generated JSON codecs, mirroring {@link io.github.rawvoid.protovia.processor.gen.wire.WireSizeEmitter}.
 *
 * @author Rawvoid
 */
final class JsonSizeHintEmitter {

    private static final int DEFAULT_SIZE_ESTIMATE = 256;
    private static final long MIN_SIZE_ESTIMATE = 64L;
    private static final long MAX_SIZE_ESTIMATE = 262_144L;
    private static final int MAX_ESTIMATE_DEPTH = 3;
    private static final ClassName INT_ARRAY_LIST =
        CommonGenTypes.primitiveListType(PrimitiveListSpec.INT);

    private JsonSizeHintEmitter() {
    }

    static void emit(TypeSpec.Builder type, JsonMessagePlan plan) {
        int utf8Constant = emitMethod(type, plan, false, -1);
        emitMethod(type, plan, true, utf8Constant);
    }

    /**
     * Emits either {@code estimateJsonSize} ({@code charMode == false}) or
     * {@code estimateJsonCharSize} ({@code charMode == true}). Returns the constant estimate when
     * the emitted method is constant-only, or {@code -1} when dynamic.
     */
    private static int emitMethod(
        TypeSpec.Builder type, JsonMessagePlan plan, boolean charMode, int utf8Constant) {
        MessageModel model = plan.model();
        TypeName msgType = plan.msgType();
        boolean split = plan.splitWrite();

        long base = 2L;
        CodeBlock.Builder dynamic = split ? null : CodeBlock.builder();
        boolean hasDynamic = false;
        boolean hasNonLatin1Key = false;
        boolean canBeNonLatin1 = false;

        for (FieldModel field : model.fields) {
            if (field.kind == FieldKind.ONEOF) {
                if (split) {
                    base += 32L;
                } else {
                    hasDynamic = true;
                    dynamic.beginControlFlow("if ($L != null)", field.readExpr);
                    dynamic.addStatement("_est += 32L");
                    dynamic.endControlFlow();
                }
                continue;
            }

            Slot slot = plan.slotByNumber(field.number);
            if (charMode && hasNonLatin1(slot.keyJsonLiteral())) {
                hasNonLatin1Key = true;
                canBeNonLatin1 = true;
            }
            long keyOverhead = keyOverhead(slot, charMode);
            switch (field.kind) {
                case SCALAR -> {
                    if (plan.fieldAdapter(field) != null || field.adapterType != null) {
                        base += keyOverhead + 12L;
                    } else if (field.protoType == ProtoType.STRING) {
                        if (split) {
                            base += keyOverhead + 16L;
                        } else {
                            hasDynamic = true;
                            canBeNonLatin1 = true;
                            emitEstimateString(dynamic, field, keyOverhead, charMode);
                        }
                    } else if (field.protoType == ProtoType.BYTES) {
                        if (split) {
                            base += keyOverhead + 16L;
                        } else {
                            hasDynamic = true;
                            emitEstimateBytes(dynamic, field, keyOverhead);
                        }
                    } else {
                        base += keyOverhead + scalarAvgBytes(field.protoType);
                    }
                }
                case ENUM -> base += keyOverhead + 16L;
                case MESSAGE -> {
                    boolean adapted = plan.fieldAdapter(field) != null;
                    if (split) {
                        long msgEst = adapted ? 16L : messageEstimate(field);
                        base += keyOverhead + msgEst;
                    } else if (!adapted && field.wellKnownType == null) {
                        hasDynamic = true;
                        canBeNonLatin1 = true;
                        emitEstimateNestedMessage(dynamic, field, keyOverhead, charMode);
                    } else {
                        hasDynamic = true;
                        long msgEst = adapted ? 16L : messageEstimate(field);
                        emitEstimateMessage(dynamic, field, keyOverhead + msgEst);
                    }
                }
                case REPEATED -> {
                    if (split) {
                        base += keyOverhead + 16L;
                    } else {
                        hasDynamic = true;
                        if (emitEstimateRepeatedField(dynamic, field, plan, keyOverhead + 2L, charMode)) {
                            canBeNonLatin1 = true;
                        }
                    }
                }
                case MAP -> {
                    if (split) {
                        base += keyOverhead + 16L;
                    } else {
                        hasDynamic = true;
                        emitEstimateMap(dynamic, field, keyOverhead + 2L);
                    }
                }
                case ONEOF -> throw new AssertionError("handled above");
            }
        }

        String methodName = charMode ? "estimateJsonCharSize" : "estimateJsonSize";

        if (!hasDynamic || base >= MAX_SIZE_ESTIMATE) {
            int clamped = (int) Math.max(MIN_SIZE_ESTIMATE, Math.min(base, MAX_SIZE_ESTIMATE));
            if (charMode) {
                if (!hasNonLatin1Key && clamped == utf8Constant) {
                    // Default GeneratedJsonCodec.estimateJsonCharSize delegates to Math.max(0, estimateJsonSize).
                    return clamped;
                }
                int retVal = hasNonLatin1Key ? ~clamped : clamped;
                type.addMethod(MethodSpec.methodBuilder(methodName)
                    .addAnnotation(Override.class)
                    .addModifiers(Modifier.PUBLIC)
                    .returns(TypeName.INT)
                    .addParameter(msgType, "value")
                    .addParameter(TypeName.INT, "depth")
                    .addStatement("return $L", retVal)
                    .build());
                return clamped;
            }
            if (clamped == DEFAULT_SIZE_ESTIMATE) {
                return clamped;
            }
            type.addMethod(MethodSpec.methodBuilder(methodName)
                .addAnnotation(Override.class)
                .addModifiers(Modifier.PUBLIC)
                .returns(TypeName.INT)
                .addParameter(msgType, "value")
                .addParameter(TypeName.INT, "depth")
                .addStatement("return $L", clamped)
                .build());
            return clamped;
        }

        if (charMode && !canBeNonLatin1 && !hasNonAsciiKey(plan)) {
            // Pure ASCII keys with no strings or nested messages: delegate to estimateJsonSize,
            // which keeps a +12.5% (>>> 3) margin at depth == 0 instead of charMode's +6.25% (>>> 4).
            return -1;
        }

        CodeBlock.Builder body = CodeBlock.builder();
        body.addStatement("long _est = $LL", base);
        if (charMode && canBeNonLatin1) {
            body.addStatement("boolean _nonLatin1 = $L", hasNonLatin1Key);
        }
        body.add(dynamic.build());
        body.beginControlFlow("if (depth == 0)");
        body.addStatement("_est += _est >>> $L", charMode ? 4 : 3);
        body.endControlFlow();
        if (charMode && canBeNonLatin1) {
            body.addStatement("int _res = (int) $T.min(_est, $LL)", Math.class, MAX_SIZE_ESTIMATE);
            body.addStatement("return _nonLatin1 ? ~_res : _res");
        } else {
            body.addStatement("return (int) $T.min(_est, $LL)", Math.class, MAX_SIZE_ESTIMATE);
        }

        type.addMethod(MethodSpec.methodBuilder(methodName)
            .addAnnotation(Override.class)
            .addModifiers(Modifier.PUBLIC)
            .returns(TypeName.INT)
            .addParameter(msgType, "value")
            .addParameter(TypeName.INT, "depth")
            .addCode(body.build())
            .build());
        return -1;
    }

    private static void emitEstimateString(
        CodeBlock.Builder b, FieldModel field, long keyOverhead, boolean charMode) {
        long fixed = keyOverhead + 2L;
        String f = field.localName;
        loadField(b, field);
        if (field.javaOptional) {
            b.beginControlFlow("if ($L != null)", f);
            b.addStatement("$T _s = $L.orElse(null)", String.class, f);
            b.beginControlFlow("if (_s != null)");
            emitStringBody(b, "_s", fixed, charMode);
            b.endControlFlow();
            b.endControlFlow();
        } else {
            b.beginControlFlow("if ($L != null)", f);
            emitStringBody(b, f, fixed, charMode);
            b.endControlFlow();
        }
    }

    private static void emitStringBody(
        CodeBlock.Builder b, String varName, long fixed, boolean charMode) {
        b.addStatement("int _len = $L.length()", varName);
        b.beginControlFlow("if (_len != 0)");
        if (charMode) {
            b.addStatement("_est += $LL + _len", fixed);
            b.beginControlFlow(
                "if (!_nonLatin1 && ($L.charAt(0) > 0xFF || (_len >= 32 && $T.hasNonLatin1Sample($L))))",
                varName, JSON_RUNTIME, varName);
            b.addStatement("_nonLatin1 = true");
            b.endControlFlow();
        } else {
            b.addStatement("_est += $LL + ($L.charAt(0) >= 0x80 ? _len * 3L : _len)", fixed, varName);
        }
        b.endControlFlow();
    }

    private static void emitEstimateBytes(CodeBlock.Builder b, FieldModel field, long keyOverhead) {
        long fixed = keyOverhead + 2L;
        String f = field.localName;
        loadField(b, field);
        if (field.byteArray) {
            if (field.javaOptional) {
                b.beginControlFlow("if ($L != null)", f);
                b.addStatement("byte[] _b = $L.orElse(null)", f);
                b.beginControlFlow("if (_b != null && _b.length != 0)");
                b.addStatement("_est += $LL + _b.length + (_b.length >>> 1)", fixed);
                b.endControlFlow();
                b.endControlFlow();
            } else {
                b.beginControlFlow("if ($L != null && $L.length != 0)", f, f);
                b.addStatement("_est += $LL + $L.length + ($L.length >>> 1)", fixed, f, f);
                b.endControlFlow();
            }
        } else if (field.byteBuffer) {
            if (field.javaOptional) {
                b.beginControlFlow("if ($L != null)", f);
                b.addStatement("$T _bb = $L.orElse(null)", BYTE_BUFFER, f);
                b.beginControlFlow("if (_bb != null)");
                b.addStatement("int _r = _bb.remaining()");
                b.beginControlFlow("if (_r != 0)");
                b.addStatement("_est += $LL + _r + (_r >>> 1)", fixed);
                b.endControlFlow();
                b.endControlFlow();
                b.endControlFlow();
            } else {
                b.beginControlFlow("if ($L != null)", f);
                b.addStatement("int _r = $L.remaining()", f);
                b.beginControlFlow("if (_r != 0)");
                b.addStatement("_est += $LL + _r + (_r >>> 1)", fixed);
                b.endControlFlow();
                b.endControlFlow();
            }
        } else {
            throw new IllegalStateException("unexpected unadapted BYTES field: " + field.name);
        }
    }

    private static void emitEstimateNestedMessage(
        CodeBlock.Builder b, FieldModel field, long keyOverhead, boolean charMode) {
        String f = field.localName;
        ClassName targetType = ClassName.get(field.messageType);
        loadField(b, field);
        if (field.javaOptional) {
            b.beginControlFlow("if ($L != null)", f);
            b.addStatement("$T _m = $L.orElse(null)", targetType, f);
            b.beginControlFlow("if (_m != null)");
            emitNestedMessageCall(b, field, targetType, "_m", keyOverhead, charMode);
            b.endControlFlow();
            b.endControlFlow();
        } else {
            b.beginControlFlow("if ($L != null)", f);
            emitNestedMessageCall(b, field, targetType, f, keyOverhead, charMode);
            b.endControlFlow();
        }
    }

    private static void emitNestedMessageCall(
        CodeBlock.Builder b,
        FieldModel field,
        ClassName targetType,
        String targetVar,
        long keyOverhead,
        boolean charMode) {
        if (charMode) {
            b.beginControlFlow("if ($T.compareUnsigned(depth, $L) < 0)", Integer.class, MAX_ESTIMATE_DEPTH);
            b.addStatement(
                "int _c = (($T<$T>) $L).estimateJsonCharSize($L, depth + 1)",
                GENERATED_JSON_CODEC, targetType, jsonCodecInstance(field), targetVar);
            b.beginControlFlow("if (_c < 0)");
            b.addStatement("_nonLatin1 = true");
            b.addStatement("_c = ~_c");
            b.endControlFlow();
            b.addStatement("_est += $LL + (long) _c", keyOverhead);
            b.nextControlFlow("else");
            b.addStatement("_est += $LL", keyOverhead + 32L);
            b.endControlFlow();
        } else {
            b.addStatement(
                "_est += $LL + ($T.compareUnsigned(depth, $L) < 0"
                    + " ? (($T<$T>) $L).estimateJsonSize($L, depth + 1) : 32L)",
                keyOverhead, Integer.class, MAX_ESTIMATE_DEPTH,
                GENERATED_JSON_CODEC, targetType, jsonCodecInstance(field), targetVar);
        }
    }

    private static void emitEstimateMessage(CodeBlock.Builder b, FieldModel field, long presentBytes) {
        if (field.javaOptional) {
            String f = field.localName;
            loadField(b, field);
            b.beginControlFlow("if ($L != null && $L.isPresent())", f, f);
            b.addStatement("_est += $LL", presentBytes);
            b.endControlFlow();
        } else {
            b.beginControlFlow("if ($L != null)", field.readExpr);
            b.addStatement("_est += $LL", presentBytes);
            b.endControlFlow();
        }
    }

    /**
     * Emits size estimation for a repeated field and returns {@code true} if the field can
     * contribute a non-Latin-1 signal in char mode.
     */
    private static boolean emitEstimateRepeatedField(
        CodeBlock.Builder b, FieldModel field, JsonMessagePlan plan, long fixed, boolean charMode) {
        RepeatedPlan rp = plan.repeatedPlan(field);
        boolean adapted = plan.elementAdapter(field) != null || field.element.adapterType != null;
        boolean nestedMessage = !adapted
            && field.element.kind == FieldKind.MESSAGE
            && field.element.wellKnownType == null;
        boolean plainString = !adapted
            && field.element.kind == FieldKind.SCALAR
            && field.element.protoType == ProtoType.STRING
            && (field.array
                || rp.strategy() == JsonMessagePlan.ListTraversalStrategy.DIRECT_RANDOM_ACCESS
                || rp.strategy() == JsonMessagePlan.ListTraversalStrategy.RANDOM_ACCESS_DISPATCH);
        boolean sampledInt32 = !adapted
            && (rp.primitiveBatchOp() == PrimitiveBatchOp.INT32
                || rp.primitiveBatchOp() == PrimitiveBatchOp.UINT32);
        long elemFactor = adapted ? 16L : repeatedElemFactor(field.element);

        if (sampledInt32) {
            emitEstimateRepeatedInt32(b, field, rp, fixed);
            return false;
        }
        if (plainString) {
            emitEstimateRepeatedString(
                b, field, fixed, charMode,
                rp.strategy() == JsonMessagePlan.ListTraversalStrategy.RANDOM_ACCESS_DISPATCH);
            return true;
        }
        switch (rp.strategy()) {
            case PRIMITIVE_LIST -> {
                emitEstimateRepeated(b, field, fixed, elemFactor);
                return false;
            }
            case DIRECT_RANDOM_ACCESS, RANDOM_ACCESS_DISPATCH -> {
                if (nestedMessage) {
                    emitEstimateRepeatedMessage(b, field, fixed, charMode);
                    return true;
                }
                emitEstimateRepeated(b, field, fixed, elemFactor);
                return false;
            }
            case ITERABLE -> {
                if (nestedMessage && (field.array || field.collectionKind == CollectionKind.LIST)) {
                    emitEstimateRepeatedMessage(b, field, fixed, charMode);
                    return true;
                }
                emitEstimateRepeated(b, field, fixed, elemFactor);
                return false;
            }
            case NONE -> throw new IllegalStateException(
                "unexpected repeated traversal strategy NONE for field " + field.name);
        }
        return false;
    }

    private static void emitEstimateRepeatedInt32(
        CodeBlock.Builder b, FieldModel field, RepeatedPlan rp, long fixed) {
        String f = field.localName;
        boolean unsigned = rp.primitiveBatchOp() == PrimitiveBatchOp.UINT32;
        loadField(b, field);
        b.beginControlFlow("if ($L != null)", f);
        if (field.array) {
            b.addStatement("int _n = $L.length", f);
            b.beginControlFlow("if (_n != 0)");
            b.addStatement("int _v0 = $L[0]", f);
            b.addStatement("int _v1 = $L[_n - 1]", f);
            emitAddInt32Estimate(b, fixed, unsigned);
            b.endControlFlow();
        } else if (rp.concretePrimitiveList()) {
            b.addStatement("int _n = $L.size()", f);
            b.beginControlFlow("if (_n != 0)");
            b.addStatement("int _v0 = $L.getInt(0)", f);
            b.addStatement("int _v1 = $L.getInt(_n - 1)", f);
            emitAddInt32Estimate(b, fixed, unsigned);
            b.endControlFlow();
        } else {
            b.addStatement("int _n = $L.size()", f);
            b.beginControlFlow("if (_n != 0)");
            b.addStatement("long _factor = 5L");
            b.beginControlFlow("if ($L instanceof $T _ial)", f, INT_ARRAY_LIST);
            b.addStatement("int _v0 = _ial.getInt(0)");
            b.addStatement("int _v1 = _ial.getInt(_n - 1)");
            if (unsigned) {
                b.beginControlFlow(
                    "if ($T.compareUnsigned(_v0, 1000) < 0 && $T.compareUnsigned(_v1, 1000) < 0)",
                    Integer.class, Integer.class);
            } else {
                b.beginControlFlow("if (_v0 > -1000 && _v0 < 1000 && _v1 > -1000 && _v1 < 1000)");
            }
            b.addStatement("_factor = 4L");
            b.endControlFlow();
            b.endControlFlow();
            b.addStatement("_est += $LL + (long) _n * _factor", fixed);
            b.endControlFlow();
        }
        b.endControlFlow();
    }

    private static void emitAddInt32Estimate(CodeBlock.Builder b, long fixed, boolean unsigned) {
        if (unsigned) {
            b.addStatement(
                "_est += $LL + (long) _n * ($T.compareUnsigned(_v0, 1000) < 0 && $T.compareUnsigned(_v1, 1000) < 0 ? 4L : 5L)",
                fixed, Integer.class, Integer.class);
        } else {
            b.addStatement(
                "_est += $LL + (long) _n * (_v0 > -1000 && _v0 < 1000 && _v1 > -1000 && _v1 < 1000 ? 4L : 5L)",
                fixed);
        }
    }

    private static void emitEstimateRepeatedString(
        CodeBlock.Builder b, FieldModel field, long fixed, boolean charMode, boolean checkRandomAccess) {
        String f = field.localName;
        loadField(b, field);
        b.beginControlFlow("if ($L != null)", f);
        b.addStatement("int _n = $L.$L", f, field.array ? "length" : "size()");
        b.beginControlFlow("if (_n != 0)");
        b.addStatement("long _elem");
        if (checkRandomAccess) {
            b.beginControlFlow("if ($L instanceof $T)", f, JsonGenTypes.RANDOM_ACCESS);
        }
        b.addStatement("$T _first = $L", String.class, field.array ? f + "[0]" : f + ".get(0)");
        b.beginControlFlow("if (_first != null)");
        b.addStatement("int _fl = _first.length()");
        if (charMode) {
            b.beginControlFlow(
                "if (!_nonLatin1 && _fl != 0 && (_first.charAt(0) > 0xFF || (_fl >= 32 && $T.hasNonLatin1Sample(_first))))",
                JSON_RUNTIME);
            b.addStatement("_nonLatin1 = true");
            b.endControlFlow();
            b.addStatement("_elem = (long) _fl + 3L");
        } else {
            b.addStatement("_elem = (_fl != 0 && _first.charAt(0) >= 0x80 ? _fl * 3L : (long) _fl) + 3L");
        }
        b.beginControlFlow("if (_elem < 5L)");
        b.addStatement("_elem = 5L");
        b.endControlFlow();
        b.nextControlFlow("else");
        b.addStatement("_elem = 5L");
        b.endControlFlow();
        if (checkRandomAccess) {
            b.nextControlFlow("else");
            b.addStatement("_elem = 12L");
            b.endControlFlow();
        }
        b.addStatement("_est += $LL + (long) _n * _elem", fixed);
        b.endControlFlow();
        b.endControlFlow();
    }

    private static void emitEstimateRepeatedMessage(
        CodeBlock.Builder b, FieldModel field, long fixed, boolean charMode) {
        String f = field.localName;
        FieldModel element = field.element;
        loadField(b, field);
        b.beginControlFlow("if ($L != null)", f);
        if (field.array) {
            b.addStatement("int _n = $L.length", f);
        } else {
            b.addStatement("int _n = $L.size()", f);
        }
        b.beginControlFlow("if (_n != 0)");
        ClassName elementType = ClassName.get(element.messageType);
        b.addStatement("$T _first = $T.compareUnsigned(depth, $L) < 0 ? $L : null",
            elementType,
            Integer.class,
            MAX_ESTIMATE_DEPTH,
            field.array ? f + "[0]" : f + ".get(0)");
        if (charMode) {
            b.addStatement("long _elem");
            b.beginControlFlow("if (_first != null)");
            b.addStatement(
                "int _c = (($T<$T>) $L).estimateJsonCharSize(_first, depth + 1)",
                GENERATED_JSON_CODEC, elementType, jsonCodecInstance(element));
            b.beginControlFlow("if (_c < 0)");
            b.addStatement("_nonLatin1 = true");
            b.addStatement("_c = ~_c");
            b.endControlFlow();
            b.addStatement("_elem = $T.min((long) _c, $LL) + 1L", Math.class, MAX_SIZE_ESTIMATE);
            b.nextControlFlow("else");
            b.addStatement("_elem = 33L");
            b.endControlFlow();
        } else {
            b.addStatement(
                "long _elem = _first != null"
                    + " ? $T.min((long) (($T<$T>) $L).estimateJsonSize(_first, depth + 1), $LL) + 1L : 33L",
                Math.class,
                GENERATED_JSON_CODEC,
                elementType,
                jsonCodecInstance(element),
                MAX_SIZE_ESTIMATE);
        }
        b.addStatement("_est += $LL + (long) _n * _elem", fixed);
        b.endControlFlow();
        b.endControlFlow();
    }

    private static void emitEstimateRepeated(
        CodeBlock.Builder b, FieldModel field, long fixed, long elemFactor) {
        String f = field.localName;
        loadField(b, field);
        if (field.array) {
            b.beginControlFlow("if ($L != null && $L.length != 0)", f, f);
            b.addStatement("_est += $LL + (long) $L.length * $LL", fixed, f, elemFactor);
            b.endControlFlow();
        } else {
            b.beginControlFlow("if ($L != null)", f);
            b.addStatement("int _n = $L.size()", f);
            b.beginControlFlow("if (_n != 0)");
            b.addStatement("_est += $LL + (long) _n * $LL", fixed, elemFactor);
            b.endControlFlow();
            b.endControlFlow();
        }
    }

    private static void emitEstimateMap(CodeBlock.Builder b, FieldModel field, long fixed) {
        String f = field.localName;
        long entryFactor = mapEntryFactor(field.mapValue);
        loadField(b, field);
        b.beginControlFlow("if ($L != null && !$L.isEmpty())", f, f);
        b.addStatement("_est += $LL + (long) $L.size() * $LL", fixed, f, entryFactor);
        b.endControlFlow();
    }

    private static long mapEntryFactor(FieldModel value) {
        if (value == null) {
            return 16L;
        }
        return switch (value.kind) {
            case SCALAR -> switch (value.protoType) {
                case BOOL, INT32, UINT32, SINT32, FIXED32, SFIXED32 -> 12L;
                case FLOAT, DOUBLE -> 14L;
                default -> 16L;
            };
            case MESSAGE -> 32L;
            default -> 16L;
        };
    }

    private static long keyOverhead(Slot slot, boolean charMode) {
        String lit = slot.keyJsonLiteral();
        return (charMode ? lit.length() : lit.getBytes(StandardCharsets.UTF_8).length) + 1L;
    }

    private static boolean hasNonLatin1(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) > 0xFF) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasNonAsciiKey(JsonMessagePlan plan) {
        for (Slot slot : plan.slots()) {
            if (!JsonMessagePlan.isAscii(slot.keyJsonLiteral())) {
                return true;
            }
        }
        return false;
    }

    private static long scalarAvgBytes(ProtoType protoType) {
        return switch (protoType) {
            case BOOL, INT32, UINT32, SINT32, FIXED32, SFIXED32 -> 5L;
            case FLOAT, DOUBLE -> 8L;
            case INT64, UINT64, SINT64, FIXED64, SFIXED64 -> 12L;
            default -> throw new IllegalStateException("unexpected fixed scalar protoType: " + protoType);
        };
    }

    private static long repeatedElemFactor(FieldModel element) {
        return switch (element.kind) {
            case SCALAR -> switch (element.protoType) {
                case BOOL, INT32, UINT32, SINT32, FIXED32, SFIXED32 -> 5L;
                case FLOAT, DOUBLE, INT64, UINT64, SINT64, FIXED64, SFIXED64, STRING -> 12L;
                case BYTES -> 16L;
                default -> throw new IllegalStateException("unexpected scalar protoType: " + element.protoType);
            };
            case ENUM -> 12L;
            case MESSAGE -> 32L;
            default -> throw new IllegalStateException("unexpected repeated element kind: " + element.kind);
        };
    }

    private static long messageEstimate(FieldModel field) {
        if (field.wellKnownType == null) {
            return 32L;
        }
        return switch (field.wellKnownType) {
            case TIMESTAMP, DURATION -> 28L;
            case DOUBLE_VALUE, FLOAT_VALUE, INT64_VALUE, UINT64_VALUE,
                 INT32_VALUE, UINT32_VALUE, BOOL_VALUE, STRING_VALUE, BYTES_VALUE -> 12L;
            case ANY -> 32L;
        };
    }
}

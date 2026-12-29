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
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.RepeatedPlan;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.Slot;
import io.github.rawvoid.protovia.processor.model.CollectionKind;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;

import javax.lang.model.element.Modifier;
import java.nio.charset.StandardCharsets;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.BYTE_BUFFER;
import static io.github.rawvoid.protovia.processor.gen.json.JsonExprs.loadField;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.GENERATED_JSON_CODEC;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.jsonCodecInstance;

/**
 * Emits {@code estimateJsonSize(T, int)} output capacity hints for generated JSON codecs,
 * mirroring {@link io.github.rawvoid.protovia.processor.gen.wire.WireSizeEmitter}.
 *
 * @author Rawvoid
 */
final class JsonSizeHintEmitter {

    private static final int DEFAULT_SIZE_ESTIMATE = 256;
    private static final long MIN_SIZE_ESTIMATE = 64L;
    private static final long MAX_SIZE_ESTIMATE = 262_144L;
    private static final int MAX_ESTIMATE_DEPTH = 3;

    private JsonSizeHintEmitter() {
    }

    static void emit(TypeSpec.Builder type, JsonMessagePlan plan) {
        MessageModel model = plan.model();
        TypeName msgType = plan.msgType();
        boolean split = plan.splitWrite();

        long base = 2L;
        CodeBlock.Builder dynamic = split ? null : CodeBlock.builder();
        boolean hasDynamic = false;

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

            long keyOverhead = keyOverhead(plan.slotByNumber(field.number));
            switch (field.kind) {
                case SCALAR -> {
                    if (plan.fieldAdapter(field) != null || field.adapterType != null) {
                        base += keyOverhead + 12L;
                    } else if (field.protoType == ProtoType.STRING) {
                        if (split) {
                            base += keyOverhead + 16L;
                        } else {
                            hasDynamic = true;
                            emitEstimateString(dynamic, field, keyOverhead);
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
                        emitEstimateNestedMessage(dynamic, field, keyOverhead);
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
                        emitEstimateRepeatedField(dynamic, field, plan, keyOverhead + 2L);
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

        if (!hasDynamic || base >= MAX_SIZE_ESTIMATE) {
            int clamped = (int) Math.max(MIN_SIZE_ESTIMATE, Math.min(base, MAX_SIZE_ESTIMATE));
            if (clamped == DEFAULT_SIZE_ESTIMATE) {
                return;
            }
            type.addMethod(MethodSpec.methodBuilder("estimateJsonSize")
                .addAnnotation(Override.class)
                .addModifiers(Modifier.PUBLIC)
                .returns(TypeName.INT)
                .addParameter(msgType, "value")
                .addParameter(TypeName.INT, "depth")
                .addStatement("return $L", clamped)
                .build());
            return;
        }

        CodeBlock.Builder body = CodeBlock.builder();
        body.addStatement("long _est = $LL", base);
        body.add(dynamic.build());
        body.beginControlFlow("if (depth == 0)");
        body.addStatement("_est += _est >>> 3");
        body.endControlFlow();
        body.addStatement("return (int) $T.min(_est, $LL)", Math.class, MAX_SIZE_ESTIMATE);

        type.addMethod(MethodSpec.methodBuilder("estimateJsonSize")
            .addAnnotation(Override.class)
            .addModifiers(Modifier.PUBLIC)
            .returns(TypeName.INT)
            .addParameter(msgType, "value")
            .addParameter(TypeName.INT, "depth")
            .addCode(body.build())
            .build());
    }

    private static void emitEstimateString(CodeBlock.Builder b, FieldModel field, long keyOverhead) {
        long fixed = keyOverhead + 2L;
        String f = field.localName;
        loadField(b, field);
        if (field.javaOptional) {
            b.beginControlFlow("if ($L != null)", f);
            b.addStatement("$T _s = $L.orElse(null)", String.class, f);
            b.beginControlFlow("if (_s != null)");
            b.addStatement("int _len = _s.length()");
            b.beginControlFlow("if (_len != 0)");
            b.addStatement("_est += $LL + (_s.charAt(0) >= 0x80 ? _len * 3L : _len)", fixed);
            b.endControlFlow();
            b.endControlFlow();
            b.endControlFlow();
        } else {
            b.beginControlFlow("if ($L != null)", f);
            b.addStatement("int _len = $L.length()", f);
            b.beginControlFlow("if (_len != 0)");
            b.addStatement("_est += $LL + ($L.charAt(0) >= 0x80 ? _len * 3L : _len)", fixed, f);
            b.endControlFlow();
            b.endControlFlow();
        }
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

    private static void emitEstimateNestedMessage(CodeBlock.Builder b, FieldModel field, long keyOverhead) {
        String f = field.localName;
        ClassName targetType = ClassName.get(field.messageType);
        loadField(b, field);
        if (field.javaOptional) {
            b.beginControlFlow("if ($L != null)", f);
            b.addStatement("$T _m = $L.orElse(null)", targetType, f);
            b.beginControlFlow("if (_m != null)");
            b.addStatement(
                "_est += $LL + ($T.compareUnsigned(depth, $L) < 0"
                    + " ? (($T<$T>) $L).estimateJsonSize(_m, depth + 1) : 32L)",
                keyOverhead, Integer.class, MAX_ESTIMATE_DEPTH,
                GENERATED_JSON_CODEC, targetType, jsonCodecInstance(field));
            b.endControlFlow();
            b.endControlFlow();
        } else {
            b.beginControlFlow("if ($L != null)", f);
            b.addStatement(
                "_est += $LL + ($T.compareUnsigned(depth, $L) < 0"
                    + " ? (($T<$T>) $L).estimateJsonSize($L, depth + 1) : 32L)",
                keyOverhead, Integer.class, MAX_ESTIMATE_DEPTH,
                GENERATED_JSON_CODEC, targetType, jsonCodecInstance(field), f);
            b.endControlFlow();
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

    private static void emitEstimateRepeatedField(
        CodeBlock.Builder b, FieldModel field, JsonMessagePlan plan, long fixed) {
        RepeatedPlan rp = plan.repeatedPlan(field);
        boolean adapted = plan.elementAdapter(field) != null;
        boolean nestedMessage = !adapted
            && field.element.kind == FieldKind.MESSAGE
            && field.element.wellKnownType == null;
        long elemFactor = adapted ? 16L : repeatedElemFactor(field.element);
        switch (rp.strategy()) {
            case PRIMITIVE_LIST -> emitEstimateRepeated(b, field, fixed, elemFactor);
            case DIRECT_RANDOM_ACCESS, RANDOM_ACCESS_DISPATCH -> {
                if (nestedMessage) {
                    emitEstimateRepeatedMessage(b, field, fixed);
                } else {
                    emitEstimateRepeated(b, field, fixed, elemFactor);
                }
            }
            case ITERABLE -> {
                if (nestedMessage && (field.array || field.collectionKind == CollectionKind.LIST)) {
                    emitEstimateRepeatedMessage(b, field, fixed);
                } else {
                    emitEstimateRepeated(b, field, fixed, elemFactor);
                }
            }
            case NONE -> throw new IllegalStateException(
                "unexpected repeated traversal strategy NONE for field " + field.name);
        }
    }

    private static void emitEstimateRepeatedMessage(CodeBlock.Builder b, FieldModel field, long fixed) {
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
        b.addStatement(
            "long _elem = _first != null ? (long) (($T<$T>) $L).estimateJsonSize(_first, depth + 1) + 1L : 33L",
            GENERATED_JSON_CODEC,
            elementType,
            jsonCodecInstance(element));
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
        loadField(b, field);
        b.beginControlFlow("if ($L != null && !$L.isEmpty())", f, f);
        b.addStatement("_est += $LL + (long) $L.size() * 16L", fixed, f);
        b.endControlFlow();
    }

    private static long keyOverhead(Slot slot) {
        return slot.keyJsonLiteral().getBytes(StandardCharsets.UTF_8).length + 1L;
    }

    private static long scalarAvgBytes(ProtoType protoType) {
        return switch (protoType) {
            case BOOL, INT32, UINT32, SINT32, FIXED32, SFIXED32 -> 6L;
            case INT64, UINT64, SINT64, FIXED64, SFIXED64, DOUBLE -> 12L;
            case FLOAT -> 10L;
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

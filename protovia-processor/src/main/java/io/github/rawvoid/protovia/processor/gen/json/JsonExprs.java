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
import com.palantir.javapoet.TypeName;
import io.github.rawvoid.protovia.ProtoType;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.Slot;
import io.github.rawvoid.protovia.processor.model.FieldModel;

import java.nio.ByteBuffer;
import java.util.function.Consumer;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.PROTO_EXCEPTION;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.adapterInstance;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.javaType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.wireBoxedType;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_SPI;

/**
 * Pure JSON-format expressions, presence predicates, adapter null-check fragments, and shared
 * read/write statements consumed by the {@code gen.json} emitters, mirroring
 * {@link io.github.rawvoid.protovia.processor.gen.wire.WireExprs}.
 *
 * <p>Strictly depends on {@link JsonMessagePlan} (never vice versa).
 *
 * @author Rawvoid
 */
final class JsonExprs {

    private JsonExprs() {
    }

    // ---- Field loading & presence predicates ----

    static void loadField(CodeBlock.Builder b, FieldModel field) {
        b.addStatement("$T $L = $L", javaType(field), field.localName, field.readExpr);
    }

    static CodeBlock nonDefaultCondition(FieldModel field, String expr) {
        if (field.byteArray) {
            return CodeBlock.of("$L.length != 0", expr);
        }
        if (field.byteBuffer) {
            return CodeBlock.of("$L.remaining() != 0", expr);
        }
        return switch (field.protoType) {
            case BOOL -> CodeBlock.of("$L", expr);
            case FLOAT -> CodeBlock.of("$T.floatToRawIntBits($L) != 0", Float.class, expr);
            case DOUBLE -> CodeBlock.of("$T.doubleToRawLongBits($L) != 0L", Double.class, expr);
            case INT64, UINT64, SINT64, FIXED64, SFIXED64 -> CodeBlock.of("$L != 0L", expr);
            case INT32, UINT32, SINT32, FIXED32, SFIXED32 -> CodeBlock.of("$L != 0", expr);
            case STRING -> CodeBlock.of("!$L.isEmpty()", expr);
            default -> throw new IllegalStateException("unexpected scalar protoType: " + field.protoType);
        };
    }

    static CodeBlock presentRepeated(FieldModel field) {
        if (field.array) {
            return CodeBlock.of("$L != null && $L.length != 0", field.localName, field.localName);
        }
        return CodeBlock.of("$L != null && !$L.isEmpty()", field.localName, field.localName);
    }

    static void emitOptionalOrPresent(
        CodeBlock.Builder b, FieldModel field, String var, Consumer<String> body) {
        if (field.javaOptional) {
            b.beginControlFlow("if ($L != null && $L.isPresent())", var, var);
            body.accept(var + ".get()");
            b.endControlFlow();
        } else {
            b.beginControlFlow("if ($L != null)", var);
            body.accept(var);
            b.endControlFlow();
        }
    }

    // ---- Field-name & scalar write / read expressions ----

    static void writeKey(CodeBlock.Builder b, Slot slot) {
        boolean jsonAscii = JsonMessagePlan.isAscii(slot.keyJsonLiteral());
        if (!slot.hasDistinctProtoName()) {
            b.addStatement("$T.$L(writer, $L)",
                JSON_SPI,
                jsonAscii ? "writeRawAsciiFieldName" : "writeRawFieldName",
                slot.keyJsonConst());
            return;
        }
        boolean protoAscii = JsonMessagePlan.isAscii(slot.keyProtoLiteral());
        if (protoAscii == jsonAscii) {
            b.addStatement("$T.$L(writer, _presNames ? $L : $L)",
                JSON_SPI,
                jsonAscii ? "writeRawAsciiFieldName" : "writeRawFieldName",
                slot.keyProtoConst(), slot.keyJsonConst());
        } else {
            b.beginControlFlow("if (_presNames)");
            b.addStatement("$T.$L(writer, $L)",
                JSON_SPI,
                protoAscii ? "writeRawAsciiFieldName" : "writeRawFieldName",
                slot.keyProtoConst());
            b.nextControlFlow("else");
            b.addStatement("$T.$L(writer, $L)",
                JSON_SPI,
                jsonAscii ? "writeRawAsciiFieldName" : "writeRawFieldName",
                slot.keyJsonConst());
            b.endControlFlow();
        }
    }

    static CodeBlock writeScalar(ProtoType protoType, Object expr) {
        return switch (protoType) {
            case INT32, SINT32, SFIXED32 -> CodeBlock.of("writer.writeInt32($L)", expr);
            case UINT32, FIXED32 -> CodeBlock.of("writer.writeUInt32($L)", expr);
            case INT64, SINT64, SFIXED64 -> CodeBlock.of("writer.writeInt64($L)", expr);
            case UINT64, FIXED64 -> CodeBlock.of("writer.writeUInt64($L)", expr);
            case FLOAT -> CodeBlock.of("writer.writeFloat($L)", expr);
            case DOUBLE -> CodeBlock.of("writer.writeDouble($L)", expr);
            case BOOL -> CodeBlock.of("writer.writeBool($L)", expr);
            case STRING -> CodeBlock.of("writer.writeString($L)", expr);
            case BYTES -> CodeBlock.of("writer.writeBytes($L)", expr);
            default -> throw new IllegalStateException("unsupported JSON scalar protoType: " + protoType);
        };
    }

    static CodeBlock writeScalarDefault(ProtoType protoType) {
        return switch (protoType) {
            case INT32, SINT32, SFIXED32, UINT32, FIXED32 -> CodeBlock.of("writer.writeInt32(0)");
            case INT64, SINT64, SFIXED64, UINT64, FIXED64 -> CodeBlock.of("writer.writeInt64(0L)");
            case FLOAT -> CodeBlock.of("writer.writeFloat(0F)");
            case DOUBLE -> CodeBlock.of("writer.writeDouble(0D)");
            case BOOL -> CodeBlock.of("writer.writeBool(false)");
            case STRING, BYTES -> CodeBlock.of("writer.writeString(\"\")");
            default -> throw new IllegalStateException("unsupported JSON scalar protoType: " + protoType);
        };
    }

    static CodeBlock readScalarCall(FieldModel field, JsonReadMode ioMode) {
        if (field.adapterType == null && field.byteBuffer) {
            return CodeBlock.of("$T.wrap($L)", ByteBuffer.class, ioMode.spiCall("readBytes"));
        }
        return switch (field.protoType) {
            case INT32, SINT32, SFIXED32 -> ioMode.spiCall("readInt32");
            case UINT32, FIXED32 -> ioMode.spiCall("readUInt32");
            case INT64, SINT64, SFIXED64 -> ioMode.spiCall("readInt64");
            case UINT64, FIXED64 -> ioMode.spiCall("readUInt64");
            case FLOAT -> ioMode.spiCall("readFloat");
            case DOUBLE -> ioMode.spiCall("readDouble");
            case BOOL -> ioMode.spiCall("readBool");
            case STRING -> ioMode.spiCall("readString");
            case BYTES -> ioMode.spiCall("readBytes");
            default -> throw new IllegalStateException("unsupported JSON scalar protoType: " + field.protoType);
        };
    }

    static CodeBlock readScalar(FieldModel field, JsonReadMode ioMode) {
        CodeBlock read = readScalarCall(field, ioMode);
        if (field.adapterType != null) {
            return CodeBlock.of("$L.fromWire($L)", adapterInstance(field), read);
        }
        return read;
    }

    // ---- Null-check & adapter invocation fragments ----

    static void emitNullElementCheck(
        CodeBlock.Builder b, FieldModel element, String varName, String fieldName) {
        if (!element.primitive) {
            b.beginControlFlow("if ($L == null)", varName);
            b.addStatement("throw $T.encodeError($S)", PROTO_EXCEPTION,
                "null element in field " + fieldName);
            b.endControlFlow();
        }
    }

    static void emitJsonAdapterWrite(CodeBlock.Builder b, JsonAdapterRef adapter, String valueExpr) {
        b.addStatement("$T.INSTANCE.writeTo(writer, $L)",
            ClassName.get(adapter.adapterType()), valueExpr);
    }

    static void emitJsonAdapterRead(
        CodeBlock.Builder b, JsonAdapterRef adapter, String varName, String contextLabel) {
        b.addStatement("$T $L = $T.INSTANCE.readFrom(reader)",
            TypeName.get(adapter.targetType()), varName, ClassName.get(adapter.adapterType()));
        b.beginControlFlow("if ($L == null)", varName);
        b.addStatement("throw $T.decodeError($S)",
            PROTO_EXCEPTION,
            adapter.adapterType().getQualifiedName() + ".readFrom returned null for " + contextLabel);
        b.endControlFlow();
    }

    static void emitJsonStringAdapterTo(
        CodeBlock.Builder b,
        JsonAdapterRef adapter,
        String varName,
        String valueExpr,
        String contextLabel) {
        b.addStatement("$T $L = $T.INSTANCE.toJsonString($L)",
            String.class, varName, ClassName.get(adapter.adapterType()), valueExpr);
        b.beginControlFlow("if ($L == null)", varName);
        b.addStatement("throw $T.encodeError($S)",
            PROTO_EXCEPTION,
            adapter.adapterType().getQualifiedName() + ".toJsonString returned null for " + contextLabel);
        b.endControlFlow();
    }

    static void emitJsonStringAdapterFrom(
        CodeBlock.Builder b,
        JsonAdapterRef adapter,
        TypeName targetType,
        String varName,
        Object valueExpr,
        String contextLabel) {
        b.addStatement("$T $L = $T.INSTANCE.fromJsonString($L)",
            targetType, varName, ClassName.get(adapter.adapterType()), valueExpr);
        b.beginControlFlow("if ($L == null)", varName);
        b.addStatement("throw $T.decodeError($S)",
            PROTO_EXCEPTION,
            adapter.adapterType().getQualifiedName() + ".fromJsonString returned null for " + contextLabel);
        b.endControlFlow();
    }

    static void emitProtoAdapterToWire(
        CodeBlock.Builder b, FieldModel part, String varName, String valueExpr, String nullMessage) {
        b.addStatement("$T $L = $L.toWire($L)",
            wireBoxedType(part), varName, adapterInstance(part), valueExpr);
        b.beginControlFlow("if ($L == null)", varName);
        b.addStatement("throw $T.encodeError($S)", PROTO_EXCEPTION, nullMessage);
        b.endControlFlow();
    }
}

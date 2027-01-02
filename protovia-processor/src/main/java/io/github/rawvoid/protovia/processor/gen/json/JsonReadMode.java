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
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.HashEntry;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.Slot;
import io.github.rawvoid.protovia.processor.model.EnumModel;
import io.github.rawvoid.protovia.processor.model.FieldModel;

import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.GENERATED_JSON_CODEC;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_SPI;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.jsonCodecInstance;

/**
 * Single source of truth for UTF-8 vs {@link String} mode specialization in generated JSON
 * deserialization code.
 *
 * @author Rawvoid
 */
enum JsonReadMode {

    UTF8("Utf8", "_utf8"),
    STR("Str", "_str");

    private final String pascalSuffix;
    private final String snakeSuffix;

    JsonReadMode(String pascalSuffix, String snakeSuffix) {
        this.pascalSuffix = pascalSuffix;
        this.snakeSuffix = snakeSuffix;
    }

    String readFromMethod() {
        return "readFrom" + pascalSuffix;
    }

    String matchFieldMethod() {
        return "_matchField" + pascalSuffix;
    }

    String matchFieldChunkMethod(int index) {
        return "_matchField_" + index + snakeSuffix;
    }

    String fallbackMethod() {
        return "_readFallback" + pascalSuffix;
    }

    String slotMethod() {
        return "_readSlot" + pascalSuffix;
    }

    String chunkMethod(int index) {
        return "_readChunk_" + index + snakeSuffix;
    }

    String repeatedMethod(FieldModel field) {
        return JsonNames.repeatedRead(field) + snakeSuffix;
    }

    String mapMethod(FieldModel field) {
        return JsonNames.mapRead(field) + snakeSuffix;
    }

    String enumMethod(EnumModel enumModel) {
        return JsonNames.enumJsonRead(enumModel) + snakeSuffix;
    }

    String spiMethod(String baseName) {
        return baseName + pascalSuffix;
    }

    CodeBlock spiCall(String baseName) {
        return CodeBlock.of("$T.$L(reader)", JSON_SPI, spiMethod(baseName));
    }

    CodeBlock tryMatchFieldExpr(Slot slot) {
        return this == UTF8
            ? CodeBlock.of("$T.tryMatchFieldUtf8(reader, $L)", JSON_SPI, slot.keyJsonConst())
            : CodeBlock.of("$T.tryMatchFieldStr(reader, $S)", JSON_SPI, slot.keyJsonLiteral());
    }

    CodeBlock fieldNameEqualsExpr(HashEntry entry) {
        return this == UTF8
            ? CodeBlock.of("$T.fieldNameEqualsUtf8(reader, $L)", JSON_SPI, entry.nameConst())
            : CodeBlock.of("$T.fieldNameEqualsStr(reader, $L, $S)",
                JSON_SPI, entry.nameConst(), entry.name());
    }

    CodeBlock stringSliceEqualsExpr(EnumModel enumModel, EnumModel.Constant constant) {
        String constField = JsonNames.enumConstField(enumModel, constant.name());
        return this == UTF8
            ? CodeBlock.of("$T.stringSliceEqualsQuoted(reader, $L)", JSON_SPI, constField)
            : CodeBlock.of("$T.stringSliceEquals(reader, $L, $S)",
                JSON_SPI, constField, enumModel.protoConstantName(constant));
    }

    CodeBlock readMessageExpr(FieldModel field) {
        if (field.wellKnownType != null) {
            return CodeBlock.of("$L.readFrom(reader)", jsonCodecInstance(field));
        }
        return CodeBlock.of("(($T<$T>) $L).$L(reader)",
            GENERATED_JSON_CODEC, ClassName.get(field.messageType), jsonCodecInstance(field), readFromMethod());
    }
}

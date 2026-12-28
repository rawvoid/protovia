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

import com.palantir.javapoet.ArrayTypeName;
import com.palantir.javapoet.ClassName;
import com.palantir.javapoet.FieldSpec;
import com.palantir.javapoet.TypeName;
import com.palantir.javapoet.TypeSpec;
import io.github.rawvoid.protovia.processor.gen.EmitSupport;
import io.github.rawvoid.protovia.processor.model.EnumModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;

import javax.lang.model.element.Modifier;
import java.util.regex.Pattern;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.messageType;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.GENERATED_JSON_CODEC;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_CODEC;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_RUNTIME;

/**
 * Emits a {@code XxxJsonCodec} source file from a {@link JsonMessagePlan}, mirroring
 * {@link io.github.rawvoid.protovia.processor.gen.wire.WireCodecGenerator}.
 *
 * @author Rawvoid
 */
public final class JsonCodecGenerator {

    private static final Pattern BYTE_CONSTANTS_PATTERN = EmitSupport.staticFieldGroupPattern(
        "private static final byte\\[\\] \\w+ = JsonRuntime\\.(?:ascii|utf8)\\([^\\n]+;",
        "private static final byte\\[\\] ");

    /**
     * Generates the Java source for {@code plan}'s {@code XxxJsonCodec}.
     *
     * @param plan validated JSON codegen plan
     * @return formatted Java source text
     */
    public String generate(JsonMessagePlan plan) {
        MessageModel model = plan.model();
        JsonSlots slots = plan.slots();
        TypeName msgType = messageType(model);
        ClassName codecType = ClassName.get(model.packageName, model.jsonCodecSimpleName);

        TypeSpec.Builder type = EmitSupport.codecClassBuilder(
            model, codecType, GENERATED_JSON_CODEC, JSON_CODEC,
            t -> emitByteConstants(t, slots));

        JsonWriteEmitter.emit(type, plan, msgType);
        JsonSizeHintEmitter.emit(type, plan, msgType);
        JsonReadEmitter.emit(type, codecType, plan, msgType);
        JsonHelperEmitter.emit(type, plan);

        return EmitSupport.renderCodecFile(model.packageName, type.build(), BYTE_CONSTANTS_PATTERN);
    }

    private static void emitByteConstants(TypeSpec.Builder type, JsonSlots slots) {
        for (JsonSlots.Slot slot : slots.slots()) {
            type.addField(byteConstantField(slot.keyJsonConst(), slot.keyJsonLiteral()));
            if (slot.hasDistinctProtoName()) {
                type.addField(byteConstantField(slot.keyProtoConst(), slot.keyProtoLiteral()));
            }
            type.addField(byteConstantField(slot.nameJsonConst(), slot.jsonName()));
            if (slot.hasDistinctProtoName()) {
                type.addField(byteConstantField(slot.nameProtoConst(), slot.protoName()));
            }
        }
        for (EnumModel enumModel : slots.uniqueEnums()) {
            for (EnumModel.Constant c : enumModel.constants) {
                type.addField(asciiField(
                    JsonNames.enumConstField(enumModel, c.name()),
                    "\"" + enumModel.protoConstantName(c) + "\""));
            }
        }
    }

    private static FieldSpec byteConstantField(String name, String literal) {
        String fn = JsonSlots.isAscii(literal) ? "ascii" : "utf8";
        return FieldSpec.builder(ArrayTypeName.of(TypeName.BYTE), name)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC, Modifier.FINAL)
            .initializer("$T.$L($S)", JSON_RUNTIME, fn, literal)
            .build();
    }

    private static FieldSpec asciiField(String name, String literal) {
        return FieldSpec.builder(ArrayTypeName.of(TypeName.BYTE), name)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC, Modifier.FINAL)
            .initializer("$T.ascii($S)", JSON_RUNTIME, literal)
            .build();
    }
}

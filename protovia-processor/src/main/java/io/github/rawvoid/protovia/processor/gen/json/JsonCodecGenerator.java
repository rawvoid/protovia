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
import com.palantir.javapoet.JavaFile;
import com.palantir.javapoet.MethodSpec;
import com.palantir.javapoet.ParameterizedTypeName;
import com.palantir.javapoet.TypeName;
import com.palantir.javapoet.TypeSpec;
import io.github.rawvoid.protovia.processor.model.EnumModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.Names;

import javax.lang.model.element.Modifier;

import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.GENERATED;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_CODEC;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.messageType;

/**
 * Emits a {@code XxxJsonCodec} source file from a {@link MessageModel}.
 *
 * @author Rawvoid
 */
public final class JsonCodecGenerator {

    /**
     * Generates the Java source for {@code model}'s {@code XxxJsonCodec}.
     *
     * @param model parsed message model
     * @return formatted Java source text
     */
    public String generate(MessageModel model) {
        JsonSlots slots = JsonSlots.of(model);
        TypeName msgType = messageType(model);
        ClassName codecType = ClassName.get(model.packageName, model.jsonCodecSimpleName);

        TypeSpec.Builder type = TypeSpec.classBuilder(model.jsonCodecSimpleName)
            .addAnnotation(GENERATED)
            .addModifiers(Modifier.PUBLIC, Modifier.FINAL)
            .superclass(ParameterizedTypeName.get(JSON_CODEC, msgType));

        type.addField(FieldSpec.builder(codecType, "INSTANCE")
            .addModifiers(Modifier.PUBLIC, Modifier.STATIC, Modifier.FINAL)
            .initializer("new $T()", codecType)
            .build());
        type.addMethod(MethodSpec.constructorBuilder()
            .addModifiers(Modifier.PRIVATE)
            .build());

        emitByteConstants(type, slots);

        type.addMethod(MethodSpec.methodBuilder("type")
            .addAnnotation(Override.class)
            .addModifiers(Modifier.PUBLIC)
            .returns(ParameterizedTypeName.get(ClassName.get(Class.class), msgType))
            .addStatement("return $T.class", msgType)
            .build());
        type.addMethod(MethodSpec.methodBuilder("protoFullName")
            .addAnnotation(Override.class)
            .addModifiers(Modifier.PUBLIC)
            .returns(ClassName.get(String.class))
            .addStatement("return $S", model.protoFullName())
            .build());

        JsonWriteEmitter.emit(type, model, slots, msgType);
        JsonReadEmitter.emit(type, codecType, model, slots, msgType);
        JsonHelperEmitter.emit(type, codecType, slots);

        JavaFile file = JavaFile.builder(model.packageName, type.build())
            .skipJavaLangImports(true)
            .indent("    ")
            .build();
        return compactByteConstants(file.toString());
    }

    private static void emitByteConstants(TypeSpec.Builder type, JsonSlots slots) {
        for (JsonSlots.Slot slot : slots.slots()) {
            type.addField(asciiField(slot.keyJsonConst(), slot.keyJsonLiteral()));
            if (slot.hasDistinctProtoName()) {
                type.addField(asciiField(slot.keyProtoConst(), slot.keyProtoLiteral()));
            }
            type.addField(asciiField(slot.nameJsonConst(), slot.jsonName()));
            if (slot.hasDistinctProtoName()) {
                type.addField(asciiField(slot.nameProtoConst(), slot.protoName()));
            }
        }
        for (EnumModel enumModel : slots.uniqueEnums()) {
            for (EnumModel.Constant c : enumModel.constants) {
                type.addField(asciiField(
                    Names.enumConstField(enumModel, c.name()),
                    "\"" + enumModel.protoConstantName(c) + "\""));
            }
        }
    }

    private static FieldSpec asciiField(String name, String literal) {
        return FieldSpec.builder(ArrayTypeName.of(TypeName.BYTE), name)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC, Modifier.FINAL)
            .initializer("_ascii($S)", literal)
            .build();
    }

    /**
     * JavaPoet inserts a blank line after every field. Pre-encoded ASCII byte constants are
     * denser without it.
     */
    private static String compactByteConstants(String source) {
        return source.replaceAll(
            "(private static final byte\\[\\] \\w+ = _ascii\\([^\\n]+;)\n\n(?=    private static final byte\\[\\] )",
            "$1\n");
    }
}

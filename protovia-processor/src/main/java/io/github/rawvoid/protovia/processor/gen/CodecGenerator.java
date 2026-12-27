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

import com.palantir.javapoet.*;
import io.github.rawvoid.protovia.processor.model.*;
import io.github.rawvoid.protovia.wire.WireType;

import javax.lang.model.element.Modifier;
import java.util.List;
import java.util.stream.Collectors;

import static io.github.rawvoid.protovia.processor.gen.GenTypes.GENERATED;
import static io.github.rawvoid.protovia.processor.gen.GenTypes.GENERATED_PROTO_CODEC;
import static io.github.rawvoid.protovia.processor.gen.GenTypes.INT_ARRAY;
import static io.github.rawvoid.protovia.processor.gen.GenTypes.messageType;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.cachesAdaptedWire;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.cachesMessageSize;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.cachesPackedSize;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.encodeTwoByteVarintLe;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.isTwoByteTag;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.oneofEnumConstName;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.oneofEnumExcludedConstName;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.oneofEnumNumbers;
import static io.github.rawvoid.protovia.processor.gen.WireTypes.oneofWire;
import static io.github.rawvoid.protovia.processor.gen.WireTypes.unpackedWire;

/**
 * Emits a {@code XxxProtoCodec} source file from a {@link MessageModel}.
 *
 * @author Rawvoid
 */
public final class CodecGenerator {

    public String generate(MessageModel model) {
        TypeName msgType = messageType(model);
        ClassName codecType = ClassName.get(model.packageName, model.codecSimpleName);

        TypeSpec.Builder type = TypeSpec.classBuilder(model.codecSimpleName)
            .addAnnotation(GENERATED)
            .addModifiers(Modifier.PUBLIC, Modifier.FINAL)
            .superclass(ParameterizedTypeName.get(GENERATED_PROTO_CODEC, msgType));

        type.addField(FieldSpec.builder(codecType, "INSTANCE")
            .addModifiers(Modifier.PUBLIC, Modifier.STATIC, Modifier.FINAL)
            .initializer("new $T()", codecType)
            .build());
        type.addMethod(MethodSpec.constructorBuilder()
            .addModifiers(Modifier.PRIVATE)
            .build());

        emitTags(type, model);
        emitOneofEnumExclusionConstants(type, model);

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
        if (needsSizeCache(model)) {
            type.addMethod(MethodSpec.methodBuilder("needsSizeCache")
                .addAnnotation(Override.class)
                .addModifiers(Modifier.PROTECTED)
                .returns(TypeName.BOOLEAN)
                .addStatement("return true")
                .build());
        }

        SizeEmitter.computeSizeMethods(model, msgType).forEach(type::addMethod);
        WriteEmitter.writeToMethods(model, msgType).forEach(type::addMethod);
        ReadEmitter.emit(type, codecType, model, msgType);
        HelperEmitter.helpers(model, msgType).forEach(type::addMethod);

        JavaFile file = JavaFile.builder(model.packageName, type.build())
            .skipJavaLangImports(true)
            .indent("    ")
            .build();
        return compactTagConstants(file.toString());
    }

    static boolean needsSizeCache(MessageModel model) {
        for (FieldModel field : model.fields) {
            switch (field.kind) {
                case MESSAGE -> {
                    if (cachesMessageSize(field)) {
                        return true;
                    }
                }
                case MAP -> {
                    return true;
                }
                case REPEATED -> {
                    if ((field.packed && field.packable() && cachesPackedSize(field))
                        || (field.element.kind == FieldKind.MESSAGE && cachesMessageSize(field.element))
                        || (field.element.kind == FieldKind.SCALAR && cachesAdaptedWire(field.element))) {
                        return true;
                    }
                }
                case ONEOF -> {
                    for (OneofCaseModel c : field.oneofCases) {
                        if (c.empty()) {
                            continue;
                        }
                        if ((c.payload.kind == FieldKind.MESSAGE && cachesMessageSize(c.payload))
                            || (c.payload.kind == FieldKind.SCALAR && cachesAdaptedWire(c.payload))) {
                            return true;
                        }
                    }
                }
                case SCALAR -> {
                    if (cachesAdaptedWire(field)) {
                        return true;
                    }
                }
                case ENUM -> {
                }
            }
        }
        return false;
    }

    /**
     * JavaPoet inserts a blank line after every field. TAG_* constants are
     * denser without it.
     */
    private static String compactTagConstants(String source) {
        return source.replaceAll(
            "(private static final int TAG_\\w+ = \\d+;)\n\n(?=    private static final int TAG_)",
            "$1\n");
    }

    private static void emitTags(TypeSpec.Builder type, MessageModel model) {
        for (FieldModel field : model.fields) {
            if (field.kind == FieldKind.ONEOF) {
                for (OneofCaseModel c : field.oneofCases) {
                    int tagVal = WireType.tag(c.number, oneofWire(c));
                    type.addField(tagField(c.tagConstant, tagVal));
                    if (isTwoByteTag(tagVal)) {
                        type.addField(tagField(c.tagConstant + "_LE", encodeTwoByteVarintLe(tagVal)));
                    }
                }
                continue;
            }
            String tag = Names.tagConstant(field.number);
            int unpackedTag = WireType.tag(field.number, unpackedWire(field));
            type.addField(tagField(tag, unpackedTag));
            boolean writesPacked = field.kind == FieldKind.REPEATED && field.packed && field.packable();
            if (!writesPacked && isTwoByteTag(unpackedTag)) {
                type.addField(tagField(tag + "_LE", encodeTwoByteVarintLe(unpackedTag)));
            }
            if (field.kind == FieldKind.REPEATED && field.packable()) {
                int packedTag = WireType.tag(field.number, WireType.LEN);
                type.addField(tagField(tag + "_PACKED", packedTag));
                if (writesPacked && isTwoByteTag(packedTag)) {
                    type.addField(tagField(tag + "_PACKED_LE", encodeTwoByteVarintLe(packedTag)));
                }
            }
        }
    }

    private static void emitOneofEnumExclusionConstants(TypeSpec.Builder type, MessageModel model) {
        if (model.unknown == null) {
            return;
        }
        for (FieldModel field : model.fields) {
            if (field.kind != FieldKind.ONEOF) {
                continue;
            }
            List<Integer> enumNums = oneofEnumNumbers(field);
            if (enumNums.size() < 2) {
                continue;
            }
            int first = enumNums.getFirst();
            type.addField(intArrayConst(oneofEnumConstName(first), enumNums));
            if (enumNums.size() >= 3) {
                for (int excluded : enumNums) {
                    List<Integer> others = enumNums.stream().filter(n -> n != excluded).toList();
                    type.addField(intArrayConst(oneofEnumExcludedConstName(first, excluded), others));
                }
            }
        }
    }

    private static FieldSpec intArrayConst(String name, List<Integer> values) {
        String init = values.stream().map(String::valueOf).collect(Collectors.joining(", "));
        return FieldSpec.builder(INT_ARRAY, name)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC, Modifier.FINAL)
            .initializer("{ $L }", init)
            .build();
    }

    private static FieldSpec tagField(String name, int value) {
        return FieldSpec.builder(TypeName.INT, name)
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC, Modifier.FINAL)
            .initializer("$L", value)
            .build();
    }
}

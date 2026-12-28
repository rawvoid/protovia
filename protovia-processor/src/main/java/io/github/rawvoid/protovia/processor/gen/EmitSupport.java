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

import com.palantir.javapoet.ClassName;
import com.palantir.javapoet.CodeBlock;
import com.palantir.javapoet.FieldSpec;
import com.palantir.javapoet.JavaFile;
import com.palantir.javapoet.MethodSpec;
import com.palantir.javapoet.ParameterizedTypeName;
import com.palantir.javapoet.TypeName;
import com.palantir.javapoet.TypeSpec;
import io.github.rawvoid.protovia.processor.model.AccessKind;
import io.github.rawvoid.protovia.processor.model.EnumModel;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.Instantiation;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.Names;

import javax.lang.model.element.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.GENERATED;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.PROTO_EXCEPTION;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.enumType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.messageType;

/**
 * Shared emission primitives used by both the binary wire ({@code gen.wire}) and Proto3 JSON
 * ({@code gen.json}) codec generators.
 *
 * @author Rawvoid
 */
public final class EmitSupport {

    public static final int SPLIT_THRESHOLD = 80;
    public static final int CHUNK_SIZE = 40;

    private EmitSupport() {
    }

    /**
     * Creates a {@link TypeSpec.Builder} pre-populated with the shared codec skeleton in strict
     * declaration order: {@code INSTANCE -> private ctor -> static constants -> type() ->
     * protoFullName()} (with format-specific methods appended by the caller afterwards).
     *
     * @param model          parsed message model
     * @param codecType      generated codec class name
     * @param baseCodec      runtime base class ({@code GeneratedProtoCodec} or {@code GeneratedJsonCodec})
     * @param codecInterface narrowed public type for {@code INSTANCE} ({@code ProtoCodec} or {@code JsonCodec})
     * @param emitConstants  callback adding format-specific static constant fields
     * @return pre-populated codec {@link TypeSpec.Builder}
     */
    public static TypeSpec.Builder codecClassBuilder(
        MessageModel model,
        ClassName codecType,
        ClassName baseCodec,
        ClassName codecInterface,
        Consumer<TypeSpec.Builder> emitConstants) {
        TypeName msgType = messageType(model);
        TypeSpec.Builder type = TypeSpec.classBuilder(codecType.simpleName())
            .addAnnotation(GENERATED)
            .addModifiers(Modifier.PUBLIC, Modifier.FINAL)
            .superclass(ParameterizedTypeName.get(baseCodec, msgType));

        type.addField(FieldSpec.builder(ParameterizedTypeName.get(codecInterface, msgType), "INSTANCE")
            .addModifiers(Modifier.PUBLIC, Modifier.STATIC, Modifier.FINAL)
            .initializer("new $T()", codecType)
            .build());
        type.addMethod(MethodSpec.constructorBuilder()
            .addModifiers(Modifier.PRIVATE)
            .build());

        emitConstants.accept(type);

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
        return type;
    }

    /**
     * Renders a generated codec {@link TypeSpec} to Java source and compacts consecutive static
     * constant field declarations matching {@code staticFieldPattern}.
     *
     * @param packageName        target Java package
     * @param type               generated codec type
     * @param staticFieldPattern pattern compiled via {@link #staticFieldGroupPattern(String, String)}
     * @return formatted Java source text
     */
    public static String renderCodecFile(String packageName, TypeSpec type, Pattern staticFieldPattern) {
        JavaFile file = JavaFile.builder(packageName, type)
            .skipJavaLangImports(true)
            .indent("    ")
            .build();
        return compactStaticFieldGroup(file.toString(), staticFieldPattern);
    }

    /**
     * Emits a field or setter assignment on {@code target}.
     *
     * @param b      code block builder
     * @param field  target field model
     * @param target receiver expression (e.g. {@code "msg"})
     * @param expr   right-hand side value expression
     */
    public static void assign(CodeBlock.Builder b, FieldModel field, String target, Object expr) {
        if (field.accessKind == AccessKind.FIELD) {
            b.addStatement("$L = $L", field.accessOn(target), expr);
        } else {
            b.addStatement("$L.$L($L)", target, field.setterName, expr);
        }
    }

    /**
     * Emits the final instantiation {@code return} statement for a constructor, factory, or
     * builder-based immutable message.
     *
     * @param b            code block builder
     * @param model        message model
     * @param slotResolver maps {@code (localName, isUnknown)} to the argument {@link CodeBlock}
     */
    public static void instantiate(
        CodeBlock.Builder b,
        MessageModel model,
        BiFunction<String, Boolean, CodeBlock> slotResolver) {
        TypeName msgType = messageType(model);
        switch (model.instantiation) {
            case Instantiation.Constructor(var slots) -> {
                List<CodeBlock> args = new ArrayList<>(slots.size());
                for (Instantiation.Slot slot : slots) {
                    args.add(slotResolver.apply(slot.localName(), slot.unknown()));
                }
                b.addStatement("return new $T($L)", msgType, CodeBlock.join(args, ", "));
            }
            case Instantiation.Factory(var method, var slots) -> {
                List<CodeBlock> args = new ArrayList<>(slots.size());
                for (Instantiation.Slot slot : slots) {
                    args.add(slotResolver.apply(slot.localName(), slot.unknown()));
                }
                b.addStatement("return $T.$L($L)", msgType, method, CodeBlock.join(args, ", "));
            }
            case Instantiation.Builder(var factory, var nested, var build, var bindings) -> {
                if (factory != null && !factory.isEmpty()) {
                    b.addStatement("var _builder = $T.$L()", msgType, factory);
                } else {
                    b.addStatement("var _builder = new $T.$L()", msgType, nested);
                }
                for (Instantiation.BuilderBinding binding : bindings) {
                    b.addStatement("_builder.$L($L)",
                        binding.setterName(),
                        slotResolver.apply(binding.localName(), binding.unknown()));
                }
                b.addStatement("return _builder.$L()", build);
            }
            case Instantiation.Mutable() -> throw new IllegalStateException(
                "locals path requires a constructor, factory, or builder");
        }
    }

    /**
     * Partitions {@code items} into contiguous chunks of at most {@link #CHUNK_SIZE} elements.
     *
     * @param items source list
     * @param <T>   element type
     * @return chunked sublists
     */
    public static <T> List<List<T>> chunkList(List<T> items) {
        return chunkList(items, CHUNK_SIZE);
    }

    /**
     * Partitions {@code items} into contiguous chunks of at most {@code chunkSize} elements.
     *
     * @param items     source list
     * @param chunkSize positive chunk size
     * @param <T>       element type
     * @return chunked sublists
     */
    public static <T> List<List<T>> chunkList(List<T> items, int chunkSize) {
        List<List<T>> chunks = new ArrayList<>();
        for (int i = 0; i < items.size(); i += chunkSize) {
            chunks.add(items.subList(i, Math.min(i + chunkSize, items.size())));
        }
        return chunks;
    }

    /**
     * Builds the shared private static {@code _enumNumber_<Enum>} helper mapping an enum constant
     * to its protobuf wire number (rejecting {@code @ProtoUnrecognized} sentinels).
     *
     * @param model enum model
     * @return generated {@link MethodSpec}
     */
    public static MethodSpec buildEnumNumberOf(EnumModel model) {
        CodeBlock.Builder body = CodeBlock.builder();
        body.add("return switch (value) {\n");
        body.indent();
        for (EnumModel.Constant c : model.constants) {
            body.addStatement("case $L -> $L", c.name(), c.number());
        }
        if (model.unrecognized != null) {
            body.addStatement("case $L -> throw $T.encodeError($S)",
                model.unrecognized,
                PROTO_EXCEPTION,
                model.typeName + "." + model.unrecognized + " has no wire number");
        }
        body.unindent();
        body.add("};\n");
        return MethodSpec.methodBuilder(Names.enumNumberOf(model))
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.INT)
            .addParameter(enumType(model), "value")
            .addCode(body.build())
            .build();
    }

    /**
     * Compiles a regex pattern that removes blank lines JavaPoet inserts between consecutive
     * static constant fields matching {@code fieldDeclRegex} followed by {@code nextPrefix}.
     *
     * @param fieldDeclRegex regex matching one constant field declaration line (without leading indent)
     * @param nextPrefix     regex matching the beginning of the following constant declaration
     * @return compiled {@link Pattern} for {@link #compactStaticFieldGroup(String, Pattern)}
     */
    public static Pattern staticFieldGroupPattern(String fieldDeclRegex, String nextPrefix) {
        return Pattern.compile("(" + fieldDeclRegex + ")\n\n(?=    " + nextPrefix + ")");
    }

    /**
     * Compacts consecutive static field declarations matched by {@code pattern} by removing
     * JavaPoet's intervening blank lines.
     *
     * @param source  generated Java source text
     * @param pattern compiled pattern from {@link #staticFieldGroupPattern(String, String)}
     * @return compacted source text
     */
    public static String compactStaticFieldGroup(String source, Pattern pattern) {
        return pattern.matcher(source).replaceAll("$1\n");
    }
}

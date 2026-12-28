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

import com.palantir.javapoet.ClassName;
import com.palantir.javapoet.FieldSpec;
import com.palantir.javapoet.JavaFile;
import com.palantir.javapoet.MethodSpec;
import com.palantir.javapoet.ParameterizedTypeName;
import com.palantir.javapoet.TypeName;
import com.palantir.javapoet.TypeSpec;
import io.github.rawvoid.protovia.processor.gen.EmitSupport;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.MessageModel;

import javax.lang.model.element.Modifier;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.GENERATED;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.INT_ARRAY;
import static io.github.rawvoid.protovia.processor.gen.wire.WireExprs.encodeTwoByteVarintLe;
import static io.github.rawvoid.protovia.processor.gen.wire.WireExprs.oneofEnumConstName;
import static io.github.rawvoid.protovia.processor.gen.wire.WireExprs.oneofEnumExcludedConstName;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.GENERATED_PROTO_CODEC;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.PROTO_CODEC;

/**
 * Emits a {@code XxxProtoCodec} source file from a {@link WireMessagePlan}, mirroring
 * {@link io.github.rawvoid.protovia.processor.gen.json.JsonCodecGenerator}.
 *
 * @author Rawvoid
 */
public final class WireCodecGenerator {

    private static final Pattern TAG_CONSTANTS_PATTERN = EmitSupport.staticFieldGroupPattern(
        "private static final int TAG_\\w+ = \\d+;",
        "private static final int TAG_");

    /**
     * Builds a {@link WireMessagePlan} and generates the Java source for {@code model}'s
     * {@code XxxProtoCodec}.
     *
     * @param model parsed message model
     * @return formatted Java source text
     */
    public String generate(MessageModel model) {
        return generate(WireMessagePlan.of(model));
    }

    /**
     * Generates the Java source for {@code plan}'s {@code XxxProtoCodec}.
     *
     * @param plan immutable wire codegen plan
     * @return formatted Java source text
     */
    public String generate(WireMessagePlan plan) {
        MessageModel model = plan.model();
        TypeName msgType = plan.msgType();
        ClassName codecType = plan.codecType();

        TypeSpec.Builder type = TypeSpec.classBuilder(model.protoCodecSimpleName)
            .addAnnotation(GENERATED)
            .addModifiers(Modifier.PUBLIC, Modifier.FINAL)
            .superclass(ParameterizedTypeName.get(GENERATED_PROTO_CODEC, msgType));

        type.addField(FieldSpec.builder(ParameterizedTypeName.get(PROTO_CODEC, msgType), "INSTANCE")
            .addModifiers(Modifier.PUBLIC, Modifier.STATIC, Modifier.FINAL)
            .initializer("new $T()", codecType)
            .build());
        type.addMethod(MethodSpec.constructorBuilder()
            .addModifiers(Modifier.PRIVATE)
            .build());

        emitTags(type, plan);
        emitOneofEnumExclusionConstants(type, plan);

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
        if (plan.needsSizeCache()) {
            type.addMethod(MethodSpec.methodBuilder("needsSizeCache")
                .addAnnotation(Override.class)
                .addModifiers(Modifier.PUBLIC)
                .returns(TypeName.BOOLEAN)
                .addStatement("return true")
                .build());
        }

        WireSizeEmitter.computeSizeMethods(plan).forEach(type::addMethod);
        WireWriteEmitter.writeToMethods(plan).forEach(type::addMethod);
        WireReadEmitter.emit(type, plan);
        WireHelperEmitter.helpers(plan).forEach(type::addMethod);

        JavaFile file = JavaFile.builder(model.packageName, type.build())
            .skipJavaLangImports(true)
            .indent("    ")
            .build();
        return EmitSupport.compactStaticFieldGroup(file.toString(), TAG_CONSTANTS_PATTERN);
    }

    private static void emitTags(TypeSpec.Builder type, WireMessagePlan plan) {
        for (WireMessagePlan.WireFieldPlan fp : plan.fieldPlans()) {
            if (fp.field().kind == FieldKind.ONEOF) {
                for (WireMessagePlan.WireOneofCasePlan cp : fp.oneofCasePlans()) {
                    type.addField(tagField(cp.tagConst(), cp.tag()));
                    if (cp.tagLeConst() != null) {
                        type.addField(tagField(cp.tagLeConst(), encodeTwoByteVarintLe(cp.tag())));
                    }
                }
                continue;
            }
            type.addField(tagField(fp.unpackedTagConst(), fp.unpackedTag()));
            if (fp.unpackedLeConst() != null) {
                type.addField(tagField(fp.unpackedLeConst(), encodeTwoByteVarintLe(fp.unpackedTag())));
            }
            if (fp.packedTagConst() != null) {
                type.addField(tagField(fp.packedTagConst(), fp.packedTag()));
                if (fp.packedLeConst() != null) {
                    type.addField(tagField(fp.packedLeConst(), encodeTwoByteVarintLe(fp.packedTag())));
                }
            }
        }
    }

    private static void emitOneofEnumExclusionConstants(TypeSpec.Builder type, WireMessagePlan plan) {
        if (plan.model().unknown == null) {
            return;
        }
        for (WireMessagePlan.WireFieldPlan fp : plan.fieldPlans()) {
            if (fp.field().kind != FieldKind.ONEOF) {
                continue;
            }
            List<Integer> enumNums = fp.oneofEnumNumbers();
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

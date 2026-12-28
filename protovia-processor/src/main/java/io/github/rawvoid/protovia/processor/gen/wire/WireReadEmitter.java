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

import com.palantir.javapoet.CodeBlock;
import com.palantir.javapoet.MethodSpec;
import com.palantir.javapoet.TypeName;
import com.palantir.javapoet.TypeSpec;
import io.github.rawvoid.protovia.processor.gen.EmitSupport;
import io.github.rawvoid.protovia.processor.gen.ReadMode;
import io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan.WireFieldPlan;
import io.github.rawvoid.protovia.processor.model.FieldModel;

import javax.lang.model.element.Modifier;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.arrayBuilderType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.toArray;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.PROTO_READER;

/**
 * Emits {@code readFrom} / {@code mergeFrom} and delegates to POJO or immutable wire read emitters.
 *
 * @author Rawvoid
 */
final class WireReadEmitter {

    private WireReadEmitter() {
    }

    static void emit(TypeSpec.Builder type, WireMessagePlan plan) {
        TypeName msgType = plan.msgType();
        MethodSpec.Builder readFrom = MethodSpec.methodBuilder("readFrom")
            .addAnnotation(Override.class)
            .addModifiers(Modifier.PUBLIC)
            .returns(msgType)
            .addParameter(PROTO_READER, "reader");
        if (plan.model().instantiation.usesLocals()) {
            readFrom.addStatement("return mergeFrom(reader, null)");
        } else {
            readFrom.addStatement("return mergeFrom(reader, new $T())", msgType);
        }
        type.addMethod(readFrom.build());

        if (plan.model().instantiation.usesLocals()) {
            WireImmutableReadEmitter.emit(type, plan);
        } else {
            WirePojoReadEmitter.emit(type, plan);
        }
    }

    static MethodSpec mergeFromSpec(TypeName msgType, CodeBlock body) {
        return MethodSpec.methodBuilder("mergeFrom")
            .addAnnotation(Override.class)
            .addModifiers(Modifier.PUBLIC)
            .returns(msgType)
            .addParameter(PROTO_READER, "reader")
            .addParameter(msgType, "existing")
            .addCode(body)
            .build();
    }

    static void initArrayBuilders(CodeBlock.Builder b, WireMessagePlan plan) {
        for (WireFieldPlan fp : plan.arrayFields()) {
            FieldModel field = fp.field();
            b.addStatement("$T $L = null", arrayBuilderType(field), ReadMode.arrayBuilderVar(field));
        }
    }

    static void finalizeArrayBuilders(
        CodeBlock.Builder b, WireMessagePlan plan, ReadMode mode, String assignTarget) {
        for (WireFieldPlan fp : plan.arrayFields()) {
            FieldModel field = fp.field();
            String builderVar = mode.arrayBuilderRef(field);
            b.beginControlFlow("if ($L != null)", builderVar);
            if (assignTarget == null) {
                b.addStatement("$L = $L", mode.localRef(field), toArray(field, builderVar));
            } else {
                EmitSupport.assign(b, field, assignTarget, toArray(field, builderVar));
            }
            b.endControlFlow();
        }
    }
}

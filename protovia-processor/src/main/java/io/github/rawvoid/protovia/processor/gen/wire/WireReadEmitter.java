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
import io.github.rawvoid.protovia.processor.model.AccessKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;

import javax.lang.model.element.Modifier;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.arrayBuilderType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.toArray;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.PROTO_READER;

/**
 * Emits {@code readFrom} / {@code mergeFrom}, hosts wire-specific read-mode addressing helpers,
 * and delegates to POJO or immutable wire read emitters.
 *
 * @author Rawvoid
 */
final class WireReadEmitter {

    private WireReadEmitter() {
    }

    static void emit(TypeSpec.Builder type, WireMessagePlan plan) {
        TypeName msgType = plan.msgType();
        if (!plan.speculativeImmutable()) {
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
        }

        if (plan.model().instantiation.usesLocals()) {
            WireImmutableReadEmitter.emit(type, plan);
        } else {
            WirePojoReadEmitter.emit(type, plan);
        }
    }

    static MethodSpec readFromSpec(TypeName msgType, CodeBlock body) {
        return MethodSpec.methodBuilder("readFrom")
            .addAnnotation(Override.class)
            .addModifiers(Modifier.PUBLIC)
            .returns(msgType)
            .addParameter(PROTO_READER, "reader")
            .addCode(body)
            .build();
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

    static boolean usesColCache(ReadMode mode) {
        return mode == ReadMode.POJO;
    }

    static String collectionCacheVar(FieldModel field) {
        return "_col_" + field.number;
    }

    static String arrayBuilderVar(FieldModel field) {
        return "_builder_" + field.number;
    }

    static String arrayBuilderRef(ReadMode mode, FieldModel field) {
        String var = arrayBuilderVar(field);
        return switch (mode) {
            case POJO, LOCALS -> var;
            case POJO_SPLIT -> "_arr." + var;
            case LOCALS_SPLIT -> "_s." + var;
        };
    }

    static String repeatedVar(ReadMode mode, FieldModel field) {
        if (field.array) {
            return arrayBuilderRef(mode, field);
        }
        return switch (mode) {
            case POJO -> collectionCacheVar(field);
            case POJO_SPLIT -> field.accessKind == AccessKind.FIELD ? field.accessOn("msg") : field.localName;
            case LOCALS -> field.localName;
            case LOCALS_SPLIT -> "_s." + field.localName;
        };
    }

    static String mapVar(ReadMode mode, FieldModel field) {
        return switch (mode) {
            case POJO -> collectionCacheVar(field);
            case POJO_SPLIT -> field.accessKind == AccessKind.FIELD ? field.accessOn("msg") : field.localName;
            case LOCALS -> field.localName;
            case LOCALS_SPLIT -> "_s." + field.localName;
        };
    }

    static void initArrayBuilders(CodeBlock.Builder b, WireMessagePlan plan) {
        for (WireFieldPlan fp : plan.arrayFields()) {
            FieldModel field = fp.field();
            b.addStatement("$T $L = null", arrayBuilderType(field), arrayBuilderVar(field));
        }
    }

    static void finalizeArrayBuilders(
        CodeBlock.Builder b, WireMessagePlan plan, ReadMode mode, String assignTarget) {
        for (WireFieldPlan fp : plan.arrayFields()) {
            FieldModel field = fp.field();
            String builderVar = arrayBuilderRef(mode, field);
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

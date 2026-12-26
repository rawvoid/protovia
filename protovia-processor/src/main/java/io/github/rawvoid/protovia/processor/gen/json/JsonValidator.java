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

import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.Names;
import io.github.rawvoid.protovia.processor.model.OneofCaseModel;
import io.github.rawvoid.protovia.processor.model.ProtoIdent;

import javax.annotation.processing.Messager;
import javax.lang.model.element.Element;
import javax.lang.model.element.TypeElement;
import javax.lang.model.util.Elements;
import javax.tools.Diagnostic;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Validates JSON-specific invariants on a parsed {@link MessageModel} prior to generating
 * {@code XxxJsonCodec}:
 * <ul>
 *   <li>No collisions among lowerCamelCase JSON names and preserved proto field-name aliases
 *       across regular fields and oneof cases (excluding oneof group names).</li>
 *   <li>Every referenced nested {@code @ProtoMessage} (excluding self-recursion and well-known
 *       types) either is being processed in the same compilation or already has a generated
 *       {@code XxxJsonCodec} on the classpath.</li>
 * </ul>
 *
 * @author Rawvoid
 */
public final class JsonValidator {

    private JsonValidator() {
    }

    /**
     * Validates {@code model} for JSON codec generation, reporting any errors to {@code messager}.
     *
     * @param model             parsed message model
     * @param elements          processing element utilities
     * @param messager          diagnostic sink
     * @param annotatedMessages qualified names of {@code @ProtoMessage} types in the current compilation
     * @return {@code true} if no errors were emitted
     */
    public static boolean validate(
        MessageModel model,
        Elements elements,
        Messager messager,
        Set<String> annotatedMessages) {
        boolean ok = checkNameCollisions(model, messager);
        ok &= checkNestedJsonCodecs(model, elements, messager, annotatedMessages);
        return ok;
    }

    private static boolean checkNameCollisions(MessageModel model, Messager messager) {
        Map<String, String> claimed = new LinkedHashMap<>();
        boolean ok = true;
        for (FieldModel field : model.fields) {
            Element origin = originOf(field, model);
            if (field.kind == FieldKind.ONEOF) {
                for (OneofCaseModel c : field.oneofCases) {
                    String protoName = c.exportName();
                    String owner = "oneof case '" + protoName + "'";
                    ok &= claimFieldNames(claimed, protoName, owner, origin, messager);
                }
            } else {
                String protoName = field.exportName();
                String owner = "field '" + field.name + "'";
                ok &= claimFieldNames(claimed, protoName, owner, origin, messager);
            }
        }
        return ok;
    }

    private static boolean claimFieldNames(
        Map<String, String> claimed,
        String protoName,
        String owner,
        Element origin,
        Messager messager) {
        String jsonName = ProtoIdent.toJsonName(protoName);
        boolean ok = claimKey(claimed, jsonName, protoName, owner, origin, messager);
        if (!protoName.equals(jsonName)) {
            ok &= claimKey(claimed, protoName, protoName, owner, origin, messager);
        }
        return ok;
    }

    private static boolean claimKey(
        Map<String, String> claimed,
        String key,
        String protoName,
        String owner,
        Element origin,
        Messager messager) {
        String existing = claimed.putIfAbsent(key, owner);
        if (existing != null) {
            messager.printMessage(
                Diagnostic.Kind.ERROR,
                "JSON field name '" + key + "' for " + owner
                    + " (proto name '" + protoName + "') collides with " + existing,
                origin);
            return false;
        }
        return true;
    }

    private static boolean checkNestedJsonCodecs(
        MessageModel model,
        Elements elements,
        Messager messager,
        Set<String> annotatedMessages) {
        Set<String> checkedDeps = new HashSet<>();
        boolean ok = true;
        for (FieldModel field : model.fields) {
            switch (field.kind) {
                case MESSAGE -> ok &= checkNested(
                    field.messageType, field, model, elements, messager, annotatedMessages, checkedDeps);
                case REPEATED -> {
                    if (field.element != null) {
                        ok &= checkNested(
                            field.element.messageType, field, model, elements, messager, annotatedMessages, checkedDeps);
                    }
                }
                case MAP -> {
                    if (field.mapValue != null) {
                        ok &= checkNested(
                            field.mapValue.messageType, field, model, elements, messager, annotatedMessages, checkedDeps);
                    }
                }
                case ONEOF -> {
                    for (OneofCaseModel c : field.oneofCases) {
                        if (!c.empty()) {
                            ok &= checkNested(
                                c.payload.messageType, field, model, elements, messager, annotatedMessages, checkedDeps);
                        }
                    }
                }
                case SCALAR, ENUM -> {
                }
            }
        }
        return ok;
    }

    private static boolean checkNested(
        TypeElement depType,
        FieldModel field,
        MessageModel model,
        Elements elements,
        Messager messager,
        Set<String> annotatedMessages,
        Set<String> checkedDeps) {
        if (depType == null || depType.getQualifiedName().contentEquals(model.type.getQualifiedName())) {
            return true;
        }
        String depFqcn = depType.getQualifiedName().toString();
        if (!checkedDeps.add(depFqcn)) {
            return true;
        }
        if (annotatedMessages.contains(depFqcn)
            || elements.getTypeElement(Names.jsonCodecFqcn(elements, depType)) != null) {
            return true;
        }
        messager.printMessage(
            Diagnostic.Kind.ERROR,
            "nested @ProtoMessage " + depFqcn + " has no generated "
                + Names.jsonCodecSimpleName(elements, depType)
                + " on the classpath; compile its module with protovia-json enabled"
                + " or disable JSON generation with -Aprotovia.json=false",
            originOf(field, model));
        return false;
    }

    private static Element originOf(FieldModel field, MessageModel model) {
        return field.origin != null ? field.origin : model.type;
    }
}

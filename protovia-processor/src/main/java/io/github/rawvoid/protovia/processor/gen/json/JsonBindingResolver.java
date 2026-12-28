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

import io.github.rawvoid.protovia.processor.gen.json.JsonAdapterResolver.AdapterAttr;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.ModelElements;
import io.github.rawvoid.protovia.processor.model.Names;
import io.github.rawvoid.protovia.processor.model.OneofCaseModel;
import io.github.rawvoid.protovia.processor.model.ProtoIdent;

import javax.annotation.processing.Messager;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import javax.tools.Diagnostic;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Resolves and validates JSON-specific bindings on a parsed {@link MessageModel} prior to
 * generating {@code XxxJsonCodec}:
 * <ul>
 *   <li>Delegates {@code @JsonUseAdapters} discovery and adapter validation to
 *       {@link JsonAdapterResolver}.</li>
 *   <li>Delegates {@code @JsonField} placement validation across classes, records, and interfaces
 *       to {@link JsonFieldPlacementValidator}.</li>
 *   <li>Resolves per-field {@code @JsonField} custom names and explicit / default
 *       {@code JsonAdapter} and {@code JsonStringAdapter} bindings.</li>
 *   <li>Validates custom JSON field names and checks for collisions across effective JSON names
 *       and preserved proto field names.</li>
 *   <li>Verifies every non-adapted nested {@code @ProtoMessage} dependency either is part of the
 *       current compilation or already has a generated {@code XxxJsonCodec} on the classpath.</li>
 * </ul>
 *
 * @author Rawvoid
 */
public final class JsonBindingResolver {

    static final String JSON_ADAPTER = "io.github.rawvoid.protovia.json.JsonAdapter";
    static final String JSON_ADAPTER_UNSET = "io.github.rawvoid.protovia.json.JsonAdapter.Unset";
    static final String JSON_STRING_ADAPTER = "io.github.rawvoid.protovia.json.JsonStringAdapter";
    static final String JSON_STRING_ADAPTER_UNSET = "io.github.rawvoid.protovia.json.JsonStringAdapter.Unset";
    static final String JSON_FIELD_ANN = "io.github.rawvoid.protovia.json.annotation.JsonField";
    static final String JSON_USE_ADAPTERS_ANN = "io.github.rawvoid.protovia.json.annotation.JsonUseAdapters";

    private JsonBindingResolver() {
    }

    /**
     * Resolves and validates all JSON bindings for {@code model}, reporting any diagnostic
     * errors to {@code messager}.
     *
     * @param model             parsed message model
     * @param types             processing type utilities
     * @param elements          processing element utilities
     * @param messager          diagnostic sink
     * @param annotatedMessages qualified names of {@code @ProtoMessage} types in the current compilation
     * @return immutable {@link JsonMessagePlan}, or {@code null} if any error was reported
     */
    public static JsonMessagePlan resolve(
        MessageModel model,
        Types types,
        Elements elements,
        Messager messager,
        Set<String> annotatedMessages) {
        return new Resolver(model, types, elements, messager, annotatedMessages).run();
    }

    static AnnotationValue explicitAnnotationMember(AnnotationMirror mirror, String name) {
        if (mirror == null) {
            return null;
        }
        for (Map.Entry<? extends ExecutableElement, ? extends AnnotationValue> entry
            : mirror.getElementValues().entrySet()) {
            if (entry.getKey().getSimpleName().contentEquals(name)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static final class Resolver {

        private final MessageModel model;
        private final Types types;
        private final Elements elements;
        private final Messager messager;
        private final Set<String> annotatedMessages;
        private final JsonAdapterResolver adapters;

        private final Map<Integer, String> customJsonNames = new HashMap<>();
        private final Map<Integer, JsonAdapterRef> fieldAdapters = new HashMap<>();
        private final Map<Integer, JsonAdapterRef> elementAdapters = new HashMap<>();
        private final Map<Integer, JsonAdapterRef> mapKeyAdapters = new HashMap<>();
        private final Map<Integer, JsonAdapterRef> mapValueAdapters = new HashMap<>();
        private final Map<Integer, JsonAdapterRef> oneofCaseAdapters = new HashMap<>();
        private final Set<Integer> failedExplicitValueAdapters = new HashSet<>();

        private boolean failed;

        Resolver(
            MessageModel model,
            Types types,
            Elements elements,
            Messager messager,
            Set<String> annotatedMessages) {
            this.model = model;
            this.types = types;
            this.elements = elements;
            this.messager = messager;
            this.annotatedMessages = annotatedMessages;
            this.adapters = new JsonAdapterResolver(types, elements, this::error);
        }

        JsonMessagePlan run() {
            List<TypeElement> ancestors = ModelElements.classAncestorsFarToNear(types, model.type);

            // Step A: Discover & validate @JsonUseAdapters far-to-near.
            adapters.discoverScopes(model.type, ancestors);

            // Step B: Scan & validate @JsonField placement.
            new JsonFieldPlacementValidator(types, elements, this::error).validate(model, ancestors);

            // Step C: Resolve per-field @JsonField & default adapters (including custom name validation).
            resolveFieldBindings();

            // Step D: Validate effective JSON name & proto name collisions.
            checkNameCollisions();

            // Step E: Verify upstream XxxJsonCodec presence for non-adapted nested @ProtoMessage deps.
            checkNestedJsonCodecs();

            if (failed) {
                return null;
            }
            return JsonMessagePlan.of(
                model,
                customJsonNames,
                fieldAdapters,
                elementAdapters,
                mapKeyAdapters,
                mapValueAdapters,
                oneofCaseAdapters);
        }

        // ---- Step C: Per-field @JsonField & default adapter resolution ----

        private void resolveFieldBindings() {
            for (FieldModel field : model.fields) {
                if (field.kind == FieldKind.ONEOF) {
                    resolveOneofField(field);
                } else {
                    resolveRegularField(field);
                }
            }
        }

        private void resolveOneofField(FieldModel field) {
            for (OneofCaseModel c : field.oneofCases) {
                if (c.empty() || c.payload == null || c.payload.primitive) {
                    continue;
                }
                JsonAdapterRef resolved = adapters.resolveDefault(c.payload.javaType);
                if (resolved != null) {
                    oneofCaseAdapters.put(c.number, resolved);
                }
            }
        }

        private void resolveRegularField(FieldModel field) {
            Element origin = originOf(field);
            AnnotationMirror jsonField = findJsonField(field);
            if (jsonField != null) {
                resolveCustomName(jsonField, field, origin);
            }
            switch (field.kind) {
                case MAP -> resolveMapField(field, jsonField, origin);
                case REPEATED -> resolveRepeatedField(field, jsonField, origin);
                case SCALAR, ENUM, MESSAGE -> resolveSingularField(field, jsonField, origin);
                case ONEOF -> {
                }
            }
        }

        private void resolveCustomName(AnnotationMirror jsonField, FieldModel field, Element origin) {
            AnnotationValue nameVal = explicitAnnotationMember(jsonField, "name");
            if (nameVal == null) {
                return;
            }
            if (!(nameVal.getValue() instanceof String name)) {
                error(origin, "@JsonField.name for field '" + field.name + "' must be a String");
                return;
            }
            if (!name.isEmpty() && validateCustomJsonName(name, field, origin)) {
                customJsonNames.put(field.number, name);
            }
        }

        private boolean validateCustomJsonName(String name, FieldModel field, Element origin) {
            if (name.isBlank()) {
                error(origin, "@JsonField.name for field '" + field.name + "' cannot be blank");
                return false;
            }
            if (name.equals("@type")) {
                error(origin, "@JsonField.name for field '" + field.name + "' cannot be reserved name '@type'");
                return false;
            }
            int len = name.length();
            for (int i = 0; i < len; i++) {
                char c = name.charAt(i);
                if (c < 0x20) {
                    error(origin, "@JsonField.name for field '" + field.name
                        + "' cannot contain control characters");
                    return false;
                }
                if (Character.isSurrogate(c)) {
                    if (Character.isHighSurrogate(c)
                        && i + 1 < len
                        && Character.isLowSurrogate(name.charAt(i + 1))) {
                        i++;
                    } else {
                        error(origin, "@JsonField.name for field '" + field.name
                            + "' contains an unpaired UTF-16 surrogate");
                        return false;
                    }
                }
            }
            return true;
        }

        private void resolveMapField(FieldModel field, AnnotationMirror jsonField, Element origin) {
            if (jsonField != null && adapters.isExplicitNonUnset(jsonField, "adapter", JSON_ADAPTER_UNSET)) {
                error(origin, "map field '" + field.name
                    + "' cannot use @JsonField.adapter; use keyAdapter / valueAdapter");
            }
            if (field.mapKey != null) {
                TypeMirror keyType = field.mapKey.javaType;
                AdapterAttr keyAttr = jsonField == null
                    ? AdapterAttr.UNSET
                    : adapters.parseAdapterAttr(jsonField, origin, "keyAdapter", JSON_STRING_ADAPTER_UNSET);
                switch (keyAttr) {
                    case AdapterAttr.Explicit(TypeElement adapterType) -> {
                        JsonAdapterRef ref = adapters.validate(adapterType, origin);
                        if (ref != null) {
                            if (!ref.stringAdapter()) {
                                error(origin, "JSON map key adapter " + adapterType.getSimpleName()
                                    + " must implement JsonStringAdapter");
                            } else if (!types.isSameType(ref.targetType(), keyType)) {
                                error(origin, "JSON map key adapter " + adapterType.getSimpleName()
                                    + " handles " + ModelElements.simpleTypeName(types, ref.targetType())
                                    + ", not " + ModelElements.simpleTypeName(types, keyType));
                            } else {
                                mapKeyAdapters.put(field.number, ref);
                            }
                        }
                    }
                    case AdapterAttr.Invalid() -> {
                        // Error already reported; do not fall through to default adapter lookup.
                    }
                    case AdapterAttr.Unset() -> {
                        JsonAdapterRef resolved = adapters.resolveDefault(keyType);
                        if (resolved != null) {
                            if (!resolved.stringAdapter()) {
                                error(origin, "JSON adapter " + resolved.adapterType().getSimpleName()
                                    + " for map key of field '" + field.name
                                    + "' must implement JsonStringAdapter");
                            } else {
                                mapKeyAdapters.put(field.number, resolved);
                            }
                        }
                    }
                }
            }
            if (field.mapValue != null) {
                TypeMirror valueType = field.mapValue.javaType;
                AdapterAttr valueAttr = jsonField == null
                    ? AdapterAttr.UNSET
                    : adapters.parseAdapterAttr(jsonField, origin, "valueAdapter", JSON_ADAPTER_UNSET);
                bindValueAdapter(valueAttr, valueType, field.number, origin, mapValueAdapters);
            }
        }

        private void resolveRepeatedField(FieldModel field, AnnotationMirror jsonField, Element origin) {
            rejectMapAdapterAttrs(jsonField, origin);
            if (field.element == null) {
                return;
            }
            if (field.element.primitive) {
                if (jsonField != null && adapters.isExplicitNonUnset(jsonField, "adapter", JSON_ADAPTER_UNSET)) {
                    error(origin, "JsonAdapter cannot be applied to primitive field '" + field.name + "'");
                }
                return;
            }
            AdapterAttr attr = jsonField == null
                ? AdapterAttr.UNSET
                : adapters.parseAdapterAttr(jsonField, origin, "adapter", JSON_ADAPTER_UNSET);
            bindValueAdapter(attr, field.element.javaType, field.number, origin, elementAdapters);
        }

        private void resolveSingularField(FieldModel field, AnnotationMirror jsonField, Element origin) {
            rejectMapAdapterAttrs(jsonField, origin);
            TypeMirror target = unwrappedTargetType(field);
            if (target.getKind().isPrimitive()) {
                if (jsonField != null && adapters.isExplicitNonUnset(jsonField, "adapter", JSON_ADAPTER_UNSET)) {
                    error(origin, "JsonAdapter cannot be applied to primitive field '" + field.name + "'");
                }
                return;
            }
            AdapterAttr attr = jsonField == null
                ? AdapterAttr.UNSET
                : adapters.parseAdapterAttr(jsonField, origin, "adapter", JSON_ADAPTER_UNSET);
            bindValueAdapter(attr, target, field.number, origin, fieldAdapters);
        }

        private void rejectMapAdapterAttrs(AnnotationMirror jsonField, Element origin) {
            if (jsonField != null
                && (adapters.isExplicitNonUnset(jsonField, "keyAdapter", JSON_STRING_ADAPTER_UNSET)
                    || adapters.isExplicitNonUnset(jsonField, "valueAdapter", JSON_ADAPTER_UNSET))) {
                error(origin, "@JsonField.keyAdapter / valueAdapter can only be used on Map fields");
            }
        }

        private void bindValueAdapter(
            AdapterAttr attr,
            TypeMirror targetType,
            int fieldNumber,
            Element origin,
            Map<Integer, JsonAdapterRef> targetMap) {
            switch (attr) {
                case AdapterAttr.Explicit(TypeElement adapterType) -> {
                    JsonAdapterRef ref = adapters.validate(adapterType, origin);
                    if (ref == null) {
                        failedExplicitValueAdapters.add(fieldNumber);
                    } else if (!types.isSameType(ref.targetType(), targetType)) {
                        failedExplicitValueAdapters.add(fieldNumber);
                        error(origin, "JSON adapter " + adapterType.getSimpleName()
                            + " handles " + ModelElements.simpleTypeName(types, ref.targetType())
                            + ", not " + ModelElements.simpleTypeName(types, targetType));
                    } else {
                        targetMap.put(fieldNumber, ref);
                    }
                }
                case AdapterAttr.Invalid() -> {
                    // Error already reported; do not fall through to default adapter lookup.
                    failedExplicitValueAdapters.add(fieldNumber);
                }
                case AdapterAttr.Unset() -> {
                    JsonAdapterRef resolved = adapters.resolveDefault(targetType);
                    if (resolved != null) {
                        targetMap.put(fieldNumber, resolved);
                    }
                }
            }
        }

        private TypeMirror unwrappedTargetType(FieldModel field) {
            if (field.javaOptional
                && field.javaType instanceof DeclaredType declared
                && !declared.getTypeArguments().isEmpty()) {
                return declared.getTypeArguments().getFirst();
            }
            return field.javaType;
        }

        private AnnotationMirror findJsonField(FieldModel field) {
            Element origin = field.origin;
            if (origin == null) {
                return null;
            }
            AnnotationMirror mirror = ModelElements.findAnnotation(origin, JSON_FIELD_ANN);
            if (mirror == null && origin.getKind() == ElementKind.RECORD_COMPONENT) {
                ExecutableElement accessor = ((RecordComponentElement) origin).getAccessor();
                if (accessor != null) {
                    mirror = ModelElements.findAnnotation(accessor, JSON_FIELD_ANN);
                }
            }
            return mirror;
        }

        // ---- Step D: Name collision checks ----

        private void checkNameCollisions() {
            Map<String, String> claimed = new LinkedHashMap<>();
            for (FieldModel field : model.fields) {
                Element origin = originOf(field);
                if (field.kind == FieldKind.ONEOF) {
                    for (OneofCaseModel c : field.oneofCases) {
                        String protoName = c.exportName();
                        String effectiveJsonName = ProtoIdent.toJsonName(protoName);
                        String owner = "oneof case '" + protoName + "'";
                        claimFieldNames(claimed, effectiveJsonName, protoName, owner, origin);
                    }
                } else {
                    String protoName = field.exportName();
                    String custom = customJsonNames.get(field.number);
                    String effectiveJsonName = (custom != null && !custom.isEmpty())
                        ? custom
                        : ProtoIdent.toJsonName(protoName);
                    String owner = "field '" + field.name + "'";
                    claimFieldNames(claimed, effectiveJsonName, protoName, owner, origin);
                }
            }
        }

        private void claimFieldNames(
            Map<String, String> claimed,
            String effectiveJsonName,
            String protoName,
            String owner,
            Element origin) {
            claimKey(claimed, effectiveJsonName, protoName, owner, origin);
            if (!protoName.equals(effectiveJsonName)) {
                claimKey(claimed, protoName, protoName, owner, origin);
            }
        }

        private void claimKey(
            Map<String, String> claimed,
            String key,
            String protoName,
            String owner,
            Element origin) {
            String existing = claimed.putIfAbsent(key, owner);
            if (existing != null) {
                error(origin, "JSON field name '" + key + "' for " + owner
                    + " (proto name '" + protoName + "') collides with " + existing);
            }
        }

        // ---- Step E: Upstream missing XxxJsonCodec checks ----

        private void checkNestedJsonCodecs() {
            Set<String> checkedDeps = new HashSet<>();
            for (FieldModel field : model.fields) {
                switch (field.kind) {
                    case MESSAGE -> {
                        if (!fieldAdapters.containsKey(field.number)
                            && !failedExplicitValueAdapters.contains(field.number)) {
                            checkNested(field.messageType, field, checkedDeps);
                        }
                    }
                    case REPEATED -> {
                        if (field.element != null
                            && !elementAdapters.containsKey(field.number)
                            && !failedExplicitValueAdapters.contains(field.number)) {
                            checkNested(field.element.messageType, field, checkedDeps);
                        }
                    }
                    case MAP -> {
                        if (field.mapValue != null
                            && !mapValueAdapters.containsKey(field.number)
                            && !failedExplicitValueAdapters.contains(field.number)) {
                            checkNested(field.mapValue.messageType, field, checkedDeps);
                        }
                    }
                    case ONEOF -> {
                        for (OneofCaseModel c : field.oneofCases) {
                            if (!c.empty() && !oneofCaseAdapters.containsKey(c.number)) {
                                checkNested(c.payload.messageType, field, checkedDeps);
                            }
                        }
                    }
                    case SCALAR, ENUM -> {
                    }
                }
            }
        }

        private void checkNested(TypeElement depType, FieldModel field, Set<String> checkedDeps) {
            if (depType == null || depType.getQualifiedName().contentEquals(model.type.getQualifiedName())) {
                return;
            }
            String depFqcn = depType.getQualifiedName().toString();
            if (!checkedDeps.add(depFqcn)) {
                return;
            }
            if (annotatedMessages.contains(depFqcn)
                || elements.getTypeElement(Names.jsonCodecFqcn(elements, depType)) != null) {
                return;
            }
            error(originOf(field),
                "nested @ProtoMessage " + depFqcn + " has no generated "
                    + Names.jsonCodecSimpleName(elements, depType)
                    + " on the classpath; compile its module with protovia-json enabled"
                    + " or disable JSON generation with -Aprotovia.json=false");
        }

        // ---- Shared helpers ----

        private Element originOf(FieldModel field) {
            return field.origin != null ? field.origin : model.type;
        }

        private void error(Element origin, String message) {
            failed = true;
            messager.printMessage(Diagnostic.Kind.ERROR, message, origin);
        }
    }
}

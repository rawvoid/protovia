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
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import javax.tools.Diagnostic;
import java.lang.annotation.ElementType;
import java.lang.annotation.Target;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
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
 *   <li>Discovers and validates {@code @JsonUseAdapters} across package, mixin superclasses,
 *       and leaf message scopes (near overrides far).</li>
 *   <li>Validates {@code @JsonField} placement on records, POJOs, mixin superclasses, and
 *       implemented interfaces.</li>
 *   <li>Resolves per-field {@code @JsonField} custom names and explicit / discovered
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

    private sealed interface AdapterAttr {
        Unset UNSET = new Unset();
        Invalid INVALID = new Invalid();

        record Unset() implements AdapterAttr {
        }

        record Invalid() implements AdapterAttr {
        }

        record Explicit(TypeElement type) implements AdapterAttr {
        }
    }

    private static final class Resolver {

        private final MessageModel model;
        private final Types types;
        private final Elements elements;
        private final Messager messager;
        private final Set<String> annotatedMessages;

        private final TypeElement jsonAdapterType;
        private final TypeElement jsonStringAdapterType;
        private final TypeMirror collectionErasure;
        private final TypeMirror mapErasure;
        private final TypeMirror optionalErasure;
        private final TypeMirror voidType;

        private final List<JsonAdapterRef> discoveredAdapters = new ArrayList<>();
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
            this.jsonAdapterType = elements.getTypeElement(JSON_ADAPTER);
            this.jsonStringAdapterType = elements.getTypeElement(JSON_STRING_ADAPTER);
            this.collectionErasure = types.erasure(elements.getTypeElement("java.util.Collection").asType());
            this.mapErasure = types.erasure(elements.getTypeElement("java.util.Map").asType());
            this.optionalErasure = types.erasure(elements.getTypeElement("java.util.Optional").asType());
            this.voidType = elements.getTypeElement("java.lang.Void").asType();
        }

        JsonMessagePlan run() {
            List<TypeElement> ancestors = classAncestorsFarToNear(model.type);

            // Step A: Discover & validate @JsonUseAdapters far-to-near.
            discoverAdapters(ancestors);

            // Step B: Scan & validate @JsonField placement.
            validateJsonFieldPlacement(ancestors);

            // Step C: Resolve per-field @JsonField & @JsonUseAdapters (including custom name validation).
            resolveFieldBindings();

            // Step D: Validate effective JSON name & proto name collisions.
            checkNameCollisions();

            // Step E: Verify upstream XxxJsonCodec presence for non-adapted nested @ProtoMessage deps.
            checkNestedJsonCodecs();

            if (failed) {
                return null;
            }
            JsonSlots slots = JsonSlots.of(
                model,
                customJsonNames,
                fieldAdapters.keySet(),
                elementAdapters.keySet(),
                mapKeyAdapters.keySet(),
                mapValueAdapters.keySet(),
                oneofCaseAdapters.keySet());
            return new JsonMessagePlan(
                model,
                slots,
                fieldAdapters,
                elementAdapters,
                mapKeyAdapters,
                mapValueAdapters,
                oneofCaseAdapters);
        }

        // ---- Step A: @JsonUseAdapters discovery & adapter validation ----

        private void discoverAdapters(List<TypeElement> ancestors) {
            PackageElement pkg = elements.getPackageOf(model.type);
            if (pkg != null) {
                collectScopeAdapters(pkg);
            }
            for (TypeElement ancestor : ancestors) {
                collectScopeAdapters(ancestor);
            }
            collectScopeAdapters(model.type);
        }

        private void collectScopeAdapters(Element scope) {
            AnnotationMirror mirror = findAnnotation(scope, JSON_USE_ADAPTERS_ANN);
            if (mirror == null) {
                return;
            }
            AnnotationValue value = explicitAnnotationMember(mirror, "value");
            if (value == null || !(value.getValue() instanceof List<?> items)) {
                error(scope, "@JsonUseAdapters value cannot be resolved");
                return;
            }
            List<JsonAdapterRef> fromThis = new ArrayList<>();
            for (Object item : items) {
                Object raw = item instanceof AnnotationValue av ? av.getValue() : item;
                if (!(raw instanceof TypeMirror tm)) {
                    error(scope, "JSON adapter " + raw + " cannot be resolved");
                    continue;
                }
                if (tm.getKind() == TypeKind.ERROR) {
                    error(scope, "JSON adapter " + tm + " cannot be resolved");
                    continue;
                }
                TypeElement adapterEl = asTypeElement(tm);
                if (adapterEl == null) {
                    error(scope, "JSON adapter " + tm + " must be a concrete class implementing JsonAdapter");
                    continue;
                }
                JsonAdapterRef resolved = validateAdapter(adapterEl, scope);
                if (resolved == null) {
                    continue;
                }
                boolean duplicate = false;
                for (JsonAdapterRef existing : fromThis) {
                    if (types.isSameType(existing.targetType(), resolved.targetType())) {
                        error(scope, "duplicate JSON adapter for " + simpleTypeName(resolved.targetType()));
                        duplicate = true;
                        break;
                    }
                }
                if (!duplicate) {
                    fromThis.add(resolved);
                }
            }
            for (JsonAdapterRef next : fromThis) {
                discoveredAdapters.removeIf(existing -> types.isSameType(existing.targetType(), next.targetType()));
                discoveredAdapters.add(next);
            }
        }

        private JsonAdapterRef findDiscovered(TypeMirror targetType) {
            for (JsonAdapterRef ref : discoveredAdapters) {
                if (types.isSameType(ref.targetType(), targetType)) {
                    return ref;
                }
            }
            return null;
        }

        private JsonAdapterRef validateAdapter(TypeElement adapter, Element origin) {
            String simpleName = adapter.getSimpleName().toString();
            String qn = adapter.getQualifiedName().toString();
            if (qn.equals(JSON_ADAPTER)
                || qn.equals(JSON_STRING_ADAPTER)
                || qn.equals(JSON_ADAPTER_UNSET)
                || qn.equals(JSON_STRING_ADAPTER_UNSET)) {
                error(origin, "JSON adapter must be a concrete class implementing JsonAdapter, not " + simpleName);
                return null;
            }
            if (adapter.getKind() != ElementKind.CLASS
                || adapter.getModifiers().contains(Modifier.ABSTRACT)) {
                error(origin, "JSON adapter " + simpleName + " must be a concrete class");
                return null;
            }
            if (!adapter.getTypeParameters().isEmpty()) {
                error(origin, "JSON adapter " + simpleName + " cannot declare type parameters");
                return null;
            }
            if (Names.packageName(adapter).isEmpty()) {
                error(origin, "JSON adapter " + simpleName + " cannot be in the unnamed package");
                return null;
            }
            if (!isPublicType(adapter)) {
                error(origin, "JSON adapter " + simpleName + " must be a public top-level or public static nested class");
                return null;
            }
            if (jsonAdapterType == null) {
                error(origin, JSON_ADAPTER + " is not available on the classpath");
                return null;
            }
            DeclaredType iface = findJsonAdapterIface(adapter);
            if (iface == null) {
                error(origin, "JSON adapter " + simpleName + " must implement JsonAdapter");
                return null;
            }
            List<? extends TypeMirror> args = iface.getTypeArguments();
            if (args.size() != 1) {
                error(origin, "JSON adapter " + simpleName + " must bind JsonAdapter type parameter");
                return null;
            }
            TypeMirror target = args.getFirst();
            if (!validateTargetType(target, simpleName, origin)) {
                return null;
            }
            if (!validateInstanceField(adapter, simpleName, origin)) {
                return null;
            }
            boolean isString = jsonStringAdapterType != null
                && types.isAssignable(types.erasure(adapter.asType()), types.erasure(jsonStringAdapterType.asType()));
            return new JsonAdapterRef(adapter, target, isString);
        }

        private DeclaredType findJsonAdapterIface(TypeElement adapter) {
            TypeMirror targetErasure = types.erasure(jsonAdapterType.asType());
            Deque<TypeMirror> queue = new ArrayDeque<>();
            queue.add(adapter.asType());
            Set<String> seen = new HashSet<>();
            while (!queue.isEmpty()) {
                TypeMirror current = queue.removeFirst();
                if (!(current instanceof DeclaredType declared)) {
                    continue;
                }
                TypeElement element = asTypeElement(declared);
                if (element == null || !seen.add(element.getQualifiedName().toString())) {
                    continue;
                }
                if (types.isSameType(types.erasure(declared), targetErasure)) {
                    return declared;
                }
                queue.addAll(types.directSupertypes(declared));
            }
            return null;
        }

        private boolean validateTargetType(TypeMirror target, String adapterSimpleName, Element origin) {
            TypeKind kind = target.getKind();
            if (kind == TypeKind.ARRAY) {
                if (((ArrayType) target).getComponentType().getKind() != TypeKind.BYTE) {
                    error(origin, "JSON adapter " + adapterSimpleName
                        + " array target type " + simpleTypeName(target)
                        + " is not supported; only byte[] is allowed");
                    return false;
                }
                return true;
            }
            if (kind != TypeKind.DECLARED || !(target instanceof DeclaredType declared)) {
                error(origin, "JSON adapter " + adapterSimpleName
                    + " target type " + target + " is not supported");
                return false;
            }
            TypeElement targetEl = asTypeElement(declared);
            if (targetEl == null) {
                error(origin, "JSON adapter " + adapterSimpleName
                    + " target type " + target + " cannot be resolved");
                return false;
            }
            if (!declared.getTypeArguments().isEmpty()) {
                error(origin, "JSON adapter " + adapterSimpleName
                    + " target type cannot be parameterized: " + target);
                return false;
            }
            if (!targetEl.getTypeParameters().isEmpty()) {
                error(origin, "JSON adapter " + adapterSimpleName
                    + " target type cannot be a raw generic type: " + targetEl.getSimpleName());
                return false;
            }
            TypeMirror enclosing = declared.getEnclosingType();
            while (enclosing instanceof DeclaredType encDecl) {
                TypeElement encEl = asTypeElement(encDecl);
                if (!encDecl.getTypeArguments().isEmpty()
                    || (encEl != null && !encEl.getTypeParameters().isEmpty())) {
                    error(origin, "JSON adapter " + adapterSimpleName
                        + " target type cannot be parameterized or raw generic: " + target);
                    return false;
                }
                enclosing = encDecl.getEnclosingType();
            }
            if (types.isSameType(declared, voidType)) {
                error(origin, "JSON adapter " + adapterSimpleName + " target type cannot be Void");
                return false;
            }
            TypeMirror erased = types.erasure(declared);
            if (types.isAssignable(erased, collectionErasure)
                || types.isAssignable(erased, mapErasure)
                || types.isAssignable(erased, optionalErasure)) {
                error(origin, "JSON adapter " + adapterSimpleName
                    + " cannot target container type " + targetEl.getSimpleName());
                return false;
            }
            return true;
        }

        private boolean validateInstanceField(TypeElement adapter, String simpleName, Element origin) {
            DeclaredType matchedFieldType = null;
            for (VariableElement field : ElementFilter.fieldsIn(adapter.getEnclosedElements())) {
                if (!field.getSimpleName().contentEquals("INSTANCE")) {
                    continue;
                }
                Set<Modifier> mods = field.getModifiers();
                if (mods.contains(Modifier.PUBLIC)
                    && mods.contains(Modifier.STATIC)
                    && mods.contains(Modifier.FINAL)
                    && field.asType() instanceof DeclaredType fieldDecl
                    && fieldDecl.getKind() == TypeKind.DECLARED
                    && types.isAssignable(fieldDecl, adapter.asType())) {
                    matchedFieldType = fieldDecl;
                    break;
                }
            }
            if (matchedFieldType == null) {
                error(origin, "JSON adapter " + simpleName
                    + " must declare a public static final INSTANCE field assignable to " + simpleName);
                return false;
            }
            TypeElement fieldTypeEl = asTypeElement(matchedFieldType);
            if (fieldTypeEl == null || !isPublicType(fieldTypeEl)) {
                error(origin, "JSON adapter " + simpleName + " INSTANCE field type "
                    + (fieldTypeEl != null ? fieldTypeEl.getSimpleName() : matchedFieldType)
                    + " must be a public top-level or public static nested class");
                return false;
            }
            if (isRawDeclaredType(matchedFieldType)) {
                error(origin, "JSON adapter " + simpleName
                    + " INSTANCE field type cannot be a raw generic type: " + fieldTypeEl.getSimpleName());
                return false;
            }
            return true;
        }

        private boolean isRawDeclaredType(DeclaredType type) {
            TypeMirror current = type;
            while (current instanceof DeclaredType dt) {
                TypeElement el = asTypeElement(dt);
                if (el == null || (!el.getTypeParameters().isEmpty() && dt.getTypeArguments().isEmpty())) {
                    return true;
                }
                current = dt.getEnclosingType();
            }
            return false;
        }

        // ---- Step B: @JsonField placement validation ----

        private void validateJsonFieldPlacement(List<TypeElement> ancestors) {
            Set<Element> validHosts = new HashSet<>();
            for (FieldModel field : model.fields) {
                if (field.kind != FieldKind.ONEOF && field.origin != null) {
                    validHosts.add(field.origin);
                }
            }
            for (TypeElement ancestor : ancestors) {
                checkClassPlacement(ancestor, validHosts);
            }
            if (model.type.getKind() == ElementKind.RECORD) {
                checkRecordPlacement(model.type, validHosts);
            } else {
                checkClassPlacement(model.type, validHosts);
            }
            checkInterfacePlacement(model.type);
        }

        private void checkRecordPlacement(TypeElement recordType, Set<Element> validHosts) {
            Map<String, VariableElement> backingFields = new HashMap<>();
            List<VariableElement> fields = ElementFilter.fieldsIn(recordType.getEnclosedElements());
            for (VariableElement field : fields) {
                if (!field.getModifiers().contains(Modifier.STATIC)) {
                    backingFields.put(field.getSimpleName().toString(), field);
                }
            }
            Set<ExecutableElement> recordAccessors = new HashSet<>();
            for (RecordComponentElement comp : recordType.getRecordComponents()) {
                AnnotationMirror onComp = findAnnotation(comp, JSON_FIELD_ANN);
                ExecutableElement accessor = comp.getAccessor();
                AnnotationMirror onAccessor = accessor != null ? findAnnotation(accessor, JSON_FIELD_ANN) : null;
                if (accessor != null) {
                    recordAccessors.add(accessor);
                }
                if (onComp == null && onAccessor == null) {
                    continue;
                }
                if (!validHosts.contains(comp)) {
                    error(onComp != null ? comp : accessor, "@JsonField requires @ProtoField on the same member");
                } else if (isDuplicateRecordJsonField(
                    comp, backingFields.get(comp.getSimpleName().toString()), accessor, onComp, onAccessor)) {
                    error(comp, "duplicate @JsonField on record component and accessor '" + comp.getSimpleName() + "'");
                }
            }
            for (VariableElement field : fields) {
                // Skip mandated non-static record component backing fields (JLS 8.10.2).
                if (!field.getModifiers().contains(Modifier.STATIC)) {
                    continue;
                }
                if (findAnnotation(field, JSON_FIELD_ANN) != null) {
                    error(field, "@JsonField requires @ProtoField on the same member");
                }
            }
            for (ExecutableElement method : ElementFilter.methodsIn(recordType.getEnclosedElements())) {
                if (recordAccessors.contains(method)) {
                    continue;
                }
                if (findAnnotation(method, JSON_FIELD_ANN) != null) {
                    error(method, "@JsonField requires @ProtoField on the same member");
                }
            }
        }

        private boolean isDuplicateRecordJsonField(
            RecordComponentElement comp,
            VariableElement backingField,
            ExecutableElement accessor,
            AnnotationMirror onComp,
            AnnotationMirror onAccessor) {
            if (onComp == null || onAccessor == null || accessor == null) {
                return false;
            }
            if (elements.getOrigin(accessor) == Elements.Origin.MANDATED) {
                return false;
            }
            if (!onComp.toString().equals(onAccessor.toString())) {
                return true;
            }
            // OpenJDK javac reports Origin.EXPLICIT even for implicit record accessors (JDK-8267996).
            // Forward propagation check (JLS §8.10.3 / §9.7.4): an implicit accessor mirrors every
            // component annotation applicable to METHOD.
            for (AnnotationMirror compMirror : comp.getAnnotationMirrors()) {
                Element annEl = compMirror.getAnnotationType().asElement();
                if (annEl instanceof TypeElement te
                    && allowsTarget(te, ElementType.METHOD)
                    && !hasEqualAnnotation(accessor, compMirror, te.getQualifiedName().toString())) {
                    return true;
                }
            }
            // Reverse propagation check: an implicit accessor never carries any RECORD_COMPONENT /
            // FIELD annotation absent from the component / backing field. Treating @Override as
            // explicit is a pragmatic JDK-8267996 heuristic: pure javax.lang.model cannot
            // distinguish an @Override placed directly on a record component header implementing
            // an interface.
            for (AnnotationMirror accMirror : accessor.getAnnotationMirrors()) {
                Element annEl = accMirror.getAnnotationType().asElement();
                if (!(annEl instanceof TypeElement te)) {
                    continue;
                }
                String fqcn = te.getQualifiedName().toString();
                if (fqcn.equals("java.lang.Override")) {
                    return true;
                }
                if (allowsTarget(te, ElementType.RECORD_COMPONENT)
                    && !hasEqualAnnotation(comp, accMirror, fqcn)) {
                    return true;
                }
                if (allowsTarget(te, ElementType.FIELD)
                    && backingField != null
                    && !hasEqualAnnotation(backingField, accMirror, fqcn)) {
                    return true;
                }
            }
            return false;
        }

        private static boolean allowsTarget(TypeElement annType, ElementType expected) {
            Target target = annType.getAnnotation(Target.class);
            if (target == null) {
                return true;
            }
            for (ElementType allowed : target.value()) {
                if (allowed == expected) {
                    return true;
                }
            }
            return false;
        }

        private static boolean hasEqualAnnotation(
            Element element,
            AnnotationMirror targetMirror,
            String targetFqcn) {
            if (element == null) {
                return false;
            }
            String expected = targetMirror.toString();
            for (AnnotationMirror mirror : element.getAnnotationMirrors()) {
                Element annEl = mirror.getAnnotationType().asElement();
                if (annEl instanceof TypeElement te
                    && te.getQualifiedName().contentEquals(targetFqcn)
                    && mirror.toString().equals(expected)) {
                    return true;
                }
            }
            return false;
        }

        private void checkClassPlacement(TypeElement classType, Set<Element> validHosts) {
            for (VariableElement field : ElementFilter.fieldsIn(classType.getEnclosedElements())) {
                if (findAnnotation(field, JSON_FIELD_ANN) != null && !validHosts.contains(field)) {
                    error(field, "@JsonField requires @ProtoField on the same member");
                }
            }
            for (ExecutableElement method : ElementFilter.methodsIn(classType.getEnclosedElements())) {
                if (findAnnotation(method, JSON_FIELD_ANN) != null && !validHosts.contains(method)) {
                    error(method, "@JsonField requires @ProtoField on the same member");
                }
            }
        }

        private void checkInterfacePlacement(TypeElement leaf) {
            Set<TypeElement> seenClasses = new HashSet<>();
            Set<TypeElement> seenInterfaces = new HashSet<>();
            TypeElement current = leaf;
            while (current != null && !isSkippedSuper(current) && seenClasses.add(current)) {
                for (TypeMirror iface : current.getInterfaces()) {
                    walkInterfacePlacement(iface, seenInterfaces);
                }
                current = asTypeElement(current.getSuperclass());
            }
        }

        private void walkInterfacePlacement(TypeMirror iface, Set<TypeElement> seenInterfaces) {
            TypeElement ifaceEl = asTypeElement(iface);
            if (ifaceEl == null || !seenInterfaces.add(ifaceEl)) {
                return;
            }
            for (VariableElement field : ElementFilter.fieldsIn(ifaceEl.getEnclosedElements())) {
                if (findAnnotation(field, JSON_FIELD_ANN) != null) {
                    error(field, "@JsonField is not supported on interface members");
                }
            }
            for (ExecutableElement method : ElementFilter.methodsIn(ifaceEl.getEnclosedElements())) {
                if (findAnnotation(method, JSON_FIELD_ANN) != null) {
                    error(method, "@JsonField is not supported on interface members");
                }
            }
            for (TypeMirror parent : ifaceEl.getInterfaces()) {
                walkInterfacePlacement(parent, seenInterfaces);
            }
        }

        // ---- Step C: Per-field @JsonField & @JsonUseAdapters resolution ----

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
                JsonAdapterRef discovered = findDiscovered(c.payload.javaType);
                if (discovered != null) {
                    oneofCaseAdapters.put(c.number, discovered);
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
            if (jsonField != null && isExplicitNonUnset(jsonField, "adapter", JSON_ADAPTER_UNSET)) {
                error(origin, "map field '" + field.name
                    + "' cannot use @JsonField.adapter; use keyAdapter / valueAdapter");
            }
            if (field.mapKey != null) {
                TypeMirror keyType = field.mapKey.javaType;
                AdapterAttr keyAttr = jsonField == null
                    ? AdapterAttr.UNSET
                    : parseAdapterAttr(jsonField, origin, "keyAdapter", JSON_STRING_ADAPTER_UNSET);
                switch (keyAttr) {
                    case AdapterAttr.Explicit(TypeElement adapterType) -> {
                        JsonAdapterRef ref = validateAdapter(adapterType, origin);
                        if (ref != null) {
                            if (!ref.stringAdapter()) {
                                error(origin, "JSON map key adapter " + adapterType.getSimpleName()
                                    + " must implement JsonStringAdapter");
                            } else if (!types.isSameType(ref.targetType(), keyType)) {
                                error(origin, "JSON map key adapter " + adapterType.getSimpleName()
                                    + " handles " + simpleTypeName(ref.targetType())
                                    + ", not " + simpleTypeName(keyType));
                            } else {
                                mapKeyAdapters.put(field.number, ref);
                            }
                        }
                    }
                    case AdapterAttr.Invalid() -> {
                        // Error already reported; do not fall through to @JsonUseAdapters.
                    }
                    case AdapterAttr.Unset() -> {
                        JsonAdapterRef discovered = findDiscovered(keyType);
                        if (discovered != null) {
                            if (!discovered.stringAdapter()) {
                                error(origin, "JSON adapter " + discovered.adapterType().getSimpleName()
                                    + " for map key of field '" + field.name
                                    + "' must implement JsonStringAdapter");
                            } else {
                                mapKeyAdapters.put(field.number, discovered);
                            }
                        }
                    }
                }
            }
            if (field.mapValue != null) {
                TypeMirror valueType = field.mapValue.javaType;
                AdapterAttr valueAttr = jsonField == null
                    ? AdapterAttr.UNSET
                    : parseAdapterAttr(jsonField, origin, "valueAdapter", JSON_ADAPTER_UNSET);
                bindValueAdapter(valueAttr, valueType, field.number, origin, mapValueAdapters);
            }
        }

        private void resolveRepeatedField(FieldModel field, AnnotationMirror jsonField, Element origin) {
            rejectMapAdapterAttrs(jsonField, origin);
            if (field.element == null) {
                return;
            }
            if (field.element.primitive) {
                if (jsonField != null && isExplicitNonUnset(jsonField, "adapter", JSON_ADAPTER_UNSET)) {
                    error(origin, "JsonAdapter cannot be applied to primitive field '" + field.name + "'");
                }
                return;
            }
            AdapterAttr attr = jsonField == null
                ? AdapterAttr.UNSET
                : parseAdapterAttr(jsonField, origin, "adapter", JSON_ADAPTER_UNSET);
            bindValueAdapter(attr, field.element.javaType, field.number, origin, elementAdapters);
        }

        private void resolveSingularField(FieldModel field, AnnotationMirror jsonField, Element origin) {
            rejectMapAdapterAttrs(jsonField, origin);
            TypeMirror target = unwrappedTargetType(field);
            if (target.getKind().isPrimitive()) {
                if (jsonField != null && isExplicitNonUnset(jsonField, "adapter", JSON_ADAPTER_UNSET)) {
                    error(origin, "JsonAdapter cannot be applied to primitive field '" + field.name + "'");
                }
                return;
            }
            AdapterAttr attr = jsonField == null
                ? AdapterAttr.UNSET
                : parseAdapterAttr(jsonField, origin, "adapter", JSON_ADAPTER_UNSET);
            bindValueAdapter(attr, target, field.number, origin, fieldAdapters);
        }

        private void rejectMapAdapterAttrs(AnnotationMirror jsonField, Element origin) {
            if (jsonField != null
                && (isExplicitNonUnset(jsonField, "keyAdapter", JSON_STRING_ADAPTER_UNSET)
                    || isExplicitNonUnset(jsonField, "valueAdapter", JSON_ADAPTER_UNSET))) {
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
                    JsonAdapterRef ref = validateAdapter(adapterType, origin);
                    if (ref == null) {
                        failedExplicitValueAdapters.add(fieldNumber);
                    } else if (!types.isSameType(ref.targetType(), targetType)) {
                        failedExplicitValueAdapters.add(fieldNumber);
                        error(origin, "JSON adapter " + adapterType.getSimpleName()
                            + " handles " + simpleTypeName(ref.targetType())
                            + ", not " + simpleTypeName(targetType));
                    } else {
                        targetMap.put(fieldNumber, ref);
                    }
                }
                case AdapterAttr.Invalid() -> {
                    // Error already reported; do not fall through to @JsonUseAdapters.
                    failedExplicitValueAdapters.add(fieldNumber);
                }
                case AdapterAttr.Unset() -> {
                    JsonAdapterRef discovered = findDiscovered(targetType);
                    if (discovered != null) {
                        targetMap.put(fieldNumber, discovered);
                    }
                }
            }
        }

        private AdapterAttr parseAdapterAttr(
            AnnotationMirror mirror,
            Element origin,
            String member,
            String expectedUnsetFqcn) {
            AnnotationValue av = explicitAnnotationMember(mirror, member);
            if (av == null) {
                return AdapterAttr.UNSET;
            }
            Object raw = av.getValue();
            if (!(raw instanceof TypeMirror tm)) {
                error(origin, "@JsonField." + member + " " + raw + " cannot be resolved");
                return AdapterAttr.INVALID;
            }
            if (tm.getKind() == TypeKind.ERROR) {
                error(origin, "@JsonField." + member + " " + tm + " cannot be resolved");
                return AdapterAttr.INVALID;
            }
            TypeElement el = asTypeElement(tm);
            if (el == null) {
                error(origin, "@JsonField." + member + " " + tm
                    + " must be a concrete class implementing JsonAdapter");
                return AdapterAttr.INVALID;
            }
            if (el.getQualifiedName().contentEquals(expectedUnsetFqcn)) {
                return AdapterAttr.UNSET;
            }
            return new AdapterAttr.Explicit(el);
        }

        private boolean isExplicitNonUnset(AnnotationMirror mirror, String member, String expectedUnsetFqcn) {
            AnnotationValue av = explicitAnnotationMember(mirror, member);
            if (av == null) {
                return false;
            }
            if (av.getValue() instanceof TypeMirror tm && tm.getKind() == TypeKind.DECLARED) {
                TypeElement el = asTypeElement(tm);
                if (el != null && el.getQualifiedName().contentEquals(expectedUnsetFqcn)) {
                    return false;
                }
            }
            return true;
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
            AnnotationMirror mirror = findAnnotation(origin, JSON_FIELD_ANN);
            if (mirror == null && origin.getKind() == ElementKind.RECORD_COMPONENT) {
                ExecutableElement accessor = ((RecordComponentElement) origin).getAccessor();
                if (accessor != null) {
                    mirror = findAnnotation(accessor, JSON_FIELD_ANN);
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

        private List<TypeElement> classAncestorsFarToNear(TypeElement leaf) {
            List<TypeElement> nearToFar = new ArrayList<>();
            Set<TypeElement> seen = new HashSet<>();
            seen.add(leaf);
            TypeMirror superType = leaf.getSuperclass();
            while (superType != null && superType.getKind() != TypeKind.NONE) {
                TypeElement el = asTypeElement(superType);
                if (el == null || isSkippedSuper(el) || !seen.add(el)) {
                    break;
                }
                nearToFar.add(el);
                superType = el.getSuperclass();
            }
            Collections.reverse(nearToFar);
            return nearToFar;
        }

        private TypeElement asTypeElement(TypeMirror type) {
            if (type == null || type.getKind() != TypeKind.DECLARED) {
                return null;
            }
            Element e = types.asElement(type);
            return e instanceof TypeElement te ? te : null;
        }

        private String simpleTypeName(TypeMirror type) {
            if (type.getKind() == TypeKind.ARRAY) {
                return simpleTypeName(((ArrayType) type).getComponentType()) + "[]";
            }
            TypeElement element = asTypeElement(type);
            return element != null ? element.getSimpleName().toString() : type.toString();
        }

        private Element originOf(FieldModel field) {
            return field.origin != null ? field.origin : model.type;
        }

        private void error(Element origin, String message) {
            failed = true;
            messager.printMessage(Diagnostic.Kind.ERROR, message, origin);
        }

        private static AnnotationMirror findAnnotation(Element origin, String annotationFqcn) {
            if (origin == null) {
                return null;
            }
            for (AnnotationMirror mirror : origin.getAnnotationMirrors()) {
                Element annotation = mirror.getAnnotationType().asElement();
                if (annotation instanceof TypeElement type
                    && type.getQualifiedName().contentEquals(annotationFqcn)) {
                    return mirror;
                }
            }
            return null;
        }

        private static AnnotationValue explicitAnnotationMember(AnnotationMirror mirror, String name) {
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

        private static boolean isPublicType(TypeElement type) {
            if (!type.getModifiers().contains(Modifier.PUBLIC)) {
                return false;
            }
            Element enclosing = type.getEnclosingElement();
            if (enclosing.getKind() == ElementKind.PACKAGE) {
                return true;
            }
            if (enclosing instanceof TypeElement parent) {
                return type.getModifiers().contains(Modifier.STATIC) && isPublicType(parent);
            }
            return false;
        }

        private static boolean isSkippedSuper(TypeElement type) {
            String qn = type.getQualifiedName().toString();
            return qn.equals("java.lang.Object")
                || qn.equals("java.lang.Record")
                || qn.equals("java.lang.Enum");
        }
    }
}

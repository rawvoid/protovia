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

import io.github.rawvoid.protovia.processor.model.ModelElements;
import io.github.rawvoid.protovia.processor.model.Names;

import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;

import static io.github.rawvoid.protovia.processor.gen.json.JsonBindingResolver.JSON_ADAPTER;
import static io.github.rawvoid.protovia.processor.gen.json.JsonBindingResolver.JSON_ADAPTER_UNSET;
import static io.github.rawvoid.protovia.processor.gen.json.JsonBindingResolver.JSON_STRING_ADAPTER;
import static io.github.rawvoid.protovia.processor.gen.json.JsonBindingResolver.JSON_STRING_ADAPTER_UNSET;
import static io.github.rawvoid.protovia.processor.gen.json.JsonBindingResolver.JSON_USE_ADAPTERS_ANN;
import static io.github.rawvoid.protovia.processor.gen.json.JsonBindingResolver.explicitAnnotationMember;

/**
 * Discovers {@code @JsonUseAdapters} across scopes, validates {@code JsonAdapter} /
 * {@code JsonStringAdapter} declarations, parses {@code @JsonField} adapter attributes, and
 * resolves default JSON adapters for target types.
 *
 * <p>Mirrors {@code parse.AdapterResolver} on the JSON codegen side.
 *
 * @author Rawvoid
 */
final class JsonAdapterResolver {

    sealed interface AdapterAttr {
        Unset UNSET = new Unset();
        Invalid INVALID = new Invalid();

        record Unset() implements AdapterAttr {
        }

        record Invalid() implements AdapterAttr {
        }

        record Explicit(TypeElement type) implements AdapterAttr {
        }
    }

    private final Types types;
    private final Elements elements;
    private final BiConsumer<Element, String> onError;

    private final TypeElement jsonAdapterType;
    private final TypeElement jsonStringAdapterType;
    private final TypeMirror collectionErasure;
    private final TypeMirror mapErasure;
    private final TypeMirror optionalErasure;
    private final TypeMirror voidType;

    private final List<JsonAdapterRef> discoveredAdapters = new ArrayList<>();

    JsonAdapterResolver(Types types, Elements elements, BiConsumer<Element, String> onError) {
        this.types = types;
        this.elements = elements;
        this.onError = onError;
        this.jsonAdapterType = elements.getTypeElement(JSON_ADAPTER);
        this.jsonStringAdapterType = elements.getTypeElement(JSON_STRING_ADAPTER);
        this.collectionErasure = types.erasure(elements.getTypeElement("java.util.Collection").asType());
        this.mapErasure = types.erasure(elements.getTypeElement("java.util.Map").asType());
        this.optionalErasure = types.erasure(elements.getTypeElement("java.util.Optional").asType());
        this.voidType = elements.getTypeElement("java.lang.Void").asType();
    }

    void discoverScopes(TypeElement messageType, List<TypeElement> ancestors) {
        PackageElement pkg = elements.getPackageOf(messageType);
        if (pkg != null) {
            collectScopeAdapters(pkg);
        }
        for (TypeElement ancestor : ancestors) {
            collectScopeAdapters(ancestor);
        }
        collectScopeAdapters(messageType);
    }

    /**
     * Resolves the default JSON adapter for {@code targetType} when no explicit field-level
     * {@code @JsonField} adapter attribute is present.
     *
     * <p>Checks scope-discovered {@code @JsonUseAdapters} (near overrides far). Type-level
     * {@code @JsonAdapted} default adapter lookup hooks in here as the fallback after
     * {@code @JsonUseAdapters}.
     */
    JsonAdapterRef resolveDefault(TypeMirror targetType) {
        for (JsonAdapterRef ref : discoveredAdapters) {
            if (types.isSameType(ref.targetType(), targetType)) {
                return ref;
            }
        }
        // Hook point for type-level @JsonAdapted fallback resolution (plan/05).
        return null;
    }

    JsonAdapterRef validate(TypeElement adapter, Element origin) {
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
        if (!ModelElements.isPublicType(adapter)) {
            error(origin, "JSON adapter " + simpleName + " must be a public top-level or public static nested class");
            return null;
        }
        if (jsonAdapterType == null) {
            error(origin, JSON_ADAPTER + " is not available on the classpath");
            return null;
        }
        DeclaredType iface = ModelElements.findSupertype(types, adapter.asType(), jsonAdapterType);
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

    AdapterAttr parseAdapterAttr(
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
        TypeElement el = ModelElements.asTypeElement(types, tm);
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

    boolean isExplicitNonUnset(AnnotationMirror mirror, String member, String expectedUnsetFqcn) {
        AnnotationValue av = explicitAnnotationMember(mirror, member);
        if (av == null) {
            return false;
        }
        if (av.getValue() instanceof TypeMirror tm && tm.getKind() == TypeKind.DECLARED) {
            TypeElement el = ModelElements.asTypeElement(types, tm);
            if (el != null && el.getQualifiedName().contentEquals(expectedUnsetFqcn)) {
                return false;
            }
        }
        return true;
    }

    private void collectScopeAdapters(Element scope) {
        AnnotationMirror mirror = ModelElements.findAnnotation(scope, JSON_USE_ADAPTERS_ANN);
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
            TypeElement adapterEl = ModelElements.asTypeElement(types, tm);
            if (adapterEl == null) {
                error(scope, "JSON adapter " + tm + " must be a concrete class implementing JsonAdapter");
                continue;
            }
            JsonAdapterRef resolved = validate(adapterEl, scope);
            if (resolved == null) {
                continue;
            }
            boolean duplicate = false;
            for (JsonAdapterRef existing : fromThis) {
                if (types.isSameType(existing.targetType(), resolved.targetType())) {
                    error(scope, "duplicate JSON adapter for "
                        + ModelElements.simpleTypeName(types, resolved.targetType()));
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

    private boolean validateTargetType(TypeMirror target, String adapterSimpleName, Element origin) {
        TypeKind kind = target.getKind();
        if (kind == TypeKind.ARRAY) {
            if (((ArrayType) target).getComponentType().getKind() != TypeKind.BYTE) {
                error(origin, "JSON adapter " + adapterSimpleName
                    + " array target type " + ModelElements.simpleTypeName(types, target)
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
        TypeElement targetEl = ModelElements.asTypeElement(types, declared);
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
            TypeElement encEl = ModelElements.asTypeElement(types, encDecl);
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
        TypeElement fieldTypeEl = ModelElements.asTypeElement(types, matchedFieldType);
        if (fieldTypeEl == null || !ModelElements.isPublicType(fieldTypeEl)) {
            error(origin, "JSON adapter " + simpleName + " INSTANCE field type "
                + (fieldTypeEl != null ? fieldTypeEl.getSimpleName() : matchedFieldType)
                + " must be a public top-level or public static nested class");
            return false;
        }
        if (ModelElements.isRawDeclaredType(types, matchedFieldType)) {
            error(origin, "JSON adapter " + simpleName
                + " INSTANCE field type cannot be a raw generic type: " + fieldTypeEl.getSimpleName());
            return false;
        }
        return true;
    }

    private void error(Element origin, String message) {
        onError.accept(origin, message);
    }
}

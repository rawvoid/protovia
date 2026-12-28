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

package io.github.rawvoid.protovia.processor.model;

import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Types;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Shared {@code javax.lang.model} hierarchy, type, and annotation inspection utilities used by
 * the schema parser and code generators.
 *
 * @author Rawvoid
 */
public final class ModelElements {

    private ModelElements() {
    }

    /**
     * Walks class superclasses of {@code leaf} from furthest (closest to {@code Object}) to
     * nearest (direct superclass), excluding {@code leaf} itself and {@link #isSkippedSuper}.
     *
     * @param types processing type utilities
     * @param leaf  starting class or record type
     * @return superclasses ordered far-to-near
     */
    public static List<TypeElement> classAncestorsFarToNear(Types types, TypeElement leaf) {
        List<TypeElement> nearToFar = new ArrayList<>();
        Set<TypeElement> seen = new HashSet<>();
        seen.add(leaf);
        TypeMirror superType = leaf.getSuperclass();
        while (superType != null && superType.getKind() != TypeKind.NONE) {
            TypeElement el = asTypeElement(types, superType);
            if (el == null || isSkippedSuper(el) || !seen.add(el)) {
                break;
            }
            nearToFar.add(el);
            superType = el.getSuperclass();
        }
        Collections.reverse(nearToFar);
        return nearToFar;
    }

    /**
     * Finds the first parameterized supertype of {@code start} (including {@code start} itself)
     * whose erasure matches {@code target}, via breadth-first search over direct supertypes.
     *
     * @param types  processing type utilities
     * @param start  starting type mirror
     * @param target target supertype element (may be {@code null})
     * @return matching {@link DeclaredType}, or {@code null} if not found
     */
    public static DeclaredType findSupertype(Types types, TypeMirror start, TypeElement target) {
        if (target == null) {
            return null;
        }
        return findSupertype(types, start, types.erasure(target.asType()));
    }

    /**
     * Finds the first parameterized supertype of {@code start} (including {@code start} itself)
     * whose erasure matches {@code targetErasure}, via breadth-first search over direct supertypes.
     *
     * @param types         processing type utilities
     * @param start         starting type mirror
     * @param targetErasure target supertype mirror (erased internally if needed; may be {@code null})
     * @return matching {@link DeclaredType}, or {@code null} if not found
     */
    public static DeclaredType findSupertype(Types types, TypeMirror start, TypeMirror targetErasure) {
        if (!(start instanceof DeclaredType) || targetErasure == null) {
            return null;
        }
        TypeMirror erasedTarget = types.erasure(targetErasure);
        Deque<TypeMirror> queue = new ArrayDeque<>();
        Set<TypeElement> visited = new HashSet<>();
        queue.add(start);
        while (!queue.isEmpty()) {
            TypeMirror current = queue.poll();
            if (!(current instanceof DeclaredType declared)) {
                continue;
            }
            if (types.isSameType(types.erasure(declared), erasedTarget)) {
                return declared;
            }
            TypeElement element = asTypeElement(types, declared);
            if (element != null && !visited.add(element)) {
                continue;
            }
            for (TypeMirror sup : types.directSupertypes(declared)) {
                queue.add(sup);
            }
        }
        return null;
    }

    /**
     * Resolves a {@link TypeKind#DECLARED} mirror to its {@link TypeElement}, or {@code null}.
     *
     * @param types processing type utilities
     * @param type  candidate type mirror
     * @return resolved {@link TypeElement}, or {@code null}
     */
    public static TypeElement asTypeElement(Types types, TypeMirror type) {
        if (type == null || type.getKind() != TypeKind.DECLARED) {
            return null;
        }
        Element element = types.asElement(type);
        return element instanceof TypeElement te ? te : null;
    }

    /**
     * Formats a concise simple type name (handling arrays recursively) for diagnostics.
     *
     * @param types processing type utilities
     * @param type  type mirror to render
     * @return concise simple type name
     */
    public static String simpleTypeName(Types types, TypeMirror type) {
        if (type.getKind() == TypeKind.ARRAY) {
            return simpleTypeName(types, ((ArrayType) type).getComponentType()) + "[]";
        }
        TypeElement element = asTypeElement(types, type);
        return element != null ? element.getSimpleName().toString() : type.toString();
    }

    /**
     * Finds an annotation mirror on {@code origin} by its fully qualified name.
     *
     * @param origin         annotated element (may be {@code null})
     * @param annotationFqcn fully qualified annotation type name
     * @return matching {@link AnnotationMirror}, or {@code null}
     */
    public static AnnotationMirror findAnnotation(Element origin, String annotationFqcn) {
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

    /**
     * Returns {@code true} iff {@code type} is a public top-level or public static nested type
     * with a public enclosing chain.
     *
     * @param type candidate type element
     * @return {@code true} if publicly accessible from any package
     */
    public static boolean isPublicType(TypeElement type) {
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

    /**
     * Returns {@code true} for root JDK base classes ({@code Object}, {@code Record},
     * {@code Enum}) where mixin hierarchy walks stop.
     *
     * @param type candidate superclass
     * @return {@code true} if the walk should stop at {@code type}
     */
    public static boolean isSkippedSuper(TypeElement type) {
        String qn = type.getQualifiedName().toString();
        return qn.equals("java.lang.Object")
            || qn.equals("java.lang.Record")
            || qn.equals("java.lang.Enum");
    }

    /**
     * Returns {@code true} iff {@code type} or any enclosing {@link DeclaredType} is a raw use
     * of a generic declaration.
     *
     * @param types processing type utilities
     * @param type  declared type to inspect
     * @return {@code true} if raw
     */
    public static boolean isRawDeclaredType(Types types, DeclaredType type) {
        TypeMirror current = type;
        while (current instanceof DeclaredType dt) {
            TypeElement el = asTypeElement(types, dt);
            if (el == null || (!el.getTypeParameters().isEmpty() && dt.getTypeArguments().isEmpty())) {
                return true;
            }
            current = dt.getEnclosingType();
        }
        return false;
    }
}

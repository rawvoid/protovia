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

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;

/**
 * Specialized primitive list types from {@code protovia-core}.
 *
 * @author Rawvoid
 */
@Getter
@Accessors(fluent = true)
@RequiredArgsConstructor
public enum PrimitiveListSpec {
    INT("IntArrayList", "addInt", "toIntArray", "getInt"),
    LONG("LongArrayList", "addLong", "toLongArray", "getLong"),
    FLOAT("FloatArrayList", "addFloat", "toFloatArray", "getFloat"),
    DOUBLE("DoubleArrayList", "addDouble", "toDoubleArray", "getDouble"),
    BOOLEAN("BooleanArrayList", "addBoolean", "toBooleanArray", "getBoolean");

    private static final String COLLECT_PACKAGE = "io.github.rawvoid.protovia.collect";

    private final String simpleName;
    private final String add;
    private final String toArray;
    private final String get;

    public String fqcn() {
        return COLLECT_PACKAGE + "." + simpleName;
    }

    /**
     * Returns the specialized primitive list spec for a repeated element (or scalar) model,
     * ignoring container kind. Used when picking the default collection implementation.
     */
    public static PrimitiveListSpec forElement(FieldModel field) {
        FieldModel el = field.kind == FieldKind.REPEATED ? field.element : field;
        if (el == null || el.kind != FieldKind.SCALAR || el.protoType == null || el.adapterType != null) {
            return null;
        }
        return switch (el.protoType) {
            case INT32, UINT32, SINT32, FIXED32, SFIXED32 -> INT;
            case INT64, UINT64, SINT64, FIXED64, SFIXED64 -> LONG;
            case FLOAT -> FLOAT;
            case DOUBLE -> DOUBLE;
            case BOOL -> BOOLEAN;
            default -> null;
        };
    }

    /**
     * Returns the specialized primitive list spec for repeated fields backed by a primitive array
     * or a {@code List} whose implementation is a {@code protovia.collect.*ArrayList}.
     */
    public static PrimitiveListSpec of(FieldModel field) {
        if (field.array) {
            return field.element != null && field.element.primitive ? forElement(field) : null;
        }
        if (field.collectionKind == CollectionKind.LIST && isPrimitiveListImpl(field)) {
            return forElement(field);
        }
        return null;
    }

    /**
     * Returns the specialized primitive list spec for any repeated field whose runtime backing
     * collection can be a {@code protovia.collect.*ArrayList} (primitive arrays, {@code List<T>},
     * {@code Collection<T>}, or concrete {@code *ArrayList}).
     */
    public static PrimitiveListSpec ofPacked(FieldModel field) {
        PrimitiveListSpec direct = of(field);
        if (direct != null) {
            return direct;
        }
        if (!field.array && field.collectionKind == CollectionKind.COLLECTION && isPrimitiveListImpl(field)) {
            return forElement(field);
        }
        return null;
    }

    /**
     * Returns {@code true} iff {@code field}'s declared Java type is the concrete
     * {@code protovia.collect.*ArrayList} class matching its element spec (rather than an array,
     * {@code List}, or {@code Collection}).
     *
     * @param field repeated field model
     * @return {@code true} if the declared type is a concrete primitive list class
     */
    public static boolean isConcreteList(FieldModel field) {
        if (field == null || field.array || !(field.javaType instanceof DeclaredType declared)) {
            return false;
        }
        PrimitiveListSpec spec = of(field);
        if (spec == null) {
            return false;
        }
        return declared.asElement() instanceof TypeElement te
            && te.getQualifiedName().contentEquals(spec.fqcn());
    }

    private static boolean isPrimitiveListImpl(FieldModel field) {
        return field.implType != null
            && field.implType.getQualifiedName().toString().startsWith(COLLECT_PACKAGE + ".");
    }
}

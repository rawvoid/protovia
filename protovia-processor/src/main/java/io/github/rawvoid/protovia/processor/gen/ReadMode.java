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

import io.github.rawvoid.protovia.processor.model.AccessKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;

/**
 * Format-agnostic addressing mode for field-read code generation across POJO / immutable and
 * split / unsplit paths in both binary wire ({@code gen.wire}) and Proto3 JSON ({@code gen.json})
 * codec generators.
 *
 * @author Rawvoid
 */
public enum ReadMode {
    POJO,
    POJO_SPLIT,
    LOCALS,
    LOCALS_SPLIT;

    /**
     * @return {@code true} for immutable / record / builder local-variable read paths
     */
    public boolean usesLocals() {
        return this == LOCALS || this == LOCALS_SPLIT;
    }

    /**
     * @return {@code true} when POJO collection/map fields are cached in local {@code _col_<n>} variables
     */
    public boolean usesColCache() {
        return this == POJO;
    }

    /**
     * @param field target field
     * @return local or {@code _s.<local>} reference for {@code field}
     */
    public String localRef(FieldModel field) {
        return this == LOCALS_SPLIT ? "_s." + field.localName : field.localName;
    }

    /**
     * @param field array field
     * @return array-builder reference for {@code field} in this mode
     */
    public String arrayBuilderRef(FieldModel field) {
        String var = arrayBuilderVar(field);
        return switch (this) {
            case POJO, LOCALS -> var;
            case POJO_SPLIT -> "_arr." + var;
            case LOCALS_SPLIT -> "_s." + var;
        };
    }

    /**
     * @param field repeated field
     * @return mutable target variable expression for appending repeated elements
     */
    public String repeatedVar(FieldModel field) {
        if (field.array) {
            return arrayBuilderRef(field);
        }
        return switch (this) {
            case POJO -> collectionCacheVar(field);
            case POJO_SPLIT -> field.accessKind == AccessKind.FIELD ? field.accessOn("msg") : field.localName;
            case LOCALS -> field.localName;
            case LOCALS_SPLIT -> "_s." + field.localName;
        };
    }

    /**
     * @param field map field
     * @return mutable target variable expression for inserting map entries
     */
    public String mapVar(FieldModel field) {
        return switch (this) {
            case POJO -> collectionCacheVar(field);
            case POJO_SPLIT -> field.accessKind == AccessKind.FIELD ? field.accessOn("msg") : field.localName;
            case LOCALS -> field.localName;
            case LOCALS_SPLIT -> "_s." + field.localName;
        };
    }

    /**
     * @param field collection or map field
     * @return local cache variable name {@code _col_<n>}
     */
    public static String collectionCacheVar(FieldModel field) {
        return "_col_" + field.number;
    }

    /**
     * @param field array field
     * @return builder variable name {@code _builder_<n>}
     */
    public static String arrayBuilderVar(FieldModel field) {
        return "_builder_" + field.number;
    }
}

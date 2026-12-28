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
     * @param field target field
     * @return local or {@code _s.<local>} reference for {@code field}
     */
    public String localRef(FieldModel field) {
        return this == LOCALS_SPLIT ? "_s." + field.localName : field.localName;
    }
}

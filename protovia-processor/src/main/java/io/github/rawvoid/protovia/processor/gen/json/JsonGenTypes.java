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

import com.palantir.javapoet.ClassName;
import com.palantir.javapoet.CodeBlock;
import io.github.rawvoid.protovia.processor.gen.CommonGenTypes;
import io.github.rawvoid.protovia.processor.model.FieldModel;

/**
 * JSON-only JavaPoet type names and codec reference helpers used by {@code gen.json}.
 *
 * @author Rawvoid
 */
final class JsonGenTypes {

    static final ClassName JSON_CODEC =
        ClassName.get("io.github.rawvoid.protovia.json", "JsonCodec");
    static final ClassName GENERATED_JSON_CODEC =
        ClassName.get("io.github.rawvoid.protovia.json.runtime", "GeneratedJsonCodec");
    static final ClassName JSON_RUNTIME =
        ClassName.get("io.github.rawvoid.protovia.json.runtime", "JsonRuntime");
    static final ClassName JSON_WRITER = ClassName.get("io.github.rawvoid.protovia.json.io", "JsonWriter");
    static final ClassName JSON_READER = ClassName.get("io.github.rawvoid.protovia.json.io", "JsonReader");
    static final ClassName JSON_SPI = ClassName.get("io.github.rawvoid.protovia.json.io", "JsonSpi");
    static final ClassName JSON_TOKEN = ClassName.get("io.github.rawvoid.protovia.json.io", "JsonToken");
    static final ClassName JSON_OPTIONS = ClassName.get("io.github.rawvoid.protovia.json", "JsonOptions");

    private JsonGenTypes() {
    }

    static CodeBlock jsonCodecInstance(FieldModel field) {
        return CodeBlock.of("$T.$L", CommonGenTypes.className(field.jsonCodec.ownerFqcn()), field.jsonCodec.member());
    }
}

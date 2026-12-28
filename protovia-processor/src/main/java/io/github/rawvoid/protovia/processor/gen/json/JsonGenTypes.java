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

import com.palantir.javapoet.ArrayTypeName;
import com.palantir.javapoet.ClassName;
import com.palantir.javapoet.CodeBlock;
import com.palantir.javapoet.ParameterizedTypeName;
import com.palantir.javapoet.TypeName;
import io.github.rawvoid.protovia.processor.model.EnumModel;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.OneofCaseModel;
import io.github.rawvoid.protovia.processor.model.PrimitiveListSpec;

import javax.lang.model.type.TypeMirror;

/**
 * JavaPoet type names and shared type helpers used by the JSON codec generator.
 *
 * @author Rawvoid
 */
final class JsonGenTypes {

    static final ClassName JSON_CODEC = ClassName.get("io.github.rawvoid.protovia.json", "JsonCodec");
    static final ClassName GENERATED_JSON_CODEC =
        ClassName.get("io.github.rawvoid.protovia.json", "GeneratedJsonCodec");
    static final ClassName JSON_WRITER = ClassName.get("io.github.rawvoid.protovia.json.io", "JsonWriter");
    static final ClassName JSON_READER = ClassName.get("io.github.rawvoid.protovia.json.io", "JsonReader");
    static final ClassName JSON_SPI = ClassName.get("io.github.rawvoid.protovia.json.io", "JsonSpi");
    static final ClassName JSON_TOKEN = ClassName.get("io.github.rawvoid.protovia.json.io", "JsonToken");
    static final ClassName JSON_OPTIONS = ClassName.get("io.github.rawvoid.protovia.json", "JsonOptions");
    static final ClassName PROTO_EXCEPTION = ClassName.get("io.github.rawvoid.protovia", "ProtoException");
    static final ClassName UNKNOWN_FIELDS = ClassName.get("io.github.rawvoid.protovia", "UnknownFields");
    static final ClassName GENERATED = ClassName.get("io.github.rawvoid.protovia.runtime", "Generated");
    static final ClassName PROTO_MAPS = ClassName.get("io.github.rawvoid.protovia.runtime", "ProtoMaps");
    static final ClassName PROTO_MAPS_KEYED_ENTRY = PROTO_MAPS.nestedClass("KeyedEntry");
    static final ClassName OBJECTS = ClassName.get("java.util", "Objects");
    static final ClassName STANDARD_CHARSETS = ClassName.get("java.nio.charset", "StandardCharsets");
    static final ClassName OPTIONAL = ClassName.get("java.util", "Optional");
    static final ClassName MAP = ClassName.get("java.util", "Map");
    static final ClassName MAP_ENTRY = MAP.nestedClass("Entry");
    static final ClassName SET = ClassName.get("java.util", "Set");
    static final ClassName HASH_SET = ClassName.get("java.util", "HashSet");
    static final ClassName ARRAY_LIST = ClassName.get("java.util", "ArrayList");

    private static final String COLLECT_PACKAGE = "io.github.rawvoid.protovia.collect";

    private JsonGenTypes() {
    }

    static ClassName messageType(MessageModel model) {
        return ClassName.get(model.type);
    }

    static ClassName enumType(EnumModel model) {
        return ClassName.get(model.type);
    }

    static TypeName oneofCaseType(OneofCaseModel c) {
        if (c.type == null) {
            return TypeName.get(c.payload.javaType);
        }
        return ClassName.get(c.type);
    }

    static TypeName javaType(FieldModel field) {
        return TypeName.get(field.javaType);
    }

    static TypeName javaType(TypeMirror type) {
        return TypeName.get(type);
    }

    static TypeName boxedType(FieldModel field) {
        if (field.kind == FieldKind.ENUM && field.enumModel != null) {
            return enumType(field.enumModel);
        }
        return javaType(field).box();
    }

    static TypeName wireLocalType(FieldModel field) {
        return switch (field.protoType) {
            case INT32, UINT32, SINT32, FIXED32, SFIXED32 -> TypeName.INT;
            case INT64, UINT64, SINT64, FIXED64, SFIXED64 -> TypeName.LONG;
            case BOOL -> TypeName.BOOLEAN;
            case FLOAT -> TypeName.FLOAT;
            case DOUBLE -> TypeName.DOUBLE;
            case STRING -> ClassName.get(String.class);
            case BYTES -> ArrayTypeName.of(TypeName.BYTE);
            default -> TypeName.INT;
        };
    }

    static TypeName wireBoxedType(FieldModel field) {
        return wireLocalType(field).box();
    }

    static CodeBlock jsonCodecInstance(FieldModel field) {
        return CodeBlock.of("$T.$L", className(field.jsonCodec.ownerFqcn()), field.jsonCodec.member());
    }

    static CodeBlock adapterInstance(FieldModel field) {
        return CodeBlock.of("$T.INSTANCE", ClassName.get(field.adapterType));
    }

    static ClassName implType(FieldModel field) {
        return ClassName.get(field.implType);
    }

    static ClassName primitiveListType(PrimitiveListSpec spec) {
        return ClassName.get(COLLECT_PACKAGE, spec.simpleName());
    }

    static CodeBlock newImpl(FieldModel field) {
        ClassName impl = implType(field);
        boolean diamond = !field.implType.getTypeParameters().isEmpty();
        return diamond ? CodeBlock.of("new $T<>()", impl) : CodeBlock.of("new $T()", impl);
    }

    static CodeBlock defaultValue(TypeMirror type) {
        TypeName name = TypeName.get(type);
        if (UNKNOWN_FIELDS.equals(name)) {
            return CodeBlock.of("$T.EMPTY", UNKNOWN_FIELDS);
        }
        if (isOptionalType(name)) {
            return CodeBlock.of("$T.empty()", OPTIONAL);
        }
        return switch (type.getKind()) {
            case BOOLEAN -> CodeBlock.of("false");
            case BYTE, SHORT, INT, CHAR -> CodeBlock.of("0");
            case LONG -> CodeBlock.of("0L");
            case FLOAT -> CodeBlock.of("0F");
            case DOUBLE -> CodeBlock.of("0D");
            default -> CodeBlock.of("null");
        };
    }

    static CodeBlock enumConstant(EnumModel model, String name) {
        return CodeBlock.of("$T.$L", enumType(model), name);
    }

    static TypeName arrayBuilderType(FieldModel field) {
        PrimitiveListSpec spec = PrimitiveListSpec.of(field);
        if (spec != null) {
            return primitiveListType(spec);
        }
        return ParameterizedTypeName.get(ARRAY_LIST, boxedType(field.element));
    }

    static CodeBlock toArray(FieldModel field, String listVar) {
        PrimitiveListSpec spec = PrimitiveListSpec.of(field);
        if (spec != null) {
            return CodeBlock.of("$L.$L()", listVar, spec.toArray());
        }
        return CodeBlock.of("$L.toArray($T[]::new)", listVar, javaType(field.element));
    }

    static CodeBlock wrapOptional(FieldModel field, CodeBlock expr) {
        if (field.javaOptional) {
            return CodeBlock.of("$T.of($L)", OPTIONAL, expr);
        }
        return expr;
    }

    static CodeBlock wrapOptional(FieldModel field, String expr) {
        return wrapOptional(field, CodeBlock.of("$L", expr));
    }

    private static boolean isOptionalType(TypeName name) {
        if (OPTIONAL.equals(name)) {
            return true;
        }
        return name instanceof ParameterizedTypeName parameterized && OPTIONAL.equals(parameterized.rawType());
    }

    /**
     * Splits a fully-qualified top-level binary class name into package and simple name for JavaPoet.
     */
    private static ClassName className(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0) {
            return ClassName.get("", name);
        }
        return ClassName.get(name.substring(0, dot), name.substring(dot + 1));
    }
}

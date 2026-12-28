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

import com.palantir.javapoet.ClassName;
import com.palantir.javapoet.CodeBlock;
import com.palantir.javapoet.ParameterizedTypeName;
import com.palantir.javapoet.TypeName;
import io.github.rawvoid.protovia.processor.model.*;

import javax.lang.model.type.TypeMirror;

/**
 * JavaPoet type names used by the codec generator.
 *
 * @author Rawvoid
 */
final class GenTypes {

    static final ClassName PROTO_EXCEPTION = ClassName.get("io.github.rawvoid.protovia", "ProtoException");
    static final ClassName UNKNOWN_FIELDS = ClassName.get("io.github.rawvoid.protovia", "UnknownFields");
    static final ClassName UNKNOWN_FIELDS_BUILDER = UNKNOWN_FIELDS.nestedClass("Builder");
    static final ClassName PROTO_CODEC = ClassName.get("io.github.rawvoid.protovia", "ProtoCodec");
    static final ClassName GENERATED_PROTO_CODEC =
        ClassName.get("io.github.rawvoid.protovia", "GeneratedProtoCodec");
    static final ClassName GENERATED = ClassName.get("io.github.rawvoid.protovia.runtime", "Generated");
    static final ClassName UNKNOWN_FIELDS_SUPPORT =
        ClassName.get("io.github.rawvoid.protovia.runtime", "UnknownFieldsSupport");
    static final ClassName CODED_SIZE = ClassName.get("io.github.rawvoid.protovia.wire", "CodedSize");
    static final ClassName PACKED_WIRE = ClassName.get("io.github.rawvoid.protovia.wire", "PackedWire");
    static final ClassName PROTO_READER = ClassName.get("io.github.rawvoid.protovia.wire", "ProtoReader");
    static final ClassName PROTO_WRITER = ClassName.get("io.github.rawvoid.protovia.wire", "ProtoWriter");
    static final ClassName WIRE_SPI = ClassName.get("io.github.rawvoid.protovia.wire", "WireSpi");
    static final ClassName PROTO_MAPS = ClassName.get("io.github.rawvoid.protovia.runtime", "ProtoMaps");
    static final ClassName PROTO_MAPS_KEYED_ENTRY = PROTO_MAPS.nestedClass("KeyedEntry");
    static final ClassName SIZE_CACHE = ClassName.get("io.github.rawvoid.protovia.wire", "SizeCache");
    static final ClassName COMPARATOR = ClassName.get("java.util", "Comparator");
    static final ClassName RANDOM_ACCESS = ClassName.get("java.util", "RandomAccess");
    static final ClassName WIRE_TYPE = ClassName.get("io.github.rawvoid.protovia.wire", "WireType");
    static final ClassName PROTO_LISTS = ClassName.get("io.github.rawvoid.protovia.runtime", "ProtoLists");
    private static final String COLLECT_PACKAGE = "io.github.rawvoid.protovia.collect";
    static final ClassName OPTIONAL = ClassName.get("java.util", "Optional");
    static final ClassName MAP = ClassName.get("java.util", "Map");
    static final ClassName MAP_ENTRY = MAP.nestedClass("Entry");
    static final ClassName LIST = ClassName.get("java.util", "List");
    static final ClassName SET = ClassName.get("java.util", "Set");
    static final ClassName ARRAY_LIST = ClassName.get("java.util", "ArrayList");
    static final ClassName LINKED_LIST = ClassName.get("java.util", "LinkedList");
    static final ClassName HASH_MAP = ClassName.get("java.util", "HashMap");
    static final ClassName LINKED_HASH_MAP = ClassName.get("java.util", "LinkedHashMap");
    static final ClassName HASH_SET = ClassName.get("java.util", "HashSet");
    static final ClassName LINKED_HASH_SET = ClassName.get("java.util", "LinkedHashSet");
    static final ClassName BYTE_BUFFER = ClassName.get("java.nio", "ByteBuffer");
    static final TypeName INT_ARRAY = com.palantir.javapoet.ArrayTypeName.of(TypeName.INT);

    private GenTypes() {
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

    static TypeName rawTypeName(TypeName name) {
        return name instanceof ParameterizedTypeName p ? p.rawType() : name;
    }

    static TypeName optionalValueType(FieldModel field) {
        TypeName name = javaType(field);
        if (name instanceof ParameterizedTypeName parameterized && !parameterized.typeArguments().isEmpty()) {
            return parameterized.typeArguments().getFirst();
        }
        return name;
    }

    static TypeName boxedType(FieldModel field) {
        if (field.kind == FieldKind.ENUM && field.enumModel != null) {
            return enumType(field.enumModel);
        }
        return javaType(field).box();
    }

    static CodeBlock codecInstance(FieldModel field) {
        return CodeBlock.of("$T.$L", className(field.codec.ownerFqcn()), field.codec.member());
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

    static CodeBlock implConstructorRef(FieldModel field) {
        return CodeBlock.of("$T::new", implType(field));
    }

    static CodeBlock newImpl(FieldModel field) {
        return newImpl(field, null);
    }

    static CodeBlock newImpl(FieldModel field, String copyFrom) {
        ClassName impl = implType(field);
        boolean diamond = !field.implType.getTypeParameters().isEmpty();
        if (copyFrom == null) {
            return diamond ? CodeBlock.of("new $T<>()", impl) : CodeBlock.of("new $T()", impl);
        }
        return diamond
            ? CodeBlock.of("new $T<>($L)", impl, copyFrom)
            : CodeBlock.of("new $T($L)", impl, copyFrom);
    }

    static CodeBlock defaultValue(TypeMirror type) {
        TypeName name = TypeName.get(type);
        if (UNKNOWN_FIELDS.equals(name)) {
            return CodeBlock.of("$T.EMPTY", UNKNOWN_FIELDS);
        }
        if (isOptional(name)) {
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

    private static boolean isOptional(TypeName name) {
        if (OPTIONAL.equals(name)) {
            return true;
        }
        return name instanceof ParameterizedTypeName parameterized && OPTIONAL.equals(parameterized.rawType());
    }

    /**
     * Splits a fully-qualified top-level class name into package and simple name for JavaPoet.
     */
    private static ClassName className(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0) {
            return ClassName.get("", name);
        }
        return ClassName.get(name.substring(0, dot), name.substring(dot + 1));
    }
}

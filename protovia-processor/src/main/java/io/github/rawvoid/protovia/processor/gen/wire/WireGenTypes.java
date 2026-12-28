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

package io.github.rawvoid.protovia.processor.gen.wire;

import com.palantir.javapoet.ArrayTypeName;
import com.palantir.javapoet.ClassName;
import com.palantir.javapoet.CodeBlock;
import com.palantir.javapoet.ParameterizedTypeName;
import com.palantir.javapoet.TypeName;
import io.github.rawvoid.protovia.processor.gen.CommonGenTypes;
import io.github.rawvoid.protovia.processor.model.FieldModel;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.UNKNOWN_FIELDS;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.javaType;

/**
 * Wire-only JavaPoet type names and codec reference helpers used by {@code gen.wire}.
 *
 * @author Rawvoid
 */
final class WireGenTypes {

    static final ClassName PROTO_CODEC =
        ClassName.get("io.github.rawvoid.protovia", "ProtoCodec");
    static final ClassName GENERATED_PROTO_CODEC =
        ClassName.get("io.github.rawvoid.protovia.runtime", "GeneratedProtoCodec");
    static final ClassName UNKNOWN_FIELDS_BUILDER = UNKNOWN_FIELDS.nestedClass("Builder");
    static final ClassName UNKNOWN_FIELDS_SUPPORT =
        ClassName.get("io.github.rawvoid.protovia.runtime", "UnknownFieldsSupport");
    static final ClassName CODED_SIZE = ClassName.get("io.github.rawvoid.protovia.wire", "CodedSize");
    static final ClassName PACKED_WIRE = ClassName.get("io.github.rawvoid.protovia.wire", "PackedWire");
    static final ClassName PROTO_READER = ClassName.get("io.github.rawvoid.protovia.wire", "ProtoReader");
    static final ClassName PROTO_WRITER = ClassName.get("io.github.rawvoid.protovia.wire", "ProtoWriter");
    static final ClassName WIRE_SPI = ClassName.get("io.github.rawvoid.protovia.wire", "WireSpi");
    static final ClassName SIZE_CACHE = ClassName.get("io.github.rawvoid.protovia.wire", "SizeCache");
    static final ClassName COMPARATOR = ClassName.get("java.util", "Comparator");
    static final ClassName RANDOM_ACCESS = ClassName.get("java.util", "RandomAccess");
    static final ClassName WIRE_TYPE = ClassName.get("io.github.rawvoid.protovia.wire", "WireType");
    static final ClassName PROTO_LISTS = ClassName.get("io.github.rawvoid.protovia.runtime", "ProtoLists");
    static final ClassName MAP = ClassName.get("java.util", "Map");
    static final ClassName LIST = ClassName.get("java.util", "List");
    static final ClassName LINKED_LIST = ClassName.get("java.util", "LinkedList");
    static final ClassName HASH_MAP = ClassName.get("java.util", "HashMap");
    static final ClassName LINKED_HASH_MAP = ClassName.get("java.util", "LinkedHashMap");
    static final ClassName LINKED_HASH_SET = ClassName.get("java.util", "LinkedHashSet");
    static final TypeName INT_ARRAY = ArrayTypeName.of(TypeName.INT);

    private WireGenTypes() {
    }

    static CodeBlock protoCodecInstance(FieldModel field) {
        return CodeBlock.of("$T.$L", CommonGenTypes.className(field.protoCodec.ownerFqcn()), field.protoCodec.member());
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

    static ClassName implType(FieldModel field) {
        return ClassName.get(field.implType);
    }

    static CodeBlock implConstructorRef(FieldModel field) {
        return CodeBlock.of("$T::new", implType(field));
    }
}

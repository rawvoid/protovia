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

import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeMirror;
import java.util.HashSet;
import java.util.Set;

/**
 * Shared JavaPoet type constants and type/expression helpers used by both the binary wire
 * ({@code gen.wire}) and Proto3 JSON ({@code gen.json}) codec generators.
 *
 * @author Rawvoid
 */
public final class CommonGenTypes {

    public static final ClassName PROTO_EXCEPTION = ClassName.get("io.github.rawvoid.protovia", "ProtoException");
    public static final ClassName UNKNOWN_FIELDS = ClassName.get("io.github.rawvoid.protovia", "UnknownFields");
    public static final ClassName GENERATED = ClassName.get("io.github.rawvoid.protovia.runtime", "Generated");
    public static final ClassName PROTO_MAPS = ClassName.get("io.github.rawvoid.protovia.runtime", "ProtoMaps");
    public static final ClassName PROTO_MAPS_KEYED_ENTRY = PROTO_MAPS.nestedClass("KeyedEntry");
    public static final ClassName OPTIONAL = ClassName.get("java.util", "Optional");
    public static final ClassName MAP_ENTRY = ClassName.get("java.util", "Map", "Entry");
    public static final ClassName SET = ClassName.get("java.util", "Set");
    public static final ClassName ARRAY_LIST = ClassName.get("java.util", "ArrayList");
    public static final ClassName HASH_SET = ClassName.get("java.util", "HashSet");
    public static final ClassName BYTE_BUFFER = ClassName.get("java.nio", "ByteBuffer");

    private static final String COLLECT_PACKAGE = "io.github.rawvoid.protovia.collect";
    private static final String RANDOM_ACCESS_FQN = "java.util.RandomAccess";

    private CommonGenTypes() {
    }

    /**
     * @param model message model
     * @return JavaPoet {@link ClassName} of the entity message type
     */
    public static ClassName messageType(MessageModel model) {
        return ClassName.get(model.type);
    }

    /**
     * @param model enum model
     * @return JavaPoet {@link ClassName} of the enum type
     */
    public static ClassName enumType(EnumModel model) {
        return ClassName.get(model.type);
    }

    /**
     * @param c oneof case model
     * @return JavaPoet {@link TypeName} of the oneof branch type
     */
    public static TypeName oneofCaseType(OneofCaseModel c) {
        if (c.type == null) {
            return TypeName.get(c.payload.javaType);
        }
        return ClassName.get(c.type);
    }

    /**
     * @param field field model
     * @return JavaPoet {@link TypeName} of the field's declared Java type
     */
    public static TypeName javaType(FieldModel field) {
        return TypeName.get(field.javaType);
    }

    /**
     * @param type type mirror
     * @return JavaPoet {@link TypeName} of {@code type}
     */
    public static TypeName javaType(TypeMirror type) {
        return TypeName.get(type);
    }

    /**
     * @param field field model
     * @return boxed JavaPoet {@link TypeName} (preserving enum types)
     */
    public static TypeName boxedType(FieldModel field) {
        if (field.kind == FieldKind.ENUM && field.enumModel != null) {
            return enumType(field.enumModel);
        }
        return javaType(field).box();
    }

    /**
     * @param field scalar or adapted field model
     * @return unboxed wire local {@link TypeName} corresponding to {@code field.protoType}
     */
    public static TypeName wireLocalType(FieldModel field) {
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

    /**
     * @param field scalar or adapted field model
     * @return boxed wire {@link TypeName} corresponding to {@code field.protoType}
     */
    public static TypeName wireBoxedType(FieldModel field) {
        return wireLocalType(field).box();
    }

    /**
     * @param field field model with non-null {@code adapterType}
     * @return {@code AdapterType.INSTANCE} code block
     */
    public static CodeBlock adapterInstance(FieldModel field) {
        return CodeBlock.of("$T.INSTANCE", ClassName.get(field.adapterType));
    }

    /**
     * @param spec primitive list specialization
     * @return {@code io.github.rawvoid.protovia.collect.*ArrayList} class name
     */
    public static ClassName primitiveListType(PrimitiveListSpec spec) {
        return ClassName.get(COLLECT_PACKAGE, spec.simpleName());
    }

    /**
     * @param field collection or map field model
     * @return {@code new ImplType<>()} / {@code new ImplType()} expression
     */
    public static CodeBlock newImpl(FieldModel field) {
        return newImpl(field, null);
    }

    /**
     * @param field    collection or map field model
     * @param copyFrom optional copy-constructor argument expression, or {@code null}
     * @return instantiation expression for {@code field.implType}
     */
    public static CodeBlock newImpl(FieldModel field, String copyFrom) {
        ClassName impl = ClassName.get(field.implType);
        boolean diamond = !field.implType.getTypeParameters().isEmpty();
        if (copyFrom == null) {
            return diamond ? CodeBlock.of("new $T<>()", impl) : CodeBlock.of("new $T()", impl);
        }
        return diamond
            ? CodeBlock.of("new $T<>($L)", impl, copyFrom)
            : CodeBlock.of("new $T($L)", impl, copyFrom);
    }

    /**
     * @param type Java type mirror
     * @return default initializer expression ({@code 0}, {@code false}, {@code Optional.empty()},
     *     {@code UnknownFields.EMPTY}, or {@code null})
     */
    public static CodeBlock defaultValue(TypeMirror type) {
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

    /**
     * @param model enum model
     * @param name  constant simple name
     * @return {@code EnumType.NAME} code block
     */
    public static CodeBlock enumConstant(EnumModel model, String name) {
        return CodeBlock.of("$T.$L", enumType(model), name);
    }

    /**
     * @param field array field model
     * @return builder list type ({@code *ArrayList} for primitive arrays, {@code ArrayList<T>} otherwise)
     */
    public static TypeName arrayBuilderType(FieldModel field) {
        PrimitiveListSpec spec = PrimitiveListSpec.of(field);
        if (spec != null) {
            return primitiveListType(spec);
        }
        return ParameterizedTypeName.get(ARRAY_LIST, boxedType(field.element));
    }

    /**
     * @param field   array field model
     * @param listVar builder variable expression
     * @return expression converting {@code listVar} to the target array type
     */
    public static CodeBlock toArray(FieldModel field, String listVar) {
        PrimitiveListSpec spec = PrimitiveListSpec.of(field);
        if (spec != null) {
            return CodeBlock.of("$L.$L()", listVar, spec.toArray());
        }
        return CodeBlock.of("$L.toArray($T[]::new)", listVar, javaType(field.element));
    }

    /**
     * @param field field model
     * @param expr  value expression
     * @return {@code Optional.of(expr)} when {@code field.javaOptional} is set, else {@code expr}
     */
    public static CodeBlock wrapOptional(FieldModel field, CodeBlock expr) {
        if (field.javaOptional) {
            return CodeBlock.of("$T.of($L)", OPTIONAL, expr);
        }
        return expr;
    }

    /**
     * @param field field model
     * @param expr  value variable or expression text
     * @return {@code Optional.of(expr)} when {@code field.javaOptional} is set, else {@code expr}
     */
    public static CodeBlock wrapOptional(FieldModel field, String expr) {
        return wrapOptional(field, CodeBlock.of("$L", expr));
    }

    /**
     * Splits a fully qualified top-level binary class name into package and simple name for JavaPoet.
     *
     * @param fqcn fully qualified binary class name
     * @return JavaPoet {@link ClassName}
     */
    public static ClassName className(String fqcn) {
        int dot = fqcn.lastIndexOf('.');
        if (dot < 0) {
            return ClassName.get("", fqcn);
        }
        return ClassName.get(fqcn.substring(0, dot), fqcn.substring(dot + 1));
    }

    /**
     * Returns the declared {@link TypeElement} of {@code field.javaType}, or {@code null} when
     * {@code field.javaType} is not a declared class/interface type (e.g. primitive or array).
     *
     * @param field field model
     * @return declared {@link TypeElement}, or {@code null}
     */
    public static TypeElement declaredTypeElement(FieldModel field) {
        return field != null
            && field.javaType instanceof DeclaredType declared
            && declared.asElement() instanceof TypeElement te
            ? te
            : null;
    }

    /**
     * Returns {@code true} iff {@code type} is or transitively implements
     * {@link java.util.RandomAccess}, using pure {@code javax.lang.model} hierarchy traversal.
     *
     * @param type declared class or interface element
     * @return {@code true} if {@code type} implements {@code java.util.RandomAccess}
     */
    public static boolean implementsRandomAccess(TypeElement type) {
        return type != null && implementsInterface(type, RANDOM_ACCESS_FQN, new HashSet<>());
    }

    /**
     * Returns {@code true} iff an instance of {@code type} could legally implement
     * {@link java.util.RandomAccess} at runtime under JLS §15.20.2 (i.e. {@code expr instanceof
     * RandomAccess} is compile-time valid). Returns {@code false} for {@code final} classes that
     * do not implement {@code RandomAccess}, and for {@code sealed} hierarchies where no permitted
     * subtype can implement {@code RandomAccess}.
     *
     * @param type declared class or interface element
     * @return {@code true} if {@code instanceof RandomAccess} is compile-time legal
     */
    public static boolean canBeRandomAccess(TypeElement type) {
        return canBeRandomAccess(type, new HashSet<>());
    }

    private static boolean canBeRandomAccess(TypeElement type, Set<String> visited) {
        if (type == null || !visited.add(type.getQualifiedName().toString())) {
            return false;
        }
        if (implementsRandomAccess(type)) {
            return true;
        }
        Set<Modifier> mods = type.getModifiers();
        if (mods.contains(Modifier.FINAL)) {
            return false;
        }
        if (mods.contains(Modifier.SEALED)) {
            for (TypeMirror permitted : type.getPermittedSubclasses()) {
                if (permitted instanceof DeclaredType dt
                    && dt.asElement() instanceof TypeElement pte
                    && canBeRandomAccess(pte, visited)) {
                    return true;
                }
            }
            return false;
        }
        return true;
    }

    private static boolean implementsInterface(TypeElement type, String targetFqn, Set<String> visited) {
        String fqn = type.getQualifiedName().toString();
        if (targetFqn.equals(fqn)) {
            return true;
        }
        if (!visited.add(fqn)) {
            return false;
        }
        for (TypeMirror iface : type.getInterfaces()) {
            if (iface instanceof DeclaredType dt
                && dt.asElement() instanceof TypeElement ite
                && implementsInterface(ite, targetFqn, visited)) {
                return true;
            }
        }
        TypeMirror superClass = type.getSuperclass();
        if (superClass instanceof DeclaredType dt && dt.asElement() instanceof TypeElement ste) {
            return implementsInterface(ste, targetFqn, visited);
        }
        return false;
    }

    private static boolean isOptional(TypeName name) {
        if (OPTIONAL.equals(name)) {
            return true;
        }
        return name instanceof ParameterizedTypeName parameterized && OPTIONAL.equals(parameterized.rawType());
    }
}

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

import io.github.rawvoid.protovia.ProtoType;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Singular;

import javax.lang.model.element.Element;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeMirror;
import java.util.List;

/**
 * One {@code @ProtoField} or {@code @ProtoOneof} member of a message.
 *
 * @author Rawvoid
 */
@Builder(toBuilder = true)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public final class FieldModel {

    public final int number;
    public final String name;
    /**
     * Protobuf export name. Empty means {@link #name}.
     */
    @Builder.Default
    public final String protoName = "";
    public final String localName;
    public final FieldKind kind;
    public final ProtoType protoType;
    public final boolean optional;
    public final boolean packed;
    /**
     * Sort map entries by wire key on write. Ignored for non-map fields.
     */
    @Builder.Default
    public final boolean deterministic = false;
    public final boolean primitive;
    public final boolean javaOptional;
    public final boolean byteArray;
    public final boolean byteBuffer;
    public final AccessKind accessKind;
    public final String readExpr;
    public final String setterName;
    public final String fieldName;
    public final TypeMirror javaType;
    public final TypeElement implType;
    @Builder.Default
    public final CollectionKind collectionKind = CollectionKind.NONE;
    @Builder.Default
    public final boolean implCopyConstructor = true;
    public final CodecRef protoCodec;
    public final CodecRef jsonCodec;
    public final WellKnownType wellKnownType;
    public final TypeElement adapterType;
    public final EnumModel enumModel;
    public final TypeElement messageType;
    public final FieldModel element;
    public final FieldModel mapKey;
    public final FieldModel mapValue;
    public final Element origin;
    public final boolean array;
    @Singular("oneofCase")
    public final List<OneofCaseModel> oneofCases;

    /**
     * @return proto export name, falling back to the Java member name
     */
    public String exportName() {
        return protoName == null || protoName.isEmpty() ? name : protoName;
    }

    /**
     * @param instance generated local holding the message ({@code value} or {@code msg})
     * @return field or getter access on that instance
     */
    public String accessOn(String instance) {
        return Names.rewriteReceiver(readExpr, fieldName, instance);
    }

    public boolean isCollection() {
        return (kind == FieldKind.REPEATED && !array) || kind == FieldKind.MAP;
    }

    public boolean packable() {
        return kind == FieldKind.REPEATED && isPackableElement(element);
    }

    public static boolean isPackableElement(FieldModel element) {
        if (element == null) {
            return false;
        }
        return switch (element.kind) {
            case SCALAR -> element.protoType != ProtoType.STRING && element.protoType != ProtoType.BYTES;
            case ENUM -> true;
            default -> false;
        };
    }
}

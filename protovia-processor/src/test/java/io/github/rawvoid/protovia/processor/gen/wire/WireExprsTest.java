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

import com.palantir.javapoet.CodeBlock;
import io.github.rawvoid.protovia.ProtoType;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.wire.WireType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link WireExprs}.
 *
 * @author Rawvoid
 */
class WireExprsTest {

    @Test
    void mapMissingDefaultRejectsMessageKind() {
        FieldModel messageValue = FieldModel.builder()
            .number(2)
            .name("value")
            .localName("f_value")
            .kind(FieldKind.MESSAGE)
            .build();
        IllegalStateException ex = assertThrows(
            IllegalStateException.class,
            () -> WireExprs.mapMissingDefault(messageValue));
        assertTrue(ex.getMessage().contains("ProtoReader"));
    }

    @Test
    void sizeNoTagRejectsFixedWidthTypes() {
        for (ProtoType fixed : new ProtoType[]{
            ProtoType.BOOL, ProtoType.FIXED32, ProtoType.SFIXED32,
            ProtoType.FLOAT, ProtoType.FIXED64, ProtoType.SFIXED64, ProtoType.DOUBLE
        }) {
            FieldModel scalar = FieldModel.builder()
                .number(1)
                .name("x")
                .localName("f_x")
                .kind(FieldKind.SCALAR)
                .protoType(fixed)
                .build();
            assertThrows(IllegalStateException.class, () -> WireExprs.sizeNoTag(scalar, "_item"),
                () -> "expected sizeNoTag to reject fixed-width type " + fixed);
        }
    }

    @Test
    void twoByteTagHelpersRequireEmittedLeConstant() {
        int twoByteTag = WireType.tag(16, WireType.VARINT);
        assertThrows(IllegalStateException.class,
            () -> WireExprs.writeTag(CodeBlock.builder(), twoByteTag, "TAG_16", null));
        assertThrows(IllegalStateException.class,
            () -> WireExprs.matchTagExpr(twoByteTag, "TAG_16", null));
    }
}

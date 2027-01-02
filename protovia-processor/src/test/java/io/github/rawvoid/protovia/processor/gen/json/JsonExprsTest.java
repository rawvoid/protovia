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

import com.palantir.javapoet.CodeBlock;
import io.github.rawvoid.protovia.ProtoType;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.Slot;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link JsonExprs}, mirroring
 * {@link io.github.rawvoid.protovia.processor.gen.wire.WireExprsTest}.
 *
 * @author Rawvoid
 */
class JsonExprsTest {

    @Test
    void scalarHelpersRejectAutoProtoType() {
        FieldModel autoField = FieldModel.builder()
            .number(1)
            .name("x")
            .localName("f_x")
            .kind(FieldKind.SCALAR)
            .protoType(ProtoType.AUTO)
            .build();
        assertThrows(IllegalStateException.class, () -> JsonExprs.writeScalar(ProtoType.AUTO, "x"));
        assertThrows(IllegalStateException.class, () -> JsonExprs.writeScalarDefault(ProtoType.AUTO));
        assertThrows(IllegalStateException.class, () -> JsonExprs.readScalarCall(autoField, JsonReadMode.UTF8));
        assertThrows(IllegalStateException.class, () -> JsonExprs.readScalarCall(autoField, JsonReadMode.STR));
        assertThrows(IllegalStateException.class, () -> JsonExprs.nonDefaultCondition(autoField, "x"));
    }

    @Test
    void writeKeySelectsAsciiAndUtf8SpiCallsAcrossSameAndDistinctNames() {
        Slot asciiSame = new Slot(0, 1, null, null, -1, "id", "id", 0, 0);
        CodeBlock.Builder sameB = CodeBlock.builder();
        JsonExprs.writeKey(sameB, asciiSame);
        assertEquals(
            "io.github.rawvoid.protovia.json.io.JsonSpi.writeRawAsciiFieldName(writer, KEY_1_JSON);\n",
            sameB.build().toString());

        Slot mixedUtf8 = new Slot(1, 2, null, null, -1, "label", "标签", 0, 0);
        CodeBlock.Builder mixedB = CodeBlock.builder();
        JsonExprs.writeKey(mixedB, mixedUtf8);
        String mixedCode = mixedB.build().toString();
        assertTrue(mixedCode.contains("if (_presNames)"));
        assertTrue(mixedCode.contains("writeRawAsciiFieldName(writer, KEY_2_PROTO)"));
        assertTrue(mixedCode.contains("writeRawFieldName(writer, KEY_2_JSON)"));
    }
}

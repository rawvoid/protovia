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

import io.github.rawvoid.protovia.ProtoType;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link WireCodegen}.
 *
 * @author Rawvoid
 */
class WireCodegenTest {

    @Test
    void mapMissingDefaultRejectsMessageKind() {
        FieldModel messageValue = FieldModel.builder()
            .number(2)
            .name("value")
            .localName("v")
            .kind(FieldKind.MESSAGE)
            .protoType(ProtoType.MESSAGE)
            .build();
        IllegalStateException ex = assertThrows(
            IllegalStateException.class,
            () -> WireCodegen.mapMissingDefault(messageValue));
        assertTrue(ex.getMessage().contains("ProtoReader"));
    }
}

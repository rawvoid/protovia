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

import io.github.rawvoid.protovia.processor.model.EnumModel;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * Unit tests for {@link JsonNames}.
 *
 * @author Rawvoid
 */
class JsonNamesTest {

    @Test
    void enumHelperNamesUseInjectiveSanitizedFqn() {
        EnumModel a = EnumModel.builder().typeName("com.a.Status").build();
        EnumModel b = EnumModel.builder().typeName("com.b.Status").build();

        assertEquals("_enumName_com_a_Status", JsonNames.enumJsonNameOf(a));
        assertEquals("_readEnum_com_a_Status", JsonNames.enumJsonRead(a));
        assertEquals("_writeEnum_com_a_Status", JsonNames.enumJsonWrite(a));
        assertEquals("_enumName_com_b_Status", JsonNames.enumJsonNameOf(b));
        assertEquals("_readEnum_com_b_Status", JsonNames.enumJsonRead(b));
        assertEquals("_writeEnum_com_b_Status", JsonNames.enumJsonWrite(b));
    }

    @Test
    void enumConstFieldIsInjectiveAcrossEnumAndConstantBoundaries() {
        EnumModel lower = EnumModel.builder().typeName("com.a.status").build();
        EnumModel nested = EnumModel.builder().typeName("com.a.status.X").build();

        String first = JsonNames.enumConstField(lower, "X_Y");
        String second = JsonNames.enumConstField(nested, "Y");
        assertEquals("ENUM_com_a_status_X_0Y", first);
        assertEquals("ENUM_com_a_status_X_Y", second);
        assertNotEquals(first, second);
    }

    @Test
    void mapAndRepeatedHelperNamesAreKeyedByFieldNumber() {
        FieldModel lower = FieldModel.builder().number(1).name("foo").build();
        FieldModel upper = FieldModel.builder().number(2).name("Foo").build();

        assertEquals("_writeMap_1", JsonNames.mapWrite(lower));
        assertEquals("_writeMap_2", JsonNames.mapWrite(upper));
        assertEquals("_readMap_1", JsonNames.mapRead(lower));
        assertEquals("_readMap_2", JsonNames.mapRead(upper));
        assertEquals("_readRepeated_1", JsonNames.repeatedRead(lower));
        assertEquals("_readRepeated_2", JsonNames.repeatedRead(upper));
    }
}

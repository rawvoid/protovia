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

import io.github.rawvoid.protovia.processor.model.EnumModel;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Unit tests for {@link WireNames}.
 *
 * @author Rawvoid
 */
class WireNamesTest {

    @Test
    void tagAndOneofConstantNamesFollowWireConventions() {
        assertEquals("TAG_1", WireNames.tagConstant(1));
        assertEquals("TAG_16_PACKED", WireNames.packedTagConstant(16));
        assertEquals("TAG_16_LE", WireNames.twoByteLeConstant("TAG_16"));
        assertEquals("TAG_16_PACKED_LE", WireNames.twoByteLeConstant("TAG_16_PACKED"));
        assertEquals("ONEOF_ENUMS_10", WireNames.oneofEnumConst(10));
        assertEquals("ONEOF_ENUMS_10_EX_12", WireNames.oneofEnumExcludedConst(10, 12));
    }

    @Test
    void fieldHelperNamesAreKeyedByFieldNumber() {
        FieldModel lower = FieldModel.builder().number(1).name("foo").build();
        FieldModel upper = FieldModel.builder().number(2).name("Foo").build();

        assertEquals("_packedSize_1", WireNames.packedSizeOf(lower));
        assertEquals("_packedSize_2", WireNames.packedSizeOf(upper));
        assertEquals("_sizeList_1", WireNames.unpackedListSize(lower));
        assertEquals("_writeList_2", WireNames.unpackedListWrite(upper));
        assertEquals("_sizeMapEntry_1", WireNames.mapEntrySizeOf(lower));
        assertEquals("_sizeMapEntry_2", WireNames.mapEntrySizeOf(upper));
        assertEquals("_writeMapEntry_1", WireNames.mapEntryWrite(lower));
        assertEquals("_writeMapEntry_2", WireNames.mapEntryWrite(upper));
        assertEquals("_readMapEntry_1", WireNames.mapEntryRead(lower));
        assertEquals("_readMapEntry_2", WireNames.mapEntryRead(upper));
    }

    @Test
    void enumFromUsesInjectiveSanitizedFqn() {
        EnumModel a = EnumModel.builder().typeName("com.a.Status").build();
        EnumModel b = EnumModel.builder().typeName("com.b.Status").build();

        assertEquals("_enumFrom_com_a_Status", WireNames.enumFrom(a));
        assertEquals("_enumFrom_com_b_Status", WireNames.enumFrom(b));
    }
}

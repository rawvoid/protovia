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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * @author Rawvoid
 */
class NamesTest {

    @Test
    void safeLocalAlwaysPrefixesWithFUnderscore() {
        assertEquals("f_name", Names.safeLocal("name"));
        assertEquals("f_size", Names.safeLocal("size"));
        assertEquals("f_value", Names.safeLocal("value"));
        assertEquals("f_msg", Names.safeLocal("msg"));
        assertEquals("f_cache", Names.safeLocal("cache"));
        assertEquals("f_writer", Names.safeLocal("writer"));
        assertEquals("f_reader", Names.safeLocal("reader"));
        assertEquals("f_existing", Names.safeLocal("existing"));
        assertEquals("f_tag", Names.safeLocal("tag"));
        assertEquals("f_builder", Names.safeLocal("builder"));
        assertEquals("f__n", Names.safeLocal("_n"));
        assertEquals("f__sz_1", Names.safeLocal("_sz_1"));
        assertEquals("f_f_size", Names.safeLocal("f_size"));
        assertEquals("f_class", Names.safeLocal("class"));
    }

    @Test
    void fieldHelperNamesAreKeyedByFieldNumber() {
        FieldModel lower = FieldModel.builder().number(1).name("foo").build();
        FieldModel upper = FieldModel.builder().number(2).name("Foo").build();

        assertEquals("_packedSize_1", Names.packedSizeOf(lower));
        assertEquals("_packedSize_2", Names.packedSizeOf(upper));
        assertEquals("_sizeList_1", Names.unpackedListSize(lower));
        assertEquals("_writeList_2", Names.unpackedListWrite(upper));
        assertEquals("_sizeMapEntry_1", Names.mapEntrySizeOf(lower));
        assertEquals("_sizeMapEntry_2", Names.mapEntrySizeOf(upper));
        assertEquals("_writeMapEntry_1", Names.mapEntryWrite(lower));
        assertEquals("_writeMapEntry_2", Names.mapEntryWrite(upper));
        assertEquals("_readMapEntry_1", Names.mapEntryRead(lower));
        assertEquals("_readMapEntry_2", Names.mapEntryRead(upper));
    }

    @Test
    void sanitizeFqnIsInjectiveAcrossPackagesAndUnderscores() {
        assertEquals("com_a_Status", Names.sanitizeFqn("com.a.Status"));
        assertEquals("com_b_Status", Names.sanitizeFqn("com.b.Status"));
        assertNotEquals(Names.sanitizeFqn("a_b.E"), Names.sanitizeFqn("a.b_E"));
        assertNotEquals(Names.sanitizeFqn("a.b_c.E"), Names.sanitizeFqn("a.b.c_E"));
        assertNotEquals(Names.sanitizeFqn("a_.E"), Names.sanitizeFqn("a._E"));
        assertNotEquals(Names.sanitizeFqn("a.u.E"), Names.sanitizeFqn("a_.E"));
        assertNotEquals(Names.sanitizeFqn("a_0.E"), Names.sanitizeFqn("a_.E"));
        assertNotEquals(Names.sanitizeFqn("a__b.E"), Names.sanitizeFqn("a_b.E"));

        EnumModel a = EnumModel.builder().typeName("com.a.Status").build();
        EnumModel b = EnumModel.builder().typeName("com.b.Status").build();
        assertEquals("_enumNumber_com_a_Status", Names.enumNumberOf(a));
        assertEquals("_enumFrom_com_a_Status", Names.enumFrom(a));
        assertEquals("_enumNumber_com_b_Status", Names.enumNumberOf(b));
        assertEquals("_enumFrom_com_b_Status", Names.enumFrom(b));
        assertEquals("_enumName_com_a_Status", Names.enumJsonNameOf(a));
        assertEquals("_readEnum_com_a_Status", Names.enumJsonRead(a));
        assertEquals("_writeEnum_com_a_Status", Names.enumJsonWrite(a));
        assertEquals("_enumName_com_b_Status", Names.enumJsonNameOf(b));
        assertEquals("_readEnum_com_b_Status", Names.enumJsonRead(b));
        assertEquals("_writeEnum_com_b_Status", Names.enumJsonWrite(b));
    }

    @Test
    void enumConstFieldIsInjectiveAcrossEnumAndConstantBoundaries() {
        EnumModel lower = EnumModel.builder().typeName("com.a.status").build();
        EnumModel nested = EnumModel.builder().typeName("com.a.status.X").build();

        String first = Names.enumConstField(lower, "X_Y");
        String second = Names.enumConstField(nested, "Y");
        assertEquals("ENUM_com_a_status_X_0Y", first);
        assertEquals("ENUM_com_a_status_X_Y", second);
        assertNotEquals(first, second);
    }

    @Test
    void jsonMapHelperNamesAreKeyedByFieldNumber() {
        FieldModel lower = FieldModel.builder().number(1).name("foo").build();
        FieldModel upper = FieldModel.builder().number(2).name("Foo").build();

        assertEquals("_writeMap_1", Names.jsonMapWrite(lower));
        assertEquals("_writeMap_2", Names.jsonMapWrite(upper));
        assertEquals("_readMap_1", Names.jsonMapRead(lower));
        assertEquals("_readMap_2", Names.jsonMapRead(upper));
    }

    @Test
    void rewriteReceiverRewritesInheritedCast() {
        assertEquals("((demo.Base) msg).id",
            Names.rewriteReceiver("((demo.Base) value).id", "id", "msg"));
        assertEquals("((value.Base) msg).id",
            Names.rewriteReceiver("((value.Base) value).id", "id", "msg"));
        assertEquals("((value) msg).id",
            Names.rewriteReceiver("((value) value).id", "id", "msg"));
        assertEquals("((value.PageResult<value.Item>) msg).items",
            Names.rewriteReceiver("((value.PageResult<value.Item>) value).items", "items", "msg"));
    }

    @Test
    void rewriteReceiverRewritesSimpleAccess() {
        assertEquals("msg.getId()", Names.rewriteReceiver("value.getId()", "id", "msg"));
        assertEquals("msg.id", Names.rewriteReceiver("value.id", "id", "msg"));
        assertEquals("msg.id", Names.rewriteReceiver(null, "id", "msg"));
    }
}

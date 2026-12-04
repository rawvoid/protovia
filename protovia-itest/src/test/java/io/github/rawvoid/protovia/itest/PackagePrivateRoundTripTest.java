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

package io.github.rawvoid.protovia.itest;

import io.github.rawvoid.protovia.Protovia;
import io.github.rawvoid.protovia.adapter.LocalDateEpochDayAdapter;
import io.github.rawvoid.protovia.annotation.ProtoCreator;
import io.github.rawvoid.protovia.annotation.ProtoEnum;
import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
import io.github.rawvoid.protovia.annotation.ProtoField;
import io.github.rawvoid.protovia.annotation.ProtoMessage;
import io.github.rawvoid.protovia.annotation.ProtoOneof;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * End-to-end tests proving generated codecs live in the entity's own package
 * and access package-private entities, members, constructors, mixins, enums, and oneofs.
 *
 * @author Rawvoid
 */
class PackagePrivateRoundTripTest {

    @ProtoEnum
    enum LocalKind {
        @ProtoEnumValue(0) UNKNOWN,
        @ProtoEnumValue(1) PRIMARY
    }

    static class LocalBase {
        @ProtoField(number = 1)
        String id;
    }

    sealed interface LocalChoice permits LocalText, LocalCode {
    }

    record LocalText(String value) implements LocalChoice {
    }

    record LocalCode(int value) implements LocalChoice {
    }

    @ProtoMessage
    static class LocalPojo extends LocalBase {
        @ProtoField(number = 2)
        private int count;

        @ProtoField(number = 3)
        LocalKind kind;

        @ProtoField(number = 4, adapter = LocalDateEpochDayAdapter.class)
        LocalDate day;

        @ProtoOneof({
            @ProtoOneof.Case(number = 10, of = LocalText.class),
            @ProtoOneof.Case(number = 11, of = LocalCode.class)
        })
        LocalChoice choice;

        LocalPojo() {
        }

        int getCount() {
            return count;
        }

        void setCount(int count) {
            this.count = count;
        }
    }

    @ProtoMessage
    record LocalRecord(
        @ProtoField(number = 1) String name,
        @ProtoField(number = 2) LocalImmutable nested) {
    }

    @ProtoMessage
    static final class LocalImmutable {
        @ProtoField(number = 1)
        final int x;

        @ProtoField(number = 2)
        private final String label;

        @ProtoCreator
        LocalImmutable(int x, String label) {
            this.x = x;
            this.label = label;
        }

        String getLabel() {
            return label;
        }

        @Override
        public boolean equals(Object obj) {
            return obj instanceof LocalImmutable other
                && x == other.x
                && Objects.equals(label, other.label);
        }

        @Override
        public int hashCode() {
            return Objects.hash(x, label);
        }
    }

    @Test
    void packagePrivatePojoMixinOneofAndAdapterRoundTrip() {
        assertSame(
            PackagePrivateRoundTripTest$LocalPojoProtoCodec.INSTANCE,
            Protovia.codec(LocalPojo.class));

        LocalPojo pojo = new LocalPojo();
        pojo.id = "abc";
        pojo.setCount(7);
        pojo.kind = LocalKind.PRIMARY;
        pojo.day = LocalDate.of(2026, 12, 3);
        pojo.choice = new LocalText("hello");

        byte[] bytes = Protovia.toBytes(pojo);
        LocalPojo back = Protovia.fromBytes(bytes, LocalPojo.class);

        assertEquals("abc", back.id);
        assertEquals(7, back.getCount());
        assertEquals(LocalKind.PRIMARY, back.kind);
        assertEquals(LocalDate.of(2026, 12, 3), back.day);
        assertEquals(new LocalText("hello"), back.choice);

        LocalPojo patch = new LocalPojo();
        patch.choice = new LocalCode(42);
        LocalPojo merged = Protovia.mergeFrom(Protovia.toBytes(patch), back);
        assertSame(back, merged);
        assertEquals("abc", merged.id);
        assertEquals(new LocalCode(42), merged.choice);
    }

    @Test
    void packagePrivateRecordAndImmutableRoundTrip() {
        assertSame(
            PackagePrivateRoundTripTest$LocalRecordProtoCodec.INSTANCE,
            Protovia.codec(LocalRecord.class));
        assertSame(
            PackagePrivateRoundTripTest$LocalImmutableProtoCodec.INSTANCE,
            Protovia.codec(LocalImmutable.class));

        LocalRecord original = new LocalRecord("rec", new LocalImmutable(9, "tag"));
        byte[] bytes = Protovia.toBytes(original);
        LocalRecord back = Protovia.fromBytes(bytes, LocalRecord.class);
        assertEquals(original, back);
    }
}

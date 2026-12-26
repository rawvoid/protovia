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

package io.github.rawvoid.protovia.json;

import io.github.rawvoid.protovia.ProtoLimits;
import io.github.rawvoid.protovia.codec.ProtoCodec;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link JsonOptions}.
 *
 * @author Rawvoid
 */
public class JsonOptionsTest {

    private static final ProtoCodec<SampleItem> SAMPLE_PROTO_CODEC = new ProtoCodec<>() {
        @Override
        public Class<SampleItem> type() {
            return SampleItem.class;
        }

        @Override
        public int computeSize(SampleItem value) {
            return 0;
        }

        @Override
        public void writeTo(ProtoWriter writer, SampleItem value) {
        }

        @Override
        public SampleItem readFrom(ProtoReader reader) {
            return new SampleItem("", 0);
        }
    };

    private static final JsonTypeRegistry SAMPLE_REGISTRY = JsonTypeRegistry.builder()
        .add(SAMPLE_PROTO_CODEC, SampleItemCodec.INSTANCE)
        .build();

    @Test
    void jsonOptionsDefaultsBuilderAndToBuilder() {
        JsonOptions d = JsonOptions.DEFAULT;
        assertSame(ProtoLimits.DEFAULT, d.limits());
        assertFalse(d.includingDefaultValues());
        assertFalse(d.preservingProtoFieldNames());
        assertFalse(d.printingEnumsAsInts());
        assertFalse(d.ignoringUnknownFields());
        assertFalse(d.prettyPrint());
        assertFalse(d.sortingMapKeys());
        assertSame(JsonTypeRegistry.EMPTY, d.typeRegistry());

        assertSame(d, JsonOptions.builder().build());
        assertSame(d, d.toBuilder().build());

        ProtoLimits customLimits = ProtoLimits.of(2048, 12);
        JsonOptions allCustom = JsonOptions.builder()
            .limits(customLimits)
            .includingDefaultValues(true)
            .preservingProtoFieldNames(true)
            .printingEnumsAsInts(true)
            .ignoringUnknownFields(true)
            .prettyPrint(true)
            .sortingMapKeys(true)
            .typeRegistry(SAMPLE_REGISTRY)
            .build();

        assertEquals(customLimits, allCustom.limits());
        assertTrue(allCustom.includingDefaultValues());
        assertTrue(allCustom.preservingProtoFieldNames());
        assertTrue(allCustom.printingEnumsAsInts());
        assertTrue(allCustom.ignoringUnknownFields());
        assertTrue(allCustom.prettyPrint());
        assertTrue(allCustom.sortingMapKeys());
        assertEquals(SAMPLE_REGISTRY, allCustom.typeRegistry());

        JsonOptions roundTripped = allCustom.toBuilder().build();
        assertNotSame(allCustom, roundTripped);
        assertEquals(allCustom, roundTripped);
        assertEquals(allCustom.hashCode(), roundTripped.hashCode());

        // Partial modification via toBuilder leaves all other fields intact.
        JsonOptions modified = allCustom.toBuilder()
            .limits(512, 8)
            .prettyPrint(false)
            .build();
        assertEquals(ProtoLimits.of(512, 8), modified.limits());
        assertFalse(modified.prettyPrint());
        assertTrue(modified.includingDefaultValues());
        assertTrue(modified.preservingProtoFieldNames());
        assertTrue(modified.printingEnumsAsInts());
        assertTrue(modified.ignoringUnknownFields());
        assertTrue(modified.sortingMapKeys());
        assertEquals(SAMPLE_REGISTRY, modified.typeRegistry());
    }

    @Test
    void jsonOptionsWithersReturnThisWhenUnchangedAndDefaultWhenReverted() {
        JsonOptions d = JsonOptions.DEFAULT;
        assertSame(d, d.withLimits(ProtoLimits.DEFAULT));
        assertSame(d, d.withLimits(ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE, ProtoLimits.DEFAULT_MAX_DEPTH));
        assertSame(d, d.withIncludingDefaultValues(false));
        assertSame(d, d.withPreservingProtoFieldNames(false));
        assertSame(d, d.withPrintingEnumsAsInts(false));
        assertSame(d, d.withIgnoringUnknownFields(false));
        assertSame(d, d.withPrettyPrint(false));
        assertSame(d, d.withSortingMapKeys(false));
        assertSame(d, d.withTypeRegistry(JsonTypeRegistry.EMPTY));

        ProtoLimits customLimits = ProtoLimits.of(1024, 16);
        JsonOptions custom = d
            .withLimits(customLimits)
            .withIncludingDefaultValues(true)
            .withPreservingProtoFieldNames(true)
            .withPrintingEnumsAsInts(true)
            .withIgnoringUnknownFields(true)
            .withPrettyPrint(true)
            .withSortingMapKeys(true)
            .withTypeRegistry(SAMPLE_REGISTRY);

        assertSame(custom, custom.withLimits(customLimits));
        assertSame(custom, custom.withLimits(ProtoLimits.of(1024, 16)));
        assertSame(custom, custom.withLimits(1024, 16));
        assertSame(custom, custom.withIncludingDefaultValues(true));
        assertSame(custom, custom.withPreservingProtoFieldNames(true));
        assertSame(custom, custom.withPrintingEnumsAsInts(true));
        assertSame(custom, custom.withIgnoringUnknownFields(true));
        assertSame(custom, custom.withPrettyPrint(true));
        assertSame(custom, custom.withSortingMapKeys(true));
        assertSame(custom, custom.withTypeRegistry(SAMPLE_REGISTRY));

        // Reverting each field individually from single-field variants returns DEFAULT.
        assertSame(d, d.withLimits(1024, 16).withLimits(ProtoLimits.DEFAULT));
        assertSame(d, d.withIncludingDefaultValues(true).withIncludingDefaultValues(false));
        assertSame(d, d.withPreservingProtoFieldNames(true).withPreservingProtoFieldNames(false));
        assertSame(d, d.withPrintingEnumsAsInts(true).withPrintingEnumsAsInts(false));
        assertSame(d, d.withIgnoringUnknownFields(true).withIgnoringUnknownFields(false));
        assertSame(d, d.withPrettyPrint(true).withPrettyPrint(false));
        assertSame(d, d.withSortingMapKeys(true).withSortingMapKeys(false));
        assertSame(d, d.withTypeRegistry(SAMPLE_REGISTRY).withTypeRegistry(JsonTypeRegistry.EMPTY));

        // Reverting all 8 fields back to defaults returns DEFAULT singleton.
        JsonOptions reverted = custom
            .withLimits(ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE, ProtoLimits.DEFAULT_MAX_DEPTH)
            .withIncludingDefaultValues(false)
            .withPreservingProtoFieldNames(false)
            .withPrintingEnumsAsInts(false)
            .withIgnoringUnknownFields(false)
            .withPrettyPrint(false)
            .withSortingMapKeys(false)
            .withTypeRegistry(JsonTypeRegistry.EMPTY);
        assertSame(d, reverted);
    }

    @Test
    void jsonOptionsValidationAndStructuralEquality() {
        assertThrows(NullPointerException.class, () -> JsonOptions.DEFAULT.withLimits(null));
        assertThrows(NullPointerException.class, () -> JsonOptions.DEFAULT.withTypeRegistry(null));
        assertThrows(NullPointerException.class, () -> JsonOptions.builder().limits(null));
        assertThrows(NullPointerException.class, () -> JsonOptions.builder().typeRegistry(null));
        assertThrows(IllegalArgumentException.class, () -> JsonOptions.DEFAULT.withLimits(0, 10));
        assertThrows(IllegalArgumentException.class, () -> JsonOptions.DEFAULT.withLimits(10, 0));
        assertThrows(IllegalArgumentException.class, () -> JsonOptions.builder().limits(-1, 10));
        assertThrows(IllegalArgumentException.class, () -> JsonOptions.builder().limits(10, -1));

        JsonOptions d = JsonOptions.DEFAULT;
        assertNotEquals(null, d);
        assertNotEquals("JsonOptions", d);
        assertNotEquals(d, d.withLimits(1024, 16));
        assertNotEquals(d, d.withIncludingDefaultValues(true));
        assertNotEquals(d, d.withPreservingProtoFieldNames(true));
        assertNotEquals(d, d.withPrintingEnumsAsInts(true));
        assertNotEquals(d, d.withIgnoringUnknownFields(true));
        assertNotEquals(d, d.withPrettyPrint(true));
        assertNotEquals(d, d.withSortingMapKeys(true));
        assertNotEquals(d, d.withTypeRegistry(SAMPLE_REGISTRY));

        JsonOptions opts = d.withLimits(256, 8).withPrettyPrint(true).withTypeRegistry(SAMPLE_REGISTRY);
        JsonOptions same = JsonOptions.builder()
            .limits(256, 8)
            .prettyPrint(true)
            .typeRegistry(SAMPLE_REGISTRY)
            .build();
        assertEquals(opts, same);
        assertEquals(opts.hashCode(), same.hashCode());
        assertEquals(
            "JsonOptions{limits=ProtoLimits{maxMessageSize=256, maxDepth=8}"
                + ", includingDefaultValues=false"
                + ", preservingProtoFieldNames=false"
                + ", printingEnumsAsInts=false"
                + ", ignoringUnknownFields=false"
                + ", prettyPrint=true"
                + ", sortingMapKeys=false"
                + ", typeRegistry=" + SAMPLE_REGISTRY + "}",
            opts.toString());
    }
}

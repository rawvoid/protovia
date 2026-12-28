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
import io.github.rawvoid.protovia.ProtoCodec;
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
        assertFalse(d.includeDefaultValues());
        assertFalse(d.preserveProtoFieldNames());
        assertFalse(d.printEnumsAsInts());
        assertFalse(d.ignoreUnknownFields());
        assertFalse(d.prettyPrint());
        assertFalse(d.sortMapKeys());
        assertSame(JsonTypeRegistry.EMPTY, d.typeRegistry());

        assertSame(d, JsonOptions.builder().build());
        assertSame(d, d.toBuilder().build());

        ProtoLimits customLimits = ProtoLimits.of(2048, 12);
        JsonOptions allCustom = JsonOptions.builder()
            .limits(customLimits)
            .includeDefaultValues(true)
            .preserveProtoFieldNames(true)
            .printEnumsAsInts(true)
            .ignoreUnknownFields(true)
            .prettyPrint(true)
            .sortMapKeys(true)
            .typeRegistry(SAMPLE_REGISTRY)
            .build();

        assertEquals(customLimits, allCustom.limits());
        assertTrue(allCustom.includeDefaultValues());
        assertTrue(allCustom.preserveProtoFieldNames());
        assertTrue(allCustom.printEnumsAsInts());
        assertTrue(allCustom.ignoreUnknownFields());
        assertTrue(allCustom.prettyPrint());
        assertTrue(allCustom.sortMapKeys());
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
        assertTrue(modified.includeDefaultValues());
        assertTrue(modified.preserveProtoFieldNames());
        assertTrue(modified.printEnumsAsInts());
        assertTrue(modified.ignoreUnknownFields());
        assertTrue(modified.sortMapKeys());
        assertEquals(SAMPLE_REGISTRY, modified.typeRegistry());
    }

    @Test
    void jsonOptionsWithersReturnThisWhenUnchangedAndDefaultWhenReverted() {
        JsonOptions d = JsonOptions.DEFAULT;
        assertSame(d, d.withLimits(ProtoLimits.DEFAULT));
        assertSame(d, d.withLimits(ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE, ProtoLimits.DEFAULT_MAX_DEPTH));
        assertSame(d, d.withIncludeDefaultValues(false));
        assertSame(d, d.withPreserveProtoFieldNames(false));
        assertSame(d, d.withPrintEnumsAsInts(false));
        assertSame(d, d.withIgnoreUnknownFields(false));
        assertSame(d, d.withPrettyPrint(false));
        assertSame(d, d.withSortMapKeys(false));
        assertSame(d, d.withTypeRegistry(JsonTypeRegistry.EMPTY));

        ProtoLimits customLimits = ProtoLimits.of(1024, 16);
        JsonOptions custom = d
            .withLimits(customLimits)
            .withIncludeDefaultValues(true)
            .withPreserveProtoFieldNames(true)
            .withPrintEnumsAsInts(true)
            .withIgnoreUnknownFields(true)
            .withPrettyPrint(true)
            .withSortMapKeys(true)
            .withTypeRegistry(SAMPLE_REGISTRY);

        assertSame(custom, custom.withLimits(customLimits));
        assertSame(custom, custom.withLimits(ProtoLimits.of(1024, 16)));
        assertSame(custom, custom.withLimits(1024, 16));
        assertSame(custom, custom.withIncludeDefaultValues(true));
        assertSame(custom, custom.withPreserveProtoFieldNames(true));
        assertSame(custom, custom.withPrintEnumsAsInts(true));
        assertSame(custom, custom.withIgnoreUnknownFields(true));
        assertSame(custom, custom.withPrettyPrint(true));
        assertSame(custom, custom.withSortMapKeys(true));
        assertSame(custom, custom.withTypeRegistry(SAMPLE_REGISTRY));

        // Reverting each field individually from single-field variants returns DEFAULT.
        assertSame(d, d.withLimits(1024, 16).withLimits(ProtoLimits.DEFAULT));
        assertSame(d, d.withIncludeDefaultValues(true).withIncludeDefaultValues(false));
        assertSame(d, d.withPreserveProtoFieldNames(true).withPreserveProtoFieldNames(false));
        assertSame(d, d.withPrintEnumsAsInts(true).withPrintEnumsAsInts(false));
        assertSame(d, d.withIgnoreUnknownFields(true).withIgnoreUnknownFields(false));
        assertSame(d, d.withPrettyPrint(true).withPrettyPrint(false));
        assertSame(d, d.withSortMapKeys(true).withSortMapKeys(false));
        assertSame(d, d.withTypeRegistry(SAMPLE_REGISTRY).withTypeRegistry(JsonTypeRegistry.EMPTY));

        // Reverting all 8 fields back to defaults returns DEFAULT singleton.
        JsonOptions reverted = custom
            .withLimits(ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE, ProtoLimits.DEFAULT_MAX_DEPTH)
            .withIncludeDefaultValues(false)
            .withPreserveProtoFieldNames(false)
            .withPrintEnumsAsInts(false)
            .withIgnoreUnknownFields(false)
            .withPrettyPrint(false)
            .withSortMapKeys(false)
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
        assertNotEquals(d, d.withIncludeDefaultValues(true));
        assertNotEquals(d, d.withPreserveProtoFieldNames(true));
        assertNotEquals(d, d.withPrintEnumsAsInts(true));
        assertNotEquals(d, d.withIgnoreUnknownFields(true));
        assertNotEquals(d, d.withPrettyPrint(true));
        assertNotEquals(d, d.withSortMapKeys(true));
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
                + ", includeDefaultValues=false"
                + ", preserveProtoFieldNames=false"
                + ", printEnumsAsInts=false"
                + ", ignoreUnknownFields=false"
                + ", prettyPrint=true"
                + ", sortMapKeys=false"
                + ", typeRegistry=" + SAMPLE_REGISTRY + "}",
            opts.toString());
    }
}

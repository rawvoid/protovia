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

import io.github.rawvoid.protovia.ProtoAny;
import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.ProtoLimits;
import io.github.rawvoid.protovia.codec.ProtoCodec;
import io.github.rawvoid.protovia.json.io.JsonReader;
import io.github.rawvoid.protovia.json.io.JsonWriter;
import io.github.rawvoid.protovia.json.runtime.JsonCodecLookup;
import io.github.rawvoid.protovia.json.wkt.AnyJsonCodec;
import io.github.rawvoid.protovia.json.wkt.DurationJsonCodec;
import io.github.rawvoid.protovia.json.wkt.TimestampJsonCodec;
import io.github.rawvoid.protovia.json.wkt.WrapperJsonCodecs;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import io.github.rawvoid.protovia.wkt.BoolValue;
import io.github.rawvoid.protovia.wkt.BytesValue;
import io.github.rawvoid.protovia.wkt.DoubleValue;
import io.github.rawvoid.protovia.wkt.FloatValue;
import io.github.rawvoid.protovia.wkt.Int32Value;
import io.github.rawvoid.protovia.wkt.Int64Value;
import io.github.rawvoid.protovia.wkt.StringValue;
import io.github.rawvoid.protovia.wkt.UInt32Value;
import io.github.rawvoid.protovia.wkt.UInt64Value;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link JsonOptions}, {@link JsonCodec}, {@link ConfiguredJsonCodec},
 * {@link JsonCodecOperations}, {@link ProtoviaJson}, and {@link JsonCodecLookup}.
 *
 * @author Rawvoid
 */
public class JsonCodecAndFacadeTest {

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

    private static final Map<Class<?>, JsonCodec<?>> EXPECTED_BUILTINS = Map.ofEntries(
        Map.entry(Instant.class, TimestampJsonCodec.INSTANCE),
        Map.entry(Duration.class, DurationJsonCodec.INSTANCE),
        Map.entry(ProtoAny.class, AnyJsonCodec.INSTANCE),
        Map.entry(DoubleValue.class, WrapperJsonCodecs.DOUBLE),
        Map.entry(FloatValue.class, WrapperJsonCodecs.FLOAT),
        Map.entry(Int64Value.class, WrapperJsonCodecs.INT64),
        Map.entry(UInt64Value.class, WrapperJsonCodecs.UINT64),
        Map.entry(Int32Value.class, WrapperJsonCodecs.INT32),
        Map.entry(UInt32Value.class, WrapperJsonCodecs.UINT32),
        Map.entry(BoolValue.class, WrapperJsonCodecs.BOOL),
        Map.entry(StringValue.class, WrapperJsonCodecs.STRING),
        Map.entry(BytesValue.class, WrapperJsonCodecs.BYTES)
    );

    @BeforeEach
    void clearBefore() {
        JsonCodecLookup.clear();
    }

    @AfterEach
    void clearAfter() {
        JsonCodecLookup.clear();
    }

    // ---- 1. JsonOptions ----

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

    // ---- 2. JsonCodec & ConfiguredJsonCodec ----

    @Test
    void customCodecMetadataForPackagedNestedUnnamedAndOverridden() {
        SampleItemCodec packaged = SampleItemCodec.INSTANCE;
        assertEquals(JsonCodecAndFacadeTest.class.getPackageName() + ".SampleItem", packaged.protoFullName());
        assertFalse(packaged.hasSpecialJsonMapping());

        JsonCodec<NestedHolder.Child> nested = new JsonCodec<>() {
            @Override
            public Class<NestedHolder.Child> type() {
                return NestedHolder.Child.class;
            }

            @Override
            public void writeTo(JsonWriter writer, NestedHolder.Child value) {
                writer.beginObject();
                writer.endObject();
            }

            @Override
            public NestedHolder.Child readFrom(JsonReader reader) {
                reader.beginObject();
                reader.endObject();
                return new NestedHolder.Child();
            }
        };
        assertEquals(JsonCodecAndFacadeTest.class.getPackageName() + ".Child", nested.protoFullName());
        assertFalse(nested.hasSpecialJsonMapping());

        Class<?> unnamedClass = loadUnnamedPackageClass("BareMessage");
        assertTrue(unnamedClass.getPackageName().isEmpty());
        @SuppressWarnings("unchecked")
        Class<Object> bareType = (Class<Object>) unnamedClass;
        JsonCodec<Object> unnamed = new JsonCodec<>() {
            @Override
            public Class<Object> type() {
                return bareType;
            }

            @Override
            public void writeTo(JsonWriter writer, Object value) {
                writer.beginObject();
                writer.endObject();
            }

            @Override
            public Object readFrom(JsonReader reader) {
                throw new UnsupportedOperationException();
            }
        };
        assertEquals("BareMessage", unnamed.protoFullName());

        JsonCodec<SampleItem> overridden = new JsonCodec<>() {
            @Override
            public Class<SampleItem> type() {
                return SampleItem.class;
            }

            @Override
            public String protoFullName() {
                return "acme.v1.CustomSample";
            }

            @Override
            public boolean hasSpecialJsonMapping() {
                return true;
            }

            @Override
            public void writeTo(JsonWriter writer, SampleItem value) {
                SampleItemCodec.INSTANCE.writeTo(writer, value);
            }

            @Override
            public SampleItem readFrom(JsonReader reader) {
                return SampleItemCodec.INSTANCE.readFrom(reader);
            }
        };
        assertEquals("acme.v1.CustomSample", overridden.protoFullName());
        assertTrue(overridden.hasSpecialJsonMapping());

        JsonCodec<SampleItem> nullType = new JsonCodec<>() {
            @Override
            public Class<SampleItem> type() {
                return null;
            }

            @Override
            public void writeTo(JsonWriter writer, SampleItem value) {
            }

            @Override
            public SampleItem readFrom(JsonReader reader) {
                return new SampleItem("", 0);
            }
        };
        assertThrows(NullPointerException.class, nullType::protoFullName);
        assertThrows(NullPointerException.class, () -> new JsonCodec<SampleItem>(null) {
            @Override
            public Class<SampleItem> type() {
                return SampleItem.class;
            }

            @Override
            public void writeTo(JsonWriter writer, SampleItem value) {
            }

            @Override
            public SampleItem readFrom(JsonReader reader) {
                return new SampleItem("", 0);
            }
        });
    }

    @Test
    void withOptionsWrappingFlatUnwrappingAndForwarding() {
        JsonCodec<SampleItem> root = new JsonCodec<>() {
            @Override
            public Class<SampleItem> type() {
                return SampleItem.class;
            }

            @Override
            public String protoFullName() {
                return "acme.v2.ForwardedSample";
            }

            @Override
            public boolean hasSpecialJsonMapping() {
                return true;
            }

            @Override
            public void writeTo(JsonWriter writer, SampleItem value) {
                SampleItemCodec.INSTANCE.writeTo(writer, value);
            }

            @Override
            public SampleItem readFrom(JsonReader reader) {
                return SampleItemCodec.INSTANCE.readFrom(reader);
            }

            @Override
            public String toString() {
                return "RootSampleCodec";
            }
        };

        assertSame(root, root.withOptions(JsonOptions.DEFAULT));

        JsonOptions pretty = JsonOptions.DEFAULT.withPrettyPrint(true);
        JsonOptions snakeAndDefaults = JsonOptions.DEFAULT
            .withPreservingProtoFieldNames(true)
            .withIncludingDefaultValues(true);

        JsonCodec<SampleItem> wrapped1 = root.withOptions(pretty);
        assertNotSame(root, wrapped1);
        assertInstanceOf(ConfiguredJsonCodec.class, wrapped1);
        assertSame(root, ((ConfiguredJsonCodec<SampleItem>) wrapped1).delegate());
        assertEquals(pretty, wrapped1.options());
        assertSame(wrapped1, wrapped1.withOptions(pretty));

        // Re-wrapping with different options stays flat (delegate is still root).
        JsonCodec<SampleItem> wrapped2 = wrapped1.withOptions(snakeAndDefaults);
        assertInstanceOf(ConfiguredJsonCodec.class, wrapped2);
        assertSame(root, ((ConfiguredJsonCodec<SampleItem>) wrapped2).delegate());
        assertEquals(snakeAndDefaults, wrapped2.options());

        // Reverting to root's options returns the exact original root codec.
        assertSame(root, wrapped1.withOptions(JsonOptions.DEFAULT));
        assertSame(root, wrapped2.withOptions(JsonOptions.DEFAULT));

        // Forwarding checks for metadata, writeTo, readFrom, and toString.
        assertSame(SampleItem.class, wrapped1.type());
        assertEquals("acme.v2.ForwardedSample", wrapped1.protoFullName());
        assertTrue(wrapped1.hasSpecialJsonMapping());
        assertEquals("ConfiguredJsonCodec{delegate=RootSampleCodec, options=" + pretty + "}", wrapped1.toString());

        SampleItem item = new SampleItem("alpha", 7);
        JsonWriter directWriter = JsonWriter.of(pretty);
        wrapped1.writeTo(directWriter, item);
        String expectedPretty = "{\n  \"itemName\": \"alpha\",\n  \"count\": 7\n}";
        assertEquals(expectedPretty, directWriter.toJsonString());
        assertEquals(item, wrapped1.readFrom(JsonReader.of(expectedPretty, pretty)));
        assertEquals(expectedPretty, wrapped1.toJson(item));
        assertEquals("{\"item_name\":\"alpha\",\"count\":7}", wrapped2.toJson(item));
        assertEquals("{\"item_name\":\"\",\"count\":0}", wrapped2.toJson(new SampleItem("", 0)));

        // Non-default base options round-trip through DEFAULT and back to base codec.
        JsonOptions baseOpts = JsonOptions.DEFAULT.withPreservingProtoFieldNames(true).withIgnoringUnknownFields(true);
        SampleItemCodec nonDefaultBase = new SampleItemCodec(baseOpts);
        assertSame(nonDefaultBase, nonDefaultBase.withOptions(baseOpts));
        JsonCodec<SampleItem> atDefault = nonDefaultBase.withOptions(JsonOptions.DEFAULT);
        assertNotSame(nonDefaultBase, atDefault);
        assertSame(JsonOptions.DEFAULT, atDefault.options());
        assertEquals("{\"itemName\":\"x\",\"count\":1}", atDefault.toJson(new SampleItem("x", 1)));
        assertEquals("{\"item_name\":\"x\",\"count\":1}", nonDefaultBase.toJson(new SampleItem("x", 1)));
        assertSame(nonDefaultBase, atDefault.withOptions(baseOpts));

        // Direct ConfiguredJsonCodec constructor rejects null delegate or options.
        assertThrows(NullPointerException.class, () -> new ConfiguredJsonCodec<>(null, pretty));
        assertThrows(NullPointerException.class, () -> new ConfiguredJsonCodec<>(root, null));
    }

    @Test
    void highLevelEncodeWriteAndFromJsonChecks() throws IOException {
        SampleItemCodec codec = SampleItemCodec.INSTANCE;
        SampleItem item = new SampleItem("café-你好", 42);
        String expectedJson = "{\"itemName\":\"café-你好\",\"count\":42}";
        byte[] expectedUtf8 = expectedJson.getBytes(StandardCharsets.UTF_8);

        assertEquals(expectedJson, codec.toJson(item));
        assertArrayEquals(expectedUtf8, codec.toUtf8Bytes(item));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        codec.write(out, item);
        assertArrayEquals(expectedUtf8, out.toByteArray());

        // Null value must fail BEFORE invoking OutputStream.write.
        AtomicBoolean wrote = new AtomicBoolean(false);
        OutputStream guardOut = new OutputStream() {
            @Override
            public void write(int b) {
                wrote.set(true);
            }

            @Override
            public void write(byte[] b, int off, int len) {
                wrote.set(true);
            }
        };
        assertThrows(NullPointerException.class, () -> codec.write(guardOut, null));
        assertFalse(wrote.get());

        // IOException from OutputStream propagates directly.
        OutputStream failingOut = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("write-boom");
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                throw new IOException("write-boom");
            }
        };
        IOException writeIo = assertThrows(IOException.class, () -> codec.write(failingOut, item));
        assertEquals("write-boom", writeIo.getMessage());

        // fromJson normal round-trip with surrounding whitespace.
        assertEquals(item, codec.fromJson("  " + expectedJson + "\n\t "));

        // Reject lone high and low surrogates with WIRE_FORMAT.
        assertEquals(ProtoException.Kind.WIRE_FORMAT,
            assertThrows(ProtoException.class, () -> codec.fromJson("{\"itemName\":\"\uD800\"}")).kind());
        assertEquals(ProtoException.Kind.WIRE_FORMAT,
            assertThrows(ProtoException.class, () -> codec.fromJson("{\"itemName\":\"\uDC00\"}")).kind());

        // Reject trailing token with WIRE_FORMAT.
        assertEquals(ProtoException.Kind.WIRE_FORMAT,
            assertThrows(ProtoException.class, () -> codec.fromJson("{\"itemName\":\"a\"} 123")).kind());
        assertEquals(ProtoException.Kind.WIRE_FORMAT,
            assertThrows(ProtoException.class, () -> codec.fromJson("{\"itemName\":\"a\"}{}")).kind());

        // Reject oversize input (multi-byte UTF-8 length exceeds cap even when char length fits).
        String multiByteJson = "{\"itemName\":\"你好\"}"; // 17 chars, 21 UTF-8 bytes
        assertTrue(multiByteJson.length() < 20);
        assertTrue(multiByteJson.getBytes(StandardCharsets.UTF_8).length > 20);
        JsonCodec<SampleItem> capped20 = codec.withOptions(JsonOptions.DEFAULT.withLimits(20, 16));
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> capped20.fromJson(multiByteJson)).kind());
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> capped20.toJson(item)).kind());
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> capped20.toUtf8Bytes(item)).kind());

        // Exact limit succeeds on decode.
        int exactLen = multiByteJson.getBytes(StandardCharsets.UTF_8).length;
        JsonCodec<SampleItem> cappedExact = codec.withOptions(JsonOptions.DEFAULT.withLimits(exactLen, 16));
        assertEquals(new SampleItem("你好", 0), cappedExact.fromJson(multiByteJson));
    }

    @Test
    void fromUtf8BytesFullSliceAndBounds() {
        SampleItemCodec codec = SampleItemCodec.INSTANCE;
        SampleItem item = new SampleItem("slice", 9);
        byte[] raw = codec.toUtf8Bytes(item);

        assertEquals(item, codec.fromUtf8Bytes(raw));

        // Slice surrounded by invalid bytes proves only [offset, offset + length) is parsed.
        byte[] padded = new byte[raw.length + 10];
        padded[0] = '{';
        padded[1] = '!';
        padded[2] = 'x';
        System.arraycopy(raw, 0, padded, 4, raw.length);
        padded[4 + raw.length] = '}';
        padded[5 + raw.length] = '?';
        assertEquals(item, codec.fromUtf8Bytes(padded, 4, raw.length));

        // Trailing token inside slice is rejected.
        byte[] trailing = "{\"itemName\":\"a\"} true".getBytes(StandardCharsets.UTF_8);
        assertEquals(ProtoException.Kind.WIRE_FORMAT,
            assertThrows(ProtoException.class, () -> codec.fromUtf8Bytes(trailing)).kind());

        // Oversize slice is rejected.
        JsonCodec<SampleItem> tiny = codec.withOptions(JsonOptions.DEFAULT.withLimits(raw.length - 1, 16));
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> tiny.fromUtf8Bytes(padded, 4, raw.length)).kind());

        // Invalid offsets / lengths throw IndexOutOfBoundsException.
        assertThrows(IndexOutOfBoundsException.class, () -> codec.fromUtf8Bytes(raw, -1, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> codec.fromUtf8Bytes(raw, 0, -1));
        assertThrows(IndexOutOfBoundsException.class, () -> codec.fromUtf8Bytes(raw, 2, raw.length));
        assertThrows(IndexOutOfBoundsException.class, () -> codec.fromUtf8Bytes(raw, raw.length + 1, 0));
    }

    @Test
    void fromByteBufferHeapDirectReadOnlyZeroMutationAndLimits() {
        SampleItemCodec codec = SampleItemCodec.INSTANCE;
        SampleItem item = new SampleItem("buf", 11);
        byte[] raw = codec.toUtf8Bytes(item);

        // 1. Plain heap buffer
        ByteBuffer heap = ByteBuffer.wrap(raw);
        assertTrue(heap.hasArray());
        assertEquals(item, codec.fromByteBuffer(heap));
        assertEquals(0, heap.position());
        assertEquals(raw.length, heap.limit());

        // 2. Sliced heap buffer with non-zero arrayOffset AND non-zero position/limit
        byte[] padded = new byte[raw.length + 14];
        System.arraycopy(raw, 0, padded, 5, raw.length);
        ByteBuffer slicedHeap = ByteBuffer.wrap(padded, 3, raw.length + 6).slice();
        assertTrue(slicedHeap.hasArray());
        assertEquals(3, slicedHeap.arrayOffset());
        slicedHeap.position(2).limit(2 + raw.length);
        assertEquals(item, codec.fromByteBuffer(slicedHeap));
        assertEquals(2, slicedHeap.position());
        assertEquals(2 + raw.length, slicedHeap.limit());

        // 3. Direct buffer with non-zero position/limit
        ByteBuffer direct = ByteBuffer.allocateDirect(raw.length + 10);
        direct.position(3);
        direct.put(raw);
        direct.limit(3 + raw.length).position(3);
        assertFalse(direct.hasArray());
        assertEquals(item, codec.fromByteBuffer(direct));
        assertEquals(3, direct.position());
        assertEquals(3 + raw.length, direct.limit());

        // 4. Read-only buffer with non-zero position/limit
        ByteBuffer readOnly = ByteBuffer.wrap(padded).asReadOnlyBuffer();
        readOnly.position(5).limit(5 + raw.length);
        assertFalse(readOnly.hasArray());
        assertEquals(item, codec.fromByteBuffer(readOnly));
        assertEquals(5, readOnly.position());
        assertEquals(5 + raw.length, readOnly.limit());

        // 5. Empty direct buffer yields WIRE_FORMAT for object codec
        ByteBuffer emptyDirect = ByteBuffer.allocateDirect(0);
        assertEquals(ProtoException.Kind.WIRE_FORMAT,
            assertThrows(ProtoException.class, () -> codec.fromByteBuffer(emptyDirect)).kind());
        assertEquals(0, emptyDirect.position());
        assertEquals(0, emptyDirect.limit());

        // 6. maxMessageSize enforced on direct, read-only, and sliced heap without mutating position/limit
        JsonCodec<SampleItem> tiny = codec.withOptions(JsonOptions.DEFAULT.withLimits(raw.length - 1, 16));
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> tiny.fromByteBuffer(direct)).kind());
        assertEquals(3, direct.position());
        assertEquals(3 + raw.length, direct.limit());

        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> tiny.fromByteBuffer(readOnly)).kind());
        assertEquals(5, readOnly.position());
        assertEquals(5 + raw.length, readOnly.limit());

        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> tiny.fromByteBuffer(slicedHeap)).kind());
        assertEquals(2, slicedHeap.position());
        assertEquals(2 + raw.length, slicedHeap.limit());

        // Exact maxMessageSize succeeds on non-heap buffer.
        JsonCodec<SampleItem> exact = codec.withOptions(JsonOptions.DEFAULT.withLimits(raw.length, 16));
        assertEquals(item, exact.fromByteBuffer(direct));
        assertEquals(3, direct.position());
        assertEquals(3 + raw.length, direct.limit());
    }

    @Test
    void readInputStreamTrickleIOExceptionAndMaxMessageSize() throws IOException {
        SampleItemCodec codec = SampleItemCodec.INSTANCE;
        SampleItem item = new SampleItem("stream-test", 55);
        byte[] raw = codec.toUtf8Bytes(item);

        // Normal read
        assertEquals(item, codec.read(new ByteArrayInputStream(raw)));

        // Trickle 1-byte-at-a-time stream
        InputStream trickle = new FilterInputStream(new ByteArrayInputStream(raw)) {
            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                return super.read(b, off, Math.min(1, len));
            }
        };
        assertEquals(item, codec.read(trickle));

        // Direct IOException propagation
        InputStream failing = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("read-boom");
            }
        };
        IOException io = assertThrows(IOException.class, () -> codec.read(failing));
        assertEquals("read-boom", io.getMessage());

        // Exact maxMessageSize succeeds; maxMessageSize - 1 fails with LIMIT_EXCEEDED
        JsonCodec<SampleItem> exact = codec.withOptions(JsonOptions.DEFAULT.withLimits(raw.length, 16));
        assertEquals(item, exact.read(new ByteArrayInputStream(raw)));

        JsonCodec<SampleItem> oneShort = codec.withOptions(JsonOptions.DEFAULT.withLimits(raw.length - 1, 16));
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> oneShort.read(new ByteArrayInputStream(raw))).kind());

        // Integer.MAX_VALUE maxMessageSize avoids max + 1 overflow and reads cleanly.
        JsonCodec<SampleItem> unbounded = codec.withOptions(
            JsonOptions.DEFAULT.withLimits(Integer.MAX_VALUE, ProtoLimits.DEFAULT_MAX_DEPTH));
        assertEquals(item, unbounded.read(new ByteArrayInputStream(raw)));
    }

    @Test
    void topLevelNullRejectedOnCustomAndAllBuiltInWktCodecs() {
        assertEquals(ProtoException.Kind.WIRE_FORMAT,
            assertThrows(ProtoException.class, () -> SampleItemCodec.INSTANCE.fromJson("null")).kind());
        assertEquals(ProtoException.Kind.WIRE_FORMAT,
            assertThrows(ProtoException.class, () -> SampleItemCodec.INSTANCE.fromJson("  null  ")).kind());

        for (Map.Entry<Class<?>, JsonCodec<?>> entry : EXPECTED_BUILTINS.entrySet()) {
            JsonCodec<?> codec = entry.getValue();
            ProtoException ex = assertThrows(
                ProtoException.class,
                () -> codec.fromJson("null"),
                "expected WIRE_FORMAT for top-level null on " + entry.getKey().getSimpleName());
            assertEquals(ProtoException.Kind.WIRE_FORMAT, ex.kind(), entry.getKey().getSimpleName());

            ProtoException padded = assertThrows(
                ProtoException.class,
                () -> codec.fromJson(" \tnull\n "),
                "expected WIRE_FORMAT for padded top-level null on " + entry.getKey().getSimpleName());
            assertEquals(ProtoException.Kind.WIRE_FORMAT, padded.kind(), entry.getKey().getSimpleName());
        }
    }

    @Test
    void nullArgumentChecksOnJsonCodecAndProtoviaJson() {
        SampleItemCodec codec = SampleItemCodec.INSTANCE;
        SampleItem item = new SampleItem("n", 1);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayInputStream in = new ByteArrayInputStream(new byte[0]);
        ByteBuffer buf = ByteBuffer.allocate(0);

        // JsonCodec
        assertThrows(NullPointerException.class, () -> codec.withOptions(null));
        assertThrows(NullPointerException.class, () -> codec.toJson(null));
        assertThrows(NullPointerException.class, () -> codec.toUtf8Bytes(null));
        assertThrows(NullPointerException.class, () -> codec.write(null, item));
        assertThrows(NullPointerException.class, () -> codec.write(out, null));
        assertThrows(NullPointerException.class, () -> codec.fromJson(null));
        assertThrows(NullPointerException.class, () -> codec.fromUtf8Bytes(null));
        assertThrows(NullPointerException.class, () -> codec.fromUtf8Bytes(null, 0, 0));
        assertThrows(NullPointerException.class, () -> codec.fromByteBuffer(null));
        assertThrows(NullPointerException.class, () -> codec.read(null));

        // ProtoviaJson
        assertThrows(NullPointerException.class, () -> ProtoviaJson.codec(null));
        assertThrows(NullPointerException.class, () -> ProtoviaJson.register(null, codec));
        assertThrows(NullPointerException.class, () -> ProtoviaJson.register(SampleItem.class, null));
        assertThrows(NullPointerException.class, () -> ProtoviaJson.unregister(null));
        assertThrows(NullPointerException.class, () -> ProtoviaJson.toJson(null));
        assertThrows(NullPointerException.class, () -> ProtoviaJson.toUtf8Bytes(null));
        assertThrows(NullPointerException.class, () -> ProtoviaJson.write(null, item));
        assertThrows(NullPointerException.class, () -> ProtoviaJson.write(out, null));
        assertThrows(NullPointerException.class, () -> ProtoviaJson.fromJson(null, SampleItem.class));
        assertThrows(NullPointerException.class, () -> ProtoviaJson.fromJson("{}", null));
        assertThrows(NullPointerException.class, () -> ProtoviaJson.fromUtf8Bytes(null, SampleItem.class));
        assertThrows(NullPointerException.class, () -> ProtoviaJson.fromUtf8Bytes(new byte[0], null));
        assertThrows(NullPointerException.class, () -> ProtoviaJson.fromUtf8Bytes(null, 0, 0, SampleItem.class));
        assertThrows(NullPointerException.class, () -> ProtoviaJson.fromUtf8Bytes(new byte[0], 0, 0, null));
        assertThrows(NullPointerException.class, () -> ProtoviaJson.fromByteBuffer(null, SampleItem.class));
        assertThrows(NullPointerException.class, () -> ProtoviaJson.fromByteBuffer(buf, null));
        assertThrows(NullPointerException.class, () -> ProtoviaJson.read(null, SampleItem.class));
        assertThrows(NullPointerException.class, () -> ProtoviaJson.read(in, null));
    }

    // ---- 3. ProtoviaJson facade & JsonCodecLookup ----

    @Test
    void allTwelveBuiltInWktCodecsResolveIdentically() {
        assertEquals(12, EXPECTED_BUILTINS.size());
        for (Map.Entry<Class<?>, JsonCodec<?>> entry : EXPECTED_BUILTINS.entrySet()) {
            Class<?> type = entry.getKey();
            JsonCodec<?> expected = entry.getValue();
            assertSame(expected, ProtoviaJson.codec(type), type.getName());
            assertSame(expected, JsonCodecLookup.get(type), type.getName());
        }
    }

    @Test
    void registerUnregisterClearAndFallbackOptionsHonored() throws IOException {
        class ThirdPartyMsg {
            final String label;

            ThirdPartyMsg(String label) {
                this.label = label;
            }

            @Override
            public boolean equals(Object obj) {
                return obj instanceof ThirdPartyMsg other && Objects.equals(label, other.label);
            }

            @Override
            public int hashCode() {
                return Objects.hashCode(label);
            }
        }

        JsonOptions customOpts = JsonOptions.DEFAULT.withPrettyPrint(true).withLimits(64, 8);
        JsonCodec<ThirdPartyMsg> fallback = new JsonCodec<>(customOpts) {
            @Override
            public Class<ThirdPartyMsg> type() {
                return ThirdPartyMsg.class;
            }

            @Override
            public void writeTo(JsonWriter writer, ThirdPartyMsg value) {
                writer.beginObject();
                writer.writeFieldName("label");
                writer.writeString(value.label);
                writer.endObject();
            }

            @Override
            public ThirdPartyMsg readFrom(JsonReader reader) {
                String label = "";
                reader.beginObject();
                while (reader.nextField()) {
                    if ("label".equals(reader.fieldName())) {
                        label = reader.readString();
                    } else {
                        reader.skipValue();
                    }
                }
                reader.endObject();
                return new ThirdPartyMsg(label);
            }
        };

        // Missing codec caches NONE sentinel without blocking later fallback registration.
        ProtoException missing = assertThrows(ProtoException.class, () -> ProtoviaJson.codec(ThirdPartyMsg.class));
        assertEquals(ProtoException.Kind.CODEC_NOT_FOUND, missing.kind());
        assertEquals(ProtoException.Kind.CODEC_NOT_FOUND,
            assertThrows(ProtoException.class, () -> ProtoviaJson.toJson(new ThirdPartyMsg("x"))).kind());
        assertFalse(ProtoviaJson.unregister(ThirdPartyMsg.class));

        ProtoviaJson.register(ThirdPartyMsg.class, fallback);
        assertSame(fallback, ProtoviaJson.codec(ThirdPartyMsg.class));
        assertSame(fallback, JsonCodecLookup.get(ThirdPartyMsg.class));

        // ProtoviaJson honors the fallback codec's custom options (prettyPrint + maxMessageSize=64).
        ThirdPartyMsg msg = new ThirdPartyMsg("hi");
        String expectedPretty = "{\n  \"label\": \"hi\"\n}";
        assertEquals(expectedPretty, ProtoviaJson.toJson(msg));
        byte[] expectedBytes = expectedPretty.getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(expectedBytes, ProtoviaJson.toUtf8Bytes(msg));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ProtoviaJson.write(out, msg);
        assertArrayEquals(expectedBytes, out.toByteArray());

        assertEquals(msg, ProtoviaJson.fromJson(expectedPretty, ThirdPartyMsg.class));
        assertEquals(msg, ProtoviaJson.fromUtf8Bytes(expectedBytes, ThirdPartyMsg.class));

        byte[] padded = new byte[expectedBytes.length + 6];
        System.arraycopy(expectedBytes, 0, padded, 3, expectedBytes.length);
        assertEquals(msg, ProtoviaJson.fromUtf8Bytes(padded, 3, expectedBytes.length, ThirdPartyMsg.class));
        assertEquals(msg, ProtoviaJson.fromByteBuffer(ByteBuffer.wrap(expectedBytes), ThirdPartyMsg.class));
        assertEquals(msg, ProtoviaJson.read(new ByteArrayInputStream(expectedBytes), ThirdPartyMsg.class));

        // Oversize payload hits the fallback codec's 64-byte limit.
        ThirdPartyMsg oversize = new ThirdPartyMsg("x".repeat(80));
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> ProtoviaJson.toJson(oversize)).kind());

        // Unregister removes fallback and restores CODEC_NOT_FOUND.
        assertTrue(ProtoviaJson.unregister(ThirdPartyMsg.class));
        assertFalse(ProtoviaJson.unregister(ThirdPartyMsg.class));
        assertEquals(ProtoException.Kind.CODEC_NOT_FOUND,
            assertThrows(ProtoException.class, () -> ProtoviaJson.codec(ThirdPartyMsg.class)).kind());

        // clear() drops custom fallback registrations while preserving built-ins and generated codecs.
        ProtoviaJson.register(ThirdPartyMsg.class, fallback);
        assertSame(fallback, JsonCodecLookup.get(ThirdPartyMsg.class));
        JsonCodecLookup.clear();
        assertEquals(ProtoException.Kind.CODEC_NOT_FOUND,
            assertThrows(ProtoException.class, () -> JsonCodecLookup.get(ThirdPartyMsg.class)).kind());
        assertSame(TimestampJsonCodec.INSTANCE, JsonCodecLookup.get(Instant.class));
        assertSame(ValidGenSampleJsonCodec.INSTANCE, JsonCodecLookup.get(ValidGenSample.class));
    }

    @Test
    void registerRejectsTypeMismatchBuiltInsAndGeneratedCodecs() {
        // Mismatched codec.type()
        @SuppressWarnings({"unchecked", "rawtypes"})
        JsonCodec<SampleItem> mismatched = (JsonCodec) TimestampJsonCodec.INSTANCE;
        assertThrows(IllegalArgumentException.class, () -> ProtoviaJson.register(SampleItem.class, mismatched));

        // Null codec.type()
        JsonCodec<SampleItem> nullTypeCodec = new JsonCodec<>() {
            @Override
            public Class<SampleItem> type() {
                return null;
            }

            @Override
            public void writeTo(JsonWriter writer, SampleItem value) {
            }

            @Override
            public SampleItem readFrom(JsonReader reader) {
                return new SampleItem("", 0);
            }
        };
        assertThrows(NullPointerException.class, () -> ProtoviaJson.register(SampleItem.class, nullTypeCodec));

        // All 12 built-in WKTs refuse overrides.
        for (Map.Entry<Class<?>, JsonCodec<?>> entry : EXPECTED_BUILTINS.entrySet()) {
            rejectOverrideUnchecked(entry.getKey(), entry.getValue());
        }

        // Discovered generated *JsonCodec refuses overrides.
        assertSame(ValidGenSampleJsonCodec.INSTANCE, ProtoviaJson.codec(ValidGenSample.class));
        assertSame(ValidGenSampleJsonCodec.INSTANCE, JsonCodecLookup.get(ValidGenSample.class));
        assertThrows(IllegalArgumentException.class,
            () -> ProtoviaJson.register(ValidGenSample.class, ValidGenSampleJsonCodec.INSTANCE));
    }

    @SuppressWarnings("unchecked")
    private static <T> void rejectOverrideUnchecked(Class<?> type, JsonCodec<?> codec) {
        assertThrows(
            IllegalArgumentException.class,
            () -> ProtoviaJson.register((Class<T>) type, (JsonCodec<T>) codec),
            "expected override rejection for " + type.getName());
    }

    @Test
    void malformedGeneratedCodecsThrowCodecNotFoundWithoutPoisoningCache() {
        // Non-static INSTANCE -> CODEC_NOT_FOUND (not NullPointerException)
        ProtoException nonStatic1 = assertThrows(
            ProtoException.class, () -> JsonCodecLookup.get(NonStaticGenSample.class));
        assertEquals(ProtoException.Kind.CODEC_NOT_FOUND, nonStatic1.kind());
        assertTrue(nonStatic1.getMessage().contains("INSTANCE must be static"));
        ProtoException nonStatic2 = assertThrows(
            ProtoException.class, () -> JsonCodecLookup.get(NonStaticGenSample.class));
        assertEquals(ProtoException.Kind.CODEC_NOT_FOUND, nonStatic2.kind());
        assertTrue(nonStatic2.getMessage().contains("INSTANCE must be static"));
        ProtoException nonStaticReg = assertThrows(
            ProtoException.class,
            () -> ProtoviaJson.register(NonStaticGenSample.class, dummyCodec(NonStaticGenSample.class)));
        assertEquals(ProtoException.Kind.CODEC_NOT_FOUND, nonStaticReg.kind());

        // Wrong INSTANCE type (not a JsonCodec)
        ProtoException wrong1 = assertThrows(
            ProtoException.class, () -> JsonCodecLookup.get(WrongTypeGenSample.class));
        assertEquals(ProtoException.Kind.CODEC_NOT_FOUND, wrong1.kind());
        assertTrue(wrong1.getMessage().contains("INSTANCE is not a JsonCodec"));
        ProtoException wrong2 = assertThrows(
            ProtoException.class, () -> JsonCodecLookup.get(WrongTypeGenSample.class));
        assertEquals(ProtoException.Kind.CODEC_NOT_FOUND, wrong2.kind());
        assertTrue(wrong2.getMessage().contains("INSTANCE is not a JsonCodec"));
        ProtoException wrongReg = assertThrows(
            ProtoException.class,
            () -> ProtoviaJson.register(WrongTypeGenSample.class, dummyCodec(WrongTypeGenSample.class)));
        assertEquals(ProtoException.Kind.CODEC_NOT_FOUND, wrongReg.kind());

        // INSTANCE.type() mismatch
        ProtoException mis1 = assertThrows(
            ProtoException.class, () -> JsonCodecLookup.get(MismatchedGenSample.class));
        assertEquals(ProtoException.Kind.CODEC_NOT_FOUND, mis1.kind());
        assertTrue(mis1.getMessage().contains("expected " + MismatchedGenSample.class.getName()));
        ProtoException mis2 = assertThrows(
            ProtoException.class, () -> JsonCodecLookup.get(MismatchedGenSample.class));
        assertEquals(ProtoException.Kind.CODEC_NOT_FOUND, mis2.kind());
        assertTrue(mis2.getMessage().contains("expected " + MismatchedGenSample.class.getName()));
        ProtoException misReg = assertThrows(
            ProtoException.class,
            () -> ProtoviaJson.register(MismatchedGenSample.class, dummyCodec(MismatchedGenSample.class)));
        assertEquals(ProtoException.Kind.CODEC_NOT_FOUND, misReg.kind());

        // INSTANCE.type() returns null
        ProtoException nullType1 = assertThrows(
            ProtoException.class, () -> JsonCodecLookup.get(NullTypeGenSample.class));
        assertEquals(ProtoException.Kind.CODEC_NOT_FOUND, nullType1.kind());
        assertTrue(nullType1.getMessage().contains("null"));
        ProtoException nullType2 = assertThrows(
            ProtoException.class, () -> JsonCodecLookup.get(NullTypeGenSample.class));
        assertEquals(ProtoException.Kind.CODEC_NOT_FOUND, nullType2.kind());
        assertTrue(nullType2.getMessage().contains("null"));
    }

    @Test
    void concurrentGetRegisterUnregisterStress() throws Exception {
        class ConcurrentSample {}
        JsonCodec<ConcurrentSample> sampleCodec = dummyCodec(ConcurrentSample.class);

        int readerCount = 4;
        ExecutorService pool = Executors.newFixedThreadPool(readerCount + 1);
        CountDownLatch start = new CountDownLatch(1);
        AtomicBoolean running = new AtomicBoolean(true);
        try {
            List<Future<?>> readers = new ArrayList<>();
            for (int i = 0; i < readerCount; i++) {
                readers.add(pool.submit(() -> {
                    start.await();
                    while (running.get()) {
                        assertSame(ValidGenSampleJsonCodec.INSTANCE, JsonCodecLookup.get(ValidGenSample.class));
                        assertSame(TimestampJsonCodec.INSTANCE, JsonCodecLookup.get(Instant.class));
                        assertSame(DurationJsonCodec.INSTANCE, JsonCodecLookup.get(Duration.class));
                        assertSame(AnyJsonCodec.INSTANCE, JsonCodecLookup.get(ProtoAny.class));
                        assertSame(WrapperJsonCodecs.INT32, JsonCodecLookup.get(Int32Value.class));
                        try {
                            assertSame(sampleCodec, JsonCodecLookup.get(ConcurrentSample.class));
                        } catch (ProtoException e) {
                            assertEquals(ProtoException.Kind.CODEC_NOT_FOUND, e.kind());
                        }
                    }
                    return null;
                }));
            }
            Future<?> mutator = pool.submit(() -> {
                start.await();
                for (int i = 0; i < 500; i++) {
                    JsonCodecLookup.register(ConcurrentSample.class, sampleCodec);
                    assertSame(sampleCodec, JsonCodecLookup.get(ConcurrentSample.class));
                    JsonCodecLookup.unregister(ConcurrentSample.class);
                }
                running.set(false);
                return null;
            });
            start.countDown();
            mutator.get(10, TimeUnit.SECONDS);
            for (Future<?> reader : readers) {
                reader.get(10, TimeUnit.SECONDS);
            }
        } finally {
            running.set(false);
            pool.shutdownNow();
            pool.awaitTermination(5, TimeUnit.SECONDS);
            JsonCodecLookup.clear();
        }
    }

    // ---- Test fixtures ----

    private static <T> JsonCodec<T> dummyCodec(Class<T> type) {
        return new JsonCodec<>() {
            @Override
            public Class<T> type() {
                return type;
            }

            @Override
            public void writeTo(JsonWriter writer, T value) {
                writer.beginObject();
                writer.endObject();
            }

            @Override
            public T readFrom(JsonReader reader) {
                throw new UnsupportedOperationException();
            }
        };
    }

    private static Class<?> loadUnnamedPackageClass(String simpleName) {
        byte[] bytecode = minimalUnnamedClassBytes(simpleName);
        class UnnamedLoader extends ClassLoader {
            UnnamedLoader() {
                super(JsonCodecAndFacadeTest.class.getClassLoader());
            }

            Class<?> define() {
                return defineClass(simpleName, bytecode, 0, bytecode.length);
            }
        }
        return new UnnamedLoader().define();
    }

    private static byte[] minimalUnnamedClassBytes(String simpleName) {
        byte[] nameUtf8 = simpleName.getBytes(StandardCharsets.UTF_8);
        byte[] objUtf8 = "java/lang/Object".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(out);
        try {
            dos.writeInt(0xCAFEBABE);
            dos.writeShort(0);  // minor version
            dos.writeShort(52); // major version (Java 8)
            dos.writeShort(5);  // constant_pool_count
            dos.writeByte(1);   // #1 Utf8 <simpleName>
            dos.writeShort(nameUtf8.length);
            dos.write(nameUtf8);
            dos.writeByte(7);   // #2 Class #1
            dos.writeShort(1);
            dos.writeByte(1);   // #3 Utf8 java/lang/Object
            dos.writeShort(objUtf8.length);
            dos.write(objUtf8);
            dos.writeByte(7);   // #4 Class #3
            dos.writeShort(3);
            dos.writeShort(0x0021); // ACC_PUBLIC | ACC_SUPER
            dos.writeShort(2);      // this_class
            dos.writeShort(4);      // super_class
            dos.writeShort(0);      // interfaces_count
            dos.writeShort(0);      // fields_count
            dos.writeShort(0);      // methods_count
            dos.writeShort(0);      // attributes_count
            dos.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    static final class NestedHolder {
        static final class Child {}
    }

    public static final class ValidGenSample {}

    public static final class ValidGenSampleJsonCodec extends JsonCodec<ValidGenSample> {
        public static final ValidGenSampleJsonCodec INSTANCE = new ValidGenSampleJsonCodec();

        @Override
        public Class<ValidGenSample> type() {
            return ValidGenSample.class;
        }

        @Override
        public void writeTo(JsonWriter writer, ValidGenSample value) {
            writer.beginObject();
            writer.endObject();
        }

        @Override
        public ValidGenSample readFrom(JsonReader reader) {
            reader.beginObject();
            reader.endObject();
            return new ValidGenSample();
        }
    }

    public static final class NonStaticGenSample {}

    public static final class NonStaticGenSampleJsonCodec extends JsonCodec<NonStaticGenSample> {
        public final NonStaticGenSampleJsonCodec INSTANCE = this;

        @Override
        public Class<NonStaticGenSample> type() {
            return NonStaticGenSample.class;
        }

        @Override
        public void writeTo(JsonWriter writer, NonStaticGenSample value) {
        }

        @Override
        public NonStaticGenSample readFrom(JsonReader reader) {
            return new NonStaticGenSample();
        }
    }

    public static final class WrongTypeGenSample {}

    public static final class WrongTypeGenSampleJsonCodec {
        public static final String INSTANCE = "not-a-json-codec";
    }

    public static final class MismatchedGenSample {}

    public static final class MismatchedGenSampleJsonCodec extends JsonCodec<SampleItem> {
        public static final MismatchedGenSampleJsonCodec INSTANCE = new MismatchedGenSampleJsonCodec();

        @Override
        public Class<SampleItem> type() {
            return SampleItem.class;
        }

        @Override
        public void writeTo(JsonWriter writer, SampleItem value) {
        }

        @Override
        public SampleItem readFrom(JsonReader reader) {
            return new SampleItem("", 0);
        }
    }

    public static final class NullTypeGenSample {}

    public static final class NullTypeGenSampleJsonCodec extends JsonCodec<NullTypeGenSample> {
        public static final NullTypeGenSampleJsonCodec INSTANCE = new NullTypeGenSampleJsonCodec();

        @Override
        public Class<NullTypeGenSample> type() {
            return null;
        }

        @Override
        public void writeTo(JsonWriter writer, NullTypeGenSample value) {
        }

        @Override
        public NullTypeGenSample readFrom(JsonReader reader) {
            return new NullTypeGenSample();
        }
    }
}

record SampleItem(String name, int count) {}

final class SampleItemCodec extends JsonCodec<SampleItem> {
    static final SampleItemCodec INSTANCE = new SampleItemCodec();

    SampleItemCodec() {
        super();
    }

    SampleItemCodec(JsonOptions options) {
        super(options);
    }

    @Override
    public Class<SampleItem> type() {
        return SampleItem.class;
    }

    @Override
    public void writeTo(JsonWriter writer, SampleItem value) {
        Objects.requireNonNull(value, "value");
        writer.beginObject();
        boolean includeDefaults = writer.options().includingDefaultValues();
        boolean preserveNames = writer.options().preservingProtoFieldNames();
        if (includeDefaults || (value.name() != null && !value.name().isEmpty())) {
            writer.writeFieldName(preserveNames ? "item_name" : "itemName");
            writer.writeString(value.name() == null ? "" : value.name());
        }
        if (includeDefaults || value.count() != 0) {
            writer.writeFieldName("count");
            writer.writeInt32(value.count());
        }
        writer.endObject();
    }

    @Override
    public SampleItem readFrom(JsonReader reader) {
        String name = "";
        int count = 0;
        reader.beginObject();
        while (reader.nextField()) {
            String field = reader.fieldName();
            switch (field) {
                case "itemName", "item_name" -> name = reader.readString();
                case "count" -> count = reader.readInt32();
                default -> {
                    if (reader.options().ignoringUnknownFields()) {
                        reader.skipValue();
                    } else {
                        throw ProtoException.wireFormat("unknown field: " + field);
                    }
                }
            }
        }
        reader.endObject();
        return new SampleItem(name, count);
    }
}

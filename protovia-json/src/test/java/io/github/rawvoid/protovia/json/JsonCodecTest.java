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

import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.ProtoLimits;
import io.github.rawvoid.protovia.json.io.JsonReader;
import io.github.rawvoid.protovia.json.io.JsonWriter;
import io.github.rawvoid.protovia.json.runtime.GeneratedJsonCodec;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link JsonCodec}, {@link ConfiguredJsonCodec}, and {@link JsonCodecOperations}.
 *
 * @author Rawvoid
 */
public class JsonCodecTest {

    @Test
    void customCodecMetadataForPackagedNestedUnnamedAndOverridden() {
        SampleItemCodec packaged = SampleItemCodec.INSTANCE;
        assertEquals(JsonCodecTest.class.getPackageName() + ".SampleItem", packaged.protoFullName());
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
        assertEquals(JsonCodecTest.class.getPackageName() + ".Child", nested.protoFullName());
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
            .withPreserveProtoFieldNames(true)
            .withIncludeDefaultValues(true);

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
        JsonOptions baseOpts = JsonOptions.DEFAULT.withPreserveProtoFieldNames(true).withIgnoreUnknownFields(true);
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
        assertArrayEquals(expectedUtf8, codec.toBytes(item));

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
        assertEquals(ProtoException.Kind.DECODE_ERROR,
            assertThrows(ProtoException.class, () -> codec.fromJson("{\"itemName\":\"\uD800\"}")).kind());
        assertEquals(ProtoException.Kind.DECODE_ERROR,
            assertThrows(ProtoException.class, () -> codec.fromJson("{\"itemName\":\"\uDC00\"}")).kind());

        // Reject trailing token with WIRE_FORMAT.
        assertEquals(ProtoException.Kind.DECODE_ERROR,
            assertThrows(ProtoException.class, () -> codec.fromJson("{\"itemName\":\"a\"} 123")).kind());
        assertEquals(ProtoException.Kind.DECODE_ERROR,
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
            assertThrows(ProtoException.class, () -> capped20.toBytes(item)).kind());

        // Exact limit succeeds on decode.
        int exactLen = multiByteJson.getBytes(StandardCharsets.UTF_8).length;
        JsonCodec<SampleItem> cappedExact = codec.withOptions(JsonOptions.DEFAULT.withLimits(exactLen, 16));
        assertEquals(new SampleItem("你好", 0), cappedExact.fromJson(multiByteJson));
    }

    @Test
    void fromUtf8BytesFullSliceAndBounds() {
        SampleItemCodec codec = SampleItemCodec.INSTANCE;
        SampleItem item = new SampleItem("slice", 9);
        byte[] raw = codec.toBytes(item);

        assertEquals(item, codec.fromBytes(raw));

        // Slice surrounded by invalid bytes proves only [offset, offset + length) is parsed.
        byte[] padded = new byte[raw.length + 10];
        padded[0] = '{';
        padded[1] = '!';
        padded[2] = 'x';
        System.arraycopy(raw, 0, padded, 4, raw.length);
        padded[4 + raw.length] = '}';
        padded[5 + raw.length] = '?';
        assertEquals(item, codec.fromBytes(padded, 4, raw.length));

        // Trailing token inside slice is rejected.
        byte[] trailing = "{\"itemName\":\"a\"} true".getBytes(StandardCharsets.UTF_8);
        assertEquals(ProtoException.Kind.DECODE_ERROR,
            assertThrows(ProtoException.class, () -> codec.fromBytes(trailing)).kind());

        // Oversize slice is rejected.
        JsonCodec<SampleItem> tiny = codec.withOptions(JsonOptions.DEFAULT.withLimits(raw.length - 1, 16));
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> tiny.fromBytes(padded, 4, raw.length)).kind());

        // Invalid offsets / lengths throw IndexOutOfBoundsException.
        assertThrows(IndexOutOfBoundsException.class, () -> codec.fromBytes(raw, -1, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> codec.fromBytes(raw, 0, -1));
        assertThrows(IndexOutOfBoundsException.class, () -> codec.fromBytes(raw, 2, raw.length));
        assertThrows(IndexOutOfBoundsException.class, () -> codec.fromBytes(raw, raw.length + 1, 0));
    }

    @Test
    void fromByteBufferHeapDirectReadOnlyZeroMutationAndLimits() {
        SampleItemCodec codec = SampleItemCodec.INSTANCE;
        SampleItem item = new SampleItem("buf", 11);
        byte[] raw = codec.toBytes(item);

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
        assertEquals(ProtoException.Kind.DECODE_ERROR,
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
        byte[] raw = codec.toBytes(item);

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
        assertEquals(ProtoException.Kind.DECODE_ERROR,
            assertThrows(ProtoException.class, () -> SampleItemCodec.INSTANCE.fromJson("null")).kind());
        assertEquals(ProtoException.Kind.DECODE_ERROR,
            assertThrows(ProtoException.class, () -> SampleItemCodec.INSTANCE.fromJson("  null  ")).kind());

        for (Map.Entry<Class<?>, JsonCodec<?>> entry : ProtoviaJsonTest.EXPECTED_BUILTINS.entrySet()) {
            JsonCodec<?> codec = entry.getValue();
            ProtoException ex = assertThrows(
                ProtoException.class,
                () -> codec.fromJson("null"),
                "expected WIRE_FORMAT for top-level null on " + entry.getKey().getSimpleName());
            assertEquals(ProtoException.Kind.DECODE_ERROR, ex.kind(), entry.getKey().getSimpleName());

            ProtoException padded = assertThrows(
                ProtoException.class,
                () -> codec.fromJson(" \tnull\n "),
                "expected WIRE_FORMAT for padded top-level null on " + entry.getKey().getSimpleName());
            assertEquals(ProtoException.Kind.DECODE_ERROR, padded.kind(), entry.getKey().getSimpleName());
        }
    }

    @Test
    void nullArgumentChecks() {
        SampleItemCodec codec = SampleItemCodec.INSTANCE;
        SampleItem item = new SampleItem("n", 1);
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        assertThrows(NullPointerException.class, () -> codec.withOptions(null));
        assertThrows(NullPointerException.class, () -> codec.toJson(null));
        assertThrows(NullPointerException.class, () -> codec.toBytes(null));
        assertThrows(NullPointerException.class, () -> codec.write(null, item));
        assertThrows(NullPointerException.class, () -> codec.write(out, null));
        assertThrows(NullPointerException.class, () -> codec.fromJson(null));
        assertThrows(NullPointerException.class, () -> codec.fromBytes(null));
        assertThrows(NullPointerException.class, () -> codec.fromBytes(null, 0, 0));
        assertThrows(NullPointerException.class, () -> codec.fromByteBuffer(null));
        assertThrows(NullPointerException.class, () -> codec.read(null));
    }

    @Test
    void withLimitsPreservesOptionsEnforcesLimitsAndUnwraps() {
        SampleItem item = new SampleItem("hello-world", 7);
        JsonOptions baseOpts = JsonOptions.builder().prettyPrint(true).ignoreUnknownFields(true).build();
        JsonCodec<SampleItem> base = SampleItemCodec.INSTANCE.withOptions(baseOpts);

        JsonCodec<SampleItem> limited = base.withLimits(16, 4);
        assertEquals(ProtoLimits.of(16, 4), limited.options().limits());
        assertTrue(limited.options().prettyPrint());
        assertTrue(limited.options().ignoreUnknownFields());
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> limited.toJson(item)).kind());

        JsonCodec<SampleItem> viaObj = base.withLimits(ProtoLimits.of(128, 8));
        assertEquals(ProtoLimits.of(128, 8), viaObj.options().limits());
        assertTrue(viaObj.options().prettyPrint());
        assertEquals(item, viaObj.fromJson(viaObj.toJson(item)));

        assertSame(SampleItemCodec.INSTANCE, limited.withOptions(JsonOptions.DEFAULT));
        assertSame(SampleItemCodec.INSTANCE, SampleItemCodec.INSTANCE.withLimits(ProtoLimits.DEFAULT));
        assertThrows(NullPointerException.class, () -> base.withLimits(null));
        assertThrows(IllegalArgumentException.class, () -> base.withLimits(0, 4));
        assertThrows(IllegalArgumentException.class, () -> base.withLimits(16, 0));
    }

    @Test
    void estimateJsonSizeDefaultForwardingAndClamping() throws Exception {
        SampleItem item = new SampleItem("ok", 1);
        String expectedJson = "{\"itemName\":\"ok\",\"count\":1}";
        byte[] expectedUtf8 = expectedJson.getBytes(StandardCharsets.UTF_8);

        // GeneratedJsonCodec default estimateJsonSize(T, depth) returns 256.
        GeneratedJsonCodec<SampleItem> minimalGen = new GeneratedJsonCodec<>() {
            @Override
            public Class<SampleItem> type() {
                return SampleItem.class;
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
        assertEquals(256, minimalGen.estimateJsonSize(item, 0));
        assertEquals(256, minimalGen.estimateJsonSize(item, 3));

        Field bufField = JsonWriter.class.getDeclaredField("buf");
        bufField.setAccessible(true);
        Field sizeHintField = JsonWriter.class.getDeclaredField("sizeHint");
        sizeHintField.setAccessible(true);

        // GeneratedJsonCodec overriding estimateJsonSize(T, int) receives exact value and passes clamped hint
        // across toJson, toUtf8Bytes, and write(OutputStream), both directly and via ConfiguredJsonCodec.
        AtomicInteger configuredEstimate = new AtomicInteger();
        AtomicInteger callCount = new AtomicInteger();
        AtomicReference<SampleItem> seenValue = new AtomicReference<>();
        AtomicInteger observedInitialBufLen = new AtomicInteger(-1);
        AtomicInteger observedSizeHint = new AtomicInteger(-1);
        GeneratedJsonCodec<SampleItem> hinted = new GeneratedJsonCodec<>() {
            @Override
            public Class<SampleItem> type() {
                return SampleItem.class;
            }

            @Override
            public int estimateJsonSize(SampleItem value, int depth) {
                callCount.incrementAndGet();
                seenValue.set(value);
                return configuredEstimate.get();
            }

            @Override
            public void writeTo(JsonWriter writer, SampleItem value) {
                try {
                    observedInitialBufLen.set(((byte[]) bufField.get(writer)).length);
                    observedSizeHint.set(sizeHintField.getInt(writer));
                } catch (IllegalAccessException e) {
                    throw new AssertionError(e);
                }
                SampleItemCodec.INSTANCE.writeTo(writer, value);
            }

            @Override
            public SampleItem readFrom(JsonReader reader) {
                return SampleItemCodec.INSTANCE.readFrom(reader);
            }
        };

        int[] rawEstimates = {-100, Integer.MIN_VALUE, 0, 1, 63, 1024, 100_000, 300_000, Integer.MAX_VALUE};
        JsonOptions nonDefaultOpts = JsonOptions.DEFAULT.withIgnoreUnknownFields(true);
        JsonCodec<SampleItem> wrapped = hinted.withOptions(nonDefaultOpts);
        assertInstanceOf(ConfiguredJsonCodec.class, wrapped);

        for (int rawEstimate : rawEstimates) {
            int expectedHint = Math.clamp(rawEstimate, 64, 262_144);
            configuredEstimate.set(rawEstimate);

            for (JsonCodec<SampleItem> target : List.of(hinted, wrapped)) {
                callCount.set(0);
                seenValue.set(null);
                observedInitialBufLen.set(-1);
                observedSizeHint.set(-1);
                assertEquals(expectedJson, target.toJson(item));
                assertEquals(1, callCount.get());
                assertSame(item, seenValue.get());
                // Positive Latin-1 hints allocate buf directly at expectedHint (no 512 Small-Start cap).
                assertEquals(expectedHint, observedInitialBufLen.get());
                assertEquals(expectedHint, observedSizeHint.get());

                callCount.set(0);
                seenValue.set(null);
                observedInitialBufLen.set(-1);
                observedSizeHint.set(-1);
                assertArrayEquals(expectedUtf8, target.toBytes(item));
                assertEquals(1, callCount.get());
                assertSame(item, seenValue.get());
                assertEquals(expectedHint, observedInitialBufLen.get());
                assertEquals(expectedHint, observedSizeHint.get());

                callCount.set(0);
                seenValue.set(null);
                observedInitialBufLen.set(-1);
                observedSizeHint.set(-1);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                target.write(out, item);
                assertArrayEquals(expectedUtf8, out.toByteArray());
                assertEquals(1, callCount.get());
                assertSame(item, seenValue.get());
                assertEquals(expectedHint, observedInitialBufLen.get());
                assertEquals(expectedHint, observedSizeHint.get());
            }

            // Tight maxMessageSize caps the initial buffer below the clamped hint and enforces limits.
            int tightFittingLimit = expectedUtf8.length + 6;
            JsonCodec<SampleItem> tight = hinted.withOptions(JsonOptions.DEFAULT.withLimits(tightFittingLimit, 16));
            observedInitialBufLen.set(-1);
            observedSizeHint.set(-1);
            assertEquals(expectedJson, tight.toJson(item));
            assertEquals(Math.min(expectedHint, tightFittingLimit), observedInitialBufLen.get());
            assertEquals(Math.min(expectedHint, tightFittingLimit), observedSizeHint.get());
            assertArrayEquals(expectedUtf8, tight.toBytes(item));
            ByteArrayOutputStream tightOut = new ByteArrayOutputStream();
            tight.write(tightOut, item);
            assertArrayEquals(expectedUtf8, tightOut.toByteArray());

            JsonCodec<SampleItem> tooTight = hinted.withOptions(JsonOptions.DEFAULT.withLimits(expectedUtf8.length - 1, 16));
            assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
                assertThrows(ProtoException.class, () -> tooTight.toJson(item)).kind());
            assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
                assertThrows(ProtoException.class, () -> tooTight.toBytes(item)).kind());
            assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
                assertThrows(ProtoException.class, () -> tooTight.write(new ByteArrayOutputStream(), item)).kind());
        }
    }

    @Test
    void estimateJsonSizeTwoArgForwardingAndNestedBridge() {
        SampleItem item = new SampleItem("nested", 3);
        String expectedJson = "{\"itemName\":\"nested\",\"count\":3}";
        byte[] expectedUtf8 = expectedJson.getBytes(StandardCharsets.UTF_8);

        AtomicInteger callCount = new AtomicInteger();
        AtomicReference<SampleItem> seenValue = new AtomicReference<>();
        AtomicInteger seenDepth = new AtomicInteger(-1);
        GeneratedJsonCodec<SampleItem> depthAware = new GeneratedJsonCodec<>() {
            @Override
            public Class<SampleItem> type() {
                return SampleItem.class;
            }

            @Override
            public int estimateJsonSize(SampleItem value, int depth) {
                callCount.incrementAndGet();
                seenValue.set(value);
                seenDepth.set(depth);
                return 100 + depth * 10;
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

        JsonCodec<SampleItem> wrapped = depthAware.withOptions(JsonOptions.DEFAULT.withIgnoreUnknownFields(true));
        assertInstanceOf(ConfiguredJsonCodec.class, wrapped);

        for (JsonCodec<SampleItem> target : List.of(depthAware, wrapped)) {
            // High-level encode paths call 2-arg with depth 0.
            callCount.set(0);
            seenDepth.set(-1);
            assertEquals(expectedJson, target.toJson(item));
            assertEquals(1, callCount.get());
            assertEquals(0, seenDepth.get());

            callCount.set(0);
            seenDepth.set(-1);
            assertArrayEquals(expectedUtf8, target.toBytes(item));
            assertEquals(1, callCount.get());
            assertEquals(0, seenDepth.get());

            callCount.set(0);
            seenDepth.set(-1);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            assertDoesNotThrow(() -> target.write(out, item));
            assertArrayEquals(expectedUtf8, out.toByteArray());
            assertEquals(1, callCount.get());
            assertEquals(0, seenDepth.get());
        }
    }

    @Test
    void estimateJsonCharSizeNegativeUnwrappingAndUtf16WriterSelection() throws Exception {
        SampleItem item = new SampleItem("中文", 7);
        String expectedJson = "{\"itemName\":\"中文\",\"count\":7}";

        Field bufField = JsonWriter.class.getDeclaredField("buf");
        bufField.setAccessible(true);
        Field cbufField = JsonWriter.class.getDeclaredField("cbuf");
        cbufField.setAccessible(true);
        Field sizeHintField = JsonWriter.class.getDeclaredField("sizeHint");
        sizeHintField.setAccessible(true);

        AtomicInteger configuredCharHint = new AtomicInteger();
        AtomicReference<byte[]> observedBuf = new AtomicReference<>();
        AtomicReference<char[]> observedCbuf = new AtomicReference<>();
        AtomicInteger observedSizeHint = new AtomicInteger(-1);

        GeneratedJsonCodec<SampleItem> charHinted = new GeneratedJsonCodec<>() {
            @Override
            public Class<SampleItem> type() {
                return SampleItem.class;
            }

            @Override
            public int estimateJsonCharSize(SampleItem value, int depth) {
                return configuredCharHint.get();
            }

            @Override
            public void writeTo(JsonWriter writer, SampleItem value) {
                try {
                    observedBuf.set((byte[]) bufField.get(writer));
                    observedCbuf.set((char[]) cbufField.get(writer));
                    observedSizeHint.set(sizeHintField.getInt(writer));
                } catch (IllegalAccessException e) {
                    throw new AssertionError(e);
                }
                SampleItemCodec.INSTANCE.writeTo(writer, value);
            }

            @Override
            public SampleItem readFrom(JsonReader reader) {
                return SampleItemCodec.INSTANCE.readFrom(reader);
            }
        };

        // Negative hints (~est) must unwrap before Math.clamp(est, 64, 262_144) and skip byte[] buf.
        int[][] negativeCases = {
            {~0, 64},
            {~30, 64},
            {~300, 300},
            {~1024, 1024},
            {~300_000, 262_144},
            {Integer.MIN_VALUE, 262_144} // ~Integer.MIN_VALUE == Integer.MAX_VALUE -> 262_144
        };
        for (int[] tc : negativeCases) {
            configuredCharHint.set(tc[0]);
            assertEquals(expectedJson, charHinted.toJson(item));
            assertNull(observedBuf.get(), "expectUtf16 must skip initial byte[] buf for raw=" + tc[0]);
            assertNotNull(observedCbuf.get(), "expectUtf16 must allocate staging cbuf for raw=" + tc[0]);
            assertEquals(tc[1], observedSizeHint.get(), "clamped char hint mismatch for raw=" + tc[0]);
        }

        // Positive hints allocate byte[] buf directly at clamped hint without 512 Small-Start cap.
        int[][] positiveCases = {
            {0, 64},
            {200, 200},
            {1024, 1024},
            {300_000, 262_144}
        };
        for (int[] tc : positiveCases) {
            configuredCharHint.set(tc[0]);
            assertEquals(expectedJson, charHinted.toJson(item));
            assertNotNull(observedBuf.get());
            assertNull(observedCbuf.get());
            assertEquals(tc[1], observedBuf.get().length);
            assertEquals(tc[1], observedSizeHint.get());
        }

        // prettyPrint=true scales clamped hint by 2x (capped at 262_144) and enlarges UTF-16 staging up to 2048.
        JsonCodec<SampleItem> prettyCharHinted = charHinted.withOptions(JsonOptions.DEFAULT.withPrettyPrint(true));
        int[][] prettyNegativeCases = {
            {~100, 200, 200},       // directCharMode (< 512)
            {~300, 600, 600},       // staging capped to clamped (512 <= 600 < 2048)
            {~1024, 2048, 2048},    // full pretty staging (2048)
            {~200_000, 262_144, 2048},
            {Integer.MIN_VALUE, 262_144, 2048}
        };
        String expectedPretty = "{\n  \"itemName\": \"中文\",\n  \"count\": 7\n}";
        for (int[] tc : prettyNegativeCases) {
            configuredCharHint.set(tc[0]);
            assertEquals(expectedPretty, prettyCharHinted.toJson(item));
            assertNull(observedBuf.get());
            assertNotNull(observedCbuf.get());
            assertEquals(tc[1], observedSizeHint.get(), "pretty sizeHint for raw=" + tc[0]);
            assertEquals(tc[2], observedCbuf.get().length, "pretty cbuf staging length for raw=" + tc[0]);
        }
        // Compact large UTF-16 keeps staging cbuf at 256 chars.
        configuredCharHint.set(~4096);
        assertEquals(expectedJson, charHinted.toJson(item));
        assertEquals(4096, observedSizeHint.get());
        assertEquals(256, observedCbuf.get().length);
    }

    // ---- Test fixtures ----

    private static Class<?> loadUnnamedPackageClass(String simpleName) {
        byte[] bytecode = minimalUnnamedClassBytes(simpleName);
        class UnnamedLoader extends ClassLoader {
            UnnamedLoader() {
                super(JsonCodecTest.class.getClassLoader());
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

    @Test
    void generatedJsonCodecSingleModeReadDelegationAndDirectDispatch() throws IOException {
        SampleItem item = new SampleItem("dispatch", 17);
        String json = "{\"itemName\":\"dispatch\",\"count\":17}";
        byte[] utf8 = json.getBytes(StandardCharsets.UTF_8);

        // Default GeneratedJsonCodec.readFromUtf8 / readFromStr delegate to readFrom(JsonReader).
        AtomicInteger defaultReadFromCalls = new AtomicInteger();
        GeneratedJsonCodec<SampleItem> defaultDelegator = new GeneratedJsonCodec<>() {
            @Override
            public Class<SampleItem> type() {
                return SampleItem.class;
            }

            @Override
            public void writeTo(JsonWriter writer, SampleItem value) {
                SampleItemCodec.INSTANCE.writeTo(writer, value);
            }

            @Override
            public SampleItem readFrom(JsonReader reader) {
                defaultReadFromCalls.incrementAndGet();
                return SampleItemCodec.INSTANCE.readFrom(reader);
            }
        };
        assertEquals(item, defaultDelegator.readFromUtf8(JsonReader.of(utf8)));
        assertEquals(item, defaultDelegator.readFromStr(JsonReader.of(json)));
        assertEquals(2, defaultReadFromCalls.get());
        assertEquals(item, defaultDelegator.fromBytes(utf8));
        assertEquals(item, defaultDelegator.fromJson(json));
        assertEquals(4, defaultReadFromCalls.get());

        // Overridden readFromUtf8 / readFromStr are called directly by JsonCodecOperations
        // (including when wrapped by withOptions), bypassing generic readFrom(JsonReader).
        AtomicInteger utf8Calls = new AtomicInteger();
        AtomicInteger strCalls = new AtomicInteger();
        AtomicInteger genericCalls = new AtomicInteger();
        GeneratedJsonCodec<SampleItem> specialized = new GeneratedJsonCodec<>() {
            @Override
            public Class<SampleItem> type() {
                return SampleItem.class;
            }

            @Override
            public void writeTo(JsonWriter writer, SampleItem value) {
                SampleItemCodec.INSTANCE.writeTo(writer, value);
            }

            @Override
            public SampleItem readFrom(JsonReader reader) {
                genericCalls.incrementAndGet();
                return SampleItemCodec.INSTANCE.readFrom(reader);
            }

            @Override
            public SampleItem readFromUtf8(JsonReader reader) {
                utf8Calls.incrementAndGet();
                return SampleItemCodec.INSTANCE.readFrom(reader);
            }

            @Override
            public SampleItem readFromStr(JsonReader reader) {
                strCalls.incrementAndGet();
                return SampleItemCodec.INSTANCE.readFrom(reader);
            }
        };

        JsonCodec<SampleItem> configured = specialized.withOptions(JsonOptions.DEFAULT.withIgnoreUnknownFields(true));
        for (JsonCodec<SampleItem> codec : List.of(specialized, configured)) {
            assertEquals(item, codec.fromJson(json));
            assertEquals(item, codec.fromBytes(utf8));
            assertEquals(item, codec.fromBytes(utf8, 0, utf8.length));
            assertEquals(item, codec.fromByteBuffer(ByteBuffer.wrap(utf8)));
            assertEquals(item, codec.read(new ByteArrayInputStream(utf8)));
        }
        assertEquals(0, genericCalls.get());
        assertEquals(2, strCalls.get());
        assertEquals(8, utf8Calls.get());

        // JsonStringAdapter default readFrom works identically across interleaved UTF-8 & String modes.
        JsonStringAdapter<String> upperAdapter = new JsonStringAdapter<>() {
            @Override
            public String toJsonString(String value) {
                return value;
            }

            @Override
            public String fromJsonString(String value) {
                return value.toUpperCase(java.util.Locale.ROOT);
            }
        };
        assertThrows(NullPointerException.class, () -> upperAdapter.readFrom(null));
        for (int i = 0; i < 4; i++) {
            assertEquals("HELLO-中文", upperAdapter.readFrom(
                JsonReader.of("\"hello-中文\"".getBytes(StandardCharsets.UTF_8))));
            assertEquals("HELLO-中文", upperAdapter.readFrom(JsonReader.of("\"hello-中文\"")));
            assertEquals("HELLO", upperAdapter.readFrom(JsonReader.of("\"\\u0068ello\"")));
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
        boolean includeDefaults = writer.options().includeDefaultValues();
        boolean preserveNames = writer.options().preserveProtoFieldNames();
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
                    if (reader.options().ignoreUnknownFields()) {
                        reader.skipValue();
                    } else {
                        throw ProtoException.decodeError("unknown field: " + field);
                    }
                }
            }
        }
        reader.endObject();
        return new SampleItem(name, count);
    }
}

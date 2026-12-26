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
import io.github.rawvoid.protovia.json.io.JsonReader;
import io.github.rawvoid.protovia.json.io.JsonWriter;
import io.github.rawvoid.protovia.json.runtime.JsonCodecLookup;
import io.github.rawvoid.protovia.json.wkt.AnyJsonCodec;
import io.github.rawvoid.protovia.json.wkt.DurationJsonCodec;
import io.github.rawvoid.protovia.json.wkt.TimestampJsonCodec;
import io.github.rawvoid.protovia.json.wkt.WrapperJsonCodecs;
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
import java.io.IOException;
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
 * Tests for {@link ProtoviaJson} and {@link JsonCodecLookup}.
 *
 * @author Rawvoid
 */
public class ProtoviaJsonTest {

    static final Map<Class<?>, JsonCodec<?>> EXPECTED_BUILTINS = Map.ofEntries(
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

    @Test
    void nullArgumentChecks() {
        SampleItemCodec codec = SampleItemCodec.INSTANCE;
        SampleItem item = new SampleItem("n", 1);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayInputStream in = new ByteArrayInputStream(new byte[0]);
        ByteBuffer buf = ByteBuffer.allocate(0);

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

    // ---- Test fixtures ----

    @SuppressWarnings("unchecked")
    private static <T> void rejectOverrideUnchecked(Class<?> type, JsonCodec<?> codec) {
        assertThrows(
            IllegalArgumentException.class,
            () -> ProtoviaJson.register((Class<T>) type, (JsonCodec<T>) codec),
            "expected override rejection for " + type.getName());
    }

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

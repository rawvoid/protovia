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
import io.github.rawvoid.protovia.ProtoCodec;
import io.github.rawvoid.protovia.json.io.JsonReader;
import io.github.rawvoid.protovia.json.io.JsonSpi;
import io.github.rawvoid.protovia.json.io.JsonWriter;
import io.github.rawvoid.protovia.json.JsonCodecLookup;
import io.github.rawvoid.protovia.json.wkt.AnyJsonCodec;
import io.github.rawvoid.protovia.json.wkt.DurationJsonCodec;
import io.github.rawvoid.protovia.json.wkt.TimestampJsonCodec;
import io.github.rawvoid.protovia.json.wkt.WrapperJsonCodecs;
import io.github.rawvoid.protovia.Protovia;
import io.github.rawvoid.protovia.wire.CodedSize;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import io.github.rawvoid.protovia.wkt.AnyProtoCodec;
import io.github.rawvoid.protovia.wkt.BoolValue;
import io.github.rawvoid.protovia.wkt.BytesValue;
import io.github.rawvoid.protovia.wkt.DoubleValue;
import io.github.rawvoid.protovia.wkt.DurationProtoCodec;
import io.github.rawvoid.protovia.wkt.FloatValue;
import io.github.rawvoid.protovia.wkt.Int32Value;
import io.github.rawvoid.protovia.wkt.Int64Value;
import io.github.rawvoid.protovia.wkt.StringValue;
import io.github.rawvoid.protovia.wkt.TimestampProtoCodec;
import io.github.rawvoid.protovia.wkt.UInt32Value;
import io.github.rawvoid.protovia.wkt.UInt64Value;
import io.github.rawvoid.protovia.wkt.WrapperProtoCodecs;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonTypeRegistryTest {

    @Test
    void emptyRegistryResolvesAllTwelveBuiltInWkts() {
        List<JsonTypeRegistry.Entry<?>> expected = List.of(
            new JsonTypeRegistry.Entry<>(TimestampProtoCodec.INSTANCE, TimestampJsonCodec.INSTANCE),
            new JsonTypeRegistry.Entry<>(DurationProtoCodec.INSTANCE, DurationJsonCodec.INSTANCE),
            new JsonTypeRegistry.Entry<>(AnyProtoCodec.INSTANCE, AnyJsonCodec.INSTANCE),
            new JsonTypeRegistry.Entry<>(WrapperProtoCodecs.DOUBLE, WrapperJsonCodecs.DOUBLE),
            new JsonTypeRegistry.Entry<>(WrapperProtoCodecs.FLOAT, WrapperJsonCodecs.FLOAT),
            new JsonTypeRegistry.Entry<>(WrapperProtoCodecs.INT64, WrapperJsonCodecs.INT64),
            new JsonTypeRegistry.Entry<>(WrapperProtoCodecs.UINT64, WrapperJsonCodecs.UINT64),
            new JsonTypeRegistry.Entry<>(WrapperProtoCodecs.INT32, WrapperJsonCodecs.INT32),
            new JsonTypeRegistry.Entry<>(WrapperProtoCodecs.UINT32, WrapperJsonCodecs.UINT32),
            new JsonTypeRegistry.Entry<>(WrapperProtoCodecs.BOOL, WrapperJsonCodecs.BOOL),
            new JsonTypeRegistry.Entry<>(WrapperProtoCodecs.STRING, WrapperJsonCodecs.STRING),
            new JsonTypeRegistry.Entry<>(WrapperProtoCodecs.BYTES, WrapperJsonCodecs.BYTES));

        for (JsonTypeRegistry.Entry<?> entry : expected) {
            String fullName = entry.protoCodec().protoFullName();
            assertTrue(JsonTypeRegistry.EMPTY.contains(fullName), () -> "Missing built-in: " + fullName);
            JsonTypeRegistry.Entry<?> found = JsonTypeRegistry.EMPTY.find(fullName);
            assertNotNull(found);
            assertSame(entry.protoCodec(), found.protoCodec());
            assertSame(entry.jsonCodec(), found.jsonCodec());
        }
        assertFalse(JsonTypeRegistry.EMPTY.contains("test.Unregistered"));
        assertNull(JsonTypeRegistry.EMPTY.find("test.Unregistered"));
    }

    @Test
    void emptyBuilderBuildEqualsEmptyAndHasSameHashCode() {
        JsonTypeRegistry built = JsonTypeRegistry.builder().build();
        assertSame(JsonTypeRegistry.EMPTY, built);
        assertEquals(JsonTypeRegistry.EMPTY, built);
        assertEquals(JsonTypeRegistry.EMPTY.hashCode(), built.hashCode());
    }

    @Test
    void builderMutatingAfterBuildDoesNotAffectBuiltRegistry() {
        JsonTypeRegistry.Builder builder = JsonTypeRegistry.builder()
            .add(SAMPLE_PROTO_CODEC, SAMPLE_JSON_CODEC);
        JsonTypeRegistry first = builder.build();

        builder.add(EMPTY_PROTO_CODEC, EMPTY_JSON_CODEC);
        JsonTypeRegistry second = builder.build();

        assertTrue(first.contains(SAMPLE_FULL_NAME));
        assertFalse(first.contains(EMPTY_FULL_NAME));
        assertTrue(second.contains(SAMPLE_FULL_NAME));
        assertTrue(second.contains(EMPTY_FULL_NAME));
        assertNotEquals(first, second);
    }

    @Test
    void toBuilderCopiesEntriesAndPreservesValidation() {
        assertSame(JsonTypeRegistry.EMPTY, JsonTypeRegistry.EMPTY.toBuilder().build());

        JsonTypeRegistry base = JsonTypeRegistry.builder()
            .add(SAMPLE_PROTO_CODEC, SAMPLE_JSON_CODEC)
            .build();

        JsonTypeRegistry.Builder derivedBuilder = base.toBuilder();
        JsonTypeRegistry extended = derivedBuilder
            .add(EMPTY_PROTO_CODEC, EMPTY_JSON_CODEC)
            .build();

        assertTrue(base.contains(SAMPLE_FULL_NAME));
        assertFalse(base.contains(EMPTY_FULL_NAME));
        assertTrue(extended.contains(SAMPLE_FULL_NAME));
        assertTrue(extended.contains(EMPTY_FULL_NAME));
        assertEquals(base, base.toBuilder().build());

        // Duplicate conflicting registration and built-in override checks still apply.
        assertThrows(IllegalArgumentException.class, () ->
            base.toBuilder().add(new NoOpProtoCodec<>(SampleMsg.class, SAMPLE_FULL_NAME), SAMPLE_JSON_CODEC));
        assertThrows(IllegalArgumentException.class, () ->
            base.toBuilder().add(
                new NoOpProtoCodec<>(Instant.class, "google.protobuf.Timestamp"),
                TimestampJsonCodec.INSTANCE));
    }

    @Test
    void addByClassAndAddAllWork() {
        try {
            Protovia.register(SampleMsg.class, SAMPLE_PROTO_CODEC);
            JsonCodecLookup.register(SampleMsg.class, SAMPLE_JSON_CODEC);

            JsonTypeRegistry r1 = JsonTypeRegistry.builder().add(SampleMsg.class).build();
            assertTrue(r1.contains(SAMPLE_FULL_NAME));

            JsonTypeRegistry r2 = JsonTypeRegistry.builder()
                .addAll(r1)
                .add(EMPTY_PROTO_CODEC, EMPTY_JSON_CODEC)
                .build();
            assertTrue(r2.contains(SAMPLE_FULL_NAME));
            assertTrue(r2.contains(EMPTY_FULL_NAME));

            // Re-adding exact same entries via addAll is idempotent.
            JsonTypeRegistry r3 = JsonTypeRegistry.builder()
                .addAll(r2)
                .addAll(r1)
                .build();
            assertEquals(r2, r3);
            assertEquals(r2.hashCode(), r3.hashCode());
        } finally {
            Protovia.unregister(SampleMsg.class);
            JsonCodecLookup.unregister(SampleMsg.class);
        }
    }

    @Test
    void reAddingExactBuiltInSingletonsIsIdempotentNoOp() {
        JsonTypeRegistry built = JsonTypeRegistry.builder()
            .add(Instant.class)
            .add(Duration.class)
            .add(ProtoAny.class)
            .add(DoubleValue.class)
            .add(FloatValue.class)
            .add(Int64Value.class)
            .add(UInt64Value.class)
            .add(Int32Value.class)
            .add(UInt32Value.class)
            .add(BoolValue.class)
            .add(StringValue.class)
            .add(BytesValue.class)
            .add(TimestampProtoCodec.INSTANCE, TimestampJsonCodec.INSTANCE)
            .add(TimestampProtoCodec.INSTANCE.withLimits(1024, 16), TimestampJsonCodec.INSTANCE.withOptions(
                JsonOptions.builder().prettyPrint(true).build()))
            .build();
        assertEquals(JsonTypeRegistry.EMPTY, built);
        assertEquals(JsonTypeRegistry.EMPTY.hashCode(), built.hashCode());
    }

    @Test
    void rejectsOverridingBuiltInByNameOrByClass() {
        ProtoCodec<Instant> altTimestampProto = new NoOpProtoCodec<>(Instant.class, "google.protobuf.Timestamp");
        JsonCodec<Instant> altTimestampJson = new NoOpJsonCodec<>(Instant.class, "google.protobuf.Timestamp");

        // Override by protoFullName with different protoCodec
        assertThrows(IllegalArgumentException.class, () ->
            JsonTypeRegistry.builder().add(altTimestampProto, TimestampJsonCodec.INSTANCE));
        // Override by protoFullName with different jsonCodec
        assertThrows(IllegalArgumentException.class, () ->
            JsonTypeRegistry.builder().add(TimestampProtoCodec.INSTANCE, altTimestampJson));
        // Override by Java class even with custom protoFullName
        ProtoCodec<Instant> renamedInstantProto = new NoOpProtoCodec<>(Instant.class, "custom.Instant");
        JsonCodec<Instant> renamedInstantJson = new NoOpJsonCodec<>(Instant.class, "custom.Instant");
        assertThrows(IllegalArgumentException.class, () ->
            JsonTypeRegistry.builder().add(renamedInstantProto, renamedInstantJson));

        ProtoCodec<Int32Value> renamedInt32Proto = new NoOpProtoCodec<>(Int32Value.class, "custom.Int32");
        JsonCodec<Int32Value> renamedInt32Json = new NoOpJsonCodec<>(Int32Value.class, "custom.Int32");
        assertThrows(IllegalArgumentException.class, () ->
            JsonTypeRegistry.builder().add(renamedInt32Proto, renamedInt32Json));
    }

    @Test
    void rejectsInvalidDuplicateMismatchBlankAndNullArguments() {
        JsonTypeRegistry.Builder builder = JsonTypeRegistry.builder()
            .add(SAMPLE_PROTO_CODEC, SAMPLE_JSON_CODEC);

        // Duplicate custom full name mapped to different codec
        assertThrows(IllegalArgumentException.class, () ->
            builder.add(new NoOpProtoCodec<>(SampleMsg.class, SAMPLE_FULL_NAME), SAMPLE_JSON_CODEC));
        assertThrows(IllegalArgumentException.class, () ->
            builder.add(SAMPLE_PROTO_CODEC, new NoOpJsonCodec<>(SampleMsg.class, SAMPLE_FULL_NAME)));

        // Type mismatch
        addMismatchedType();

        // protoFullName mismatch
        assertThrows(IllegalArgumentException.class, () ->
            JsonTypeRegistry.builder().add(
                new NoOpProtoCodec<>(SampleMsg.class, "test.NameA"),
                new NoOpJsonCodec<>(SampleMsg.class, "test.NameB")));

        // Blank / null protoFullName
        assertThrows(IllegalArgumentException.class, () ->
            JsonTypeRegistry.builder().add(
                new NoOpProtoCodec<>(SampleMsg.class, "  "),
                new NoOpJsonCodec<>(SampleMsg.class, "  ")));
        assertThrows(IllegalArgumentException.class, () ->
            JsonTypeRegistry.builder().add(
                new NoOpProtoCodec<>(SampleMsg.class, null),
                new NoOpJsonCodec<>(SampleMsg.class, "test.NullName")));
        assertThrows(IllegalArgumentException.class, () ->
            JsonTypeRegistry.builder().add(
                new NoOpProtoCodec<>(SampleMsg.class, "test.NullName"),
                new NoOpJsonCodec<>(SampleMsg.class, "")));

        // Null args
        assertThrows(NullPointerException.class, () -> JsonTypeRegistry.builder().add(null, SAMPLE_JSON_CODEC));
        assertThrows(NullPointerException.class, () -> JsonTypeRegistry.builder().add(SAMPLE_PROTO_CODEC, null));
        assertThrows(NullPointerException.class, () -> JsonTypeRegistry.builder().add((Class<SampleMsg>) null));
        assertThrows(NullPointerException.class, () -> JsonTypeRegistry.builder().addAll(null));
        assertThrows(NullPointerException.class, () -> JsonTypeRegistry.EMPTY.find(null));
        assertThrows(NullPointerException.class, () -> JsonTypeRegistry.EMPTY.contains(null));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void addMismatchedType() {
        ProtoCodec rawProto = new NoOpProtoCodec<>(SampleMsg.class, "test.Mismatch");
        JsonCodec rawJson = new NoOpJsonCodec<>(EmptyMsg.class, "test.Mismatch");
        assertThrows(IllegalArgumentException.class, () ->
            JsonTypeRegistry.builder().add(rawProto, rawJson));
    }

    @Test
    void unwrapsBoundedProtoCodecAndConfiguredJsonCodec() {
        ProtoCodec<SampleMsg> bounded = SAMPLE_PROTO_CODEC.withLimits(1024, 16);
        JsonOptions pretty = JsonOptions.builder().prettyPrint(true).build();
        JsonCodec<SampleMsg> configured = SAMPLE_JSON_CODEC.withOptions(pretty);

        JsonTypeRegistry registry = JsonTypeRegistry.builder()
            .add(bounded, configured)
            .add(SAMPLE_PROTO_CODEC, SAMPLE_JSON_CODEC)
            .build();

        JsonTypeRegistry.Entry<?> entry = registry.find(SAMPLE_FULL_NAME);
        assertNotNull(entry);
        assertSame(SAMPLE_PROTO_CODEC, entry.protoCodec());
        assertSame(SAMPLE_JSON_CODEC, entry.jsonCodec());

        // Compact active options must not inherit prettyPrint baked into the configured codec passed to add().
        JsonCodec<ProtoAny> compactAny = AnyJsonCodec.INSTANCE.withOptions(
            JsonOptions.builder().typeRegistry(registry).prettyPrint(false).build());
        ProtoAny packed = SAMPLE_PROTO_CODEC.pack(new SampleMsg("ok", 3));
        assertEquals("{\"@type\":\"type.googleapis.com/test.SampleMsg\",\"name\":\"ok\",\"count\":3}",
            compactAny.toJson(packed));
    }

    @Test
    void boundedProtoCodecUnwrapsForAnyPackAndUnpack() {
        ProtoCodec<SampleMsg> tightlyBounded = SAMPLE_PROTO_CODEC.withLimits(4, 2);
        JsonTypeRegistry registry = JsonTypeRegistry.builder()
            .add(tightlyBounded, SAMPLE_JSON_CODEC)
            .build();

        JsonTypeRegistry.Entry<?> entry = registry.find(SAMPLE_FULL_NAME);
        assertNotNull(entry);
        assertSame(SAMPLE_PROTO_CODEC, entry.protoCodec());

        SampleMsg msg = new SampleMsg("payload-longer-than-4-bytes", 99);
        ProtoAny packed = SAMPLE_PROTO_CODEC.pack(msg);
        assertTrue(packed.value().length > 4);

        JsonCodec<ProtoAny> anyCodec = AnyJsonCodec.INSTANCE.withOptions(
            JsonOptions.builder().typeRegistry(registry).build());
        String json = anyCodec.toJson(packed);
        assertEquals(
            "{\"@type\":\"type.googleapis.com/test.SampleMsg\","
                + "\"name\":\"payload-longer-than-4-bytes\",\"count\":99}",
            json);
        ProtoAny unpackedAny = anyCodec.fromJson(json);
        assertEquals(msg, SAMPLE_PROTO_CODEC.unpack(unpackedAny));

        // Active JsonOptions limits still apply dynamically when packing/unpacking via AnyJsonCodec.
        JsonCodec<ProtoAny> limitedAny = AnyJsonCodec.INSTANCE.withOptions(
            JsonOptions.builder().typeRegistry(registry).limits(4, 2).build());
        ProtoException ex = assertThrows(ProtoException.class, () -> limitedAny.toJson(packed));
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED, ex.kind());
    }

    // ---- Hand-written test fixtures ----

    private static final String SAMPLE_FULL_NAME = "test.SampleMsg";
    private static final String EMPTY_FULL_NAME = "test.EmptyMsg";

    private record SampleMsg(String name, int count) {
    }

    private record EmptyMsg() {
    }

    private static final ProtoCodec<SampleMsg> SAMPLE_PROTO_CODEC = new ProtoCodec<>() {
        @Override
        public Class<SampleMsg> type() {
            return SampleMsg.class;
        }

        @Override
        public String protoFullName() {
            return SAMPLE_FULL_NAME;
        }

        @Override
        public int computeSize(SampleMsg v) {
            int size = 0;
            if (!v.name().isEmpty()) {
                size += CodedSize.string(1, v.name());
            }
            if (v.count() != 0) {
                size += CodedSize.int32(2, v.count());
            }
            return size;
        }

        @Override
        public void writeTo(ProtoWriter w, SampleMsg v) {
            if (!v.name().isEmpty()) {
                w.writeString(1, v.name());
            }
            if (v.count() != 0) {
                w.writeInt32(2, v.count());
            }
        }

        @Override
        public SampleMsg readFrom(ProtoReader r) {
            String name = "";
            int count = 0;
            while (r.readTag() != 0) {
                switch (r.fieldNumber()) {
                    case 1 -> name = r.readString();
                    case 2 -> count = r.readInt32();
                    default -> r.skipField();
                }
            }
            return new SampleMsg(name, count);
        }
    };

    private static final byte[] KEY_NAME = "\"name\":".getBytes(StandardCharsets.UTF_8);
    private static final byte[] KEY_COUNT = "\"count\":".getBytes(StandardCharsets.UTF_8);

    private static final JsonCodec<SampleMsg> SAMPLE_JSON_CODEC = new JsonCodec<>() {
        @Override
        public Class<SampleMsg> type() {
            return SampleMsg.class;
        }

        @Override
        public String protoFullName() {
            return SAMPLE_FULL_NAME;
        }

        @Override
        public void writeTo(JsonWriter w, SampleMsg v) {
            w.beginObject();
            if (!v.name().isEmpty()) {
                JsonSpi.writeRawFieldName(w, KEY_NAME);
                w.writeString(v.name());
            }
            if (v.count() != 0) {
                JsonSpi.writeRawFieldName(w, KEY_COUNT);
                w.writeInt32(v.count());
            }
            w.endObject();
        }

        @Override
        public SampleMsg readFrom(JsonReader r) {
            String name = "";
            int count = 0;
            r.beginObject();
            while (r.nextField()) {
                switch (r.fieldName()) {
                    case "name" -> name = r.readString();
                    case "count" -> count = r.readInt32();
                    default -> {
                        if (r.options().ignoreUnknownFields()) {
                            r.skipValue();
                        } else {
                            throw ProtoException.decodeError("unknown field: " + r.fieldName());
                        }
                    }
                }
            }
            r.endObject();
            return new SampleMsg(name, count);
        }
    };

    private static final ProtoCodec<EmptyMsg> EMPTY_PROTO_CODEC =
        new NoOpProtoCodec<>(EmptyMsg.class, EMPTY_FULL_NAME);

    private static final JsonCodec<EmptyMsg> EMPTY_JSON_CODEC =
        new NoOpJsonCodec<>(EmptyMsg.class, EMPTY_FULL_NAME);

    private static final class NoOpProtoCodec<T> extends ProtoCodec<T> {
        private final Class<T> type;
        private final String fullName;

        NoOpProtoCodec(Class<T> type, String fullName) {
            this.type = type;
            this.fullName = fullName;
        }

        @Override
        public Class<T> type() {
            return type;
        }

        @Override
        public String protoFullName() {
            return fullName;
        }

        @Override
        public int computeSize(T value) {
            return 0;
        }

        @Override
        public void writeTo(ProtoWriter writer, T value) {
        }

        @Override
        public T readFrom(ProtoReader reader) {
            return null;
        }
    }

    private static final class NoOpJsonCodec<T> extends JsonCodec<T> {
        private final Class<T> type;
        private final String fullName;

        NoOpJsonCodec(Class<T> type, String fullName) {
            this.type = type;
            this.fullName = fullName;
        }

        @Override
        public Class<T> type() {
            return type;
        }

        @Override
        public String protoFullName() {
            return fullName;
        }

        @Override
        public void writeTo(JsonWriter writer, T value) {
        }

        @Override
        public T readFrom(JsonReader reader) {
            return null;
        }
    }
}

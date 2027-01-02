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

package io.github.rawvoid.protovia.json.wkt;

import io.github.rawvoid.protovia.ProtoAny;
import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.ProtoLimits;
import io.github.rawvoid.protovia.ProtoCodec;
import io.github.rawvoid.protovia.json.JsonCodec;
import io.github.rawvoid.protovia.json.JsonOptions;
import io.github.rawvoid.protovia.json.JsonTypeRegistry;
import io.github.rawvoid.protovia.json.io.JsonReader;
import io.github.rawvoid.protovia.json.io.JsonSpi;
import io.github.rawvoid.protovia.json.io.JsonWriter;
import io.github.rawvoid.protovia.json.runtime.GeneratedJsonCodec;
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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnyJsonCodecTest {

    private static ProtoException assertProtoFailure(ProtoException.Kind expected, Runnable action) {
        ProtoException ex = assertThrows(ProtoException.class, action::run);
        assertEquals(expected, ex.kind(), () -> "Unexpected kind for message: " + ex.getMessage());
        return ex;
    }

    private final JsonTypeRegistry registry = JsonTypeRegistry.builder()
        .add(SAMPLE_PROTO_CODEC, SAMPLE_JSON_CODEC)
        .add(EMPTY_PROTO_CODEC, EMPTY_JSON_CODEC)
        .add(CHILD_PROTO_CODEC, CHILD_JSON_CODEC)
        .add(OUTER_PROTO_CODEC, OUTER_JSON_CODEC)
        .add(NODE_PROTO_CODEC, NODE_JSON_CODEC)
        .add(REPEATED_INT32_PROTO_CODEC, REPEATED_INT32_JSON_CODEC)
        .build();

    private final JsonCodec<ProtoAny> anyCodec = AnyJsonCodec.INSTANCE.withOptions(
        JsonOptions.builder().typeRegistry(registry).build());

    private final JsonCodec<ProtoAny> ignoringAnyCodec = AnyJsonCodec.INSTANCE.withOptions(
        JsonOptions.builder().typeRegistry(registry).ignoreUnknownFields(true).build());

    private final JsonCodec<ProtoAny> prettyAnyCodec = AnyJsonCodec.INSTANCE.withOptions(
        JsonOptions.builder().typeRegistry(registry).prettyPrint(true).build());

    @Test
    void emptyAnyRoundTripsAsEmptyObject() {
        ProtoAny empty = new ProtoAny("", new byte[0]);
        assertEquals("{}", anyCodec.toJson(empty));
        assertEquals(empty, anyCodec.fromJson("{}"));
        assertEquals(empty, anyCodec.fromJson("  {  }  "));
    }

    @Test
    void invalidTypeUrlsRejected() {
        ProtoAny emptyUrlWithBytes = new ProtoAny("", new byte[]{1, 2});
        assertProtoFailure(ProtoException.Kind.ENCODE_ERROR, () -> anyCodec.toJson(emptyUrlWithBytes));

        for (String badUrl : List.of("no-slash", "type.googleapis.com/", "/")) {
            ProtoAny bad = new ProtoAny(badUrl, new byte[0]);
            assertProtoFailure(ProtoException.Kind.ENCODE_ERROR, () -> anyCodec.toJson(bad));
            assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
                () -> anyCodec.fromJson("{\"@type\":\"" + badUrl + "\"}"));
        }

        assertProtoFailure(ProtoException.Kind.DECODE_ERROR, () -> anyCodec.fromJson("{\"@type\":\"\"}"));
    }

    @Test
    void customDomainPrefixPreservedVerbatim() {
        String customUrl = "example.com/pkg/" + SAMPLE_FULL_NAME;
        SampleMsg msg = new SampleMsg("hi", 9);
        ProtoAny packed = new ProtoAny(customUrl, SAMPLE_PROTO_CODEC.toBytes(msg));

        String json = anyCodec.toJson(packed);
        assertEquals("{\"@type\":\"" + customUrl + "\",\"name\":\"hi\",\"count\":9}", json);

        ProtoAny decoded = anyCodec.fromJson(json);
        assertEquals(customUrl, decoded.typeUrl());
        assertEquals(msg, SAMPLE_PROTO_CODEC.fromBytes(decoded.value()));
    }

    @Test
    void unregisteredTypeThrowsTypeMismatchEvenWhenIgnoringUnknownFields() {
        String unknownUrl = "type.googleapis.com/example.Unknown";
        ProtoAny unknown = new ProtoAny(unknownUrl, new byte[0]);
        assertProtoFailure(ProtoException.Kind.TYPE_MISMATCH, () -> anyCodec.toJson(unknown));
        assertProtoFailure(ProtoException.Kind.TYPE_MISMATCH, () -> ignoringAnyCodec.toJson(unknown));

        String json = "{\"@type\":\"" + unknownUrl + "\",\"x\":1}";
        assertProtoFailure(ProtoException.Kind.TYPE_MISMATCH, () -> anyCodec.fromJson(json));
        assertProtoFailure(ProtoException.Kind.TYPE_MISMATCH, () -> ignoringAnyCodec.fromJson(json));
    }

    @Test
    void regularMessageTypePositionsAndValidation() {
        SampleMsg expected = new SampleMsg("alpha", 42);
        String typeUrl = ProtoAny.typeUrl(SAMPLE_FULL_NAME);

        // @type first, middle, last
        String first = "{\"@type\":\"" + typeUrl + "\",\"name\":\"alpha\",\"count\":42}";
        String middle = "{\"name\":\"alpha\",\"@type\":\"" + typeUrl + "\",\"count\":42}";
        String last = "{\"name\":\"alpha\",\"count\":42,\"@type\":\"" + typeUrl + "\"}";
        for (String json : List.of(first, middle, last)) {
            ProtoAny decoded = anyCodec.fromJson(json);
            assertEquals(typeUrl, decoded.typeUrl());
            assertEquals(expected, SAMPLE_PROTO_CODEC.unpack(decoded));
        }
        assertEquals(first, anyCodec.toJson(SAMPLE_PROTO_CODEC.pack(expected)));

        // Duplicate @type rejected even when not first
        String dupFirst = "{\"@type\":\"" + typeUrl + "\",\"name\":\"alpha\",\"@type\":\"" + typeUrl + "\"}";
        String dupLater = "{\"name\":\"alpha\",\"@type\":\"" + typeUrl + "\",\"count\":42,\"@type\":\"" + typeUrl + "\"}";
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR, () -> anyCodec.fromJson(dupFirst));
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR, () -> anyCodec.fromJson(dupLater));

        // Missing @type in non-empty object
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
            () -> anyCodec.fromJson("{\"name\":\"alpha\",\"count\":42}"));

        // Empty regular message inside Any
        String emptyUrl = ProtoAny.typeUrl(EMPTY_FULL_NAME);
        ProtoAny emptyPacked = EMPTY_PROTO_CODEC.pack(EmptyMsg.INSTANCE);
        assertEquals("{\"@type\":\"" + emptyUrl + "\"}", anyCodec.toJson(emptyPacked));
        assertEquals(emptyPacked, anyCodec.fromJson("{\"@type\":\"" + emptyUrl + "\"}"));
    }

    @Test
    void nestedObjectAndNestedAnyInsideRegularMessageInsideAny() {
        ProtoAny innerWkt = WrapperProtoCodecs.INT32.pack(new Int32Value(77));
        ChildWithTypeField child = new ChildWithTypeField("child-type-marker", "lbl");
        OuterMsg outer = new OuterMsg("root", child, innerWkt);
        ProtoAny outerPacked = OUTER_PROTO_CODEC.pack(outer);

        String json = anyCodec.toJson(outerPacked);
        assertEquals(
            "{\"@type\":\"type.googleapis.com/test.OuterMsg\","
                + "\"name\":\"root\","
                + "\"child\":{\"@type\":\"child-type-marker\",\"label\":\"lbl\"},"
                + "\"nestedAny\":{\"@type\":\"type.googleapis.com/google.protobuf.Int32Value\",\"value\":77}}",
            json);

        // Put outer @type after child and nestedAny to exercise two-pass scanning + scoped ignore.
        String reordered =
            "{\"child\":{\"@type\":\"child-type-marker\",\"label\":\"lbl\"},"
                + "\"nestedAny\":{\"@type\":\"type.googleapis.com/google.protobuf.Int32Value\",\"value\":77},"
                + "\"@type\":\"type.googleapis.com/test.OuterMsg\","
                + "\"name\":\"root\"}";
        OuterMsg decoded = OUTER_PROTO_CODEC.unpack(anyCodec.fromJson(reordered));
        assertEquals(outer, decoded);
        assertEquals("child-type-marker", decoded.child().atType());

        // Duplicate outer @type after nestedAny must still be rejected.
        String dupAfterNested =
            "{\"@type\":\"type.googleapis.com/test.OuterMsg\","
                + "\"nestedAny\":{\"@type\":\"type.googleapis.com/google.protobuf.Int32Value\",\"value\":77},"
                + "\"@type\":\"type.googleapis.com/test.OuterMsg\"}";
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR, () -> anyCodec.fromJson(dupAfterNested));

        // Nested Any wrapping another regular message inside OuterMsg inside Any.
        OuterMsg nestedRegularOuter = new OuterMsg("outer", child, SAMPLE_PROTO_CODEC.pack(new SampleMsg("inner", 5)));
        ProtoAny nestedRegularPacked = OUTER_PROTO_CODEC.pack(nestedRegularOuter);
        String nestedRegularJson = anyCodec.toJson(nestedRegularPacked);
        assertEquals(nestedRegularOuter, OUTER_PROTO_CODEC.unpack(anyCodec.fromJson(nestedRegularJson)));
    }

    @Test
    void prettyPrintInlinedAndWktAny() {
        ProtoAny samplePacked = SAMPLE_PROTO_CODEC.pack(new SampleMsg("hello", 7));
        assertEquals("""
            {
              "@type": "type.googleapis.com/test.SampleMsg",
              "name": "hello",
              "count": 7
            }""", prettyAnyCodec.toJson(samplePacked));

        ProtoAny intPacked = WrapperProtoCodecs.INT32.pack(new Int32Value(42));
        assertEquals("""
            {
              "@type": "type.googleapis.com/google.protobuf.Int32Value",
              "value": 42
            }""", prettyAnyCodec.toJson(intPacked));

        ProtoAny emptyPacked = EMPTY_PROTO_CODEC.pack(EmptyMsg.INSTANCE);
        assertEquals("""
            {
              "@type": "type.googleapis.com/test.EmptyMsg"
            }""", prettyAnyCodec.toJson(emptyPacked));

        assertEquals("{}", prettyAnyCodec.toJson(new ProtoAny("", new byte[0])));

        ProtoAny nestedAny = AnyProtoCodec.INSTANCE.pack(intPacked);
        assertEquals("""
            {
              "@type": "type.googleapis.com/google.protobuf.Any",
              "value": {
                "@type": "type.googleapis.com/google.protobuf.Int32Value",
                "value": 42
              }
            }""", prettyAnyCodec.toJson(nestedAny));
    }

    @Test
    void regularAnyUnknownFieldsRespectIgnoringUnknownFields() {
        String json = "{\"@type\":\"type.googleapis.com/test.SampleMsg\","
            + "\"name\":\"alpha\",\"extra\":{\"nested\":[1,2]},\"count\":42}";
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR, () -> anyCodec.fromJson(json));
        ProtoAny decoded = ignoringAnyCodec.fromJson(json);
        assertEquals(new SampleMsg("alpha", 42), SAMPLE_PROTO_CODEC.unpack(decoded));
    }

    @Test
    void allTwelveBuiltInWktCodecsReportSpecialJsonMapping() {
        List<JsonCodec<?>> allBuiltIns = List.of(
            TimestampJsonCodec.INSTANCE,
            DurationJsonCodec.INSTANCE,
            AnyJsonCodec.INSTANCE,
            WrapperJsonCodecs.DOUBLE,
            WrapperJsonCodecs.FLOAT,
            WrapperJsonCodecs.INT64,
            WrapperJsonCodecs.UINT64,
            WrapperJsonCodecs.INT32,
            WrapperJsonCodecs.UINT32,
            WrapperJsonCodecs.BOOL,
            WrapperJsonCodecs.STRING,
            WrapperJsonCodecs.BYTES);
        assertEquals(12, allBuiltIns.size());
        for (JsonCodec<?> codec : allBuiltIns) {
            assertTrue(codec.hasSpecialJsonMapping(),
                () -> "Expected hasSpecialJsonMapping() == true for " + codec.protoFullName());
        }
    }

    @Test
    void specialWktInsideAnyRoundTrips() {
        Instant ts = Instant.parse("2026-05-06T07:08:09.123Z");
        ProtoAny tsAny = TimestampProtoCodec.INSTANCE.pack(ts);
        assertEquals("{\"@type\":\"type.googleapis.com/google.protobuf.Timestamp\",\"value\":\"2026-05-06T07:08:09.123Z\"}",
            anyCodec.toJson(tsAny));
        assertEquals(ts, TimestampProtoCodec.INSTANCE.unpack(anyCodec.fromJson(anyCodec.toJson(tsAny))));

        Duration dur = Duration.ofSeconds(-1, 500_000_000);
        ProtoAny durAny = DurationProtoCodec.INSTANCE.pack(dur);
        assertEquals("{\"@type\":\"type.googleapis.com/google.protobuf.Duration\",\"value\":\"-0.500s\"}",
            anyCodec.toJson(durAny));
        assertEquals(dur, DurationProtoCodec.INSTANCE.unpack(anyCodec.fromJson(anyCodec.toJson(durAny))));

        ProtoAny intAny = WrapperProtoCodecs.INT32.pack(new Int32Value(-12));
        assertEquals("{\"@type\":\"type.googleapis.com/google.protobuf.Int32Value\",\"value\":-12}",
            anyCodec.toJson(intAny));
        assertEquals(new Int32Value(-12), WrapperProtoCodecs.INT32.unpack(anyCodec.fromJson(anyCodec.toJson(intAny))));

        ProtoAny doubleAny = WrapperProtoCodecs.DOUBLE.pack(new DoubleValue(1.5));
        assertEquals("{\"@type\":\"type.googleapis.com/google.protobuf.DoubleValue\",\"value\":1.5}",
            anyCodec.toJson(doubleAny));
        assertEquals(new DoubleValue(1.5),
            WrapperProtoCodecs.DOUBLE.unpack(anyCodec.fromJson(anyCodec.toJson(doubleAny))));

        ProtoAny floatAny = WrapperProtoCodecs.FLOAT.pack(new FloatValue(2.5f));
        assertEquals("{\"@type\":\"type.googleapis.com/google.protobuf.FloatValue\",\"value\":2.5}",
            anyCodec.toJson(floatAny));
        assertEquals(new FloatValue(2.5f),
            WrapperProtoCodecs.FLOAT.unpack(anyCodec.fromJson(anyCodec.toJson(floatAny))));

        ProtoAny int64Any = WrapperProtoCodecs.INT64.pack(new Int64Value(-1234567890123L));
        assertEquals("{\"@type\":\"type.googleapis.com/google.protobuf.Int64Value\",\"value\":\"-1234567890123\"}",
            anyCodec.toJson(int64Any));
        assertEquals(new Int64Value(-1234567890123L),
            WrapperProtoCodecs.INT64.unpack(anyCodec.fromJson(anyCodec.toJson(int64Any))));

        ProtoAny uint64Any = WrapperProtoCodecs.UINT64.pack(new UInt64Value(-1L));
        assertEquals("{\"@type\":\"type.googleapis.com/google.protobuf.UInt64Value\",\"value\":\"18446744073709551615\"}",
            anyCodec.toJson(uint64Any));
        assertEquals(new UInt64Value(-1L),
            WrapperProtoCodecs.UINT64.unpack(anyCodec.fromJson(anyCodec.toJson(uint64Any))));

        ProtoAny uint32Any = WrapperProtoCodecs.UINT32.pack(new UInt32Value(-1));
        assertEquals("{\"@type\":\"type.googleapis.com/google.protobuf.UInt32Value\",\"value\":4294967295}",
            anyCodec.toJson(uint32Any));
        assertEquals(new UInt32Value(-1),
            WrapperProtoCodecs.UINT32.unpack(anyCodec.fromJson(anyCodec.toJson(uint32Any))));

        ProtoAny boolAny = WrapperProtoCodecs.BOOL.pack(new BoolValue(true));
        assertEquals("{\"@type\":\"type.googleapis.com/google.protobuf.BoolValue\",\"value\":true}",
            anyCodec.toJson(boolAny));
        assertEquals(new BoolValue(true),
            WrapperProtoCodecs.BOOL.unpack(anyCodec.fromJson(anyCodec.toJson(boolAny))));

        ProtoAny strAny = WrapperProtoCodecs.STRING.pack(new StringValue("abc"));
        assertEquals("{\"@type\":\"type.googleapis.com/google.protobuf.StringValue\",\"value\":\"abc\"}",
            anyCodec.toJson(strAny));
        assertEquals(new StringValue("abc"), WrapperProtoCodecs.STRING.unpack(anyCodec.fromJson(anyCodec.toJson(strAny))));

        byte[] raw = {1, 2, 3};
        ProtoAny bytesAny = WrapperProtoCodecs.BYTES.pack(new BytesValue(raw));
        assertEquals("{\"@type\":\"type.googleapis.com/google.protobuf.BytesValue\",\"value\":\"AQID\"}",
            anyCodec.toJson(bytesAny));
        assertEquals(new BytesValue(raw), WrapperProtoCodecs.BYTES.unpack(anyCodec.fromJson(anyCodec.toJson(bytesAny))));

        ProtoAny nestedAny = AnyProtoCodec.INSTANCE.pack(strAny);
        String nestedJson = anyCodec.toJson(nestedAny);
        assertEquals(
            "{\"@type\":\"type.googleapis.com/google.protobuf.Any\","
                + "\"value\":{\"@type\":\"type.googleapis.com/google.protobuf.StringValue\",\"value\":\"abc\"}}",
            nestedJson);
        assertEquals(nestedAny, anyCodec.fromJson(nestedJson));
    }

    @Test
    void specialWktValidationOmittedValueNullDuplicateUnknownAndEscapedAtType() {
        String tsUrl = "type.googleapis.com/google.protobuf.Timestamp";

        // Omitted value -> empty byte[0] payload
        ProtoAny omitted = anyCodec.fromJson("{\"@type\":\"" + tsUrl + "\"}");
        assertEquals(tsUrl, omitted.typeUrl());
        assertEquals(0, omitted.value().length);

        // "value": null rejected
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
            () -> anyCodec.fromJson("{\"@type\":\"" + tsUrl + "\",\"value\":null}"));
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
            () -> anyCodec.fromJson("{\"@type\":\"type.googleapis.com/google.protobuf.Int32Value\",\"value\":null}"));
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
            () -> anyCodec.fromJson("{\"@type\":\"type.googleapis.com/google.protobuf.Any\",\"value\":null}"));

        // Duplicate "value" rejected
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
            () -> anyCodec.fromJson(
                "{\"@type\":\"" + tsUrl + "\",\"value\":\"2026-01-01T00:00:00Z\",\"value\":\"2026-01-02T00:00:00Z\"}"));

        // Duplicate "@type" rejected
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
            () -> anyCodec.fromJson(
                "{\"@type\":\"" + tsUrl + "\",\"value\":\"2026-01-01T00:00:00Z\",\"@type\":\"" + tsUrl + "\"}"));

        // Extra unknown key rejected unless ignoreUnknownFields == true
        String withExtra = "{\"@type\":\"" + tsUrl + "\",\"value\":\"2026-01-01T00:00:00Z\",\"extra\":{\"nested\":1}}";
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR, () -> anyCodec.fromJson(withExtra));
        ProtoAny ignored = ignoringAnyCodec.fromJson(withExtra);
        assertEquals(Instant.parse("2026-01-01T00:00:00Z"), TimestampProtoCodec.INSTANCE.unpack(ignored));

        // Escaped "\u0040type" works for both WKT and regular message Any
        String escapedWkt = "{\"\\u0040type\":\"" + tsUrl + "\",\"value\":\"2026-01-01T00:00:00Z\"}";
        assertEquals(Instant.parse("2026-01-01T00:00:00Z"),
            TimestampProtoCodec.INSTANCE.unpack(anyCodec.fromJson(escapedWkt)));

        String escapedRegular = "{\"\\u0040type\":\"type.googleapis.com/test.SampleMsg\",\"name\":\"esc\",\"count\":3}";
        assertEquals(new SampleMsg("esc", 3), SAMPLE_PROTO_CODEC.unpack(anyCodec.fromJson(escapedRegular)));

        // Special WKT Any with @type not first
        String typeAfterValue = "{\"value\":42,\"@type\":\"type.googleapis.com/google.protobuf.Int32Value\"}";
        assertEquals(new Int32Value(42), WrapperProtoCodecs.INT32.unpack(anyCodec.fromJson(typeAfterValue)));

        // Unknown field before @type on special WKT Any
        String unknownBeforeType =
            "{\"extra\":{\"nested\":1},\"@type\":\"type.googleapis.com/google.protobuf.Int32Value\",\"value\":42}";
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR, () -> anyCodec.fromJson(unknownBeforeType));
        assertEquals(new Int32Value(42),
            WrapperProtoCodecs.INT32.unpack(ignoringAnyCodec.fromJson(unknownBeforeType)));

        // Non-string @type rejected with WIRE_FORMAT
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR, () -> anyCodec.fromJson("{\"@type\":null}"));
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR, () -> anyCodec.fromJson("{\"@type\":123}"));
    }

    @Test
    void utf16CjkPayloadAtTypeAndValueDualArgFieldMatch() {
        String regularReordered =
            "{\"name\":\"中文🚀\",\"@type\":\"type.googleapis.com/test.SampleMsg\",\"count\":7}";
        String wktReordered =
            "{\"value\":\"日本語テスト\",\"@type\":\"type.googleapis.com/google.protobuf.StringValue\"}";
        String wktCanonical =
            "{\"@type\":\"type.googleapis.com/google.protobuf.StringValue\",\"value\":\"日本語テスト\"}";

        for (boolean utf8 : new boolean[]{false, true}) {
            ProtoAny regDecoded = utf8
                ? anyCodec.fromBytes(regularReordered.getBytes(StandardCharsets.UTF_8))
                : anyCodec.fromJson(regularReordered);
            assertEquals(new SampleMsg("中文🚀", 7), SAMPLE_PROTO_CODEC.unpack(regDecoded));

            for (String wktJson : List.of(wktReordered, wktCanonical)) {
                ProtoAny wktDecoded = utf8
                    ? anyCodec.fromBytes(wktJson.getBytes(StandardCharsets.UTF_8))
                    : anyCodec.fromJson(wktJson);
                assertEquals(new StringValue("日本語テスト"), WrapperProtoCodecs.STRING.unpack(wktDecoded));
            }
        }
    }

    @Test
    void embeddedBinaryLimitsAndErrors() {
        // toJson when ProtoAny.value().length > maxMessageSize -> LIMIT_EXCEEDED
        JsonOptions smallSizeOpts = JsonOptions.builder()
            .limits(ProtoLimits.of(16, 10))
            .typeRegistry(registry)
            .build();
        ProtoAny oversized = SAMPLE_PROTO_CODEC.pack(new SampleMsg("12345678901234567890", 1));
        assertTrue(oversized.value().length > 16);
        assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
            () -> AnyJsonCodec.INSTANCE.withOptions(smallSizeOpts).toJson(oversized));

        // toJson when nested binary message inside Any exceeds maxDepth - writer.depth() -> LIMIT_EXCEEDED
        JsonOptions depth3Opts = JsonOptions.builder()
            .limits(ProtoLimits.of(65_536, 3))
            .typeRegistry(registry)
            .build();
        JsonOptions depth2Opts = JsonOptions.builder()
            .limits(ProtoLimits.of(65_536, 2))
            .typeRegistry(registry)
            .build();
        ProtoAny threeLevel = NODE_PROTO_CODEC.pack(new NodeMsg(new NodeMsg(new NodeMsg(null))));
        // Top-level writer.depth() == 0 with maxDepth = 3 succeeds (2 nested binary reads, 3 JSON objects).
        assertEquals(
            "{\"@type\":\"type.googleapis.com/test.NodeMsg\",\"child\":{\"child\":{}}}",
            AnyJsonCodec.INSTANCE.withOptions(depth3Opts).toJson(threeLevel));
        // Inside an object writer.depth() == 1 with maxDepth = 2 leaves remaining maxDepth = 1,
        // so binary decoding fails on the 2nd nested read before JSON encoding begins.
        JsonWriter nestedWriter = JsonWriter.of(depth2Opts);
        nestedWriter.beginObject();
        nestedWriter.writeFieldName("any");
        ProtoException depthEx = assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
            () -> AnyJsonCodec.INSTANCE.writeTo(nestedWriter, threeLevel));
        assertTrue(depthEx.getMessage().contains("message nesting exceeds max depth 1"),
            () -> "Expected binary depth failure, got: " + depthEx.getMessage());

        // toJson with corrupted binary payload inside Any -> WIRE_FORMAT
        ProtoAny corrupted = new ProtoAny(ProtoAny.typeUrl(SAMPLE_FULL_NAME), new byte[]{0x08});
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR, () -> anyCodec.toJson(corrupted));

        // toJson with out-of-range binary Timestamp / Duration inside Any -> ENCODE_ERROR
        ProtoAny badTs = TimestampProtoCodec.INSTANCE.pack(
            Instant.ofEpochSecond(TimestampJsonCodec.MAX_SECONDS + 1, 0));
        assertProtoFailure(ProtoException.Kind.ENCODE_ERROR, () -> anyCodec.toJson(badTs));

        ProtoAny badDur = DurationProtoCodec.INSTANCE.pack(
            Duration.ofSeconds(DurationJsonCodec.MAX_SECONDS + 1));
        assertProtoFailure(ProtoException.Kind.ENCODE_ERROR, () -> anyCodec.toJson(badDur));

        // fromJson where JSON fits maxMessageSize but re-encoded binary exceeds maxMessageSize -> LIMIT_EXCEEDED
        String expandingJson = "{\"@type\":\"type.googleapis.com/" + REPEATED_INT32_FULL_NAME + "\","
            + "\"values\":[-1,-1,-1,-1,-1,-1,-1,-1,-1,-1]}";
        byte[] binaryBytes = REPEATED_INT32_PROTO_CODEC.toBytes(
            new RepeatedInt32Msg(List.of(-1, -1, -1, -1, -1, -1, -1, -1, -1, -1)));
        int maxSize = 100;
        assertTrue(expandingJson.getBytes(StandardCharsets.UTF_8).length <= maxSize);
        assertTrue(binaryBytes.length > maxSize);
        JsonOptions expansionLimitOpts = JsonOptions.builder()
            .limits(ProtoLimits.of(maxSize, 10))
            .typeRegistry(registry)
            .build();
        assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
            () -> AnyJsonCodec.INSTANCE.withOptions(expansionLimitOpts).fromJson(expandingJson));
    }

    @Test
    void depthLimitExceededThrowsLimitExceededNotIllegalArgument() {
        JsonOptions depth1Opts = JsonOptions.builder()
            .limits(ProtoLimits.of(65_536, 1))
            .typeRegistry(registry)
            .build();

        ProtoAny leaf = WrapperProtoCodecs.INT32.pack(new Int32Value(7));
        ProtoAny nested = AnyProtoCodec.INSTANCE.pack(leaf);

        // Encode at depth == maxDepth (1): outer Any opens '{' (depth becomes 1), then inner Any checks depth >= maxDepth.
        assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
            () -> AnyJsonCodec.INSTANCE.withOptions(depth1Opts).toJson(nested));

        // Encode Any directly inside a container object at depth == maxDepth (1).
        JsonWriter writer = JsonWriter.of(depth1Opts);
        writer.beginObject();
        writer.writeFieldName("any");
        assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
            () -> AnyJsonCodec.INSTANCE.writeTo(writer, leaf));

        // Decode at depth == maxDepth (1): outer Any opens '{' (depth becomes 1), then inner Any calls beginObject().
        String nestedJson = "{\"@type\":\"type.googleapis.com/google.protobuf.Any\","
            + "\"value\":{\"@type\":\"type.googleapis.com/google.protobuf.Int32Value\",\"value\":7}}";
        assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
            () -> AnyJsonCodec.INSTANCE.withOptions(depth1Opts).fromJson(nestedJson));

        // Decode Any directly inside a container object at depth == maxDepth (1).
        JsonReader reader = JsonReader.of("{\"any\":{\"@type\":\"type.googleapis.com/google.protobuf.Int32Value\",\"value\":7}}",
            depth1Opts);
        reader.beginObject();
        assertTrue(reader.nextField());
        assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
            () -> AnyJsonCodec.INSTANCE.readFrom(reader));
    }

    @Test
    void writeEntryCleansUpPendingAnyStateOnDelegateFailure() {
        JsonCodec<EmptyMsg> throwingCodec = new JsonCodec<>() {
            @Override
            public Class<EmptyMsg> type() {
                return EmptyMsg.class;
            }

            @Override
            public String protoFullName() {
                return EMPTY_FULL_NAME;
            }

            @Override
            public void writeTo(JsonWriter writer, EmptyMsg value) {
                throw new IllegalStateException("boom before beginObject");
            }

            @Override
            public EmptyMsg readFrom(JsonReader reader) {
                return EmptyMsg.INSTANCE;
            }
        };
        JsonCodec<EmptyMsg> nonObjectCodec = new JsonCodec<>() {
            @Override
            public Class<EmptyMsg> type() {
                return EmptyMsg.class;
            }

            @Override
            public String protoFullName() {
                return EMPTY_FULL_NAME;
            }

            @Override
            public void writeTo(JsonWriter writer, EmptyMsg value) {
                // Intentionally does not call beginObject()
            }

            @Override
            public EmptyMsg readFrom(JsonReader reader) {
                return EmptyMsg.INSTANCE;
            }
        };

        ProtoAny emptyPacked = EMPTY_PROTO_CODEC.pack(EmptyMsg.INSTANCE);

        JsonOptions throwingOpts = JsonOptions.builder()
            .typeRegistry(JsonTypeRegistry.builder().add(EMPTY_PROTO_CODEC, throwingCodec).build())
            .build();
        JsonWriter writer = JsonWriter.of(throwingOpts);
        IllegalStateException thrown = assertThrows(
            IllegalStateException.class,
            () -> AnyJsonCodec.INSTANCE.writeTo(writer, emptyPacked));
        assertEquals("boom before beginObject", thrown.getMessage());

        // pendingAnyTypeUrl must have been cleared so a subsequent beginAnyObject succeeds.
        JsonSpi.beginAnyObject(writer, emptyPacked.typeUrl());
        writer.beginObject();
        writer.endObject();
        JsonSpi.endAnyObject(writer);
        assertEquals("{\"@type\":\"" + emptyPacked.typeUrl() + "\"}", writer.toJsonString());

        // Delegate returning normally without calling beginObject() still throws ENCODE_ERROR.
        JsonOptions nonObjectOpts = JsonOptions.builder()
            .typeRegistry(JsonTypeRegistry.builder().add(EMPTY_PROTO_CODEC, nonObjectCodec).build())
            .build();
        assertProtoFailure(ProtoException.Kind.ENCODE_ERROR,
            () -> AnyJsonCodec.INSTANCE.withOptions(nonObjectOpts).toJson(emptyPacked));
    }

    @Test
    void canonicalAtTypeFirstFastPathUtf8AndStringWithWhitespaceAndEdgeCases() {
        SampleMsg sample = new SampleMsg("fast", 99);
        Instant ts = Instant.parse("2026-05-06T07:08:09.123Z");
        String sampleType = ProtoAny.typeUrl(SAMPLE_FULL_NAME);
        String tsType = "type.googleapis.com/google.protobuf.Timestamp";

        // Both UTF-8 bytes and String inputs for compact, spaced, and pretty-printed @type-first
        List<String> sampleVariants = List.of(
            "{\"@type\":\"" + sampleType + "\",\"name\":\"fast\",\"count\":99}",
            "  {  \"@type\" : \"" + sampleType + "\" , \"name\" : \"fast\" , \"count\" : 99 }  ",
            prettyAnyCodec.toJson(SAMPLE_PROTO_CODEC.pack(sample)));
        for (String json : sampleVariants) {
            assertEquals(sample, SAMPLE_PROTO_CODEC.unpack(anyCodec.fromJson(json)));
            assertEquals(sample,
                SAMPLE_PROTO_CODEC.unpack(anyCodec.fromBytes(json.getBytes(StandardCharsets.UTF_8))));
        }

        List<String> tsVariants = List.of(
            "{\"@type\":\"" + tsType + "\",\"value\":\"2026-05-06T07:08:09.123Z\"}",
            " { \"@type\" : \"" + tsType + "\" , \"value\" : \"2026-05-06T07:08:09.123Z\" } ",
            prettyAnyCodec.toJson(TimestampProtoCodec.INSTANCE.pack(ts)));
        for (String json : tsVariants) {
            assertEquals(ts, TimestampProtoCodec.INSTANCE.unpack(anyCodec.fromJson(json)));
            assertEquals(ts,
                TimestampProtoCodec.INSTANCE.unpack(anyCodec.fromBytes(json.getBytes(StandardCharsets.UTF_8))));
        }

        // Empty {} on both UTF-8 and String readers
        ProtoAny empty = new ProtoAny("", new byte[0]);
        for (String json : List.of("{}", "  {  }  ")) {
            assertEquals(empty, anyCodec.fromJson(json));
            assertEquals(empty, anyCodec.fromBytes(json.getBytes(StandardCharsets.UTF_8)));
        }

        // Key starting with "@type" prefix (not equal to "@type") falls back cleanly
        String prefixKey = "{\"@type_extra\":1,\"@type\":\"" + sampleType + "\",\"name\":\"fast\",\"count\":99}";
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR, () -> anyCodec.fromJson(prefixKey));
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
            () -> anyCodec.fromBytes(prefixKey.getBytes(StandardCharsets.UTF_8)));
        assertEquals(sample, SAMPLE_PROTO_CODEC.unpack(ignoringAnyCodec.fromJson(prefixKey)));
        assertEquals(sample,
            SAMPLE_PROTO_CODEC.unpack(ignoringAnyCodec.fromBytes(prefixKey.getBytes(StandardCharsets.UTF_8))));

        // Outer @type-first regular message containing inner out-of-order @type regular message
        ChildWithTypeField child = new ChildWithTypeField("c-type", "lbl");
        OuterMsg outer = new OuterMsg("o", child, SAMPLE_PROTO_CODEC.pack(sample));
        String outerFirstInnerReordered =
            "{\"@type\":\"type.googleapis.com/test.OuterMsg\","
                + "\"name\":\"o\","
                + "\"child\":{\"@type\":\"c-type\",\"label\":\"lbl\"},"
                + "\"nestedAny\":{\"name\":\"fast\",\"count\":99,\"@type\":\"" + sampleType + "\"}}";
        assertEquals(outer, OUTER_PROTO_CODEC.unpack(anyCodec.fromJson(outerFirstInnerReordered)));
        assertEquals(outer, OUTER_PROTO_CODEC.unpack(
            anyCodec.fromBytes(outerFirstInnerReordered.getBytes(StandardCharsets.UTF_8))));

        // Syntax errors on @type-first fast path rejected on both UTF-8 and String readers
        for (String bad : List.of(
            "null",
            "123",
            "[]",
            "\"str\"",
            "{",
            "{\"@type\":\"" + sampleType + "\"",
            "{\"@type\":\"" + sampleType + "\",}",
            "{\"@type\":\"" + sampleType + "\" \"name\":\"a\"}",
            "{\"@type\":\"" + tsType + "\",}",
            "{\"@type\":\"" + tsType + "\"",
            "{\"@type\":\"" + sampleType + "\",\"@type\":\"" + sampleType + "\"}",
            "{\"@type\":\"" + tsType + "\",\"@type\":\"" + tsType + "\"}")) {
            assertProtoFailure(ProtoException.Kind.DECODE_ERROR, () -> anyCodec.fromJson(bad));
            assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
                () -> anyCodec.fromBytes(bad.getBytes(StandardCharsets.UTF_8)));
        }
    }

    @Test
    void openedAnyObjectSupportsPeekTryConsumeNullAndCleansUpOnDelegateFailure() {
        JsonCodec<SampleMsg> peekingCodec = new JsonCodec<>() {
            @Override
            public Class<SampleMsg> type() {
                return SampleMsg.class;
            }

            @Override
            public String protoFullName() {
                return SAMPLE_FULL_NAME;
            }

            @Override
            public void writeTo(JsonWriter writer, SampleMsg value) {
                SAMPLE_JSON_CODEC.writeTo(writer, value);
            }

            @Override
            public SampleMsg readFrom(JsonReader reader) {
                assertEquals(io.github.rawvoid.protovia.json.io.JsonToken.BEGIN_OBJECT, reader.peek());
                assertEquals(false, reader.tryConsumeNull());
                return SAMPLE_JSON_CODEC.readFrom(reader);
            }
        };
        JsonCodec<EmptyMsg> throwingReadCodec = new JsonCodec<>() {
            @Override
            public Class<EmptyMsg> type() {
                return EmptyMsg.class;
            }

            @Override
            public String protoFullName() {
                return EMPTY_FULL_NAME;
            }

            @Override
            public void writeTo(JsonWriter writer, EmptyMsg value) {
                EMPTY_JSON_CODEC.writeTo(writer, value);
            }

            @Override
            public EmptyMsg readFrom(JsonReader reader) {
                throw new IllegalStateException("boom before read beginObject");
            }
        };
        JsonCodec<EmptyMsg> nonObjectReadCodec = new JsonCodec<>() {
            @Override
            public Class<EmptyMsg> type() {
                return EmptyMsg.class;
            }

            @Override
            public String protoFullName() {
                return EMPTY_FULL_NAME;
            }

            @Override
            public void writeTo(JsonWriter writer, EmptyMsg value) {
                EMPTY_JSON_CODEC.writeTo(writer, value);
            }

            @Override
            public EmptyMsg readFrom(JsonReader reader) {
                return EmptyMsg.INSTANCE;
            }
        };

        String sampleJson = "{\"@type\":\"type.googleapis.com/test.SampleMsg\",\"name\":\"p\",\"count\":5}";
        JsonCodec<ProtoAny> peekingAny = AnyJsonCodec.INSTANCE.withOptions(JsonOptions.builder()
            .typeRegistry(JsonTypeRegistry.builder().add(SAMPLE_PROTO_CODEC, peekingCodec).build())
            .build());
        assertEquals(new SampleMsg("p", 5), SAMPLE_PROTO_CODEC.unpack(peekingAny.fromJson(sampleJson)));
        assertEquals(new SampleMsg("p", 5),
            SAMPLE_PROTO_CODEC.unpack(peekingAny.fromBytes(sampleJson.getBytes(StandardCharsets.UTF_8))));

        String emptyJson = "{\"@type\":\"type.googleapis.com/test.EmptyMsg\"}";
        JsonOptions throwingOpts = JsonOptions.builder()
            .typeRegistry(JsonTypeRegistry.builder().add(EMPTY_PROTO_CODEC, throwingReadCodec).build())
            .build();
        IllegalStateException thrown = assertThrows(
            IllegalStateException.class,
            () -> AnyJsonCodec.INSTANCE.withOptions(throwingOpts).fromJson(emptyJson));
        assertEquals("boom before read beginObject", thrown.getMessage());

        JsonOptions nonObjectOpts = JsonOptions.builder()
            .typeRegistry(JsonTypeRegistry.builder().add(EMPTY_PROTO_CODEC, nonObjectReadCodec).build())
            .build();
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
            () -> AnyJsonCodec.INSTANCE.withOptions(nonObjectOpts).fromJson(emptyJson));
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
            () -> AnyJsonCodec.INSTANCE.withOptions(nonObjectOpts)
                .fromBytes(emptyJson.getBytes(StandardCharsets.UTF_8)));

        // Custom special-mapping codec accepting "value": null (e.g. google.protobuf.Value semantics)
        JsonCodec<EmptyMsg> nullableSpecialCodec = new JsonCodec<>() {
            @Override
            public Class<EmptyMsg> type() {
                return EmptyMsg.class;
            }

            @Override
            public String protoFullName() {
                return EMPTY_FULL_NAME;
            }

            @Override
            public boolean hasSpecialJsonMapping() {
                return true;
            }

            @Override
            public void writeTo(JsonWriter writer, EmptyMsg value) {
                writer.writeNull();
            }

            @Override
            public EmptyMsg readFrom(JsonReader reader) {
                assertTrue(reader.tryConsumeNull());
                return EmptyMsg.INSTANCE;
            }
        };
        JsonCodec<ProtoAny> nullableSpecialAny = AnyJsonCodec.INSTANCE.withOptions(JsonOptions.builder()
            .typeRegistry(JsonTypeRegistry.builder().add(EMPTY_PROTO_CODEC, nullableSpecialCodec).build())
            .build());
        String nullValJson = "{\"@type\":\"type.googleapis.com/test.EmptyMsg\",\"value\":null}";
        assertEquals(EMPTY_PROTO_CODEC.pack(EmptyMsg.INSTANCE), nullableSpecialAny.fromJson(nullValJson));
        assertEquals(EMPTY_PROTO_CODEC.pack(EmptyMsg.INSTANCE),
            nullableSpecialAny.fromBytes(nullValJson.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void handWrittenSixHookProtoCodecEquivalenceAndLimitsAtZeroAndNestedDepth() {
        record CustomHookMsg(String tag, CustomHookMsg child, List<Integer> codes) {
        }

        final String fullName = "test.CustomHookMsg";
        final String typeUrl = ProtoAny.typeUrl(fullName);
        AtomicReference<ProtoLimits> lastReadLimits = new AtomicReference<>();

        // Hand-written ProtoCodec overriding only the 6 overridable hooks.
        ProtoCodec<CustomHookMsg> customProtoCodec = new ProtoCodec<>() {
            @Override
            public Class<CustomHookMsg> type() {
                return CustomHookMsg.class;
            }

            @Override
            public String protoFullName() {
                return fullName;
            }

            @Override
            public int computeSize(CustomHookMsg v) {
                int size = 0;
                if (!v.tag().isEmpty()) {
                    size += CodedSize.string(1, v.tag());
                }
                if (v.child() != null) {
                    size += CodedSize.message(2, this, v.child());
                }
                if (!v.codes().isEmpty()) {
                    int payload = 0;
                    for (int code : v.codes()) {
                        payload += CodedSize.int32NoTag(code);
                    }
                    size += CodedSize.lengthDelimited(3, payload);
                }
                return size;
            }

            @Override
            public void writeTo(ProtoWriter w, CustomHookMsg v) {
                if (!v.tag().isEmpty()) {
                    w.writeString(1, v.tag());
                }
                if (v.child() != null) {
                    w.writeMessage(2, this, v.child());
                }
                if (!v.codes().isEmpty()) {
                    int payload = 0;
                    for (int code : v.codes()) {
                        payload += CodedSize.int32NoTag(code);
                    }
                    w.writeUInt32NoTag((3 << 3) | 2);
                    w.writeUInt32NoTag(payload);
                    for (int code : v.codes()) {
                        w.writeInt32NoTag(code);
                    }
                }
            }

            @Override
            public CustomHookMsg readFrom(ProtoReader r) {
                lastReadLimits.set(r.limits());
                String tag = "";
                CustomHookMsg child = null;
                List<Integer> codes = new ArrayList<>();
                while (r.readTag() != 0) {
                    switch (r.fieldNumber()) {
                        case 1 -> tag = r.readString();
                        case 2 -> child = r.readMessage(this);
                        case 3 -> {
                            int oldLimit = r.pushLengthDelimited();
                            while (r.remaining() > 0) {
                                codes.add(r.readInt32());
                            }
                            r.popLimit(oldLimit);
                        }
                        default -> r.skipField();
                    }
                }
                return new CustomHookMsg(tag, child, List.copyOf(codes));
            }

            @Override
            public CustomHookMsg mergeFrom(ProtoReader r, CustomHookMsg existing) {
                CustomHookMsg patch = readFrom(r);
                if (existing == null) {
                    return patch;
                }
                String mergedTag = patch.tag().isEmpty() ? existing.tag() : patch.tag();
                CustomHookMsg mergedChild = patch.child() != null ? patch.child() : existing.child();
                List<Integer> mergedCodes = new ArrayList<>(existing.codes());
                mergedCodes.addAll(patch.codes());
                return new CustomHookMsg(mergedTag, mergedChild, List.copyOf(mergedCodes));
            }
        };

        byte[] keyTag = "\"tag\":".getBytes(StandardCharsets.UTF_8);
        byte[] keyCodes = "\"codes\":".getBytes(StandardCharsets.UTF_8);
        JsonCodec<CustomHookMsg> customJsonCodec = new JsonCodec<>() {
            @Override
            public Class<CustomHookMsg> type() {
                return CustomHookMsg.class;
            }

            @Override
            public String protoFullName() {
                return fullName;
            }

            @Override
            public void writeTo(JsonWriter w, CustomHookMsg v) {
                w.beginObject();
                if (!v.tag().isEmpty()) {
                    JsonSpi.writeRawFieldName(w, keyTag);
                    w.writeString(v.tag());
                }
                if (v.child() != null) {
                    JsonSpi.writeRawFieldName(w, KEY_CHILD);
                    writeTo(w, v.child());
                }
                if (!v.codes().isEmpty()) {
                    JsonSpi.writeRawFieldName(w, keyCodes);
                    w.beginArray();
                    for (int code : v.codes()) {
                        w.writeInt32(code);
                    }
                    w.endArray();
                }
                w.endObject();
            }

            @Override
            public CustomHookMsg readFrom(JsonReader r) {
                String tag = "";
                CustomHookMsg child = null;
                List<Integer> codes = new ArrayList<>();
                r.beginObject();
                while (r.nextField()) {
                    switch (r.fieldName()) {
                        case "tag" -> tag = r.readString();
                        case "child" -> child = readFrom(r);
                        case "codes" -> {
                            r.beginArray();
                            while (r.nextElement()) {
                                codes.add(r.readInt32());
                            }
                            r.endArray();
                        }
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
                return new CustomHookMsg(tag, child, List.copyOf(codes));
            }
        };

        // Register via a bounded view to verify registry unwrapping still preserves dynamic limits.
        JsonTypeRegistry customRegistry = JsonTypeRegistry.builder()
            .add(customProtoCodec.withLimits(128, 4), customJsonCodec)
            .build();
        JsonOptions defaultOpts = JsonOptions.builder().typeRegistry(customRegistry).build();
        JsonCodec<ProtoAny> defaultAnyCodec = AnyJsonCodec.INSTANCE.withOptions(defaultOpts);

        CustomHookMsg twoLevel = new CustomHookMsg(
            "root",
            new CustomHookMsg("leaf", null, List.of(1, 2)),
            List.of(7));
        ProtoAny packedTwoLevel = customProtoCodec.pack(twoLevel);

        // Sanity-check mergeFrom hook on custom codec as well
        CustomHookMsg merged = customProtoCodec.mergeFrom(
            customProtoCodec.toBytes(new CustomHookMsg("patched", null, List.of(9))),
            new CustomHookMsg("orig", null, List.of(1)));
        assertEquals(new CustomHookMsg("patched", null, List.of(1, 9)), merged);

        // 1. depth == 0 with default limits: reuses ProtoLimits.DEFAULT, matches direct fromBytes, round-trips cleanly.
        lastReadLimits.set(null);
        String topJson = defaultAnyCodec.toJson(packedTwoLevel);
        assertSame(ProtoLimits.DEFAULT, lastReadLimits.get());
        assertEquals(
            "{\"@type\":\"" + typeUrl + "\",\"tag\":\"root\",\"child\":{\"tag\":\"leaf\",\"codes\":[1,2]},\"codes\":[7]}",
            topJson);
        assertEquals(twoLevel, customProtoCodec.withLimits(ProtoLimits.DEFAULT).fromBytes(packedTwoLevel.value()));
        assertEquals(twoLevel, customProtoCodec.unpack(defaultAnyCodec.fromJson(topJson)));
        assertEquals(twoLevel, customProtoCodec.unpack(defaultAnyCodec.fromBytes(topJson.getBytes(StandardCharsets.UTF_8))));

        // depth == 0 empty payload
        ProtoAny emptyCustom = new ProtoAny(typeUrl, new byte[0]);
        lastReadLimits.set(null);
        assertEquals("{\"@type\":\"" + typeUrl + "\"}", defaultAnyCodec.toJson(emptyCustom));
        assertSame(ProtoLimits.DEFAULT, lastReadLimits.get());
        assertEquals(new CustomHookMsg("", null, List.of()),
            customProtoCodec.unpack(defaultAnyCodec.fromJson("{\"@type\":\"" + typeUrl + "\"}")));

        // depth == 0 with custom limits: reuses exact limits instance directly
        ProtoLimits customTopLimits = ProtoLimits.of(4096, 4);
        JsonOptions customTopOpts = JsonOptions.builder()
            .limits(customTopLimits)
            .typeRegistry(customRegistry)
            .build();
        lastReadLimits.set(null);
        assertEquals(topJson, AnyJsonCodec.INSTANCE.withOptions(customTopOpts).toJson(packedTwoLevel));
        assertSame(customTopLimits, lastReadLimits.get());
        assertEquals(twoLevel,
            customProtoCodec.unpack(AnyJsonCodec.INSTANCE.withOptions(customTopOpts).fromJson(topJson)));

        // depth == 0 limit & invalid binary checks
        JsonOptions tinySizeOpts = JsonOptions.builder()
            .limits(ProtoLimits.of(8, 10))
            .typeRegistry(customRegistry)
            .build();
        assertTrue(packedTwoLevel.value().length > 8);
        lastReadLimits.set(null);
        assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
            () -> AnyJsonCodec.INSTANCE.withOptions(tinySizeOpts).toJson(packedTwoLevel));
        assertNull(lastReadLimits.get());

        CustomHookMsg fourLevel = new CustomHookMsg(
            "l0",
            new CustomHookMsg("l1",
                new CustomHookMsg("l2",
                    new CustomHookMsg("l3", null, List.of()), List.of()), List.of()),
            List.of());
        ProtoAny packedFourLevel = customProtoCodec.pack(fourLevel);
        JsonOptions depth2Opts = JsonOptions.builder()
            .limits(ProtoLimits.of(4096, 2))
            .typeRegistry(customRegistry)
            .build();
        ProtoException topDepthEx = assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
            () -> AnyJsonCodec.INSTANCE.withOptions(depth2Opts).toJson(packedFourLevel));
        assertTrue(topDepthEx.getMessage().contains("message nesting exceeds max depth 2"),
            () -> "Unexpected depth error: " + topDepthEx.getMessage());

        ProtoAny corruptedVarint = new ProtoAny(typeUrl, new byte[]{0x08});
        ProtoAny invalidWireType = new ProtoAny(typeUrl, new byte[]{0x0F});
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR, () -> defaultAnyCodec.toJson(corruptedVarint));
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR, () -> defaultAnyCodec.toJson(invalidWireType));

        // depth == 0 fromJson re-encoding exceeds maxMessageSize while JSON input fits
        String expandingCustomJson = "{\"@type\":\"" + typeUrl
            + "\",\"codes\":[-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1]}";
        byte[] expandingBinary = customProtoCodec.toBytes(
            new CustomHookMsg("", null, List.of(-1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1)));
        int expandCap = 110;
        assertTrue(expandingCustomJson.getBytes(StandardCharsets.UTF_8).length <= expandCap);
        assertTrue(expandingBinary.length > expandCap);
        JsonOptions expandCapOpts = JsonOptions.builder()
            .limits(ProtoLimits.of(expandCap, 10))
            .typeRegistry(customRegistry)
            .build();
        assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
            () -> AnyJsonCodec.INSTANCE.withOptions(expandCapOpts).fromJson(expandingCustomJson));

        // 2. depth > 0 with default limits: hits cached ProtoLimits table and round-trips cleanly.
        for (int nesting : new int[]{1, 3}) {
            JsonWriter nestedWriter = JsonWriter.of(defaultOpts);
            for (int i = 0; i < nesting; i++) {
                nestedWriter.beginObject();
                nestedWriter.writeFieldName("n" + i);
            }
            lastReadLimits.set(null);
            AnyJsonCodec.INSTANCE.writeTo(nestedWriter, packedTwoLevel);
            ProtoLimits expectedCached = ProtoLimits.of(
                ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE, ProtoLimits.DEFAULT_MAX_DEPTH - nesting);
            assertSame(expectedCached, lastReadLimits.get());
            for (int i = 0; i < nesting; i++) {
                nestedWriter.endObject();
            }
            String nestedJson = nestedWriter.toJsonString();

            JsonReader nestedReader = JsonReader.of(nestedJson, defaultOpts);
            for (int i = 0; i < nesting; i++) {
                nestedReader.beginObject();
                assertTrue(nestedReader.nextField());
            }
            ProtoAny nestedDecoded = AnyJsonCodec.INSTANCE.readFrom(nestedReader);
            for (int i = 0; i < nesting; i++) {
                nestedReader.endObject();
            }
            assertEquals(twoLevel, customProtoCodec.unpack(nestedDecoded));
        }

        // depth > 0 empty payload
        JsonWriter emptyNestedWriter = JsonWriter.of(defaultOpts);
        emptyNestedWriter.beginObject();
        emptyNestedWriter.writeFieldName("any");
        lastReadLimits.set(null);
        AnyJsonCodec.INSTANCE.writeTo(emptyNestedWriter, emptyCustom);
        assertSame(
            ProtoLimits.of(ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE, ProtoLimits.DEFAULT_MAX_DEPTH - 1),
            lastReadLimits.get());
        emptyNestedWriter.endObject();
        assertEquals("{\"any\":{\"@type\":\"" + typeUrl + "\"}}", emptyNestedWriter.toJsonString());

        // depth > 0 with custom limits: remaining depth == maxDepth - writer.depth()
        JsonOptions depth3Opts = JsonOptions.builder()
            .limits(ProtoLimits.of(4096, 3))
            .typeRegistry(customRegistry)
            .build();
        CustomHookMsg threeLevel = new CustomHookMsg(
            "l0",
            new CustomHookMsg("l1",
                new CustomHookMsg("l2", null, List.of()), List.of()),
            List.of());
        ProtoAny packedThreeLevel = customProtoCodec.pack(threeLevel);

        // At depth == 1 with maxDepth == 3 -> remaining depth == 2:
        // nestedShallow (1 nested binary message, total JSON depth 3) succeeds;
        // fourLevel (3 nested binary messages) fails binary decoding at max depth 2.
        CustomHookMsg nestedShallow = new CustomHookMsg(
            "root", new CustomHookMsg("leaf", null, List.of()), List.of(7));
        ProtoAny packedNestedShallow = customProtoCodec.pack(nestedShallow);
        JsonWriter okNestedWriter = JsonWriter.of(depth3Opts);
        okNestedWriter.beginObject();
        okNestedWriter.writeFieldName("any");
        lastReadLimits.set(null);
        AnyJsonCodec.INSTANCE.writeTo(okNestedWriter, packedNestedShallow);
        assertEquals(ProtoLimits.of(4096, 2), lastReadLimits.get());
        okNestedWriter.endObject();
        String expectedShallowNestedJson =
            "{\"any\":{\"@type\":\"" + typeUrl + "\",\"tag\":\"root\",\"child\":{\"tag\":\"leaf\"},\"codes\":[7]}}";
        assertEquals(expectedShallowNestedJson, okNestedWriter.toJsonString());
        JsonReader okNestedReader = JsonReader.of(expectedShallowNestedJson, depth3Opts);
        okNestedReader.beginObject();
        assertTrue(okNestedReader.nextField());
        assertEquals(nestedShallow, customProtoCodec.unpack(AnyJsonCodec.INSTANCE.readFrom(okNestedReader)));
        okNestedReader.endObject();

        JsonWriter deepNestedWriter = JsonWriter.of(depth3Opts);
        deepNestedWriter.beginObject();
        deepNestedWriter.writeFieldName("any");
        ProtoException nestedDepthEx = assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
            () -> AnyJsonCodec.INSTANCE.writeTo(deepNestedWriter, packedFourLevel));
        assertTrue(nestedDepthEx.getMessage().contains("message nesting exceeds max depth 2"),
            () -> "Unexpected nested depth error: " + nestedDepthEx.getMessage());

        // At depth == maxDepth (3): rejected immediately before invoking readFrom.
        JsonWriter atLimitWriter = JsonWriter.of(depth3Opts);
        atLimitWriter.beginObject();
        atLimitWriter.writeFieldName("a");
        atLimitWriter.beginObject();
        atLimitWriter.writeFieldName("b");
        atLimitWriter.beginObject();
        atLimitWriter.writeFieldName("c");
        lastReadLimits.set(null);
        ProtoException atLimitEx = assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
            () -> AnyJsonCodec.INSTANCE.writeTo(atLimitWriter, packedThreeLevel));
        assertEquals("max nesting depth exceeded: 3", atLimitEx.getMessage());
        assertNull(lastReadLimits.get());

        // depth > 0 maxMessageSize exceeded on writeTo (before readFrom) and readFrom (on re-encode)
        JsonWriter tinyNestedWriter = JsonWriter.of(tinySizeOpts);
        tinyNestedWriter.beginObject();
        tinyNestedWriter.writeFieldName("any");
        lastReadLimits.set(null);
        assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
            () -> AnyJsonCodec.INSTANCE.writeTo(tinyNestedWriter, packedTwoLevel));
        assertNull(lastReadLimits.get());

        String nestedExpandingJson = "{\"a\":" + expandingCustomJson + "}";
        assertTrue(nestedExpandingJson.getBytes(StandardCharsets.UTF_8).length <= expandCap);
        JsonReader expandNestedReader = JsonReader.of(nestedExpandingJson, expandCapOpts);
        expandNestedReader.beginObject();
        assertTrue(expandNestedReader.nextField());
        assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
            () -> AnyJsonCodec.INSTANCE.readFrom(expandNestedReader));

        // depth > 0 invalid binary payload -> DECODE_ERROR
        ProtoAny truncatedNestedMsg = new ProtoAny(typeUrl, new byte[]{0x12, 0x05, 0x08});
        for (ProtoAny bad : List.of(corruptedVarint, invalidWireType, truncatedNestedMsg)) {
            JsonWriter badNestedWriter = JsonWriter.of(defaultOpts);
            badNestedWriter.beginObject();
            badNestedWriter.writeFieldName("any");
            assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
                () -> AnyJsonCodec.INSTANCE.writeTo(badNestedWriter, bad));
        }
    }

    // ---- Hand-written test fixtures ----

    private static final String SAMPLE_FULL_NAME = "test.SampleMsg";
    private static final String EMPTY_FULL_NAME = "test.EmptyMsg";
    private static final String CHILD_FULL_NAME = "test.ChildWithTypeField";
    private static final String OUTER_FULL_NAME = "test.OuterMsg";
    private static final String NODE_FULL_NAME = "test.NodeMsg";
    private static final String REPEATED_INT32_FULL_NAME = "test.RepeatedInt32Msg";

    private record SampleMsg(String name, int count) {
    }

    private record EmptyMsg() {
        static final EmptyMsg INSTANCE = new EmptyMsg();
    }

    private record ChildWithTypeField(String atType, String label) {
    }

    private record OuterMsg(String name, ChildWithTypeField child, ProtoAny nestedAny) {
    }

    private record NodeMsg(NodeMsg child) {
    }

    private record RepeatedInt32Msg(List<Integer> values) {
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
    private static final byte[] KEY_AT_TYPE = "\"@type\":".getBytes(StandardCharsets.UTF_8);
    private static final byte[] KEY_LABEL = "\"label\":".getBytes(StandardCharsets.UTF_8);
    private static final byte[] KEY_CHILD = "\"child\":".getBytes(StandardCharsets.UTF_8);
    private static final byte[] KEY_NESTED_ANY = "\"nestedAny\":".getBytes(StandardCharsets.UTF_8);
    private static final byte[] KEY_VALUES = "\"values\":".getBytes(StandardCharsets.UTF_8);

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

    private static final ProtoCodec<EmptyMsg> EMPTY_PROTO_CODEC = new ProtoCodec<>() {
        @Override
        public Class<EmptyMsg> type() {
            return EmptyMsg.class;
        }

        @Override
        public String protoFullName() {
            return EMPTY_FULL_NAME;
        }

        @Override
        public int computeSize(EmptyMsg v) {
            return 0;
        }

        @Override
        public void writeTo(ProtoWriter w, EmptyMsg v) {
        }

        @Override
        public EmptyMsg readFrom(ProtoReader r) {
            while (r.readTag() != 0) {
                r.skipField();
            }
            return EmptyMsg.INSTANCE;
        }
    };

    private static final JsonCodec<EmptyMsg> EMPTY_JSON_CODEC = new JsonCodec<>() {
        @Override
        public Class<EmptyMsg> type() {
            return EmptyMsg.class;
        }

        @Override
        public String protoFullName() {
            return EMPTY_FULL_NAME;
        }

        @Override
        public void writeTo(JsonWriter w, EmptyMsg v) {
            w.beginObject();
            w.endObject();
        }

        @Override
        public EmptyMsg readFrom(JsonReader r) {
            r.beginObject();
            while (r.nextField()) {
                if (r.options().ignoreUnknownFields()) {
                    r.skipValue();
                } else {
                    throw ProtoException.decodeError("unknown field: " + r.fieldName());
                }
            }
            r.endObject();
            return EmptyMsg.INSTANCE;
        }
    };

    private static final ProtoCodec<ChildWithTypeField> CHILD_PROTO_CODEC = new ProtoCodec<>() {
        @Override
        public Class<ChildWithTypeField> type() {
            return ChildWithTypeField.class;
        }

        @Override
        public String protoFullName() {
            return CHILD_FULL_NAME;
        }

        @Override
        public int computeSize(ChildWithTypeField v) {
            int size = 0;
            if (!v.atType().isEmpty()) {
                size += CodedSize.string(1, v.atType());
            }
            if (!v.label().isEmpty()) {
                size += CodedSize.string(2, v.label());
            }
            return size;
        }

        @Override
        public void writeTo(ProtoWriter w, ChildWithTypeField v) {
            if (!v.atType().isEmpty()) {
                w.writeString(1, v.atType());
            }
            if (!v.label().isEmpty()) {
                w.writeString(2, v.label());
            }
        }

        @Override
        public ChildWithTypeField readFrom(ProtoReader r) {
            String atType = "";
            String label = "";
            while (r.readTag() != 0) {
                switch (r.fieldNumber()) {
                    case 1 -> atType = r.readString();
                    case 2 -> label = r.readString();
                    default -> r.skipField();
                }
            }
            return new ChildWithTypeField(atType, label);
        }
    };

    private static final JsonCodec<ChildWithTypeField> CHILD_JSON_CODEC = new JsonCodec<>() {
        @Override
        public Class<ChildWithTypeField> type() {
            return ChildWithTypeField.class;
        }

        @Override
        public String protoFullName() {
            return CHILD_FULL_NAME;
        }

        @Override
        public void writeTo(JsonWriter w, ChildWithTypeField v) {
            w.beginObject();
            if (!v.atType().isEmpty()) {
                JsonSpi.writeRawFieldName(w, KEY_AT_TYPE);
                w.writeString(v.atType());
            }
            if (!v.label().isEmpty()) {
                JsonSpi.writeRawFieldName(w, KEY_LABEL);
                w.writeString(v.label());
            }
            w.endObject();
        }

        @Override
        public ChildWithTypeField readFrom(JsonReader r) {
            String atType = "";
            String label = "";
            r.beginObject();
            while (r.nextField()) {
                switch (r.fieldName()) {
                    case "@type" -> atType = r.readString();
                    case "label" -> label = r.readString();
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
            return new ChildWithTypeField(atType, label);
        }
    };

    private static final ProtoCodec<OuterMsg> OUTER_PROTO_CODEC = new ProtoCodec<>() {
        @Override
        public Class<OuterMsg> type() {
            return OuterMsg.class;
        }

        @Override
        public String protoFullName() {
            return OUTER_FULL_NAME;
        }

        @Override
        public int computeSize(OuterMsg v) {
            int size = 0;
            if (!v.name().isEmpty()) {
                size += CodedSize.string(1, v.name());
            }
            if (v.child() != null) {
                size += CodedSize.message(2, CHILD_PROTO_CODEC, v.child());
            }
            if (v.nestedAny() != null) {
                size += CodedSize.message(3, AnyProtoCodec.INSTANCE, v.nestedAny());
            }
            return size;
        }

        @Override
        public void writeTo(ProtoWriter w, OuterMsg v) {
            if (!v.name().isEmpty()) {
                w.writeString(1, v.name());
            }
            if (v.child() != null) {
                w.writeMessage(2, CHILD_PROTO_CODEC, v.child());
            }
            if (v.nestedAny() != null) {
                w.writeMessage(3, AnyProtoCodec.INSTANCE, v.nestedAny());
            }
        }

        @Override
        public OuterMsg readFrom(ProtoReader r) {
            String name = "";
            ChildWithTypeField child = null;
            ProtoAny nestedAny = null;
            while (r.readTag() != 0) {
                switch (r.fieldNumber()) {
                    case 1 -> name = r.readString();
                    case 2 -> child = r.readMessage(CHILD_PROTO_CODEC);
                    case 3 -> nestedAny = r.readMessage(AnyProtoCodec.INSTANCE);
                    default -> r.skipField();
                }
            }
            return new OuterMsg(name, child, nestedAny);
        }
    };

    private static final JsonCodec<OuterMsg> OUTER_JSON_CODEC = new JsonCodec<>() {
        @Override
        public Class<OuterMsg> type() {
            return OuterMsg.class;
        }

        @Override
        public String protoFullName() {
            return OUTER_FULL_NAME;
        }

        @Override
        public void writeTo(JsonWriter w, OuterMsg v) {
            w.beginObject();
            if (!v.name().isEmpty()) {
                JsonSpi.writeRawFieldName(w, KEY_NAME);
                w.writeString(v.name());
            }
            if (v.child() != null) {
                JsonSpi.writeRawFieldName(w, KEY_CHILD);
                CHILD_JSON_CODEC.writeTo(w, v.child());
            }
            if (v.nestedAny() != null) {
                JsonSpi.writeRawFieldName(w, KEY_NESTED_ANY);
                AnyJsonCodec.INSTANCE.writeTo(w, v.nestedAny());
            }
            w.endObject();
        }

        @Override
        public OuterMsg readFrom(JsonReader r) {
            String name = "";
            ChildWithTypeField child = null;
            ProtoAny nestedAny = null;
            r.beginObject();
            while (r.nextField()) {
                switch (r.fieldName()) {
                    case "name" -> name = r.readString();
                    case "child" -> child = CHILD_JSON_CODEC.readFrom(r);
                    case "nestedAny" -> nestedAny = AnyJsonCodec.INSTANCE.readFrom(r);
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
            return new OuterMsg(name, child, nestedAny);
        }
    };

    private static final ProtoCodec<NodeMsg> NODE_PROTO_CODEC = new ProtoCodec<>() {
        @Override
        public Class<NodeMsg> type() {
            return NodeMsg.class;
        }

        @Override
        public String protoFullName() {
            return NODE_FULL_NAME;
        }

        @Override
        public int computeSize(NodeMsg v) {
            return v.child() == null ? 0 : CodedSize.message(1, this, v.child());
        }

        @Override
        public void writeTo(ProtoWriter w, NodeMsg v) {
            if (v.child() != null) {
                w.writeMessage(1, this, v.child());
            }
        }

        @Override
        public NodeMsg readFrom(ProtoReader r) {
            NodeMsg child = null;
            while (r.readTag() != 0) {
                if (r.fieldNumber() == 1) {
                    child = r.readMessage(this);
                } else {
                    r.skipField();
                }
            }
            return new NodeMsg(child);
        }
    };

    private static final JsonCodec<NodeMsg> NODE_JSON_CODEC = new JsonCodec<>() {
        @Override
        public Class<NodeMsg> type() {
            return NodeMsg.class;
        }

        @Override
        public String protoFullName() {
            return NODE_FULL_NAME;
        }

        @Override
        public void writeTo(JsonWriter w, NodeMsg v) {
            w.beginObject();
            if (v.child() != null) {
                JsonSpi.writeRawFieldName(w, KEY_CHILD);
                writeTo(w, v.child());
            }
            w.endObject();
        }

        @Override
        public NodeMsg readFrom(JsonReader r) {
            NodeMsg child = null;
            r.beginObject();
            while (r.nextField()) {
                if ("child".equals(r.fieldName())) {
                    child = readFrom(r);
                } else if (r.options().ignoreUnknownFields()) {
                    r.skipValue();
                } else {
                    throw ProtoException.decodeError("unknown field: " + r.fieldName());
                }
            }
            r.endObject();
            return new NodeMsg(child);
        }
    };

    private static final ProtoCodec<RepeatedInt32Msg> REPEATED_INT32_PROTO_CODEC = new ProtoCodec<>() {
        @Override
        public Class<RepeatedInt32Msg> type() {
            return RepeatedInt32Msg.class;
        }

        @Override
        public String protoFullName() {
            return REPEATED_INT32_FULL_NAME;
        }

        @Override
        public int computeSize(RepeatedInt32Msg v) {
            if (v.values().isEmpty()) {
                return 0;
            }
            int payload = 0;
            for (int n : v.values()) {
                payload += CodedSize.int32NoTag(n);
            }
            return CodedSize.lengthDelimited(1, payload);
        }

        @Override
        public void writeTo(ProtoWriter w, RepeatedInt32Msg v) {
            if (v.values().isEmpty()) {
                return;
            }
            int payload = 0;
            for (int n : v.values()) {
                payload += CodedSize.int32NoTag(n);
            }
            w.writeUInt32NoTag(10);
            w.writeUInt32NoTag(payload);
            for (int n : v.values()) {
                w.writeInt32NoTag(n);
            }
        }

        @Override
        public RepeatedInt32Msg readFrom(ProtoReader r) {
            List<Integer> values = new ArrayList<>();
            while (r.readTag() != 0) {
                if (r.fieldNumber() == 1) {
                    int oldLimit = r.pushLengthDelimited();
                    while (r.remaining() > 0) {
                        values.add(r.readInt32());
                    }
                    r.popLimit(oldLimit);
                } else {
                    r.skipField();
                }
            }
            return new RepeatedInt32Msg(values);
        }
    };

    private static final JsonCodec<RepeatedInt32Msg> REPEATED_INT32_JSON_CODEC = new JsonCodec<>() {
        @Override
        public Class<RepeatedInt32Msg> type() {
            return RepeatedInt32Msg.class;
        }

        @Override
        public String protoFullName() {
            return REPEATED_INT32_FULL_NAME;
        }

        @Override
        public void writeTo(JsonWriter w, RepeatedInt32Msg v) {
            w.beginObject();
            if (!v.values().isEmpty()) {
                JsonSpi.writeRawFieldName(w, KEY_VALUES);
                w.beginArray();
                for (int n : v.values()) {
                    w.writeInt32(n);
                }
                w.endArray();
            }
            w.endObject();
        }

        @Override
        public RepeatedInt32Msg readFrom(JsonReader r) {
            List<Integer> values = new ArrayList<>();
            r.beginObject();
            while (r.nextField()) {
                if ("values".equals(r.fieldName())) {
                    r.beginArray();
                    while (r.nextElement()) {
                        values.add(r.readInt32());
                    }
                    r.endArray();
                } else if (r.options().ignoreUnknownFields()) {
                    r.skipValue();
                } else {
                    throw ProtoException.decodeError("unknown field: " + r.fieldName());
                }
            }
            r.endObject();
            return new RepeatedInt32Msg(values);
        }
    };

    @Test
    void generatedDelegateDispatchesToSingleModeReadAndInterleavesUtf8AndString() {
        java.util.concurrent.atomic.AtomicInteger utf8Calls = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger strCalls = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger genericCalls = new java.util.concurrent.atomic.AtomicInteger();

        GeneratedJsonCodec<SampleMsg> trackingGenCodec = new GeneratedJsonCodec<>() {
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
                SAMPLE_JSON_CODEC.writeTo(w, v);
            }

            @Override
            public SampleMsg readFrom(JsonReader r) {
                genericCalls.incrementAndGet();
                return SAMPLE_JSON_CODEC.readFrom(r);
            }

            @Override
            public SampleMsg readFromUtf8(JsonReader r) {
                utf8Calls.incrementAndGet();
                return SAMPLE_JSON_CODEC.readFrom(r);
            }

            @Override
            public SampleMsg readFromStr(JsonReader r) {
                strCalls.incrementAndGet();
                return SAMPLE_JSON_CODEC.readFrom(r);
            }
        };

        JsonTypeRegistry reg = JsonTypeRegistry.builder()
            .add(SAMPLE_PROTO_CODEC, trackingGenCodec)
            .build();
        JsonCodec<ProtoAny> trackedAny = AnyJsonCodec.INSTANCE.withOptions(
            JsonOptions.builder().typeRegistry(reg).build());

        SampleMsg sample = new SampleMsg("interleaved", 77);
        String typeUrl = ProtoAny.typeUrl(SAMPLE_FULL_NAME);
        String fastJson = "{\"@type\":\"" + typeUrl + "\",\"name\":\"interleaved\",\"count\":77}";
        String slowReordered = "{\"count\":77,\"@type\":\"" + typeUrl + "\",\"name\":\"interleaved\"}";
        String slowEscapedKey = "{\"\\u0040type\":\"" + typeUrl + "\",\"name\":\"interleaved\",\"count\":77}";

        for (String json : List.of(fastJson, slowReordered, slowEscapedKey)) {
            assertEquals(sample, SAMPLE_PROTO_CODEC.unpack(
                trackedAny.fromBytes(json.getBytes(StandardCharsets.UTF_8))));
            assertEquals(sample, SAMPLE_PROTO_CODEC.unpack(trackedAny.fromJson(json)));
        }
        assertEquals(0, genericCalls.get());
        assertEquals(3, utf8Calls.get());
        assertEquals(3, strCalls.get());

        // Interleave special-mapping WKTs (Timestamp, Duration, Wrapper) across UTF-8 & String.
        Instant ts = Instant.parse("2026-06-07T08:09:10.123456789Z");
        Duration dur = Duration.ofSeconds(-42, -500_000_000);
        String tsJson = "{\"@type\":\"type.googleapis.com/google.protobuf.Timestamp\",\"value\":\"2026-06-07T08:09:10.123456789Z\"}";
        String durJson = "{\"value\":\"-42.500s\",\"@type\":\"type.googleapis.com/google.protobuf.Duration\"}";
        for (int i = 0; i < 4; i++) {
            assertEquals(ts, TimestampProtoCodec.INSTANCE.unpack(
                anyCodec.fromBytes(tsJson.getBytes(StandardCharsets.UTF_8))));
            assertEquals(ts, TimestampProtoCodec.INSTANCE.unpack(anyCodec.fromJson(tsJson)));
            assertEquals(dur, DurationProtoCodec.INSTANCE.unpack(
                anyCodec.fromBytes(durJson.getBytes(StandardCharsets.UTF_8))));
            assertEquals(dur, DurationProtoCodec.INSTANCE.unpack(anyCodec.fromJson(durJson)));
        }
    }
}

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

package io.github.rawvoid.protovia.bench;

import com.google.protobuf.CodedOutputStream;
import com.google.protobuf.Message;
import com.google.protobuf.Parser;
import com.google.protobuf.Timestamp;
import io.github.rawvoid.protovia.Protovia;
import io.github.rawvoid.protovia.bench.model.synthetic.AlertBody;
import io.github.rawvoid.protovia.bench.model.synthetic.CatalogEntry;
import io.github.rawvoid.protovia.bench.model.synthetic.CatalogEnvelope;
import io.github.rawvoid.protovia.bench.model.synthetic.DocumentPayload;
import io.github.rawvoid.protovia.bench.model.synthetic.EventBatch;
import io.github.rawvoid.protovia.bench.model.synthetic.EventDetail;
import io.github.rawvoid.protovia.bench.model.synthetic.EventRecord;
import io.github.rawvoid.protovia.bench.model.synthetic.FeedCard;
import io.github.rawvoid.protovia.bench.model.synthetic.FeedPage;
import io.github.rawvoid.protovia.bench.model.synthetic.MetricBatch;
import io.github.rawvoid.protovia.bench.model.synthetic.MetricRecord;
import io.github.rawvoid.protovia.bench.model.synthetic.MetricState;
import io.github.rawvoid.protovia.bench.model.synthetic.NotificationBatch;
import io.github.rawvoid.protovia.bench.model.synthetic.NotificationItem;
import io.github.rawvoid.protovia.bench.model.synthetic.NumericPayload;
import io.github.rawvoid.protovia.bench.model.synthetic.OrderSnapshot;
import io.github.rawvoid.protovia.bench.model.synthetic.PolicyGroup;
import io.github.rawvoid.protovia.bench.model.synthetic.SegmentNode;
import io.github.rawvoid.protovia.bench.model.synthetic.WebhookBody;
import io.github.rawvoid.protovia.ProtoCodec;
import io.github.rawvoid.protovia.runtime.GeneratedProtoCodec;
import io.github.rawvoid.protovia.collect.DoubleArrayList;
import io.github.rawvoid.protovia.collect.IntArrayList;
import io.github.rawvoid.protovia.collect.LongArrayList;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.WireType;
import io.github.rawvoid.protovia.wkt.DurationProtoCodec;
import io.github.rawvoid.protovia.wkt.TimestampProtoCodec;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Cross-engine bidirectional wire parity, payload size sanity, decoded field integrity, and
 * out-of-order wire decoding tests for {@link RealisticWireBench}.
 *
 * @author Rawvoid
 */
class RealisticWireParityTest {

    private record Fixture<T, M extends Message>(
        String label,
        Class<T> type,
        T protoviaSample,
        M officialSample,
        Parser<M> officialParser,
        boolean exactBytes,
        int omittedMapDefaultBytes,
        int minBytes,
        int maxBytes
    ) {
    }

    private static List<Fixture<?, ?>> fixtures() {
        return List.of(
            new Fixture<>(
                "NestedCatalogSingle",
                CatalogEnvelope.class,
                RealisticJsonSamples.nestedCatalogSingle(),
                RealisticWireSamples.officialNestedCatalogSingle(),
                io.github.rawvoid.protovia.bench.official.synthetic.CatalogEnvelope.parser(),
                true,
                0,
                450,
                750),
            new Fixture<>(
                "NestedCatalogBatch20",
                CatalogEnvelope.class,
                RealisticJsonSamples.nestedCatalogBatch20(),
                RealisticWireSamples.officialNestedCatalogBatch20(),
                io.github.rawvoid.protovia.bench.official.synthetic.CatalogEnvelope.parser(),
                true,
                0,
                9_500,
                12_000),
            new Fixture<>(
                "TelemetryBatch10",
                MetricBatch.class,
                RealisticJsonSamples.telemetryBatch10(),
                RealisticWireSamples.officialTelemetryBatch10(),
                io.github.rawvoid.protovia.bench.official.synthetic.MetricBatch.parser(),
                false,
                // Protovia omits default 0.0 map entry values (5 even records * (1-byte tag + 8-byte double)).
                5 * (1 + 8),
                1_200,
                1_800),
            new Fixture<>(
                "SparseDocumentSparse",
                DocumentPayload.class,
                RealisticJsonSamples.sparseDocumentSparse(),
                RealisticWireSamples.officialSparseDocumentSparse(),
                io.github.rawvoid.protovia.bench.official.synthetic.DocumentPayload.parser(),
                false,
                0,
                200,
                350),
            new Fixture<>(
                "MixedLocaleFeed",
                FeedPage.class,
                RealisticJsonSamples.mixedLocaleFeed(),
                RealisticWireSamples.officialMixedLocaleFeed(),
                io.github.rawvoid.protovia.bench.official.synthetic.FeedPage.parser(),
                true,
                0,
                3_000,
                4_200),
            new Fixture<>(
                "NumericPayload",
                NumericPayload.class,
                RealisticWireSamples.numericPayload(),
                RealisticWireSamples.officialNumericPayload(),
                io.github.rawvoid.protovia.bench.official.synthetic.NumericPayload.parser(),
                true,
                0,
                2_500,
                3_200),
            new Fixture<>(
                "EventBatch",
                EventBatch.class,
                RealisticJsonSamples.eventBatch(),
                RealisticWireSamples.officialEventBatch(),
                io.github.rawvoid.protovia.bench.official.synthetic.EventBatch.parser(),
                true,
                0,
                500,
                1_200),
            new Fixture<>(
                "NotificationBatch",
                NotificationBatch.class,
                RealisticJsonSamples.notificationBatch(),
                RealisticWireSamples.officialNotificationBatch(),
                io.github.rawvoid.protovia.bench.official.synthetic.NotificationBatch.parser(),
                // Protovia writes regular fields (1, 2, 8) before @ProtoOneof (3..7); wire length and semantics match.
                false,
                0,
                500,
                1_200),
            new Fixture<>(
                "OrderSnapshot",
                OrderSnapshot.class,
                RealisticJsonSamples.orderSnapshot(),
                RealisticWireSamples.officialOrderSnapshot(),
                io.github.rawvoid.protovia.bench.official.synthetic.OrderSnapshot.parser(),
                true,
                0,
                100,
                300)
        );
    }

    @Test
    void documentPayloadAndMetricRecordSkipSizeCacheWhileContainersKeepIt() {
        assertFalse(((GeneratedProtoCodec<?>) Protovia.codec(DocumentPayload.class)).needsSizeCache());
        assertFalse(((GeneratedProtoCodec<?>) Protovia.codec(MetricRecord.class)).needsSizeCache());
        assertTrue(((GeneratedProtoCodec<?>) Protovia.codec(MetricBatch.class)).needsSizeCache());
        assertTrue(((GeneratedProtoCodec<?>) Protovia.codec(CatalogEnvelope.class)).needsSizeCache());
    }

    @Test
    void allFixturesAchieveBidirectionalWireParityAndExpectedSizes() throws Exception {
        for (Fixture<?, ?> fixture : fixtures()) {
            verifyFixtureParity(fixture);
        }
    }

    @Test
    void numericPayloadDecodesExactScalarsBytesPackedPrimitiveListsAndAsciiLabel() {
        ProtoCodec<NumericPayload> codec = Protovia.codec(NumericPayload.class);
        byte[] officialBytes = RealisticWireSamples.officialNumericPayload().toByteArray();

        NumericPayload decoded = codec.fromBytes(officialBytes);
        assertEquals(-1_234_567_890_123L, decoded.id);
        assertEquals(1_798_330_000_123L, decoded.timestampMs);
        assertEquals(-98_765_432_109L, decoded.delta);
        assertEquals(0x9E3779B97F4A7C15L, decoded.hash);
        assertEquals(-0x5A3C2E1F, decoded.checksum);
        assertTrue(decoded.active);
        assertTrue(decoded.verified);

        assertNotNull(decoded.payload);
        assertEquals(64, decoded.payload.length);
        assertEquals((byte) 7, decoded.payload[0]);
        assertEquals((byte) 38, decoded.payload[1]);
        assertEquals((byte) (63 * 31 + 7), decoded.payload[63]);
        for (int i = 0; i < 64; i++) {
            assertEquals((byte) (i * 31 + 7), decoded.payload[i], "payload byte mismatch at " + i);
        }

        IntArrayList intList = assertInstanceOf(IntArrayList.class, decoded.intSeries);
        assertEquals(256, intList.size());
        assertEquals(0, intList.getInt(0));
        assertEquals(165, intList.getInt(1));
        assertEquals(20_398, intList.getInt(2));
        assertEquals(-52, intList.getInt(3));
        assertEquals(63, intList.getInt(252));
        assertEquals(-4_336, intList.getInt(255));
        int negativeCount = 0;
        for (int i = 0; i < intList.size(); i++) {
            if (intList.getInt(i) < 0) {
                negativeCount++;
            }
        }
        assertEquals(64, negativeCount);

        LongArrayList longList = assertInstanceOf(LongArrayList.class, decoded.longSeries);
        assertEquals(128, longList.size());
        int[] widthCounts = new int[9];
        for (int i = 0; i < longList.size(); i++) {
            int encodedWidth = CodedOutputStream.computeUInt64SizeNoTag(longList.getLong(i));
            assertEquals((i & 7) + 1, encodedWidth, "unexpected varint width at index " + i);
            widthCounts[encodedWidth]++;
        }
        for (int width = 1; width <= 8; width++) {
            assertEquals(16, widthCounts[width], "unexpected count for varint width " + width);
        }
        assertEquals(0L, longList.getLong(0));
        assertEquals(1_001L, longList.getLong(1));
        assertEquals(1_798_330_005_000L, longList.getLong(5));
        assertEquals(1_000_000_000_000_000L + 127L * 100_000_007L, longList.getLong(127));

        DoubleArrayList doubleList = assertInstanceOf(DoubleArrayList.class, decoded.doubleSeries);
        assertEquals(128, doubleList.size());
        assertEquals(928.25, doubleList.getDouble(0));
        assertEquals(-70.859375, doubleList.getDouble(1));
        assertEquals(0.015625, doubleList.getDouble(64));
        assertEquals(70.890625, doubleList.getDouble(127));

        String expectedLabel = "numeric-payload-benchmark-label-0123456789abcdef-wire-series-v01";
        assertEquals(64, expectedLabel.length());
        assertEquals(expectedLabel, decoded.label);
        assertEquals(64, decoded.label.getBytes(StandardCharsets.UTF_8).length);
    }

    @Test
    void spotChecksDecodedComplexFixtures() {
        // MixedLocaleFeed: ASCII, Latin-1, CJK, and emoji
        FeedPage feed = Protovia.codec(FeedPage.class)
            .fromBytes(RealisticWireSamples.officialMixedLocaleFeed().toByteArray());
        assertEquals("page-20261227-01", feed.pageId);
        assertEquals("cur-0012", feed.cursor);
        assertEquals(12, feed.cards.size());

        FeedCard firstCard = feed.cards.get(0);
        assertEquals(1, firstCard.id);
        assertEquals("author-1", firstCard.author);
        assertEquals("en-US", firstCard.locale);
        assertEquals("Card 1 Summary", firstCard.title);
        assertTrue(firstCard.body.contains("Café résumé 测试内容卡片 🚀✨"));
        assertEquals(80.5, firstCard.score);
        assertTrue(firstCard.pinned);
        assertEquals(List.of("t1", "t2", "feed"), firstCard.tags);

        FeedCard secondCard = feed.cards.get(1);
        assertEquals("fr-FR", secondCard.locale);
        assertFalse(secondCard.pinned);
        assertEquals(List.of("t1", "t3", "feed"), secondCard.tags);

        FeedCard thirdCard = feed.cards.get(2);
        assertEquals("zh-CN", thirdCard.locale);
        assertTrue(thirdCard.body.contains("测试内容卡片"));
        assertTrue(thirdCard.body.contains("🚀✨"));

        // CatalogEnvelope: 4-level nested graph (Single and Batch20)
        ProtoCodec<CatalogEnvelope> catalogCodec = Protovia.codec(CatalogEnvelope.class);
        CatalogEnvelope single = catalogCodec
            .fromBytes(RealisticWireSamples.officialNestedCatalogSingle().toByteArray());
        assertEquals("T01", single.tenantCode);
        assertEquals(1001, single.groupId);
        assertEquals("K-2026-0001", single.lookupKey);
        assertEquals(1, single.batchSize);
        assertEquals(1, single.entries.size());
        assertNestedCatalogEntry(single.entries.get(0), 0);

        CatalogEnvelope batch20 = catalogCodec
            .fromBytes(RealisticWireSamples.officialNestedCatalogBatch20().toByteArray());
        assertEquals(20, batch20.batchSize);
        assertEquals(20, batch20.entries.size());
        assertNestedCatalogEntry(batch20.entries.get(0), 0);
        assertNestedCatalogEntry(batch20.entries.get(19), 19);

        // MetricBatch: enums, maps, floats, and doubles
        MetricBatch metrics = Protovia.codec(MetricBatch.class)
            .fromBytes(RealisticWireSamples.officialTelemetryBatch10().toByteArray());
        assertEquals("batch-20261227-01", metrics.batchId);
        assertEquals("cluster-a1", metrics.cluster);
        assertEquals(10, metrics.records.size());

        MetricRecord r0 = metrics.records.get(0);
        assertEquals(1, r0.seq);
        assertEquals(100, r0.nodeCode);
        assertEquals(12.5f, r0.valueF32);
        assertEquals(0.25f, r0.ratioF32);
        assertEquals(1.5f, r0.deltaF32);
        assertEquals(14.2, r0.p50);
        assertEquals(48.75, r0.p95);
        assertEquals(112.875, r0.p99);
        assertEquals(21.289999999999996, r0.mean);
        assertFalse(r0.active);
        assertEquals("2026-12-27T00:06:40Z", r0.timestamp);
        assertEquals(MetricState.OK, r0.state);
        assertEquals(Map.of("g1", 0.5, "g2", 10.0, "g3", 232.2, "g4", 0.0), r0.gauges);

        MetricRecord r1 = metrics.records.get(1);
        assertTrue(r1.active);
        assertEquals(-4.5f, r1.deltaF32);
        assertEquals(MetricState.WARN, r1.state);
        assertEquals(-1.5, r1.gauges.get("g4"));

        MetricRecord r2 = metrics.records.get(2);
        assertEquals(MetricState.ERROR, r2.state);
        assertEquals(3.45E7f + 2 * 10_000.0f, r2.valueF32);

        MetricRecord r3 = metrics.records.get(3);
        // Proto3 omits enum value 0 (METRIC_STATE_UNKNOWN) on the wire; uninitialized POJO field stays null.
        assertNull(r3.state);
    }

    @Test
    void reverseTopLevelFieldsReordersWireTagsAndPreservesDecodingInBothEngines() throws Exception {
        io.github.rawvoid.protovia.bench.official.synthetic.DocumentPayload officialCanonical =
            RealisticWireSamples.officialSparseDocumentSparse();
        byte[] canonicalBytes = officialCanonical.toByteArray();
        byte[] reversedBytes = RealisticWireSamples.reverseTopLevelFields(canonicalBytes);

        assertEquals(canonicalBytes.length, reversedBytes.length);
        assertFalse(Arrays.equals(canonicalBytes, reversedBytes));

        List<Integer> canonicalTags = readTopLevelTags(canonicalBytes);
        List<Integer> reversedTags = readTopLevelTags(reversedBytes);
        assertTrue(canonicalTags.size() > 1, "expected multiple top-level fields");
        assertEquals(expectedGroupedReversedTags(canonicalTags), reversedTags);

        io.github.rawvoid.protovia.bench.official.synthetic.DocumentPayload officialDecoded =
            io.github.rawvoid.protovia.bench.official.synthetic.DocumentPayload.parseFrom(reversedBytes);
        assertEquals(officialCanonical, officialDecoded);
        assertEquals(
            officialCanonical,
            io.github.rawvoid.protovia.bench.official.synthetic.DocumentPayload.parseFrom(
                officialDecoded.toByteArray()));

        ProtoCodec<DocumentPayload> codec = Protovia.codec(DocumentPayload.class);
        DocumentPayload protoviaDecoded = codec.fromBytes(reversedBytes);
        assertEquals("doc-2026-0001", protoviaDecoded.str01);
        assertEquals("Line1\nPath=\"C:\\data\\item\"", protoviaDecoded.str04);
        assertEquals("https://example.invalid/assets/v2/item-0001/manifest.json", protoviaDecoded.str11);
        assertEquals("tag-09\tvalue=ok", protoviaDecoded.str15);
        assertEquals(42, protoviaDecoded.int02);
        assertEquals(1009, protoviaDecoded.int07);
        assertEquals(12.75, protoviaDecoded.dbl01);
        assertEquals(443.48999999999995, protoviaDecoded.dbl06);
        assertTrue(protoviaDecoded.flag03);
        assertEquals(5, protoviaDecoded.map02.size());
        assertEquals("quoted=\"yes\"", protoviaDecoded.map02.get("k4"));
        assertEquals(
            officialCanonical,
            io.github.rawvoid.protovia.bench.official.synthetic.DocumentPayload.parseFrom(
                codec.toBytes(protoviaDecoded)));
    }

    @Test
    void reverseTopLevelFieldsCoversAllFourWireTypesOnNumericPayload() throws Exception {
        io.github.rawvoid.protovia.bench.official.synthetic.NumericPayload officialCanonical =
            RealisticWireSamples.officialNumericPayload();
        byte[] canonicalBytes = officialCanonical.toByteArray();
        byte[] reversedBytes = RealisticWireSamples.reverseTopLevelFields(canonicalBytes);

        assertEquals(canonicalBytes.length, reversedBytes.length);
        assertFalse(Arrays.equals(canonicalBytes, reversedBytes));

        List<Integer> canonicalTags = readTopLevelTags(canonicalBytes);
        List<Integer> reversedTags = readTopLevelTags(reversedBytes);
        Set<Integer> wireTypes = new HashSet<>();
        for (int tag : canonicalTags) {
            wireTypes.add(WireType.wireType(tag));
        }
        assertTrue(
            wireTypes.containsAll(Set.of(WireType.VARINT, WireType.I64, WireType.LEN, WireType.I32)),
            "expected VARINT, I64, LEN, and I32 wire types, got: " + wireTypes);
        assertEquals(expectedGroupedReversedTags(canonicalTags), reversedTags);

        io.github.rawvoid.protovia.bench.official.synthetic.NumericPayload officialDecoded =
            io.github.rawvoid.protovia.bench.official.synthetic.NumericPayload.parseFrom(reversedBytes);
        assertEquals(officialCanonical, officialDecoded);
        assertArrayEquals(canonicalBytes, officialDecoded.toByteArray());

        ProtoCodec<NumericPayload> codec = Protovia.codec(NumericPayload.class);
        NumericPayload protoviaDecoded = codec.fromBytes(reversedBytes);
        assertArrayEquals(canonicalBytes, codec.toBytes(protoviaDecoded));
    }

    @Test
    void reverseTopLevelFieldsPreservesRepeatedFieldOrderOnFeedPage() throws Exception {
        io.github.rawvoid.protovia.bench.official.synthetic.FeedPage officialCanonical =
            RealisticWireSamples.officialMixedLocaleFeed();
        byte[] canonicalBytes = officialCanonical.toByteArray();
        byte[] reversedBytes = RealisticWireSamples.reverseTopLevelFields(canonicalBytes);

        assertEquals(canonicalBytes.length, reversedBytes.length);
        assertFalse(Arrays.equals(canonicalBytes, reversedBytes));

        List<Integer> canonicalTags = readTopLevelTags(canonicalBytes);
        List<Integer> reversedTags = readTopLevelTags(reversedBytes);
        assertEquals(List.of(1, 2, 3), distinctFieldNumbers(canonicalTags));
        assertEquals(List.of(3, 2, 1), distinctFieldNumbers(reversedTags));
        assertEquals(expectedGroupedReversedTags(canonicalTags), reversedTags);

        io.github.rawvoid.protovia.bench.official.synthetic.FeedPage officialDecoded =
            io.github.rawvoid.protovia.bench.official.synthetic.FeedPage.parseFrom(reversedBytes);
        assertEquals(officialCanonical, officialDecoded);
        assertEquals(12, officialDecoded.getCardsCount());
        for (int i = 0; i < 12; i++) {
            assertEquals(i + 1, officialDecoded.getCards(i).getId());
        }
        assertArrayEquals(canonicalBytes, officialDecoded.toByteArray());

        ProtoCodec<FeedPage> codec = Protovia.codec(FeedPage.class);
        FeedPage protoviaDecoded = codec.fromBytes(reversedBytes);
        assertEquals(12, protoviaDecoded.cards.size());
        for (int i = 0; i < 12; i++) {
            assertEquals(i + 1, protoviaDecoded.cards.get(i).id);
        }
        assertArrayEquals(canonicalBytes, codec.toBytes(protoviaDecoded));
    }

    @Test
    void reverseTopLevelFieldsHandlesEmptyAndSingleFieldMessages() {
        byte[] emptyReversed = RealisticWireSamples.reverseTopLevelFields(new byte[0]);
        assertArrayEquals(new byte[0], emptyReversed);

        byte[] singleField = io.github.rawvoid.protovia.bench.official.synthetic.DocumentPayload.newBuilder()
            .setStr01("only-one-field")
            .build()
            .toByteArray();
        assertArrayEquals(singleField, RealisticWireSamples.reverseTopLevelFields(singleField));
    }

    @Test
    void eventBatchUnpacksRegularMessageAndSpecialWktAnysInBothEngines() throws Exception {
        io.github.rawvoid.protovia.bench.official.synthetic.EventBatch official =
            RealisticWireSamples.officialEventBatch();
        EventBatch decoded = Protovia.codec(EventBatch.class).fromBytes(official.toByteArray());
        ProtoCodec<EventDetail> detailCodec = Protovia.codec(EventDetail.class);

        assertEquals("evt-20261227-01", decoded.batchId);
        assertEquals(Instant.parse("2026-12-27T08:15:30.123456789Z"), decoded.createdAt);
        assertEquals(Duration.ofSeconds(312, 345_000_000), decoded.window);
        assertEquals(8, decoded.events.size());

        // Event 0: regular EventDetail message in Any, Duration.ZERO
        EventRecord e0 = decoded.events.get(0);
        assertEquals(Duration.ZERO, e0.elapsed);
        assertTrue(e0.payload.is(detailCodec));
        EventDetail d0 = detailCodec.unpack(e0.payload);
        assertEquals(200, d0.code);
        assertEquals("detail-1", d0.name);
        assertEquals(MetricState.OK, d0.state);
        assertTrue(official.getEvents(0).getPayload().is(
            io.github.rawvoid.protovia.bench.official.synthetic.EventDetail.class));
        assertEquals(
            "detail-1",
            official.getEvents(0).getPayload()
                .unpack(io.github.rawvoid.protovia.bench.official.synthetic.EventDetail.class)
                .getName());

        // Event 2: special WKT Timestamp in Any, negative elapsed duration
        EventRecord e2 = decoded.events.get(2);
        assertEquals(Duration.ofSeconds(-3, -250_000_000), e2.elapsed);
        assertTrue(e2.payload.is(TimestampProtoCodec.INSTANCE));
        assertEquals(
            Instant.parse("2026-12-27T09:00:00.250Z"),
            TimestampProtoCodec.INSTANCE.unpack(e2.payload));
        assertTrue(official.getEvents(2).getPayload().is(Timestamp.class));
        assertEquals(250_000_000, official.getEvents(2).getPayload().unpack(Timestamp.class).getNanos());

        // Event 3: special WKT Duration in Any
        EventRecord e3 = decoded.events.get(3);
        assertEquals(Duration.ofSeconds(45, 123_456_789), e3.elapsed);
        assertTrue(e3.payload.is(DurationProtoCodec.INSTANCE));
        assertEquals(
            Duration.ofSeconds(75, 500_000_000),
            DurationProtoCodec.INSTANCE.unpack(e3.payload));
        assertTrue(official.getEvents(3).getPayload().is(com.google.protobuf.Duration.class));
        assertEquals(75L, official.getEvents(3).getPayload().unpack(com.google.protobuf.Duration.class).getSeconds());

        // Event 5: EventDetail with default enum UNKNOWN omitted on wire
        EventDetail d5 = detailCodec.unpack(decoded.events.get(5).payload);
        assertNull(d5.state);

        // Event 7: negative special WKT Duration in Any
        EventRecord e7 = decoded.events.get(7);
        assertEquals(
            Duration.ofSeconds(-8, -750_000_000),
            DurationProtoCodec.INSTANCE.unpack(e7.payload));
    }

    @Test
    void notificationBatchDecodesAllOneofVariantsIncludingZeroEnumAndUnset() {
        byte[] officialBytes = RealisticWireSamples.officialNotificationBatch().toByteArray();
        NotificationBatch decoded = Protovia.codec(NotificationBatch.class).fromBytes(officialBytes);
        assertEquals("ntf-20261227-01", decoded.batchId);
        assertEquals(12, decoded.items.size());

        AlertBody alert = assertInstanceOf(AlertBody.class, decoded.items.get(0).payload);
        assertEquals("ALRT-100", alert.code);
        assertTrue(decoded.items.get(0).acknowledged);

        WebhookBody webhook = assertInstanceOf(WebhookBody.class, decoded.items.get(1).payload);
        assertEquals("POST", webhook.method);
        assertFalse(decoded.items.get(1).acknowledged);

        assertEquals(
            "Scheduled maintenance window starts at 02:00 UTC (#3)",
            assertInstanceOf(String.class, decoded.items.get(2).payload));

        assertEquals(0, assertInstanceOf(Integer.class, decoded.items.get(3).payload));
        assertEquals(MetricState.WARN, assertInstanceOf(MetricState.class, decoded.items.get(4).payload));
        assertNull(decoded.items.get(5).payload);
        assertFalse(decoded.items.get(5).acknowledged);

        assertEquals(209, assertInstanceOf(Integer.class, decoded.items.get(9).payload));
        assertEquals(MetricState.UNKNOWN, assertInstanceOf(MetricState.class, decoded.items.get(10).payload));
        assertNull(decoded.items.get(11).payload);
        assertTrue(decoded.items.get(11).acknowledged);
    }

    @Test
    void orderSnapshotRecordHasEighteenComponentsAndRoundTrips() {
        assertEquals(18, OrderSnapshot.class.getRecordComponents().length);
        byte[] officialBytes = RealisticWireSamples.officialOrderSnapshot().toByteArray();
        ProtoCodec<OrderSnapshot> codec = Protovia.codec(OrderSnapshot.class);
        OrderSnapshot decoded = codec.fromBytes(officialBytes);
        assertEquals(42_019, decoded.orderId());
        assertEquals("ORD-20261227-0042", decoded.orderRef());
        assertEquals("USD", decoded.currency());
        assertEquals(254.21, decoded.total());
        assertEquals(2.25f, decoded.weightKg());
        assertTrue(decoded.expedited());
        assertFalse(decoded.giftWrapped());
        assertEquals(MetricState.OK, decoded.state());
        assertEquals(List.of("express", "fragile", "vip"), decoded.tags());
        assertEquals("EXPRESS-GROUND", decoded.shippingRule().fieldB1);
        assertEquals("SIGNATURE-REQUIRED", decoded.shippingRule().fieldB2);

        byte[] reversedBytes = RealisticWireSamples.reverseTopLevelFields(officialBytes);
        assertFalse(Arrays.equals(officialBytes, reversedBytes));
        OrderSnapshot decodedReversed = codec.fromBytes(reversedBytes);
        assertArrayEquals(officialBytes, codec.toBytes(decodedReversed));
    }

    private static <T, M extends Message> void verifyFixtureParity(Fixture<T, M> fixture)
        throws Exception {
        String label = fixture.label();
        ProtoCodec<T> codec = Protovia.codec(fixture.type());
        M officialSample = fixture.officialSample();
        Parser<M> parser = fixture.officialParser();

        byte[] protoviaBytes = codec.toBytes(fixture.protoviaSample());
        byte[] officialBytes = officialSample.toByteArray();

        int expectedProtoviaLen = officialBytes.length - fixture.omittedMapDefaultBytes();
        assertSizeInRange(label + " protovia wire size", protoviaBytes.length, fixture.minBytes(), fixture.maxBytes());
        assertSizeInRange(label + " official wire size", officialBytes.length, fixture.minBytes(), fixture.maxBytes());
        assertEquals(expectedProtoviaLen, protoviaBytes.length, label + " wire length mismatch");
        if (fixture.exactBytes()) {
            assertArrayEquals(officialBytes, protoviaBytes, label + " protovia wire bytes mismatch");
        }

        // Protovia -> wire bytes -> Official
        M fromProtovia = parser.parseFrom(protoviaBytes);
        assertEquals(officialSample, fromProtovia, label + " protovia -> official mismatch");

        // Official -> wire bytes -> Protovia -> wire bytes -> Official
        T protoviaDecoded = codec.fromBytes(officialBytes);
        byte[] reencoded = codec.toBytes(protoviaDecoded);
        assertEquals(expectedProtoviaLen, reencoded.length, label + " re-encoded wire length mismatch");
        if (fixture.exactBytes()) {
            assertArrayEquals(officialBytes, reencoded, label + " re-encoded wire bytes mismatch");
        }
        assertEquals(
            officialSample,
            parser.parseFrom(reencoded),
            label + " official -> protovia -> official mismatch");

        // Official -> wire bytes -> Protovia -> wire bytes -> Protovia -> wire bytes -> Official
        T roundTripped = codec.fromBytes(reencoded);
        byte[] roundTrippedBytes = codec.toBytes(roundTripped);
        assertEquals(expectedProtoviaLen, roundTrippedBytes.length, label + " round-trip wire length mismatch");
        if (fixture.exactBytes()) {
            assertArrayEquals(officialBytes, roundTrippedBytes, label + " round-trip wire bytes mismatch");
        }
        assertEquals(
            officialSample,
            parser.parseFrom(roundTrippedBytes),
            label + " official -> protovia -> protovia -> official mismatch");
    }

    private static void assertSizeInRange(String label, int actual, int minBytes, int maxBytes) {
        assertTrue(
            actual >= minBytes && actual <= maxBytes,
            label + " out of expected range [" + minBytes + ", " + maxBytes + "]: " + actual);
    }

    private static void assertNestedCatalogEntry(CatalogEntry entry, int index) {
        assertEquals(1000 + index, entry.groupId);
        assertEquals("标签", entry.labelText);
        assertEquals(232.2 + index, entry.amount01);
        assertEquals(0.0, entry.amount05);
        assertEquals(-12.5 - index * 0.25, entry.amount06);
        assertEquals(index % 2 == 0, entry.verified);
        assertNull(entry.payload);
        assertEquals(2, entry.segments.size());

        SegmentNode s0 = entry.segments.get(0);
        assertEquals("N01", s0.nodeCode);
        assertEquals("R" + (1000 + index * 10 + 1), s0.refNo);
        assertFalse(s0.shared);
        assertEquals(1, s0.seqNo);

        SegmentNode s1 = entry.segments.get(1);
        assertEquals("N02", s1.nodeCode);
        assertTrue(s1.shared);
        assertEquals(2, s1.seqNo);

        PolicyGroup policy = entry.policy;
        assertNotNull(policy);
        assertNull(policy.note);
        assertEquals("VAL-A1-" + index, policy.blockA.fieldA1);
        assertEquals("VAL-A7", policy.blockA.fieldA7);
        assertEquals("VAL-B1", policy.blockB.fieldB1);
        assertEquals("VAL-C2", policy.blockC.fieldC2);
        assertEquals("VAL-D2", policy.blockD.fieldD2);
    }

    private static List<Integer> readTopLevelTags(byte[] wireBytes) {
        ProtoReader reader = ProtoReader.of(wireBytes);
        List<Integer> tags = new ArrayList<>();
        int tag;
        while ((tag = reader.readTag()) != 0) {
            tags.add(tag);
            reader.skipField();
        }
        return tags;
    }

    private static List<Integer> expectedGroupedReversedTags(List<Integer> canonicalTags) {
        Map<Integer, List<Integer>> byField = new LinkedHashMap<>();
        for (int tag : canonicalTags) {
            byField.computeIfAbsent(WireType.fieldNumber(tag), ignored -> new ArrayList<>()).add(tag);
        }
        List<List<Integer>> groups = new ArrayList<>(byField.values());
        Collections.reverse(groups);
        List<Integer> result = new ArrayList<>(canonicalTags.size());
        for (List<Integer> group : groups) {
            result.addAll(group);
        }
        return result;
    }

    private static List<Integer> distinctFieldNumbers(List<Integer> tags) {
        List<Integer> fields = new ArrayList<>();
        for (int tag : tags) {
            int field = WireType.fieldNumber(tag);
            if (!fields.contains(field)) {
                fields.add(field);
            }
        }
        return fields;
    }
}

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

import com.google.protobuf.ByteString;
import io.github.rawvoid.protovia.bench.model.synthetic.CatalogEntry;
import io.github.rawvoid.protovia.bench.model.synthetic.CatalogEnvelope;
import io.github.rawvoid.protovia.bench.model.synthetic.DocumentPayload;
import io.github.rawvoid.protovia.bench.model.synthetic.FeedCard;
import io.github.rawvoid.protovia.bench.model.synthetic.FeedPage;
import io.github.rawvoid.protovia.bench.model.synthetic.MetricBatch;
import io.github.rawvoid.protovia.bench.model.synthetic.MetricRecord;
import io.github.rawvoid.protovia.bench.model.synthetic.MetricState;
import io.github.rawvoid.protovia.bench.model.synthetic.NumericPayload;
import io.github.rawvoid.protovia.bench.model.synthetic.PolicyGroup;
import io.github.rawvoid.protovia.bench.model.synthetic.RuleBlockA;
import io.github.rawvoid.protovia.bench.model.synthetic.RuleBlockB;
import io.github.rawvoid.protovia.bench.model.synthetic.RuleBlockC;
import io.github.rawvoid.protovia.bench.model.synthetic.RuleBlockD;
import io.github.rawvoid.protovia.bench.model.synthetic.SegmentNode;
import io.github.rawvoid.protovia.collect.DoubleArrayList;
import io.github.rawvoid.protovia.collect.IntArrayList;
import io.github.rawvoid.protovia.collect.LongArrayList;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import io.github.rawvoid.protovia.wire.WireType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Shared synthetic wire fixtures for realistic protobuf benchmarks and parity tests.
 * Official {@code protobuf-java} instances are constructed directly from the Protovia fixtures
 * so both sides share a single source of truth.
 *
 * @author Rawvoid
 */
final class RealisticWireSamples {

    private RealisticWireSamples() {
    }

    static NumericPayload numericPayload() {
        NumericPayload sample = new NumericPayload();
        sample.id = -1_234_567_890_123L;
        sample.timestampMs = 1_798_330_000_123L;
        sample.delta = -98_765_432_109L;
        sample.hash = 0x9E3779B97F4A7C15L;
        sample.checksum = -0x5A3C2E1F;
        sample.active = true;
        sample.verified = true;

        byte[] payload = new byte[64];
        for (int i = 0; i < payload.length; i++) {
            payload[i] = (byte) (i * 31 + 7);
        }
        sample.payload = payload;

        IntArrayList intSeries = new IntArrayList(256);
        for (int i = 0; i < 256; i++) {
            int value = switch (i & 3) {
                case 0 -> i >>> 2;
                case 1 -> 128 + i * 37;
                case 2 -> 20_000 + i * 199;
                default -> -(i * 17 + 1);
            };
            intSeries.addInt(value);
        }
        sample.intSeries = intSeries;

        LongArrayList longSeries = new LongArrayList(128);
        for (int i = 0; i < 128; i++) {
            long value = switch (i & 7) {
                case 0 -> i;                                  // 1-byte varint
                case 1 -> 1_000L + i;                         // 2-byte varint
                case 2 -> 100_000L + i * 17L;                 // 3-byte varint
                case 3 -> 10_000_000L + i * 1_009L;           // 4-byte varint
                case 4 -> 1_000_000_000L + i * 100_003L;      // 5-byte varint
                case 5 -> 1_798_330_000_000L + i * 1_000L;    // 6-byte varint
                case 6 -> 10_000_000_000_000L + i * 1_000_003L; // 7-byte varint
                default -> 1_000_000_000_000_000L + i * 100_000_007L; // 8-byte varint
            };
            longSeries.addLong(value);
        }
        sample.longSeries = longSeries;

        DoubleArrayList doubleSeries = new DoubleArrayList(128);
        for (int i = 0; i < 128; i++) {
            doubleSeries.addDouble((i - 64) * 1.125 + (i % 7) * 0.015625 + (i % 3 == 0 ? 1000.25 : 0.0));
        }
        sample.doubleSeries = doubleSeries;

        sample.label = "numeric-payload-benchmark-label-0123456789abcdef-wire-series-v01";
        return sample;
    }

    static io.github.rawvoid.protovia.bench.official.synthetic.CatalogEnvelope officialNestedCatalogSingle() {
        return toOfficial(RealisticJsonSamples.nestedCatalogSingle());
    }

    static io.github.rawvoid.protovia.bench.official.synthetic.CatalogEnvelope officialNestedCatalogBatch20() {
        return toOfficial(RealisticJsonSamples.nestedCatalogBatch20());
    }

    static io.github.rawvoid.protovia.bench.official.synthetic.MetricBatch officialTelemetryBatch10() {
        return toOfficial(RealisticJsonSamples.telemetryBatch10());
    }

    static io.github.rawvoid.protovia.bench.official.synthetic.DocumentPayload officialSparseDocumentSparse() {
        return toOfficial(RealisticJsonSamples.sparseDocumentSparse());
    }

    static io.github.rawvoid.protovia.bench.official.synthetic.FeedPage officialMixedLocaleFeed() {
        return toOfficial(RealisticJsonSamples.mixedLocaleFeed());
    }

    static io.github.rawvoid.protovia.bench.official.synthetic.NumericPayload officialNumericPayload() {
        return toOfficial(numericPayload());
    }

    /**
     * Reorders the distinct top-level field numbers of a valid wire message into reverse
     * first-seen order while keeping each field's tag/payload bytes intact and preserving
     * original FIFO order among repeated or duplicate occurrences of the same field number.
     *
     * @param canonicalWireBytes encoded protobuf message
     * @return byte-valid wire message with distinct top-level field numbers reversed
     */
    static byte[] reverseTopLevelFields(byte[] canonicalWireBytes) {
        ProtoReader reader = ProtoReader.of(canonicalWireBytes);
        Map<Integer, List<byte[]>> chunksByField = new LinkedHashMap<>();
        int tag;
        while ((tag = reader.readTag()) != 0) {
            ProtoWriter chunk = ProtoWriter.growing();
            reader.captureFieldTo(chunk);
            chunksByField.computeIfAbsent(WireType.fieldNumber(tag), ignored -> new ArrayList<>())
                .add(chunk.toByteArray());
        }
        List<List<byte[]>> groups = new ArrayList<>(chunksByField.values());
        ProtoWriter out = ProtoWriter.growing();
        for (int i = groups.size() - 1; i >= 0; i--) {
            for (byte[] fieldBytes : groups.get(i)) {
                out.writeRawBytes(fieldBytes, 0, fieldBytes.length);
            }
        }
        return out.toByteArray();
    }

    private static io.github.rawvoid.protovia.bench.official.synthetic.CatalogEnvelope toOfficial(
        CatalogEnvelope src) {
        var b = io.github.rawvoid.protovia.bench.official.synthetic.CatalogEnvelope.newBuilder();
        setIfPresent(src.tenantCode, b::setTenantCode);
        b.setGroupId(src.groupId);
        setIfPresent(src.lookupKey, b::setLookupKey);
        setIfPresent(src.stamp, b::setStamp);
        setIfPresent(src.channel, b::setChannel);
        b.setBatchSize(src.batchSize);
        setIfPresent(src.tagCode, b::setTagCode);
        if (src.entries != null) {
            for (CatalogEntry entry : src.entries) {
                b.addEntries(toOfficial(entry));
            }
        }
        return b.build();
    }

    private static io.github.rawvoid.protovia.bench.official.synthetic.CatalogEntry toOfficial(
        CatalogEntry src) {
        var b = io.github.rawvoid.protovia.bench.official.synthetic.CatalogEntry.newBuilder();
        b.setGroupId(src.groupId);
        setIfPresent(src.labelText, b::setLabelText);
        setIfPresent(src.codeA, b::setCodeA);
        setIfPresent(src.codeB, b::setCodeB);
        setIfPresent(src.codeC, b::setCodeC);
        b.setCountA(src.countA);
        setIfPresent(src.unitCode, b::setUnitCode);
        b.setAmount01(src.amount01);
        b.setAmount02(src.amount02);
        b.setAmount03(src.amount03);
        b.setAmount04(src.amount04);
        b.setAmount05(src.amount05);
        b.setAmount06(src.amount06);
        b.setAmount07(src.amount07);
        b.setAmount08(src.amount08);
        b.setAmount09(src.amount09);
        b.setAmount10(src.amount10);
        b.setAmount11(src.amount11);
        b.setAmount12(src.amount12);
        setIfPresent(src.modeFlag, b::setModeFlag);
        b.setVerified(src.verified);
        setIfPresent(src.tierCode, b::setTierCode);
        setIfPresent(src.payload, b::setPayload);
        setIfPresent(src.stamp, b::setStamp);
        setIfPresent(src.channel, b::setChannel);
        setIfPresent(src.tagCode, b::setTagCode);
        setIfPresent(src.policyCode, b::setPolicyCode);
        b.setBatchSize(src.batchSize);
        setIfPresent(src.recordedAt, b::setRecordedAt);
        setIfPresent(src.stateA, b::setStateA);
        setIfPresent(src.stateB, b::setStateB);
        setIfPresent(src.note0, b::setNote0);
        setIfPresent(src.note1, b::setNote1);
        setIfPresent(src.note2, b::setNote2);
        if (src.segments != null) {
            for (SegmentNode segment : src.segments) {
                b.addSegments(toOfficial(segment));
            }
        }
        if (src.policy != null) {
            b.setPolicy(toOfficial(src.policy));
        }
        return b.build();
    }

    private static io.github.rawvoid.protovia.bench.official.synthetic.SegmentNode toOfficial(
        SegmentNode src) {
        var b = io.github.rawvoid.protovia.bench.official.synthetic.SegmentNode.newBuilder();
        setIfPresent(src.nodeCode, b::setNodeCode);
        setIfPresent(src.codeA, b::setCodeA);
        setIfPresent(src.dateA, b::setDateA);
        setIfPresent(src.refNo, b::setRefNo);
        setIfPresent(src.timeA, b::setTimeA);
        setIfPresent(src.slotA, b::setSlotA);
        setIfPresent(src.codeB, b::setCodeB);
        setIfPresent(src.dateB, b::setDateB);
        setIfPresent(src.timeB, b::setTimeB);
        setIfPresent(src.slotB, b::setSlotB);
        setIfPresent(src.grade, b::setGrade);
        setIfPresent(src.tier, b::setTier);
        setIfPresent(src.kind, b::setKind);
        b.setShared(src.shared);
        b.setSpanA(src.spanA);
        b.setSpanB(src.spanB);
        setIfPresent(src.extra, b::setExtra);
        setIfPresent(src.altCode, b::setAltCode);
        setIfPresent(src.altRef, b::setAltRef);
        b.setSeqNo(src.seqNo);
        return b.build();
    }

    private static io.github.rawvoid.protovia.bench.official.synthetic.PolicyGroup toOfficial(
        PolicyGroup src) {
        var b = io.github.rawvoid.protovia.bench.official.synthetic.PolicyGroup.newBuilder();
        if (src.blockA != null) {
            b.setBlockA(toOfficial(src.blockA));
        }
        if (src.blockB != null) {
            b.setBlockB(toOfficial(src.blockB));
        }
        if (src.blockC != null) {
            b.setBlockC(toOfficial(src.blockC));
        }
        if (src.blockD != null) {
            b.setBlockD(toOfficial(src.blockD));
        }
        setIfPresent(src.note, b::setNote);
        return b.build();
    }

    private static io.github.rawvoid.protovia.bench.official.synthetic.RuleBlockA toOfficial(
        RuleBlockA src) {
        var b = io.github.rawvoid.protovia.bench.official.synthetic.RuleBlockA.newBuilder();
        setIfPresent(src.fieldA1, b::setFieldA1);
        setIfPresent(src.fieldA2, b::setFieldA2);
        setIfPresent(src.fieldA3, b::setFieldA3);
        setIfPresent(src.fieldA4, b::setFieldA4);
        setIfPresent(src.fieldA5, b::setFieldA5);
        setIfPresent(src.fieldA6, b::setFieldA6);
        setIfPresent(src.fieldA7, b::setFieldA7);
        return b.build();
    }

    private static io.github.rawvoid.protovia.bench.official.synthetic.RuleBlockB toOfficial(
        RuleBlockB src) {
        var b = io.github.rawvoid.protovia.bench.official.synthetic.RuleBlockB.newBuilder();
        setIfPresent(src.fieldB1, b::setFieldB1);
        setIfPresent(src.fieldB2, b::setFieldB2);
        return b.build();
    }

    private static io.github.rawvoid.protovia.bench.official.synthetic.RuleBlockC toOfficial(
        RuleBlockC src) {
        var b = io.github.rawvoid.protovia.bench.official.synthetic.RuleBlockC.newBuilder();
        setIfPresent(src.fieldC1, b::setFieldC1);
        setIfPresent(src.fieldC2, b::setFieldC2);
        return b.build();
    }

    private static io.github.rawvoid.protovia.bench.official.synthetic.RuleBlockD toOfficial(
        RuleBlockD src) {
        var b = io.github.rawvoid.protovia.bench.official.synthetic.RuleBlockD.newBuilder();
        setIfPresent(src.fieldD1, b::setFieldD1);
        setIfPresent(src.fieldD2, b::setFieldD2);
        return b.build();
    }

    private static io.github.rawvoid.protovia.bench.official.synthetic.MetricBatch toOfficial(
        MetricBatch src) {
        var b = io.github.rawvoid.protovia.bench.official.synthetic.MetricBatch.newBuilder();
        setIfPresent(src.batchId, b::setBatchId);
        setIfPresent(src.cluster, b::setCluster);
        if (src.records != null) {
            for (MetricRecord record : src.records) {
                b.addRecords(toOfficial(record));
            }
        }
        return b.build();
    }

    private static io.github.rawvoid.protovia.bench.official.synthetic.MetricRecord toOfficial(
        MetricRecord src) {
        var b = io.github.rawvoid.protovia.bench.official.synthetic.MetricRecord.newBuilder();
        b.setSeq(src.seq);
        b.setNodeCode(src.nodeCode);
        b.setValueF32(src.valueF32);
        b.setRatioF32(src.ratioF32);
        b.setDeltaF32(src.deltaF32);
        b.setP50(src.p50);
        b.setP95(src.p95);
        b.setP99(src.p99);
        b.setMean(src.mean);
        b.setActive(src.active);
        setIfPresent(src.timestamp, b::setTimestamp);
        if (src.state != null) {
            b.setState(toOfficial(src.state));
        }
        if (src.gauges != null) {
            b.putAllGauges(src.gauges);
        }
        return b.build();
    }

    private static io.github.rawvoid.protovia.bench.official.synthetic.MetricState toOfficial(
        MetricState src) {
        return switch (src) {
            case UNKNOWN -> io.github.rawvoid.protovia.bench.official.synthetic.MetricState.METRIC_STATE_UNKNOWN;
            case OK -> io.github.rawvoid.protovia.bench.official.synthetic.MetricState.METRIC_STATE_OK;
            case WARN -> io.github.rawvoid.protovia.bench.official.synthetic.MetricState.METRIC_STATE_WARN;
            case ERROR -> io.github.rawvoid.protovia.bench.official.synthetic.MetricState.METRIC_STATE_ERROR;
        };
    }

    private static io.github.rawvoid.protovia.bench.official.synthetic.DocumentPayload toOfficial(
        DocumentPayload src) {
        var b = io.github.rawvoid.protovia.bench.official.synthetic.DocumentPayload.newBuilder();
        setIfPresent(src.str01, b::setStr01);
        setIfPresent(src.str02, b::setStr02);
        setIfPresent(src.str03, b::setStr03);
        setIfPresent(src.str04, b::setStr04);
        setIfPresent(src.str05, b::setStr05);
        setIfPresent(src.str06, b::setStr06);
        setIfPresent(src.str07, b::setStr07);
        setIfPresent(src.str08, b::setStr08);
        setIfPresent(src.str09, b::setStr09);
        setIfPresent(src.str10, b::setStr10);
        setIfPresent(src.str11, b::setStr11);
        setIfPresent(src.str12, b::setStr12);
        setIfPresent(src.str13, b::setStr13);
        setIfPresent(src.str14, b::setStr14);
        setIfPresent(src.str15, b::setStr15);
        setIfPresent(src.str16, b::setStr16);
        b.setInt01(src.int01);
        b.setInt02(src.int02);
        b.setInt03(src.int03);
        b.setInt04(src.int04);
        b.setInt05(src.int05);
        b.setInt06(src.int06);
        b.setInt07(src.int07);
        b.setInt08(src.int08);
        b.setDbl01(src.dbl01);
        b.setDbl02(src.dbl02);
        b.setDbl03(src.dbl03);
        b.setDbl04(src.dbl04);
        b.setDbl05(src.dbl05);
        b.setDbl06(src.dbl06);
        b.setDbl07(src.dbl07);
        b.setDbl08(src.dbl08);
        b.setFlag01(src.flag01);
        b.setFlag02(src.flag02);
        b.setFlag03(src.flag03);
        b.setFlag04(src.flag04);
        if (src.map01 != null) {
            b.putAllMap01(src.map01);
        }
        if (src.map02 != null) {
            b.putAllMap02(src.map02);
        }
        if (src.map03 != null) {
            b.putAllMap03(src.map03);
        }
        if (src.map04 != null) {
            b.putAllMap04(src.map04);
        }
        return b.build();
    }

    private static io.github.rawvoid.protovia.bench.official.synthetic.FeedPage toOfficial(
        FeedPage src) {
        var b = io.github.rawvoid.protovia.bench.official.synthetic.FeedPage.newBuilder();
        setIfPresent(src.pageId, b::setPageId);
        setIfPresent(src.cursor, b::setCursor);
        if (src.cards != null) {
            for (FeedCard card : src.cards) {
                b.addCards(toOfficial(card));
            }
        }
        return b.build();
    }

    private static io.github.rawvoid.protovia.bench.official.synthetic.FeedCard toOfficial(
        FeedCard src) {
        var b = io.github.rawvoid.protovia.bench.official.synthetic.FeedCard.newBuilder();
        b.setId(src.id);
        setIfPresent(src.author, b::setAuthor);
        setIfPresent(src.locale, b::setLocale);
        setIfPresent(src.title, b::setTitle);
        setIfPresent(src.body, b::setBody);
        b.setScore(src.score);
        b.setPinned(src.pinned);
        if (src.tags != null) {
            b.addAllTags(src.tags);
        }
        return b.build();
    }

    private static io.github.rawvoid.protovia.bench.official.synthetic.NumericPayload toOfficial(
        NumericPayload src) {
        var b = io.github.rawvoid.protovia.bench.official.synthetic.NumericPayload.newBuilder();
        b.setId(src.id);
        b.setTimestampMs(src.timestampMs);
        b.setDelta(src.delta);
        b.setHash(src.hash);
        b.setChecksum(src.checksum);
        b.setActive(src.active);
        b.setVerified(src.verified);
        if (src.payload != null) {
            b.setPayload(ByteString.copyFrom(src.payload));
        }
        if (src.intSeries != null) {
            b.addAllIntSeries(src.intSeries);
        }
        if (src.longSeries != null) {
            b.addAllLongSeries(src.longSeries);
        }
        if (src.doubleSeries != null) {
            b.addAllDoubleSeries(src.doubleSeries);
        }
        setIfPresent(src.label, b::setLabel);
        return b.build();
    }

    private static <T> void setIfPresent(T value, Consumer<T> setter) {
        if (value != null) {
            setter.accept(value);
        }
    }
}

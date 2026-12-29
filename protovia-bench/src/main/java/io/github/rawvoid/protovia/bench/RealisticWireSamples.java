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

import com.google.protobuf.Any;
import com.google.protobuf.ByteString;
import com.google.protobuf.Timestamp;
import io.github.rawvoid.protovia.UnknownFields;
import io.github.rawvoid.protovia.bench.model.synthetic.AlertBody;
import io.github.rawvoid.protovia.bench.model.synthetic.CatalogEntry;
import io.github.rawvoid.protovia.bench.model.synthetic.CatalogEnvelope;
import io.github.rawvoid.protovia.bench.model.synthetic.DocumentPayload;
import io.github.rawvoid.protovia.bench.model.synthetic.EventBatch;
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
import io.github.rawvoid.protovia.bench.model.synthetic.RuleBlockA;
import io.github.rawvoid.protovia.bench.model.synthetic.RuleBlockB;
import io.github.rawvoid.protovia.bench.model.synthetic.RuleBlockC;
import io.github.rawvoid.protovia.bench.model.synthetic.RuleBlockD;
import io.github.rawvoid.protovia.bench.model.synthetic.SegmentNode;
import io.github.rawvoid.protovia.bench.model.synthetic.WebhookBody;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.WireType;

import java.time.Duration;
import java.time.Instant;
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
        return RealisticJsonSamples.numericPayload();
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

    static io.github.rawvoid.protovia.bench.official.synthetic.EventBatch officialEventBatch() {
        return toOfficial(RealisticJsonSamples.eventBatch());
    }

    static io.github.rawvoid.protovia.bench.official.synthetic.NotificationBatch officialNotificationBatch() {
        return toOfficial(RealisticJsonSamples.notificationBatch());
    }

    static io.github.rawvoid.protovia.bench.official.synthetic.OrderSnapshot officialOrderSnapshot() {
        return toOfficial(RealisticJsonSamples.orderSnapshot());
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
        Map<Integer, UnknownFields.Builder> chunksByField = new LinkedHashMap<>();
        int tag;
        while ((tag = reader.readTag()) != 0) {
            chunksByField
                .computeIfAbsent(WireType.fieldNumber(tag), ignored -> UnknownFields.builder())
                .merge(reader);
        }
        List<UnknownFields.Builder> groups = new ArrayList<>(chunksByField.values());
        UnknownFields.Builder out = UnknownFields.builder();
        for (int i = groups.size() - 1; i >= 0; i--) {
            out.merge(groups.get(i).build());
        }
        return out.build().toByteArray();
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

    private static io.github.rawvoid.protovia.bench.official.synthetic.EventBatch toOfficial(
        EventBatch src) {
        var b = io.github.rawvoid.protovia.bench.official.synthetic.EventBatch.newBuilder();
        setIfPresent(src.batchId, b::setBatchId);
        if (src.createdAt != null) {
            b.setCreatedAt(toOfficialTimestamp(src.createdAt));
        }
        if (src.window != null) {
            b.setWindow(toOfficialDuration(src.window));
        }
        if (src.events != null) {
            for (EventRecord event : src.events) {
                b.addEvents(toOfficial(event));
            }
        }
        return b.build();
    }

    private static io.github.rawvoid.protovia.bench.official.synthetic.EventRecord toOfficial(
        EventRecord src) {
        var b = io.github.rawvoid.protovia.bench.official.synthetic.EventRecord.newBuilder();
        b.setSeq(src.seq);
        setIfPresent(src.source, b::setSource);
        if (src.occurredAt != null) {
            b.setOccurredAt(toOfficialTimestamp(src.occurredAt));
        }
        if (src.elapsed != null) {
            b.setElapsed(toOfficialDuration(src.elapsed));
        }
        if (src.payload != null) {
            b.setPayload(Any.newBuilder()
                .setTypeUrl(src.payload.typeUrl())
                .setValue(ByteString.copyFrom(src.payload.value()))
                .build());
        }
        return b.build();
    }

    private static Timestamp toOfficialTimestamp(Instant value) {
        return Timestamp.newBuilder()
            .setSeconds(value.getEpochSecond())
            .setNanos(value.getNano())
            .build();
    }

    private static com.google.protobuf.Duration toOfficialDuration(Duration value) {
        long seconds = value.getSeconds();
        int nanos = value.getNano();
        if (seconds < 0 && nanos > 0) {
            seconds += 1;
            nanos -= 1_000_000_000;
        }
        return com.google.protobuf.Duration.newBuilder()
            .setSeconds(seconds)
            .setNanos(nanos)
            .build();
    }

    private static io.github.rawvoid.protovia.bench.official.synthetic.NotificationBatch toOfficial(
        NotificationBatch src) {
        var b = io.github.rawvoid.protovia.bench.official.synthetic.NotificationBatch.newBuilder();
        setIfPresent(src.batchId, b::setBatchId);
        if (src.items != null) {
            for (NotificationItem item : src.items) {
                b.addItems(toOfficial(item));
            }
        }
        return b.build();
    }

    private static io.github.rawvoid.protovia.bench.official.synthetic.NotificationItem toOfficial(
        NotificationItem src) {
        var b = io.github.rawvoid.protovia.bench.official.synthetic.NotificationItem.newBuilder();
        b.setId(src.id);
        setIfPresent(src.target, b::setTarget);
        if (src.payload instanceof AlertBody alert) {
            var alertBuilder = io.github.rawvoid.protovia.bench.official.synthetic.AlertBody.newBuilder();
            setIfPresent(alert.code, alertBuilder::setCode);
            setIfPresent(alert.summary, alertBuilder::setSummary);
            alertBuilder.setSeverity(alert.severity);
            b.setAlert(alertBuilder.build());
        } else if (src.payload instanceof WebhookBody webhook) {
            var webhookBuilder = io.github.rawvoid.protovia.bench.official.synthetic.WebhookBody.newBuilder();
            setIfPresent(webhook.url, webhookBuilder::setUrl);
            setIfPresent(webhook.method, webhookBuilder::setMethod);
            webhookBuilder.setTimeoutMs(webhook.timeoutMs);
            b.setWebhook(webhookBuilder.build());
        } else if (src.payload instanceof String text) {
            b.setText(text);
        } else if (src.payload instanceof Integer code) {
            b.setNumericCode(code);
        } else if (src.payload instanceof MetricState state) {
            b.setState(toOfficial(state));
        } else if (src.payload != null) {
            throw new IllegalArgumentException("Unsupported NotificationItem payload: " + src.payload.getClass());
        }
        b.setAcknowledged(src.acknowledged);
        return b.build();
    }

    private static io.github.rawvoid.protovia.bench.official.synthetic.OrderSnapshot toOfficial(
        OrderSnapshot src) {
        var b = io.github.rawvoid.protovia.bench.official.synthetic.OrderSnapshot.newBuilder();
        b.setOrderId(src.orderId());
        setIfPresent(src.orderRef(), b::setOrderRef);
        setIfPresent(src.customerCode(), b::setCustomerCode);
        setIfPresent(src.currency(), b::setCurrency);
        b.setItemCount(src.itemCount());
        b.setPriority(src.priority());
        b.setRetryCount(src.retryCount());
        b.setSubtotal(src.subtotal());
        b.setTax(src.tax());
        b.setDiscount(src.discount());
        b.setTotal(src.total());
        b.setWeightKg(src.weightKg());
        b.setExpedited(src.expedited());
        b.setGiftWrapped(src.giftWrapped());
        if (src.state() != null) {
            b.setState(toOfficial(src.state()));
        }
        setIfPresent(src.region(), b::setRegion);
        if (src.tags() != null) {
            b.addAllTags(src.tags());
        }
        if (src.shippingRule() != null) {
            b.setShippingRule(toOfficial(src.shippingRule()));
        }
        return b.build();
    }

    private static <T> void setIfPresent(T value, Consumer<T> setter) {
        if (value != null) {
            setter.accept(value);
        }
    }
}

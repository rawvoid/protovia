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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.rawvoid.protovia.ProtoCodec;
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
import io.github.rawvoid.protovia.bench.model.synthetic.RuleBlockA;
import io.github.rawvoid.protovia.bench.model.synthetic.RuleBlockB;
import io.github.rawvoid.protovia.bench.model.synthetic.RuleBlockC;
import io.github.rawvoid.protovia.bench.model.synthetic.RuleBlockD;
import io.github.rawvoid.protovia.bench.model.synthetic.SegmentNode;
import io.github.rawvoid.protovia.bench.model.synthetic.WebhookBody;
import io.github.rawvoid.protovia.collect.DoubleArrayList;
import io.github.rawvoid.protovia.collect.IntArrayList;
import io.github.rawvoid.protovia.collect.LongArrayList;
import io.github.rawvoid.protovia.json.JsonTypeRegistry;
import io.github.rawvoid.protovia.wkt.DurationProtoCodec;
import io.github.rawvoid.protovia.wkt.TimestampProtoCodec;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared synthetic fixtures for realistic JSON benchmarks and cross-engine parity tests.
 *
 * @author Rawvoid
 */
final class RealisticJsonSamples {

    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();
    private static final JsonTypeRegistry EVENT_TYPE_REGISTRY =
        JsonTypeRegistry.builder().add(EventDetail.class).build();

    private RealisticJsonSamples() {
    }

    static JsonTypeRegistry eventTypeRegistry() {
        return EVENT_TYPE_REGISTRY;
    }

    static CatalogEnvelope nestedCatalogSingle() {
        return buildCatalogEnvelope(1);
    }

    static CatalogEnvelope nestedCatalogBatch20() {
        return buildCatalogEnvelope(20);
    }

    static MetricBatch telemetryBatch10() {
        MetricBatch batch = new MetricBatch();
        batch.batchId = "batch-20261227-01";
        batch.cluster = "cluster-a1";
        MetricState[] states = {
            MetricState.OK, MetricState.WARN, MetricState.ERROR, MetricState.UNKNOWN
        };
        float[] sampleValues = {12.5f, 1.25E-4f, 3.45E7f};
        float[] sampleSteps = {1.5f, 0.25E-4f, 10_000.0f};
        List<MetricRecord> records = new ArrayList<>(10);
        for (int i = 0; i < 10; i++) {
            MetricRecord record = new MetricRecord();
            record.seq = i + 1;
            record.nodeCode = 100 + i;
            record.valueF32 = sampleValues[i % sampleValues.length] + i * sampleSteps[i % sampleSteps.length];
            record.ratioF32 = 0.25f + i * 0.0625f;
            record.deltaF32 = (i % 2 == 0 ? 1.5f : -2.25f) * (i + 1);
            record.p50 = 14.2 + i * 0.5;
            record.p95 = 48.75 + i * 1.25;
            record.p99 = 112.875 + i * 2.5;
            record.mean = 21.289999999999996;
            record.active = i % 3 != 0;
            record.timestamp = "2026-12-27T00:06:40Z";
            record.state = states[i % states.length];
            Map<String, Double> gauges = new LinkedHashMap<>();
            gauges.put("g1", 0.5 + i * 0.25);
            gauges.put("g2", 10.0 + i);
            gauges.put("g3", 232.2 + i);
            gauges.put("g4", i % 2 == 0 ? 0.0 : -1.5);
            record.gauges = gauges;
            records.add(record);
        }
        batch.records = records;
        return batch;
    }

    static DocumentPayload sparseDocumentSparse() {
        DocumentPayload doc = new DocumentPayload();
        doc.str01 = "doc-2026-0001";
        doc.str04 = "Line1\nPath=\"C:\\data\\item\"";
        doc.str09 = "mode-alpha";
        doc.str11 = "https://example.invalid/assets/v2/item-0001/manifest.json";
        doc.str15 = "tag-09\tvalue=ok";
        doc.int02 = 42;
        doc.int07 = 1009;
        doc.dbl01 = 12.75;
        doc.dbl04 = 232.2;
        doc.dbl06 = 443.48999999999995;
        doc.flag03 = true;
        Map<String, String> map = new LinkedHashMap<>();
        map.put("k1", "v1");
        map.put("k2", "LineA\nLineB");
        map.put("k3", "C:\\ref\\01");
        map.put("k4", "quoted=\"yes\"");
        map.put("k5", "segment-alpha-02");
        doc.map02 = map;
        return doc;
    }

    static FeedPage mixedLocaleFeed() {
        FeedPage page = new FeedPage();
        page.pageId = "page-20261227-01";
        page.cursor = "cur-0012";
        String[] locales = {"en-US", "fr-FR", "zh-CN"};
        List<FeedCard> cards = new ArrayList<>(12);
        for (int i = 0; i < 12; i++) {
            int seq = i + 1;
            FeedCard card = new FeedCard();
            card.id = seq;
            card.author = "author-" + seq;
            card.locale = locales[i % locales.length];
            card.title = "Card " + seq + " Summary";
            card.body = "Summary #" + seq
                + " status=ok zone=a" + (i % 4)
                + " metric=nominal Café résumé 测试内容卡片 🚀✨"
                + " ref=k" + (1000 + seq)
                + " Café résumé 测试内容卡片 🚀✨"
                + " baseline ASCII payload for mixed locale encoding measurement and steady buffer throughput.";
            card.score = 80.5 + i * 1.25;
            card.pinned = i % 4 == 0;
            card.tags = List.of("t1", "t" + (i % 5 + 2), "feed");
            cards.add(card);
        }
        page.cards = cards;
        return page;
    }

    static FeedPage cjkFeed() {
        FeedPage page = new FeedPage();
        page.pageId = "page-20261227-cjk-01";
        page.cursor = "cur-cjk-0012";
        String[] cjkOrdinals = {
            "一", "二", "三", "四", "五", "六", "七", "八", "九", "十", "十一", "十二"
        };
        String[] titlePrefixes = {
            "分布式消息队列高吞吐架构设计与低延迟序列化实践专题第",
            "云原生可观测性指标采集链路优化与存储压缩策略解析专题第",
            "实时推荐引擎特征索引构建、多级缓存协同与容灾演练专题第",
            "跨地域数据同步一致性保障、热点分片治理与灰度发布专题第"
        };
        String[] bodySegments64 = {
            "实时数据管道在高峰流量下保持稳定吞吐，通过批量编解码、零拷贝缓冲复用与紧凑字段索引降低内存分配压力，确保多语言文本完整无损传输。",
            "服务端网关在跨地域多活部署中执行细粒度熔断，结合异步回压、连接池预热与自适应分片路由维持平稳延迟，支撑核心在线业务持续高可用运行。",
            "流式计算作业在面对突发峰值采用分层窗口聚合，借助列式压缩、本地状态快照与增量检查点缩短故障恢复耗时，保障离线与在线指标高度一致。",
            "多租户检索集群通过冷热数据分层优化查询成本，利用倒排索引、向量量化加速与动态副本调度提升召回精度，满足复杂业务语义分析响应目标。"
        };
        List<FeedCard> cards = new ArrayList<>(12);
        for (int i = 0; i < 12; i++) {
            int seq = i + 1;
            int segmentCount = (i % 4) + 1; // rotates 64 / 128 / 192 / 256 CJK chars
            boolean includeEmoji = (i % 4) == 3;
            StringBuilder body = new StringBuilder(segmentCount * 64 + 16);
            for (int s = 0; s < segmentCount; s++) {
                if (includeEmoji && s > 0) {
                    body.append("🚀✨😀");
                }
                body.append(bodySegments64[(i + s) % bodySegments64.length]);
            }
            FeedCard card = new FeedCard();
            card.id = seq;
            card.author = "author-" + seq;
            card.locale = "zh-CN";
            card.title = titlePrefixes[i % titlePrefixes.length] + cjkOrdinals[i] + "期";
            card.body = body.toString();
            card.score = 80.5 + i * 1.25;
            card.pinned = i % 4 == 0;
            card.tags = List.of("中文", "长文本", "基准");
            cards.add(card);
        }
        page.cards = cards;
        return page;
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

    static EventBatch eventBatch() {
        ProtoCodec<EventDetail> detailCodec = Protovia.codec(EventDetail.class);
        MetricState[] states = {
            MetricState.OK, MetricState.WARN, MetricState.ERROR, MetricState.UNKNOWN
        };
        int[] occurredNanos = {0, 123_000_000, 123_456_000, 123_456_789};
        Duration[] elapsedValues = {
            Duration.ZERO,
            Duration.ofSeconds(12, 345_000_000),
            Duration.ofSeconds(-3, -250_000_000),
            Duration.ofSeconds(45, 123_456_789),
            Duration.ofSeconds(-120, 0),
            Duration.ofSeconds(0, 500_000),
            Duration.ofSeconds(0, -123_456_789),
            Duration.ofSeconds(3600, 100_000_000)
        };

        EventBatch batch = new EventBatch();
        batch.batchId = "evt-20261227-01";
        batch.createdAt = Instant.parse("2026-12-27T08:15:30.123456789Z");
        batch.window = Duration.ofSeconds(312, 345_000_000);

        List<EventRecord> events = new ArrayList<>(elapsedValues.length);
        for (int i = 0; i < elapsedValues.length; i++) {
            EventRecord record = new EventRecord();
            record.seq = i + 1;
            record.source = "svc-" + (i + 1);
            record.occurredAt = Instant.ofEpochSecond(1_798_359_330L + i * 60L, occurredNanos[i & 3]);
            record.elapsed = elapsedValues[i];
            record.payload = switch (i & 3) {
                case 0, 1 -> {
                    EventDetail detail = new EventDetail();
                    detail.code = 200 + i;
                    detail.name = "detail-" + (i + 1);
                    detail.score = 91.25 + i * 1.5;
                    detail.active = (i & 1) == 0;
                    detail.state = states[(i == 5) ? 3 : (i % 3)];
                    yield detailCodec.pack(detail);
                }
                case 2 -> TimestampProtoCodec.INSTANCE.pack(
                    i == 2
                        ? Instant.parse("2026-12-27T09:00:00.250Z")
                        : Instant.parse("2026-12-27T10:30:45Z"));
                default -> DurationProtoCodec.INSTANCE.pack(
                    i == 3
                        ? Duration.ofSeconds(75, 500_000_000)
                        : Duration.ofSeconds(-8, -750_000_000));
            };
            events.add(record);
        }
        batch.events = events;
        return batch;
    }

    static NotificationBatch notificationBatch() {
        NotificationBatch batch = new NotificationBatch();
        batch.batchId = "ntf-20261227-01";
        List<NotificationItem> items = new ArrayList<>(12);
        for (int i = 0; i < 12; i++) {
            NotificationItem item = new NotificationItem();
            item.id = i + 1;
            item.target = "channel-" + (i % 4 + 1);
            item.payload = switch (i % 6) {
                case 0 -> {
                    AlertBody alert = new AlertBody();
                    alert.code = "ALRT-" + (100 + i);
                    alert.summary = "Latency threshold exceeded on node " + (i + 1);
                    alert.severity = 2 + (i / 6);
                    yield alert;
                }
                case 1 -> {
                    WebhookBody webhook = new WebhookBody();
                    webhook.url = "https://example.invalid/hooks/v1/notify/" + (i + 1);
                    webhook.method = "POST";
                    webhook.timeoutMs = 2500 + i * 100;
                    yield webhook;
                }
                case 2 -> "Scheduled maintenance window starts at 02:00 UTC (#" + (i + 1) + ")";
                case 3 -> i == 3 ? 0 : 200 + i;
                case 4 -> i == 4 ? MetricState.WARN : MetricState.UNKNOWN;
                default -> null;
            };
            // Alternate parity across the two 6-item cycles so every variant (including unset) covers both values.
            item.acknowledged = ((i + i / 6) & 1) == 0;
            items.add(item);
        }
        batch.items = items;
        return batch;
    }

    static OrderSnapshot orderSnapshot() {
        RuleBlockB shippingRule = new RuleBlockB();
        shippingRule.fieldB1 = "EXPRESS-GROUND";
        shippingRule.fieldB2 = "SIGNATURE-REQUIRED";
        return new OrderSnapshot(
            42_019,
            "ORD-20261227-0042",
            "CUST-9081",
            "USD",
            7,
            2,
            1,
            249.5,
            19.96,
            15.25,
            254.21,
            2.25f,
            true,
            false,
            MetricState.OK,
            "us-west-2",
            List.of("express", "fragile", "vip"),
            shippingRule);
    }

    /**
     * Reorders the top-level fields of a JSON object into reverse order while keeping all field
     * names, values, and nested structures intact.
     *
     * @param canonicalJson compact JSON object string
     * @return JSON object string with top-level keys reversed
     */
    static String reverseTopLevelJsonFields(String canonicalJson) {
        try {
            JsonNode tree = JSON_MAPPER.readTree(canonicalJson);
            if (!(tree instanceof ObjectNode objectNode)) {
                throw new IllegalArgumentException("Expected top-level JSON object");
            }
            List<Map.Entry<String, JsonNode>> entries = new ArrayList<>(objectNode.properties());
            ObjectNode reversed = JSON_MAPPER.createObjectNode();
            for (int i = entries.size() - 1; i >= 0; i--) {
                Map.Entry<String, JsonNode> entry = entries.get(i);
                reversed.set(entry.getKey(), entry.getValue());
            }
            return JSON_MAPPER.writeValueAsString(reversed);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to reverse top-level JSON fields", e);
        }
    }

    private static CatalogEnvelope buildCatalogEnvelope(int count) {
        CatalogEnvelope envelope = new CatalogEnvelope();
        envelope.tenantCode = "T01";
        envelope.groupId = 1001;
        envelope.lookupKey = "K-2026-0001";
        envelope.stamp = "2026-12-27";
        envelope.channel = "CH01";
        envelope.batchSize = count;
        envelope.tagCode = "TG-A1";
        List<CatalogEntry> entries = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            entries.add(buildCatalogEntry(i));
        }
        envelope.entries = entries;
        return envelope;
    }

    private static CatalogEntry buildCatalogEntry(int i) {
        CatalogEntry entry = new CatalogEntry();
        entry.groupId = 1000 + i;
        entry.labelText = "标签";
        entry.codeA = "AA";
        entry.codeB = "BB";
        entry.codeC = "CC" + (i % 10);
        entry.countA = 1 + (i % 5);
        entry.unitCode = "U0" + (i % 3 + 1);
        entry.amount01 = 232.2 + i;
        entry.amount02 = 211.28999999999996;
        entry.amount03 = 443.48999999999995;
        entry.amount04 = 100.0 + i * 10.0;
        entry.amount05 = 0.0;
        entry.amount06 = -12.5 - i * 0.25;
        entry.amount07 = 1557.42 + i;
        entry.amount08 = 1417.17 + i;
        entry.amount09 = 89.5 + i * 0.5;
        entry.amount10 = 320.0;
        entry.amount11 = 64.25 + i * 0.75;
        entry.amount12 = 1024.8 + i * 1.25;
        entry.modeFlag = i % 2 == 0 ? "M1" : "M2";
        entry.verified = i % 2 == 0;
        entry.tierCode = "TR" + (i % 3 + 1);
        entry.payload = "";
        entry.stamp = "2026-12-27";
        entry.channel = "CH01";
        entry.tagCode = "TG-A" + (i % 4 + 1);
        entry.policyCode = "";
        entry.batchSize = 2;
        entry.recordedAt = "2026-12-27T08:15:30Z";
        entry.stateA = "S1";
        entry.stateB = "S2";
        entry.note0 = "";
        entry.note1 = "N1-" + i;
        entry.note2 = "N2-" + i;
        entry.segments = List.of(
            buildSegmentNode(i, 1),
            buildSegmentNode(i, 2)
        );
        entry.policy = buildPolicyGroup(i);
        return entry;
    }

    private static SegmentNode buildSegmentNode(int entryIndex, int seq) {
        SegmentNode node = new SegmentNode();
        node.nodeCode = "N0" + seq;
        node.codeA = "CA" + seq;
        node.dateA = "2026-12-27";
        node.refNo = "R" + (1000 + entryIndex * 10 + seq);
        node.timeA = seq == 1 ? "08:15" : "11:40";
        node.slotA = "A" + seq;
        node.codeB = "CB" + seq;
        node.dateB = "2026-12-27";
        node.timeB = seq == 1 ? "10:25" : "14:05";
        node.slotB = "B" + seq;
        node.grade = "G1";
        node.tier = "T" + seq;
        node.kind = "K1";
        node.shared = seq == 2;
        node.spanA = 130 + entryIndex;
        node.spanB = 45 + seq * 15;
        node.extra = "";
        node.altCode = "";
        node.altRef = "";
        node.seqNo = seq;
        return node;
    }

    private static PolicyGroup buildPolicyGroup(int i) {
        RuleBlockA blockA = new RuleBlockA();
        blockA.fieldA1 = "VAL-A1-" + i;
        blockA.fieldA2 = "VAL-A2";
        blockA.fieldA3 = "VAL-A3";
        blockA.fieldA4 = "VAL-A4";
        blockA.fieldA5 = "VAL-A5";
        blockA.fieldA6 = "VAL-A6";
        blockA.fieldA7 = "VAL-A7";

        RuleBlockB blockB = new RuleBlockB();
        blockB.fieldB1 = "VAL-B1";
        blockB.fieldB2 = "VAL-B2";

        RuleBlockC blockC = new RuleBlockC();
        blockC.fieldC1 = "VAL-C1";
        blockC.fieldC2 = "VAL-C2";

        RuleBlockD blockD = new RuleBlockD();
        blockD.fieldD1 = "VAL-D1";
        blockD.fieldD2 = "VAL-D2";

        PolicyGroup policy = new PolicyGroup();
        policy.blockA = blockA;
        policy.blockB = blockB;
        policy.blockC = blockC;
        policy.blockD = blockD;
        policy.note = "";
        return policy;
    }
}

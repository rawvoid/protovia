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

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONWriter;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.module.blackbird.BlackbirdModule;
import io.github.rawvoid.protovia.bench.model.synthetic.CatalogEnvelope;
import io.github.rawvoid.protovia.bench.model.synthetic.DocumentPayload;
import io.github.rawvoid.protovia.bench.model.synthetic.EventBatch;
import io.github.rawvoid.protovia.bench.model.synthetic.FeedPage;
import io.github.rawvoid.protovia.bench.model.synthetic.MetricBatch;
import io.github.rawvoid.protovia.bench.model.synthetic.NotificationBatch;
import io.github.rawvoid.protovia.bench.model.synthetic.NumericPayload;
import io.github.rawvoid.protovia.bench.model.synthetic.OrderSnapshot;
import io.github.rawvoid.protovia.json.JsonCodec;
import io.github.rawvoid.protovia.json.JsonOptions;
import io.github.rawvoid.protovia.json.ProtoviaJson;
import org.openjdk.jmh.annotations.*;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * JMH suite comparing UTF-8 {@code byte[]} and {@link String} JSON serialization and
 * deserialization on synthetic realistic fixtures across Protovia, Jackson Databind, Jackson with
 * Blackbird, and Fastjson2.
 *
 * @author Rawvoid
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
@Fork(1)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
public class RealisticJsonBench {

    private CatalogEnvelope nestedCatalogSingle;
    private CatalogEnvelope nestedCatalogBatch20;
    private MetricBatch telemetryBatch10;
    private DocumentPayload sparseDocumentSparse;
    private FeedPage mixedLocaleFeed;
    private FeedPage cjkFeed;
    private NumericPayload numericPayload;
    private EventBatch eventBatch;
    private NotificationBatch notificationBatch;
    private OrderSnapshot orderSnapshot;

    private byte[] nestedCatalogSingleUtf8;
    private byte[] nestedCatalogBatch20Utf8;
    private byte[] nestedCatalogBatch20DefaultUtf8;
    private byte[] nestedCatalogBatch20PrettyUtf8;
    private byte[] nestedCatalogBatch20PreserveNamesUtf8;
    private byte[] telemetryBatch10Utf8;
    private byte[] sparseDocumentSparseUtf8;
    private byte[] sparseDocumentOutOfOrderUtf8;
    private byte[] mixedLocaleFeedUtf8;
    private byte[] cjkFeedUtf8;
    private byte[] numericPayloadUtf8;
    private byte[] eventBatchUtf8;
    private byte[] notificationBatchUtf8;
    private byte[] orderSnapshotUtf8;

    private String nestedCatalogSingleJson;
    private String nestedCatalogBatch20Json;
    private String nestedCatalogBatch20DefaultJson;
    private String nestedCatalogBatch20PrettyJson;
    private String nestedCatalogBatch20PreserveNamesJson;
    private String telemetryBatch10Json;
    private String sparseDocumentSparseJson;
    private String sparseDocumentOutOfOrderJson;
    private String mixedLocaleFeedJson;
    private String cjkFeedJson;
    private String numericPayloadJson;
    private String eventBatchJson;
    private String notificationBatchJson;
    private String orderSnapshotJson;

    private JsonCodec<CatalogEnvelope> catalogCodec;
    private JsonCodec<CatalogEnvelope> catalogDefaultCodec;
    private JsonCodec<CatalogEnvelope> catalogPrettyCodec;
    private JsonCodec<CatalogEnvelope> catalogPreserveNamesCodec;
    private JsonCodec<MetricBatch> metricBatchCodec;
    private JsonCodec<DocumentPayload> documentCodec;
    private JsonCodec<FeedPage> feedPageCodec;
    private JsonCodec<NumericPayload> numericCodec;
    private JsonCodec<EventBatch> eventBatchCodec;
    private JsonCodec<NotificationBatch> notificationBatchCodec;
    private JsonCodec<OrderSnapshot> orderSnapshotCodec;

    private ObjectWriter jacksonCatalogWriter;
    private ObjectReader jacksonCatalogReader;
    private ObjectWriter jacksonMetricBatchWriter;
    private ObjectReader jacksonMetricBatchReader;
    private ObjectWriter jacksonDocumentWriter;
    private ObjectReader jacksonDocumentReader;
    private ObjectWriter jacksonFeedPageWriter;
    private ObjectReader jacksonFeedPageReader;
    private ObjectWriter jacksonOrderSnapshotWriter;
    private ObjectReader jacksonOrderSnapshotReader;

    private ObjectWriter blackbirdCatalogWriter;
    private ObjectReader blackbirdCatalogReader;
    private ObjectWriter blackbirdMetricBatchWriter;
    private ObjectReader blackbirdMetricBatchReader;
    private ObjectWriter blackbirdDocumentWriter;
    private ObjectReader blackbirdDocumentReader;
    private ObjectWriter blackbirdFeedPageWriter;
    private ObjectReader blackbirdFeedPageReader;
    private ObjectWriter blackbirdOrderSnapshotWriter;
    private ObjectReader blackbirdOrderSnapshotReader;

    @Setup
    public void setup() {
        nestedCatalogSingle = RealisticJsonSamples.nestedCatalogSingle();
        nestedCatalogBatch20 = RealisticJsonSamples.nestedCatalogBatch20();
        telemetryBatch10 = RealisticJsonSamples.telemetryBatch10();
        sparseDocumentSparse = RealisticJsonSamples.sparseDocumentSparse();
        mixedLocaleFeed = RealisticJsonSamples.mixedLocaleFeed();
        cjkFeed = RealisticJsonSamples.cjkFeed();
        numericPayload = RealisticJsonSamples.numericPayload();
        eventBatch = RealisticJsonSamples.eventBatch();
        notificationBatch = RealisticJsonSamples.notificationBatch();
        orderSnapshot = RealisticJsonSamples.orderSnapshot();

        JsonOptions includeDefaults = JsonOptions.DEFAULT.withIncludeDefaultValues(true);
        JsonOptions prettyOptions = includeDefaults.withPrettyPrint(true);
        JsonOptions preserveNamesOptions = includeDefaults.withPreserveProtoFieldNames(true);
        JsonOptions eventOptions = JsonOptions.DEFAULT.withTypeRegistry(RealisticJsonSamples.eventTypeRegistry());
        catalogCodec = ProtoviaJson.codec(CatalogEnvelope.class).withOptions(includeDefaults);
        catalogDefaultCodec = ProtoviaJson.codec(CatalogEnvelope.class);
        catalogPrettyCodec = ProtoviaJson.codec(CatalogEnvelope.class).withOptions(prettyOptions);
        catalogPreserveNamesCodec = ProtoviaJson.codec(CatalogEnvelope.class).withOptions(preserveNamesOptions);
        metricBatchCodec = ProtoviaJson.codec(MetricBatch.class).withOptions(includeDefaults);
        documentCodec = ProtoviaJson.codec(DocumentPayload.class);
        feedPageCodec = ProtoviaJson.codec(FeedPage.class).withOptions(includeDefaults);
        numericCodec = ProtoviaJson.codec(NumericPayload.class);
        eventBatchCodec = ProtoviaJson.codec(EventBatch.class).withOptions(eventOptions);
        notificationBatchCodec = ProtoviaJson.codec(NotificationBatch.class);
        orderSnapshotCodec = ProtoviaJson.codec(OrderSnapshot.class).withOptions(includeDefaults);

        nestedCatalogSingleUtf8 = catalogCodec.toBytes(nestedCatalogSingle);
        nestedCatalogBatch20Utf8 = catalogCodec.toBytes(nestedCatalogBatch20);
        nestedCatalogBatch20DefaultUtf8 = catalogDefaultCodec.toBytes(nestedCatalogBatch20);
        nestedCatalogBatch20PrettyUtf8 = catalogPrettyCodec.toBytes(nestedCatalogBatch20);
        nestedCatalogBatch20PreserveNamesUtf8 = catalogPreserveNamesCodec.toBytes(nestedCatalogBatch20);
        telemetryBatch10Utf8 = metricBatchCodec.toBytes(telemetryBatch10);
        sparseDocumentSparseUtf8 = documentCodec.toBytes(sparseDocumentSparse);
        mixedLocaleFeedUtf8 = feedPageCodec.toBytes(mixedLocaleFeed);
        cjkFeedUtf8 = feedPageCodec.toBytes(cjkFeed);
        numericPayloadUtf8 = numericCodec.toBytes(numericPayload);
        eventBatchUtf8 = eventBatchCodec.toBytes(eventBatch);
        notificationBatchUtf8 = notificationBatchCodec.toBytes(notificationBatch);
        orderSnapshotUtf8 = orderSnapshotCodec.toBytes(orderSnapshot);

        nestedCatalogSingleJson = catalogCodec.toJson(nestedCatalogSingle);
        nestedCatalogBatch20Json = catalogCodec.toJson(nestedCatalogBatch20);
        nestedCatalogBatch20DefaultJson = catalogDefaultCodec.toJson(nestedCatalogBatch20);
        nestedCatalogBatch20PrettyJson = catalogPrettyCodec.toJson(nestedCatalogBatch20);
        nestedCatalogBatch20PreserveNamesJson = catalogPreserveNamesCodec.toJson(nestedCatalogBatch20);
        telemetryBatch10Json = metricBatchCodec.toJson(telemetryBatch10);
        sparseDocumentSparseJson = documentCodec.toJson(sparseDocumentSparse);
        sparseDocumentOutOfOrderJson = RealisticJsonSamples.reverseTopLevelJsonFields(sparseDocumentSparseJson);
        sparseDocumentOutOfOrderUtf8 = sparseDocumentOutOfOrderJson.getBytes(StandardCharsets.UTF_8);
        mixedLocaleFeedJson = feedPageCodec.toJson(mixedLocaleFeed);
        cjkFeedJson = feedPageCodec.toJson(cjkFeed);
        numericPayloadJson = numericCodec.toJson(numericPayload);
        eventBatchJson = eventBatchCodec.toJson(eventBatch);
        notificationBatchJson = notificationBatchCodec.toJson(notificationBatch);
        orderSnapshotJson = orderSnapshotCodec.toJson(orderSnapshot);

        ObjectMapper jacksonMapper = new ObjectMapper();
        jacksonCatalogWriter = jacksonMapper.writerFor(CatalogEnvelope.class);
        jacksonCatalogReader = jacksonMapper.readerFor(CatalogEnvelope.class);
        jacksonMetricBatchWriter = jacksonMapper.writerFor(MetricBatch.class);
        jacksonMetricBatchReader = jacksonMapper.readerFor(MetricBatch.class);
        jacksonDocumentWriter = jacksonMapper.writerFor(DocumentPayload.class);
        jacksonDocumentReader = jacksonMapper.readerFor(DocumentPayload.class);
        jacksonFeedPageWriter = jacksonMapper.writerFor(FeedPage.class);
        jacksonFeedPageReader = jacksonMapper.readerFor(FeedPage.class);
        jacksonOrderSnapshotWriter = jacksonMapper.writerFor(OrderSnapshot.class);
        jacksonOrderSnapshotReader = jacksonMapper.readerFor(OrderSnapshot.class);

        ObjectMapper blackbirdMapper = new ObjectMapper().registerModule(new BlackbirdModule());
        blackbirdCatalogWriter = blackbirdMapper.writerFor(CatalogEnvelope.class);
        blackbirdCatalogReader = blackbirdMapper.readerFor(CatalogEnvelope.class);
        blackbirdMetricBatchWriter = blackbirdMapper.writerFor(MetricBatch.class);
        blackbirdMetricBatchReader = blackbirdMapper.readerFor(MetricBatch.class);
        blackbirdDocumentWriter = blackbirdMapper.writerFor(DocumentPayload.class);
        blackbirdDocumentReader = blackbirdMapper.readerFor(DocumentPayload.class);
        blackbirdFeedPageWriter = blackbirdMapper.writerFor(FeedPage.class);
        blackbirdFeedPageReader = blackbirdMapper.readerFor(FeedPage.class);
        blackbirdOrderSnapshotWriter = blackbirdMapper.writerFor(OrderSnapshot.class);
        blackbirdOrderSnapshotReader = blackbirdMapper.readerFor(OrderSnapshot.class);
    }

    // ---- NestedCatalogSingle ----

    @Benchmark
    public byte[] protoviaUtf8SerializeNestedCatalogSingle() {
        return catalogCodec.toBytes(nestedCatalogSingle);
    }

    @Benchmark
    public byte[] jacksonUtf8SerializeNestedCatalogSingle() throws Exception {
        return jacksonCatalogWriter.writeValueAsBytes(nestedCatalogSingle);
    }

    @Benchmark
    public byte[] blackbirdUtf8SerializeNestedCatalogSingle() throws Exception {
        return blackbirdCatalogWriter.writeValueAsBytes(nestedCatalogSingle);
    }

    @Benchmark
    public byte[] fastjson2Utf8SerializeNestedCatalogSingle() {
        return JSON.toJSONBytes(nestedCatalogSingle);
    }

    @Benchmark
    public CatalogEnvelope protoviaUtf8DeserializeNestedCatalogSingle() {
        return catalogCodec.fromBytes(nestedCatalogSingleUtf8);
    }

    @Benchmark
    public CatalogEnvelope jacksonUtf8DeserializeNestedCatalogSingle() throws Exception {
        return jacksonCatalogReader.readValue(nestedCatalogSingleUtf8);
    }

    @Benchmark
    public CatalogEnvelope blackbirdUtf8DeserializeNestedCatalogSingle() throws Exception {
        return blackbirdCatalogReader.readValue(nestedCatalogSingleUtf8);
    }

    @Benchmark
    public CatalogEnvelope fastjson2Utf8DeserializeNestedCatalogSingle() {
        return JSON.parseObject(nestedCatalogSingleUtf8, CatalogEnvelope.class);
    }

    @Benchmark
    public String protoviaStringSerializeNestedCatalogSingle() {
        return catalogCodec.toJson(nestedCatalogSingle);
    }

    @Benchmark
    public String jacksonStringSerializeNestedCatalogSingle() throws Exception {
        return jacksonCatalogWriter.writeValueAsString(nestedCatalogSingle);
    }

    @Benchmark
    public String blackbirdStringSerializeNestedCatalogSingle() throws Exception {
        return blackbirdCatalogWriter.writeValueAsString(nestedCatalogSingle);
    }

    @Benchmark
    public String fastjson2StringSerializeNestedCatalogSingle() {
        return JSON.toJSONString(nestedCatalogSingle);
    }

    @Benchmark
    public CatalogEnvelope protoviaStringDeserializeNestedCatalogSingle() {
        return catalogCodec.fromJson(nestedCatalogSingleJson);
    }

    @Benchmark
    public CatalogEnvelope jacksonStringDeserializeNestedCatalogSingle() throws Exception {
        return jacksonCatalogReader.readValue(nestedCatalogSingleJson);
    }

    @Benchmark
    public CatalogEnvelope blackbirdStringDeserializeNestedCatalogSingle() throws Exception {
        return blackbirdCatalogReader.readValue(nestedCatalogSingleJson);
    }

    @Benchmark
    public CatalogEnvelope fastjson2StringDeserializeNestedCatalogSingle() {
        return JSON.parseObject(nestedCatalogSingleJson, CatalogEnvelope.class);
    }

    // ---- NestedCatalogBatch20 ----

    @Benchmark
    public byte[] protoviaUtf8SerializeNestedCatalogBatch20() {
        return catalogCodec.toBytes(nestedCatalogBatch20);
    }

    @Benchmark
    public byte[] jacksonUtf8SerializeNestedCatalogBatch20() throws Exception {
        return jacksonCatalogWriter.writeValueAsBytes(nestedCatalogBatch20);
    }

    @Benchmark
    public byte[] blackbirdUtf8SerializeNestedCatalogBatch20() throws Exception {
        return blackbirdCatalogWriter.writeValueAsBytes(nestedCatalogBatch20);
    }

    @Benchmark
    public byte[] fastjson2Utf8SerializeNestedCatalogBatch20() {
        return JSON.toJSONBytes(nestedCatalogBatch20);
    }

    @Benchmark
    public CatalogEnvelope protoviaUtf8DeserializeNestedCatalogBatch20() {
        return catalogCodec.fromBytes(nestedCatalogBatch20Utf8);
    }

    @Benchmark
    public CatalogEnvelope jacksonUtf8DeserializeNestedCatalogBatch20() throws Exception {
        return jacksonCatalogReader.readValue(nestedCatalogBatch20Utf8);
    }

    @Benchmark
    public CatalogEnvelope blackbirdUtf8DeserializeNestedCatalogBatch20() throws Exception {
        return blackbirdCatalogReader.readValue(nestedCatalogBatch20Utf8);
    }

    @Benchmark
    public CatalogEnvelope fastjson2Utf8DeserializeNestedCatalogBatch20() {
        return JSON.parseObject(nestedCatalogBatch20Utf8, CatalogEnvelope.class);
    }

    @Benchmark
    public String protoviaStringSerializeNestedCatalogBatch20() {
        return catalogCodec.toJson(nestedCatalogBatch20);
    }

    @Benchmark
    public String jacksonStringSerializeNestedCatalogBatch20() throws Exception {
        return jacksonCatalogWriter.writeValueAsString(nestedCatalogBatch20);
    }

    @Benchmark
    public String blackbirdStringSerializeNestedCatalogBatch20() throws Exception {
        return blackbirdCatalogWriter.writeValueAsString(nestedCatalogBatch20);
    }

    @Benchmark
    public String fastjson2StringSerializeNestedCatalogBatch20() {
        return JSON.toJSONString(nestedCatalogBatch20);
    }

    @Benchmark
    public CatalogEnvelope protoviaStringDeserializeNestedCatalogBatch20() {
        return catalogCodec.fromJson(nestedCatalogBatch20Json);
    }

    @Benchmark
    public CatalogEnvelope jacksonStringDeserializeNestedCatalogBatch20() throws Exception {
        return jacksonCatalogReader.readValue(nestedCatalogBatch20Json);
    }

    @Benchmark
    public CatalogEnvelope blackbirdStringDeserializeNestedCatalogBatch20() throws Exception {
        return blackbirdCatalogReader.readValue(nestedCatalogBatch20Json);
    }

    @Benchmark
    public CatalogEnvelope fastjson2StringDeserializeNestedCatalogBatch20() {
        return JSON.parseObject(nestedCatalogBatch20Json, CatalogEnvelope.class);
    }

    // ---- TelemetryBatch10 ----

    @Benchmark
    public byte[] protoviaUtf8SerializeTelemetryBatch10() {
        return metricBatchCodec.toBytes(telemetryBatch10);
    }

    @Benchmark
    public byte[] jacksonUtf8SerializeTelemetryBatch10() throws Exception {
        return jacksonMetricBatchWriter.writeValueAsBytes(telemetryBatch10);
    }

    @Benchmark
    public byte[] blackbirdUtf8SerializeTelemetryBatch10() throws Exception {
        return blackbirdMetricBatchWriter.writeValueAsBytes(telemetryBatch10);
    }

    @Benchmark
    public byte[] fastjson2Utf8SerializeTelemetryBatch10() {
        return JSON.toJSONBytes(telemetryBatch10);
    }

    @Benchmark
    public MetricBatch protoviaUtf8DeserializeTelemetryBatch10() {
        return metricBatchCodec.fromBytes(telemetryBatch10Utf8);
    }

    @Benchmark
    public MetricBatch jacksonUtf8DeserializeTelemetryBatch10() throws Exception {
        return jacksonMetricBatchReader.readValue(telemetryBatch10Utf8);
    }

    @Benchmark
    public MetricBatch blackbirdUtf8DeserializeTelemetryBatch10() throws Exception {
        return blackbirdMetricBatchReader.readValue(telemetryBatch10Utf8);
    }

    @Benchmark
    public MetricBatch fastjson2Utf8DeserializeTelemetryBatch10() {
        return JSON.parseObject(telemetryBatch10Utf8, MetricBatch.class);
    }

    @Benchmark
    public String protoviaStringSerializeTelemetryBatch10() {
        return metricBatchCodec.toJson(telemetryBatch10);
    }

    @Benchmark
    public String jacksonStringSerializeTelemetryBatch10() throws Exception {
        return jacksonMetricBatchWriter.writeValueAsString(telemetryBatch10);
    }

    @Benchmark
    public String blackbirdStringSerializeTelemetryBatch10() throws Exception {
        return blackbirdMetricBatchWriter.writeValueAsString(telemetryBatch10);
    }

    @Benchmark
    public String fastjson2StringSerializeTelemetryBatch10() {
        return JSON.toJSONString(telemetryBatch10);
    }

    @Benchmark
    public MetricBatch protoviaStringDeserializeTelemetryBatch10() {
        return metricBatchCodec.fromJson(telemetryBatch10Json);
    }

    @Benchmark
    public MetricBatch jacksonStringDeserializeTelemetryBatch10() throws Exception {
        return jacksonMetricBatchReader.readValue(telemetryBatch10Json);
    }

    @Benchmark
    public MetricBatch blackbirdStringDeserializeTelemetryBatch10() throws Exception {
        return blackbirdMetricBatchReader.readValue(telemetryBatch10Json);
    }

    @Benchmark
    public MetricBatch fastjson2StringDeserializeTelemetryBatch10() {
        return JSON.parseObject(telemetryBatch10Json, MetricBatch.class);
    }

    // ---- SparseDocumentSparse ----

    @Benchmark
    public byte[] protoviaUtf8SerializeSparseDocumentSparse() {
        return documentCodec.toBytes(sparseDocumentSparse);
    }

    @Benchmark
    public byte[] jacksonUtf8SerializeSparseDocumentSparse() throws Exception {
        return jacksonDocumentWriter.writeValueAsBytes(sparseDocumentSparse);
    }

    @Benchmark
    public byte[] blackbirdUtf8SerializeSparseDocumentSparse() throws Exception {
        return blackbirdDocumentWriter.writeValueAsBytes(sparseDocumentSparse);
    }

    @Benchmark
    public byte[] fastjson2Utf8SerializeSparseDocumentSparse() {
        return JSON.toJSONBytes(sparseDocumentSparse, JSONWriter.Feature.NotWriteDefaultValue);
    }

    @Benchmark
    public DocumentPayload protoviaUtf8DeserializeSparseDocumentSparse() {
        return documentCodec.fromBytes(sparseDocumentSparseUtf8);
    }

    @Benchmark
    public DocumentPayload jacksonUtf8DeserializeSparseDocumentSparse() throws Exception {
        return jacksonDocumentReader.readValue(sparseDocumentSparseUtf8);
    }

    @Benchmark
    public DocumentPayload blackbirdUtf8DeserializeSparseDocumentSparse() throws Exception {
        return blackbirdDocumentReader.readValue(sparseDocumentSparseUtf8);
    }

    @Benchmark
    public DocumentPayload fastjson2Utf8DeserializeSparseDocumentSparse() {
        return JSON.parseObject(sparseDocumentSparseUtf8, DocumentPayload.class);
    }

    @Benchmark
    public String protoviaStringSerializeSparseDocumentSparse() {
        return documentCodec.toJson(sparseDocumentSparse);
    }

    @Benchmark
    public String jacksonStringSerializeSparseDocumentSparse() throws Exception {
        return jacksonDocumentWriter.writeValueAsString(sparseDocumentSparse);
    }

    @Benchmark
    public String blackbirdStringSerializeSparseDocumentSparse() throws Exception {
        return blackbirdDocumentWriter.writeValueAsString(sparseDocumentSparse);
    }

    @Benchmark
    public String fastjson2StringSerializeSparseDocumentSparse() {
        return JSON.toJSONString(sparseDocumentSparse, JSONWriter.Feature.NotWriteDefaultValue);
    }

    @Benchmark
    public DocumentPayload protoviaStringDeserializeSparseDocumentSparse() {
        return documentCodec.fromJson(sparseDocumentSparseJson);
    }

    @Benchmark
    public DocumentPayload jacksonStringDeserializeSparseDocumentSparse() throws Exception {
        return jacksonDocumentReader.readValue(sparseDocumentSparseJson);
    }

    @Benchmark
    public DocumentPayload blackbirdStringDeserializeSparseDocumentSparse() throws Exception {
        return blackbirdDocumentReader.readValue(sparseDocumentSparseJson);
    }

    @Benchmark
    public DocumentPayload fastjson2StringDeserializeSparseDocumentSparse() {
        return JSON.parseObject(sparseDocumentSparseJson, DocumentPayload.class);
    }

    // ---- MixedLocaleFeed ----

    @Benchmark
    public byte[] protoviaUtf8SerializeMixedLocaleFeed() {
        return feedPageCodec.toBytes(mixedLocaleFeed);
    }

    @Benchmark
    public byte[] jacksonUtf8SerializeMixedLocaleFeed() throws Exception {
        return jacksonFeedPageWriter.writeValueAsBytes(mixedLocaleFeed);
    }

    @Benchmark
    public byte[] blackbirdUtf8SerializeMixedLocaleFeed() throws Exception {
        return blackbirdFeedPageWriter.writeValueAsBytes(mixedLocaleFeed);
    }

    @Benchmark
    public byte[] fastjson2Utf8SerializeMixedLocaleFeed() {
        return JSON.toJSONBytes(mixedLocaleFeed);
    }

    @Benchmark
    public FeedPage protoviaUtf8DeserializeMixedLocaleFeed() {
        return feedPageCodec.fromBytes(mixedLocaleFeedUtf8);
    }

    @Benchmark
    public FeedPage jacksonUtf8DeserializeMixedLocaleFeed() throws Exception {
        return jacksonFeedPageReader.readValue(mixedLocaleFeedUtf8);
    }

    @Benchmark
    public FeedPage blackbirdUtf8DeserializeMixedLocaleFeed() throws Exception {
        return blackbirdFeedPageReader.readValue(mixedLocaleFeedUtf8);
    }

    @Benchmark
    public FeedPage fastjson2Utf8DeserializeMixedLocaleFeed() {
        return JSON.parseObject(mixedLocaleFeedUtf8, FeedPage.class);
    }

    @Benchmark
    public String protoviaStringSerializeMixedLocaleFeed() {
        return feedPageCodec.toJson(mixedLocaleFeed);
    }

    @Benchmark
    public String jacksonStringSerializeMixedLocaleFeed() throws Exception {
        return jacksonFeedPageWriter.writeValueAsString(mixedLocaleFeed);
    }

    @Benchmark
    public String blackbirdStringSerializeMixedLocaleFeed() throws Exception {
        return blackbirdFeedPageWriter.writeValueAsString(mixedLocaleFeed);
    }

    @Benchmark
    public String fastjson2StringSerializeMixedLocaleFeed() {
        return JSON.toJSONString(mixedLocaleFeed);
    }

    @Benchmark
    public FeedPage protoviaStringDeserializeMixedLocaleFeed() {
        return feedPageCodec.fromJson(mixedLocaleFeedJson);
    }

    @Benchmark
    public FeedPage jacksonStringDeserializeMixedLocaleFeed() throws Exception {
        return jacksonFeedPageReader.readValue(mixedLocaleFeedJson);
    }

    @Benchmark
    public FeedPage blackbirdStringDeserializeMixedLocaleFeed() throws Exception {
        return blackbirdFeedPageReader.readValue(mixedLocaleFeedJson);
    }

    @Benchmark
    public FeedPage fastjson2StringDeserializeMixedLocaleFeed() {
        return JSON.parseObject(mixedLocaleFeedJson, FeedPage.class);
    }

    // ---- NumericPayload (Protovia Proto3 JSON: quoted 64-bit, Base64 bytes, primitive lists) ----

    @Benchmark
    public byte[] protoviaUtf8SerializeNumericPayload() {
        return numericCodec.toBytes(numericPayload);
    }

    @Benchmark
    public NumericPayload protoviaUtf8DeserializeNumericPayload() {
        return numericCodec.fromBytes(numericPayloadUtf8);
    }

    @Benchmark
    public String protoviaStringSerializeNumericPayload() {
        return numericCodec.toJson(numericPayload);
    }

    @Benchmark
    public NumericPayload protoviaStringDeserializeNumericPayload() {
        return numericCodec.fromJson(numericPayloadJson);
    }

    // ---- SparseDocumentOutOfOrder (guardrail for skip-omitted on reversed keys) ----

    @Benchmark
    public DocumentPayload protoviaUtf8DeserializeSparseDocumentOutOfOrder() {
        return documentCodec.fromBytes(sparseDocumentOutOfOrderUtf8);
    }

    @Benchmark
    public DocumentPayload protoviaStringDeserializeSparseDocumentOutOfOrder() {
        return documentCodec.fromJson(sparseDocumentOutOfOrderJson);
    }

    // ---- NestedCatalogBatch20Default (JsonOptions.DEFAULT: omit default values) ----

    @Benchmark
    public byte[] protoviaUtf8SerializeNestedCatalogBatch20Default() {
        return catalogDefaultCodec.toBytes(nestedCatalogBatch20);
    }

    @Benchmark
    public CatalogEnvelope protoviaUtf8DeserializeNestedCatalogBatch20Default() {
        return catalogDefaultCodec.fromBytes(nestedCatalogBatch20DefaultUtf8);
    }

    @Benchmark
    public String protoviaStringSerializeNestedCatalogBatch20Default() {
        return catalogDefaultCodec.toJson(nestedCatalogBatch20);
    }

    @Benchmark
    public CatalogEnvelope protoviaStringDeserializeNestedCatalogBatch20Default() {
        return catalogDefaultCodec.fromJson(nestedCatalogBatch20DefaultJson);
    }

    // ---- NestedCatalogBatch20Pretty (prettyPrint guardrail) ----

    @Benchmark
    public byte[] protoviaUtf8SerializeNestedCatalogBatch20Pretty() {
        return catalogPrettyCodec.toBytes(nestedCatalogBatch20);
    }

    @Benchmark
    public CatalogEnvelope protoviaUtf8DeserializeNestedCatalogBatch20Pretty() {
        return catalogPrettyCodec.fromBytes(nestedCatalogBatch20PrettyUtf8);
    }

    @Benchmark
    public String protoviaStringSerializeNestedCatalogBatch20Pretty() {
        return catalogPrettyCodec.toJson(nestedCatalogBatch20);
    }

    @Benchmark
    public CatalogEnvelope protoviaStringDeserializeNestedCatalogBatch20Pretty() {
        return catalogPrettyCodec.fromJson(nestedCatalogBatch20PrettyJson);
    }

    // ---- NestedCatalogBatch20PreserveProtoNames (preserveProtoFieldNames guardrail) ----

    @Benchmark
    public byte[] protoviaUtf8SerializeNestedCatalogBatch20PreserveProtoNames() {
        return catalogPreserveNamesCodec.toBytes(nestedCatalogBatch20);
    }

    @Benchmark
    public CatalogEnvelope protoviaUtf8DeserializeNestedCatalogBatch20PreserveProtoNames() {
        return catalogPreserveNamesCodec.fromBytes(nestedCatalogBatch20PreserveNamesUtf8);
    }

    @Benchmark
    public String protoviaStringSerializeNestedCatalogBatch20PreserveProtoNames() {
        return catalogPreserveNamesCodec.toJson(nestedCatalogBatch20);
    }

    @Benchmark
    public CatalogEnvelope protoviaStringDeserializeNestedCatalogBatch20PreserveProtoNames() {
        return catalogPreserveNamesCodec.fromJson(nestedCatalogBatch20PreserveNamesJson);
    }

    // ---- EventBatch (Protovia WKT: Timestamp, Duration, Any with regular + special WKTs) ----

    @Benchmark
    public byte[] protoviaUtf8SerializeEventBatch() {
        return eventBatchCodec.toBytes(eventBatch);
    }

    @Benchmark
    public EventBatch protoviaUtf8DeserializeEventBatch() {
        return eventBatchCodec.fromBytes(eventBatchUtf8);
    }

    @Benchmark
    public String protoviaStringSerializeEventBatch() {
        return eventBatchCodec.toJson(eventBatch);
    }

    @Benchmark
    public EventBatch protoviaStringDeserializeEventBatch() {
        return eventBatchCodec.fromJson(eventBatchJson);
    }

    // ---- NotificationBatch (Protovia @ProtoOneof: message, string, scalar, enum, unset) ----

    @Benchmark
    public byte[] protoviaUtf8SerializeNotificationBatch() {
        return notificationBatchCodec.toBytes(notificationBatch);
    }

    @Benchmark
    public NotificationBatch protoviaUtf8DeserializeNotificationBatch() {
        return notificationBatchCodec.fromBytes(notificationBatchUtf8);
    }

    @Benchmark
    public String protoviaStringSerializeNotificationBatch() {
        return notificationBatchCodec.toJson(notificationBatch);
    }

    @Benchmark
    public NotificationBatch protoviaStringDeserializeNotificationBatch() {
        return notificationBatchCodec.fromJson(notificationBatchJson);
    }

    // ---- CjkFeed (Protovia guardrail: long pure CJK + fullwidth punctuation + Emoji surrogates) ----

    @Benchmark
    public byte[] protoviaUtf8SerializeCjkFeed() {
        return feedPageCodec.toBytes(cjkFeed);
    }

    @Benchmark
    public FeedPage protoviaUtf8DeserializeCjkFeed() {
        return feedPageCodec.fromBytes(cjkFeedUtf8);
    }

    @Benchmark
    public String protoviaStringSerializeCjkFeed() {
        return feedPageCodec.toJson(cjkFeed);
    }

    @Benchmark
    public FeedPage protoviaStringDeserializeCjkFeed() {
        return feedPageCodec.fromJson(cjkFeedJson);
    }

    // ---- OrderSnapshot (18-field Java 21 record across all 4 engines) ----

    @Benchmark
    public byte[] protoviaUtf8SerializeOrderSnapshot() {
        return orderSnapshotCodec.toBytes(orderSnapshot);
    }

    @Benchmark
    public byte[] jacksonUtf8SerializeOrderSnapshot() throws Exception {
        return jacksonOrderSnapshotWriter.writeValueAsBytes(orderSnapshot);
    }

    @Benchmark
    public byte[] blackbirdUtf8SerializeOrderSnapshot() throws Exception {
        return blackbirdOrderSnapshotWriter.writeValueAsBytes(orderSnapshot);
    }

    @Benchmark
    public byte[] fastjson2Utf8SerializeOrderSnapshot() {
        return JSON.toJSONBytes(orderSnapshot);
    }

    @Benchmark
    public OrderSnapshot protoviaUtf8DeserializeOrderSnapshot() {
        return orderSnapshotCodec.fromBytes(orderSnapshotUtf8);
    }

    @Benchmark
    public OrderSnapshot jacksonUtf8DeserializeOrderSnapshot() throws Exception {
        return jacksonOrderSnapshotReader.readValue(orderSnapshotUtf8);
    }

    @Benchmark
    public OrderSnapshot blackbirdUtf8DeserializeOrderSnapshot() throws Exception {
        return blackbirdOrderSnapshotReader.readValue(orderSnapshotUtf8);
    }

    @Benchmark
    public OrderSnapshot fastjson2Utf8DeserializeOrderSnapshot() {
        return JSON.parseObject(orderSnapshotUtf8, OrderSnapshot.class);
    }

    @Benchmark
    public String protoviaStringSerializeOrderSnapshot() {
        return orderSnapshotCodec.toJson(orderSnapshot);
    }

    @Benchmark
    public String jacksonStringSerializeOrderSnapshot() throws Exception {
        return jacksonOrderSnapshotWriter.writeValueAsString(orderSnapshot);
    }

    @Benchmark
    public String blackbirdStringSerializeOrderSnapshot() throws Exception {
        return blackbirdOrderSnapshotWriter.writeValueAsString(orderSnapshot);
    }

    @Benchmark
    public String fastjson2StringSerializeOrderSnapshot() {
        return JSON.toJSONString(orderSnapshot);
    }

    @Benchmark
    public OrderSnapshot protoviaStringDeserializeOrderSnapshot() {
        return orderSnapshotCodec.fromJson(orderSnapshotJson);
    }

    @Benchmark
    public OrderSnapshot jacksonStringDeserializeOrderSnapshot() throws Exception {
        return jacksonOrderSnapshotReader.readValue(orderSnapshotJson);
    }

    @Benchmark
    public OrderSnapshot blackbirdStringDeserializeOrderSnapshot() throws Exception {
        return blackbirdOrderSnapshotReader.readValue(orderSnapshotJson);
    }

    @Benchmark
    public OrderSnapshot fastjson2StringDeserializeOrderSnapshot() {
        return JSON.parseObject(orderSnapshotJson, OrderSnapshot.class);
    }
}

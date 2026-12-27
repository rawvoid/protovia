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
import io.github.rawvoid.protovia.bench.model.synthetic.FeedPage;
import io.github.rawvoid.protovia.bench.model.synthetic.MetricBatch;
import io.github.rawvoid.protovia.json.JsonCodec;
import io.github.rawvoid.protovia.json.JsonOptions;
import io.github.rawvoid.protovia.json.ProtoviaJson;
import org.openjdk.jmh.annotations.*;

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

    private byte[] nestedCatalogSingleUtf8;
    private byte[] nestedCatalogBatch20Utf8;
    private byte[] telemetryBatch10Utf8;
    private byte[] sparseDocumentSparseUtf8;
    private byte[] mixedLocaleFeedUtf8;

    private String nestedCatalogSingleJson;
    private String nestedCatalogBatch20Json;
    private String telemetryBatch10Json;
    private String sparseDocumentSparseJson;
    private String mixedLocaleFeedJson;

    private JsonCodec<CatalogEnvelope> catalogCodec;
    private JsonCodec<MetricBatch> metricBatchCodec;
    private JsonCodec<DocumentPayload> documentCodec;
    private JsonCodec<FeedPage> feedPageCodec;

    private ObjectWriter jacksonCatalogWriter;
    private ObjectReader jacksonCatalogReader;
    private ObjectWriter jacksonMetricBatchWriter;
    private ObjectReader jacksonMetricBatchReader;
    private ObjectWriter jacksonDocumentWriter;
    private ObjectReader jacksonDocumentReader;
    private ObjectWriter jacksonFeedPageWriter;
    private ObjectReader jacksonFeedPageReader;

    private ObjectWriter blackbirdCatalogWriter;
    private ObjectReader blackbirdCatalogReader;
    private ObjectWriter blackbirdMetricBatchWriter;
    private ObjectReader blackbirdMetricBatchReader;
    private ObjectWriter blackbirdDocumentWriter;
    private ObjectReader blackbirdDocumentReader;
    private ObjectWriter blackbirdFeedPageWriter;
    private ObjectReader blackbirdFeedPageReader;

    @Setup
    public void setup() {
        nestedCatalogSingle = RealisticJsonSamples.nestedCatalogSingle();
        nestedCatalogBatch20 = RealisticJsonSamples.nestedCatalogBatch20();
        telemetryBatch10 = RealisticJsonSamples.telemetryBatch10();
        sparseDocumentSparse = RealisticJsonSamples.sparseDocumentSparse();
        mixedLocaleFeed = RealisticJsonSamples.mixedLocaleFeed();

        JsonOptions includeDefaults = JsonOptions.DEFAULT.withIncludingDefaultValues(true);
        catalogCodec = ProtoviaJson.codec(CatalogEnvelope.class).withOptions(includeDefaults);
        metricBatchCodec = ProtoviaJson.codec(MetricBatch.class).withOptions(includeDefaults);
        documentCodec = ProtoviaJson.codec(DocumentPayload.class);
        feedPageCodec = ProtoviaJson.codec(FeedPage.class).withOptions(includeDefaults);

        nestedCatalogSingleUtf8 = catalogCodec.toUtf8Bytes(nestedCatalogSingle);
        nestedCatalogBatch20Utf8 = catalogCodec.toUtf8Bytes(nestedCatalogBatch20);
        telemetryBatch10Utf8 = metricBatchCodec.toUtf8Bytes(telemetryBatch10);
        sparseDocumentSparseUtf8 = documentCodec.toUtf8Bytes(sparseDocumentSparse);
        mixedLocaleFeedUtf8 = feedPageCodec.toUtf8Bytes(mixedLocaleFeed);

        nestedCatalogSingleJson = catalogCodec.toJson(nestedCatalogSingle);
        nestedCatalogBatch20Json = catalogCodec.toJson(nestedCatalogBatch20);
        telemetryBatch10Json = metricBatchCodec.toJson(telemetryBatch10);
        sparseDocumentSparseJson = documentCodec.toJson(sparseDocumentSparse);
        mixedLocaleFeedJson = feedPageCodec.toJson(mixedLocaleFeed);

        ObjectMapper jacksonMapper = new ObjectMapper();
        jacksonCatalogWriter = jacksonMapper.writerFor(CatalogEnvelope.class);
        jacksonCatalogReader = jacksonMapper.readerFor(CatalogEnvelope.class);
        jacksonMetricBatchWriter = jacksonMapper.writerFor(MetricBatch.class);
        jacksonMetricBatchReader = jacksonMapper.readerFor(MetricBatch.class);
        jacksonDocumentWriter = jacksonMapper.writerFor(DocumentPayload.class);
        jacksonDocumentReader = jacksonMapper.readerFor(DocumentPayload.class);
        jacksonFeedPageWriter = jacksonMapper.writerFor(FeedPage.class);
        jacksonFeedPageReader = jacksonMapper.readerFor(FeedPage.class);

        ObjectMapper blackbirdMapper = new ObjectMapper().registerModule(new BlackbirdModule());
        blackbirdCatalogWriter = blackbirdMapper.writerFor(CatalogEnvelope.class);
        blackbirdCatalogReader = blackbirdMapper.readerFor(CatalogEnvelope.class);
        blackbirdMetricBatchWriter = blackbirdMapper.writerFor(MetricBatch.class);
        blackbirdMetricBatchReader = blackbirdMapper.readerFor(MetricBatch.class);
        blackbirdDocumentWriter = blackbirdMapper.writerFor(DocumentPayload.class);
        blackbirdDocumentReader = blackbirdMapper.readerFor(DocumentPayload.class);
        blackbirdFeedPageWriter = blackbirdMapper.writerFor(FeedPage.class);
        blackbirdFeedPageReader = blackbirdMapper.readerFor(FeedPage.class);
    }

    // ---- NestedCatalogSingle ----

    @Benchmark
    public byte[] protoviaUtf8SerializeNestedCatalogSingle() {
        return catalogCodec.toUtf8Bytes(nestedCatalogSingle);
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
        return catalogCodec.fromUtf8Bytes(nestedCatalogSingleUtf8);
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
        return catalogCodec.toUtf8Bytes(nestedCatalogBatch20);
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
        return catalogCodec.fromUtf8Bytes(nestedCatalogBatch20Utf8);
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
        return metricBatchCodec.toUtf8Bytes(telemetryBatch10);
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
        return metricBatchCodec.fromUtf8Bytes(telemetryBatch10Utf8);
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
        return documentCodec.toUtf8Bytes(sparseDocumentSparse);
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
        return documentCodec.fromUtf8Bytes(sparseDocumentSparseUtf8);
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
        return feedPageCodec.toUtf8Bytes(mixedLocaleFeed);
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
        return feedPageCodec.fromUtf8Bytes(mixedLocaleFeedUtf8);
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
}

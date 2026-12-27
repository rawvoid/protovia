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

import io.github.rawvoid.protovia.Protovia;
import io.github.rawvoid.protovia.bench.model.synthetic.CatalogEnvelope;
import io.github.rawvoid.protovia.bench.model.synthetic.DocumentPayload;
import io.github.rawvoid.protovia.bench.model.synthetic.FeedPage;
import io.github.rawvoid.protovia.bench.model.synthetic.MetricBatch;
import io.github.rawvoid.protovia.bench.model.synthetic.NumericPayload;
import io.github.rawvoid.protovia.codec.ProtoCodec;
import org.openjdk.jmh.annotations.*;

import java.util.concurrent.TimeUnit;

/**
 * JMH suite comparing cached Protovia {@link ProtoCodec} wire serialization and deserialization
 * against official generated {@code protobuf-java} messages on synthetic realistic workloads.
 *
 * @author Rawvoid
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
@Fork(1)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
public class RealisticWireBench {

    private ProtoCodec<CatalogEnvelope> catalogCodec;
    private ProtoCodec<MetricBatch> metricBatchCodec;
    private ProtoCodec<DocumentPayload> documentCodec;
    private ProtoCodec<FeedPage> feedPageCodec;
    private ProtoCodec<NumericPayload> numericCodec;

    private CatalogEnvelope nestedCatalogSingle;
    private CatalogEnvelope nestedCatalogBatch20;
    private MetricBatch telemetryBatch10;
    private DocumentPayload sparseDocumentSparse;
    private FeedPage mixedLocaleFeed;
    private NumericPayload numericPayload;

    private io.github.rawvoid.protovia.bench.official.synthetic.CatalogEnvelope officialNestedCatalogSingle;
    private io.github.rawvoid.protovia.bench.official.synthetic.CatalogEnvelope officialNestedCatalogBatch20;
    private io.github.rawvoid.protovia.bench.official.synthetic.MetricBatch officialTelemetryBatch10;
    private io.github.rawvoid.protovia.bench.official.synthetic.DocumentPayload officialSparseDocumentSparse;
    private io.github.rawvoid.protovia.bench.official.synthetic.FeedPage officialMixedLocaleFeed;
    private io.github.rawvoid.protovia.bench.official.synthetic.NumericPayload officialNumericPayload;

    private byte[] nestedCatalogSingleBytes;
    private byte[] nestedCatalogBatch20Bytes;
    private byte[] telemetryBatch10Bytes;
    private byte[] sparseDocumentBytes;
    private byte[] sparseDocumentOutOfOrderBytes;
    private byte[] mixedLocaleFeedBytes;
    private byte[] numericPayloadBytes;

    @Setup
    public void setup() {
        catalogCodec = Protovia.codec(CatalogEnvelope.class);
        metricBatchCodec = Protovia.codec(MetricBatch.class);
        documentCodec = Protovia.codec(DocumentPayload.class);
        feedPageCodec = Protovia.codec(FeedPage.class);
        numericCodec = Protovia.codec(NumericPayload.class);

        nestedCatalogSingle = RealisticJsonSamples.nestedCatalogSingle();
        nestedCatalogBatch20 = RealisticJsonSamples.nestedCatalogBatch20();
        telemetryBatch10 = RealisticJsonSamples.telemetryBatch10();
        sparseDocumentSparse = RealisticJsonSamples.sparseDocumentSparse();
        mixedLocaleFeed = RealisticJsonSamples.mixedLocaleFeed();
        numericPayload = RealisticWireSamples.numericPayload();

        officialNestedCatalogSingle = RealisticWireSamples.officialNestedCatalogSingle();
        officialNestedCatalogBatch20 = RealisticWireSamples.officialNestedCatalogBatch20();
        officialTelemetryBatch10 = RealisticWireSamples.officialTelemetryBatch10();
        officialSparseDocumentSparse = RealisticWireSamples.officialSparseDocumentSparse();
        officialMixedLocaleFeed = RealisticWireSamples.officialMixedLocaleFeed();
        officialNumericPayload = RealisticWireSamples.officialNumericPayload();

        nestedCatalogSingleBytes = officialNestedCatalogSingle.toByteArray();
        nestedCatalogBatch20Bytes = officialNestedCatalogBatch20.toByteArray();
        telemetryBatch10Bytes = officialTelemetryBatch10.toByteArray();
        sparseDocumentBytes = officialSparseDocumentSparse.toByteArray();
        sparseDocumentOutOfOrderBytes = RealisticWireSamples.reverseTopLevelFields(sparseDocumentBytes);
        mixedLocaleFeedBytes = officialMixedLocaleFeed.toByteArray();
        numericPayloadBytes = officialNumericPayload.toByteArray();
    }

    // ---- NestedCatalogSingle ----

    @Benchmark
    public byte[] protoviaSerializeNestedCatalogSingle() {
        return catalogCodec.toBytes(nestedCatalogSingle);
    }

    @Benchmark
    public byte[] officialSerializeNestedCatalogSingle() {
        return officialNestedCatalogSingle.toByteArray();
    }

    @Benchmark
    public CatalogEnvelope protoviaDeserializeNestedCatalogSingle() {
        return catalogCodec.fromBytes(nestedCatalogSingleBytes);
    }

    @Benchmark
    public io.github.rawvoid.protovia.bench.official.synthetic.CatalogEnvelope officialDeserializeNestedCatalogSingle()
        throws Exception {
        return io.github.rawvoid.protovia.bench.official.synthetic.CatalogEnvelope.parseFrom(nestedCatalogSingleBytes);
    }

    // ---- NestedCatalogBatch20 ----

    @Benchmark
    public byte[] protoviaSerializeNestedCatalogBatch20() {
        return catalogCodec.toBytes(nestedCatalogBatch20);
    }

    @Benchmark
    public byte[] officialSerializeNestedCatalogBatch20() {
        return officialNestedCatalogBatch20.toByteArray();
    }

    @Benchmark
    public CatalogEnvelope protoviaDeserializeNestedCatalogBatch20() {
        return catalogCodec.fromBytes(nestedCatalogBatch20Bytes);
    }

    @Benchmark
    public io.github.rawvoid.protovia.bench.official.synthetic.CatalogEnvelope officialDeserializeNestedCatalogBatch20()
        throws Exception {
        return io.github.rawvoid.protovia.bench.official.synthetic.CatalogEnvelope.parseFrom(nestedCatalogBatch20Bytes);
    }

    // ---- TelemetryBatch10 ----

    @Benchmark
    public byte[] protoviaSerializeTelemetryBatch10() {
        return metricBatchCodec.toBytes(telemetryBatch10);
    }

    @Benchmark
    public byte[] officialSerializeTelemetryBatch10() {
        return officialTelemetryBatch10.toByteArray();
    }

    @Benchmark
    public MetricBatch protoviaDeserializeTelemetryBatch10() {
        return metricBatchCodec.fromBytes(telemetryBatch10Bytes);
    }

    @Benchmark
    public io.github.rawvoid.protovia.bench.official.synthetic.MetricBatch officialDeserializeTelemetryBatch10()
        throws Exception {
        return io.github.rawvoid.protovia.bench.official.synthetic.MetricBatch.parseFrom(telemetryBatch10Bytes);
    }

    // ---- SparseDocumentSparse ----

    @Benchmark
    public byte[] protoviaSerializeSparseDocumentSparse() {
        return documentCodec.toBytes(sparseDocumentSparse);
    }

    @Benchmark
    public byte[] officialSerializeSparseDocumentSparse() {
        return officialSparseDocumentSparse.toByteArray();
    }

    @Benchmark
    public DocumentPayload protoviaDeserializeSparseDocumentSparse() {
        return documentCodec.fromBytes(sparseDocumentBytes);
    }

    @Benchmark
    public io.github.rawvoid.protovia.bench.official.synthetic.DocumentPayload officialDeserializeSparseDocumentSparse()
        throws Exception {
        return io.github.rawvoid.protovia.bench.official.synthetic.DocumentPayload.parseFrom(sparseDocumentBytes);
    }

    @Benchmark
    public DocumentPayload protoviaDeserializeSparseDocumentOutOfOrder() {
        return documentCodec.fromBytes(sparseDocumentOutOfOrderBytes);
    }

    @Benchmark
    public io.github.rawvoid.protovia.bench.official.synthetic.DocumentPayload
        officialDeserializeSparseDocumentOutOfOrder() throws Exception {
        return io.github.rawvoid.protovia.bench.official.synthetic.DocumentPayload.parseFrom(
            sparseDocumentOutOfOrderBytes);
    }

    // ---- MixedLocaleFeed ----

    @Benchmark
    public byte[] protoviaSerializeMixedLocaleFeed() {
        return feedPageCodec.toBytes(mixedLocaleFeed);
    }

    @Benchmark
    public byte[] officialSerializeMixedLocaleFeed() {
        return officialMixedLocaleFeed.toByteArray();
    }

    @Benchmark
    public FeedPage protoviaDeserializeMixedLocaleFeed() {
        return feedPageCodec.fromBytes(mixedLocaleFeedBytes);
    }

    @Benchmark
    public io.github.rawvoid.protovia.bench.official.synthetic.FeedPage officialDeserializeMixedLocaleFeed()
        throws Exception {
        return io.github.rawvoid.protovia.bench.official.synthetic.FeedPage.parseFrom(mixedLocaleFeedBytes);
    }

    // ---- NumericPayload ----

    @Benchmark
    public byte[] protoviaSerializeNumericPayload() {
        return numericCodec.toBytes(numericPayload);
    }

    @Benchmark
    public byte[] officialSerializeNumericPayload() {
        return officialNumericPayload.toByteArray();
    }

    @Benchmark
    public NumericPayload protoviaDeserializeNumericPayload() {
        return numericCodec.fromBytes(numericPayloadBytes);
    }

    @Benchmark
    public io.github.rawvoid.protovia.bench.official.synthetic.NumericPayload officialDeserializeNumericPayload()
        throws Exception {
        return io.github.rawvoid.protovia.bench.official.synthetic.NumericPayload.parseFrom(numericPayloadBytes);
    }
}

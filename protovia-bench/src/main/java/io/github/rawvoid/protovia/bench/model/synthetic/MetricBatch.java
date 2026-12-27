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

package io.github.rawvoid.protovia.bench.model.synthetic;

import io.github.rawvoid.protovia.annotation.ProtoField;
import io.github.rawvoid.protovia.annotation.ProtoMessage;

import java.util.ArrayList;
import java.util.List;

/**
 * Synthetic batch envelope for telemetry batch JSON benchmarks.
 *
 * @author Rawvoid
 */
@ProtoMessage
public class MetricBatch {

    @ProtoField(number = 1)
    public String batchId;

    @ProtoField(number = 2)
    public String cluster;

    @ProtoField(number = 3)
    public List<MetricRecord> records = new ArrayList<>();

    public MetricBatch() {
    }

    public String getBatchId() {
        return batchId;
    }

    public void setBatchId(String batchId) {
        this.batchId = batchId;
    }

    public String getCluster() {
        return cluster;
    }

    public void setCluster(String cluster) {
        this.cluster = cluster;
    }

    public List<MetricRecord> getRecords() {
        return records;
    }

    public void setRecords(List<MetricRecord> records) {
        this.records = records;
    }
}

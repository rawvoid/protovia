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

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Synthetic metric record model for telemetry batch JSON benchmarks.
 *
 * @author Rawvoid
 */
@ProtoMessage
public class MetricRecord {

    @ProtoField(number = 1)
    public int seq;

    @ProtoField(number = 2)
    public int nodeCode;

    @ProtoField(number = 3)
    public float valueF32;

    @ProtoField(number = 4)
    public float ratioF32;

    @ProtoField(number = 5)
    public float deltaF32;

    @ProtoField(number = 6)
    public double p50;

    @ProtoField(number = 7)
    public double p95;

    @ProtoField(number = 8)
    public double p99;

    @ProtoField(number = 9)
    public double mean;

    @ProtoField(number = 10)
    public boolean active;

    @ProtoField(number = 11)
    public String timestamp;

    @ProtoField(number = 12)
    public MetricState state;

    @ProtoField(number = 13)
    public Map<String, Double> gauges = new LinkedHashMap<>();

    public MetricRecord() {
    }

    public int getSeq() {
        return seq;
    }

    public void setSeq(int seq) {
        this.seq = seq;
    }

    public int getNodeCode() {
        return nodeCode;
    }

    public void setNodeCode(int nodeCode) {
        this.nodeCode = nodeCode;
    }

    public float getValueF32() {
        return valueF32;
    }

    public void setValueF32(float valueF32) {
        this.valueF32 = valueF32;
    }

    public float getRatioF32() {
        return ratioF32;
    }

    public void setRatioF32(float ratioF32) {
        this.ratioF32 = ratioF32;
    }

    public float getDeltaF32() {
        return deltaF32;
    }

    public void setDeltaF32(float deltaF32) {
        this.deltaF32 = deltaF32;
    }

    public double getP50() {
        return p50;
    }

    public void setP50(double p50) {
        this.p50 = p50;
    }

    public double getP95() {
        return p95;
    }

    public void setP95(double p95) {
        this.p95 = p95;
    }

    public double getP99() {
        return p99;
    }

    public void setP99(double p99) {
        this.p99 = p99;
    }

    public double getMean() {
        return mean;
    }

    public void setMean(double mean) {
        this.mean = mean;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public String getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(String timestamp) {
        this.timestamp = timestamp;
    }

    public MetricState getState() {
        return state;
    }

    public void setState(MetricState state) {
        this.state = state;
    }

    public Map<String, Double> getGauges() {
        return gauges;
    }

    public void setGauges(Map<String, Double> gauges) {
        this.gauges = gauges;
    }
}

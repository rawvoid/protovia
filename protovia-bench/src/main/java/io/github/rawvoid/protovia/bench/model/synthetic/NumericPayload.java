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

import io.github.rawvoid.protovia.ProtoType;
import io.github.rawvoid.protovia.annotation.ProtoField;
import io.github.rawvoid.protovia.annotation.ProtoMessage;

import java.util.ArrayList;
import java.util.List;

/**
 * Synthetic wire-focused numeric model covering scalar wire types and packed primitive lists.
 *
 * @author Rawvoid
 */
@ProtoMessage
public class NumericPayload {

    @ProtoField(number = 1)
    public long id;

    @ProtoField(number = 2, type = ProtoType.UINT64)
    public long timestampMs;

    @ProtoField(number = 3, type = ProtoType.SINT64)
    public long delta;

    @ProtoField(number = 4, type = ProtoType.FIXED64)
    public long hash;

    @ProtoField(number = 5, type = ProtoType.SFIXED32)
    public int checksum;

    @ProtoField(number = 6)
    public boolean active;

    @ProtoField(number = 7)
    public boolean verified;

    @ProtoField(number = 8)
    public byte[] payload;

    @ProtoField(number = 9)
    public List<Integer> intSeries = new ArrayList<>();

    @ProtoField(number = 10)
    public List<Long> longSeries = new ArrayList<>();

    @ProtoField(number = 11)
    public List<Double> doubleSeries = new ArrayList<>();

    @ProtoField(number = 12)
    public String label;

    public NumericPayload() {
    }

    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    public long getTimestampMs() {
        return timestampMs;
    }

    public void setTimestampMs(long timestampMs) {
        this.timestampMs = timestampMs;
    }

    public long getDelta() {
        return delta;
    }

    public void setDelta(long delta) {
        this.delta = delta;
    }

    public long getHash() {
        return hash;
    }

    public void setHash(long hash) {
        this.hash = hash;
    }

    public int getChecksum() {
        return checksum;
    }

    public void setChecksum(int checksum) {
        this.checksum = checksum;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public boolean isVerified() {
        return verified;
    }

    public void setVerified(boolean verified) {
        this.verified = verified;
    }

    public byte[] getPayload() {
        return payload;
    }

    public void setPayload(byte[] payload) {
        this.payload = payload;
    }

    public List<Integer> getIntSeries() {
        return intSeries;
    }

    public void setIntSeries(List<Integer> intSeries) {
        this.intSeries = intSeries;
    }

    public List<Long> getLongSeries() {
        return longSeries;
    }

    public void setLongSeries(List<Long> longSeries) {
        this.longSeries = longSeries;
    }

    public List<Double> getDoubleSeries() {
        return doubleSeries;
    }

    public void setDoubleSeries(List<Double> doubleSeries) {
        this.doubleSeries = doubleSeries;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }
}

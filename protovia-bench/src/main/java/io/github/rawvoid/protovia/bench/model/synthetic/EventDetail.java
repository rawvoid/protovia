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

/**
 * Synthetic regular protobuf message packed inside {@code google.protobuf.Any} for WKT benchmarks.
 *
 * @author Rawvoid
 */
@ProtoMessage(packageName = "bench.synthetic")
public class EventDetail {

    @ProtoField(number = 1)
    public int code;

    @ProtoField(number = 2)
    public String name;

    @ProtoField(number = 3)
    public double score;

    @ProtoField(number = 4)
    public boolean active;

    @ProtoField(number = 5)
    public MetricState state;

    public EventDetail() {
    }

    public int getCode() {
        return code;
    }

    public void setCode(int code) {
        this.code = code;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public double getScore() {
        return score;
    }

    public void setScore(double score) {
        this.score = score;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public MetricState getState() {
        return state;
    }

    public void setState(MetricState state) {
        this.state = state;
    }
}

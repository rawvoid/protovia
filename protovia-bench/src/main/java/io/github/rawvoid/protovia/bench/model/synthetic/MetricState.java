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

import com.alibaba.fastjson2.annotation.JSONField;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.github.rawvoid.protovia.annotation.ProtoEnum;
import io.github.rawvoid.protovia.annotation.ProtoEnumValue;

/**
 * Synthetic state enum for telemetry batch JSON benchmarks.
 *
 * @author Rawvoid
 */
@ProtoEnum
public enum MetricState {

    @ProtoEnumValue(0)
    @JsonProperty("METRIC_STATE_UNKNOWN")
    @JSONField(name = "METRIC_STATE_UNKNOWN")
    UNKNOWN,

    @ProtoEnumValue(1)
    @JsonProperty("METRIC_STATE_OK")
    @JSONField(name = "METRIC_STATE_OK")
    OK,

    @ProtoEnumValue(2)
    @JsonProperty("METRIC_STATE_WARN")
    @JSONField(name = "METRIC_STATE_WARN")
    WARN,

    @ProtoEnumValue(3)
    @JsonProperty("METRIC_STATE_ERROR")
    @JSONField(name = "METRIC_STATE_ERROR")
    ERROR
}

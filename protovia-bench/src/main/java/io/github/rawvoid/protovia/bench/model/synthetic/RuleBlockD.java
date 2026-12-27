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
import io.github.rawvoid.protovia.annotation.ProtoField;
import io.github.rawvoid.protovia.annotation.ProtoMessage;
import io.github.rawvoid.protovia.json.annotation.JsonField;

/**
 * Synthetic rule block D model for nested catalog JSON benchmarks.
 *
 * @author Rawvoid
 */
@ProtoMessage
public class RuleBlockD {

    @ProtoField(number = 1)
    @JsonField(name = "FieldD1")
    @JsonProperty("FieldD1")
    @JSONField(name = "FieldD1")
    public String fieldD1;

    @ProtoField(number = 2)
    @JsonField(name = "FieldD2")
    @JsonProperty("FieldD2")
    @JSONField(name = "FieldD2")
    public String fieldD2;

    public RuleBlockD() {
    }

    @JsonProperty("FieldD1")
    @JSONField(name = "FieldD1")
    public String getFieldD1() {
        return fieldD1;
    }

    @JsonProperty("FieldD1")
    @JSONField(name = "FieldD1")
    public void setFieldD1(String fieldD1) {
        this.fieldD1 = fieldD1;
    }

    @JsonProperty("FieldD2")
    @JSONField(name = "FieldD2")
    public String getFieldD2() {
        return fieldD2;
    }

    @JsonProperty("FieldD2")
    @JSONField(name = "FieldD2")
    public void setFieldD2(String fieldD2) {
        this.fieldD2 = fieldD2;
    }
}

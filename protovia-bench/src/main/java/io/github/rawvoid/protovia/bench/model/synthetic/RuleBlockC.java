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
 * Synthetic rule block C model for nested catalog JSON benchmarks.
 *
 * @author Rawvoid
 */
@ProtoMessage
public class RuleBlockC {

    @ProtoField(number = 1)
    @JsonField(name = "FieldC1")
    @JsonProperty("FieldC1")
    @JSONField(name = "FieldC1")
    public String fieldC1;

    @ProtoField(number = 2)
    @JsonField(name = "FieldC2")
    @JsonProperty("FieldC2")
    @JSONField(name = "FieldC2")
    public String fieldC2;

    public RuleBlockC() {
    }

    @JsonProperty("FieldC1")
    @JSONField(name = "FieldC1")
    public String getFieldC1() {
        return fieldC1;
    }

    @JsonProperty("FieldC1")
    @JSONField(name = "FieldC1")
    public void setFieldC1(String fieldC1) {
        this.fieldC1 = fieldC1;
    }

    @JsonProperty("FieldC2")
    @JSONField(name = "FieldC2")
    public String getFieldC2() {
        return fieldC2;
    }

    @JsonProperty("FieldC2")
    @JSONField(name = "FieldC2")
    public void setFieldC2(String fieldC2) {
        this.fieldC2 = fieldC2;
    }
}

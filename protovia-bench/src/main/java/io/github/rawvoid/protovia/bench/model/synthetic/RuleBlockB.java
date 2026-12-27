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
 * Synthetic rule block B model for nested catalog JSON benchmarks.
 *
 * @author Rawvoid
 */
@ProtoMessage
public class RuleBlockB {

    @ProtoField(number = 1)
    @JsonField(name = "FieldB1")
    @JsonProperty("FieldB1")
    @JSONField(name = "FieldB1")
    public String fieldB1;

    @ProtoField(number = 2)
    @JsonField(name = "FieldB2")
    @JsonProperty("FieldB2")
    @JSONField(name = "FieldB2")
    public String fieldB2;

    public RuleBlockB() {
    }

    @JsonProperty("FieldB1")
    @JSONField(name = "FieldB1")
    public String getFieldB1() {
        return fieldB1;
    }

    @JsonProperty("FieldB1")
    @JSONField(name = "FieldB1")
    public void setFieldB1(String fieldB1) {
        this.fieldB1 = fieldB1;
    }

    @JsonProperty("FieldB2")
    @JSONField(name = "FieldB2")
    public String getFieldB2() {
        return fieldB2;
    }

    @JsonProperty("FieldB2")
    @JSONField(name = "FieldB2")
    public void setFieldB2(String fieldB2) {
        this.fieldB2 = fieldB2;
    }
}

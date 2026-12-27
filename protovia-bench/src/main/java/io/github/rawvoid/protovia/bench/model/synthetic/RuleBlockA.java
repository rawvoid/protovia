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
 * Synthetic rule block A model for nested catalog JSON benchmarks.
 *
 * @author Rawvoid
 */
@ProtoMessage
public class RuleBlockA {

    @ProtoField(number = 1)
    @JsonField(name = "FieldA1")
    @JsonProperty("FieldA1")
    @JSONField(name = "FieldA1")
    public String fieldA1;

    @ProtoField(number = 2)
    @JsonField(name = "FieldA2")
    @JsonProperty("FieldA2")
    @JSONField(name = "FieldA2")
    public String fieldA2;

    @ProtoField(number = 3)
    @JsonField(name = "FieldA3")
    @JsonProperty("FieldA3")
    @JSONField(name = "FieldA3")
    public String fieldA3;

    @ProtoField(number = 4)
    @JsonField(name = "FieldA4")
    @JsonProperty("FieldA4")
    @JSONField(name = "FieldA4")
    public String fieldA4;

    @ProtoField(number = 5)
    @JsonField(name = "FieldA5")
    @JsonProperty("FieldA5")
    @JSONField(name = "FieldA5")
    public String fieldA5;

    @ProtoField(number = 6)
    @JsonField(name = "FieldA6")
    @JsonProperty("FieldA6")
    @JSONField(name = "FieldA6")
    public String fieldA6;

    @ProtoField(number = 7)
    @JsonField(name = "FieldA7")
    @JsonProperty("FieldA7")
    @JSONField(name = "FieldA7")
    public String fieldA7;

    public RuleBlockA() {
    }

    @JsonProperty("FieldA1")
    @JSONField(name = "FieldA1")
    public String getFieldA1() {
        return fieldA1;
    }

    @JsonProperty("FieldA1")
    @JSONField(name = "FieldA1")
    public void setFieldA1(String fieldA1) {
        this.fieldA1 = fieldA1;
    }

    @JsonProperty("FieldA2")
    @JSONField(name = "FieldA2")
    public String getFieldA2() {
        return fieldA2;
    }

    @JsonProperty("FieldA2")
    @JSONField(name = "FieldA2")
    public void setFieldA2(String fieldA2) {
        this.fieldA2 = fieldA2;
    }

    @JsonProperty("FieldA3")
    @JSONField(name = "FieldA3")
    public String getFieldA3() {
        return fieldA3;
    }

    @JsonProperty("FieldA3")
    @JSONField(name = "FieldA3")
    public void setFieldA3(String fieldA3) {
        this.fieldA3 = fieldA3;
    }

    @JsonProperty("FieldA4")
    @JSONField(name = "FieldA4")
    public String getFieldA4() {
        return fieldA4;
    }

    @JsonProperty("FieldA4")
    @JSONField(name = "FieldA4")
    public void setFieldA4(String fieldA4) {
        this.fieldA4 = fieldA4;
    }

    @JsonProperty("FieldA5")
    @JSONField(name = "FieldA5")
    public String getFieldA5() {
        return fieldA5;
    }

    @JsonProperty("FieldA5")
    @JSONField(name = "FieldA5")
    public void setFieldA5(String fieldA5) {
        this.fieldA5 = fieldA5;
    }

    @JsonProperty("FieldA6")
    @JSONField(name = "FieldA6")
    public String getFieldA6() {
        return fieldA6;
    }

    @JsonProperty("FieldA6")
    @JSONField(name = "FieldA6")
    public void setFieldA6(String fieldA6) {
        this.fieldA6 = fieldA6;
    }

    @JsonProperty("FieldA7")
    @JSONField(name = "FieldA7")
    public String getFieldA7() {
        return fieldA7;
    }

    @JsonProperty("FieldA7")
    @JSONField(name = "FieldA7")
    public void setFieldA7(String fieldA7) {
        this.fieldA7 = fieldA7;
    }
}

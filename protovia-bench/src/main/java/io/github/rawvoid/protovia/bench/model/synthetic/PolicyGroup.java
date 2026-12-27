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
 * Synthetic policy group model for nested catalog JSON benchmarks.
 *
 * @author Rawvoid
 */
@ProtoMessage
public class PolicyGroup {

    @ProtoField(number = 1)
    @JsonField(name = "BlockA")
    @JsonProperty("BlockA")
    @JSONField(name = "BlockA")
    public RuleBlockA blockA;

    @ProtoField(number = 2)
    @JsonField(name = "BlockB")
    @JsonProperty("BlockB")
    @JSONField(name = "BlockB")
    public RuleBlockB blockB;

    @ProtoField(number = 3)
    @JsonField(name = "BlockC")
    @JsonProperty("BlockC")
    @JSONField(name = "BlockC")
    public RuleBlockC blockC;

    @ProtoField(number = 4)
    @JsonField(name = "BlockD")
    @JsonProperty("BlockD")
    @JSONField(name = "BlockD")
    public RuleBlockD blockD;

    @ProtoField(number = 5)
    @JsonField(name = "Note")
    @JsonProperty("Note")
    @JSONField(name = "Note")
    public String note;

    public PolicyGroup() {
    }

    @JsonProperty("BlockA")
    @JSONField(name = "BlockA")
    public RuleBlockA getBlockA() {
        return blockA;
    }

    @JsonProperty("BlockA")
    @JSONField(name = "BlockA")
    public void setBlockA(RuleBlockA blockA) {
        this.blockA = blockA;
    }

    @JsonProperty("BlockB")
    @JSONField(name = "BlockB")
    public RuleBlockB getBlockB() {
        return blockB;
    }

    @JsonProperty("BlockB")
    @JSONField(name = "BlockB")
    public void setBlockB(RuleBlockB blockB) {
        this.blockB = blockB;
    }

    @JsonProperty("BlockC")
    @JSONField(name = "BlockC")
    public RuleBlockC getBlockC() {
        return blockC;
    }

    @JsonProperty("BlockC")
    @JSONField(name = "BlockC")
    public void setBlockC(RuleBlockC blockC) {
        this.blockC = blockC;
    }

    @JsonProperty("BlockD")
    @JSONField(name = "BlockD")
    public RuleBlockD getBlockD() {
        return blockD;
    }

    @JsonProperty("BlockD")
    @JSONField(name = "BlockD")
    public void setBlockD(RuleBlockD blockD) {
        this.blockD = blockD;
    }

    @JsonProperty("Note")
    @JSONField(name = "Note")
    public String getNote() {
        return note;
    }

    @JsonProperty("Note")
    @JSONField(name = "Note")
    public void setNote(String note) {
        this.note = note;
    }
}

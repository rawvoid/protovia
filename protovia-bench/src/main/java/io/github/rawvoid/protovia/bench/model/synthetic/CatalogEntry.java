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

import java.util.ArrayList;
import java.util.List;

/**
 * Synthetic wide entry model for nested catalog JSON benchmarks.
 *
 * @author Rawvoid
 */
@ProtoMessage
public class CatalogEntry {

    @ProtoField(number = 1)
    @JsonField(name = "GroupId")
    @JsonProperty("GroupId")
    @JSONField(name = "GroupId")
    public int groupId;

    @ProtoField(number = 2)
    @JsonField(name = "LabelText")
    @JsonProperty("LabelText")
    @JSONField(name = "LabelText")
    public String labelText;

    @ProtoField(number = 3)
    @JsonField(name = "CodeA")
    @JsonProperty("CodeA")
    @JSONField(name = "CodeA")
    public String codeA;

    @ProtoField(number = 4)
    @JsonField(name = "CodeB")
    @JsonProperty("CodeB")
    @JSONField(name = "CodeB")
    public String codeB;

    @ProtoField(number = 5)
    @JsonField(name = "CodeC")
    @JsonProperty("CodeC")
    @JSONField(name = "CodeC")
    public String codeC;

    @ProtoField(number = 6)
    @JsonField(name = "CountA")
    @JsonProperty("CountA")
    @JSONField(name = "CountA")
    public int countA;

    @ProtoField(number = 7)
    @JsonField(name = "UnitCode")
    @JsonProperty("UnitCode")
    @JSONField(name = "UnitCode")
    public String unitCode;

    @ProtoField(number = 8)
    @JsonField(name = "Amount01")
    @JsonProperty("Amount01")
    @JSONField(name = "Amount01")
    public double amount01;

    @ProtoField(number = 9)
    @JsonField(name = "Amount02")
    @JsonProperty("Amount02")
    @JSONField(name = "Amount02")
    public double amount02;

    @ProtoField(number = 10)
    @JsonField(name = "Amount03")
    @JsonProperty("Amount03")
    @JSONField(name = "Amount03")
    public double amount03;

    @ProtoField(number = 11)
    @JsonField(name = "Amount04")
    @JsonProperty("Amount04")
    @JSONField(name = "Amount04")
    public double amount04;

    @ProtoField(number = 12)
    @JsonField(name = "Amount05")
    @JsonProperty("Amount05")
    @JSONField(name = "Amount05")
    public double amount05;

    @ProtoField(number = 13)
    @JsonField(name = "Amount06")
    @JsonProperty("Amount06")
    @JSONField(name = "Amount06")
    public double amount06;

    @ProtoField(number = 14)
    @JsonField(name = "Amount07")
    @JsonProperty("Amount07")
    @JSONField(name = "Amount07")
    public double amount07;

    @ProtoField(number = 15)
    @JsonField(name = "Amount08")
    @JsonProperty("Amount08")
    @JSONField(name = "Amount08")
    public double amount08;

    @ProtoField(number = 16)
    @JsonField(name = "Amount09")
    @JsonProperty("Amount09")
    @JSONField(name = "Amount09")
    public double amount09;

    @ProtoField(number = 17)
    @JsonField(name = "Amount10")
    @JsonProperty("Amount10")
    @JSONField(name = "Amount10")
    public double amount10;

    @ProtoField(number = 18)
    @JsonField(name = "Amount11")
    @JsonProperty("Amount11")
    @JSONField(name = "Amount11")
    public double amount11;

    @ProtoField(number = 19)
    @JsonField(name = "Amount12")
    @JsonProperty("Amount12")
    @JSONField(name = "Amount12")
    public double amount12;

    @ProtoField(number = 20)
    @JsonField(name = "ModeFlag")
    @JsonProperty("ModeFlag")
    @JSONField(name = "ModeFlag")
    public String modeFlag;

    @ProtoField(number = 21)
    @JsonField(name = "Verified")
    @JsonProperty("Verified")
    @JSONField(name = "Verified")
    public boolean verified;

    @ProtoField(number = 22)
    @JsonField(name = "TierCode")
    @JsonProperty("TierCode")
    @JSONField(name = "TierCode")
    public String tierCode;

    @ProtoField(number = 23)
    @JsonField(name = "Payload")
    @JsonProperty("Payload")
    @JSONField(name = "Payload")
    public String payload;

    @ProtoField(number = 24)
    @JsonField(name = "Stamp")
    @JsonProperty("Stamp")
    @JSONField(name = "Stamp")
    public String stamp;

    @ProtoField(number = 25)
    @JsonField(name = "Channel")
    @JsonProperty("Channel")
    @JSONField(name = "Channel")
    public String channel;

    @ProtoField(number = 26)
    @JsonField(name = "TagCode")
    @JsonProperty("TagCode")
    @JSONField(name = "TagCode")
    public String tagCode;

    @ProtoField(number = 27)
    @JsonField(name = "PolicyCode")
    @JsonProperty("PolicyCode")
    @JSONField(name = "PolicyCode")
    public String policyCode;

    @ProtoField(number = 28)
    @JsonField(name = "BatchSize")
    @JsonProperty("BatchSize")
    @JSONField(name = "BatchSize")
    public int batchSize;

    @ProtoField(number = 29)
    @JsonField(name = "RecordedAt")
    @JsonProperty("RecordedAt")
    @JSONField(name = "RecordedAt")
    public String recordedAt;

    @ProtoField(number = 30)
    @JsonField(name = "StateA")
    @JsonProperty("StateA")
    @JSONField(name = "StateA")
    public String stateA;

    @ProtoField(number = 31)
    @JsonField(name = "StateB")
    @JsonProperty("StateB")
    @JSONField(name = "StateB")
    public String stateB;

    @ProtoField(number = 32)
    @JsonField(name = "Note0")
    @JsonProperty("Note0")
    @JSONField(name = "Note0")
    public String note0;

    @ProtoField(number = 33)
    @JsonField(name = "Note1")
    @JsonProperty("Note1")
    @JSONField(name = "Note1")
    public String note1;

    @ProtoField(number = 34)
    @JsonField(name = "Note2")
    @JsonProperty("Note2")
    @JSONField(name = "Note2")
    public String note2;

    @ProtoField(number = 35)
    @JsonField(name = "Segments")
    @JsonProperty("Segments")
    @JSONField(name = "Segments")
    public List<SegmentNode> segments = new ArrayList<>();

    @ProtoField(number = 36)
    @JsonField(name = "Policy")
    @JsonProperty("Policy")
    @JSONField(name = "Policy")
    public PolicyGroup policy;

    public CatalogEntry() {
    }

    @JsonProperty("GroupId")
    @JSONField(name = "GroupId")
    public int getGroupId() {
        return groupId;
    }

    @JsonProperty("GroupId")
    @JSONField(name = "GroupId")
    public void setGroupId(int groupId) {
        this.groupId = groupId;
    }

    @JsonProperty("LabelText")
    @JSONField(name = "LabelText")
    public String getLabelText() {
        return labelText;
    }

    @JsonProperty("LabelText")
    @JSONField(name = "LabelText")
    public void setLabelText(String labelText) {
        this.labelText = labelText;
    }

    @JsonProperty("CodeA")
    @JSONField(name = "CodeA")
    public String getCodeA() {
        return codeA;
    }

    @JsonProperty("CodeA")
    @JSONField(name = "CodeA")
    public void setCodeA(String codeA) {
        this.codeA = codeA;
    }

    @JsonProperty("CodeB")
    @JSONField(name = "CodeB")
    public String getCodeB() {
        return codeB;
    }

    @JsonProperty("CodeB")
    @JSONField(name = "CodeB")
    public void setCodeB(String codeB) {
        this.codeB = codeB;
    }

    @JsonProperty("CodeC")
    @JSONField(name = "CodeC")
    public String getCodeC() {
        return codeC;
    }

    @JsonProperty("CodeC")
    @JSONField(name = "CodeC")
    public void setCodeC(String codeC) {
        this.codeC = codeC;
    }

    @JsonProperty("CountA")
    @JSONField(name = "CountA")
    public int getCountA() {
        return countA;
    }

    @JsonProperty("CountA")
    @JSONField(name = "CountA")
    public void setCountA(int countA) {
        this.countA = countA;
    }

    @JsonProperty("UnitCode")
    @JSONField(name = "UnitCode")
    public String getUnitCode() {
        return unitCode;
    }

    @JsonProperty("UnitCode")
    @JSONField(name = "UnitCode")
    public void setUnitCode(String unitCode) {
        this.unitCode = unitCode;
    }

    @JsonProperty("Amount01")
    @JSONField(name = "Amount01")
    public double getAmount01() {
        return amount01;
    }

    @JsonProperty("Amount01")
    @JSONField(name = "Amount01")
    public void setAmount01(double amount01) {
        this.amount01 = amount01;
    }

    @JsonProperty("Amount02")
    @JSONField(name = "Amount02")
    public double getAmount02() {
        return amount02;
    }

    @JsonProperty("Amount02")
    @JSONField(name = "Amount02")
    public void setAmount02(double amount02) {
        this.amount02 = amount02;
    }

    @JsonProperty("Amount03")
    @JSONField(name = "Amount03")
    public double getAmount03() {
        return amount03;
    }

    @JsonProperty("Amount03")
    @JSONField(name = "Amount03")
    public void setAmount03(double amount03) {
        this.amount03 = amount03;
    }

    @JsonProperty("Amount04")
    @JSONField(name = "Amount04")
    public double getAmount04() {
        return amount04;
    }

    @JsonProperty("Amount04")
    @JSONField(name = "Amount04")
    public void setAmount04(double amount04) {
        this.amount04 = amount04;
    }

    @JsonProperty("Amount05")
    @JSONField(name = "Amount05")
    public double getAmount05() {
        return amount05;
    }

    @JsonProperty("Amount05")
    @JSONField(name = "Amount05")
    public void setAmount05(double amount05) {
        this.amount05 = amount05;
    }

    @JsonProperty("Amount06")
    @JSONField(name = "Amount06")
    public double getAmount06() {
        return amount06;
    }

    @JsonProperty("Amount06")
    @JSONField(name = "Amount06")
    public void setAmount06(double amount06) {
        this.amount06 = amount06;
    }

    @JsonProperty("Amount07")
    @JSONField(name = "Amount07")
    public double getAmount07() {
        return amount07;
    }

    @JsonProperty("Amount07")
    @JSONField(name = "Amount07")
    public void setAmount07(double amount07) {
        this.amount07 = amount07;
    }

    @JsonProperty("Amount08")
    @JSONField(name = "Amount08")
    public double getAmount08() {
        return amount08;
    }

    @JsonProperty("Amount08")
    @JSONField(name = "Amount08")
    public void setAmount08(double amount08) {
        this.amount08 = amount08;
    }

    @JsonProperty("Amount09")
    @JSONField(name = "Amount09")
    public double getAmount09() {
        return amount09;
    }

    @JsonProperty("Amount09")
    @JSONField(name = "Amount09")
    public void setAmount09(double amount09) {
        this.amount09 = amount09;
    }

    @JsonProperty("Amount10")
    @JSONField(name = "Amount10")
    public double getAmount10() {
        return amount10;
    }

    @JsonProperty("Amount10")
    @JSONField(name = "Amount10")
    public void setAmount10(double amount10) {
        this.amount10 = amount10;
    }

    @JsonProperty("Amount11")
    @JSONField(name = "Amount11")
    public double getAmount11() {
        return amount11;
    }

    @JsonProperty("Amount11")
    @JSONField(name = "Amount11")
    public void setAmount11(double amount11) {
        this.amount11 = amount11;
    }

    @JsonProperty("Amount12")
    @JSONField(name = "Amount12")
    public double getAmount12() {
        return amount12;
    }

    @JsonProperty("Amount12")
    @JSONField(name = "Amount12")
    public void setAmount12(double amount12) {
        this.amount12 = amount12;
    }

    @JsonProperty("ModeFlag")
    @JSONField(name = "ModeFlag")
    public String getModeFlag() {
        return modeFlag;
    }

    @JsonProperty("ModeFlag")
    @JSONField(name = "ModeFlag")
    public void setModeFlag(String modeFlag) {
        this.modeFlag = modeFlag;
    }

    @JsonProperty("Verified")
    @JSONField(name = "Verified")
    public boolean isVerified() {
        return verified;
    }

    @JsonProperty("Verified")
    @JSONField(name = "Verified")
    public void setVerified(boolean verified) {
        this.verified = verified;
    }

    @JsonProperty("TierCode")
    @JSONField(name = "TierCode")
    public String getTierCode() {
        return tierCode;
    }

    @JsonProperty("TierCode")
    @JSONField(name = "TierCode")
    public void setTierCode(String tierCode) {
        this.tierCode = tierCode;
    }

    @JsonProperty("Payload")
    @JSONField(name = "Payload")
    public String getPayload() {
        return payload;
    }

    @JsonProperty("Payload")
    @JSONField(name = "Payload")
    public void setPayload(String payload) {
        this.payload = payload;
    }

    @JsonProperty("Stamp")
    @JSONField(name = "Stamp")
    public String getStamp() {
        return stamp;
    }

    @JsonProperty("Stamp")
    @JSONField(name = "Stamp")
    public void setStamp(String stamp) {
        this.stamp = stamp;
    }

    @JsonProperty("Channel")
    @JSONField(name = "Channel")
    public String getChannel() {
        return channel;
    }

    @JsonProperty("Channel")
    @JSONField(name = "Channel")
    public void setChannel(String channel) {
        this.channel = channel;
    }

    @JsonProperty("TagCode")
    @JSONField(name = "TagCode")
    public String getTagCode() {
        return tagCode;
    }

    @JsonProperty("TagCode")
    @JSONField(name = "TagCode")
    public void setTagCode(String tagCode) {
        this.tagCode = tagCode;
    }

    @JsonProperty("PolicyCode")
    @JSONField(name = "PolicyCode")
    public String getPolicyCode() {
        return policyCode;
    }

    @JsonProperty("PolicyCode")
    @JSONField(name = "PolicyCode")
    public void setPolicyCode(String policyCode) {
        this.policyCode = policyCode;
    }

    @JsonProperty("BatchSize")
    @JSONField(name = "BatchSize")
    public int getBatchSize() {
        return batchSize;
    }

    @JsonProperty("BatchSize")
    @JSONField(name = "BatchSize")
    public void setBatchSize(int batchSize) {
        this.batchSize = batchSize;
    }

    @JsonProperty("RecordedAt")
    @JSONField(name = "RecordedAt")
    public String getRecordedAt() {
        return recordedAt;
    }

    @JsonProperty("RecordedAt")
    @JSONField(name = "RecordedAt")
    public void setRecordedAt(String recordedAt) {
        this.recordedAt = recordedAt;
    }

    @JsonProperty("StateA")
    @JSONField(name = "StateA")
    public String getStateA() {
        return stateA;
    }

    @JsonProperty("StateA")
    @JSONField(name = "StateA")
    public void setStateA(String stateA) {
        this.stateA = stateA;
    }

    @JsonProperty("StateB")
    @JSONField(name = "StateB")
    public String getStateB() {
        return stateB;
    }

    @JsonProperty("StateB")
    @JSONField(name = "StateB")
    public void setStateB(String stateB) {
        this.stateB = stateB;
    }

    @JsonProperty("Note0")
    @JSONField(name = "Note0")
    public String getNote0() {
        return note0;
    }

    @JsonProperty("Note0")
    @JSONField(name = "Note0")
    public void setNote0(String note0) {
        this.note0 = note0;
    }

    @JsonProperty("Note1")
    @JSONField(name = "Note1")
    public String getNote1() {
        return note1;
    }

    @JsonProperty("Note1")
    @JSONField(name = "Note1")
    public void setNote1(String note1) {
        this.note1 = note1;
    }

    @JsonProperty("Note2")
    @JSONField(name = "Note2")
    public String getNote2() {
        return note2;
    }

    @JsonProperty("Note2")
    @JSONField(name = "Note2")
    public void setNote2(String note2) {
        this.note2 = note2;
    }

    @JsonProperty("Segments")
    @JSONField(name = "Segments")
    public List<SegmentNode> getSegments() {
        return segments;
    }

    @JsonProperty("Segments")
    @JSONField(name = "Segments")
    public void setSegments(List<SegmentNode> segments) {
        this.segments = segments;
    }

    @JsonProperty("Policy")
    @JSONField(name = "Policy")
    public PolicyGroup getPolicy() {
        return policy;
    }

    @JsonProperty("Policy")
    @JSONField(name = "Policy")
    public void setPolicy(PolicyGroup policy) {
        this.policy = policy;
    }
}

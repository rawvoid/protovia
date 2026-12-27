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
 * Synthetic segment node model for nested catalog JSON benchmarks.
 *
 * @author Rawvoid
 */
@ProtoMessage
public class SegmentNode {

    @ProtoField(number = 1)
    @JsonField(name = "NodeCode")
    @JsonProperty("NodeCode")
    @JSONField(name = "NodeCode")
    public String nodeCode;

    @ProtoField(number = 2)
    @JsonField(name = "CodeA")
    @JsonProperty("CodeA")
    @JSONField(name = "CodeA")
    public String codeA;

    @ProtoField(number = 3)
    @JsonField(name = "DateA")
    @JsonProperty("DateA")
    @JSONField(name = "DateA")
    public String dateA;

    @ProtoField(number = 4)
    @JsonField(name = "RefNo")
    @JsonProperty("RefNo")
    @JSONField(name = "RefNo")
    public String refNo;

    @ProtoField(number = 5)
    @JsonField(name = "TimeA")
    @JsonProperty("TimeA")
    @JSONField(name = "TimeA")
    public String timeA;

    @ProtoField(number = 6)
    @JsonField(name = "SlotA")
    @JsonProperty("SlotA")
    @JSONField(name = "SlotA")
    public String slotA;

    @ProtoField(number = 7)
    @JsonField(name = "CodeB")
    @JsonProperty("CodeB")
    @JSONField(name = "CodeB")
    public String codeB;

    @ProtoField(number = 8)
    @JsonField(name = "DateB")
    @JsonProperty("DateB")
    @JSONField(name = "DateB")
    public String dateB;

    @ProtoField(number = 9)
    @JsonField(name = "TimeB")
    @JsonProperty("TimeB")
    @JSONField(name = "TimeB")
    public String timeB;

    @ProtoField(number = 10)
    @JsonField(name = "SlotB")
    @JsonProperty("SlotB")
    @JSONField(name = "SlotB")
    public String slotB;

    @ProtoField(number = 11)
    @JsonField(name = "Grade")
    @JsonProperty("Grade")
    @JSONField(name = "Grade")
    public String grade;

    @ProtoField(number = 12)
    @JsonField(name = "Tier")
    @JsonProperty("Tier")
    @JSONField(name = "Tier")
    public String tier;

    @ProtoField(number = 13)
    @JsonField(name = "Kind")
    @JsonProperty("Kind")
    @JSONField(name = "Kind")
    public String kind;

    @ProtoField(number = 14)
    @JsonField(name = "Shared")
    @JsonProperty("Shared")
    @JSONField(name = "Shared")
    public boolean shared;

    @ProtoField(number = 15)
    @JsonField(name = "SpanA")
    @JsonProperty("SpanA")
    @JSONField(name = "SpanA")
    public int spanA;

    @ProtoField(number = 16)
    @JsonField(name = "SpanB")
    @JsonProperty("SpanB")
    @JSONField(name = "SpanB")
    public int spanB;

    @ProtoField(number = 17)
    @JsonField(name = "Extra")
    @JsonProperty("Extra")
    @JSONField(name = "Extra")
    public String extra;

    @ProtoField(number = 18)
    @JsonField(name = "AltCode")
    @JsonProperty("AltCode")
    @JSONField(name = "AltCode")
    public String altCode;

    @ProtoField(number = 19)
    @JsonField(name = "AltRef")
    @JsonProperty("AltRef")
    @JSONField(name = "AltRef")
    public String altRef;

    @ProtoField(number = 20)
    @JsonField(name = "SeqNo")
    @JsonProperty("SeqNo")
    @JSONField(name = "SeqNo")
    public int seqNo;

    public SegmentNode() {
    }

    @JsonProperty("NodeCode")
    @JSONField(name = "NodeCode")
    public String getNodeCode() {
        return nodeCode;
    }

    @JsonProperty("NodeCode")
    @JSONField(name = "NodeCode")
    public void setNodeCode(String nodeCode) {
        this.nodeCode = nodeCode;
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

    @JsonProperty("DateA")
    @JSONField(name = "DateA")
    public String getDateA() {
        return dateA;
    }

    @JsonProperty("DateA")
    @JSONField(name = "DateA")
    public void setDateA(String dateA) {
        this.dateA = dateA;
    }

    @JsonProperty("RefNo")
    @JSONField(name = "RefNo")
    public String getRefNo() {
        return refNo;
    }

    @JsonProperty("RefNo")
    @JSONField(name = "RefNo")
    public void setRefNo(String refNo) {
        this.refNo = refNo;
    }

    @JsonProperty("TimeA")
    @JSONField(name = "TimeA")
    public String getTimeA() {
        return timeA;
    }

    @JsonProperty("TimeA")
    @JSONField(name = "TimeA")
    public void setTimeA(String timeA) {
        this.timeA = timeA;
    }

    @JsonProperty("SlotA")
    @JSONField(name = "SlotA")
    public String getSlotA() {
        return slotA;
    }

    @JsonProperty("SlotA")
    @JSONField(name = "SlotA")
    public void setSlotA(String slotA) {
        this.slotA = slotA;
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

    @JsonProperty("DateB")
    @JSONField(name = "DateB")
    public String getDateB() {
        return dateB;
    }

    @JsonProperty("DateB")
    @JSONField(name = "DateB")
    public void setDateB(String dateB) {
        this.dateB = dateB;
    }

    @JsonProperty("TimeB")
    @JSONField(name = "TimeB")
    public String getTimeB() {
        return timeB;
    }

    @JsonProperty("TimeB")
    @JSONField(name = "TimeB")
    public void setTimeB(String timeB) {
        this.timeB = timeB;
    }

    @JsonProperty("SlotB")
    @JSONField(name = "SlotB")
    public String getSlotB() {
        return slotB;
    }

    @JsonProperty("SlotB")
    @JSONField(name = "SlotB")
    public void setSlotB(String slotB) {
        this.slotB = slotB;
    }

    @JsonProperty("Grade")
    @JSONField(name = "Grade")
    public String getGrade() {
        return grade;
    }

    @JsonProperty("Grade")
    @JSONField(name = "Grade")
    public void setGrade(String grade) {
        this.grade = grade;
    }

    @JsonProperty("Tier")
    @JSONField(name = "Tier")
    public String getTier() {
        return tier;
    }

    @JsonProperty("Tier")
    @JSONField(name = "Tier")
    public void setTier(String tier) {
        this.tier = tier;
    }

    @JsonProperty("Kind")
    @JSONField(name = "Kind")
    public String getKind() {
        return kind;
    }

    @JsonProperty("Kind")
    @JSONField(name = "Kind")
    public void setKind(String kind) {
        this.kind = kind;
    }

    @JsonProperty("Shared")
    @JSONField(name = "Shared")
    public boolean isShared() {
        return shared;
    }

    @JsonProperty("Shared")
    @JSONField(name = "Shared")
    public void setShared(boolean shared) {
        this.shared = shared;
    }

    @JsonProperty("SpanA")
    @JSONField(name = "SpanA")
    public int getSpanA() {
        return spanA;
    }

    @JsonProperty("SpanA")
    @JSONField(name = "SpanA")
    public void setSpanA(int spanA) {
        this.spanA = spanA;
    }

    @JsonProperty("SpanB")
    @JSONField(name = "SpanB")
    public int getSpanB() {
        return spanB;
    }

    @JsonProperty("SpanB")
    @JSONField(name = "SpanB")
    public void setSpanB(int spanB) {
        this.spanB = spanB;
    }

    @JsonProperty("Extra")
    @JSONField(name = "Extra")
    public String getExtra() {
        return extra;
    }

    @JsonProperty("Extra")
    @JSONField(name = "Extra")
    public void setExtra(String extra) {
        this.extra = extra;
    }

    @JsonProperty("AltCode")
    @JSONField(name = "AltCode")
    public String getAltCode() {
        return altCode;
    }

    @JsonProperty("AltCode")
    @JSONField(name = "AltCode")
    public void setAltCode(String altCode) {
        this.altCode = altCode;
    }

    @JsonProperty("AltRef")
    @JSONField(name = "AltRef")
    public String getAltRef() {
        return altRef;
    }

    @JsonProperty("AltRef")
    @JSONField(name = "AltRef")
    public void setAltRef(String altRef) {
        this.altRef = altRef;
    }

    @JsonProperty("SeqNo")
    @JSONField(name = "SeqNo")
    public int getSeqNo() {
        return seqNo;
    }

    @JsonProperty("SeqNo")
    @JSONField(name = "SeqNo")
    public void setSeqNo(int seqNo) {
        this.seqNo = seqNo;
    }
}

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
 * Synthetic envelope model for nested catalog JSON benchmarks.
 *
 * @author Rawvoid
 */
@ProtoMessage
public class CatalogEnvelope {

    @ProtoField(number = 1)
    @JsonField(name = "TenantCode")
    @JsonProperty("TenantCode")
    @JSONField(name = "TenantCode")
    public String tenantCode;

    @ProtoField(number = 2)
    @JsonField(name = "GroupId")
    @JsonProperty("GroupId")
    @JSONField(name = "GroupId")
    public int groupId;

    @ProtoField(number = 3)
    @JsonField(name = "LookupKey")
    @JsonProperty("LookupKey")
    @JSONField(name = "LookupKey")
    public String lookupKey;

    @ProtoField(number = 4)
    @JsonField(name = "Stamp")
    @JsonProperty("Stamp")
    @JSONField(name = "Stamp")
    public String stamp;

    @ProtoField(number = 5)
    @JsonField(name = "Channel")
    @JsonProperty("Channel")
    @JSONField(name = "Channel")
    public String channel;

    @ProtoField(number = 6)
    @JsonField(name = "BatchSize")
    @JsonProperty("BatchSize")
    @JSONField(name = "BatchSize")
    public int batchSize;

    @ProtoField(number = 7)
    @JsonField(name = "TagCode")
    @JsonProperty("TagCode")
    @JSONField(name = "TagCode")
    public String tagCode;

    @ProtoField(number = 8)
    @JsonField(name = "Entries")
    @JsonProperty("Entries")
    @JSONField(name = "Entries")
    public List<CatalogEntry> entries = new ArrayList<>();

    public CatalogEnvelope() {
    }

    @JsonProperty("TenantCode")
    @JSONField(name = "TenantCode")
    public String getTenantCode() {
        return tenantCode;
    }

    @JsonProperty("TenantCode")
    @JSONField(name = "TenantCode")
    public void setTenantCode(String tenantCode) {
        this.tenantCode = tenantCode;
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

    @JsonProperty("LookupKey")
    @JSONField(name = "LookupKey")
    public String getLookupKey() {
        return lookupKey;
    }

    @JsonProperty("LookupKey")
    @JSONField(name = "LookupKey")
    public void setLookupKey(String lookupKey) {
        this.lookupKey = lookupKey;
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

    @JsonProperty("Entries")
    @JSONField(name = "Entries")
    public List<CatalogEntry> getEntries() {
        return entries;
    }

    @JsonProperty("Entries")
    @JSONField(name = "Entries")
    public void setEntries(List<CatalogEntry> entries) {
        this.entries = entries;
    }
}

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

package io.github.rawvoid.protovia.itest.model;

import io.github.rawvoid.protovia.UnknownFields;
import io.github.rawvoid.protovia.annotation.ProtoField;
import io.github.rawvoid.protovia.annotation.ProtoMessage;
import io.github.rawvoid.protovia.annotation.ProtoUnknown;

import java.util.List;
import java.util.Map;

/**
 * Speculative POJO test model covering 1-byte and 2-byte tags, unpacked and packed repeated fields,
 * scalar and message-valued maps, nested messages, and unknown fields.
 *
 * @author Rawvoid
 */
@ProtoMessage
public class Wave3SpeculativePojo {

    @ProtoField(number = 1)
    public String title;

    @ProtoField(number = 2)
    public int count;

    @ProtoField(number = 3)
    public List<String> tags;

    @ProtoField(number = 4)
    public String bio;

    @ProtoField(number = 5)
    public List<Integer> ranks;

    @ProtoField(number = 6)
    public Map<String, Integer> scores;

    @ProtoField(number = 7)
    public Map<String, Address> places;

    @ProtoField(number = 8)
    public Address primary;

    @ProtoField(number = 16)
    public long wideId;

    @ProtoField(number = 17)
    public List<Long> wideMetrics;

    @ProtoUnknown
    public UnknownFields unknown;
}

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

import io.github.rawvoid.protovia.annotation.ProtoField;
import io.github.rawvoid.protovia.annotation.ProtoMessage;
import io.github.rawvoid.protovia.annotation.ProtoOneof;
import io.github.rawvoid.protovia.wkt.Int32Value;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Regression model with a direct O(1)-WKT {@code @ProtoOneof} followed by fields using {@code SizeCache}.
 *
 * @author Rawvoid
 */
@ProtoMessage
public class WktOneofWithCacheFields {

    @ProtoOneof({
        @ProtoOneof.Case(number = 1, of = Instant.class),
        @ProtoOneof.Case(number = 2, of = Int32Value.class)
    })
    public Object choice;

    @ProtoField(number = 3)
    public Address address;

    @ProtoField(number = 4)
    public Map<String, Integer> scores;

    @ProtoField(number = 5)
    public List<Integer> nums;
}

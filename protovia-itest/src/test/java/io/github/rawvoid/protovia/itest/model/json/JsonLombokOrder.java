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

package io.github.rawvoid.protovia.itest.model.json;

import io.github.rawvoid.protovia.annotation.ProtoField;
import io.github.rawvoid.protovia.annotation.ProtoMessage;
import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
import io.github.rawvoid.protovia.json.annotation.JsonField;
import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
import lombok.Builder;
import lombok.Value;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Lombok {@code @Value @Builder} model exercising JSON codegen with scoped and field-level adapters.
 *
 * @author Rawvoid
 */
@Value
@Builder
@ProtoMessage
@ProtoUseAdapters({MoneyProtoAdapter.class, TagKeyProtoAdapter.class})
@JsonUseAdapters({MoneyJsonAdapter.class, TagKeyJsonAdapter.class})
public class JsonLombokOrder {

    @ProtoField(number = 1)
    String orderId;

    @ProtoField(number = 2)
    @JsonField(name = "totalAmount")
    MoneyAmount total;

    @ProtoField(number = 3)
    @JsonField(adapter = MoneyObjectJsonAdapter.class)
    Optional<MoneyAmount> discount;

    @ProtoField(number = 4)
    List<MoneyAmount> lineTotals;

    @ProtoField(number = 5)
    @JsonField(valueAdapter = MoneyObjectJsonAdapter.class)
    Map<TagKey, MoneyAmount> feeBreakdown;
}

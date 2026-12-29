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

import io.github.rawvoid.protovia.annotation.ProtoField;
import io.github.rawvoid.protovia.annotation.ProtoMessage;

import java.util.List;

/**
 * Synthetic 18-field Java 21 record model covering diverse scalar, enum, repeated, and nested
 * message fields for immutable codec wire and JSON benchmarks.
 *
 * @author Rawvoid
 */
@ProtoMessage
public record OrderSnapshot(
    @ProtoField(number = 1) int orderId,
    @ProtoField(number = 2) String orderRef,
    @ProtoField(number = 3) String customerCode,
    @ProtoField(number = 4) String currency,
    @ProtoField(number = 5) int itemCount,
    @ProtoField(number = 6) int priority,
    @ProtoField(number = 7) int retryCount,
    @ProtoField(number = 8) double subtotal,
    @ProtoField(number = 9) double tax,
    @ProtoField(number = 10) double discount,
    @ProtoField(number = 11) double total,
    @ProtoField(number = 12) float weightKg,
    @ProtoField(number = 13) boolean expedited,
    @ProtoField(number = 14) boolean giftWrapped,
    @ProtoField(number = 15) MetricState state,
    @ProtoField(number = 16) String region,
    @ProtoField(number = 17) List<String> tags,
    @ProtoField(number = 18) RuleBlockB shippingRule
) {
}

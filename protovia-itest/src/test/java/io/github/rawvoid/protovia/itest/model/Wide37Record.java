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

/**
 * 37-field record exceeding {@code WireMessagePlan.IMMUTABLE_SPEC_MAX_UNITS} (36) while staying
 * below {@code SPLIT_THRESHOLD} (80), verifying the non-speculative unsplit immutable read path.
 *
 * @author Rawvoid
 */
@ProtoMessage
public record Wide37Record(
    @ProtoField(number = 1) int f1,
    @ProtoField(number = 2) int f2,
    @ProtoField(number = 3) int f3,
    @ProtoField(number = 4) int f4,
    @ProtoField(number = 5) int f5,
    @ProtoField(number = 6) int f6,
    @ProtoField(number = 7) int f7,
    @ProtoField(number = 8) int f8,
    @ProtoField(number = 9) int f9,
    @ProtoField(number = 10) int f10,
    @ProtoField(number = 11) int f11,
    @ProtoField(number = 12) int f12,
    @ProtoField(number = 13) int f13,
    @ProtoField(number = 14) int f14,
    @ProtoField(number = 15) int f15,
    @ProtoField(number = 16) int f16,
    @ProtoField(number = 17) int f17,
    @ProtoField(number = 18) int f18,
    @ProtoField(number = 19) int f19,
    @ProtoField(number = 20) int f20,
    @ProtoField(number = 21) int f21,
    @ProtoField(number = 22) int f22,
    @ProtoField(number = 23) int f23,
    @ProtoField(number = 24) int f24,
    @ProtoField(number = 25) int f25,
    @ProtoField(number = 26) int f26,
    @ProtoField(number = 27) int f27,
    @ProtoField(number = 28) int f28,
    @ProtoField(number = 29) int f29,
    @ProtoField(number = 30) int f30,
    @ProtoField(number = 31) int f31,
    @ProtoField(number = 32) int f32,
    @ProtoField(number = 33) int f33,
    @ProtoField(number = 34) int f34,
    @ProtoField(number = 35) int f35,
    @ProtoField(number = 36) int f36,
    @ProtoField(number = 37) String f37
) {
}

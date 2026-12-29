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

import io.github.rawvoid.protovia.ProtoType;
import io.github.rawvoid.protovia.annotation.ProtoField;
import io.github.rawvoid.protovia.annotation.ProtoMessage;
import io.github.rawvoid.protovia.annotation.ProtoOneof;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Mixed 1-byte and 2-byte tag scalar model exercising all fused write paths and all five
 * {@code false}-writable {@code bool} paths.
 *
 * @author Rawvoid
 */
@ProtoMessage
public class FusedTagScalarModel {

    // 1B tag fields (1..15)
    @ProtoField(number = 1)
    public int i32Low;
    @ProtoField(number = 2, type = ProtoType.UINT32)
    public int u32Low;
    @ProtoField(number = 3, type = ProtoType.SINT32)
    public int s32Low;
    @ProtoField(number = 4)
    public long i64Low;
    @ProtoField(number = 5, type = ProtoType.UINT64)
    public long u64Low;
    @ProtoField(number = 6, type = ProtoType.SINT64)
    public long s64Low;
    @ProtoField(number = 7, type = ProtoType.FIXED32)
    public int f32Low;
    @ProtoField(number = 8)
    public float fltLow;
    @ProtoField(number = 9, type = ProtoType.FIXED64)
    public long f64Low;
    @ProtoField(number = 10)
    public double dblLow;
    @ProtoField(number = 11)
    public boolean primBoolLow;
    @ProtoField(number = 12)
    public Boolean boxBoolLow;
    @ProtoField(number = 13)
    public Status enumLow;
    @ProtoField(number = 14, optional = true)
    public Boolean optBoolLow;
    @ProtoField(number = 15)
    public Optional<Boolean> joptBoolLow;

    // 2B tag fields (16..2047)
    @ProtoField(number = 16)
    public int i32High;
    @ProtoField(number = 17)
    public boolean primBoolHigh;
    @ProtoField(number = 18)
    public Boolean boxBoolHigh;
    @ProtoField(number = 19, type = ProtoType.FIXED64)
    public long f64High;
    @ProtoField(number = 20)
    public double dblHigh;
    @ProtoField(number = 21)
    public Status enumHigh;
    @ProtoField(number = 22, optional = true)
    public Boolean optBoolHigh;
    @ProtoField(number = 23)
    public Optional<Boolean> joptBoolHigh;
    @ProtoField(number = 24, adapter = FlagBoxAdapter.class)
    public FlagBox adaptedBoolHigh;
    @ProtoField(number = 25, packed = false)
    public List<Boolean> unpackedBoolHigh;
    @ProtoField(number = 26)
    public Map<Boolean, Integer> boolKeyMap;
    @ProtoField(number = 27)
    public List<Integer> packedIntsHigh;
    @ProtoField(number = 28)
    public String textHigh;

    @ProtoOneof({
        @ProtoOneof.Case(number = 29, of = BoolOneof.HighBool.class)
    })
    public BoolOneof oneofHigh;
}

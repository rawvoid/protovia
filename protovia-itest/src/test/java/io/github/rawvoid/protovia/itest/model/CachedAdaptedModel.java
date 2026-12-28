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
import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;

import java.util.LinkedList;
import java.util.List;
import java.util.Map;

/**
 * Integration model covering reference-wire adapted {@code SizeCache} reuse across singular,
 * repeated ({@code ArrayList} and {@code LinkedList}), oneof, and map fields.
 *
 * @author Rawvoid
 */
@ProtoMessage
@ProtoUseAdapters({CountingStringValAdapter.class, CountingBytesValAdapter.class})
public class CachedAdaptedModel {

    @ProtoField(number = 1)
    public CountingStringVal s;

    @ProtoField(number = 2)
    public CountingBytesVal b;

    @ProtoField(number = 3)
    public List<CountingStringVal> sList;

    @ProtoField(number = 4)
    public LinkedList<CountingStringVal> sLinked;

    @ProtoField(number = 5)
    public List<CountingBytesVal> bList;

    @ProtoOneof({
        @ProtoOneof.Case(number = 6, of = CountingStringVal.class, name = "s_oneof"),
        @ProtoOneof.Case(number = 7, of = CountingBytesVal.class, name = "b_oneof")
    })
    public Object choice;

    @ProtoField(number = 8)
    public Map<CountingStringVal, CountingBytesVal> entries;
}

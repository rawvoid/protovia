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

import io.github.rawvoid.protovia.annotation.ProtoDeterministic;
import io.github.rawvoid.protovia.annotation.ProtoField;
import io.github.rawvoid.protovia.annotation.ProtoMessage;
import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Envelope combining deterministic non-message maps and adapted reference-wire maps for
 * single-invocation {@code toWire} and {@code SizeCache} decoupling tests.
 *
 * @author Rawvoid
 */
@ProtoMessage
@ProtoUseAdapters({
    CountingStringValAdapter.class,
    CountingBytesValAdapter.class,
    CountingKeyAdapter.class,
    CountingU64KeyAdapter.class
})
public class DeterministicAndAdaptedMaps {

    @ProtoField(number = 1)
    @ProtoDeterministic
    public Map<String, String> detStrStr = new LinkedHashMap<>();

    @ProtoField(number = 2)
    @ProtoDeterministic
    public Map<Integer, Long> detIntLong = new LinkedHashMap<>();

    @ProtoField(number = 3)
    public Map<CountingStringVal, CountingBytesVal> adaptedStrBytes = new LinkedHashMap<>();

    @ProtoField(number = 4)
    @ProtoDeterministic
    public Map<CountingKey, String> adaptedDetStr = new LinkedHashMap<>();

    @ProtoField(number = 5)
    public Map<CountingU64Key, NegativeEnum> adaptedNumEnum = new LinkedHashMap<>();
}

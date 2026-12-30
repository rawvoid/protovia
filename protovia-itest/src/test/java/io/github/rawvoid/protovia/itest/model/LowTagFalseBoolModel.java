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

import java.util.List;
import java.util.Optional;

/**
 * 1-byte tag model containing all five {@code false}-writable {@code bool} paths.
 *
 * @author Rawvoid
 */
@ProtoMessage
public class LowTagFalseBoolModel {

    @ProtoField(number = 1, optional = true)
    public Boolean optBool;

    @ProtoField(number = 2)
    public Optional<Boolean> joptBool;

    @ProtoField(number = 3, adapter = FlagBoxAdapter.class)
    public FlagBox adaptedBool;

    @ProtoField(number = 4, packed = false)
    public List<Boolean> unpackedBool;

    @ProtoField(number = 5)
    public String label;

    @ProtoOneof({
        @ProtoOneof.Case(number = 6, of = BoolOneof.LowBool.class),
        @ProtoOneof.Case(number = 16, of = BoolOneof.HighBool.class)
    })
    public BoolOneof oneofBool;
}

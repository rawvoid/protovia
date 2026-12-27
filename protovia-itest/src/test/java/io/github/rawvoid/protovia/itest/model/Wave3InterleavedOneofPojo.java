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
import io.github.rawvoid.protovia.annotation.ProtoOneof;
import io.github.rawvoid.protovia.annotation.ProtoUnknown;

/**
 * Speculative POJO test model with interleaved {@link ProtoOneof} cases, 1-byte and 2-byte tags,
 * and unknown fields.
 *
 * @author Rawvoid
 */
@ProtoMessage
public class Wave3InterleavedOneofPojo {

    public sealed interface Choice permits Text, Num {
    }

    public record Text(String value) implements Choice {
    }

    public record Num(int value) implements Choice {
    }

    @ProtoField(number = 1)
    public String f1;

    @ProtoOneof({
        @ProtoOneof.Case(number = 2, of = Text.class),
        @ProtoOneof.Case(number = 10, of = Num.class)
    })
    public Choice choice;

    @ProtoField(number = 5)
    public int f5;

    @ProtoField(number = 16)
    public String f16;

    @ProtoUnknown
    public UnknownFields unknown;
}

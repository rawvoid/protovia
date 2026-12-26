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

import io.github.rawvoid.protovia.annotation.ProtoDeterministic;
import io.github.rawvoid.protovia.annotation.ProtoField;
import io.github.rawvoid.protovia.annotation.ProtoMessage;
import io.github.rawvoid.protovia.annotation.ProtoOneof;
import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
import io.github.rawvoid.protovia.json.annotation.JsonField;
import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;

import java.util.Map;
import java.util.Optional;

/**
 * Record exercising dual-track binary/JSON adapters, escaped non-ASCII {@code @JsonField.name},
 * deterministic adapted map keys, {@code Optional}, and adapted oneof payloads.
 *
 * @author Rawvoid
 */
@ProtoMessage
@ProtoUseAdapters({MoneyProtoAdapter.class, TagKeyProtoAdapter.class})
@JsonUseAdapters({MoneyJsonAdapter.class, TagKeyJsonAdapter.class})
public record JsonAdaptedRecord(
    @ProtoField(number = 1) @JsonField(name = "标签_\"价格\"") MoneyAmount price,
    @ProtoField(number = 2) @ProtoDeterministic Map<TagKey, MoneyAmount> adjustments,
    @ProtoField(number = 3) Optional<MoneyAmount> tax,
    @ProtoOneof({
        @ProtoOneof.Case(number = 10, of = FlatAmount.class),
        @ProtoOneof.Case(number = 11, of = Note.class)
    }) Payload payload
) {

    public sealed interface Payload permits FlatAmount, Note {
    }

    public record FlatAmount(MoneyAmount amount) implements Payload {
    }

    public record Note(String text) implements Payload {
    }
}

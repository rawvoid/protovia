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

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Speculative immutable record test model exercising 1-byte and 2-byte tags, singular and
 * {@link Optional} nested messages, interleaved {@code @ProtoOneof} (enum, self-message,
 * wrapped-message, and scalar cases), packed and unpacked repeated fields, enum-valued and
 * message-valued maps, {@code @ProtoUnknown}, and a non-proto transient component.
 *
 * @author Rawvoid
 */
@ProtoMessage
public record SpeculativeRecord(
    @ProtoField(number = 1) String title,
    @ProtoOneof({
        @ProtoOneof.Case(number = 2, of = EnumPick.class),
        @ProtoOneof.Case(number = 6, of = SelfPayload.class),
        @ProtoOneof.Case(number = 10, of = WrappedAddress.class),
        @ProtoOneof.Case(number = 11, of = NotePick.class)
    }) Choice choice,
    @ProtoField(number = 5) Address primary,
    @ProtoField(number = 8) Optional<Address> backup,
    @ProtoField(number = 12) List<Integer> packedNums,
    @ProtoField(number = 13, packed = false) List<Integer> unpackedNums,
    @ProtoField(number = 16) List<String> tags,
    @ProtoField(number = 17) Map<String, Status> statuses,
    @ProtoField(number = 18) Map<String, Address> places,
    @ProtoUnknown UnknownFields unknown,
    String transientNote
) {

    public sealed interface Choice permits EnumPick, SelfPayload, WrappedAddress, NotePick {
    }

    public record EnumPick(Status status) implements Choice {
    }

    @ProtoMessage
    public record SelfPayload(
        @ProtoField(number = 1) String left,
        @ProtoField(number = 2) String right
    ) implements Choice {
    }

    public record WrappedAddress(Address address) implements Choice {
    }

    public record NotePick(String note) implements Choice {
    }
}

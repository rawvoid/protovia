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
import io.github.rawvoid.protovia.annotation.ProtoCreator;
import io.github.rawvoid.protovia.annotation.ProtoField;
import io.github.rawvoid.protovia.annotation.ProtoMessage;
import io.github.rawvoid.protovia.annotation.ProtoUnknown;

import java.util.List;
import java.util.Objects;

/**
 * Immutable {@code @ProtoCreator} static factory model for speculative wire decoding tests.
 *
 * @author Rawvoid
 */
@ProtoMessage
public final class SpeculativeCreatorFactory {

    @ProtoField(number = 1)
    private final String name;

    @ProtoField(number = 2)
    private final Address address;

    @ProtoField(number = 16)
    private final List<String> tags;

    @ProtoUnknown
    private final UnknownFields unknown;

    private SpeculativeCreatorFactory(String name, Address address, List<String> tags, UnknownFields unknown) {
        this.name = name;
        this.address = address;
        this.tags = tags;
        this.unknown = unknown;
    }

    @ProtoCreator
    public static SpeculativeCreatorFactory create(
        String name, Address address, List<String> tags, UnknownFields unknown) {
        return new SpeculativeCreatorFactory(name, address, tags, unknown);
    }

    public String getName() {
        return name;
    }

    public Address getAddress() {
        return address;
    }

    public List<String> getTags() {
        return tags;
    }

    public UnknownFields getUnknown() {
        return unknown;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof SpeculativeCreatorFactory other)) {
            return false;
        }
        return Objects.equals(name, other.name)
            && Objects.equals(address, other.address)
            && Objects.equals(tags, other.tags)
            && Objects.equals(unknown, other.unknown);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, address, tags, unknown);
    }
}

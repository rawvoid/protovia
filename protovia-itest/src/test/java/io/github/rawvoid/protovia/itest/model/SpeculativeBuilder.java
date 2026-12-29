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
import io.github.rawvoid.protovia.annotation.ProtoBuilder;
import io.github.rawvoid.protovia.annotation.ProtoField;
import io.github.rawvoid.protovia.annotation.ProtoMessage;
import io.github.rawvoid.protovia.annotation.ProtoUnknown;

import java.util.List;
import java.util.Objects;

/**
 * Immutable {@code @ProtoBuilder} model for speculative wire decoding tests.
 *
 * @author Rawvoid
 */
@ProtoMessage
@ProtoBuilder(builderMethod = "builder", buildMethod = "build")
public final class SpeculativeBuilder {

    @ProtoField(number = 1)
    private final String name;

    @ProtoField(number = 2)
    private final Address address;

    @ProtoField(number = 16)
    private final List<Integer> scores;

    @ProtoUnknown
    private final UnknownFields unknown;

    private SpeculativeBuilder(String name, Address address, List<Integer> scores, UnknownFields unknown) {
        this.name = name;
        this.address = address;
        this.scores = scores;
        this.unknown = unknown;
    }

    public String getName() {
        return name;
    }

    public Address getAddress() {
        return address;
    }

    public List<Integer> getScores() {
        return scores;
    }

    public UnknownFields getUnknown() {
        return unknown;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {

        private String name;
        private Address address;
        private List<Integer> scores;
        private UnknownFields unknown;

        public Builder name(String name) {
            this.name = name;
            return this;
        }

        public Builder address(Address address) {
            this.address = address;
            return this;
        }

        public Builder scores(List<Integer> scores) {
            this.scores = scores;
            return this;
        }

        public Builder unknown(UnknownFields unknown) {
            this.unknown = unknown;
            return this;
        }

        public SpeculativeBuilder build() {
            return new SpeculativeBuilder(name, address, scores, unknown);
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof SpeculativeBuilder other)) {
            return false;
        }
        return Objects.equals(name, other.name)
            && Objects.equals(address, other.address)
            && Objects.equals(scores, other.scores)
            && Objects.equals(unknown, other.unknown);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, address, scores, unknown);
    }
}

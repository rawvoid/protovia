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

package io.github.rawvoid.protovia.processor.model;

import java.util.Objects;

/**
 * Static {@code ProtoCodec} singleton reference ({@code OwnerType.MEMBER}) emitted by code generation.
 *
 * @param ownerFqcn fully-qualified binary class name declaring the static codec field
 * @param member    static field name (e.g. {@code "INSTANCE"} or {@code "INT32"})
 * @author Rawvoid
 */
public record CodecRef(String ownerFqcn, String member) {

    public CodecRef {
        Objects.requireNonNull(ownerFqcn, "ownerFqcn");
        Objects.requireNonNull(member, "member");
    }

    public static CodecRef instance(String ownerFqcn) {
        return new CodecRef(ownerFqcn, "INSTANCE");
    }
}

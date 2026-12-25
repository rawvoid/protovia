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
import io.github.rawvoid.protovia.adapter.UuidStringAdapter;
import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
import io.github.rawvoid.protovia.annotation.ProtoDeterministic;
import io.github.rawvoid.protovia.annotation.ProtoField;
import io.github.rawvoid.protovia.annotation.ProtoMessage;
import io.github.rawvoid.protovia.annotation.ProtoUnknown;

import java.util.Map;
import java.util.UUID;

/**
 * @author Rawvoid
 */
@ProtoMessage
@ProtoUseAdapters(UuidStringAdapter.class)
public record EnumMapRecord(
    @ProtoField(number = 1) Map<String, Status> statuses,
    @ProtoField(number = 2) @ProtoDeterministic Map<UUID, Kind> uuidKinds,
    @ProtoUnknown UnknownFields unknownFields
) {
}

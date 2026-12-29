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

import io.github.rawvoid.protovia.ProtoAdapter;
import io.github.rawvoid.protovia.ProtoType;
import io.github.rawvoid.protovia.annotation.ProtoScalar;

/**
 * Adapter mapping {@link FlagBox} to protobuf {@code bool}.
 *
 * @author Rawvoid
 */
@ProtoScalar(ProtoType.BOOL)
public final class FlagBoxAdapter implements ProtoAdapter<FlagBox, Boolean> {

    public static final FlagBoxAdapter INSTANCE = new FlagBoxAdapter();

    private FlagBoxAdapter() {
    }

    @Override
    public Boolean toWire(FlagBox value) {
        return value.on();
    }

    @Override
    public FlagBox fromWire(Boolean wire) {
        return new FlagBox(wire);
    }
}

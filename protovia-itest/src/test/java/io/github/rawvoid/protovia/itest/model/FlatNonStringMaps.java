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

import java.nio.ByteBuffer;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Message containing only non-String, non-message, non-deterministic, non-object-cached maps so
 * its generated codec skips {@code SizeCache} completely ({@code needsSizeCache() == false}).
 *
 * @author Rawvoid
 */
@ProtoMessage
public class FlatNonStringMaps {

    @ProtoField(number = 1)
    public Map<Integer, Long> intLong = new LinkedHashMap<>();

    @ProtoField(number = 2)
    public Map<Integer, NegativeEnum> intEnum = new LinkedHashMap<>();

    @ProtoField(number = 3)
    public Map<Long, byte[]> longBytes = new LinkedHashMap<>();

    @ProtoField(number = 4)
    public Map<Integer, ByteBuffer> intBuffers = new LinkedHashMap<>();

    @ProtoField(number = 5)
    public String trailer;
}

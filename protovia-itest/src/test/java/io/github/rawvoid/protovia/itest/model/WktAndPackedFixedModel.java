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
import io.github.rawvoid.protovia.collect.DoubleArrayList;
import io.github.rawvoid.protovia.wkt.Int32Value;

import java.time.Duration;
import java.time.Instant;

/**
 * Integration model containing only O(1)-sized WKT messages and fixed-width packed fields.
 *
 * @author Rawvoid
 */
@ProtoMessage
public class WktAndPackedFixedModel {

    @ProtoField(number = 1)
    public Instant at;

    @ProtoField(number = 2)
    public Duration wait;

    @ProtoField(number = 3)
    public Int32Value count;

    @ProtoField(number = 4)
    public double[] doubleArr;

    @ProtoField(number = 5)
    public DoubleArrayList doubleList;

    @ProtoField(number = 6)
    public float[] floatArr;

    @ProtoField(number = 7)
    public boolean[] boolArr;
}

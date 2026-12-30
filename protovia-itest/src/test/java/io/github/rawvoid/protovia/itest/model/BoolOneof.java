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

/**
 * Sealed oneof carrying boolean cases on both 1-byte and 2-byte field numbers.
 *
 * @author Rawvoid
 */
public sealed interface BoolOneof permits BoolOneof.LowBool, BoolOneof.HighBool {

    /**
     * 1-byte tag boolean oneof case.
     *
     * @param value boolean payload
     */
    record LowBool(boolean value) implements BoolOneof {
    }

    /**
     * 2-byte tag boolean oneof case.
     *
     * @param value boolean payload
     */
    record HighBool(boolean value) implements BoolOneof {
    }
}

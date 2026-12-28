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

/**
 * Low-level Proto3 binary wire primitives: reader, writer, sizing, wire types, packed bulk
 * helpers, and wire SPI.
 *
 * <p><b>Stability:</b> {@link io.github.rawvoid.protovia.wire.ProtoReader},
 * {@link io.github.rawvoid.protovia.wire.ProtoWriter},
 * {@link io.github.rawvoid.protovia.wire.CodedSize}, and
 * {@link io.github.rawvoid.protovia.wire.WireType} are public low-level APIs for hand-written
 * codecs and custom extensions. {@code WireSpi}, {@code PackedWire}, and {@code SizeCache} are
 * generated-code runtime SPIs.
 */
package io.github.rawvoid.protovia.wire;

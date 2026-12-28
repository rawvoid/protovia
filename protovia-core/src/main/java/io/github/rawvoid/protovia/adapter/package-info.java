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
 * Opt-in built-in {@link io.github.rawvoid.protovia.ProtoAdapter} implementations for common JDK
 * value types (time, numeric, networking, UUID, and URI).
 *
 * <p>Adapters are inactive unless explicitly referenced via
 * {@link io.github.rawvoid.protovia.annotation.ProtoField},
 * {@link io.github.rawvoid.protovia.annotation.ProtoOneof.Case}, or
 * {@link io.github.rawvoid.protovia.annotation.ProtoUseAdapters}.
 *
 * <p><b>Stability:</b> Stable user API.
 */
package io.github.rawvoid.protovia.adapter;

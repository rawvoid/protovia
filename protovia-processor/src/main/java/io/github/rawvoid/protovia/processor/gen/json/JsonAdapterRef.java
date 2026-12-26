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

package io.github.rawvoid.protovia.processor.gen.json;

import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeMirror;

/**
 * Validated reference to a concrete {@code JsonAdapter<T>} or {@code JsonStringAdapter<T>}
 * bound to a JSON field, repeated element, map key/value, or oneof case.
 *
 * @param adapterType   concrete adapter class declaring {@code public static final INSTANCE}
 * @param targetType    exact resolved, unwrapped target type {@code T}
 * @param stringAdapter {@code true} if {@code adapterType} implements {@code JsonStringAdapter}
 * @author Rawvoid
 */
record JsonAdapterRef(TypeElement adapterType, TypeMirror targetType, boolean stringAdapter) {
}

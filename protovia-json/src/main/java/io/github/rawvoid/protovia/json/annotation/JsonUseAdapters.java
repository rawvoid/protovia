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

package io.github.rawvoid.protovia.json.annotation;

import io.github.rawvoid.protovia.json.JsonAdapter;
import io.github.rawvoid.protovia.json.JsonStringAdapter;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares {@link JsonAdapter} types in scope for a message type or package
 * ({@code package-info.java}).
 *
 * <p>Resolution priority from highest to lowest is:
 * {@link JsonField} &gt; leaf class &gt; mixin ancestors (near to far) &gt; leaf
 * {@code package-info.java}.
 *
 * <p>Scoped adapters apply to non-null singular values, {@code Optional<T>} payloads, repeated
 * elements, map values, map keys (when the adapter implements {@link JsonStringAdapter}), and
 * non-empty oneof case payloads (empty oneof marker records are not adapted). Scoped adapters do
 * not match primitive fields (such as {@code int}) or non-{@code byte[]} primitive arrays (such as
 * {@code int[]}), even if an adapter for the corresponding boxed type (such as {@code Integer}) is
 * declared. Declaring duplicate adapters for the same target type {@code T} within the same
 * {@code @JsonUseAdapters} is rejected, and matching a non-{@link JsonStringAdapter} to a
 * {@code Map} key fails compilation.
 *
 * @author Rawvoid
 */
@Documented
@Target({ElementType.TYPE, ElementType.PACKAGE})
@Retention(RetentionPolicy.CLASS)
public @interface JsonUseAdapters {

    /**
     * Adapter classes to apply when a matching target type {@code T} is encountered in scope.
     *
     * @return JSON adapter classes
     */
    Class<? extends JsonAdapter<?>>[] value();
}

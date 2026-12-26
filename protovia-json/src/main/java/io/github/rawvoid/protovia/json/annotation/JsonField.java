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
 * Customizes JSON serialization and deserialization for a protobuf field.
 * Must be placed on the same member as {@link io.github.rawvoid.protovia.annotation.ProtoField};
 * placing it on {@link io.github.rawvoid.protovia.annotation.ProtoOneof},
 * {@link io.github.rawvoid.protovia.annotation.ProtoUnknown}, or unannotated members is rejected at
 * compile time.
 *
 * @author Rawvoid
 */
@Documented
@Target({ElementType.FIELD, ElementType.METHOD, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.CLASS)
public @interface JsonField {

    /**
     * Overrides the canonical {@code jsonName} for this field, aligning with Proto3
     * {@code [json_name]}: when {@code preservingProtoFieldNames} is {@code false}, writing uses
     * this name; when {@code true}, writing uses {@code protoName}. Reading accepts both this name
     * and {@code protoName}.
     *
     * <p>An empty string keeps the default derived {@code jsonName}. Non-empty values must not be
     * {@code "@type"}, blank-only whitespace, contain control characters ({@code < 0x20}), or
     * contain unpaired UTF-16 surrogates.
     *
     * @return custom JSON field name, or {@code ""} to keep the default
     */
    String name() default "";

    /**
     * Field-level JSON adapter for singular, {@code Optional<T>}, and repeated element types.
     * {@link JsonAdapter.Unset} resolves from {@link JsonUseAdapters} if present. Forbidden on
     * {@code Map} fields, primitive fields, and non-{@code byte[]} primitive-array targets
     * ({@code byte[]} is supported as a bytes scalar).
     *
     * @return JSON adapter class for this field's value or element type
     */
    Class<? extends JsonAdapter<?>> adapter() default JsonAdapter.Unset.class;

    /**
     * JSON string adapter for a {@code Map} field's key type.
     * {@link JsonStringAdapter.Unset} resolves from {@link JsonUseAdapters} if present. Only valid
     * on {@code Map} fields.
     *
     * @return JSON string adapter class for this map field's key type
     */
    Class<? extends JsonStringAdapter<?>> keyAdapter() default JsonStringAdapter.Unset.class;

    /**
     * JSON adapter for a {@code Map} field's value type.
     * {@link JsonAdapter.Unset} resolves from {@link JsonUseAdapters} if present. Only valid on
     * {@code Map} fields.
     *
     * @return JSON adapter class for this map field's value type
     */
    Class<? extends JsonAdapter<?>> valueAdapter() default JsonAdapter.Unset.class;
}

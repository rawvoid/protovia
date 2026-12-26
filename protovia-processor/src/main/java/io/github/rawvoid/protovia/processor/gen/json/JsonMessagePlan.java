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

import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.OneofCaseModel;

import java.util.Map;

/**
 * Immutable JSON codegen plan produced by {@link JsonBindingResolver} for a validated
 * {@link MessageModel}, bundling precomputed {@code JsonSlots} and all resolved
 * {@code JsonAdapter} / {@code JsonStringAdapter} bindings.
 *
 * @author Rawvoid
 */
public final class JsonMessagePlan {

    private final MessageModel model;
    private final JsonSlots slots;
    private final Map<Integer, JsonAdapterRef> fieldAdapters;
    private final Map<Integer, JsonAdapterRef> elementAdapters;
    private final Map<Integer, JsonAdapterRef> mapKeyAdapters;
    private final Map<Integer, JsonAdapterRef> mapValueAdapters;
    private final Map<Integer, JsonAdapterRef> oneofCaseAdapters;

    JsonMessagePlan(
        MessageModel model,
        JsonSlots slots,
        Map<Integer, JsonAdapterRef> fieldAdapters,
        Map<Integer, JsonAdapterRef> elementAdapters,
        Map<Integer, JsonAdapterRef> mapKeyAdapters,
        Map<Integer, JsonAdapterRef> mapValueAdapters,
        Map<Integer, JsonAdapterRef> oneofCaseAdapters) {
        this.model = model;
        this.slots = slots;
        this.fieldAdapters = Map.copyOf(fieldAdapters);
        this.elementAdapters = Map.copyOf(elementAdapters);
        this.mapKeyAdapters = Map.copyOf(mapKeyAdapters);
        this.mapValueAdapters = Map.copyOf(mapValueAdapters);
        this.oneofCaseAdapters = Map.copyOf(oneofCaseAdapters);
    }

    MessageModel model() {
        return model;
    }

    JsonSlots slots() {
        return slots;
    }

    JsonAdapterRef fieldAdapter(FieldModel field) {
        return fieldAdapters.get(field.number);
    }

    JsonAdapterRef elementAdapter(FieldModel field) {
        return elementAdapters.get(field.number);
    }

    JsonAdapterRef mapKeyAdapter(FieldModel field) {
        return mapKeyAdapters.get(field.number);
    }

    JsonAdapterRef mapValueAdapter(FieldModel field) {
        return mapValueAdapters.get(field.number);
    }

    JsonAdapterRef oneofCaseAdapter(OneofCaseModel c) {
        return oneofCaseAdapters.get(c.number);
    }

}

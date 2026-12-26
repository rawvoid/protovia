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

package io.github.rawvoid.protovia.itest.model.json;

import io.github.rawvoid.protovia.annotation.ProtoField;
import io.github.rawvoid.protovia.annotation.ProtoMessage;

import java.util.Map;

/**
 * Concrete message inheriting {@code @ProtoUseAdapters}, {@code @JsonUseAdapters}, and
 * {@code @JsonField(name = "baseTotal")} from {@link JsonMixinBase}.
 *
 * @author Rawvoid
 */
@ProtoMessage
public class JsonMixinChild extends JsonMixinBase {

    @ProtoField(number = 10)
    private String label;

    @ProtoField(number = 11)
    private Map<TagKey, MoneyAmount> extras;

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public Map<TagKey, MoneyAmount> getExtras() {
        return extras;
    }

    public void setExtras(Map<TagKey, MoneyAmount> extras) {
        this.extras = extras;
    }
}

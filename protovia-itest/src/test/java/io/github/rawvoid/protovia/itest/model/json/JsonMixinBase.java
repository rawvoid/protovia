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
import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
import io.github.rawvoid.protovia.json.annotation.JsonField;
import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;

/**
 * Plain mixin superclass (not {@code @ProtoMessage}, matching Protovia mixin conventions)
 * contributing binary/JSON adapters and a renamed {@code @JsonField} to subclasses.
 *
 * @author Rawvoid
 */
@ProtoUseAdapters({MoneyProtoAdapter.class, TagKeyProtoAdapter.class})
@JsonUseAdapters({MoneyJsonAdapter.class, TagKeyJsonAdapter.class})
public class JsonMixinBase {

    @ProtoField(number = 1)
    @JsonField(name = "baseTotal")
    protected MoneyAmount total;

    public MoneyAmount getTotal() {
        return total;
    }

    public void setTotal(MoneyAmount total) {
        this.total = total;
    }
}

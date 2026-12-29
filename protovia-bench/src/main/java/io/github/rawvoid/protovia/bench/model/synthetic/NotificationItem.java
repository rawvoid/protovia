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

package io.github.rawvoid.protovia.bench.model.synthetic;

import io.github.rawvoid.protovia.annotation.ProtoField;
import io.github.rawvoid.protovia.annotation.ProtoMessage;
import io.github.rawvoid.protovia.annotation.ProtoOneof;

/**
 * Synthetic notification item exercising {@link ProtoOneof} across message, string, scalar, enum,
 * and unset variants followed by a trailing field.
 *
 * @author Rawvoid
 */
@ProtoMessage
public class NotificationItem {

    @ProtoField(number = 1)
    public int id;

    @ProtoField(number = 2)
    public String target;

    @ProtoOneof(name = "payload", value = {
        @ProtoOneof.Case(number = 3, of = AlertBody.class, name = "alert"),
        @ProtoOneof.Case(number = 4, of = WebhookBody.class, name = "webhook"),
        @ProtoOneof.Case(number = 5, of = String.class, name = "text"),
        @ProtoOneof.Case(number = 6, of = Integer.class, name = "numericCode"),
        @ProtoOneof.Case(number = 7, of = MetricState.class, name = "state")
    })
    public Object payload;

    @ProtoField(number = 8)
    public boolean acknowledged;

    public NotificationItem() {
    }

    public int getId() {
        return id;
    }

    public void setId(int id) {
        this.id = id;
    }

    public String getTarget() {
        return target;
    }

    public void setTarget(String target) {
        this.target = target;
    }

    public Object getPayload() {
        return payload;
    }

    public void setPayload(Object payload) {
        this.payload = payload;
    }

    public boolean isAcknowledged() {
        return acknowledged;
    }

    public void setAcknowledged(boolean acknowledged) {
        this.acknowledged = acknowledged;
    }
}

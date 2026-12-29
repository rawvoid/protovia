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

import io.github.rawvoid.protovia.ProtoAny;
import io.github.rawvoid.protovia.annotation.ProtoField;
import io.github.rawvoid.protovia.annotation.ProtoMessage;

import java.time.Duration;
import java.time.Instant;

/**
 * Synthetic event item exercising {@code Timestamp}, {@code Duration}, and {@code Any} WKTs.
 *
 * @author Rawvoid
 */
@ProtoMessage
public class EventRecord {

    @ProtoField(number = 1)
    public int seq;

    @ProtoField(number = 2)
    public String source;

    @ProtoField(number = 3)
    public Instant occurredAt;

    @ProtoField(number = 4)
    public Duration elapsed;

    @ProtoField(number = 5)
    public ProtoAny payload;

    public EventRecord() {
    }

    public int getSeq() {
        return seq;
    }

    public void setSeq(int seq) {
        this.seq = seq;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(Instant occurredAt) {
        this.occurredAt = occurredAt;
    }

    public Duration getElapsed() {
        return elapsed;
    }

    public void setElapsed(Duration elapsed) {
        this.elapsed = elapsed;
    }

    public ProtoAny getPayload() {
        return payload;
    }

    public void setPayload(ProtoAny payload) {
        this.payload = payload;
    }
}

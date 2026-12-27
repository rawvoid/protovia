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

import java.util.ArrayList;
import java.util.List;

/**
 * Synthetic page envelope model for mixed-locale feed JSON benchmarks.
 *
 * @author Rawvoid
 */
@ProtoMessage
public class FeedPage {

    @ProtoField(number = 1)
    public String pageId;

    @ProtoField(number = 2)
    public String cursor;

    @ProtoField(number = 3)
    public List<FeedCard> cards = new ArrayList<>();

    public FeedPage() {
    }

    public String getPageId() {
        return pageId;
    }

    public void setPageId(String pageId) {
        this.pageId = pageId;
    }

    public String getCursor() {
        return cursor;
    }

    public void setCursor(String cursor) {
        this.cursor = cursor;
    }

    public List<FeedCard> getCards() {
        return cards;
    }

    public void setCards(List<FeedCard> cards) {
        this.cards = cards;
    }
}

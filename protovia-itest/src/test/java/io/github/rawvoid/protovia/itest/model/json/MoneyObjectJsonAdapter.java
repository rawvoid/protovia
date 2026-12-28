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

import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.json.JsonAdapter;
import io.github.rawvoid.protovia.json.io.JsonReader;
import io.github.rawvoid.protovia.json.io.JsonWriter;

/**
 * Custom structured JSON adapter encoding {@link MoneyAmount} as a JSON object
 * {@code {"currency":"USD","minorUnits":"1299"}} (using {@link JsonWriter#writeInt64(long)},
 * which quotes int64 values per Proto3 JSON mapping).
 *
 * @author Rawvoid
 */
public final class MoneyObjectJsonAdapter implements JsonAdapter<MoneyAmount> {

    public static final MoneyObjectJsonAdapter INSTANCE = new MoneyObjectJsonAdapter();

    private MoneyObjectJsonAdapter() {
    }

    @Override
    public void writeTo(JsonWriter writer, MoneyAmount value) {
        String currency = value.currency();
        if (currency == null || currency.isEmpty()) {
            throw ProtoException.encodeError("invalid MoneyAmount currency for JSON object: " + currency);
        }
        writer.beginObject();
        writer.writeFieldName("currency");
        writer.writeString(currency);
        writer.writeFieldName("minorUnits");
        writer.writeInt64(value.minorUnits());
        writer.endObject();
    }

    @Override
    public MoneyAmount readFrom(JsonReader reader) {
        String currency = null;
        long minorUnits = 0L;
        boolean hasMinorUnits = false;

        reader.beginObject();
        while (reader.nextField()) {
            String field = reader.fieldName();
            switch (field) {
                case "currency" -> {
                    if (currency != null) {
                        throw ProtoException.decodeError("duplicate currency field in MoneyAmount JSON object");
                    }
                    currency = reader.readString();
                    if (currency.isEmpty()) {
                        throw ProtoException.decodeError("empty currency field in MoneyAmount JSON object");
                    }
                }
                case "minorUnits" -> {
                    if (hasMinorUnits) {
                        throw ProtoException.decodeError("duplicate minorUnits field in MoneyAmount JSON object");
                    }
                    minorUnits = reader.readInt64();
                    hasMinorUnits = true;
                }
                default -> throw ProtoException.decodeError("unknown field in MoneyAmount JSON object: " + field);
            }
        }
        reader.endObject();

        if (currency == null) {
            throw ProtoException.decodeError("missing currency field in MoneyAmount JSON object");
        }
        if (!hasMinorUnits) {
            throw ProtoException.decodeError("missing minorUnits field in MoneyAmount JSON object");
        }
        return new MoneyAmount(currency, minorUnits);
    }
}

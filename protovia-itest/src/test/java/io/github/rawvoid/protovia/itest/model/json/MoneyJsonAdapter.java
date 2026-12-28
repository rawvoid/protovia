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
import io.github.rawvoid.protovia.json.JsonStringAdapter;

/**
 * Custom JSON string adapter encoding {@link MoneyAmount} as {@code "CURRENCY:MINOR_UNITS"}.
 *
 * @author Rawvoid
 */
public final class MoneyJsonAdapter implements JsonStringAdapter<MoneyAmount> {

    public static final MoneyJsonAdapter INSTANCE = new MoneyJsonAdapter();

    private MoneyJsonAdapter() {
    }

    @Override
    public String toJsonString(MoneyAmount value) {
        String currency = value.currency();
        if (currency == null || currency.isEmpty() || currency.indexOf(':') >= 0) {
            throw ProtoException.encodeError("invalid MoneyAmount currency for JSON: " + currency);
        }
        return currency + ':' + value.minorUnits();
    }

    @Override
    public MoneyAmount fromJsonString(String value) {
        int sep = value.indexOf(':');
        if (sep <= 0 || sep == value.length() - 1 || value.indexOf(':', sep + 1) >= 0) {
            throw ProtoException.decodeError("invalid JSON MoneyAmount: " + value);
        }
        String currency = value.substring(0, sep);
        String units = value.substring(sep + 1);
        try {
            return new MoneyAmount(currency, Long.parseLong(units));
        } catch (NumberFormatException e) {
            throw ProtoException.decodeError("invalid JSON MoneyAmount minorUnits: " + value, e);
        }
    }
}

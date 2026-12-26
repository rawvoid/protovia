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
import io.github.rawvoid.protovia.ProtoType;
import io.github.rawvoid.protovia.annotation.ProtoScalar;
import io.github.rawvoid.protovia.codec.ProtoAdapter;

/**
 * Custom binary {@link ProtoAdapter} encoding {@link MoneyAmount} as {@code "CURRENCY|MINOR_UNITS"},
 * intentionally distinct from {@link MoneyJsonAdapter}'s {@code ":"} format to prove zero cross-talk.
 *
 * @author Rawvoid
 */
@ProtoScalar(ProtoType.STRING)
public final class MoneyProtoAdapter implements ProtoAdapter<MoneyAmount, String> {

    public static final MoneyProtoAdapter INSTANCE = new MoneyProtoAdapter();

    private MoneyProtoAdapter() {
    }

    @Override
    public String toWire(MoneyAmount value) {
        String currency = value.currency();
        if (currency == null || currency.isEmpty() || currency.indexOf('|') >= 0) {
            throw ProtoException.encodeError("invalid MoneyAmount currency for wire: " + currency);
        }
        return currency + '|' + value.minorUnits();
    }

    @Override
    public MoneyAmount fromWire(String wire) {
        int sep = wire.indexOf('|');
        if (sep <= 0 || sep == wire.length() - 1 || wire.indexOf('|', sep + 1) >= 0) {
            throw ProtoException.wireFormat("invalid wire MoneyAmount: " + wire);
        }
        String currency = wire.substring(0, sep);
        String units = wire.substring(sep + 1);
        try {
            return new MoneyAmount(currency, Long.parseLong(units));
        } catch (NumberFormatException e) {
            throw ProtoException.wireFormat("invalid wire MoneyAmount minorUnits: " + wire, e);
        }
    }
}

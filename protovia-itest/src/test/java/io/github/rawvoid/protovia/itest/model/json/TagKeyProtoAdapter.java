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
 * Custom binary {@link ProtoAdapter} encoding {@link TagKey} as {@code "namespace::key"},
 * intentionally distinct from {@link TagKeyJsonAdapter}'s {@code "/"} format to prove zero cross-talk.
 *
 * @author Rawvoid
 */
@ProtoScalar(ProtoType.STRING)
public final class TagKeyProtoAdapter implements ProtoAdapter<TagKey, String> {

    public static final TagKeyProtoAdapter INSTANCE = new TagKeyProtoAdapter();

    private TagKeyProtoAdapter() {
    }

    @Override
    public String toWire(TagKey value) {
        String ns = value.namespace();
        String key = value.key();
        if (ns == null || ns.isEmpty() || ns.contains("::")
            || key == null || key.isEmpty() || key.contains("::")) {
            throw ProtoException.encodeError("invalid TagKey for wire: " + value);
        }
        return ns + "::" + key;
    }

    @Override
    public TagKey fromWire(String wire) {
        int sep = wire.indexOf("::");
        if (sep <= 0 || sep + 2 >= wire.length() || wire.indexOf("::", sep + 2) >= 0) {
            throw ProtoException.wireFormat("invalid wire TagKey: " + wire);
        }
        return new TagKey(wire.substring(0, sep), wire.substring(sep + 2));
    }
}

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
 * Custom JSON string adapter encoding {@link TagKey} as {@code "namespace/key"}.
 *
 * @author Rawvoid
 */
public final class TagKeyJsonAdapter implements JsonStringAdapter<TagKey> {

    public static final TagKeyJsonAdapter INSTANCE = new TagKeyJsonAdapter();

    private TagKeyJsonAdapter() {
    }

    @Override
    public String toJsonString(TagKey value) {
        String ns = value.namespace();
        String key = value.key();
        if (ns == null || ns.isEmpty() || ns.indexOf('/') >= 0
            || key == null || key.isEmpty() || key.indexOf('/') >= 0) {
            throw ProtoException.encodeError("invalid TagKey for JSON: " + value);
        }
        return ns + '/' + key;
    }

    @Override
    public TagKey fromJsonString(String value) {
        int sep = value.indexOf('/');
        if (sep <= 0 || sep == value.length() - 1 || value.indexOf('/', sep + 1) >= 0) {
            throw ProtoException.decodeError("invalid JSON TagKey: " + value);
        }
        return new TagKey(value.substring(0, sep), value.substring(sep + 1));
    }
}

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

package io.github.rawvoid.protovia.wire;

import io.github.rawvoid.protovia.ProtoException;

/**
 * Package-private wire-layer exception factories delegating to
 * {@link ProtoException#decodeError(String)} so hot-path callers keep minimal bytecode size
 * without exposing binary wire helpers on {@link ProtoException}'s public API.
 *
 * @author Rawvoid
 */
final class WireExceptions {

    private WireExceptions() {
    }

    static ProtoException invalidTag(int tag) {
        return ProtoException.decodeError("invalid tag " + tag);
    }

    static ProtoException malformedVarint() {
        return ProtoException.decodeError("malformed varint");
    }

    static ProtoException truncatedVarint() {
        return ProtoException.decodeError("truncated varint");
    }

    static ProtoException truncated(int needed) {
        return ProtoException.decodeError("truncated message, needed " + needed + " bytes");
    }

    static ProtoException truncated(String detail) {
        return ProtoException.decodeError("truncated message: " + detail);
    }

    static ProtoException negativeSize() {
        return ProtoException.decodeError("negative length-delimited size");
    }
}

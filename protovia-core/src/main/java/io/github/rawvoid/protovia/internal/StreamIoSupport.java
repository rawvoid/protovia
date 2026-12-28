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

package io.github.rawvoid.protovia.internal;

import io.github.rawvoid.protovia.ProtoException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

/**
 * Shared bounded stream and non-heap {@link ByteBuffer} read helpers used by
 * {@code ProtoCodecOperations} and {@code JsonCodecOperations}.
 *
 * @implNote Internal cross-module runtime support; not a stable user API.
 * @author Rawvoid
 */
public final class StreamIoSupport {

    private static final byte[] EMPTY_BYTES = new byte[0];

    private StreamIoSupport() {
    }

    /**
     * Reads all remaining bytes from {@code in}, failing with {@link ProtoException.Kind#LIMIT_EXCEEDED}
     * if the input exceeds {@code max} bytes.
     *
     * @param in  source stream
     * @param max maximum allowed byte count
     * @return read bytes
     * @throws IOException if reading from {@code in} fails
     */
    public static byte[] readBounded(InputStream in, int max) throws IOException {
        if (max == Integer.MAX_VALUE) {
            return in.readAllBytes();
        }
        byte[] buf = in.readNBytes(max + 1);
        if (buf.length > max) {
            throw ProtoException.limitExceeded("input exceeds max message size " + max);
        }
        return buf;
    }

    /**
     * Copies remaining bytes from a non-heap {@link ByteBuffer} without mutating its position or
     * limit, rejecting inputs larger than {@code maxMessageSize}.
     *
     * @param buffer         source buffer
     * @param maxMessageSize maximum allowed byte count
     * @return copied bytes, or a shared empty array when {@code buffer.remaining() == 0}
     */
    public static byte[] readNonHeapBytes(ByteBuffer buffer, int maxMessageSize) {
        int remaining = buffer.remaining();
        if (remaining > maxMessageSize) {
            throw ProtoException.limitExceeded("message exceeds max size " + maxMessageSize);
        }
        if (remaining == 0) {
            return EMPTY_BYTES;
        }
        byte[] copy = new byte[remaining];
        buffer.get(buffer.position(), copy, 0, remaining);
        return copy;
    }
}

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

package io.github.rawvoid.protovia;

import io.github.rawvoid.protovia.wire.ProtoReader;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Package-level unit tests for {@link UnknownFields} internal capture and buffer overflow behavior.
 *
 * @author Rawvoid
 */
class UnknownFieldsInternalTest {

    @Test
    void rawBufferEnsureOverflowThrowsLimitExceeded() {
        UnknownFields.RawBuffer buffer = new UnknownFields.RawBuffer(16);
        ProtoException ex = assertThrows(ProtoException.class, () -> buffer.ensure(Integer.MAX_VALUE));
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED, ex.kind());
    }

    @Test
    void failedMergeLeavesSeededBuilderUnmodified() {
        ProtoReader validReader = ProtoReader.of(new byte[]{0x08, 0x2A});
        validReader.readTag();
        UnknownFields original = UnknownFields.builder().merge(validReader).build();

        // Invalid tag (field number 0 / never read)
        UnknownFields.Builder seededInvalid = UnknownFields.builder(original);
        ProtoReader fresh = ProtoReader.of(new byte[]{0x08, 0x01});
        assertThrows(ProtoException.class, () -> seededInvalid.merge(fresh));
        assertSame(original, seededInvalid.build());

        // Valid tag followed by truncated payload
        UnknownFields.Builder seededTruncated = UnknownFields.builder(original);
        ProtoReader truncated = ProtoReader.of(new byte[]{0x12, 0x05, 0x01, 0x02});
        truncated.readTag();
        assertThrows(ProtoException.class, () -> seededTruncated.merge(truncated));
        assertSame(original, seededTruncated.build());
    }
}

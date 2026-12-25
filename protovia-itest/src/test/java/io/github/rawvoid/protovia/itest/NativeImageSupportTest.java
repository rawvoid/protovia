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

package io.github.rawvoid.protovia.itest;

import io.github.rawvoid.protovia.ProtoAny;
import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.codec.ProtoCodec;
import io.github.rawvoid.protovia.itest.model.Address;
import io.github.rawvoid.protovia.itest.model.AddressProtoCodec;
import io.github.rawvoid.protovia.itest.model.Status;
import io.github.rawvoid.protovia.itest.model.User;
import io.github.rawvoid.protovia.itest.model.UserProtoCodec;
import io.github.rawvoid.protovia.itest.model.UserRecord;
import io.github.rawvoid.protovia.itest.model.UserRecordProtoCodec;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end verification of generated GraalVM Native Image metadata on the compiled classpath
 * and zero-reflection direct {@code ProtoCodec} entry points (without touching {@code Protovia} or
 * {@code CodecLookup}).
 *
 * @author Rawvoid
 */
class NativeImageSupportTest {

    @Test
    void generatedReflectConfigResourcesExistOnClasspath() throws Exception {
        assertReflectConfig(UserProtoCodec.class.getName());
        assertReflectConfig(AddressProtoCodec.class.getName());
        assertReflectConfig(PackagePrivateRoundTripTest$LocalPojoProtoCodec.class.getName());

        String enumPath = "META-INF/native-image/io.github.rawvoid.protovia/"
            + Status.class.getName().replace('.', '/') + "ProtoCodec/reflect-config.json";
        assertNull(getClass().getClassLoader().getResource(enumPath));
    }

    @Test
    void directGeneratedCodecRoundTripAcrossAllOperations() throws Exception {
        UserRecord original = new UserRecord(
            "Ada",
            36,
            new Address("Paris", "Rue"),
            List.of("native", "aot"),
            Map.of("k", 7),
            Status.ACTIVE,
            Optional.of(2));

        byte[] bytes = UserRecordProtoCodec.INSTANCE.toBytes(original);
        assertEquals(bytes.length, UserRecordProtoCodec.INSTANCE.computeSize(original));
        assertEquals(original, UserRecordProtoCodec.INSTANCE.fromBytes(bytes));

        ByteBuffer buf = ByteBuffer.wrap(bytes);
        assertEquals(original, UserRecordProtoCodec.INSTANCE.fromByteBuffer(buf));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        UserRecordProtoCodec.INSTANCE.writeDelimited(out, original);
        ByteArrayInputStream in = new ByteArrayInputStream(out.toByteArray());
        assertEquals(original, UserRecordProtoCodec.INSTANCE.readDelimited(in));
        assertNull(UserRecordProtoCodec.INSTANCE.readDelimited(in));

        ProtoAny packed = UserRecordProtoCodec.INSTANCE.pack(original);
        assertTrue(packed.is(UserRecordProtoCodec.INSTANCE));
        assertEquals(original, UserRecordProtoCodec.INSTANCE.unpack(packed));
        assertEquals(original, packed.unpack(UserRecordProtoCodec.INSTANCE));

        ProtoCodec<UserRecord> strict = UserRecordProtoCodec.INSTANCE.withLimits(4, 16);
        assertThrows(ProtoException.class, () -> strict.fromBytes(bytes));
        assertThrows(ProtoException.class, () -> strict.unpack(packed));

        // Mutable POJO merge via direct codec
        User pojo = new User();
        pojo.setName("Ada");
        pojo.setAge(36);
        User patch = new User();
        patch.setAge(37);
        byte[] patchBytes = UserProtoCodec.INSTANCE.toBytes(patch);
        User merged = UserProtoCodec.INSTANCE.mergeFrom(patchBytes, pojo);
        assertEquals("Ada", merged.getName());
        assertEquals(37, merged.getAge());

        // Package-private nested entity via direct codec
        PackagePrivateRoundTripTest.LocalRecord local = new PackagePrivateRoundTripTest.LocalRecord(
            "local", new PackagePrivateRoundTripTest.LocalImmutable(5, "v"));
        byte[] localBytes = PackagePrivateRoundTripTest$LocalRecordProtoCodec.INSTANCE.toBytes(local);
        assertEquals(local, PackagePrivateRoundTripTest$LocalRecordProtoCodec.INSTANCE.fromBytes(localBytes));
    }

    private void assertReflectConfig(String codecFqcn) throws Exception {
        String path = "META-INF/native-image/io.github.rawvoid.protovia/"
            + codecFqcn.replace('.', '/') + "/reflect-config.json";
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "missing classpath resource: " + path);
            String actual = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            String expected = """
                [
                  {
                    "condition": {
                      "typeReachable": "io.github.rawvoid.protovia.runtime.CodecLookup"
                    },
                    "name": "%s",
                    "fields": [
                      {
                        "name": "INSTANCE"
                      }
                    ]
                  }
                ]
                """.formatted(codecFqcn);
            assertEquals(expected, actual);
        }
    }
}

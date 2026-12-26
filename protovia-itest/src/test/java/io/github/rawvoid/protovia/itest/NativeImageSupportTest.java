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
import io.github.rawvoid.protovia.itest.model.Account;
import io.github.rawvoid.protovia.itest.model.AccountJsonCodec;
import io.github.rawvoid.protovia.itest.model.Address;
import io.github.rawvoid.protovia.itest.model.AddressJsonCodec;
import io.github.rawvoid.protovia.itest.model.AddressProtoCodec;
import io.github.rawvoid.protovia.itest.model.Status;
import io.github.rawvoid.protovia.itest.model.User;
import io.github.rawvoid.protovia.itest.model.UserJsonCodec;
import io.github.rawvoid.protovia.itest.model.UserProtoCodec;
import io.github.rawvoid.protovia.itest.model.UserRecord;
import io.github.rawvoid.protovia.itest.model.UserRecordJsonCodec;
import io.github.rawvoid.protovia.itest.model.UserRecordProtoCodec;
import io.github.rawvoid.protovia.json.JsonCodec;
import io.github.rawvoid.protovia.json.JsonOptions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end verification of generated GraalVM Native Image metadata on the compiled classpath
 * and zero-reflection direct {@code ProtoCodec} and {@code JsonCodec} entry points (without
 * touching {@code Protovia}, {@code CodecLookup}, {@code ProtoviaJson}, or {@code JsonCodecLookup}).
 *
 * @author Rawvoid
 */
class NativeImageSupportTest {

    private static final String PROTO_METADATA_ROOT = "META-INF/native-image/io.github.rawvoid.protovia/";
    private static final String PROTO_CONDITION_TYPE = "io.github.rawvoid.protovia.runtime.CodecLookup";
    private static final String JSON_METADATA_ROOT = "META-INF/native-image/io.github.rawvoid.protovia.json/";
    private static final String JSON_CONDITION_TYPE = "io.github.rawvoid.protovia.json.runtime.JsonCodecLookup";

    @Test
    void generatedReflectConfigResourcesExistOnClasspath() throws Exception {
        assertReflectConfig(PROTO_METADATA_ROOT, PROTO_CONDITION_TYPE, UserProtoCodec.class.getName());
        assertReflectConfig(PROTO_METADATA_ROOT, PROTO_CONDITION_TYPE, AddressProtoCodec.class.getName());
        assertReflectConfig(
            PROTO_METADATA_ROOT,
            PROTO_CONDITION_TYPE,
            PackagePrivateRoundTripTest$LocalPojoProtoCodec.class.getName());

        String enumPath = PROTO_METADATA_ROOT
            + Status.class.getName().replace('.', '/') + "ProtoCodec/reflect-config.json";
        assertNull(getClass().getClassLoader().getResource(enumPath));
    }

    @Test
    void generatedJsonReflectConfigResourcesExistOnClasspath() throws Exception {
        assertReflectConfig(JSON_METADATA_ROOT, JSON_CONDITION_TYPE, UserJsonCodec.class.getName());
        assertReflectConfig(JSON_METADATA_ROOT, JSON_CONDITION_TYPE, AddressJsonCodec.class.getName());
        assertReflectConfig(
            JSON_METADATA_ROOT,
            JSON_CONDITION_TYPE,
            PackagePrivateRoundTripTest$LocalPojoJsonCodec.class.getName());

        String enumPath = JSON_METADATA_ROOT
            + Status.class.getName().replace('.', '/') + "JsonCodec/reflect-config.json";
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

    @Test
    void directGeneratedJsonCodecRoundTripAcrossAllOperations() throws Exception {
        UserRecord original = new UserRecord(
            "Ada",
            36,
            new Address("Paris", "Rue"),
            List.of("native", "aot"),
            Map.of("k", 7),
            Status.ACTIVE,
            Optional.of(2));

        String json = UserRecordJsonCodec.INSTANCE.toJson(original);
        assertEquals(original, UserRecordJsonCodec.INSTANCE.fromJson(json));

        byte[] utf8 = UserRecordJsonCodec.INSTANCE.toUtf8Bytes(original);
        assertEquals(original, UserRecordJsonCodec.INSTANCE.fromUtf8Bytes(utf8));

        byte[] padded = new byte[utf8.length + 5];
        padded[0] = '!';
        padded[1] = '!';
        padded[2] = '!';
        System.arraycopy(utf8, 0, padded, 3, utf8.length);
        padded[padded.length - 2] = '!';
        padded[padded.length - 1] = '!';
        assertEquals(original, UserRecordJsonCodec.INSTANCE.fromUtf8Bytes(padded, 3, utf8.length));

        ByteBuffer heapBuf = ByteBuffer.wrap(padded, 3, utf8.length);
        assertEquals(original, UserRecordJsonCodec.INSTANCE.fromByteBuffer(heapBuf));
        assertEquals(3, heapBuf.position());
        assertEquals(3 + utf8.length, heapBuf.limit());

        ByteBuffer directBuf = ByteBuffer.allocateDirect(utf8.length);
        directBuf.put(utf8).flip();
        assertEquals(original, UserRecordJsonCodec.INSTANCE.fromByteBuffer(directBuf));
        assertEquals(0, directBuf.position());
        assertEquals(utf8.length, directBuf.limit());

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        UserRecordJsonCodec.INSTANCE.write(out, original);
        ByteArrayInputStream in = new ByteArrayInputStream(out.toByteArray());
        assertEquals(original, UserRecordJsonCodec.INSTANCE.read(in));

        JsonOptions formattedOptions = JsonOptions.builder()
            .preservingProtoFieldNames(true)
            .prettyPrint(true)
            .build();
        JsonCodec<UserRecord> formattedUser = UserRecordJsonCodec.INSTANCE.withOptions(formattedOptions);
        String prettyUser = formattedUser.toJson(original);
        assertTrue(prettyUser.contains("\n"));
        assertEquals(original, formattedUser.fromJson(prettyUser));

        Account account = new Account();
        account.id = 42L;
        account.createdAt = Instant.ofEpochMilli(1_700_000_000_123L);
        account.name = "Ada";
        JsonCodec<Account> formattedAccount = AccountJsonCodec.INSTANCE.withOptions(formattedOptions);
        String prettyAccount = formattedAccount.toJson(account);
        assertTrue(prettyAccount.contains("\n"));
        assertTrue(prettyAccount.contains("\"created_at\":"));
        assertFalse(prettyAccount.contains("\"createdAt\":"));
        Account accountBack = formattedAccount.fromJson(prettyAccount);
        assertEquals(account.id, accountBack.id);
        assertEquals(account.createdAt, accountBack.createdAt);
        assertEquals(account.name, accountBack.name);

        JsonCodec<UserRecord> strict = UserRecordJsonCodec.INSTANCE.withOptions(
            JsonOptions.builder().limits(4, 16).build());
        ProtoException fromJsonEx = assertThrows(ProtoException.class, () -> strict.fromJson(json));
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED, fromJsonEx.kind());
        ProtoException fromUtf8Ex = assertThrows(ProtoException.class, () -> strict.fromUtf8Bytes(utf8));
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED, fromUtf8Ex.kind());

        // Mutable Lombok POJO via direct codec
        User pojo = User.builder()
            .name("Ada")
            .age(36)
            .score(-99L)
            .tags(List.of("native", "json"))
            .address(new Address("Paris", "Rue"))
            .scores(Map.of("k", 7))
            .status(Status.ACTIVE)
            .level(2)
            .ranks(List.of(1, 3))
            .unpacked(List.of(4, 5))
            .payload(new byte[]{1, 2, 3})
            .build();
        assertEquals(pojo, UserJsonCodec.INSTANCE.fromJson(UserJsonCodec.INSTANCE.toJson(pojo)));

        // Package-private nested entity via direct codec
        PackagePrivateRoundTripTest.LocalRecord local = new PackagePrivateRoundTripTest.LocalRecord(
            "local", new PackagePrivateRoundTripTest.LocalImmutable(5, "v"));
        String localJson = PackagePrivateRoundTripTest$LocalRecordJsonCodec.INSTANCE.toJson(local);
        assertEquals(local, PackagePrivateRoundTripTest$LocalRecordJsonCodec.INSTANCE.fromJson(localJson));
    }

    private void assertReflectConfig(String root, String conditionType, String codecFqcn) throws Exception {
        String path = root + codecFqcn.replace('.', '/') + "/reflect-config.json";
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "missing classpath resource: " + path);
            String actual = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            String expected = """
                [
                  {
                    "condition": {
                      "typeReachable": "%s"
                    },
                    "name": "%s",
                    "fields": [
                      {
                        "name": "INSTANCE"
                      }
                    ]
                  }
                ]
                """.formatted(conditionType, codecFqcn);
            assertEquals(expected, actual);
        }
    }
}

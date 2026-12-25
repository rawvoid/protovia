# Runtime Guide

← [Back to README](../README.md)

This guide covers the complete `Protovia` facade API, `ProtoAny`, proto3 `mergeFrom` semantics, `Protovia.register` / `unregister` scope, safety limits, GraalVM Native Image, and JPMS / SPI compatibility.

## `Protovia` API

```java
Protovia.toBytes(message);
Protovia.fromBytes(bytes, User.class);
Protovia.fromBytes(bytes, offset, length, User.class);
Protovia.toByteBuffer(message);
Protovia.fromByteBuffer(byteBuffer, User.class);      // zero-copy for heap buffers; position/limit unchanged
Protovia.mergeFrom(bytes, existingUser);              // proto3 merge (mutates POJO / returns new record)
Protovia.mergeFrom(byteBuffer, existingUser);         // zero-copy for heap buffers; position/limit unchanged
Protovia.mergeFrom(inputStream, existingUser);
Protovia.write(outputStream, message);
Protovia.read(inputStream, User.class);
Protovia.writeDelimited(outputStream, message);       // varint32 length-prefixed framing
Protovia.readDelimited(inputStream, User.class);      // returns null on clean EOF
Protovia.sizeOf(message);
Protovia.codec(User.class);
Protovia.register(User.class, handWrittenCodec);      // top-level lookup override
Protovia.unregister(User.class);                      // remove override and restore default lookup

// Zero-reflection direct codec overloads (available on all Protovia operations)
Protovia.toBytes(user, UserProtoCodec.INSTANCE);
Protovia.fromBytes(bytes, UserProtoCodec.INSTANCE);

ProtoAny packed = Protovia.pack(user);                // type.googleapis.com/<protoFullName>
User back = Protovia.unpack(packed, User.class);
boolean matches = Protovia.is(packed, User.class);
User boundedAny = packed.unpack(UserProtoCodec.INSTANCE, 1024 * 1024, 32);
```

### `ProtoAny` notes

- `pack` builds `type_url` from `@ProtoMessage(packageName, name)`, not the Java FQCN. Blank `packageName` defaults to the Java package (`demo.User` → `type.googleapis.com/demo.User`).
- `ProtoAny` packs messages (`Integer` stays scalar `int32`; use `wkt.Int32Value` when you need a wrapper message).
- For isolated per-call limits when unpacking, use `packed.unpack(codec, maxMessageSize, maxDepth)`.

## Merge Semantics (`mergeFrom`)

`Protovia.mergeFrom` follows official proto3 merge rules. Mutable POJOs are updated in place and returned; records and immutable classes return a new merged instance.

| Field kind | Merge behavior |
|---|---|
| Scalar / enum / `optional` (`Optional<T>`) | Incoming wire value overwrites existing value (absent wire fields keep existing value) |
| Repeated (`List` / `Set` / `Collection` / array) | Incoming elements append to existing elements |
| `Map<K, V>` | Separate wire entries replace per key (`put`); duplicate value tags within a single wire entry merge message values |
| Nested `@ProtoMessage` | Recursive field-level merge into the existing sub-message |
| `oneof` | Incoming message case matching the current branch merges recursively; any other branch replaces the whole oneof |
| `@ProtoUnknown UnknownFields` | Appends newly captured fields; strips overwritten singular/oneof unknown enum entries |
| Well-known types (`Timestamp`, `Duration`, `ProtoAny`, wrappers) | Field-level merge (an empty wire payload does not wipe existing fields) |
| Adapted fields | Follow the corresponding scalar, repeated, map, or oneof merge rule |

## `Protovia.register(...)` / `unregister(...)` Scope

`Protovia.register(type, codec)` overrides top-level `Protovia.*` lookups (including `Protovia.unpack`). `Protovia.unregister(type)` removes the override and restores default lookup.

Generated codecs invoke child `XxxProtoCodec.INSTANCE` directly for static dispatch, so registering an override for a nested child type does not intercept generated parent codecs. To customize a nested type, replace the parent codec, invoke a custom codec at the call site, or use a `ProtoAdapter`.

## Safety Limits

Default limits are **64 MiB** per message and nesting depth **100**.

- Adjust process-wide defaults at startup via `Protovia.setMaxMessageSize(int)` and `Protovia.setMaxDepth(int)`.
- For isolated per-call limits without changing process-wide defaults, construct `ProtoReader.of(data, offset, length, maxMessageSize, maxDepth)` directly with `ProtoCodec.readFrom` / `mergeFrom`, or use `ProtoAny.unpack(codec, maxMessageSize, maxDepth)`.

## GraalVM Native Image

Protovia works out of the box with GraalVM Native Image (JDK 21+):

- **Zero-config convention API (`Protovia.fromBytes(bytes, User.class)`):** For each `@ProtoMessage`, the processor emits an Isolating-APT-safe `META-INF/native-image/io.github.rawvoid.protovia/<pkg>/<CodecSimpleName>/reflect-config.json` into `CLASS_OUTPUT`. Each file registers only the generated `*ProtoCodec` class and its `INSTANCE` field (never the entity class) and is guarded by `"condition": { "typeReachable": "io.github.rawvoid.protovia.runtime.CodecLookup" }`. Pass `-Aprotovia.nativeMetadata=false` to disable emitting these files.
- **Zero-reflection direct codec API:** Every `Protovia.*` operation also accepts a `ProtoCodec<T>` directly as the last argument (`Protovia.toBytes(user, UserProtoCodec.INSTANCE)`, `Protovia.fromBytes(bytes, UserProtoCodec.INSTANCE)`, `Protovia.readDelimited(in, UserProtoCodec.INSTANCE)`, `Protovia.pack(user, UserProtoCodec.INSTANCE)`, etc.). When an application uses only direct codec overloads, `CodecLookup` is unreachable and GraalVM tree-shakes all reflection metadata and unused codecs completely.

## JPMS & SPI Compatibility

- `protovia-core` declares `Automatic-Module-Name: io.github.rawvoid.protovia`.
- `protovia-processor` declares `Automatic-Module-Name: io.github.rawvoid.protovia.processor`.
- Generated codecs call runtime SPI helpers (`io.github.rawvoid.protovia.runtime.ProtoMaps`, `io.github.rawvoid.protovia.collect.ProtoLists`, `io.github.rawvoid.protovia.wire.SizeCache`), so `protovia-core` and `protovia-processor` must be kept on **matching versions**.

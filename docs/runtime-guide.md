# Runtime Guide

← [Back to README](../README.md)

This guide covers the `ProtoCodec<T>` primary API, the `Protovia` convenience facade, `ProtoLimits`, `ProtoAny`, proto3 `mergeFrom` semantics, `IOException` vs. `ProtoException` separation, fallback `register` / `unregister` rules, GraalVM Native Image, and JPMS / SPI compatibility.

## `ProtoCodec<T>` API (Primary, Zero-Reflection Path)

Calling methods directly on generated codecs (e.g. `UserProtoCodec.INSTANCE`) bypasses `Protovia` and `CodecLookup` completely, enabling static dispatch, strong typing, per-trust-domain safety limits, and full tree-shaking under GraalVM Native Image.

```java
ProtoCodec<User> codec = UserProtoCodec.INSTANCE;

int size = codec.computeSize(user);
byte[] bytes = codec.toBytes(user);
User back = codec.fromBytes(bytes);
User slice = codec.fromBytes(bytes, offset, length);
User fromBuf = codec.fromByteBuffer(byteBuffer);       // zero-copy for heap buffers; position/limit unchanged
User merged = codec.mergeFrom(bytes, existingUser);    // mutates POJO / returns new record
User mergedSlice = codec.mergeFrom(bytes, offset, length, existingUser);
User mergedBuf = codec.mergeFrom(byteBuffer, existingUser);
User mergedStream = codec.mergeFrom(inputStream, existingUser); // throws IOException
codec.write(outputStream, user);                       // throws IOException
User fromStream = codec.read(inputStream);             // throws IOException
codec.writeDelimited(outputStream, user);              // varint32 length-prefixed framing; throws IOException
User framed = codec.readDelimited(inputStream);        // null on clean EOF; throws IOException

ProtoAny packed = codec.pack(user);                    // type.googleapis.com/<protoFullName>
ProtoAny customUrl = codec.pack(user, "type.example.com");
boolean matches = packed.is(codec);
User unpacked = codec.unpack(packed);                  // equivalent to packed.unpack(codec)
```

For `ByteBuffer` output, use `ByteBuffer.wrap(codec.toBytes(user))`.

## `Protovia` Static Facade (`Class<T>` Lookup)

`Protovia` provides a compact `Class<T>` convenience facade backed by `CodecLookup`. Each operation uses the resolved codec's `limits()` (`ProtoLimits.DEFAULT` for all built-in and generated codecs, or custom limits if a fallback codec is registered via `Protovia.register(ThirdParty.class, codec.withLimits(...))`).

```java
Protovia.computeSize(user);
Protovia.toBytes(user);
Protovia.fromBytes(bytes, User.class);
Protovia.fromBytes(bytes, offset, length, User.class);
Protovia.fromByteBuffer(byteBuffer, User.class);
Protovia.mergeFrom(bytes, existingUser);
Protovia.mergeFrom(bytes, offset, length, existingUser);
Protovia.mergeFrom(byteBuffer, existingUser);
Protovia.mergeFrom(inputStream, existingUser);         // throws IOException
Protovia.write(outputStream, user);                    // throws IOException
Protovia.read(inputStream, User.class);                // throws IOException
Protovia.writeDelimited(outputStream, user);           // throws IOException
Protovia.readDelimited(inputStream, User.class);       // throws IOException
Protovia.pack(user);
Protovia.pack(user, "type.example.com");
Protovia.unpack(packed, User.class);
Protovia.codec(User.class);                            // returns ProtoCodec<User> for withLimits / direct reuse
Protovia.register(ThirdParty.class, thirdPartyCodec);  // fallback for unannotated types only
Protovia.unregister(ThirdParty.class);
```

## Safety Limits (`ProtoLimits` & `withLimits`)

Default limits are **64 MiB** per message (`ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE`) and nesting depth **100** (`ProtoLimits.DEFAULT_MAX_DEPTH`), exposed as `ProtoLimits.DEFAULT`.

There are no global mutable limit setters. Apply isolated limits per trust domain via `ProtoCodec.withLimits(...)`:

```java
ProtoLimits gatewayLimits = ProtoLimits.of(1024 * 1024, 32);
// Or tweak a single dimension from DEFAULT:
ProtoLimits smallPayload = ProtoLimits.DEFAULT.withMaxMessageSize(1024 * 1024);
ProtoLimits shallowDepth = smallPayload.withMaxDepth(32);

ProtoCodec<User> strict = UserProtoCodec.INSTANCE.withLimits(gatewayLimits);
// Or inline:
ProtoCodec<User> inline = UserProtoCodec.INSTANCE.withLimits(1024 * 1024, 32);

User u = strict.fromBytes(untrustedBytes);
User a = strict.unpack(any);          // equivalent to any.unpack(strict)
User s = strict.readDelimited(in);
```

- `withLimits` returns a lightweight non-nesting wrapper forwarding the core metadata and wire hooks (`type()`, `protoFullName()`, `computeSize`, `writeTo`, `readFrom`, `mergeFrom`). `ProtoCodec` is an `abstract class` with `final` limit and convenience methods so subclasses cannot bypass `withLimits(...)`.
- Calling `withLimits` with the current limits returns `this`; resetting back to the codec's own `limits()` (`ProtoLimits.DEFAULT` for built-in and generated codecs) unwraps back to the original codec.
- Nested messages decoded via `ProtoReader.readMessage(childCodec)` automatically inherit the outer reader's limits and depth.
- For low-level direct reader construction, use `ProtoReader.of(data, limits)` or `ProtoReader.of(data, offset, length, limits)`.

## Stream Error Handling (`IOException` vs. `ProtoException`)

- Stream operations (`read`, `write`, `readDelimited`, `writeDelimited`, `mergeFrom(InputStream, ...)`) declare `throws IOException` so underlying transport failures (e.g. socket reset, timeout, or stream I/O errors) propagate directly as `IOException`.
- Malformed wire data, truncated varints/bodies, negative sizes, and limit violations throw unchecked `ProtoException` with a non-null `kind()` (`DECODE_ERROR`, `LIMIT_EXCEEDED`, `TYPE_MISMATCH`, `CODEC_NOT_FOUND`, `ENCODE_ERROR`, or `OTHER`).
- Programming argument errors (`ProtoReader` bad slices, `ProtoWriter.of(negative)`, and pre-tag nulls on `ProtoWriter`) throw standard JDK exceptions (`NullPointerException`, `IndexOutOfBoundsException`, `IllegalArgumentException`).
- `byte[]`, `ByteBuffer`, and `ProtoAny` operations remain completely unchecked (throwing `ProtoException` or standard JDK argument exceptions, never `IOException`).

## `ProtoAny` Notes

- `pack` builds `type_url` from `@ProtoMessage(packageName, name)`, not the Java FQCN. Blank `packageName` defaults to the Java package (`demo.User` → `type.googleapis.com/demo.User`).
- Hand-written codecs that do not override `ProtoCodec.protoFullName()` default to `<javaPackage>.<simpleName>` (using `Class#getPackageName()`, or `<simpleName>` in the unnamed package).
- `ProtoAny` packs messages (`Integer` stays scalar `int32`; use `wkt.Int32Value` when you need a wrapper message).
- Use `any.asReadOnlyByteBuffer()` for a zero-copy read-only `ByteBuffer` view of the payload.
- Check types with `any.is(UserProtoCodec.INSTANCE)`, `any.is(Protovia.codec(User.class))`, or `any.is("example.v1.User")`.
- Unpack with limits via `codec.withLimits(maxSize, maxDepth).unpack(any)` or `any.unpack(codec.withLimits(maxSize, maxDepth))`.

## Merge Semantics (`mergeFrom`)

`mergeFrom` follows official proto3 merge rules. Mutable POJOs are updated in place and returned; records and immutable classes return a new merged instance — always assign the return value.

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

Hand-written codecs that do not override `ProtoCodec.mergeFrom(ProtoReader, T)` throw `UnsupportedOperationException` rather than silently overwriting `existing`.

## `Protovia.register(...)` / `unregister(...)` Contract

`Protovia.register(type, codec)` is strictly for registering **fallback codecs for unannotated third-party types** that have no built-in well-known or compile-time generated codec.

- Attempting to register a codec for a built-in well-known type (`Instant`, `Duration`, `ProtoAny`, wrappers) or a type with a generated `*ProtoCodec` throws `IllegalArgumentException`, preventing any mismatch between top-level lookup and statically dispatched nested calls.
- `Protovia.unregister(type)` removes a previously registered custom fallback codec (useful for teardown or tests).
- For testing with alternate codec implementations, inject `ProtoCodec<T>` directly instead of mutating global lookup state.

## `UnknownFields`

When a message declares `@ProtoUnknown UnknownFields`:

- Call `UnknownFields.builder()` / `UnknownFields.builder(existing)` to accumulate captured fields, and `unknownFields.toByteArray()` to obtain a defensive copy of the raw captured protobuf bytes (empty returns a shared empty array).
- `UnknownFields` exposes no generated-code SPI methods; filtered sizing/writing for overwritten unknown enums lives in `io.github.rawvoid.protovia.runtime.UnknownFieldsSupport`. Generated-code wire SPI helpers live on `io.github.rawvoid.protovia.wire.WireSpi` and `io.github.rawvoid.protovia.wire.SizeCache`, keeping `ProtoReader` and `ProtoWriter` strictly user-facing.

## GraalVM Native Image

Protovia works out of the box with GraalVM Native Image (JDK 21+):

- **Zero-reflection direct codec API (`UserProtoCodec.INSTANCE.*`):** Never references `Protovia` or `CodecLookup`, allowing GraalVM to tree-shake all reflection metadata and unused codecs completely.
- **Zero-config convention API (`Protovia.fromBytes(bytes, User.class)`):** For each `@ProtoMessage`, the processor emits an Isolating-APT-safe `META-INF/native-image/io.github.rawvoid.protovia/<pkg>/<CodecSimpleName>/reflect-config.json` into `CLASS_OUTPUT`. Each file registers only the generated `*ProtoCodec` class and its `INSTANCE` field (never the entity class) and is guarded by `"condition": { "typeReachable": "io.github.rawvoid.protovia.CodecLookup" }`. Pass `-Aprotovia.nativeMetadata=false` to disable emitting these files.

## JPMS & SPI Compatibility

- `protovia-core` declares `Automatic-Module-Name: io.github.rawvoid.protovia`.
- `protovia-processor` declares `Automatic-Module-Name: io.github.rawvoid.protovia.processor`.
- Generated codecs call runtime SPI helpers (`io.github.rawvoid.protovia.runtime.GeneratedProtoCodec`, `io.github.rawvoid.protovia.wire.WireSpi`, `io.github.rawvoid.protovia.wire.PackedWire`, `io.github.rawvoid.protovia.wire.SizeCache`, `io.github.rawvoid.protovia.runtime.ProtoMaps`, `io.github.rawvoid.protovia.runtime.ProtoLists`, `io.github.rawvoid.protovia.runtime.UnknownFieldsSupport`), so `protovia-core` and `protovia-processor` must be kept on **matching versions**.
- Low-level wire helpers follow consistent naming: `WireType.wireType(tag)` (mirroring `WireType.fieldNumber(tag)` and `ProtoReader.wireType()`), and `CodedSize.*NoTag(...)` for all tagless scalar sizes (so every non-`NoTag` method takes `int fieldNumber` first; `CodedSize.float32(int fieldNumber)` / `float64(int fieldNumber)` keep their names). Built-in binary WKT codecs use the `*ProtoCodec` suffix (`TimestampProtoCodec`, `DurationProtoCodec`, `AnyProtoCodec`, `WrapperProtoCodecs`).

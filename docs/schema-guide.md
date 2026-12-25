# Schema Guide

← [Back to README](../README.md)

This guide covers Protovia's type mapping, entity modeling rules, presence and collection mutability semantics, mixin inheritance, `oneof`, enums, unknown fields, deterministic maps, `.proto` export, and `@ProtoReserved`.

## Type Mapping

| Java | Default proto | Override with `ProtoType` / attributes |
|---|---|---|
| `int` / `Integer` | `int32` | `UINT32`, `SINT32`, `FIXED32`, `SFIXED32` |
| `long` / `Long` | `int64` | `UINT64`, `SINT64`, `FIXED64`, `SFIXED64` |
| `float` / `Float` | `float` | |
| `double` / `Double` | `double` | |
| `boolean` / `Boolean` | `bool` | |
| `String` | `string` | |
| `byte[]`, `ByteBuffer` | `bytes` | |
| `@ProtoEnum` enum | `enum` | |
| `@ProtoMessage` type | `message` | |
| `@ProtoOneof` field (cases listed on the field) | `oneof` (cases flatten onto parent) | |
| `java.time.Instant` | `google.protobuf.Timestamp` | |
| `java.time.Duration` | `google.protobuf.Duration` | |
| `ProtoAny` | `google.protobuf.Any` | |
| `wkt.Int32Value` and the other 8 wrappers | wrapper messages | |
| adapted `J` via `@ProtoField(adapter)` / `@ProtoUseAdapters` | proto scalar of the adapter | |
| `List` / `Set` / `Collection` / array (not `byte[]`) | `repeated` | `packed` (default `true` for packable scalars & enums) |
| `Map<K, V>` | `map` | `keyType` / `valueType`, `keyAdapter` / `valueAdapter` |
| `Optional<T>` | proto3 `optional T` | |

- Map keys must be integral, `bool`, or `string` (or adapted to one of those wire types).
- Field numbers are **required** (`[1, 536870911]`, excluding `[19000, 19999]`) and must stay stable.
- Supported containers include concrete mutable collections/maps with an accessible no-arg constructor (`ArrayList`, `LinkedList`, `HashSet`, `TreeSet`, `HashMap`, `LinkedHashMap`, `TreeMap`, `*ArrayList`, …), sorted/concurrent interfaces (`SortedSet`, `NavigableSet`, `SortedMap`, `NavigableMap`, `ConcurrentMap`, `ConcurrentNavigableMap`), `byte[][]` (`repeated bytes`), `Map<K, ByteBuffer>`, and `Optional<byte[]>` / `@ProtoField(optional = true) byte[]`.

## Entity Rules

`@ProtoMessage` types must belong to a named Java package (the default/unnamed package is rejected).

### POJO (mutable)

- Accessible no-arg constructor (public or package-private).
- Each `@ProtoField` needs an accessible JavaBean getter + setter, or a non-final accessible field.
- Unannotated members are ignored.
- Preferred over implicit `builder()` / all-args constructors when both exist (explicit `@ProtoCreator` and `@ProtoBuilder` still take precedence).

### Immutable class

- Accessible getters (or accessible fields) for encode.
- Decode uses one accessible construction path, chosen in this order:
  1. `@ProtoCreator` constructor or static factory
  2. `@ProtoBuilder` (non-standard `builder()` / setter names)
  3. `builder()` + `build()` + a setter per proto member (Lombok `@Builder` / `@SuperBuilder`, handwritten)
  4. Accessible all-args constructor or static factory whose parameters match proto members (without `-parameters`, positional binding requires unambiguous parameter types)
- Generated codecs live in the entity's own package, so package-private entities, fields, getters/setters, constructors, factories, and builders work directly (`private` members remain inaccessible).
- `mergeFrom` returns a new instance.

### Record

- Annotate components (or accessors).
- Decode uses the canonical constructor.

## Presence & Collection Mutability

### Generated codec behavior

Generated codecs:

- precompute serialized size, then write into an exact-size buffer
- skip proto3 default values (`0`, `false`, `""`, empty bytes / lists / maps)
- write proto3 `optional` (and `Optional<T>`) even when the value is default
- read both packed and unpacked repeated scalars
- decode a repeated / map field absent from the wire as an empty collection, never `null` (array-typed repeated fields stay `null`)
- skip unknown fields (or capture and write them back via `@ProtoUnknown UnknownFields`)

### Presence rules

- **Primitive**: always "set"; `0` / `false` are omitted.
- **Reference**: `null` is omitted; empty string / empty bytes / boxed `0` are omitted unless `optional = true`.
- **`optional = true`**: requires a reference type (boxed primitive, `String`, `byte[]`, `ByteBuffer`, enum, message, adapted type) or `Optional<T>`, not a primitive (`Optional<byte[]>` and `@ProtoField(optional = true) byte[]` are both supported).

### Decoded collections are mutable

A repeated / map field is decoded into a mutable implementation chosen for the declared type:

- `List` / `Collection` → `ArrayList` (or `protovia-core`'s specialized primitive `*ArrayList` for repeated primitive scalars)
- `Set` → `LinkedHashSet`
- `SortedSet` / `NavigableSet` → `TreeSet`
- `Map` → `LinkedHashMap`
- `SortedMap` / `NavigableMap` → `TreeMap`
- `ConcurrentMap` / `ConcurrentNavigableMap` → `ConcurrentHashMap` / `ConcurrentSkipListMap`
- Declared concrete mutable type (`ArrayList`, `LinkedList`, `HashSet`, `TreeSet`, `HashMap`, `LinkedHashMap`, `TreeMap`, `*ArrayList`, …) → instantiated directly when it exposes an accessible no-arg constructor

The entity owns the decoded collection. This differs from `protobuf-java`, where `Message` getters return read-only collections and all mutation goes through a `Builder`. Protovia decodes into user-owned entities, so modifying a decoded collection in place is valid. If you need a frozen collection, copy or wrap it in the model itself — for example in a record compact constructor (`tags = List.copyOf(tags)`), a setter, or with `Collections.unmodifiableList(...)`.

## Inheritance (Mixin Superclasses)

- A concrete `@ProtoMessage` class may extend a non-message class or abstract class. Superclass `@ProtoField` / `@ProtoOneof` / `@ProtoUnknown` members are merged into the leaf codec as one flat proto3 message.
- The superclass must **not** be `@ProtoMessage`. No codec is generated for it; this is not wire polymorphism.
- Duplicate field numbers, proto export names, or Java property names across the hierarchy fail compilation. There is no override and no same-name coexistence.
- Inherited members must be accessible from the leaf's package: same-package mixins may use package-private, `protected`, or `public` fields/getters/setters; cross-package mixins need `public` getters (and `public` setters when mutable) or a `public` field on a `public` superclass. An immutable leaf must bind inherited properties on its constructor, factory, or builder.
- Generic bases work when the leaf binds the type arguments (`class UserPage extends PageResult<User> {}`). Raw / wildcard superclasses fail.
- Prefer numbers 1–15 on shared bases, 16+ on leaves. If you change only annotations on a superclass and the leaf codec does not rebuild, clean rebuild (Isolating APT).

## `oneof`

Declare a proto3 `oneof` by placing `@ProtoOneof` on a field, JavaBean getter, or record component. The oneof group itself has no field number; each `@ProtoOneof.Case(number, of)` assigns a field number on the parent message. `sealed` is optional and is not consulted by the processor.

### Polymorphic record wrappers (recommended)

```java
@ProtoMessage
public class Contact {
  @ProtoField(number = 1)
  private String name;

  @ProtoOneof({
    @ProtoOneof.Case(number = 10, of = Email.class),
    @ProtoOneof.Case(number = 11, of = Home.class)
  })
  private Target target;
  // getters / setters
}

public interface Target {} // sealed is optional

public record Email(String value) implements Target {}
public record Home(Address address) implements Target {}
```

Wire & `.proto` equivalent:

```protobuf
message Contact {
  string name = 1;
  oneof target {
    string email = 10;
    Address address = 11;
  }
}
```

- A 1-component record without `@ProtoMessage` (like `Email(String value)`) flattens directly to its payload wire type (`string`) with no extra message envelope.
- A 0-component record (`record Ping() {}`) encodes as an empty message and exports as a nested `message Ping {}` in the parent `.proto`.
- A case type that is itself `@ProtoMessage` (class or record, including multi-component) encodes as a nested sub-message directly on that instance (`readMessage` / `writeTo`).
- An unmatched non-null runtime value throws `ProtoException` during `computeSize` / `writeTo`.

### Naked scalar / message cases

Use raw types directly without wrapper records via a common supertype such as `Object`:

```java
@ProtoMessage
public class Bag {
  @ProtoOneof({
    @ProtoOneof.Case(number = 10, of = String.class, name = "text"),
    @ProtoOneof.Case(number = 11, of = Address.class)
  })
  private Object data;
}
```

Naked `String` and `byte[]` default to proto names `string` / `bytes`, which are keywords — set `name` to override.

### Case-level type & adapter overrides

```java
@ProtoOneof({
  @ProtoOneof.Case(number = 10, of = Count.class, type = ProtoType.SINT32),
  @ProtoOneof.Case(number = 11, of = Born.class, adapter = LocalDateEpochDayAdapter.class)
})
private Event event;
```

## Enums

- Mark the enum type with `@ProtoEnum` and every constant with `@ProtoEnumValue(n)`.
- A `0` value is required (proto3).
- **Proto constant names**: Java stays `Status.ACTIVE` (or `Active` / `unknown`). The generated `.proto` prefixes every constant with the enum type name and snake-cases the suffix to `UPPER_SNAKE_CASE` (`STATUS_ACTIVE`, `Status.ActiveUser` → `STATUS_ACTIVE_USER`) so values stay unique under protobuf's C++ scoping rules. Two Java constants that normalize to the same proto name fail compilation. `@ProtoEnum(name = …)` is the prefix source. `@ProtoReserved(names = …)` on an enum refers to those prefixed proto names.
- **Unknown enum numbers on the wire**:
  - Captured in `@ProtoUnknown UnknownFields` when declared (including raw full map entries for unknown enum map values).
  - Singular / oneof fields decode to `null` (or `@ProtoUnrecognized` if declared; `Optional.empty()` / `Optional.of(UNRECOGNIZED)` for `Optional`).
  - Repeated unknown values are skipped.
  - Map entries with unknown enum values are omitted without coercing to `0`.
- `@ProtoUnrecognized` is a Java-only sentinel and is never written as a number.

## Unknown Fields

- Opt in with `@ProtoUnknown UnknownFields` to capture and write back unknown tags (including unknown enum values and raw map entries whose enum value is unknown).
- Singular and oneof unknown enum entries captured in `UnknownFields` are automatically stripped when overwritten by wire data (decode / `mergeFrom`) or mutated to a known value in Java before re-serialization.

## Deterministic Maps (`@ProtoDeterministic`)

Map fields are written in `Map` iteration order (`LinkedHashMap` = insertion order). Annotate with `@ProtoDeterministic` to sort entries by **wire key** so the same logical map yields the same bytes (signing, diffs).

Resolution order (first match wins): field / getter / record component → `@ProtoMessage` type → mixin superclasses (near to far) → the leaf type's `package-info` → off.

```java
@ProtoField(number = 1)
@ProtoDeterministic
Map<String, Integer> scores;          // this field only

@ProtoMessage
@ProtoDeterministic
public class SignedEnvelope { ... }   // every map on this message

@ProtoDeterministic                   // default for every @ProtoMessage in the package
package example.v1;
```

- A mixin superclass annotated `@ProtoDeterministic` applies to **every map** on each `@ProtoMessage` leaf that extends it, including maps the subclass declares.
- `@ProtoDeterministic(false)` on a field or on the leaf opts out.
- Nested messages are independent: annotating `User` does not sort maps inside `Address`.
- Non-map members and `@ProtoEnum` types cannot carry the annotation.
- Sort order is Java natural order for `string` / `bool` / signed integers and unsigned order for `uint32` / `fixed32` / `uint64` / `fixed64`.
- String map keys are ordered by Java `String::compareTo` (UTF-16 code units), which matches UTF-8 byte order for all BMP characters (`U+0000..U+FFFF`) and differs only when comparing supplementary characters (`U+10000+`) against `U+E000..U+FFFF`.
- Adapted keys are sorted after `toWire`.
- Deterministic serialization sorts once per map during `computeSize` and caches the sorted snapshot (including single-pass Schwartzian key adaptation) via `SizeCache`, so `writeTo` reuses it without re-sorting or re-adapting.
- This is not byte-identical to C++ `deterministic_serialization`. Unannotated maps keep the standard write path with no extra allocation. The generated `.proto` is unchanged (`map<k, v>`).

## `.proto` Export, Names & `@ProtoReserved`

### File paths & packages

Compiling writes a `.proto` per type under `SOURCE_OUTPUT/proto/` (`target/generated-sources/annotations/proto/…`), using protobuf import paths and `lower_snake_case` file names:

- `example.v1.User` → `example/v1/user.proto`
- `com.acme.FlightOfferId` → `com/acme/flight_offer_id.proto`

Two types that snake-case to the same path fail compilation (`FooBar` and `Foo_Bar` → `foo_bar.proto`). The proto `package` (and Any `type_url`) default to the Java package; override with `@ProtoMessage(packageName = …)`.

Pass `-Aprotovia.protoOut=<dir>` to mirror the generated tree to a directory for `buf` / Go / other languages. Files are not written to class output, so they do not enter the jar.

### Export names

Wire uses numbers only. `.proto` field names default to the Java member name (or the oneof-case rule). Override with `@ProtoField(name = …)`, `@ProtoOneof(name = …)`, or `@ProtoOneof.Case(name = …)`. There is no automatic snake_case conversion for fields. Names must be valid proto identifiers and cannot be keywords (`string`, `message`, …).

### `@ProtoReserved`

`@ProtoReserved` on a `@ProtoMessage` / `@ProtoEnum` (or a mixin superclass) occupies retired numbers, ranges, and proto names so they cannot be reused. They are written into the generated `.proto` as `reserved`. On a `@ProtoMessage` leaf, reserved sets from mixin superclasses are unioned in.

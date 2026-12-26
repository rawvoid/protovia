# Type Adapters Guide

← [Back to README](../README.md)

Map a Java reference type onto an existing proto3 scalar with a `ProtoAdapter<J, W>`. Built-in opt-in adapters live in `io.github.rawvoid.protovia.adapter`. They are unused unless named in `@ProtoField(adapter / keyAdapter / valueAdapter)` / `@ProtoUseAdapters` — they are **not** well-known types, and they are not registered in `CodecLookup`.

`Instant` and `Duration` still default to `google.protobuf.Timestamp` / `google.protobuf.Duration`. An adapter only changes fields that reference it.

## Built-in Adapters (28)

| Category | Java Type | Adapter Class | Proto Wire Type | Description |
|---|---|---|---|---|
| **Time** | `Instant` | `InstantEpochMilliAdapter` | `int64` | Epoch milliseconds |
| | `Instant` | `InstantEpochSecondAdapter` | `int64` | Epoch seconds (drops sub-second) |
| | `Instant` | `InstantEpochNanoAdapter` | `int64` | Epoch nanoseconds (~1678 to ~2262) |
| | `Duration` | `DurationMilliAdapter` | `int64` | Milliseconds duration |
| | `Duration` | `DurationSecondAdapter` | `int64` | Seconds duration |
| | `Duration` | `DurationNanoAdapter` | `int64` | Nanoseconds duration |
| | `LocalDate` | `LocalDateEpochDayAdapter` | `int32` | Epoch day count (days since 1970-01-01) |
| | `LocalTime` | `LocalTimeMilliOfDayAdapter` | `int32` | Millisecond of day (0..86,399,999) |
| | `LocalTime` | `LocalTimeSecondOfDayAdapter` | `int32` | Second of day (0..86,399) |
| | `LocalTime` | `LocalTimeNanoOfDayAdapter` | `int64` | Nanosecond of day (0..86,399,999,999,999) |
| | `LocalDateTime` | `LocalDateTimeEpochMilliAdapter` | `int64` | Epoch milli assuming UTC |
| | `ZonedDateTime` | `ZonedDateTimeEpochMilliAdapter` | `int64` | Epoch milli (restores as UTC) |
| | `ZonedDateTime` | `ZonedDateTimeIsoStringAdapter` | `string` | Lossless Java ISO-8601 + `[Zone]` (`ISO_ZONED_DATE_TIME` / RFC 9557) |
| | `OffsetDateTime` | `OffsetDateTimeEpochMilliAdapter` | `int64` | Epoch milli (restores as UTC) |
| | `OffsetDateTime` | `OffsetDateTimeIsoStringAdapter` | `string` | Lossless ISO-8601 / RFC 3339 |
| | `YearMonth` | `YearMonthEpochMonthAdapter` | `int32` | 0-based epoch month (`year * 12 + month - 1`) |
| | `Year` | `YearInt32Adapter` | `int32` | Integer year (e.g. 2026) |
| | `Period` | `PeriodIsoStringAdapter` | `string` | ISO-8601 period format (`"P1Y2M3D"`) |
| | `ZoneId` | `ZoneIdStringAdapter` | `string` | IANA zone ID (`"Asia/Shanghai"`) |
| | `ZoneOffset` | `ZoneOffsetSecondsAdapter` | `int32` | Total seconds offset from UTC |
| | `Date` | `DateEpochMilliAdapter` | `int64` | Epoch milliseconds |
| **Math** | `BigDecimal` | `BigDecimalStringAdapter` | `string` | Lossless canonical plain string (`toPlainString()`) |
| | `BigInteger` | `BigIntegerStringAdapter` | `string` | Base-10 string |
| **Network & ID** | `UUID` | `UuidStringAdapter` | `string` | 36-char canonical RFC 4122 string |
| | `UUID` | `UuidBytesAdapter` | `bytes` | 16 bytes in big-endian network byte order |
| | `InetAddress` | `InetAddressBytesAdapter` | `bytes` | 4 bytes (IPv4) / 16 bytes (IPv6) |
| | `InetAddress` | `InetAddressStringAdapter` | `string` | Strict numeric IPv4/IPv6 literal, no DNS (`"192.168.1.1"` / `"::1"`) |
| | `URI` | `UriStringAdapter` | `string` | RFC 3986 URI string |

### Interoperability notes

- `ZonedDateTimeIsoStringAdapter` emits Java's `ISO_ZONED_DATE_TIME` / RFC 9557 extension format (`2026-08-18T15:47:05.123+08:00[Asia/Shanghai]`). Non-Java strict RFC 3339 parsers will not accept the `[Zone]` suffix verbatim without stripping or supporting it; use `OffsetDateTimeIsoStringAdapter` or `Instant` for strict RFC 3339 interoperability.
- `InetAddressStringAdapter` parses strict IPv4/IPv6 numeric literals purely in memory via `InetAddress.getByAddress` with zero DNS lookups, rejecting empty strings and hostnames.

## Writing a Custom Adapter

Implement `ProtoAdapter<J, W>` with `@ProtoScalar(...)` and a `public static final INSTANCE` singleton:

```java
@ProtoScalar(ProtoType.INT64)
public final class MoneyCentsAdapter implements ProtoAdapter<Money, Long> {
  public static final MoneyCentsAdapter INSTANCE = new MoneyCentsAdapter();
  private MoneyCentsAdapter() {}

  @Override public Long toWire(Money value) { return value.cents(); }
  @Override public Money fromWire(Long wire) { return Money.ofCents(wire); }
}
```

## Discovery Precedence

First match wins:

1. Field (`adapter`, or `keyAdapter` / `valueAdapter` for maps) / oneof case
2. `@ProtoUseAdapters` on the `@ProtoMessage`
3. `@ProtoUseAdapters` on mixin superclasses (near to far)
4. `@ProtoUseAdapters` on the leaf type's `package-info`
5. `@ProtoAdapted(MoneyCentsAdapter.class)` on user-owned type `J`
6. Built-in scalar / WKT mapping

## Applying Adapters

### Field-level override

Only this member becomes `int64`:

```java
@ProtoMessage
public class Audit {
  @ProtoField(number = 1)
  String id;
  @ProtoField(number = 2, adapter = InstantEpochMilliAdapter.class)
  Instant created;                         // int64 created = 2
  @ProtoField(number = 3)
  Instant published;                       // still Timestamp
}
```

### Class-level override

Every matching field on that message uses the listed adapters:

```java
@ProtoMessage
@ProtoUseAdapters({InstantEpochMilliAdapter.class, DurationMilliAdapter.class})
public class Event {
  @ProtoField(number = 1)
  Instant created;     // int64
  @ProtoField(number = 2)
  Instant updated;     // int64
  @ProtoField(number = 3)
  Duration ttl;        // int64 millis
}
```

A sibling message with no `@ProtoUseAdapters` still encodes `Instant` as `Timestamp`.

### Map `keyAdapter` / `valueAdapter`

`Map` fields must use `keyAdapter` / `valueAdapter` rather than `adapter` (compile-time error otherwise). This allows independent adapters even when key and value share the same Java type:

```java
@ProtoMessage
public class RouteTable {
  @ProtoField(
    number = 1,
    keyAdapter = UuidStringAdapter.class,
    valueAdapter = UuidBytesAdapter.class)
  Map<UUID, UUID> routes;                  // map<string, bytes> routes = 1
}
```

## Presence Semantics

Adapted singular fields use Java reference presence:

- `null` is omitted.
- A non-null value is **always written**, including proto3 defaults such as epoch day `0` (`1970-01-01`).
- Missing on the wire decodes as `null` — `fromWire(0)` is never called.

```java
@ProtoField(number = 3, adapter = LocalDateEpochDayAdapter.class)
LocalDate birthDate;   // 1970-01-01 writes tag + 0x00
```

A Go / proto3-Java client using implicit-presence `int32` will omit `0`; Protovia then reads `null`. Use `optional = true` on both sides if unset vs. epoch must survive the wire.

## Binary `ProtoAdapter` vs. JSON `JsonAdapter`

- `ProtoAdapter` maps Java types to proto3 **wire scalars**. By default, `protovia-json` serializes adapted fields according to their wire scalar type (for example, an `int32` epoch-day `LocalDate` writes as a JSON number rather than an ISO date string).
- Custom JSON formats or per-field JSON names belong in the optional `protovia-json` module via `JsonAdapter`, `JsonStringAdapter`, `@JsonField`, and `@JsonUseAdapters`, keeping domain value objects and binary `ProtoAdapter`s decoupled from JSON.
- See [`docs/json-guide.md`](json-guide.md) for JSON configuration, custom adapter authoring, and precedence rules.

import { Temporal } from "@js-temporal/polyfill";
import * as v from "valibot";
import { afterEach, describe, expect, it, vi } from "vitest";
import {
  encodeInstants,
  epochMillisecondsOf,
  instantToLocalInput,
  instantToWire,
  localInputToInstant,
  parseInstant,
  truncateToMilliseconds,
} from "../instant";

describe("parseInstant", () => {
  it("keeps every fractional digit", () => {
    expect(String(parseInstant("2026-08-01T12:00:00.123456+02:00"))).toBe("2026-08-01T10:00:00.123456Z");
  });

  it.each(["", "yesterday", "2026-08-01", "2026-08-01T10:00", "2026-02-30T10:00:00Z"])(
    "returns null for %j",
    (value) => {
      expect(parseInstant(value)).toBeNull();
    },
  );
});

it("prints the wire format with exactly three fractional digits", () => {
  expect(instantToWire(Temporal.Instant.from("2026-08-01T10:00:00.123456Z"))).toBe("2026-08-01T10:00:00.123Z");
  expect(instantToWire(Temporal.Instant.from("2026-08-01T10:00:00Z"))).toBe("2026-08-01T10:00:00.000Z");
  expect(String(truncateToMilliseconds(Temporal.Instant.from("2026-08-01T10:00:00.123999Z")))).toBe(
    "2026-08-01T10:00:00.123Z",
  );
});

describe("browser-local datetime-local text in Europe/Berlin", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });
  const inBerlin = () => vi.spyOn(Temporal.Now, "timeZoneId").mockReturnValue("Europe/Berlin");

  it("prints the local clock cut to the smallest unit", () => {
    inBerlin();
    const instant = Temporal.Instant.from("2026-10-25T01:30:59.250999Z");
    expect(instantToLocalInput(instant, { smallestUnit: "minute" })).toBe("2026-10-25T02:30");
    expect(instantToLocalInput(instant, { smallestUnit: "millisecond" })).toBe("2026-10-25T02:30:59.250");
  });

  it("moves a time in the spring gap forward and takes the earlier instant in the autumn overlap", () => {
    inBerlin();
    expect(String(localInputToInstant("2026-03-29T02:30"))).toBe("2026-03-29T01:30:00Z");
    expect(String(localInputToInstant("2026-10-25T02:30"))).toBe("2026-10-25T00:30:00Z");
  });

  it.each(["", "2026-13-01T10:00", "yesterday"])("returns null for %j", (text) => {
    inBerlin();
    expect(localInputToInstant(text)).toBeNull();
  });
});

it("gives NaN epoch milliseconds for text that is not an instant", () => {
  expect(epochMillisecondsOf("2026-08-01T10:00:00.001Z")).toBe(1785578400001);
  expect(epochMillisecondsOf("2026-08-01")).toBeNaN();
});

it("compares Temporal values by value in toEqual", () => {
  expect(Temporal.Instant.from("2026-01-01T00:00:00Z")).not.toEqual(Temporal.Instant.from("2026-01-02T00:00:00Z"));
  expect({ at: Temporal.Instant.from("2026-01-01T00:00:00Z") }).toEqual({
    at: Temporal.Instant.from("2026-01-01T00:00:00.000Z"),
  });
  expect(Temporal.PlainDate.from("2026-01-01")).not.toEqual(Temporal.Instant.from("2026-01-01T00:00:00Z"));
});

describe("encodeInstants", () => {
  it("turns nested instants back into lossless text and leaves other values alone", () => {
    const untouched = { name: "x", when: new Date(0) };
    const input = {
      docs: [{ start: Temporal.Instant.from("2026-01-01T00:00:00.123456Z"), untouched }],
      count: 1,
    };
    const encoded = encodeInstants(input);
    expect(encoded).toEqual({ docs: [{ start: "2026-01-01T00:00:00.123456Z", untouched }], count: 1 });
    const [document] = v.parse(v.object({ docs: v.tuple([v.object({ untouched: v.unknown() })]) }), encoded).docs;
    expect(document.untouched).toBe(untouched);
    expect(input.docs[0].start).toBeInstanceOf(Temporal.Instant);
  });

  it("returns a container without instants as it is", () => {
    const input = { docs: [{ id: 1 }] };
    expect(encodeInstants(input)).toBe(input);
  });
});

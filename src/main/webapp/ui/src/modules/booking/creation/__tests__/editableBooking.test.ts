import { describe, expect, it } from "vitest";
import { isEditableBooking } from "../editableBooking";

const editable = {
  privacy: "full",
  canEdit: true,
  state: "CONFIRMED",
  target: { value: 1 },
  timezone: "Europe/London",
};

describe("isEditableBooking", () => {
  it("accepts a confirmed, editable booking with full details, a target and a time zone", () => {
    expect(isEditableBooking(editable)).toBe(true);
  });

  it.each([
    ["busy details", { privacy: "busy" }],
    ["no edit permission", { canEdit: false }],
    ["a cancelled booking", { state: "CANCELLED" }],
    ["no target", { target: null }],
    ["no time zone", { timezone: null }],
  ])("rejects %s", (_name, change) => {
    expect(isEditableBooking({ ...editable, ...change })).toBe(false);
  });
});

import { describe, expect, it } from "vitest";
import { ApiV2UnexpectedResponseError } from "@/modules/common/api/v2/ApiV2ProblemError";
import type { BookingsRead } from "@/modules/common/api/v2/generated/models/bookingsRead";
import { mapProjectedBooking } from "../bookingList";
import { upcomingBooking } from "../mocks/bookingMocks";

describe("mapProjectedBooking", () => {
  it("rejects a document missing a fixed field before mapping it", () => {
    const { canEdit: _omitted, ...document } = upcomingBooking;
    expect(() => mapProjectedBooking(document as unknown as BookingsRead)).toThrow(ApiV2UnexpectedResponseError);
  });
});

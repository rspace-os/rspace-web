import { beforeAll as beforeBookingCatalog } from "vitest";
import appI18n from "@/modules/common/i18n";

beforeBookingCatalog(async () => {
  appI18n.addResourceBundle(
    "en-US",
    "booking",
    (await import("@/modules/common/i18n/locales/en-US/booking.json")).default,
  );
});

import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import bookingEnglish from "@/modules/common/i18n/locales/en-US/booking.json";

vi.unmock("react-i18next");

const { renderWithRealI18n } = await import("@/__tests__/helpers/realI18n");
const { BookingInstrumentTimeTooltip } = await import("./BookingInstrumentTimeTooltip");

const originalTimeZone = process.env.TZ;

/** The zone the browser reports; Node applies a changed TZ to Intl straight away. */
function browserReports(timeZone: string) {
  process.env.TZ = timeZone;
  expect(Intl.DateTimeFormat().resolvedOptions().timeZone).toBe(timeZone);
}

async function renderTooltip(displayTimeZone: string, instrumentTimeZone: string) {
  await renderWithRealI18n(
    <BookingInstrumentTimeTooltip
      start="2026-08-17T08:00:00Z"
      end="2026-08-17T09:00:00Z"
      displayTimeZone={displayTimeZone}
      instrumentTimeZone={instrumentTimeZone}
    >
      {"10:00-11:00"}
    </BookingInstrumentTimeTooltip>,
    { resources: { booking: bookingEnglish }, defaultNS: "booking" },
  );
}

describe("BookingInstrumentTimeTooltip", () => {
  afterEach(() => {
    if (originalTimeZone === undefined) delete process.env.TZ;
    else process.env.TZ = originalTimeZone;
  });

  it.each([["Asia/Calcutta", "Asia/Kolkata"]])(
    "offers no instrument time when a browser in %s views an item in its alias %s",
    async (viewer, instrument) => {
      browserReports(viewer);
      await renderTooltip(viewer, instrument);

      expect(screen.getByText("10:00-11:00")).toBeVisible();
      expect(screen.queryByRole("button")).not.toBeInTheDocument();
    },
  );

  it("offers the instrument time when the item's zone differs from the viewer's", async () => {
    browserReports("Asia/Calcutta");
    await renderTooltip("Asia/Calcutta", "Europe/Berlin");

    expect(screen.getByRole("button", { name: "10:00-11:00" })).toBeVisible();
  });

  it("shows both full endpoints of the instrument time", async () => {
    browserReports("Asia/Calcutta");
    await renderTooltip("Asia/Calcutta", "Europe/Berlin");

    await userEvent.setup().hover(screen.getByRole("button", { name: "10:00-11:00" }));
    const text = (await screen.findByRole("tooltip")).textContent ?? "";

    expect(text.match(/2026/g)).toHaveLength(2);
    expect(text.match(/GMT\+2/g)).toHaveLength(2);
  });
});

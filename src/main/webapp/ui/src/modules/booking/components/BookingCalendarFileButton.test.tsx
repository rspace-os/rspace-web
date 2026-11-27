import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import { useState } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import bookingEnglish from "@/modules/common/i18n/locales/en-US/booking.json";

vi.unmock("react-i18next");

const { renderWithRealI18n } = await import("@/__tests__/helpers/realI18n");
const { BookingCalendarFileButton, useBookingCalendarFileDownload } = await import("./BookingCalendarFileButton");

const resources = {
  booking: {
    calendar: {
      file: bookingEnglish.calendar.file,
    },
  },
};

const PATH = "/api/v2/bookings/12/calendar-file";
const CALENDAR = "BEGIN:VCALENDAR\r\nEND:VCALENDAR\r\n";

let saved: { url: string; download: string } | null = null;
let revoked: string[] = [];

beforeEach(() => {
  saved = null;
  revoked = [];
  vi.spyOn(URL, "createObjectURL").mockReturnValue("blob:calendar");
  vi.spyOn(URL, "revokeObjectURL").mockImplementation((url) => revoked.push(url));
  vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(function (this: HTMLAnchorElement) {
    saved = { url: this.href, download: this.download };
  });
});

afterEach(() => {
  vi.restoreAllMocks();
});

function renderButton(iconOnly = false) {
  return renderWithRealI18n(
    <QueryClientProvider client={new QueryClient()}>
      <BookingCalendarFileButton
        bookingId={12}
        itemName="Confocal microscope"
        period="12 Sep 2026, 10:00–12:00"
        iconOnly={iconOnly}
      />
    </QueryClientProvider>,
    { resources, defaultNS: "booking" },
  );
}

describe("BookingCalendarFileButton", () => {
  it("keeps its download action when rendered as an icon", async () => {
    server.use(
      http.get(PATH, () =>
        HttpResponse.text(CALENDAR, {
          headers: {
            "Content-Type": "text/calendar;charset=UTF-8",
            "Content-Disposition": 'attachment; filename="confocal-microscope.ics"',
          },
        }),
      ),
    );
    await renderButton(true);

    const button = screen.getByRole("button", {
      name: ".ics file for Confocal microscope, 12 Sep 2026, 10:00–12:00",
    });
    expect(button).not.toMatchTextContent(".ics file");
    await userEvent.click(button);

    expect(await screen.findByRole("status")).toMatchTextContent("Downloaded confocal-microscope.ics");
  });

  it("saves the file the server named and says no subscription changed", async () => {
    server.use(
      http.get(PATH, () =>
        HttpResponse.text(CALENDAR, {
          headers: {
            "Content-Type": "text/calendar;charset=UTF-8",
            "Content-Disposition": 'attachment; filename="confocal-microscope-IN9-2026-09-12.ics"',
          },
        }),
      ),
    );
    await renderButton();

    await userEvent.click(
      screen.getByRole("button", { name: ".ics file for Confocal microscope, 12 Sep 2026, 10:00–12:00" }),
    );

    expect(await screen.findByRole("status")).toHaveTextContent(
      "Downloaded confocal-microscope-IN9-2026-09-12.ics. No subscription was created or changed.",
    );
    expect(saved).toEqual({ url: "blob:calendar", download: "confocal-microscope-IN9-2026-09-12.ics" });
    expect(revoked).toEqual(["blob:calendar"]);
  });

  it("keeps announcing after the control that started the download unmounts", async () => {
    server.use(
      http.get(PATH, () =>
        HttpResponse.text(CALENDAR, {
          headers: {
            "Content-Type": "text/calendar;charset=UTF-8",
            "Content-Disposition": 'attachment; filename="confocal-microscope.ics"',
          },
        }),
      ),
    );
    // Stands in for a menu item, which unmounts as soon as its menu closes.
    function ClosingMenuItem() {
      const [open, setOpen] = useState(true);
      const { download, announcements } = useBookingCalendarFileDownload({
        bookingId: 12,
        itemName: "Confocal microscope",
        period: "12 Sep 2026, 10:00–12:00",
      });
      return (
        <>
          {open ? (
            <button
              type="button"
              aria-label="Download"
              onClick={() => {
                setOpen(false);
                download();
              }}
            />
          ) : null}
          {announcements}
        </>
      );
    }
    await renderWithRealI18n(
      <QueryClientProvider client={new QueryClient()}>
        <ClosingMenuItem />
      </QueryClientProvider>,
      { resources, defaultNS: "booking" },
    );

    await userEvent.click(screen.getByRole("button", { name: "Download" }));

    expect(screen.queryByRole("button", { name: "Download" })).not.toBeInTheDocument();
    expect(await screen.findByRole("status")).toMatchTextContent("Downloaded confocal-microscope.ics");
    expect(saved).toEqual({ url: "blob:calendar", download: "confocal-microscope.ics" });
  });

  it("reports a failure without saving anything", async () => {
    server.use(http.get(PATH, () => new HttpResponse(null, { status: 404 })));
    await renderButton();

    await userEvent.click(
      screen.getByRole("button", { name: ".ics file for Confocal microscope, 12 Sep 2026, 10:00–12:00" }),
    );

    expect(await screen.findByRole("alert")).toMatchTextContent(
      "The calendar file for Confocal microscope, 12 Sep 2026, 10:00–12:00 could not be downloaded.",
    );
    expect(saved).toBeNull();
  });
});

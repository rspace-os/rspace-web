import "@/__tests__/__mocks__/matchMedia";
import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import { beforeEach, expect, it, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import { collectionPage } from "../mocks/bookableItemsMocks";
import { configuration, renderPage, setupPage } from "./bookableItemPageTestUtils";

vi.mock("@/modules/common/queries/currentUser", () => ({ useCurrentUserQuery: vi.fn() }));
beforeEach(() => setupPage());

const B = "booking:";
const save = () => screen.getByRole("button", { name: `${B}bookableItems.actions.save` });
const allDay = [1, 2, 3, 4, 5, 6, 7].map((dayOfWeek) => ({ dayOfWeek, start: "00:00", end: "24:00" }));

/** Serves `first`, answers the first PATCH with 412 and serves `next` from then on. */
function conflictServer(first: object, next: object) {
  let current = first;
  const patches: unknown[] = [];
  server.use(
    http.get("/api/v2/booking-configurations", () => HttpResponse.json(collectionPage([current], 2))),
    http.get("/api/v2/bookings", () => HttpResponse.json(collectionPage([], 10))),
    http.patch("/api/v2/booking-configurations/7", async ({ request }) => {
      patches.push(await request.json());
      if (patches.length === 1) {
        current = next;
        return HttpResponse.json({ title: "x", code: "errors.api.v2.unexpected", status: 412 }, { status: 412 });
      }
      return new HttpResponse(null, { status: 204 });
    }),
  );
  return patches;
}
const unit = (name: "Minutes" | "Hours" | "Days") =>
  within(screen.getByRole("group", { name: `${B}settings.fields.incrementUnit` })).getByRole("button", {
    name: `${B}settings.fields.increment${name}`,
  });
const increment = () => screen.findByLabelText(`${B}bookableItemDetails.fields.granularity`);

it("shows the start and end of custom hours taken from the server", async () => {
  const user = userEvent.setup();
  const monday = (start: string, end: string) => [{ dayOfWeek: 1, start, end }];
  conflictServer(
    { ...configuration, openingHours: monday("08:00", "17:30") },
    { ...configuration, configurationVersion: 1, openingHours: monday("09:00", "17:00") },
  );
  renderPage("/booking/bookable-items/IN123/details?edit=true");
  await increment();
  const group = () => screen.getByRole("group", { name: "Monday" });
  const box = () => within(group()).getByRole("checkbox", { name: `${B}settings.openingHours.openAllDay` });
  await user.click(box());
  await user.click(save());
  await user.click(await screen.findByRole("button", { name: `${B}bookableItems.useServer` }));
  expect(box()).not.toBeChecked();
  expect(within(group()).getByLabelText(`${B}settings.fields.openingStart`)).toHaveValue("09:00");
  expect(within(group()).getByLabelText(`${B}settings.fields.openingEnd`)).toHaveValue("17:00");
});

it.each([
  ["only the unit", { slotGranularityMinutes: 60, incrementUnit: "MINUTES" }, { incrementUnit: "HOURS" }, 1],
  ["only the minutes", { slotGranularityMinutes: 1440, incrementUnit: "HOURS" }, { slotGranularityMinutes: 2880 }, 48],
])("resolves the increment as one value when the server changed %s", async (_name, base, change, serverHours) => {
  const user = userEvent.setup();
  const item = { ...configuration, openingHours: allDay, ...base };
  conflictServer(item, { ...item, configurationVersion: 1, ...change });
  renderPage("/booking/bookable-items/IN123/details?edit=true");
  const input = await increment();
  await user.click(unit("Days"));
  await user.clear(input);
  await user.type(input, "1");
  await user.click(save());

  await user.click(await screen.findByRole("button", { name: `${B}bookableItems.useServer` }));

  expect(await increment()).toHaveValue(serverHours);
  expect(unit("Hours")).toHaveAttribute("aria-pressed", "true");
  expect(screen.queryByRole("button", { name: `${B}bookableItems.useServer` })).not.toBeInTheDocument();
});

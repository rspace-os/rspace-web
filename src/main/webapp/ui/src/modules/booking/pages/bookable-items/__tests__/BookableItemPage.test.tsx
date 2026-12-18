import { beforeAll as beforeBookingCatalog } from "vitest";
import appI18n from "@/modules/common/i18n";

beforeBookingCatalog(async () => {
  appI18n.addResourceBundle(
    "en-US",
    "booking",
    (await import("@/modules/common/i18n/locales/en-US/booking.json")).default,
  );
});

import "@/__tests__/__mocks__/matchMedia";
import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { expectAccessible } from "@/__tests__/accessibility";
import { server } from "@/__tests__/mswServer";

import { collectionPage } from "../mocks/bookableItemsMocks";
import { configuration, renderPage, setupPage } from "./bookableItemPageTestUtils";

vi.mock("@/modules/common/queries/currentUser", () => ({ useCurrentUserQuery: vi.fn() }));

beforeEach(() => setupPage());

describe("BookableItemPage", () => {
  it("renders identity, rules, role-sensitive actions, and event requests with one cutoff", async () => {
    const user = userEvent.setup();
    const eventFilters: string[] = [];
    server.use(
      http.get("/api/v2/booking-configurations", () => HttpResponse.json(collectionPage([configuration], 2))),
      http.get("/api/v2/bookings", ({ request }) => {
        eventFilters.push(new URL(request.url).searchParams.get("where") ?? "");
        return HttpResponse.json(collectionPage([], 10));
      }),
    );
    const { container } = renderPage();

    const heading = await screen.findByRole("heading", { level: 1, name: "Confocal microscope" });
    expect(heading).toHaveClass("text-2xl", "font-semibold");
    expect(screen.getByText("IN123")).toBeVisible();
    const facts = screen.getByRole("complementary", { name: "booking:bookableItemDetails.about" });
    const tabList = screen.getByRole("tablist");
    expect(heading.closest("section")?.parentElement).toBe(tabList.parentElement);
    expect(facts.parentElement?.parentElement).toBe(tabList.parentElement);
    expect(tabList.compareDocumentPosition(facts) & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(within(facts).getByRole("link", { name: "Imaging lab" })).toHaveAttribute("href", "/globalId/IC456");
    expect(within(facts).getByText("Grace Hopper")).toBeVisible();
    expect(within(facts).getByText("booking:bookableItemDetails.fields.createdAt")).toBeVisible();
    expect(
      screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.trigger" }),
    ).toBeVisible();
    expect(screen.getByRole("button", { name: "booking:bookings.actions.newBooking" })).toBeVisible();
    expect(screen.getByRole("button", { name: "booking:bookableItems.actions.menu" })).toBeVisible();
    expect(within(heading.closest("section") as HTMLElement).queryByText("UTC")).not.toBeInTheDocument();
    expect(screen.getByRole("tab", { name: "booking:bookableItemDetails.tabs.bookings" })).toHaveAttribute(
      "aria-selected",
      "true",
    );
    expect(screen.getByText("booking:bookableItemDetails.upcoming")).toBeVisible();
    expect(screen.getByText("booking:bookableItemDetails.past")).toBeVisible();
    await waitFor(() => expect(eventFilters).toHaveLength(4));

    await user.click(screen.getByRole("tab", { name: "booking:bookableItemDetails.tabs.details" }));
    expect(screen.getByText("08:00–17:30")).toBeVisible();
    expect(screen.getByText("10:00–16:00")).toBeVisible();
    expect(screen.getAllByText("booking:bookableItemDetails.openingHours.closed")).toHaveLength(5);
    expect(screen.getByText("booking:bookableItemDetails.unlimited")).toBeVisible();
    expect(screen.getByRole("tab", { name: "booking:bookableItemDetails.tabs.details" })).toHaveAttribute(
      "aria-selected",
      "true",
    );
    expect(screen.getByRole("tab", { name: "booking:bookableItemDetails.tabs.audit" })).toBeVisible();
    expect(screen.getByRole("button", { name: "booking:bookableItemDetails.edit" })).toBeVisible();
    const boundaries = eventFilters.map((where) => where.match(/end=(?:gt|le)=([^;]+)/)?.[1]);
    expect(boundaries[0]).toBeTruthy();
    expect(new Set(boundaries).size).toBe(1);
    await expectAccessible(container);
  });

  it("shows the bookings tab for an unknown tab", async () => {
    server.use(
      http.get("/api/v2/booking-configurations", () => HttpResponse.json(collectionPage([configuration], 2))),
      http.get("/api/v2/bookings", () => HttpResponse.json(collectionPage([], 10))),
    );
    renderPage("/booking/bookable-items/IN123/unknown");

    expect(await screen.findByRole("tab", { name: "booking:bookableItemDetails.tabs.bookings" })).toHaveAttribute(
      "aria-selected",
      "true",
    );
  });

  it("redirects a tab the viewer may not see to the default tab", async () => {
    const hidden = { ...configuration, capabilities: { ...configuration.capabilities, canViewAudit: false } };
    server.use(
      http.get("/api/v2/booking-configurations", () => HttpResponse.json(collectionPage([hidden], 2))),
      http.get("/api/v2/bookings", () => HttpResponse.json(collectionPage([], 10))),
    );
    const { router } = renderPage("/booking/bookable-items/IN123/audit?edit=true");

    await waitFor(() => expect(router.state.location.pathname).toBe("/booking/bookable-items/IN123"));
    expect(router.state.location.search).toEqual({ edit: true });
    expect(await screen.findByRole("tab", { name: "booking:bookableItemDetails.tabs.bookings" })).toHaveAttribute(
      "aria-selected",
      "true",
    );
  });

  it("confirms a tab change before discarding staged permissions", async () => {
    const assignment = (id: number, role: string) => ({
      grantee: {
        kind: "USER",
        id,
        key: `user:${id}`,
        name: `Person ${id}`,
        detail: null,
        available: true,
        effectiveRole: role,
        roleSources: [],
      },
      role,
    });
    server.use(
      http.get("/api/v2/booking-configurations", () => HttpResponse.json(collectionPage([configuration], 2))),
      http.get("/api/v2/booking-configurations/7/access", () =>
        HttpResponse.json({
          scheme: "booking",
          version: 0,
          assignments: [assignment(1, "OWNER"), assignment(2, "BOOKER")],
          inherited: false,
          caller: {
            effectiveRole: "OWNER",
            roleSources: [],
            granteeKey: "user:1",
            capabilities: { canManageAssignments: true, canManageOwners: true, canLeave: false },
          },
        }),
      ),
    );
    const { router } = renderPage("/booking/bookable-items/IN123/access");
    const user = userEvent.setup();
    const table = await screen.findByRole("table");
    await user.click(within(table).getByRole("button", { name: "common:resourceAccess.removeNamed" }));
    const details = screen.getByRole("tab", { name: "booking:bookableItemDetails.tabs.details" });
    await user.click(details);
    const dialog = await screen.findByRole("alertdialog");
    expect(router.state.location.pathname).toBe("/booking/bookable-items/IN123/access");
    await user.click(within(dialog).getByRole("button", { name: "common:actions.cancel" }));
    expect(within(table).getByText("common:resourceAccess.staged.removed")).toBeInTheDocument();
    await user.click(details);
    await user.click(
      within(await screen.findByRole("alertdialog")).getByRole("button", { name: "common:dirtyNavigation.leave" }),
    );
    await waitFor(() => expect(router.state.location.pathname).toBe("/booking/bookable-items/IN123/details"));
  });
});

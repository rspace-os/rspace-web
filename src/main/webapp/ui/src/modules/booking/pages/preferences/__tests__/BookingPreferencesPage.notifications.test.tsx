import { act, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import { beforeEach, describe, expect, it } from "vitest";
import { expectAccessible } from "@/__tests__/accessibility";
import { oauthTokenHandler } from "@/__tests__/mocks/oauthTokenMocks";
import { server } from "@/__tests__/mswServer";
import { getGetMyBookingNotificationSubscriptionQueryKey } from "@/modules/common/api/v2/generated/booking-configurations/booking-configurations";
import type { ApiV2Problem } from "@/modules/common/api/v2/generated/models/apiV2Problem";
import type { BookingDisplayPreferences } from "@/modules/common/api/v2/generated/models/bookingDisplayPreferences";
import type { BookingNotificationPreferenceReplacement } from "@/modules/common/api/v2/generated/models/bookingNotificationPreferenceReplacement";
import type { BookingNotificationPreferences } from "@/modules/common/api/v2/generated/models/bookingNotificationPreferences";
import type { BookingNotificationUnsubscribeResult } from "@/modules/common/api/v2/generated/models/bookingNotificationUnsubscribeResult";
import { inheritedBrowserBookingPreferences } from "../bookingPreferencesFixtures";
import { renderPage, useDefaultBookingPreferencesHandlers } from "./bookingPreferencesPageTestUtils";

describe("BookingPreferencesPage", () => {
  beforeEach(() => useDefaultBookingPreferencesHandlers());

  it("saves the owner auto-subscribe default and unsubscribes from existing instruments", async () => {
    const user = userEvent.setup();
    let saved: unknown;
    let deleted = 0;
    server.use(
      oauthTokenHandler(),
      http.get<never, never, BookingDisplayPreferences>("/api/v2/users/me/booking-preferences", () =>
        HttpResponse.json(inheritedBrowserBookingPreferences),
      ),
      http.put<never, BookingNotificationPreferenceReplacement, BookingNotificationPreferences | ApiV2Problem>(
        "/api/v2/users/me/booking-notification-preferences",
        async ({ request }) => {
          saved = await request.json();
          return HttpResponse.json({ ...(saved as BookingNotificationPreferenceReplacement), emailDelivery: false });
        },
      ),
      http.delete<never, never, BookingNotificationUnsubscribeResult | ApiV2Problem>(
        "/api/v2/users/me/booking-notification-subscriptions",
        () => {
          deleted += 1;
          return HttpResponse.json({ updatedCount: 3 });
        },
      ),
    );
    const { container } = renderPage();
    const ownActions = await screen.findByRole("switch", {
      name: "booking:notificationSubscriptions.preferences.ownActions.label",
    });
    expect(ownActions).toBeChecked();
    await expectAccessible(container);
    await user.click(ownActions);
    await user.click(screen.getByRole("button", { name: "common:settingsPage.discard" }));
    expect(ownActions).toBeChecked();
    await user.click(ownActions);
    await user.click(await screen.findByRole("radio", { name: "booking:notificationSubscriptions.options.on" }));
    await user.click(screen.getByRole("button", { name: "common:actions.save" }));
    const savedButton = await screen.findByRole("button", { name: "common:settingsPage.saved" });
    expect(savedButton).toHaveClass("bg-emerald-600");
    expect(savedButton).toBeDisabled();
    expect(saved).toEqual({
      notifyOwnActions: false,
      autoSubscribeOwnedItems: true,
      notifyOnCreated: true,
      notifyOnCancelled: true,
    });

    await user.click(
      screen.getByRole("button", { name: "booking:notificationSubscriptions.preferences.unsubscribeAll" }),
    );
    expect(await screen.findByText("booking:notificationSubscriptions.preferences.unsubscribed")).toBeVisible();
    expect(deleted).toBe(1);
    expect(screen.getByRole("radio", { name: "booking:notificationSubscriptions.options.on" })).toBeChecked();
    expect(
      screen.queryByRole("link", { name: "booking:notificationSubscriptions.preferences.manageSubscriptions" }),
    ).not.toBeInTheDocument();
  });
  it("follows background refreshes in a clean form and keeps a dirty draft and the save feedback", async () => {
    const user = userEvent.setup();
    let current: BookingNotificationPreferences = {
      autoSubscribeOwnedItems: false,
      notifyOwnActions: true,
      notifyOnCreated: true,
      notifyOnCancelled: true,
      emailDelivery: false,
    };
    server.use(
      oauthTokenHandler(),
      http.get<never, never, BookingDisplayPreferences>("/api/v2/users/me/booking-preferences", () =>
        HttpResponse.json(inheritedBrowserBookingPreferences),
      ),
      http.get<never, never, BookingNotificationPreferences>("/api/v2/users/me/booking-notification-preferences", () =>
        HttpResponse.json(current),
      ),
      http.put<never, BookingNotificationPreferenceReplacement, BookingNotificationPreferences>(
        "/api/v2/users/me/booking-notification-preferences",
        async ({ request }) => {
          current = { ...(await request.json()), emailDelivery: false };
          return HttpResponse.json(current);
        },
      ),
    );
    const { queryClient } = renderPage();
    const created = await screen.findByRole("checkbox", {
      name: "booking:notificationSubscriptions.preferences.events.created",
    });
    const cancelled = screen.getByRole("checkbox", {
      name: "booking:notificationSubscriptions.preferences.events.cancelled",
    });

    current = { ...current, notifyOnCancelled: false };
    await act(() => queryClient.refetchQueries());
    await waitFor(() => expect(cancelled).not.toBeChecked());

    await user.click(created);
    current = { ...current, notifyOnCreated: true, notifyOnCancelled: true };
    await act(() => queryClient.refetchQueries());
    expect(created).not.toBeChecked();
    expect(cancelled).not.toBeChecked();

    await user.click(screen.getByRole("button", { name: "common:actions.save" }));
    expect(await screen.findByRole("button", { name: "common:settingsPage.saved" })).toBeDisabled();
    await act(() => queryClient.refetchQueries());
    expect(screen.getByRole("button", { name: "common:settingsPage.saved" })).toBeDisabled();
    expect(created).not.toBeChecked();
  });

  it("saves the booking event toggles with the complete preference body and shows email delivery read-only", async () => {
    const user = userEvent.setup();
    let saved: unknown;
    server.use(
      oauthTokenHandler(),
      http.get<never, never, BookingDisplayPreferences>("/api/v2/users/me/booking-preferences", () =>
        HttpResponse.json(inheritedBrowserBookingPreferences),
      ),
      http.put<never, BookingNotificationPreferenceReplacement, BookingNotificationPreferences | ApiV2Problem>(
        "/api/v2/users/me/booking-notification-preferences",
        async ({ request }) => {
          saved = await request.json();
          return HttpResponse.json({ ...(saved as BookingNotificationPreferenceReplacement), emailDelivery: false });
        },
      ),
    );
    const { container } = renderPage();

    const created = await screen.findByRole("checkbox", {
      name: "booking:notificationSubscriptions.preferences.events.created",
    });
    const cancelled = screen.getByRole("checkbox", {
      name: "booking:notificationSubscriptions.preferences.events.cancelled",
    });
    expect(created).toBeChecked();
    expect(cancelled).toBeChecked();
    expect(screen.getByText("booking:notificationSubscriptions.preferences.emailDelivery.off")).toBeVisible();
    expect(
      screen.getByRole("link", { name: "booking:notificationSubscriptions.preferences.emailDelivery.change" }),
    ).toHaveAttribute("href", "/userform#prefContainer");
    expect(screen.queryByRole("checkbox", { name: /emailDelivery/ })).not.toBeInTheDocument();

    await user.click(cancelled);
    expect(cancelled).not.toBeChecked();
    await user.click(screen.getByRole("button", { name: "common:actions.save" }));

    expect(await screen.findByRole("button", { name: "common:settingsPage.saved" })).toBeDisabled();
    expect(saved).toEqual({
      notifyOwnActions: true,
      autoSubscribeOwnedItems: false,
      notifyOnCreated: true,
      notifyOnCancelled: false,
    });
    expect(cancelled).not.toBeChecked();
    await expectAccessible(container);
  });

  it("keeps notification choices after a failed save and allows retrying", async () => {
    const user = userEvent.setup();
    let attempts = 0;
    server.use(
      oauthTokenHandler(),
      http.get<never, never, BookingDisplayPreferences>("/api/v2/users/me/booking-preferences", () =>
        HttpResponse.json(inheritedBrowserBookingPreferences),
      ),
      http.put<never, BookingNotificationPreferenceReplacement, BookingNotificationPreferences | ApiV2Problem>(
        "/api/v2/users/me/booking-notification-preferences",
        async ({ request }) => {
          attempts += 1;
          return attempts === 1
            ? HttpResponse.json(
                { title: "Unavailable", code: "errors.api.v2.unexpected", status: 503 },
                { status: 503 },
              )
            : HttpResponse.json({ ...(await request.json()), emailDelivery: false });
        },
      ),
    );
    renderPage();
    const on = await screen.findByRole("radio", { name: "booking:notificationSubscriptions.options.on" });
    await user.click(on);
    const save = screen.getByRole("button", { name: "common:actions.save" });
    await user.click(save);
    expect(await screen.findByText("booking:notificationSubscriptions.preferences.saveError")).toBeVisible();
    expect(on).toBeChecked();
    expect(save).toBeEnabled();
    await user.click(save);
    expect(await screen.findByRole("button", { name: "common:settingsPage.saved" })).toBeDisabled();
    expect(attempts).toBe(2);
  });

  it("refreshes cached item subscriptions after unsubscribing from every item", async () => {
    server.use(
      oauthTokenHandler(),
      http.get<never, never, BookingDisplayPreferences>("/api/v2/users/me/booking-preferences", () =>
        HttpResponse.json(inheritedBrowserBookingPreferences),
      ),
      http.delete<never, never, BookingNotificationUnsubscribeResult>(
        "/api/v2/users/me/booking-notification-subscriptions",
        () => HttpResponse.json({ updatedCount: 3 }),
      ),
    );
    const { queryClient } = renderPage();
    const key = getGetMyBookingNotificationSubscriptionQueryKey(7);
    queryClient.setQueryData<unknown>(key, { body: { enabled: true }, headers: new Headers() });
    await userEvent.click(
      await screen.findByRole("button", { name: "booking:notificationSubscriptions.preferences.unsubscribeAll" }),
    );
    await waitFor(() => expect(queryClient.getQueryState(key)?.isInvalidated).toBe(true));
  });
});

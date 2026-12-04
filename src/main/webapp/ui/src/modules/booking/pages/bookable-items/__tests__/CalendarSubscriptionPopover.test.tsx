import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import type { ReactNode } from "react";
import type * as v from "valibot";
import { afterEach, describe, expect, it, vi } from "vitest";
import { expectAccessible } from "@/__tests__/accessibility";
import { server } from "@/__tests__/mswServer";
import type { getBookingCalendarSubscription } from "@/modules/common/api/v2/generated/booking-configurations/booking-configurations";
import { getGetBookingCalendarSubscriptionQueryKey } from "@/modules/common/api/v2/generated/booking-configurations/booking-configurations";
import type { ApiV2Problem } from "@/modules/common/api/v2/generated/models/apiV2Problem";
import type {
  BookingCalendarSubscriptionCreatedSchema,
  BookingCalendarSubscriptionStatusSchema,
} from "@/modules/common/api/v2/generated/valibot/schemas";
import { CalendarSubscriptionPopover } from "../CalendarSubscriptionPopover";

/** Subscription responses as JSON carries them, before the transport decodes `updatedAt`. */
type BookingCalendarSubscriptionStatus = v.InferInput<typeof BookingCalendarSubscriptionStatusSchema>;
type BookingCalendarSubscriptionCreated = v.InferInput<typeof BookingCalendarSubscriptionCreatedSchema>;

const path = "/api/v2/booking-configurations/7/calendar-subscription";
const updatedAt = "2026-08-27T12:00:00.000Z";

function urlFor(character: string): string {
  return `https://rspace.example/public/booking/calendars/feed.ics?token=${character.repeat(43)}`;
}

function renderPopover(archived = false) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const Wrapper = ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
  );
  return {
    ...render(<CalendarSubscriptionPopover configurationId={7} archived={archived} />, {
      wrapper: Wrapper,
    }),
    queryClient,
  };
}

function expectNoAlert(message: string) {
  const matchingAlerts = screen.getAllByRole("alert").filter((alert) => alert.textContent === message);
  expect(matchingAlerts).toHaveLength(0);
}

describe("CalendarSubscriptionPopover", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("creates a missing link only on request and shows the simplified calendar choices", async () => {
    const user = userEvent.setup();
    let gets = 0;
    let posts = 0;
    server.use(
      http.get(path, () => {
        gets += 1;
        return HttpResponse.json<BookingCalendarSubscriptionStatus>(
          { active: false, updatedAt: null, subscriptionUrl: null },
          { headers: { ETag: '"inactive"' } },
        );
      }),
      http.post(path, () => {
        posts += 1;
        return HttpResponse.json<BookingCalendarSubscriptionStatus>(
          { active: true, updatedAt, subscriptionUrl: urlFor("a") },
          { headers: { ETag: '"current"' } },
        );
      }),
    );
    const { container } = renderPopover();
    const trigger = screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.trigger" });

    expect(gets).toBe(0);
    await user.click(trigger);
    const create = await screen.findByRole("button", {
      name: "booking:bookableItemDetails.calendarSubscription.create",
    });
    expect(posts).toBe(0);
    await user.click(create);

    expect(
      await screen.findByRole("link", { name: "booking:bookableItemDetails.calendarSubscription.apple" }),
    ).toHaveAttribute("href", `webcal://rspace.example/public/booking/calendars/feed.ics?token=${"a".repeat(43)}`);
    await waitFor(() =>
      expect(
        screen.getByRole("link", { name: "booking:bookableItemDetails.calendarSubscription.google" }),
      ).toHaveFocus(),
    );
    expect(
      screen.getByRole("link", { name: "booking:bookableItemDetails.calendarSubscription.other" }),
    ).toHaveAttribute("href", `webcal://rspace.example/public/booking/calendars/feed.ics?token=${"a".repeat(43)}`);
    const copyGroup = screen.getByRole("group", {
      name: "booking:bookableItemDetails.calendarSubscription.copyPrompt",
    });
    expect(within(copyGroup).getByRole("textbox")).toHaveValue(urlFor("a"));
    expect(
      within(copyGroup).getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.copy" }),
    ).toBeVisible();
    expect(gets).toBe(1);
    expect(posts).toBe(1);
    await expectAccessible(container);
  });

  it("shows an existing link without replacing it", async () => {
    const user = userEvent.setup();
    let posts = 0;
    server.use(
      http.get(path, () =>
        HttpResponse.json<BookingCalendarSubscriptionStatus>(
          { active: true, updatedAt, subscriptionUrl: urlFor("b") },
          { headers: { ETag: '"current"' } },
        ),
      ),
      http.post(path, () => {
        posts += 1;
        return HttpResponse.json<BookingCalendarSubscriptionStatus>(
          { active: true, updatedAt, subscriptionUrl: urlFor("c") },
          { headers: { ETag: '"current"' } },
        );
      }),
    );
    renderPopover();

    await user.click(screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.trigger" }));

    expect(
      await screen.findByRole("textbox", { name: "booking:bookableItemDetails.calendarSubscription.copyPrompt" }),
    ).toHaveValue(urlFor("b"));
    expect(posts).toBe(0);
  });

  it("does not generate a missing link while archived", async () => {
    const user = userEvent.setup();
    let posts = 0;
    server.use(
      http.get(path, () =>
        HttpResponse.json<BookingCalendarSubscriptionStatus>(
          { active: false, updatedAt: null, subscriptionUrl: null },
          { headers: { ETag: '"inactive"' } },
        ),
      ),
      http.post(path, () => {
        posts += 1;
        return HttpResponse.json<BookingCalendarSubscriptionStatus>(
          { active: true, updatedAt, subscriptionUrl: urlFor("z") },
          { headers: { ETag: '"current"' } },
        );
      }),
    );
    renderPopover(true);

    await user.click(screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.trigger" }));

    await waitFor(() => {
      const matchingStatuses = screen
        .getAllByRole("status")
        .filter(
          (status) => status.textContent === "booking:bookableItemDetails.calendarSubscription.archivedUnavailable",
        );
      expect(matchingStatuses).toHaveLength(1);
      expect(matchingStatuses[0]).toHaveTextContent(
        "booking:bookableItemDetails.calendarSubscription.archivedUnavailable",
      );
    });
    expect(posts).toBe(0);
  });

  it("retries status failures and rejects a generated link without an ETag", async () => {
    const user = userEvent.setup();
    let gets = 0;
    let posts = 0;
    server.use(
      http.get(path, () => {
        gets += 1;
        return gets === 1
          ? HttpResponse.json<ApiV2Problem | BookingCalendarSubscriptionStatus>(
              { title: "Request failed", code: "errors.api.v2.unexpected", status: 503 },
              { status: 503 },
            )
          : HttpResponse.json<BookingCalendarSubscriptionStatus>(
              { active: false, updatedAt: null, subscriptionUrl: null },
              { headers: { ETag: '"inactive"' } },
            );
      }),
      http.post(path, () => {
        posts += 1;
        return posts === 1
          ? HttpResponse.json<BookingCalendarSubscriptionCreated>(
              { active: true, updatedAt, subscriptionUrl: urlFor("d") },
              { status: 201 },
            )
          : HttpResponse.json<BookingCalendarSubscriptionStatus>(
              { active: true, updatedAt, subscriptionUrl: urlFor("d") },
              { headers: { ETag: '"current"' } },
            );
      }),
    );
    renderPopover();
    await user.click(screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.trigger" }));
    expect(await screen.findByText("booking:bookableItemDetails.calendarSubscription.statusError")).toHaveAttribute(
      "role",
      "alert",
    );
    await user.click(screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.retry" }));
    await user.click(
      await screen.findByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.create" }),
    );
    expect(await screen.findByText("booking:bookableItemDetails.calendarSubscription.generateError")).toHaveAttribute(
      "role",
      "alert",
    );
    expect(
      screen.queryByRole("textbox", { name: "booking:bookableItemDetails.calendarSubscription.copyPrompt" }),
    ).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.retry" }));
    expect(
      await screen.findByRole("textbox", { name: "booking:bookableItemDetails.calendarSubscription.copyPrompt" }),
    ).toHaveValue(urlFor("d"));
  });

  it("creates without a precondition, so a repeated create shows the same link", async () => {
    const user = userEvent.setup();
    let posts = 0;
    server.use(
      http.get(path, () =>
        HttpResponse.json<BookingCalendarSubscriptionStatus>(
          { active: false, updatedAt: null, subscriptionUrl: null },
          { headers: { ETag: '"inactive"' } },
        ),
      ),
      http.post(path, ({ request }) => {
        expect(request.headers.get("If-Match")).toBeNull();
        posts += 1;
        // Another tab created the link first, so the server returns it unchanged.
        return HttpResponse.json(
          { active: true, updatedAt, subscriptionUrl: urlFor("w") },
          { status: 200, headers: { ETag: '"winner"' } },
        );
      }),
    );
    renderPopover();
    await user.click(screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.trigger" }));
    await user.click(
      await screen.findByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.create" }),
    );
    expect(
      await screen.findByRole("textbox", { name: "booking:bookableItemDetails.calendarSubscription.copyPrompt" }),
    ).toHaveValue(urlFor("w"));
    expect(posts).toBe(1);
    expectNoAlert("booking:bookableItemDetails.calendarSubscription.generateError");
  });

  it("replaces the link only after confirmation", async () => {
    const user = userEvent.setup();
    const rotations: (string | null)[] = [];
    server.use(
      http.get(path, () =>
        HttpResponse.json(
          { active: true, updatedAt, subscriptionUrl: urlFor("b") },
          { headers: { ETag: '"current"' } },
        ),
      ),
      http.post(`${path}/rotate`, ({ request }) => {
        rotations.push(request.headers.get("If-Match"));
        return HttpResponse.json(
          { active: true, updatedAt, subscriptionUrl: urlFor("r") },
          { headers: { ETag: '"rotated"' } },
        );
      }),
    );
    renderPopover();
    await user.click(screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.trigger" }));
    await user.click(
      await screen.findByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.replace" }),
    );

    expect(screen.getByText("booking:bookableItemDetails.calendarSubscription.replaceWarning")).toBeVisible();
    await user.click(screen.getByRole("button", { name: "common:actions.cancel" }));
    expect(rotations).toEqual([]);

    await user.click(screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.replace" }));
    await user.click(
      screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.replaceConfirm" }),
    );

    await waitFor(() =>
      expect(
        screen.getByRole("textbox", { name: "booking:bookableItemDetails.calendarSubscription.copyPrompt" }),
      ).toHaveValue(urlFor("r")),
    );
    expect(screen.getByText("booking:bookableItemDetails.calendarSubscription.replaced")).toBeVisible();
    await waitFor(() =>
      expect(
        screen.getByRole("link", { name: "booking:bookableItemDetails.calendarSubscription.google" }),
      ).toHaveFocus(),
    );
    expect(rotations).toEqual(['"current"']);
  });

  it("keeps a link created after the popup closed, without moving focus", async () => {
    const user = userEvent.setup();
    let respond: () => void = () => undefined;
    const responded = new Promise<void>((resolve) => {
      respond = resolve;
    });
    server.use(
      http.get(path, () =>
        HttpResponse.json<BookingCalendarSubscriptionStatus>(
          { active: false, updatedAt: null, subscriptionUrl: null },
          { headers: { ETag: '"inactive"' } },
        ),
      ),
      http.post(path, async () => {
        await responded;
        return HttpResponse.json<BookingCalendarSubscriptionCreated>(
          { active: true, updatedAt, subscriptionUrl: urlFor("a") },
          { headers: { ETag: '"current"' } },
        );
      }),
    );
    const { queryClient } = renderPopover();
    const trigger = screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.trigger" });
    await user.click(trigger);
    await user.click(
      await screen.findByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.create" }),
    );
    await user.click(screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.close" }));
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    const focused = document.activeElement;

    respond();

    await waitFor(() =>
      expect(queryClient.getQueryData(getGetBookingCalendarSubscriptionQueryKey(7))).toMatchObject({
        body: { subscriptionUrl: urlFor("a") },
      }),
    );
    await new Promise((resolve) => requestAnimationFrame(resolve));
    expect(document.activeElement).toBe(focused);
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("shows a reopened popup only its own result when an earlier replace settles", async () => {
    const user = userEvent.setup();
    let respond: () => void = () => undefined;
    const responded = new Promise<void>((resolve) => {
      respond = resolve;
    });
    let current = urlFor("b");
    server.use(
      http.get(path, () =>
        HttpResponse.json({ active: true, updatedAt, subscriptionUrl: current }, { headers: { ETag: '"current"' } }),
      ),
      http.post(`${path}/rotate`, async () => {
        await responded;
        current = urlFor("r");
        return HttpResponse.json(
          { active: true, updatedAt, subscriptionUrl: current },
          { headers: { ETag: '"rotated"' } },
        );
      }),
    );
    renderPopover();
    const trigger = screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.trigger" });
    await user.click(trigger);
    await user.click(
      await screen.findByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.replace" }),
    );
    await user.click(
      screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.replaceConfirm" }),
    );
    await user.click(screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.close" }));
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    await user.click(trigger);
    const copy = await screen.findByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.copy" });
    copy.focus();

    respond();

    await waitFor(() =>
      expect(
        screen.getByRole("textbox", { name: "booking:bookableItemDetails.calendarSubscription.copyPrompt" }),
      ).toHaveValue(urlFor("r")),
    );
    await new Promise((resolve) => requestAnimationFrame(resolve));
    expect(copy).toHaveFocus();
    expect(screen.queryByText("booking:bookableItemDetails.calendarSubscription.replaced")).not.toBeInTheDocument();
  });

  it("keeps a rotated link when an older status request returns afterward", async () => {
    const user = userEvent.setup();
    const staleResponse = Promise.withResolvers<Response>();
    const staleReadStarted = Promise.withResolvers<void>();
    const staleReadReturned = Promise.withResolvers<void>();
    let gets = 0;
    server.use(
      http.get(path, async () => {
        gets += 1;
        if (gets === 2) {
          staleReadStarted.resolve();
          const response = await staleResponse.promise;
          staleReadReturned.resolve();
          return response;
        }
        return HttpResponse.json(
          { active: true, updatedAt, subscriptionUrl: urlFor("b") },
          { headers: { ETag: '"current"' } },
        );
      }),
      http.post(`${path}/rotate`, () =>
        HttpResponse.json(
          { active: true, updatedAt, subscriptionUrl: urlFor("r") },
          { headers: { ETag: '"rotated"' } },
        ),
      ),
    );
    const { queryClient } = renderPopover();
    await user.click(screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.trigger" }));
    const linkField = await screen.findByRole("textbox", {
      name: "booking:bookableItemDetails.calendarSubscription.copyPrompt",
    });
    expect(linkField).toHaveValue(urlFor("b"));

    const statusRefresh = queryClient.refetchQueries({
      queryKey: getGetBookingCalendarSubscriptionQueryKey(7),
      exact: true,
    });
    await staleReadStarted.promise;
    await user.click(screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.replace" }));
    await user.click(
      screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.replaceConfirm" }),
    );
    await waitFor(() => expect(linkField).toHaveValue(urlFor("r")));

    staleResponse.resolve(
      HttpResponse.json({ active: true, updatedAt, subscriptionUrl: urlFor("b") }, { headers: { ETag: '"current"' } }),
    );
    await Promise.all([statusRefresh, staleReadReturned.promise]);
    const cached = queryClient.getQueryData<Awaited<ReturnType<typeof getBookingCalendarSubscription>>>(
      getGetBookingCalendarSubscriptionQueryKey(7),
    );
    expect(cached?.body.subscriptionUrl).toBe(urlFor("r"));
    expect(cached?.headers.get("ETag")).toBe('"rotated"');
    expect(
      screen.getByRole("textbox", { name: "booking:bookableItemDetails.calendarSubscription.copyPrompt" }),
    ).toHaveValue(urlFor("r"));
  });

  it("shows the current link when a replace conflicts", async () => {
    const user = userEvent.setup();
    let gets = 0;
    server.use(
      http.get(path, () => {
        gets += 1;
        return HttpResponse.json(
          { active: true, updatedAt, subscriptionUrl: urlFor(gets === 1 ? "b" : "x") },
          { headers: { ETag: gets === 1 ? '"stale"' : '"elsewhere"' } },
        );
      }),
      http.post(`${path}/rotate`, () =>
        HttpResponse.json<ApiV2Problem | BookingCalendarSubscriptionStatus>(
          { title: "Request failed", status: 412, code: "errors.api.v2.bookingCalendar.subscriptionConflict" },
          { status: 412 },
        ),
      ),
    );
    renderPopover();
    await user.click(screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.trigger" }));
    await user.click(
      await screen.findByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.replace" }),
    );
    await user.click(
      screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.replaceConfirm" }),
    );

    expect(await screen.findByText("booking:bookableItemDetails.calendarSubscription.replaceConflict")).toHaveAttribute(
      "role",
      "alert",
    );
    await waitFor(() =>
      expect(
        screen.getByRole("textbox", { name: "booking:bookableItemDetails.calendarSubscription.copyPrompt" }),
      ).toHaveValue(urlFor("x")),
    );
  });

  it("keeps focus where the user moves while a replace conflict refreshes", async () => {
    const user = userEvent.setup();
    const refreshResponse = Promise.withResolvers<Response>();
    const refreshStarted = Promise.withResolvers<void>();
    let gets = 0;
    server.use(
      http.get(path, async () => {
        gets += 1;
        if (gets === 1) {
          return HttpResponse.json(
            { active: true, updatedAt, subscriptionUrl: urlFor("b") },
            { headers: { ETag: '"current"' } },
          );
        }
        refreshStarted.resolve();
        return refreshResponse.promise;
      }),
      http.post(`${path}/rotate`, () =>
        HttpResponse.json<ApiV2Problem | BookingCalendarSubscriptionStatus>(
          { title: "Request failed", status: 412, code: "errors.api.v2.bookingCalendar.subscriptionConflict" },
          { status: 412 },
        ),
      ),
    );
    renderPopover();
    const refreshedStatus = HttpResponse.json(
      { active: true, updatedAt, subscriptionUrl: urlFor("x") },
      { headers: { ETag: '"elsewhere"' } },
    );
    try {
      await user.click(
        screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.trigger" }),
      );
      const replace = await screen.findByRole("button", {
        name: "booking:bookableItemDetails.calendarSubscription.replace",
      });
      await user.click(replace);
      const confirm = screen.getByRole("button", {
        name: "booking:bookableItemDetails.calendarSubscription.replaceConfirm",
      });
      await user.click(confirm);
      await refreshStarted.promise;

      expect(confirm).toHaveFocus();
      expect(confirm).toHaveAttribute("aria-disabled", "true");
      const linkField = screen.getByRole("textbox", {
        name: "booking:bookableItemDetails.calendarSubscription.copyPrompt",
      });
      await user.click(linkField);
      refreshResponse.resolve(refreshedStatus);

      expect(
        await screen.findByText("booking:bookableItemDetails.calendarSubscription.replaceConflict"),
      ).toHaveAttribute("role", "alert");
      expect(linkField).toHaveFocus();
    } finally {
      refreshResponse.resolve(refreshedStatus);
    }
  });

  it("offers to add the item again after a replace finds the link removed elsewhere", async () => {
    const user = userEvent.setup();
    let active = true;
    server.use(
      http.get(path, () =>
        HttpResponse.json(
          active
            ? { active: true, updatedAt, subscriptionUrl: urlFor("b") }
            : { active: false, updatedAt: null, subscriptionUrl: null },
          { headers: { ETag: active ? '"current"' : '"inactive"' } },
        ),
      ),
      http.post(`${path}/rotate`, () => {
        // Another tab disconnected the link before this replace arrived.
        active = false;
        return HttpResponse.json<ApiV2Problem | BookingCalendarSubscriptionStatus>(
          { title: "Request failed", status: 412, code: "errors.api.v2.bookingCalendar.subscriptionConflict" },
          { status: 412 },
        );
      }),
      http.post(path, () => {
        active = true;
        return HttpResponse.json(
          { active: true, updatedAt, subscriptionUrl: urlFor("n") },
          { status: 201, headers: { ETag: '"new"' } },
        );
      }),
    );
    renderPopover();
    await user.click(screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.trigger" }));
    await user.click(
      await screen.findByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.replace" }),
    );
    await user.click(
      screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.replaceConfirm" }),
    );

    const dialog = screen.getByRole("dialog");
    const status = within(dialog).getByRole("status");
    await waitFor(() =>
      expect(status).toHaveTextContent("booking:bookableItemDetails.calendarSubscription.disconnected"),
    );
    expect(within(dialog).getByRole("status")).toBe(status);
    expect(
      within(dialog).getByRole("button", {
        name: "booking:bookableItemDetails.calendarSubscription.create",
      }),
    ).toHaveFocus();
    await user.click(
      within(dialog).getByRole("button", {
        name: "booking:bookableItemDetails.calendarSubscription.create",
      }),
    );

    expect(
      await screen.findByRole("textbox", { name: "booking:bookableItemDetails.calendarSubscription.copyPrompt" }),
    ).toHaveValue(urlFor("n"));
    expectNoAlert("booking:bookableItemDetails.calendarSubscription.generateError");
  });

  it("disconnects the link and can add the item again", async () => {
    const user = userEvent.setup();
    let active = true;
    let posts = 0;
    server.use(
      http.get(path, () =>
        HttpResponse.json(
          active
            ? { active: true, updatedAt, subscriptionUrl: urlFor("b") }
            : { active: false, updatedAt: null, subscriptionUrl: null },
          { headers: { ETag: active ? '"current"' : '"inactive"' } },
        ),
      ),
      http.delete(path, () => {
        active = false;
        return new HttpResponse(null, { status: 204 });
      }),
      http.post(path, () => {
        posts += 1;
        active = true;
        return HttpResponse.json(
          { active: true, updatedAt, subscriptionUrl: urlFor("n") },
          { status: 201, headers: { ETag: '"new"' } },
        );
      }),
    );
    renderPopover();
    await user.click(screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.trigger" }));
    await user.click(
      await screen.findByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.disconnect" }),
    );
    // Disconnecting breaks subscribed calendars, so it waits for confirmation.
    expect(screen.getByText("booking:bookableItemDetails.calendarSubscription.disconnectWarning")).toBeVisible();
    const dialog = screen.getByRole("dialog");
    const status = within(dialog).getByRole("status");
    expect(status).toBeEmptyDOMElement();
    await user.click(
      screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.disconnectConfirm" }),
    );

    expect(status).toHaveClass("sr-only");
    await waitFor(() =>
      expect(status).toHaveTextContent("booking:bookableItemDetails.calendarSubscription.disconnected"),
    );
    expect(within(dialog).getByRole("status")).toBe(status);
    expect(posts).toBe(0);
    await user.click(
      within(dialog).getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.create" }),
    );
    expect(
      await screen.findByRole("textbox", { name: "booking:bookableItemDetails.calendarSubscription.copyPrompt" }),
    ).toHaveValue(urlFor("n"));
    expect(posts).toBe(1);
  });

  it.each(["fails", "still returns the link"] as const)(
    "restores focus to a visible calendar link when a disconnect refresh %s",
    async (refreshResult) => {
      const user = userEvent.setup();
      let gets = 0;
      server.use(
        http.get(path, () => {
          gets += 1;
          if (gets > 1 && refreshResult === "fails")
            return HttpResponse.json<ApiV2Problem | BookingCalendarSubscriptionStatus>(
              { title: "Request failed", code: "errors.api.v2.unexpected", status: 503 },
              { status: 503 },
            );
          return HttpResponse.json(
            { active: true, updatedAt, subscriptionUrl: urlFor("b") },
            { headers: { ETag: '"current"' } },
          );
        }),
        http.delete(path, () => new HttpResponse(null, { status: 204 })),
      );
      renderPopover();

      await user.click(
        screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.trigger" }),
      );
      const google = await screen.findByRole("link", {
        name: "booking:bookableItemDetails.calendarSubscription.google",
      });
      await user.click(
        screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.disconnect" }),
      );
      await user.click(
        screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.disconnectConfirm" }),
      );

      await waitFor(() => expect(google).toHaveFocus());
      expect(document.activeElement).not.toBe(document.body);
    },
  );

  it("copies the link and reports a clipboard failure without moving focus", async () => {
    const user = userEvent.setup();
    server.use(
      http.get(path, () =>
        HttpResponse.json<BookingCalendarSubscriptionStatus>(
          { active: true, updatedAt, subscriptionUrl: urlFor("e") },
          { headers: { ETag: '"current"' } },
        ),
      ),
    );
    renderPopover();
    await user.click(screen.getByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.trigger" }));
    const copy = await screen.findByRole("button", { name: "booking:bookableItemDetails.calendarSubscription.copy" });
    const status = screen.getByRole("status");
    const alert = screen.getByRole("alert");
    expect(status).toHaveClass("sr-only");
    expect(status).toBeEmptyDOMElement();

    await user.click(copy);
    await waitFor(() => expect(status).toHaveTextContent("booking:bookableItemDetails.calendarSubscription.copied"));
    expect(screen.getByRole("status")).toBe(status);
    expect(status).toHaveTextContent("booking:bookableItemDetails.calendarSubscription.copied");
    expect(copy).toHaveFocus();

    vi.spyOn(navigator.clipboard, "writeText").mockRejectedValueOnce(new Error("denied"));
    await user.click(copy);
    expect(await screen.findByText("booking:bookableItemDetails.calendarSubscription.copyError")).toHaveAttribute(
      "role",
      "alert",
    );
    expect(screen.getByRole("status")).toBe(status);
    expect(screen.getByRole("alert")).toBe(alert);
    expect(copy).toHaveFocus();
  });
});

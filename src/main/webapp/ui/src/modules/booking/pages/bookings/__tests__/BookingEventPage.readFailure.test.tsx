import "@/__tests__/__mocks__/matchMedia";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { RouterProvider } from "@tanstack/react-router";
import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import { Suspense } from "react";
import { afterAll, beforeAll, expect, it, vi } from "vitest";
import { oauthTokenHandler } from "@/__tests__/mocks/oauthTokenMocks";
import { server } from "@/__tests__/mswServer";
import { getGetMyBookingPreferencesQueryKey } from "@/modules/common/api/v2/generated/users/users";
import { bookableItemFixtures, collectionPage } from "../../bookable-items/mocks/bookableItemsMocks";
import { inheritedBrowserBookingPreferences } from "../../preferences/bookingPreferencesFixtures";
import { bookingEventFixture, createBookingEventTestRouter } from "./bookingEventTestHarness";
import { bookingScheduleHandler, ResizeObserverStub } from "./bookingFormTestHarness";

beforeAll(() => vi.stubGlobal("ResizeObserver", ResizeObserverStub));
afterAll(() => vi.unstubAllGlobals());

const document = {
  ...bookingEventFixture,
  version: 7,
  target: {
    ...bookingEventFixture.target,
    value: { id: 123, name: "Confocal microscope", deleted: false },
  },
  start: "2026-10-19T08:00:00Z",
  end: "2026-10-19T10:00:00Z",
};

function renderEdit() {
  server.use(oauthTokenHandler(), bookingScheduleHandler([]));
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  queryClient.setQueryData(getGetMyBookingPreferencesQueryKey(), inheritedBrowserBookingPreferences);
  const router = createBookingEventTestRouter("/booking/calendar/bookings/41/edit");
  return {
    ...render(
      <QueryClientProvider client={queryClient}>
        <Suspense fallback={null}>
          <RouterProvider router={router as never} />
        </Suspense>
      </QueryClientProvider>,
    ),
    router,
    queryClient,
  };
}

const purposeBox = () => screen.findByRole("textbox", { name: "booking:bookings.form.purpose" });
const configs = () =>
  http.get("/api/v2/booking-configurations", () => HttpResponse.json(collectionPage([bookableItemFixtures[0]])));

it("keeps the draft when a background read fails, and offers to read again", async () => {
  const user = userEvent.setup();
  let gets = 0;
  let fail = false;
  server.use(
    http.get("/api/v2/bookings/41", () => {
      gets += 1;
      return fail ? new HttpResponse(null, { status: 503 }) : HttpResponse.json(document);
    }),
    configs(),
  );
  renderEdit();
  await user.type(await purposeBox(), " my draft");
  fail = true;
  const before = gets;
  await act(async () => {
    window.dispatchEvent(new Event("visibilitychange"));
  });
  await waitFor(() => expect(gets).toBeGreaterThan(before));
  expect(
    await screen.findByText("booking:bookings.details.loadFailedDescription", {}, { timeout: 25_000 }),
  ).toBeVisible();
  expect(await purposeBox()).toHaveDisplayValue(/my draft/);
  fail = false;
  await user.click(screen.getByRole("button", { name: "common:actions.retry" }));
  await waitFor(() =>
    expect(screen.queryByText("booking:bookings.details.loadFailedDescription")).not.toBeInTheDocument(),
  );
  expect(await purposeBox()).toHaveDisplayValue(/my draft/);
});

it("keeps the draft and the uncertain outcome when the read after a failed save also fails", async () => {
  const user = userEvent.setup();
  let fail = false;
  server.use(
    http.get("/api/v2/bookings/41", () =>
      fail ? new HttpResponse(null, { status: 503 }) : HttpResponse.json(document),
    ),
    configs(),
    http.patch("/api/v2/bookings/41", () => {
      fail = true;
      return new HttpResponse(null, { status: 503 });
    }),
  );
  renderEdit();
  await user.type(await purposeBox(), " my draft");
  await user.click(screen.getByRole("button", { name: "booking:bookings.form.save" }));
  expect(await screen.findByText("booking:bookings.errors.outcomeUncertain", {}, { timeout: 25_000 })).toBeVisible();
  expect(
    await screen.findByText("booking:bookings.details.loadFailedDescription", {}, { timeout: 25_000 }),
  ).toBeVisible();
  expect(await purposeBox()).toHaveDisplayValue(/my draft/);
});

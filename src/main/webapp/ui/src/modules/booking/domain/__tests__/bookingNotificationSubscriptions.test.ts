import { HttpResponse, http } from "msw";
import { describe, expect, it } from "vitest";
import { server } from "@/__tests__/mswServer";
import { ApiV2ProblemError } from "@/modules/common/api/v2/ApiV2ProblemError";
import type { ApiV2Problem } from "@/modules/common/api/v2/generated/models/apiV2Problem";
import type { BookingNotificationSubscriptionReplacement } from "@/modules/common/api/v2/generated/models/bookingNotificationSubscriptionReplacement";
import type { BookingNotificationSubscriptionStatus } from "@/modules/common/api/v2/generated/models/bookingNotificationSubscriptionStatus";
import {
  fetchBookingNotificationSubscription,
  replaceBookingNotificationSubscription,
} from "../bookingNotificationSubscriptions";

const subscription = (
  configurationId: number,
  enabled = false,
  _version = 0,
): BookingNotificationSubscriptionStatus => ({
  configurationId,
  enabled,
  createdEnabled: true,
  cancelledEnabled: true,
  emailEnabled: false,
});

describe("booking notification subscriptions", () => {
  it("round trips the item state with its validator", async () => {
    let itemBody: unknown;
    server.use(
      http.get<never, never, BookingNotificationSubscriptionStatus>(
        "/api/v2/booking-configurations/7/notification-subscription",
        () => HttpResponse.json(subscription(7)),
      ),
      http.put<never, BookingNotificationSubscriptionReplacement, BookingNotificationSubscriptionStatus>(
        "/api/v2/booking-configurations/7/notification-subscription",
        async ({ request }) => {
          expect(request.headers.get("If-Match")).toBe('"v0-110"');
          itemBody = await request.json();
          return HttpResponse.json(subscription(7, true, 1));
        },
      ),
    );

    expect((await fetchBookingNotificationSubscription(7)).body).toEqual(subscription(7));
    expect((await replaceBookingNotificationSubscription(7, true, '"v0-110"')).body).toEqual(subscription(7, true, 1));
    expect(itemBody).toEqual({ enabled: true });
  });

  it("preserves a 412 subscription conflict as an API problem", async () => {
    server.use(
      http.put("/api/v2/booking-configurations/7/notification-subscription", () =>
        HttpResponse.json<ApiV2Problem>(
          {
            status: 412,
            title: "Subscription conflict",
            code: "errors.api.v2.bookingNotifications.subscriptionConflict",
          },
          { status: 412 },
        ),
      ),
    );

    await expect(replaceBookingNotificationSubscription(7, true, '"v0-110"')).rejects.toBeInstanceOf(ApiV2ProblemError);
  });
});

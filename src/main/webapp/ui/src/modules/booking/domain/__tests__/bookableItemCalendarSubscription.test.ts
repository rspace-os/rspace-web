import { Temporal } from "@js-temporal/polyfill";
import { HttpResponse, http } from "msw";
import { describe, expect, it } from "vitest";
import { server } from "@/__tests__/mswServer";
import { ApiV2ProblemError } from "@/modules/common/api/v2/ApiV2ProblemError";
import { getBookingCalendarSubscription } from "@/modules/common/api/v2/generated/booking-configurations/booking-configurations";
import type { ApiV2Problem } from "@/modules/common/api/v2/generated/models/apiV2Problem";
import { getUserBookingCalendarSubscription } from "@/modules/common/api/v2/generated/users/users";
import {
  bookableItemCalendarSubscriptionQuery,
  calendarApplicationUrls,
  createUserCalendarSubscription,
  revokeUserCalendarSubscription,
  rotateUserCalendarSubscription,
  userCalendarSubscriptionQuery,
} from "../bookableItemCalendarSubscription";

const path = "/api/v2/booking-configurations/7/calendar-subscription";
const timestamp = "2026-08-27T12:00:00.000Z";

async function fetchCalendarSubscriptionStatus(configurationId: number, signal?: AbortSignal) {
  const { select } = bookableItemCalendarSubscriptionQuery(configurationId);
  return select?.(await getBookingCalendarSubscription(configurationId, { signal }));
}

describe("bookable item calendar subscription client", () => {
  it("gets and validates inactive and active status with the current URL", async () => {
    let request: Request | undefined;
    server.use(
      http.get(path, ({ request: received }) => {
        request = received;
        return HttpResponse.json(
          { active: false, updatedAt: null, subscriptionUrl: null },
          { headers: { ETag: '"inactive"' } },
        );
      }),
    );

    await expect(fetchCalendarSubscriptionStatus(7, new AbortController().signal)).resolves.toEqual({
      active: false,
      updatedAt: null,
      subscriptionUrl: null,
      etag: '"inactive"',
    });
    expect(request?.method).toBe("GET");

    const subscriptionUrl = "https://example.test/feed.ics?token=current";
    server.use(
      http.get(path, () =>
        HttpResponse.json({ active: true, updatedAt: timestamp, subscriptionUrl }, { headers: { ETag: '"current"' } }),
      ),
    );
    const active = await fetchCalendarSubscriptionStatus(7);
    expect(active).toEqual({
      active: true,
      updatedAt: Temporal.Instant.from(timestamp),
      subscriptionUrl,
      etag: '"current"',
    });
  });

  it("rejects status shapes that violate the active timestamp contract", async () => {
    server.use(http.get(path, () => HttpResponse.json({ active: false, updatedAt: timestamp, subscriptionUrl: null })));
    await expect(fetchCalendarSubscriptionStatus(7)).rejects.toThrow();

    server.use(http.get(path, () => HttpResponse.json({ active: true, updatedAt: null, subscriptionUrl: null })));
    await expect(fetchCalendarSubscriptionStatus(7)).rejects.toThrow();

    // An active link always carries its URL.
    server.use(http.get(path, () => HttpResponse.json({ active: true, updatedAt: timestamp, subscriptionUrl: null })));
    await expect(fetchCalendarSubscriptionStatus(7)).rejects.toThrow();

    server.use(
      http.get(path, () =>
        HttpResponse.json({ active: true, updatedAt: timestamp, subscriptionUrl: "javascript:alert(1)" }),
      ),
    );
    await expect(fetchCalendarSubscriptionStatus(7)).rejects.toThrow();
  });

  it("parses a 403 API problem", async () => {
    const status = 403;
    server.use(
      http.get(path, () =>
        HttpResponse.json<ApiV2Problem>(
          { status, title: "Forbidden", code: `problem.${status}`, detail: "Safe detail" },
          { status },
        ),
      ),
    );
    const request = fetchCalendarSubscriptionStatus(7);
    await expect(request).rejects.toEqual(expect.any(ApiV2ProblemError));
    await expect(request).rejects.toMatchObject({ status, code: `problem.${status}` });
  });
});

describe("calendar application URLs", () => {
  it("converts only the HTTP scheme and encodes complete application URLs", () => {
    const feed = "https://rspace.example/context/public/booking/calendars/feed.ics?token=a_b-c";
    const webcal = "webcal://rspace.example/context/public/booking/calendars/feed.ics?token=a_b-c";
    expect(calendarApplicationUrls(feed.replace("https://", "http://")).apple).toBe(webcal);
    expect(() => calendarApplicationUrls("ftp://rspace.example/feed.ics")).toThrow();
    expect(calendarApplicationUrls(feed)).toEqual({
      apple: webcal,
      google: `https://calendar.google.com/calendar/r?cid=${encodeURIComponent(webcal)}`,
      other: webcal,
    });
  });
});

describe("user booking calendar subscription client", () => {
  const userPath = "/api/v2/users/me/booking-calendar-subscription";

  it("uses the user-scoped endpoint for status, creation, rotation, and revocation", async () => {
    const methods: string[] = [];
    server.use(
      http.get(userPath, ({ request }) => {
        methods.push(request.method);
        return HttpResponse.json(
          { active: false, updatedAt: null, subscriptionUrl: null },
          { headers: { ETag: '"inactive"' } },
        );
      }),
      http.post(userPath, ({ request }) => {
        methods.push(request.method);
        expect(request.headers.get("If-Match")).toBeNull();
        return HttpResponse.json(
          {
            active: true,
            updatedAt: timestamp,
            subscriptionUrl: "https://example.test/feed.ics?token=user",
          },
          { status: 201, headers: { ETag: '"subscription-0"' } },
        );
      }),
      http.post(`${userPath}/rotate`, ({ request }) => {
        methods.push(`${request.method} rotate`);
        expect(request.headers.get("If-Match")).toBe('"subscription-0"');
        return HttpResponse.json(
          { active: true, updatedAt: timestamp, subscriptionUrl: "https://example.test/feed.ics?token=next" },
          { headers: { ETag: '"subscription-1"' } },
        );
      }),
      http.delete(userPath, ({ request }) => {
        methods.push(request.method);
        return new HttpResponse(null, { status: 204 });
      }),
    );

    await expect(
      (async () => userCalendarSubscriptionQuery().select?.(await getUserBookingCalendarSubscription()))(),
    ).resolves.toMatchObject({
      active: false,
      etag: '"inactive"',
    });
    await expect(createUserCalendarSubscription()).resolves.toMatchObject({
      active: true,
      etag: '"subscription-0"',
    });
    await expect(rotateUserCalendarSubscription('"subscription-0"')).resolves.toMatchObject({
      etag: '"subscription-1"',
    });
    await expect(revokeUserCalendarSubscription()).resolves.toBeUndefined();
    expect(methods).toEqual(["GET", "POST", "POST rotate", "DELETE"]);
  });

  it("rejects malformed creation documents", async () => {
    server.use(
      http.post(userPath, () =>
        HttpResponse.json({ active: false, updatedAt: null, subscriptionUrl: "javascript:alert(1)" }),
      ),
    );
    await expect(createUserCalendarSubscription()).rejects.toThrow();
  });
});

import type { APIResponse, Page, Request, Response } from "@playwright/test";

type HttpMethod = "GET" | "POST" | "DELETE";

/**
 * Runs `trigger`, waits for the matching response and returns it.
 * Throws on an HTTP error, so a failed request is reported as such instead of as a later timeout.
 */
export async function responseTo(
  page: Page,
  method: HttpMethod,
  matchesUrl: (url: URL) => boolean,
  trigger: () => Promise<void>,
): Promise<Response> {
  const responsePromise = page.waitForResponse(
    (response) => response.request().method() === method && matchesUrl(new URL(response.url())),
  );
  const [response] = await Promise.all([responsePromise, Promise.resolve().then(trigger)]);
  await assertOk(response, method);
  return response;
}

/**
 * Reads the body only on failure. Reading every successful body failed on WebKit in the iRODS login
 * flow with "Response body is not available for a response that was navigated away from".
 */
export async function assertOk(response: Response | APIResponse, action: string): Promise<void> {
  if (!response.ok()) {
    const body = await response.text();
    throw new Error(
      `${action} ${new URL(response.url()).pathname} failed: HTTP ${response.status()} ${body.slice(0, 300)}`,
    );
  }
}

/** Legacy ajax endpoints report a rejected request as HTTP 200 with `success: false`. */
export function assertAjaxSuccess(body: string, action: string): void {
  let parsed: { success?: boolean };
  try {
    parsed = JSON.parse(body) as { success?: boolean };
  } catch {
    throw new Error(`${action} did not return JSON: ${body.slice(0, 300)}`);
  }
  if (parsed.success !== true) {
    throw new Error(`${action} was rejected: ${body}`);
  }
}

export type HeldRequests = {
  /** Resolves once the first matching request has arrived. */
  requested: Promise<void>;
  /** Lets every held request, and any later one, through. */
  release: () => void;
  /** How many matching requests have arrived so far. */
  count: () => number;
};

/** Holds every request matching `matches` until `release` is called. Call before the page sends them. */
export async function holdRequests(page: Page, matches: (request: Request) => boolean): Promise<HeldRequests> {
  let release = () => {};
  const released = new Promise<void>((resolve) => {
    release = resolve;
  });
  let markRequested = () => {};
  const requested = new Promise<void>((resolve) => {
    markRequested = resolve;
  });
  let count = 0;
  await page.route(
    () => true,
    async (route) => {
      if (matches(route.request())) {
        count++;
        markRequested();
        await released;
      }
      await route.fallback();
    },
  );
  return { requested, release, count: () => count };
}

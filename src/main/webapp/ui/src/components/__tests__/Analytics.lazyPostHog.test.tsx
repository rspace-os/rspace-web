import { describe, expect, test, vi } from "vitest";
import { availabilityOf, POSTHOG_SETTINGS, renderRoot, replyWithSettings } from "./analyticsTestRoots";

const postHog = vi.hoisted(() => ({ init: vi.fn(), capture: vi.fn() }));

vi.mock("posthog-js", () => ({ default: { init: postHog.init, capture: postHog.capture } }));

describe("Analytics with PostHog", () => {
  test("each root can track as soon as it observes readiness", async () => {
    replyWithSettings(POSTHOG_SETTINGS);

    await renderRoot("first");
    await renderRoot("second");

    expect(await availabilityOf("first").findByText("true")).toBeInTheDocument();
    expect(await availabilityOf("second").findByText("true")).toBeInTheDocument();
    expect(postHog.init).toHaveBeenCalledTimes(1);
    expect(postHog.init).toHaveBeenCalledWith("test-key", { api_host: "https://posthog.invalid" });
    expect(postHog.capture.mock.calls).toEqual([
      ["ready", undefined],
      ["ready", undefined],
    ]);
  });
});

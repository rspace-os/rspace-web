import { act } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import { availabilityOf, POSTHOG_SETTINGS, renderRoot, replyWithSettings } from "./analyticsTestRoots";

vi.mock("../postHogAnalytics", () => {
  throw new Error("Failed to fetch dynamically imported module");
});

describe("Analytics when the PostHog chunk fails to load", () => {
  let restoreConsole: () => void;

  beforeEach(() => {
    restoreConsole = silenceConsole(["warn"], ["Could not load PostHog"]);
  });

  afterEach(() => {
    restoreConsole();
  });

  test("analytics stay unavailable for the page and children stay usable", async () => {
    replyWithSettings(POSTHOG_SETTINGS);

    await renderRoot("first");
    expect(await availabilityOf("first").findByText("false")).toBeInTheDocument();

    // The cached failure updates the second root as it mounts.
    await act(() => renderRoot("second"));
    expect(await availabilityOf("second").findByText("false")).toBeInTheDocument();

    expect(console.warn).toHaveBeenCalledTimes(1);
  });
});

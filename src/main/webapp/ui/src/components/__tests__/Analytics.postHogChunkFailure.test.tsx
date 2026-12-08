import { screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import { POSTHOG_SETTINGS, renderRoot, replyWithSettings } from "./analyticsTestRoots";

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
    expect(await screen.findByText("false", { selector: "[data-testid='first']" })).toBeInTheDocument();

    await renderRoot("second");
    expect(await screen.findByText("false", { selector: "[data-testid='second']" })).toBeInTheDocument();

    expect(console.warn).toHaveBeenCalledTimes(1);
  });
});

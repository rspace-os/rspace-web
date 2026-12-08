import { screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { POSTHOG_SETTINGS, renderRoot, replyWithSettings } from "./analyticsTestRoots";

// The factory runs only if something imports posthog-js. No test here may.
const postHog = vi.hoisted(() => ({ loaded: false }));

vi.mock("posthog-js", () => {
  postHog.loaded = true;
  return { default: { init: vi.fn(), capture: vi.fn() } };
});

describe("Analytics does not load PostHog", () => {
  test("when analytics are disabled", async () => {
    replyWithSettings({ analyticsEnabled: false });

    await renderRoot("disabled");

    expect(await screen.findByText("false", { selector: "[data-testid='disabled']" })).toBeInTheDocument();
    expect(postHog.loaded).toBe(false);
  });

  describe("with Segment", () => {
    let scriptsBefore: Set<Element>;

    beforeEach(() => {
      scriptsBefore = new Set(document.head.querySelectorAll("script"));
      // The Segment snippet inserts its script before the first script element.
      document.head.appendChild(document.createElement("script"));
    });

    afterEach(() => {
      // @ts-expect-error window.analytics is not optional in its declaration
      delete window.analytics;
      for (const script of document.head.querySelectorAll("script")) {
        if (!scriptsBefore.has(script)) script.remove();
      }
    });

    test("when the settings select Segment", async () => {
      replyWithSettings({ ...POSTHOG_SETTINGS, analyticsServerType: "segment" });

      await renderRoot("segment");

      expect(await screen.findByText("true", { selector: "[data-testid='segment']" })).toBeInTheDocument();
      expect(postHog.loaded).toBe(false);
    });
  });
});

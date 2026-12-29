import { render, screen } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import { server } from "@/__tests__/mswServer";

// Counts attempts to import posthog-js, and fails each one as a missing chunk would.
const postHog = vi.hoisted(() => ({ imports: 0 }));

vi.mock("react", async (importOriginal) => importOriginal());
vi.mock("posthog-js", () => {
  postHog.imports++;
  throw new Error("Failed to fetch dynamically imported module");
});

beforeEach(() => {
  vi.resetModules();
  Reflect.deleteProperty(window, "analytics");
});

afterEach(() => {
  document.querySelectorAll('script[src^="https://cdn.segment.com/analytics.js/"]').forEach((script) => {
    script.remove();
  });
});

async function renderAnalytics(settings: Record<string, unknown>) {
  server.use(http.get("/public/analyticsProperties", () => HttpResponse.json(settings)));
  const { default: Analytics } = await import("../Analytics");
  const { default: AnalyticsContext } = await import("@/stores/contexts/Analytics");
  const { observer } = await import("mobx-react-lite");
  const { useContext } = await import("react");
  const Status = observer(() => <output>{String(useContext(AnalyticsContext).isAvailable)}</output>);
  render(
    <Analytics>
      <Status />
    </Analytics>,
  );
}

it("does not import PostHog when analytics are disabled", async () => {
  await renderAnalytics({ analyticsEnabled: false });
  expect(await screen.findByText("false")).toBeInTheDocument();
  expect(postHog.imports).toBe(0);
});

it("does not import PostHog for Segment", async () => {
  // The Segment snippet inserts its script before the first script on the page.
  const entrypoint = document.createElement("script");
  document.head.appendChild(entrypoint);
  try {
    await renderAnalytics({ analyticsEnabled: true, analyticsServerType: "segment", analyticsServerKey: "key" });
    expect(await screen.findByText("true")).toBeInTheDocument();
    expect(postHog.imports).toBe(0);
  } finally {
    entrypoint.remove();
  }
});

it("leaves analytics unavailable when the PostHog chunk fails to load", async () => {
  const restoreConsole = silenceConsole(["warn"], ["Could not load PostHog"]);
  try {
    await renderAnalytics({ analyticsEnabled: true, analyticsServerType: "posthog", analyticsServerKey: "key" });
    expect(await screen.findByText("false")).toBeInTheDocument();
    expect(console.warn).toHaveBeenCalledTimes(1);
  } finally {
    restoreConsole();
  }
});

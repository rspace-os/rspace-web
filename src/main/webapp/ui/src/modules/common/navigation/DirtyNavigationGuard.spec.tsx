import "@/modules/common/styles/index.css";
import {
  createBrowserHistory,
  createRootRoute,
  createRoute,
  createRouter,
  Outlet,
  type RouterHistory,
  RouterProvider,
} from "@tanstack/react-router";
import { cleanup, render } from "@testing-library/react";
import { useEffect, useState } from "react";
import { afterEach, describe, expect, test } from "vitest";
import { page } from "vitest/browser";
import { createRealI18nWrapper } from "@/__tests__/helpers/realI18n";
import commonEnglish from "@/modules/common/i18n/locales/en-US/common.json";
import { DirtyNavigationProvider, useDirtyNavigationGuard } from "./DirtyNavigationGuard";
import { leaveWithoutPrompt } from "./leaveWithoutPrompt";

type SubmissionOutcome = "success" | "failure";
type HarnessControls = {
  settleSubmission?: (outcome: SubmissionOutcome) => void;
};

let history: RouterHistory | undefined;

afterEach(() => {
  cleanup();
  history?.destroy();
  history = undefined;
  window.history.replaceState(null, "root", "/");
});

function PrimaryEditor({ onSaveAndLeave, controls }: { onSaveAndLeave: () => void; controls: HarnessControls }) {
  const [draft, setDraft] = useState("Primary draft");
  const [dirty, setDirty] = useState(false);
  const [pending, setPending] = useState(false);
  const { release } = useDirtyNavigationGuard({ dirty, pending });

  useEffect(() => {
    controls.settleSubmission = (outcome) => {
      setPending(false);
      if (outcome === "success") setDirty(false);
    };
    return () => {
      controls.settleSubmission = undefined;
    };
  }, [controls]);

  return (
    <section aria-label="Primary editor">
      <label>
        {"Primary editor draft"}
        <input
          value={draft}
          onChange={(event) => {
            setDraft(event.currentTarget.value);
            setDirty(true);
          }}
        />
      </label>
      <p>{dirty ? "Primary editor: unsaved" : "Primary editor: saved"}</p>
      <button
        type="button"
        onClick={() => {
          setDirty(false);
          release();
          onSaveAndLeave();
        }}
      >
        {"Save and leave"}
      </button>
      <button type="button" onClick={() => setPending(true)}>
        {"Start submission"}
      </button>
    </section>
  );
}

function OtherEditor() {
  const [draft, setDraft] = useState("Other draft");
  const [dirty, setDirty] = useState(false);
  useDirtyNavigationGuard({ dirty });

  return (
    <section aria-label="Other editor">
      <label>
        {"Other editor draft"}
        <input
          value={draft}
          onChange={(event) => {
            setDraft(event.currentTarget.value);
            setDirty(true);
          }}
        />
      </label>
      <p>{dirty ? "Other editor: unsaved" : "Other editor: saved"}</p>
    </section>
  );
}

function SourcePage({
  hasOtherEditor,
  onNavigate,
  controls,
}: {
  hasOtherEditor: boolean;
  onNavigate: () => void;
  controls: HarnessControls;
}) {
  return (
    <main>
      <h1>{"Source editor"}</h1>
      <PrimaryEditor onSaveAndLeave={onNavigate} controls={controls} />
      {hasOtherEditor && <OtherEditor />}
      <button type="button" onClick={onNavigate}>
        {"Attempt leave"}
      </button>
    </main>
  );
}

async function renderHarness({
  hasOtherEditor = false,
  withBackHistory = false,
}: {
  hasOtherEditor?: boolean;
  withBackHistory?: boolean;
} = {}) {
  window.history.replaceState(null, "source", withBackHistory ? "/earliest" : "/source");
  const browserHistory = createBrowserHistory();
  if (withBackHistory) {
    browserHistory.push("/destination");
    browserHistory.flush();
    browserHistory.push("/source");
    browserHistory.flush();
  }
  history = browserHistory;
  const controls: HarnessControls = {};
  let navigateToDestination = () => {};

  const rootRoute = createRootRoute({
    component: () => (
      <DirtyNavigationProvider>
        <Outlet />
      </DirtyNavigationProvider>
    ),
  });
  const sourceRoute = createRoute({
    getParentRoute: () => rootRoute,
    path: "source",
    component: () => (
      <SourcePage hasOtherEditor={hasOtherEditor} onNavigate={navigateToDestination} controls={controls} />
    ),
  });
  const destinationRoute = createRoute({
    getParentRoute: () => rootRoute,
    path: "destination",
    component: () => <h1>{"Destination"}</h1>,
  });
  const earliestRoute = createRoute({
    getParentRoute: () => rootRoute,
    path: "earliest",
    component: () => <h1>{"Earliest"}</h1>,
  });
  const router = createRouter({
    routeTree: rootRoute.addChildren([sourceRoute, destinationRoute, earliestRoute]),
    history,
  });
  navigateToDestination = () => browserHistory.push("/destination");

  const wrapper = await createRealI18nWrapper({ resources: { common: commonEnglish }, defaultNS: "common" });
  render(<RouterProvider router={router} />, { wrapper });
  await expect.element(page.getByRole("heading", { name: "Source editor" })).toBeVisible();
  return { controls, browserHistory };
}

const dialog = () => page.getByRole("alertdialog", { name: "Leave the editor?" });
const primaryDraft = () => page.getByLabelText("Primary editor draft");
const otherDraft = () => page.getByLabelText("Other editor draft");

function settleSubmission(controls: HarnessControls, outcome: SubmissionOutcome) {
  if (!controls.settleSubmission) throw new Error("Submission settlement is unavailable");
  controls.settleSubmission(outcome);
}

describe("DirtyNavigationProvider", () => {
  test.each(["Leave", "Cancel"] as const)(
    "keeps the first Back destination after a second Back and %s",
    async (action) => {
      const { browserHistory } = await renderHarness({ withBackHistory: true });
      await primaryDraft().fill("Uncommitted draft");

      browserHistory.back();
      await expect.element(dialog()).toBeVisible();
      await expect.poll(() => window.location.pathname).toBe("/source");

      const rolledBack = new Promise<void>((resolve) => {
        const onPop = () => {
          if (window.location.pathname !== "/source") return;
          window.removeEventListener("popstate", onPop);
          resolve();
        };
        window.addEventListener("popstate", onPop);
      });
      browserHistory.back();
      await rolledBack;
      await expect.element(dialog()).toBeVisible();
      await dialog().getByRole("button", { name: action }).click();

      if (action === "Leave") {
        await expect.element(page.getByRole("heading", { name: "Destination" })).toBeVisible();
        expect(window.location.pathname).toBe("/destination");
      } else {
        await expect.element(page.getByRole("heading", { name: "Source editor" })).toBeVisible();
        await expect.element(primaryDraft()).toHaveValue("Uncommitted draft");
        expect(window.location.pathname).toBe("/source");
      }
      await expect.element(dialog()).not.toBeInTheDocument();
    },
  );

  test("does not prompt when a saved editor immediately redirects by itself", async () => {
    await renderHarness();
    await primaryDraft().fill("Saved primary draft");

    await page.getByRole("button", { name: "Save and leave" }).click();

    await expect.element(page.getByRole("heading", { name: "Destination" })).toBeVisible();
    expect(window.location.pathname).toBe("/destination");
    await expect.element(dialog()).not.toBeInTheDocument();
  });

  test("asks once after saving one editor and cancel keeps the other draft", async () => {
    await renderHarness({ hasOtherEditor: true });
    await primaryDraft().fill("Saved primary draft");
    await otherDraft().fill("Keep this other draft");

    await page.getByRole("button", { name: "Save and leave" }).click();

    await expect.element(dialog()).toBeVisible();
    await expect.poll(() => page.getByRole("alertdialog").all().length).toBe(1);
    await expect.element(page.getByText("Primary editor: saved", { exact: true })).toBeVisible();
    await expect.element(page.getByText("Other editor: unsaved", { exact: true })).toBeVisible();
    await dialog().getByRole("button", { name: "Cancel" }).click();

    await expect.element(page.getByRole("heading", { name: "Source editor" })).toBeVisible();
    await expect.element(otherDraft()).toHaveValue("Keep this other draft");
    expect(window.location.pathname).toBe("/source");
  });

  test("keeps Cancel available and disables Leave while a submission is pending", async () => {
    await renderHarness();
    await primaryDraft().fill("Unsaved submission draft");
    await page.getByRole("button", { name: "Start submission" }).click();
    await page.getByRole("button", { name: "Attempt leave" }).click();

    await expect.element(dialog()).toBeVisible();
    await expect.element(dialog().getByRole("button", { name: "Cancel" })).toBeEnabled();
    await expect.element(dialog().getByRole("button", { name: "Leave" })).toBeDisabled();
    await dialog().getByRole("button", { name: "Cancel" }).click();

    await expect.element(page.getByRole("heading", { name: "Source editor" })).toBeVisible();
    await expect.element(primaryDraft()).toHaveValue("Unsaved submission draft");
    expect(window.location.pathname).toBe("/source");
  });

  test("resumes a held navigation after success when no editor still blocks", async () => {
    const { controls } = await renderHarness();
    await primaryDraft().fill("Submitted draft");
    await page.getByRole("button", { name: "Start submission" }).click();
    await page.getByRole("button", { name: "Attempt leave" }).click();
    await expect.element(dialog()).toBeVisible();

    settleSubmission(controls, "success");

    await expect.element(page.getByRole("heading", { name: "Destination" })).toBeVisible();
    expect(window.location.pathname).toBe("/destination");
  });

  test("keeps the prompt after submission success if another editor is still dirty", async () => {
    const { controls } = await renderHarness({ hasOtherEditor: true });
    await primaryDraft().fill("Submitted draft");
    await otherDraft().fill("Keep this other draft");
    await page.getByRole("button", { name: "Start submission" }).click();
    await page.getByRole("button", { name: "Attempt leave" }).click();
    await expect.element(dialog()).toBeVisible();

    settleSubmission(controls, "success");

    await expect.element(dialog()).toBeVisible();
    await expect.element(dialog().getByRole("button", { name: "Leave" })).toBeEnabled();
    await dialog().getByRole("button", { name: "Cancel" }).click();
    await expect.element(otherDraft()).toHaveValue("Keep this other draft");
    expect(window.location.pathname).toBe("/source");
  });

  test("leaves a failed submission dirty and continues to block later navigation", async () => {
    const { controls } = await renderHarness();
    await primaryDraft().fill("Failed submission draft");
    await page.getByRole("button", { name: "Start submission" }).click();
    await page.getByRole("button", { name: "Attempt leave" }).click();
    await expect.element(dialog()).toBeVisible();

    settleSubmission(controls, "failure");

    await expect.element(dialog().getByRole("button", { name: "Leave" })).toBeEnabled();
    await dialog().getByRole("button", { name: "Cancel" }).click();
    await page.getByRole("button", { name: "Attempt leave" }).click();

    await expect.element(dialog()).toBeVisible();
    await expect.element(primaryDraft()).toHaveValue("Failed submission draft");
    await page.getByRole("button", { name: "Cancel" }).click();
    expect(window.location.pathname).toBe("/source");
  });

  // Last: the suppression lasts for the rest of the page, as it does once the browser leaves.
  test("lets a full-page navigation that must not ask leave a dirty editor without the browser prompt", async () => {
    await renderHarness();
    await primaryDraft().fill("Draft from an ended session");
    const unload = () => {
      const event = new Event("beforeunload", { cancelable: true });
      window.dispatchEvent(event);
      return event.defaultPrevented;
    };
    expect(unload()).toBe(true);

    let promptedOnLeave: boolean | undefined;
    leaveWithoutPrompt(() => {
      promptedOnLeave = unload();
    });

    expect(promptedOnLeave).toBe(false);
  });
});

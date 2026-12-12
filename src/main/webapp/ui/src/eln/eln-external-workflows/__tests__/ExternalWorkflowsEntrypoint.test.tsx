import { screen } from "@testing-library/react";
import { HttpResponse, http } from "msw/http";
import { afterEach, describe, expect, test, vi } from "vitest";
import { server } from "@/__tests__/mswServer";

// Plain counters: Vitest resets mock functions before each test.
const mountModule = vi.hoisted(() => ({ evaluations: 0, mounts: 0 }));

vi.mock("../mountExternalWorkflows", async (importOriginal) => {
  mountModule.evaluations += 1;
  const { mountExternalWorkflows } = await importOriginal<typeof import("../mountExternalWorkflows")>();
  return {
    mountExternalWorkflows: (...args: Parameters<typeof mountExternalWorkflows>) => {
      mountModule.mounts += 1;
      mountExternalWorkflows(...args);
    },
  };
});

afterEach(() => {
  document.body.innerHTML = "";
});

describe("ExternalWorkflowsEntrypoint", () => {
  test("Loads the workflow UI only once a notebook entry with a mount point is shown", async () => {
    server.use(
      http.get("/apps/galaxy/galaxyDataExists/7", () => HttpResponse.json(true)),
      http.get("/apps/galaxy/getGalaxyInvocationCountForRSpaceField/7", () =>
        HttpResponse.json({ invocationCount: 1, dataCount: 1 }),
      ),
    );

    await import("../ExternalWorkflowsEntrypoint");
    expect(mountModule.evaluations).toBe(0);

    const wrapper = document.createElement("div");
    wrapper.className = "ext-workflows-textfield";
    wrapper.setAttribute("data-field-id", "7");
    document.body.append(wrapper);
    window.dispatchEvent(new CustomEvent("extWorkFlows-init"));

    expect(await screen.findByRole("button", { name: "apps:externalWorkflows.showWorkflowsLabel" })).toBeVisible();
    expect(mountModule.evaluations).toBe(1);
    expect(wrapper).toHaveStyle({ position: "relative" });
  });

  test("Skips a notebook entry that was replaced before the workflow UI loaded", async () => {
    await import("../ExternalWorkflowsEntrypoint");
    const mountsBefore = mountModule.mounts;

    const wrapper = document.createElement("div");
    wrapper.className = "ext-workflows-textfield";
    wrapper.setAttribute("data-field-id", "8");
    document.body.append(wrapper);
    window.dispatchEvent(new CustomEvent("extWorkFlows-init"));
    wrapper.remove();

    await vi.waitFor(() => expect(mountModule.mounts).toBe(mountsBefore + 1));
    expect(wrapper).toBeEmptyDOMElement();
    expect(wrapper.style.position).toBe("");
  });
});

import { screen, waitFor, within } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { useEffect } from "react";
import { afterEach, beforeEach, describe, expect, onTestFinished, test, vi } from "vitest";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import { server } from "@/__tests__/mswServer";
import workspaceEn from "@/modules/common/i18n/locales/en-US/workspace.json";

const notebookLifecycle = vi.hoisted(() => ({ mounted: [] as string[], unmounted: [] as string[] }));

vi.mock("@jupyter-kit/react", () => ({
  Notebook: ({ filename }: { filename: string }) => {
    useEffect(() => {
      notebookLifecycle.mounted.push(filename);
      return () => {
        notebookLifecycle.unmounted.push(filename);
      };
    }, [filename]);
    return <p>{filename}</p>;
  },
}));

const EMPTY_NOTEBOOK = { cells: [], metadata: {}, nbformat: 4, nbformat_minor: 5 };

type Deferred = { promise: Promise<void>; resolve: () => void };

function deferred(): Deferred {
  const { promise, resolve } = Promise.withResolvers<void>();
  return { promise, resolve };
}

let streamfileRequests: string[] = [];

function serveNotebooks({ hold = {}, fail = false }: { hold?: Record<string, Deferred>; fail?: boolean } = {}) {
  server.use(
    http.get("/Streamfile/:id", async ({ params }) => {
      const id = String(params.id);
      streamfileRequests.push(id);
      await hold[id]?.promise;
      return fail ? HttpResponse.json({ message: "boom" }, { status: 500 }) : HttpResponse.json(EMPTY_NOTEBOOK);
    }),
  );
}

function attachmentHtml(fileId: string): string {
  return `<div class="attachmentDiv"><div class="attachmentInfoDiv" id="attachmentInfoDiv_${fileId}">${fileId}.ipynb</div></div>`;
}

function buildDocumentField(fileIds: string[]) {
  document.body.innerHTML = `
    <div id="field">
      <button style="display:none" id="jupyter_notebooks_button_7">Open Jupyter notebooks</button>
      <input id="rtf_7" type="hidden" />
      <div style="display:none" class="jupyter_notebooks_contents" data-field-id="7"></div>
    </div>`;
  const textField = document.getElementById("rtf_7") as HTMLInputElement;
  textField.value = fileIds.map(attachmentHtml).join("");
}

function buildNotebookEntryField(fileId: string) {
  document.body.innerHTML = `
    <div id="field">
      <button style="display:none" id="jupyter_notebooks_button_7">Open Jupyter notebooks</button>
      <div style="display:none" class="jupyter_notebooks_contents" data-field-id="7"></div>
      <div class="attachmentDiv">
        <a class="inlineActionLink downloadActionLink" href="/Streamfile/${fileId}">${fileId}.ipynb</a>
      </div>
    </div>`;
}

function wrapper(): HTMLElement {
  return document.querySelector(".jupyter_notebooks_contents") as HTMLElement;
}

function clickViewer() {
  window.dispatchEvent(new CustomEvent("jupyter_viewer_click", { detail: { id: 7 } }));
}

function flush(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve));
}

/**
 * Wraps the real viewer in spies. The optional gate holds the dynamic import
 * of the viewer until it is resolved.
 */
function spyOnViewer(gate?: Promise<void>) {
  vi.doMock("../JupyterNotebookViewer", async (importOriginal) => {
    await gate;
    const actual = await importOriginal<typeof import("../JupyterNotebookViewer")>();
    return {
      fetchNotebook: vi.fn(actual.fetchNotebook),
      renderNotebook: vi.fn(actual.renderNotebook),
    };
  });
}

async function viewerSpies() {
  const viewer = await import("../JupyterNotebookViewer");
  return { fetchNotebook: vi.mocked(viewer.fetchNotebook), renderNotebook: vi.mocked(viewer.renderNotebook) };
}

/** Loading ends, on every path, when nothing in the field is busy. */
async function loadingEnded(field: HTMLElement) {
  await waitFor(() => expect(field.querySelector("[aria-busy='true']")).toBeNull());
}

let entrypoint: typeof import("../JupyterNotebooksEntrypoint");

async function importEntrypoint() {
  entrypoint = await import("../JupyterNotebooksEntrypoint");
}

describe("JupyterNotebooksEntrypoint", () => {
  beforeEach(async () => {
    vi.resetModules();
    streamfileRequests = [];
    notebookLifecycle.mounted = [];
    notebookLifecycle.unmounted = [];
    // The entrypoint mounts its own roots outside React Testing Library's act().
    // @ts-expect-error Mocking
    globalThis.IS_REACT_ACT_ENVIRONMENT = false;
    const { default: i18n } = await import("@/modules/common/i18n");
    await i18n.changeLanguage("en-US");
  });

  afterEach(async () => {
    entrypoint.uninstallJupyterNotebookListeners();
    vi.doUnmock("../JupyterNotebookViewer");
    document.body.innerHTML = "";
    // @ts-expect-error Mocking
    globalThis.IS_REACT_ACT_ENVIRONMENT = true;
    const { default: i18n } = await import("@/modules/common/i18n");
    await i18n.changeLanguage("cimode");
  });

  test("does not request notebooks before the viewer is opened", async () => {
    serveNotebooks();
    buildDocumentField(["123"]);

    await importEntrypoint();

    await waitFor(() => expect(screen.getByRole("button", { name: "Open Jupyter notebooks" })).toBeVisible());
    await flush();
    expect(streamfileRequests).toEqual([]);
    expect(wrapper()).not.toBeVisible();
  });

  test("loads each notebook once on first open and only toggles after", async () => {
    const response = deferred();
    serveNotebooks({ hold: { "123": response } });
    buildDocumentField(["123"]);
    await importEntrypoint();

    clickViewer();

    expect(wrapper()).toBeVisible();
    await waitFor(() => {
      const status = within(wrapper()).getByRole("status");
      expect(status).toHaveTextContent(workspaceEn.jupyterNotebooks.loading);
      expect(status.closest("[aria-busy='true']")).toBeNull();
      expect(wrapper().querySelector("[aria-busy='true']")).not.toBeNull();
    });
    response.resolve();
    expect(await within(wrapper()).findByText("123.ipynb")).toBeInTheDocument();
    await loadingEnded(wrapper());
    expect(within(wrapper()).queryByRole("status")).not.toBeInTheDocument();
    expect(streamfileRequests).toEqual(["123"]);

    clickViewer();
    expect(wrapper()).not.toBeVisible();
    clickViewer();
    expect(wrapper()).toBeVisible();
    await flush();
    expect(streamfileRequests).toEqual(["123"]);
  });

  test("closing while loading keeps the load and does not refetch", async () => {
    const response = deferred();
    serveNotebooks({ hold: { "123": response } });
    buildDocumentField(["123"]);
    await importEntrypoint();

    clickViewer();
    await waitFor(() => expect(streamfileRequests).toEqual(["123"]));
    clickViewer();
    expect(wrapper()).not.toBeVisible();
    response.resolve();
    await waitFor(() => expect(notebookLifecycle.mounted).toEqual(["123.ipynb"]));
    clickViewer();

    expect(wrapper()).toBeVisible();
    expect(within(wrapper()).getByText("123.ipynb")).toBeVisible();
    await flush();
    expect(streamfileRequests).toEqual(["123"]);
  });

  test("discovers notebook-mode attachments after a document-mode scan", async () => {
    serveNotebooks();
    buildNotebookEntryField("456");
    await importEntrypoint();

    window.dispatchEvent(new Event("jupyterNotebooks-init"));
    clickViewer();

    expect(await within(wrapper()).findByText("456.ipynb")).toBeInTheDocument();
    expect(streamfileRequests).toEqual(["456"]);
  });

  test("shows an inline error when a notebook fails to load", async () => {
    serveNotebooks({ fail: true });
    buildDocumentField(["123"]);
    await importEntrypoint();
    onTestFinished(silenceConsole(["warn"], ["Failed to load Jupyter notebook"]));
    const warn = console.warn;

    clickViewer();

    expect(await within(wrapper()).findByRole("alert")).toHaveTextContent(workspaceEn.jupyterNotebooks.loadError);
    await loadingEnded(wrapper());
    expect(vi.mocked(warn)).toHaveBeenCalledWith("Failed to load Jupyter notebook 123", expect.anything());
  });

  test("navigation during the deferred import starts no request", async () => {
    const viewerImport = deferred();
    spyOnViewer(viewerImport.promise);
    serveNotebooks();
    buildDocumentField(["123"]);
    await importEntrypoint();
    const field = wrapper();

    clickViewer();
    await waitFor(() =>
      expect(within(field).getByRole("status")).toHaveTextContent(workspaceEn.jupyterNotebooks.loading),
    );
    document.body.innerHTML = "";
    window.dispatchEvent(new Event("jupyterNotebooks-init"));
    viewerImport.resolve();
    await loadingEnded(field);

    const { fetchNotebook, renderNotebook } = await viewerSpies();
    expect(fetchNotebook).not.toHaveBeenCalled();
    expect(renderNotebook).not.toHaveBeenCalled();
    expect(streamfileRequests).toEqual([]);
    expect(field.querySelector("[id^='rootDiv_']")).toBeNull();
    expect(field.querySelector("[role='alert']")).toBeNull();
  });

  test("a replaced entry unmounts mounted roots and never mounts late ones", async () => {
    const second = deferred();
    spyOnViewer();
    serveNotebooks({ hold: { "222": second } });
    buildDocumentField(["111", "222"]);
    await importEntrypoint();
    const field = wrapper();

    clickViewer();
    await waitFor(() => expect(notebookLifecycle.mounted).toEqual(["111.ipynb"]));
    await waitFor(() => expect(streamfileRequests.toSorted()).toEqual(["111", "222"]));
    document.body.innerHTML = "";
    window.dispatchEvent(new Event("jupyterNotebooks-init"));

    expect(notebookLifecycle.unmounted).toEqual(["111.ipynb"]);
    second.resolve();
    await loadingEnded(field);

    const { fetchNotebook, renderNotebook } = await viewerSpies();
    expect(fetchNotebook.mock.calls.map(([fileId]) => fileId).toSorted()).toEqual(["111", "222"]);
    expect(renderNotebook).toHaveBeenCalledTimes(1);
    expect(renderNotebook).toHaveBeenCalledWith(expect.anything(), expect.anything(), "111");
    expect(notebookLifecycle.mounted).toEqual(["111.ipynb"]);
    expect(field.querySelector("#rootDiv_222")?.childElementCount ?? 0).toBe(0);
    expect(field.querySelector("[role='alert']")).toBeNull();
  });
});

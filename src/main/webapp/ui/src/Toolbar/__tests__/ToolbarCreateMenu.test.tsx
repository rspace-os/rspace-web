import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import { beforeAll, beforeEach, describe, expect, it } from "vitest";
import { runLegacyScript } from "@/__tests__/helpers/runLegacyScript";
import { server } from "@/__tests__/mswServer";
import CreateMenu from "../ToolbarCreateMenu";

type LegacyGlobals = typeof globalThis & {
  $: unknown;
  jQuery: unknown;
  workspaceSettings: { templatesFilter: boolean };
  configurePermittedActions: () => void;
};

const legacy = globalThis as LegacyGlobals;

/** The hidden inputs a workspace listing renders for the folder being viewed. */
function showListing(permissions: { createRecord: boolean; createFolder: boolean; isNotebook: boolean }) {
  document.getElementById("listing")?.remove();
  const listing = document.createElement("div");
  listing.id = "listing";
  listing.innerHTML = `
    <input id="authzCreateRecord" type="hidden" value="${permissions.createRecord}" />
    <input id="authzCreateFolder" type="hidden" value="${permissions.createFolder}" />
    <input id="authzCreateFormRecord" type="hidden" value="true" />
    <input id="isNotebook" type="hidden" value="${permissions.isNotebook}" />
    <input id="allowCreateNewEntryInNotebook" type="hidden" value="true" />`;
  document.body.append(listing);
}

describe("CreateMenu", () => {
  beforeAll(() => {
    const scripts = resolve(__dirname, "../../../../scripts");
    runLegacyScript(readFileSync(resolve(scripts, "bower_components/jquery/dist/jquery.min.js"), "utf8"));
    legacy.$ = (window as unknown as LegacyGlobals).jQuery;
    const workspace = readFileSync(resolve(scripts, "pages/workspace.js"), "utf8");
    runLegacyScript(
      workspace.slice(
        workspace.indexOf("function configurePermittedActions"),
        workspace.indexOf("// Open a specific folder."),
      ),
    );
  });

  beforeEach(() => {
    legacy.workspaceSettings = { templatesFilter: false };
    server.use(http.get("*/workspace/ajax/createMenuEntries", () => HttpResponse.json({ data: [] })));
  });

  it("hides entries the folder does not allow as soon as the menu opens", async () => {
    const user = userEvent.setup();
    showListing({ createRecord: false, createFolder: true, isNotebook: false });
    render(<CreateMenu />);
    await user.click(screen.getByRole("button", { name: "common:toolbar.createRecord" }));
    await user.keyboard("{Escape}");

    showListing({ createRecord: true, createFolder: true, isNotebook: false });
    legacy.configurePermittedActions();
    await user.click(screen.getByRole("button", { name: "common:toolbar.createRecord" }));

    expect(screen.getByRole("menuitem", { name: "common:toolbar.notebook" })).toBeVisible();
    expect(screen.queryByRole("menuitem", { name: "common:toolbar.newEntry" })).not.toBeInTheDocument();
  });

  it("hides form shortcuts that arrive after the listing changed to one that forbids them", async () => {
    const user = userEvent.setup();
    let respond: () => void = () => {};
    server.use(
      http.get("*/workspace/ajax/createMenuEntries", async () => {
        await new Promise<void>((resolve) => {
          respond = resolve;
        });
        return HttpResponse.json({ data: [{ id: 1, name: "Experiment", iconURL: "/icon.png" }] });
      }),
    );
    showListing({ createRecord: true, createFolder: true, isNotebook: false });
    render(<CreateMenu />);
    await user.click(screen.getByRole("button", { name: "common:toolbar.createRecord" }));

    showListing({ createRecord: false, createFolder: true, isNotebook: false });
    legacy.configurePermittedActions();
    respond();

    // Hidden entries have no accessible name, so find them by text.
    expect(await screen.findByText("Experiment")).not.toBeVisible();
    expect(screen.getByText("common:toolbar.fromForm")).not.toBeVisible();
  });

  it("hides Create when the Templates filter leaves a notebook with nothing to create", () => {
    showListing({ createRecord: true, createFolder: false, isNotebook: true });
    legacy.workspaceSettings.templatesFilter = true;
    render(<CreateMenu templatesFilter />);

    legacy.configurePermittedActions();

    expect(screen.queryByRole("button", { name: "common:toolbar.createRecord" })).not.toBeInTheDocument();
  });
});

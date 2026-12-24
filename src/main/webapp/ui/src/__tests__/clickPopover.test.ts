import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeAll, beforeEach, describe, expect, it } from "vitest";
import { runLegacyScript } from "@/__tests__/helpers/runLegacyScript";

type LegacyGlobals = typeof globalThis & {
  $: (selector: string) => unknown;
  RS: { addOnClickPopoverToElement: ($element: unknown) => void };
};

const legacy = globalThis as LegacyGlobals;
const webapp = resolve(__dirname, "../../..");

describe("click popovers on the settings pages", () => {
  beforeAll(() => {
    runLegacyScript(readFileSync(resolve(webapp, "scripts/bower_components/jquery/dist/jquery.min.js"), "utf8"));
    runLegacyScript(readFileSync(resolve(webapp, "scripts/bower_components/bootstrap/dist/js/bootstrap.js"), "utf8"));
    runLegacyScript(readFileSync(resolve(webapp, "scripts/global.js"), "utf8"));
  });

  beforeEach(() => {
    document.body.innerHTML = `
      <p>Page text</p>
      <a id="first" data-content="First description">First setting</a>
      <a id="second" data-content="Second description">Second setting</a>`;
    legacy.RS.addOnClickPopoverToElement(legacy.$("#first, #second"));
  });

  it("shows one popover at a time", async () => {
    const user = userEvent.setup();

    await user.click(screen.getByText("First setting"));
    await user.click(screen.getByText("Second setting"));

    // Bootstrap removes a hidden popover after its fade-out
    await waitFor(() => expect(screen.getAllByRole("tooltip")).toHaveLength(1));
    expect(screen.getByRole("tooltip")).toHaveTextContent("Second description");
  });

  it("closes on an outside click and opens again on the next click", async () => {
    const user = userEvent.setup();

    await user.click(screen.getByText("First setting"));
    await user.click(screen.getByText("Page text"));
    await waitFor(() => expect(screen.queryByRole("tooltip")).not.toBeInTheDocument());

    await user.click(screen.getByText("First setting"));
    expect(screen.getByRole("tooltip")).toHaveTextContent("First description");
  });

  it("closes on Escape", async () => {
    const user = userEvent.setup();

    await user.click(screen.getByText("First setting"));
    await user.keyboard("{Escape}");

    await waitFor(() => expect(screen.queryByRole("tooltip")).not.toBeInTheDocument());
  });
});

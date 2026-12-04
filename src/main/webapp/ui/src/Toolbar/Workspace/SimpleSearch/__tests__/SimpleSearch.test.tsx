import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw/http";
import { server } from "@/__tests__/mswServer";
import i18n from "../../../../modules/common/i18n";
import SimpleSearch from "../SimpleSearch";

describe("SimpleSearch", () => {
  beforeEach(() => {
    vi.stubGlobal("$", () => ({ on: vi.fn() }));
    server.use(
      http.get("/integration/integrationInfo", () => HttpResponse.json({ data: { available: false, enabled: false } })),
      http.get("/deploymentproperties/ajax/property", () => HttpResponse.json("")),
    );
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  test("choosing a date filter shows the lazily loaded from and to date fields", async () => {
    const user = userEvent.setup();
    render(<SimpleSearch advancedOpen={false} hideIcons={vi.fn()} toggleAdvanced={vi.fn()} />);

    await user.click(screen.getByRole("button", { name: i18n.t("workspace:toolbar.simpleSearch.filters") }));
    await user.click(
      screen.getByRole("menuitem", { name: i18n.t("workspace:toolbar.simpleSearch.filterTypes.created") }),
    );

    // The skeleton fallback shows until the date picker module loads.
    expect(
      await screen.findByRole(
        "group",
        { name: i18n.t("workspace:toolbar.advancedSearch.dateFrom") },
        { timeout: 20_000 },
      ),
    ).toBeInTheDocument();
    expect(screen.getByRole("group", { name: i18n.t("workspace:toolbar.advancedSearch.dateTo") })).toBeInTheDocument();
  }, 30_000);
});

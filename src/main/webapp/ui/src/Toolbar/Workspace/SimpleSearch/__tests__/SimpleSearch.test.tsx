import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw/http";
import { server } from "@/__tests__/mswServer";
import i18n from "../../../../modules/common/i18n";
import SimpleSearch from "../SimpleSearch";

const chemicalSearcherLifecycle = vi.hoisted(() => ({ mounts: 0, unmounts: 0 }));

// Stands in for the real searcher, which opens Ketcher and is too heavy for jsdom.
vi.mock("../ChemicalSearcher", async () => {
  const React = await import("react");
  return {
    default: function FakeChemicalSearcher({ isOpen, onClose }: { isOpen: boolean; onClose: () => void }) {
      React.useEffect(() => {
        chemicalSearcherLifecycle.mounts++;
        return () => {
          chemicalSearcherLifecycle.unmounts++;
        };
      }, []);
      return isOpen ? (
        <div role="dialog" aria-label="Chemical search">
          <button type="button" onClick={onClose}>
            {"Close"}
          </button>
        </div>
      ) : null;
    },
  };
});

describe("SimpleSearch", () => {
  beforeEach(() => {
    vi.stubGlobal("$", () => ({ on: vi.fn() }));
    server.use(
      http.get("/integration/integrationInfo", () => HttpResponse.json({ data: { available: true, enabled: true } })),
      http.get("/deploymentproperties/ajax/property", () => HttpResponse.json("indigo")),
    );
  });

  async function chooseChemicalFilter(user: ReturnType<typeof userEvent.setup>) {
    await user.click(screen.getByRole("button", { name: i18n.t("workspace:toolbar.simpleSearch.filters") }));
    await user.click(
      await screen.findByRole("menuitem", { name: i18n.t("workspace:toolbar.simpleSearch.filterTypes.chemical") }),
    );
  }

  test("the chemical searcher stays mounted when the search is reset", async () => {
    const user = userEvent.setup();
    render(<SimpleSearch advancedOpen={false} hideIcons={vi.fn()} toggleAdvanced={vi.fn()} />);

    await chooseChemicalFilter(user);
    await user.click(await screen.findByRole("button", { name: "Close" }));
    await waitFor(() => expect(screen.queryByRole("dialog", { name: "Chemical search" })).not.toBeInTheDocument());

    // Toggling the advanced search resets the simple search, as the Reset Search button does.
    await user.click(screen.getByRole("button", { name: i18n.t("workspace:toolbar.simpleSearch.advancedSearch") }));

    await chooseChemicalFilter(user);
    expect(await screen.findByRole("dialog", { name: "Chemical search" })).toBeInTheDocument();
    expect(chemicalSearcherLifecycle).toEqual({ mounts: 1, unmounts: 0 });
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

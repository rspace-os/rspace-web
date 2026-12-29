import { afterEach, beforeEach, describe, expect, onTestFinished, test, vi } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw/http";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import { server } from "@/__tests__/mswServer";
import i18n from "../../../../modules/common/i18n";
import SimpleSearch from "../SimpleSearch";

vi.mock("../../../../components/Inputs/DateField", () => {
  throw new Error("Failed to fetch dynamically imported module");
});
vi.mock("../ChemicalSearcher", () => {
  throw new Error("Failed to fetch dynamically imported module");
});

const loadFailedMessage = () => i18n.t("workspace:toolbar.workspaceToolbar.featureLoadFailed");
const searchInput = () =>
  screen.getByRole("textbox", { name: i18n.t("workspace:toolbar.simpleSearch.searchPlaceholder") });

async function chooseFilter(user: ReturnType<typeof userEvent.setup>, filter: "created" | "chemical") {
  await user.click(screen.getByRole("button", { name: i18n.t("workspace:toolbar.simpleSearch.filters") }));
  await user.click(
    await screen.findByRole("menuitem", { name: i18n.t(`workspace:toolbar.simpleSearch.filterTypes.${filter}`) }),
  );
}

describe("SimpleSearch when a lazily loaded module fails to load", () => {
  beforeEach(() => {
    onTestFinished(
      silenceConsole(
        ["error"],
        [/Failed to fetch dynamically imported module|error when mocking a module|The above error occurred/],
      ),
    );
    vi.stubGlobal("$", () => ({ on: vi.fn() }));
    server.use(
      http.get("/integration/integrationInfo", () => HttpResponse.json({ data: { available: true, enabled: true } })),
      http.get("/deploymentproperties/ajax/property", () => HttpResponse.json("indigo")),
    );
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  test("the date filter shows an error and the filter can still be changed", async () => {
    const user = userEvent.setup();
    render(<SimpleSearch advancedOpen={false} hideIcons={vi.fn()} toggleAdvanced={vi.fn()} />);

    await chooseFilter(user, "created");

    expect(await screen.findByText(loadFailedMessage())).toBeInTheDocument();
    await user.click(
      screen.getByRole("button", { name: i18n.t("workspace:toolbar.simpleSearch.filterTypes.created") }),
    );
    await user.click(
      await screen.findByRole("menuitem", { name: i18n.t("workspace:toolbar.simpleSearch.filterTypes.name") }),
    );
    expect(screen.queryByText(loadFailedMessage())).not.toBeInTheDocument();
    await user.type(searchInput(), "experiment");
    expect(searchInput()).toHaveValue("experiment");
  });

  test("the chemical filter shows an error and the search box stays usable", async () => {
    const user = userEvent.setup();
    render(<SimpleSearch advancedOpen={false} hideIcons={vi.fn()} toggleAdvanced={vi.fn()} />);

    await chooseFilter(user, "chemical");

    expect(await screen.findByText(loadFailedMessage())).toBeInTheDocument();
    await user.type(searchInput(), "experiment");
    expect(searchInput()).toHaveValue("experiment");
  });
});
